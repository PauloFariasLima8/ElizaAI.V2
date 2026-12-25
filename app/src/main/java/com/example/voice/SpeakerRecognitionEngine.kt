package com.example.voice

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.Normalizer
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class VoiceprintQuality(
    val voicedFrames: Int,
    val durationMs: Long,
    val peakRms: Float
) {
    val isSufficientForEnrollment: Boolean
        get() = voicedFrames >= 16 && peakRms >= 0.0065f

    val isSufficientForVerification: Boolean
        get() = voicedFrames >= 8 && peakRms >= 0.005f
}

data class VoiceprintExtractionResult(
    val embedding: FloatArray,
    val quality: VoiceprintQuality
)

data class EnrolledVoiceCandidate(
    val id: Long,
    val profileName: String,
    val isOwner: Boolean,
    val isAllowed: Boolean,
    val embedding: FloatArray
)

sealed interface SpeakerMatchResult {
    data class Matched(
        val candidate: EnrolledVoiceCandidate,
        val confidence: Float
    ) : SpeakerMatchResult

    data class Unknown(
        val bestConfidence: Float,
        val closestCandidateName: String?
    ) : SpeakerMatchResult

    data object AudioTooQuiet : SpeakerMatchResult
}

/**
 * Pure-Kotlin on-device 16kHz acoustic speaker voiceprint engine.
 * Extracts MFCC timbre + pitch (F0) + spectral envelope embeddings and scores speakers via cosine/acoustic similarity.
 */
object SpeakerRecognitionEngine {

    const val SAMPLE_RATE = 16_000
    const val EMBEDDING_SIZE = 28
    const val DEFAULT_MATCH_THRESHOLD = 0.65f

    private const val FRAME_SIZE = 400 // 25ms at 16kHz
    private const val HOP_SIZE = 160 // 10ms at 16kHz
    private const val FFT_SIZE = 512
    private const val NUM_MEL_FILTERS = 26
    private const val NUM_MFCC = 13

    private val ptBrLocale = Locale.forLanguageTag("pt-BR")

    private val hammingWindow: FloatArray by lazy {
        FloatArray(FRAME_SIZE) { i ->
            (0.54 - 0.46 * cos(2.0 * PI * i / (FRAME_SIZE - 1))).toFloat()
        }
    }

    private val melFilterbank: Array<FloatArray> by lazy { buildMelFilterbank() }

    private val dctMatrix: Array<FloatArray> by lazy {
        val scale = sqrt(2.0 / NUM_MEL_FILTERS)
        Array(NUM_MFCC) { k ->
            FloatArray(NUM_MEL_FILTERS) { n ->
                (scale * cos(PI * k * (n + 0.5) / NUM_MEL_FILTERS)).toFloat()
            }
        }
    }

