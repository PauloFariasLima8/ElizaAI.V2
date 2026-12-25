package com.example.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

private const val TAG = "SpeakerVoiceRecorder"

data class RecordedVoiceAudio(
    val samples: ShortArray,
    val wavBytes: ByteArray,
    val durationMs: Long,
    val hadClearSpeech: Boolean
)

/**
 * Captures 16kHz mono PCM audio cleanly via AudioRecord for voiceprint enrollment
 * and speaker-verified voice commands while preserving music playback.
 */
class SpeakerVoiceRecorder(private val context: Context) {

    private val appContext = context.applicationContext
    private val cancelFlag = AtomicBoolean(false)

    fun cancelCurrentRecording() {
        cancelFlag.set(true)
    }

    suspend fun recordUtterance(
        maxDurationMs: Long = 6_500L,
        minSpeechBeforeAutoStopMs: Long = 700L,
        silenceAutoStopMs: Long = 1_150L,
        preserveMusicPlayback: Boolean = true,
        onRmsLevel: (Float) -> Unit = {}
    ): RecordedVoiceAudio? = withContext(Dispatchers.IO) {
        if (ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.RECORD_AUDIO
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return@withContext null
        }

        cancelFlag.set(false)
        val sampleRate = SpeakerRecognitionEngine.SAMPLE_RATE
        val frameSize = 480 // 30ms
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val bufferBytes = maxOf(if (minBuf > 0) minBuf * 2 else 4096, frameSize * 6)

        val snapshot = if (preserveMusicPlayback) {
            MusicPlaybackPreserver.captureSnapshot(appContext)
        } else {
            null
        }

        val recorder = createRecorder(sampleRate, bufferBytes) ?: return@withContext null
        val collected = ArrayList<Short>(sampleRate * 5)
        val frame = ShortArray(frameSize)
        val startMs = System.currentTimeMillis()
        var speechDetectedMs = 0L
        var lastSpeechMs = startMs
        var hasStartedSpeech = false
        var noiseFloor = 0.006f
        var warmUpFrames = 2
        var peakRms = 0f

        try {
            recorder.startRecording()
            while (isActive && !cancelFlag.get()) {
                val elapsed = System.currentTimeMillis() - startMs
                if (elapsed >= maxDurationMs) break

                val read = recorder.read(frame, 0, frameSize)
                if (read <= 0) continue

                var frameSum = 0.0
                for (i in 0 until read) {
                    val s = frame[i]
                    collected.add(s)
                    frameSum += s / 32768.0
                }
                val frameMean = frameSum / read
                var sumSq = 0.0
                for (i in 0 until read) {
                    val v = (frame[i] / 32768.0) - frameMean
                    sumSq += v * v
                }
                val rms = sqrt(sumSq / read).toFloat()
                if (rms > peakRms) peakRms = rms

                if (warmUpFrames > 0) {
                    warmUpFrames--
                    // Cap warm-up floor tightly so immediate speech never locks VAD out
                    noiseFloor = (noiseFloor * 0.7f + rms * 0.3f).coerceIn(0.002f, 0.016f)
                    onRmsLevel((rms * 10f).coerceIn(0.05f, 0.45f))
                    continue
                }

                val threshold = maxOf(noiseFloor * 1.75f, 0.007f)
                val now = System.currentTimeMillis()
                if (rms > threshold) {
                    hasStartedSpeech = true
                    speechDetectedMs += 30L
                    lastSpeechMs = now
                    onRmsLevel(((rms - noiseFloor) * 12f).coerceIn(0.16f, 1f))
                } else {
                    onRmsLevel(((rms - noiseFloor) * 5f).coerceIn(0f, 0.28f))
                    if (!hasStartedSpeech) {
                        noiseFloor = (noiseFloor * 0.94f + rms * 0.06f).coerceIn(0.002f, 0.022f)
                    }
                }

                if (hasStartedSpeech &&
                    speechDetectedMs >= minSpeechBeforeAutoStopMs &&
                    (now - lastSpeechMs) >= silenceAutoStopMs
                ) {
                    break
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "AudioRecord capture error", e)
        } finally {
            onRmsLevel(0f)
            try {
                if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    recorder.stop()
                }
            } catch (_: Exception) {
            }
            try {
                recorder.release()
            } catch (_: Exception) {
            }
            if (snapshot != null && snapshot.wasPlaying) {
                MusicPlaybackPreserver.restorePlaybackIfNeeded(appContext, snapshot)
            }
        }

        if (collected.size < frameSize * 5) return@withContext null
        val samples = ShortArray(collected.size) { collected[it] }
        val durationMs = (samples.size * 1000L) / sampleRate
        val wavBytes = SpeakerRecognitionEngine.encodeWavPcm16Mono(samples, sampleRate)
        RecordedVoiceAudio(
            samples = samples,
            wavBytes = wavBytes,
            durationMs = durationMs,
            hadClearSpeech = (hasStartedSpeech && speechDetectedMs >= 150L) || peakRms >= 0.009f
        )
    }

    private fun createRecorder(sampleRate: Int, bufferBytes: Int): AudioRecord? {
        val sources = intArrayOf(
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.VOICE_COMMUNICATION
        )
        for (source in sources) {
            try {
                val candidate = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    AudioRecord.Builder()
                        .setAudioSource(source)
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(sampleRate)
                                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                                .build()
                        )
                        .setBufferSizeInBytes(bufferBytes)
                        .setPrivacySensitive(false)
                        .build()
                } else {
                    AudioRecord(
                        source,
                        sampleRate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        bufferBytes
                    )
                }
                if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                    return candidate
                }
                candidate.release()
            } catch (e: SecurityException) {
                Log.w(TAG, "Missing RECORD_AUDIO permission", e)
                return null
            } catch (e: Exception) {
                Log.w(TAG, "AudioRecord init failed for source=$source", e)
            }
        }
        return null
    }
}
