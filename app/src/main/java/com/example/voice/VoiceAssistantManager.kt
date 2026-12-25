package com.example.voice

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

private const val TAG = "VoiceAssistantManager"

class VoiceAssistantManager(
    private val context: Context,
    private val onSpeechResult: (String) -> Unit,
    private val onSpeechError: (String) -> Unit,
    private val onListeningFinished: () -> Unit = {}
) : TextToSpeech.OnInitListener {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ptBrLocale = Locale.forLanguageTag("pt-BR")
    private val ttsDuckFocus = TtsDuckFocusHandle()

    private var tts: TextToSpeech? = TextToSpeech(appContext, this)
    private var speechRecognizer: SpeechRecognizer? = null

    @Volatile
    private var preserveMusicPlayback = true
    private var pendingMediaSnapshot: ActiveMediaSnapshot? = null
    private var pendingRestoreRunnable: Runnable? = null
    private var pendingOnlineFallbackRetry = false
    private var pendingBusyRetry = false

    private val _isTtsReady = MutableStateFlow(false)
    val isTtsReady: StateFlow<Boolean> = _isTtsReady.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

    private val _rmsLevel = MutableStateFlow(0f)
    val rmsLevel: StateFlow<Float> = _rmsLevel.asStateFlow()

    val isSpeechRecognitionAvailable: Boolean
        get() = SpeechRecognizer.isRecognitionAvailable(appContext)

    fun setPreserveMusicPlayback(enabled: Boolean) {
        preserveMusicPlayback = enabled
        if (!enabled) {
            cancelPendingMusicRestore()
            pendingMediaSnapshot = null
        }
    }

    fun suppressNextMusicRestore() {
        cancelPendingMusicRestore()
        pendingMediaSnapshot = null
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val engine = tts ?: return
            engine.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            val langResult = engine.setLanguage(ptBrLocale)
            if (langResult == TextToSpeech.LANG_MISSING_DATA ||
                langResult == TextToSpeech.LANG_NOT_SUPPORTED
            ) {
                Log.w(TAG, "pt-BR TTS not available; falling back to default locale")
                engine.language = Locale.getDefault()
            }
            engine.setSpeechRate(1.0f)
            engine.setPitch(1.0f)
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    _isSpeaking.value = true
                }

                override fun onDone(utteranceId: String?) {
                    _isSpeaking.value = false
                    ttsDuckFocus.abandon(appContext)
                    mainHandler.post {
                        scheduleMusicRestore(delayMs = 180L)
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    _isSpeaking.value = false
                    ttsDuckFocus.abandon(appContext)
                    mainHandler.post {
                        scheduleMusicRestore(delayMs = 180L)
                    }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    _isSpeaking.value = false
                    ttsDuckFocus.abandon(appContext)
                    mainHandler.post {
                        scheduleMusicRestore(delayMs = 180L)
                    }
                }
            })
            _isTtsReady.value = true
        } else {
            Log.e(TAG, "TextToSpeech init failed with status=$status")
            _isTtsReady.value = false
        }
    }

    fun speak(text: String) {
        val engine = tts ?: return
        if (!_isTtsReady.value || text.isBlank()) return
        val cleanText = text
            .replace("**", "")
            .replace("*", "")
            .replace("`", "")
        cancelPendingMusicRestore()
        ttsDuckFocus.request(appContext)
        val utteranceId = UUID.randomUUID().toString()
        val result = engine.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        if (result == TextToSpeech.ERROR) {
            ttsDuckFocus.abandon(appContext)
            scheduleMusicRestore(delayMs = 180L)
        }
    }

    fun stopSpeaking() {
        tts?.stop()
        _isSpeaking.value = false
        ttsDuckFocus.abandon(appContext)
        scheduleMusicRestore(delayMs = 180L)
    }

    fun startListening(
        preferOffline: Boolean = false,
        allowOnlineFallback: Boolean = !preferOffline
    ) {
        if (!isSpeechRecognitionAvailable) {
            onSpeechError("Reconhecimento de voz não disponível neste dispositivo.")
            return
        }

        cancelPendingMusicRestore()
        val currentSnapshot = if (preserveMusicPlayback) {
            MusicPlaybackPreserver.captureSnapshot(appContext)
        } else {
            null
        }
        tts?.stop()
        _isSpeaking.value = false
        ttsDuckFocus.abandon(appContext)
        destroyRecognizer()
        pendingMediaSnapshot = currentSnapshot
        pendingOnlineFallbackRetry = preferOffline && allowOnlineFallback
        pendingBusyRetry = true

        val recognizer = try {
            SpeechRecognizer.createSpeechRecognizer(appContext)
        } catch (e: Exception) {
            Log.e(TAG, "createSpeechRecognizer failed", e)
            onSpeechError("Serviço de reconhecimento de voz indisponível.")
            onListeningFinished()
            return
        }
        speechRecognizer = recognizer

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                _isListening.value = true
                _partialTranscript.value = ""
            }

            override fun onBeginningOfSpeech() = Unit

            override fun onRmsChanged(rmsdB: Float) {
                val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                _rmsLevel.value = normalized
            }

            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                _rmsLevel.value = 0f
            }

            override fun onError(error: Int) {
                _isListening.value = false
                _rmsLevel.value = 0f
                val salvagedPartial = _partialTranscript.value.trim()
                _partialTranscript.value = ""
                destroyRecognizer()

                if (salvagedPartial.isNotEmpty() &&
                    (error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT || error == SpeechRecognizer.ERROR_NO_MATCH)
                ) {
                    onSpeechResult(salvagedPartial)
                    scheduleMusicRestore(delayMs = 420L)
                    onListeningFinished()
                    return
                }

                // Error 12/13 (offline language not available) or network: auto-retry online once if allowed
                if ((error == 12 || error == 13 || error == SpeechRecognizer.ERROR_NETWORK ||
                        error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT) && pendingOnlineFallbackRetry
                ) {
                    pendingOnlineFallbackRetry = false
                    mainHandler.postDelayed({
                        startListening(preferOffline = false, allowOnlineFallback = false)
                    }, 120L)
                    return
                }

                if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY && pendingBusyRetry) {
                    pendingBusyRetry = false
                    mainHandler.postDelayed({
                        startListening(preferOffline = false, allowOnlineFallback = false)
                    }, 220L)
                    return
                }

                val message = when (error) {
                    SpeechRecognizer.ERROR_AUDIO -> "Erro ao capturar áudio do microfone."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                        "Permissão de microfone necessária."
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                        "Sem conexão para reconhecimento online. Tente novamente ou digite abaixo."
                    SpeechRecognizer.ERROR_NO_MATCH ->
                        "Não entendi o que você disse. Tente novamente."
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                        "Nenhuma fala detectada. Tente novamente."
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                        "Reconhecimento ocupado. Aguarde um instante."
                    else -> "Não foi possível ouvir. Tente novamente."
                }
                if (error != SpeechRecognizer.ERROR_CLIENT) {
                    onSpeechError(message)
                }
                scheduleMusicRestore(delayMs = 300L)
                onListeningFinished()
            }

            override fun onResults(results: Bundle?) {
                _isListening.value = false
                _rmsLevel.value = 0f
                val salvagedPartial = _partialTranscript.value.trim()
                _partialTranscript.value = ""
                destroyRecognizer()
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val transcript = matches?.firstOrNull()?.trim().orEmpty().ifBlank { salvagedPartial }
                if (transcript.isNotEmpty()) {
                    onSpeechResult(transcript)
                    scheduleMusicRestore(delayMs = 420L)
                } else {
                    onSpeechError("Não entendi o que você disse. Tente novamente.")
                    scheduleMusicRestore(delayMs = 300L)
                }
                onListeningFinished()
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    .orEmpty()
                if (partial.isNotBlank()) {
                    _partialTranscript.value = partial
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "pt-BR")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            if (preferOffline) {
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
        }

        _isListening.value = true
        try {
            recognizer.startListening(intent)
        } catch (e: Exception) {
            _isListening.value = false
            destroyRecognizer()
            Log.e(TAG, "SpeechRecognizer.startListening failed", e)
            onSpeechError("Não foi possível iniciar o microfone de reconhecimento.")
            onListeningFinished()
        }
    }

    fun stopListening() {
        _isListening.value = false
        _rmsLevel.value = 0f
        speechRecognizer?.stopListening()
        scheduleMusicRestore(delayMs = 950L)
        onListeningFinished()
    }

    private fun scheduleMusicRestore(delayMs: Long) {
        cancelPendingMusicRestore()
        val snapshot = pendingMediaSnapshot ?: return
        if (!preserveMusicPlayback || !snapshot.wasPlaying) {
            pendingMediaSnapshot = null
            return
        }
        val runnable = Runnable {
            pendingRestoreRunnable = null
            if (_isListening.value || _isSpeaking.value) {
                return@Runnable
            }
            val current = pendingMediaSnapshot ?: return@Runnable
            pendingMediaSnapshot = null
            MusicPlaybackPreserver.restorePlaybackIfNeeded(appContext, current)
        }
        pendingRestoreRunnable = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    private fun cancelPendingMusicRestore() {
        pendingRestoreRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRestoreRunnable = null
    }

    private fun destroyRecognizer() {
        try {
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
        speechRecognizer = null
    }

    fun release() {
        cancelPendingMusicRestore()
        pendingMediaSnapshot = null
        destroyRecognizer()
        tts?.stop()
        tts?.shutdown()
        tts = null
        ttsDuckFocus.abandon(appContext)
    }
}