    fun extractVoiceprint(samples: ShortArray): VoiceprintExtractionResult? {
        if (samples.size < FRAME_SIZE * 3) return null

        // Remove DC offset so microphone bias does not distort pitch/ZCR/MFCC
        var dcSum = 0.0
        for (s in samples) {
            dcSum += s / 32768.0
        }
        val dcMean = (dcSum / samples.size).toFloat()

        val rawNormalized = FloatArray(samples.size) { i -> (samples[i] / 32768.0f) - dcMean }
        val totalFrames = ((rawNormalized.size - FRAME_SIZE) / HOP_SIZE) + 1
        if (totalFrames <= 0) return null

        val frameRms = FloatArray(totalFrames)
        var peakRms = 0f
        for (f in 0 until totalFrames) {
            val start = f * HOP_SIZE
            var sumSq = 0.0
            for (i in 0 until FRAME_SIZE) {
                val v = rawNormalized[start + i]
                sumSq += v * v
            }
            val rms = sqrt(sumSq / FRAME_SIZE).toFloat()
            frameRms[f] = rms
            if (rms > peakRms) peakRms = rms
        }

        if (peakRms < 0.0045f) return null
        val vadThreshold = maxOf(0.0045f, peakRms * 0.13f)

        // Gain-normalize amplitude using peak speech RMS so quiet mics vs close mics yield consistent features
        val gainScale = (0.18f / peakRms).coerceIn(0.4f, 24.0f)
        val normalized = FloatArray(rawNormalized.size) { i ->
            (rawNormalized[i] * gainScale).coerceIn(-1.0f, 1.0f)
        }

        val mfccMean = DoubleArray(12)
        val mfccSqSum = DoubleArray(12)
        var voicedCount = 0

        val pitchesHz = ArrayList<Float>()
        var centroidSum = 0.0
        var zcrSum = 0.0

        val real = DoubleArray(FFT_SIZE)
        val imag = DoubleArray(FFT_SIZE)
        val powerSpec = DoubleArray(FFT_SIZE / 2 + 1)
        val melEnergies = DoubleArray(NUM_MEL_FILTERS)

        for (f in 0 until totalFrames) {
            if (frameRms[f] < vadThreshold) continue
            voicedCount++
            val start = f * HOP_SIZE

            // Pre-emphasis + Hamming window into FFT buffer
            real.fill(0.0)
            imag.fill(0.0)
            var zcrCount = 0
            var prevRaw = normalized[start]
            for (i in 0 until FRAME_SIZE) {
                val curRaw = normalized[start + i]
                if ((curRaw >= 0f && prevRaw < 0f) || (curRaw < 0f && prevRaw >= 0f)) {
                    zcrCount++
                }
                val preEmph = if (i == 0) curRaw else curRaw - 0.97f * prevRaw
                real[i] = (preEmph * hammingWindow[i]).toDouble()
                prevRaw = curRaw
            }
            zcrSum += zcrCount.toDouble() / FRAME_SIZE

            fftInPlace(real, imag)

            var specWeightSum = 0.0
            var specTotalPower = 0.0
            val binHzStep = SAMPLE_RATE.toDouble() / FFT_SIZE
            for (b in 0..FFT_SIZE / 2) {
                val magSq = real[b] * real[b] + imag[b] * imag[b]
                powerSpec[b] = magSq
                val freq = b * binHzStep
                specWeightSum += freq * magSq
                specTotalPower += magSq
            }
            if (specTotalPower > 1e-9) {
                centroidSum += (specWeightSum / specTotalPower)
            }

            for (m in 0 until NUM_MEL_FILTERS) {
                val weights = melFilterbank[m]
                var e = 0.0
                for (b in 0..FFT_SIZE / 2) {
                    e += powerSpec[b] * weights[b]
                }
                melEnergies[m] = ln(maxOf(1e-8, e))
            }

            // Compute c1..c12 via DCT
            for (k in 1 until NUM_MFCC) {
                val row = dctMatrix[k]
                var c = 0.0
                for (m in 0 until NUM_MEL_FILTERS) {
                    c += melEnergies[m] * row[m]
                }
                val idx = k - 1
                mfccMean[idx] += c
                mfccSqSum[idx] += c * c
            }

            // Estimate pitch F0 (75 Hz .. 340 Hz)
            estimateFramePitchHz(normalized, start)?.let { pitchesHz.add(it) }
        }

        val durationMs = (voicedCount * 10L)
        val quality = VoiceprintQuality(
            voicedFrames = voicedCount,
            durationMs = durationMs,
            peakRms = peakRms
        )

        if (voicedCount < 8) {
            return VoiceprintExtractionResult(FloatArray(EMBEDDING_SIZE), quality)
        }

        val embedding = FloatArray(EMBEDDING_SIZE)
        val mfccMeansFloat = FloatArray(12)
        val mfccStdsFloat = FloatArray(12)
        for (i in 0 until 12) {
            val mean = mfccMean[i] / voicedCount
            val variance = maxOf(0.0, (mfccSqSum[i] / voicedCount) - (mean * mean))
            mfccMeansFloat[i] = mean.toFloat()
            mfccStdsFloat[i] = sqrt(variance).toFloat()
        }
        l2NormalizeInPlace(mfccMeansFloat)
        l2NormalizeInPlace(mfccStdsFloat)

        for (i in 0 until 12) {
            embedding[i] = mfccMeansFloat[i]
            embedding[12 + i] = mfccStdsFloat[i]
        }

        val meanPitch = if (pitchesHz.isNotEmpty()) pitchesHz.average().toFloat() else 160f
        val stdPitch = if (pitchesHz.size >= 3) {
            val m = pitchesHz.average()
            sqrt(pitchesHz.sumOf { (it - m) * (it - m) } / pitchesHz.size).toFloat()
        } else {
            24f
        }
        val meanCentroid = (centroidSum / voicedCount).toFloat()
        val meanZcr = (zcrSum / voicedCount).toFloat()

        embedding[24] = ((meanPitch - 75f) / 265f).coerceIn(0f, 1f)
        embedding[25] = (stdPitch / 80f).coerceIn(0f, 1f)
        embedding[26] = (meanCentroid / 4000f).coerceIn(0f, 1f)
        embedding[27] = (meanZcr / 0.35f).coerceIn(0f, 1f)

        return VoiceprintExtractionResult(embedding = embedding, quality = quality)
    }

    fun identifySpeaker(
        samples: ShortArray,
        candidates: List<EnrolledVoiceCandidate>,
        threshold: Float = DEFAULT_MATCH_THRESHOLD
    ): SpeakerMatchResult {
        if (candidates.isEmpty()) {
            return SpeakerMatchResult.Unknown(0f, null)
        }
        val extracted = extractVoiceprint(samples) ?: return SpeakerMatchResult.AudioTooQuiet
        if (!extracted.quality.isSufficientForVerification) {
            return SpeakerMatchResult.AudioTooQuiet
        }

        var bestCandidate: EnrolledVoiceCandidate? = null
        var bestScore = -1f
        for (candidate in candidates) {
            if (candidate.embedding.size != EMBEDDING_SIZE) continue
            val score = computeSimilarity(extracted.embedding, candidate.embedding)
            if (score > bestScore) {
                bestScore = score
                bestCandidate = candidate
            }
        }

        return if (bestCandidate != null && bestScore >= threshold) {
            SpeakerMatchResult.Matched(bestCandidate, bestScore)
        } else {
            SpeakerMatchResult.Unknown(
                bestConfidence = bestScore.coerceAtLeast(0f),
                closestCandidateName = bestCandidate?.profileName
            )
        }
    }

    fun computeSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.size != EMBEDDING_SIZE || b.size != EMBEDDING_SIZE) return 0f

        var mfccDot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in 0 until 12) {
            mfccDot += a[i] * b[i]
            normA += a[i] * a[i]
            normB += b[i] * b[i]
        }
        val mfccCosine = if (normA > 1e-8 && normB > 1e-8) {
            (mfccDot / (sqrt(normA) * sqrt(normB))).toFloat()
        } else {
            0f
        }
        val mfccScore = ((mfccCosine + 1f) / 2f).coerceIn(0f, 1f)

        var stdDot = 0.0
        var stdNormA = 0.0
        var stdNormB = 0.0
        for (i in 12 until 24) {
            stdDot += a[i] * b[i]
            stdNormA += a[i] * a[i]
            stdNormB += b[i] * b[i]
        }
        val stdCosine = if (stdNormA > 1e-8 && stdNormB > 1e-8) {
            (stdDot / (sqrt(stdNormA) * sqrt(stdNormB))).toFloat()
        } else {
            0f
        }
        val stdScore = ((stdCosine + 1f) / 2f).coerceIn(0f, 1f)

        val pitchDiff = a[24] - b[24]
        val pitchScore = exp(-(pitchDiff * pitchDiff) / (2.0 * 0.25 * 0.25)).toFloat()

        val centroidDiff = abs(a[26] - b[26])
        val zcrDiff = abs(a[27] - b[27])
        val spectralScore = (1f - centroidDiff * 0.55f - zcrDiff * 0.45f).coerceIn(0f, 1f)

        return (mfccScore * 0.62f + stdScore * 0.10f + pitchScore * 0.18f + spectralScore * 0.10f)
            .coerceIn(0f, 1f)
    }

    fun mergeEmbeddings(existing: FloatArray, existingWeight: Int, added: FloatArray): FloatArray {
        if (existing.size != EMBEDDING_SIZE) return added.copyOf()
        if (added.size != EMBEDDING_SIZE) return existing.copyOf()
        val w = existingWeight.coerceAtLeast(1).toFloat()
        val total = w + 1f
        val merged = FloatArray(EMBEDDING_SIZE) { i ->
            (existing[i] * w + added[i]) / total
        }
        val meanSlice = FloatArray(12) { merged[it] }
        val stdSlice = FloatArray(12) { merged[12 + it] }
        l2NormalizeInPlace(meanSlice)
        l2NormalizeInPlace(stdSlice)
        for (i in 0 until 12) {
            merged[i] = meanSlice[i]
            merged[12 + i] = stdSlice[i]
        }
        return merged
    }

    fun serializeEmbedding(embedding: FloatArray): String {
        return embedding.joinToString(",") { value ->
            String.format(Locale.US, "%.6f", value)
        }
    }

    fun deserializeEmbedding(raw: String): FloatArray? {
        if (raw.isBlank()) return null
        val parts = raw.split(',')
        if (parts.size != EMBEDDING_SIZE) return null
        return try {
            FloatArray(EMBEDDING_SIZE) { idx -> parts[idx].trim().toFloat() }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Extracts a clean person name from spoken enrollment phrases like:
     * "Meu nome é Paulo", "Eu sou a Rita", "Pode me chamar de Lucas", or simply "Ana".
     */
    fun extractSpokenName(rawTranscript: String): String {
        val trimmed = rawTranscript.trim()
            .replace(Regex("[.!?,;:\"]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (trimmed.isEmpty()) return ""

        var candidate = trimmed
        var normCandidate = Normalizer.normalize(candidate.lowercase(ptBrLocale), Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")

        val greetingPrefixes = listOf(
            "ola eliza ",
            "oi eliza ",
            "eliza ",
            "ola jarvis ",
            "oi jarvis ",
            "jarvis "
        )
        for (greet in greetingPrefixes) {
            if (normCandidate.startsWith(greet)) {
                candidate = candidate.drop(greet.length).trim()
                normCandidate = normCandidate.drop(greet.length).trim()
                break
            }
        }

        val prefixes = listOf(
            "meu nome e ",
            "meu nome seria ",
            "eu me chamo ",
            "me chamo ",
            "pode me chamar de ",
            "chame de ",
            "eu sou o ",
            "eu sou a ",
            "eu sou ",
            "sou o ",
            "sou a ",
            "sou ",
            "aqui e o ",
            "aqui e a ",
            "fala o ",
            "fala a "
        )

        for (prefix in prefixes) {
            if (normCandidate.startsWith(prefix)) {
                candidate = candidate.drop(prefix.length).trim()
                break
            }
        }

        // Remove trailing enrollment filler phrases if spoken in one sentence
        val trailingStopRegex = Regex(
            "\\s+(?:pode\\s+lembrar|lembre|cadastra|cadastrar|autoriza|autorize|esta\\s+e\\s+a\\s+minha|minha\\s+voz).*$",
            RegexOption.IGNORE_CASE
        )
        candidate = candidate.replace(trailingStopRegex, "").trim()

        val words = candidate.split(' ').filter { it.isNotBlank() }.take(3)
        if (words.isEmpty()) return ""
        return words.joinToString(" ") { word ->
            word.lowercase(ptBrLocale).replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase(ptBrLocale) else ch.toString()
            }
        }
    }

    fun encodeWavPcm16Mono(samples: ShortArray, sampleRate: Int = SAMPLE_RATE): ByteArray {
        val dataBytes = samples.size * 2
        val byteOut = ByteArrayOutputStream(44 + dataBytes)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(36 + dataBytes)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16) // PCM chunk size
        header.putShort(1) // PCM format
        header.putShort(1) // Mono
        header.putInt(sampleRate)
        header.putInt(sampleRate * 2) // Byte rate
        header.putShort(2) // Block align
        header.putShort(16) // Bits per sample
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataBytes)
        byteOut.write(header.array())

        val pcmBuffer = ByteBuffer.allocate(dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        for (s in samples) {
            pcmBuffer.putShort(s)
        }
        byteOut.write(pcmBuffer.array())
        return byteOut.toByteArray()
    }

    private fun estimateFramePitchHz(signal: FloatArray, start: Int): Float? {
        val minLag = SAMPLE_RATE / 340 // ~47 samples (340 Hz)
        val maxLag = SAMPLE_RATE / 75  // ~213 samples (75 Hz)
        val windowLen = FRAME_SIZE - maxLag
        if (windowLen < 64) return null

        var energy0 = 0.0
        for (i in 0 until windowLen) {
            val v = signal[start + i]
            energy0 += v * v
        }
        if (energy0 < 1e-5) return null

        var bestLag = -1
        var bestNormCorr = 0.0
        for (lag in minLag..maxLag) {
            var corr = 0.0
            var energyLag = 0.0
            for (i in 0 until windowLen) {
                val a = signal[start + i]
                val b = signal[start + i + lag]
                corr += a * b
                energyLag += b * b
            }
            val denom = sqrt(energy0 * energyLag)
            if (denom > 1e-8) {
                val normCorr = corr / denom
                if (normCorr > bestNormCorr) {
                    bestNormCorr = normCorr
                    bestLag = lag
                }
            }
        }
        return if (bestLag > 0 && bestNormCorr >= 0.40) {
            SAMPLE_RATE.toFloat() / bestLag.toFloat()
        } else {
            null
        }
    }

    private fun l2NormalizeInPlace(vec: FloatArray) {
        var sumSq = 0.0
        for (v in vec) sumSq += v * v
        val norm = sqrt(sumSq)
        if (norm > 1e-8) {
            for (i in vec.indices) {
                vec[i] = (vec[i] / norm).toFloat()
            }
        }
    }

    private fun buildMelFilterbank(): Array<FloatArray> {
        val numBins = FFT_SIZE / 2 + 1
        val lowMel = hzToMel(100.0)
        val highMel = hzToMel(7600.0)
        val melPoints = DoubleArray(NUM_MEL_FILTERS + 2) { i ->
            lowMel + (highMel - lowMel) * i / (NUM_MEL_FILTERS + 1)
        }
        val binIndices = IntArray(NUM_MEL_FILTERS + 2) { i ->
            val hz = melToHz(melPoints[i])
            ((FFT_SIZE + 1) * hz / SAMPLE_RATE).toInt().coerceIn(0, numBins - 1)
        }

        return Array(NUM_MEL_FILTERS) { m ->
            val filter = FloatArray(numBins)
            val left = binIndices[m]
            val center = binIndices[m + 1]
            val right = binIndices[m + 2]
            if (center > left) {
                for (k in left until center) {
                    filter[k] = ((k - left).toDouble() / (center - left)).toFloat()
                }
            }
            if (right > center) {
                for (k in center..right) {
                    filter[k] = ((right - k).toDouble() / (right - center)).toFloat()
                }
            }
            filter
        }
    }

    private fun hzToMel(hz: Double): Double = 2595.0 * log10(1.0 + hz / 700.0)

    private fun melToHz(mel: Double): Double = 700.0 * (10.0.pow(mel / 2595.0) - 1.0)

    private fun fftInPlace(real: DoubleArray, imag: DoubleArray) {
        val n = real.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = real[i]
                val ti = imag[i]
                real[i] = real[j]
                imag[i] = imag[j]
                real[j] = tr
                imag[j] = ti
            }
        }

        var len = 2
        while (len <= n) {
            val ang = -2.0 * PI / len
            val wLenReal = cos(ang)
            val wLenImag = sin(ang)
            var i = 0
            while (i < n) {
                var wReal = 1.0
                var wImag = 0.0
                for (k in 0 until len / 2) {
                    val uR = real[i + k]
                    val uI = imag[i + k]
                    val vR = real[i + k + len / 2] * wReal - imag[i + k + len / 2] * wImag
                    val vI = real[i + k + len / 2] * wImag + imag[i + k + len / 2] * wReal
                    real[i + k] = uR + vR
                    imag[i + k] = uI + vI
                    real[i + k + len / 2] = uR - vR
                    imag[i + k + len / 2] = uI - vI
                    val nextWR = wReal * wLenReal - wImag * wLenImag
                    wImag = wReal * wLenImag + wImag * wLenReal
                    wReal = nextWR
                }
                i += len
            }
            len = len shl 1
        }
    }
}
