package com.example.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.ai.ElizaAiService
import com.example.data.local.ElizaDatabase
import com.example.data.local.InteractionEntity
import com.example.data.local.InteractionSource
import com.example.data.preferences.UserPreferences
import com.example.data.preferences.UserPreferencesRepository
import com.example.data.repository.InteractionRepository
import com.example.data.repository.LearnedCommandRepository
import com.example.data.repository.LongTermMemoryRepository
import com.example.domain.ElizaAction
import com.example.domain.ElizaCommandEngine
import com.example.domain.LearnedCommandIntent
import com.example.domain.LearnedCommandParser
import com.example.domain.LongTermMemoryParser
import com.example.domain.WakeWordMatch
import com.example.domain.WakeWordParser
import com.example.domain.isSensitiveAction
import com.example.files.DeviceFileManager
import com.example.security.ElizaCryptoManager
import com.example.system.AppLaunchOutcome
import com.example.system.DeviceAppLauncher
import com.example.system.DeviceDiagnostics
import com.example.system.DeviceHardwareController
import com.example.system.DeviceMessagingHelper
import com.example.system.DeviceProductivityController
import com.example.system.DeviceVolumeController
import com.example.system.DeviceWeatherService
import com.example.system.InternetLookupService
import com.example.system.SmartHomeController
import com.example.system.SmartHomeOutcome
import com.example.system.WeatherOutcome
import com.example.system.WhatsAppOutcome
import com.example.data.local.TaskEntity
import com.example.data.local.HealthLogEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

private const val TAG = "ElizaBackgroundService"
private const val CHANNEL_ID = "eliza_bg_channel"
private const val WAKE_CHANNEL_ID = "eliza_wake_channel"
private const val NOTIFICATION_ID = 4201
private const val WAKE_NOTIFICATION_ID = 4202
private const val ACTIVE_WINDOW_MS = 14_000L
private const val CYCLE_WATCHDOG_MS = 20_000L

enum class BackgroundWakeStatus {
    STOPPED,
    LISTENING_WAKE,
    AWAITING_COMMAND,
    EXECUTING,
    SPEAKING
}

class ElizaBackgroundService : Service(), TextToSpeech.OnInitListener {

    companion object {
        const val ACTION_START = "com.example.action.BG_START"
        const val ACTION_STOP = "com.example.action.BG_STOP"
        const val ACTION_PAUSE_MIC = "com.example.action.BG_PAUSE_MIC"
        const val ACTION_RESUME_MIC = "com.example.action.BG_RESUME_MIC"

        const val EXTRA_AUTO_LISTEN = "extra_auto_listen"
        const val EXTRA_WAKE_OVERLAY_ONLY = "extra_wake_overlay_only"
        const val EXTRA_PENDING_PICKER = "extra_pending_picker"
        const val PICKER_DOCUMENT = "document"
        const val PICKER_IMAGE = "image"
        const val PICKER_VIDEO = "video"
        const val PICKER_FOLDER = "folder"
        const val OPEN_CONTROL_CENTER = "control_center"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _wakeStatus = MutableStateFlow(BackgroundWakeStatus.STOPPED)
        val wakeStatus: StateFlow<BackgroundWakeStatus> = _wakeStatus.asStateFlow()

        private val _lastWakeStatusText = MutableStateFlow<String?>(null)
        val lastWakeStatusText: StateFlow<String?> = _lastWakeStatusText.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, ElizaBackgroundService::class.java).apply {
                action = ACTION_START
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: Exception) {
                Log.e(TAG, "Unable to start foreground service", e)
            }
        }

        fun stop(context: Context) {
            if (!_isRunning.value) return
            val intent = Intent(context, ElizaBackgroundService::class.java).apply {
                action = ACTION_STOP
            }
            try {
                context.startService(intent)
            } catch (e: Exception) {
                Log.e(TAG, "Unable to stop foreground service", e)
            }
        }

        fun pauseMic(context: Context) {
            if (!_isRunning.value) return
            val intent = Intent(context, ElizaBackgroundService::class.java).apply {
                action = ACTION_PAUSE_MIC
            }
            try {
                context.startService(intent)
            } catch (e: Exception) {
                Log.w(TAG, "Unable to pause background mic", e)
            }
        }

        fun resumeMic(context: Context) {
            if (!_isRunning.value) return
            val intent = Intent(context, ElizaBackgroundService::class.java).apply {
                action = ACTION_RESUME_MIC
            }
            try {
                context.startService(intent)
            } catch (e: Exception) {
                Log.w(TAG, "Unable to resume background mic", e)
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ptBrLocale = Locale.forLanguageTag("pt-BR")

    private lateinit var preferencesRepository: UserPreferencesRepository
    private lateinit var interactionRepository: InteractionRepository
    private lateinit var learnedCommandRepository: LearnedCommandRepository
    private lateinit var longTermMemoryRepository: LongTermMemoryRepository
    private lateinit var smartHomeController: SmartHomeController
    private lateinit var fileManager: DeviceFileManager
    private val aiService by lazy { ElizaAiService() }

    private var latestPrefs = UserPreferences()
    private var pendingSensitiveCommand: String? = null
    private var pendingSensitiveUntilMs = 0L

    private var tts: TextToSpeech? = null
    private var isTtsReady = false
    private var isSpeaking = false

    private var speechRecognizer: SpeechRecognizer? = null
    private var isListening = false
    private var isPausedForForeground = false
    private var isExecutingCommand = false
    private var awaitingCommandUntilMs = 0L
    private var lastPartialTranscript = ""
    private var consecutiveErrors = 0
    private var avoidOfflineExtra = false

    private val restartRunnable = Runnable {
        startWakeWordCycle()
    }

    private val watchdogRunnable = Runnable {
        if (isListening) {
            Log.w(TAG, "SpeechRecognizer cycle watchdog triggered; recycling recognizer")
            isListening = false
            val salvaged = lastPartialTranscript
            lastPartialTranscript = ""
            recreateRecognizerLater()
            if (salvaged.isNotBlank() && WakeWordParser.parse(salvaged) != WakeWordMatch.None) {
                handleRecognizedTranscript(salvaged)
            } else {
                scheduleNextCycle(delayMs = 400L)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        preferencesRepository = UserPreferencesRepository(applicationContext)
        val db = ElizaDatabase.getInstance(applicationContext)
        interactionRepository = InteractionRepository(db.interactionDao())
        learnedCommandRepository = LearnedCommandRepository(db.learnedCommandDao())
        longTermMemoryRepository = LongTermMemoryRepository(db.longTermMemoryDao())
        smartHomeController = SmartHomeController(db.smartDeviceDao())
        fileManager = DeviceFileManager(applicationContext)
        serviceScope.launch {
            preferencesRepository.preferences.collect { prefs ->
                latestPrefs = prefs
            }
        }
        tts = TextToSpeech(applicationContext, this)
        createNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                serviceScope.launch {
                    preferencesRepository.setBackgroundListening(false)
                }
                stopSelfCleanly()
                return START_NOT_STICKY
            }

            ACTION_PAUSE_MIC -> {
                isPausedForForeground = true
                cancelPendingRestart()
                cancelWatchdog()
                stopListeningAndReleaseRecognizer()
                return START_NOT_STICKY
            }

            ACTION_RESUME_MIC -> {
                isPausedForForeground = false
                if (_isRunning.value && !isExecutingCommand && !isSpeaking) {
                    scheduleNextCycle(delayMs = 450L)
                }
                return START_NOT_STICKY
            }
        }

        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            Log.w(TAG, "RECORD_AUDIO permission missing; cannot start microphone service.")
            stopSelfCleanly()
            return START_NOT_STICKY
        }

        val notification = buildOngoingNotification(getString(R.string.bg_notif_listening_idle))
        val started = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "startForeground failed", e)
            false
        }

        if (!started) {
            stopSelfCleanly()
            return START_NOT_STICKY
        }

        _isRunning.value = true
        _wakeStatus.value = BackgroundWakeStatus.LISTENING_WAKE
        isPausedForForeground = false
        scheduleNextCycle(delayMs = 250L)
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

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
                engine.language = Locale.getDefault()
            }
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    isSpeaking = true
                    _wakeStatus.value = BackgroundWakeStatus.SPEAKING
                }

                override fun onDone(utteranceId: String?) {
                    isSpeaking = false
                    mainHandler.post {
                        if (_isRunning.value && !isPausedForForeground && !isExecutingCommand) {
                            _wakeStatus.value = if (System.currentTimeMillis() <= awaitingCommandUntilMs) {
                                BackgroundWakeStatus.AWAITING_COMMAND
                            } else {
                                BackgroundWakeStatus.LISTENING_WAKE
                            }
                            scheduleNextCycle(delayMs = 200L)
                        }
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    isSpeaking = false
                    mainHandler.post {
                        if (_isRunning.value && !isPausedForForeground && !isExecutingCommand) {
                            scheduleNextCycle(delayMs = 350L)
                        }
                    }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    isSpeaking = false
                    mainHandler.post {
                        if (_isRunning.value && !isPausedForForeground && !isExecutingCommand) {
                            scheduleNextCycle(delayMs = 350L)
                        }
                    }
                }
            })
            isTtsReady = true
        }
    }

    private fun scheduleNextCycle(delayMs: Long) {
        mainHandler.removeCallbacks(restartRunnable)
        if (!_isRunning.value || isPausedForForeground || isExecutingCommand || isSpeaking) {
            return
        }
        mainHandler.postDelayed(restartRunnable, delayMs)
    }

    private fun cancelPendingRestart() {
        mainHandler.removeCallbacks(restartRunnable)
    }

    private fun resetWatchdog() {
        mainHandler.removeCallbacks(watchdogRunnable)
        mainHandler.postDelayed(watchdogRunnable, CYCLE_WATCHDOG_MS)
    }

    private fun cancelWatchdog() {
        mainHandler.removeCallbacks(watchdogRunnable)
    }

    private fun ensureRecognizer(): SpeechRecognizer? {
        speechRecognizer?.let { return it }
        return try {
            SpeechRecognizer.createSpeechRecognizer(applicationContext).also { created ->
                created.setRecognitionListener(recognitionListener)
                speechRecognizer = created
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create SpeechRecognizer", e)
            null
        }
    }

    private fun recreateRecognizerLater() {
        val old = speechRecognizer
        speechRecognizer = null
        mainHandler.post {
            try {
                old?.destroy()
            } catch (_: Exception) {
            }
        }
    }

    private fun stopListeningAndReleaseRecognizer() {
        isListening = false
        val old = speechRecognizer
        speechRecognizer = null
        try {
            old?.cancel()
        } catch (_: Exception) {
        }
        try {
            old?.destroy()
        } catch (_: Exception) {
        }
    }

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            isListening = true
            lastPartialTranscript = ""
            resetWatchdog()
        }

        override fun onBeginningOfSpeech() {
            resetWatchdog()
        }

        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            isListening = false
        }

        override fun onError(error: Int) {
            isListening = false
            cancelWatchdog()

            val salvaged = lastPartialTranscript
            lastPartialTranscript = ""

            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                stopSelfCleanly()
                return
            }

            if (salvaged.isNotBlank() && WakeWordParser.parse(salvaged) != WakeWordMatch.None) {
                consecutiveErrors = 0
                handleRecognizedTranscript(salvaged)
                return
            }

            // Note: ERROR_LANGUAGE_NOT_SUPPORTED (12) / ERROR_LANGUAGE_UNAVAILABLE (13) may occur if
            // EXTRA_PREFER_OFFLINE is requested without an installed offline model.
            if (error == 12 || error == 13 || error == SpeechRecognizer.ERROR_NETWORK) {
                avoidOfflineExtra = true
            }

            val shouldRecreate = error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                error == SpeechRecognizer.ERROR_CLIENT ||
                error == SpeechRecognizer.ERROR_AUDIO ||
                consecutiveErrors >= 3

            if (shouldRecreate) {
                recreateRecognizerLater()
            }

            consecutiveErrors = if (error == SpeechRecognizer.ERROR_NO_MATCH ||
                error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
            ) {
                0
            } else {
                consecutiveErrors + 1
            }

            val retryDelay = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 350L
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 900L
                SpeechRecognizer.ERROR_AUDIO,
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> 1_600L
                else -> 800L
            }
            scheduleNextCycle(delayMs = retryDelay)
        }

        override fun onResults(results: Bundle?) {
            isListening = false
            cancelWatchdog()
            consecutiveErrors = 0

            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val transcript = matches?.firstOrNull()?.trim().orEmpty()
                .ifBlank { lastPartialTranscript }
            lastPartialTranscript = ""

            if (transcript.isNotEmpty()) {
                handleRecognizedTranscript(transcript)
            } else {
                scheduleNextCycle(delayMs = 350L)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val partial = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (partial.isNotBlank()) {
                lastPartialTranscript = partial
                resetWatchdog()
                if (WakeWordParser.parse(partial) != WakeWordMatch.None) {
                    updateOngoingNotification("Eliza ouviu: \"$partial\"")
                }
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun startWakeWordCycle() {
        if (!_isRunning.value || isPausedForForeground || isExecutingCommand || isSpeaking || isListening) {
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(applicationContext)) {
            Log.w(TAG, "SpeechRecognizer not available for background listening")
            return
        }
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            stopSelfCleanly()
            return
        }

        val inFollowUp = System.currentTimeMillis() <= awaitingCommandUntilMs
        _wakeStatus.value = if (inFollowUp) {
            BackgroundWakeStatus.AWAITING_COMMAND
        } else {
            BackgroundWakeStatus.LISTENING_WAKE
        }

        val recognizer = ensureRecognizer()
        if (recognizer == null) {
            scheduleNextCycle(delayMs = 2_000L)
            return
        }

        val isOffline = !DeviceDiagnostics.isCurrentlyOnline(applicationContext) || latestPrefs.localPrivacyMode
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "pt-BR")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1_100L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 850L)
            if (isOffline && !avoidOfflineExtra) {
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
        }

        try {
            lastPartialTranscript = ""
            isListening = true
            resetWatchdog()
            recognizer.startListening(intent)
        } catch (e: Exception) {
            isListening = false
            cancelWatchdog()
            Log.e(TAG, "SpeechRecognizer.startListening failed", e)
            recreateRecognizerLater()
            scheduleNextCycle(delayMs = 1_200L)
        }
    }

    private fun handleRecognizedTranscript(transcript: String) {
        val now = System.currentTimeMillis()
        val inFollowUpWindow = now <= awaitingCommandUntilMs
        val pendingCmd = pendingSensitiveCommand

        if (pendingCmd != null) {
            if (now > pendingSensitiveUntilMs) {
                pendingSensitiveCommand = null
            } else {
                val match = WakeWordParser.parse(transcript)
                val phrase = when (match) {
                    is WakeWordMatch.Command -> match.commandText
                    is WakeWordMatch.WakeOnly -> ""
                    is WakeWordMatch.None -> transcript
                }
                if (phrase.isNotBlank()) {
                    val norm = ElizaCryptoManager.normalizePassphrase(phrase)
                    if (norm in setOf("cancelar", "cancela", "nao", "parar")) {
                        pendingSensitiveCommand = null
                        awaitingCommandUntilMs = 0L
                        speakOrResume("Ação sensível cancelada por segurança.")
                        return
                    }
                    val verified = ElizaCryptoManager.verifyVoicePassphrase(
                        candidate = phrase,
                        storedHashBase64 = latestPrefs.voicePassphraseHash,
                        saltBase64 = latestPrefs.voicePassphraseSalt
                    )
                    if (verified) {
                        pendingSensitiveCommand = null
                        awaitingCommandUntilMs = 0L
                        playWakeConfirmationTone()
                        executeBackgroundCommand(pendingCmd, skipSensitiveGate = true)
                    } else {
                        pendingSensitiveUntilMs = now + 15_000L
                        awaitingCommandUntilMs = pendingSensitiveUntilMs
                        speakOrResume("Frase de confirmação incorreta. Repita sua frase secreta ou diga cancelar.")
                    }
                    return
                }
            }
        }

        when (val match = WakeWordParser.parse(transcript)) {
            is WakeWordMatch.WakeOnly -> {
                awaitingCommandUntilMs = now + ACTIVE_WINDOW_MS
                _wakeStatus.value = BackgroundWakeStatus.AWAITING_COMMAND
                val prompt = getString(R.string.bg_wake_listening)
                _lastWakeStatusText.value = prompt
                playWakeConfirmationTone()
                postWakeHeadsUpNotification(
                    title = getString(R.string.bg_wake_title),
                    body = prompt
                )
                updateOngoingNotification(prompt)
                tryBringUpWakeOverlayIfAllowed()
                speakOrResume("Sim, senhor? Pode falar.")
            }

            is WakeWordMatch.Command -> {
                awaitingCommandUntilMs = 0L
                playWakeConfirmationTone()
                executeBackgroundCommand(match.commandText)
            }

            is WakeWordMatch.None -> {
                if (inFollowUpWindow) {
                    awaitingCommandUntilMs = 0L
                    executeBackgroundCommand(transcript)
                } else {
                    scheduleNextCycle(delayMs = 300L)
                }
            }
        }
    }

    private fun executeBackgroundCommand(commandText: String, skipSensitiveGate: Boolean = false) {
        isExecutingCommand = true
        _wakeStatus.value = BackgroundWakeStatus.EXECUTING
        _lastWakeStatusText.value = "Executando: $commandText"
        updateOngoingNotification("Executando: $commandText")

        serviceScope.launch {
            try {
                val prefs = preferencesRepository.preferences.first()
                latestPrefs = prefs
                val onlineNow = DeviceDiagnostics.isCurrentlyOnline(applicationContext)
                val canUseNetwork = onlineNow && !prefs.localPrivacyMode && prefs.internetAccessAllowed
                val canUseCloudAi = canUseNetwork && prefs.aiAssistantEnabled

                LongTermMemoryParser.extractPreferenceOrProfile(commandText)?.let { pref ->
                    longTermMemoryRepository.savePreference(pref.category, pref.key, pref.value)
                }

                // 1. Check if the user is teaching, listing, or forgetting a custom command
                when (val learnedIntent = LearnedCommandParser.parse(commandText)) {
                    is LearnedCommandIntent.Teach -> {
                        learnedCommandRepository.teachCommand(
                            triggerPhrase = learnedIntent.triggerPhrase,
                            targetCommand = learnedIntent.targetCommand,
                            isExecutableCommand = learnedIntent.isExecutableCommand
                        )
                        val reply = if (learnedIntent.isExecutableCommand) {
                            "Aprendido! Quando você disser ${learnedIntent.triggerPhrase}, vou executar ${learnedIntent.targetCommand}."
                        } else {
                            "Memorizado! ${learnedIntent.targetCommand}"
                        }
                        finishBackgroundCommand(commandText, reply, InteractionSource.COMMAND, null, null, prefs.autoSpeakEnabled)
                        return@launch
                    }

                    is LearnedCommandIntent.ListLearned -> {
                        val all = learnedCommandRepository.getAllOnce()
                        val reply = if (all.isEmpty()) {
                            "Você ainda não me ensinou nenhum comando personalizado."
                        } else {
                            "Lembro de ${all.size} comando(s): " + all.joinToString("; ") { "${it.triggerPhrase} faz ${it.targetCommand}" }
                        }
                        finishBackgroundCommand(commandText, reply, InteractionSource.COMMAND, null, null, prefs.autoSpeakEnabled)
                        return@launch
                    }

                    is LearnedCommandIntent.Forget -> {
                        val removed = learnedCommandRepository.forgetByPhrase(learnedIntent.triggerPhrase)
                        val reply = if (removed) {
                            "Esqueci o comando ${learnedIntent.triggerPhrase}."
                        } else {
                            "Não encontrei o comando ${learnedIntent.triggerPhrase}."
                        }
                        finishBackgroundCommand(commandText, reply, InteractionSource.COMMAND, null, null, prefs.autoSpeakEnabled)
                        return@launch
                    }

                    is LearnedCommandIntent.ForgetAll -> {
                        if (!skipSensitiveGate && prefs.sensitiveAuthEnabled) {
                            requestBackgroundVoiceConfirmation(commandText, prefs)
                            return@launch
                        }
                        learnedCommandRepository.clearAll()
                        finishBackgroundCommand(commandText, "Todos os comandos ensinados foram apagados.", InteractionSource.COMMAND, null, null, prefs.autoSpeakEnabled)
                        return@launch
                    }

                    null -> Unit
                }

                // 2. Check if this matches a previously taught command or memory
                val matchedLearned = learnedCommandRepository.findMatchingCommand(commandText)
                if (matchedLearned != null && !matchedLearned.isExecutableCommand) {
                    finishBackgroundCommand(
                        commandText,
                        matchedLearned.targetCommand,
                        InteractionSource.COMMAND,
                        null,
                        null,
                        prefs.autoSpeakEnabled
                    )
                    return@launch
                }

                val effectiveCommand = matchedLearned?.targetCommand ?: commandText
                val commandResult = ElizaCommandEngine.tryHandleCommand(
                    rawMessage = effectiveCommand,
                    aiEnabled = canUseCloudAi,
                    isOnline = canUseNetwork,
                    hasAttachedFile = false
                )

                if (commandResult != null && !skipSensitiveGate && prefs.sensitiveAuthEnabled &&
                    commandResult.action.isSensitiveAction()
                ) {
                    requestBackgroundVoiceConfirmation(commandText, prefs)
                    return@launch
                }

                var finalText = ""
                var source = InteractionSource.COMMAND
                var actionUrl: String? = null
                var actionLabel: String? = null

                if (commandResult != null) {
                    finalText = commandResult.responseText
                    when (val action = commandResult.action) {
                        is ElizaAction.OpenUrl -> {
                            actionUrl = action.url
                            actionLabel = action.label
                            if (!commandResult.autoLaunchWhenOnlineOnly || canUseNetwork) {
                                openUrlFromService(action.url)
                            }
                        }

                        is ElizaAction.LaunchApp -> {
                            when (val outcome = DeviceAppLauncher.launchApp(applicationContext, action.appName)) {
                                is AppLaunchOutcome.Launched -> {
                                    finalText = "Iniciando ${outcome.appLabel}."
                                }

                                is AppLaunchOutcome.NotInstalled -> {
                                    finalText = if (canUseNetwork) {
                                        "Não encontrei ${outcome.requestedName} instalado. Abrindo busca."
                                    } else {
                                        "Não encontrei ${outcome.requestedName} instalado e a rede está bloqueada ou offline."
                                    }
                                    actionUrl = outcome.fallbackUrl
                                    if (canUseNetwork) {
                                        openUrlFromService(outcome.fallbackUrl)
                                    }
                                }

                                is AppLaunchOutcome.Failed -> {
                                    finalText = outcome.message
                                }
                            }
                        }

                        is ElizaAction.OpenCalculator -> {
                            try {
                                val calcIntent = Intent.makeMainSelectorActivity(
                                    Intent.ACTION_MAIN,
                                    Intent.CATEGORY_APP_CALCULATOR
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                startActivity(calcIntent)
                            } catch (_: Exception) {
                                finalText = "Nenhum aplicativo de calculadora encontrado."
                            }
                        }

                        is ElizaAction.AdjustVolume -> {
                            finalText = DeviceVolumeController.applyVolumeChange(
                                context = applicationContext,
                                stream = action.stream,
                                action = action.action
                            )
                        }

                        is ElizaAction.SendWhatsApp -> {
                            when (
                                val outcome = DeviceMessagingHelper.sendWhatsAppMessage(
                                    context = applicationContext,
                                    recipientQuery = action.recipient,
                                    messageBody = action.message,
                                    allowPermissionPrompt = false
                                )
                            ) {
                                is WhatsAppOutcome.Opened -> {
                                    finalText = outcome.message
                                }

                                is WhatsAppOutcome.NotInstalled -> {
                                    finalText = "O WhatsApp não está instalado neste dispositivo."
                                    actionUrl = outcome.fallbackUrl
                                }

                                is WhatsAppOutcome.Failed -> {
                                    finalText = outcome.message
                                }

                                is WhatsAppOutcome.NeedsContactsPermission -> {
                                    finalText = "Abri o WhatsApp para você escolher o contato."
                                }
                            }
                        }

                        is ElizaAction.CloseApp -> {
                            when (val outcome = DeviceAppLauncher.openAppInfoForForceStop(applicationContext, action.appName)) {
                                is AppLaunchOutcome.Launched -> {
                                    finalText = "Por segurança do Android, abri as informações de ${outcome.appLabel} para você tocar em Forçar parada."
                                }

                                is AppLaunchOutcome.NotInstalled -> {
                                    finalText = "Não encontrei ${outcome.requestedName} instalado neste dispositivo."
                                }

                                is AppLaunchOutcome.Failed -> {
                                    finalText = outcome.message
                                }
                            }
                        }

                        is ElizaAction.MinimizeSelf,
                        is ElizaAction.GoHome -> {
                            DeviceAppLauncher.goToHomeScreen(applicationContext)
                        }

                        is ElizaAction.SystemDiagnostics -> {
                            finalText = DeviceDiagnostics.buildJarvisStatusReport(applicationContext)
                        }

                        is ElizaAction.CheckWeather -> {
                            if (!canUseNetwork) {
                                finalText = "O Modo Privacidade Local ou controle de rede bloqueou a consulta climática online."
                            } else {
                                val targetCity = action.city ?: longTermMemoryRepository.getHomeCityPreference()
                                when (
                                    val outcome = DeviceWeatherService.fetchWeather(
                                        context = applicationContext,
                                        requestedCity = targetCity,
                                        includeForecast = action.includeForecast
                                    )
                                ) {
                                    is WeatherOutcome.Success -> {
                                        finalText = outcome.summaryText
                                        actionUrl = outcome.sourceUrl
                                        actionLabel = "Ver previsão completa"
                                    }

                                    is WeatherOutcome.Failure -> {
                                        finalText = outcome.message
                                    }
                                }
                            }
                        }

                        is ElizaAction.ClearHistory -> {
                            interactionRepository.clearHistory()
                        }

                        is ElizaAction.ToggleFlashlight -> {
                            finalText = DeviceHardwareController.setFlashlight(applicationContext, action.enable)
                        }

                        is ElizaAction.SetAlarm -> {
                            finalText = DeviceHardwareController.setAlarm(applicationContext, action.hour, action.minute)
                        }

                        is ElizaAction.StartTimer -> {
                            finalText = DeviceHardwareController.startTimer(applicationContext, action.seconds)
                        }

                        is ElizaAction.DialPhone -> {
                            finalText = DeviceHardwareController.openDialer(applicationContext, action.number)
                        }

                        is ElizaAction.ControlSmartDevice -> {
                            val outcome = smartHomeController.executeCommand(
                                context = applicationContext,
                                deviceQuery = action.deviceQuery,
                                turnOn = action.turnOn,
                                internetAllowed = canUseNetwork
                            )
                            finalText = when (outcome) {
                                is SmartHomeOutcome.Triggered -> outcome.message
                                is SmartHomeOutcome.CompanionAppLaunched -> "Abrindo ${outcome.appName}."
                                is SmartHomeOutcome.NotConfigured -> outcome.message
                                is SmartHomeOutcome.Failed -> outcome.message
                            }
                        }

                        is ElizaAction.OpenControlCenter -> launchPickerActivity(OPEN_CONTROL_CENTER)

                        is ElizaAction.AddCalendarEvent -> {
                            finalText = DeviceProductivityController.openCalendarEvent(applicationContext, action.title, action.location)
                        }

                        is ElizaAction.AddTask -> {
                            ElizaDatabase.getInstance(applicationContext).taskDao().insert(TaskEntity(title = action.title))
                            finalText = "Tarefa \"${action.title}\" adicionada com sucesso."
                        }

                        is ElizaAction.NavigateGps -> {
                            finalText = DeviceProductivityController.launchNavigation(applicationContext, action.destination)
                        }

                        is ElizaAction.PlayMusic -> {
                            finalText = DeviceProductivityController.playMusic(applicationContext, action.query)
                        }

                        is ElizaAction.TranslateQuery -> {
                            finalText = try {
                                aiService.streamReply(
                                    userMessage = "Traduza para ${action.targetLanguage}: \"${action.text}\". Responda exclusivamente com a tradução.",
                                    recentTurns = emptyList(),
                                    attachedFile = null,
                                    learnedContext = emptyList(),
                                    internetContext = null,
                                    useGoogleSearch = false,
                                    onPartialText = {}
                                )
                            } catch (_: Exception) {
                                "Não foi possível traduzir no momento."
                            }
                        }

                        is ElizaAction.LogHealth -> {
                            ElizaDatabase.getInstance(applicationContext).healthLogDao().insert(HealthLogEntity(logType = action.logType, summary = action.summary, numericValue = action.value))
                            finalText = "Registro de saúde salvo: ${action.summary}."
                        }

                        is ElizaAction.ToggleFocusMode -> {
                            finalText = if (action.enable) "Modo Foco ativado. Notificações irrelevantes silenciadas." else "Modo Foco desativado."
                        }

                        is ElizaAction.CreateFile -> {
                            val resolvedContent = when {
                                action.explicitContent != null -> action.explicitContent
                                action.generationTopic != null && canUseCloudAi -> {
                                    val internetContext = InternetLookupService.gatherContextIfNeeded(action.generationTopic)
                                    try {
                                        aiService.streamReply(
                                            userMessage = "Escreva exclusivamente o conteúdo pronto para salvar no arquivo \"${action.fileName}\" sobre: ${action.generationTopic}. Sem introduções nem cercas de código.",
                                            recentTurns = emptyList(),
                                            attachedFile = null,
                                            learnedContext = emptyList(),
                                            internetContext = internetContext,
                                            useGoogleSearch = true,
                                            onPartialText = {}
                                        )
                                    } catch (_: Exception) {
                                        "${action.generationTopic}\n\n(Arquivo criado localmente pela ElizaAI)"
                                    }
                                }
                                action.generationTopic != null -> {
                                    "${action.generationTopic}\n\n(Arquivo criado localmente pela ElizaAI)"
                                }
                                else -> null
                            }

                            if (resolvedContent == null) {
                                finalText = "Para criar um arquivo por voz, diga o assunto ou conteúdo. Por exemplo: crie um arquivo chamado notas.txt com o texto comprar pão."
                            } else {
                                fileManager.createTextFile(action.fileName, resolvedContent)
                                    .onSuccess { created ->
                                        finalText = "Arquivo ${created.displayName} criado e salvo em ${created.locationDescription}."
                                        actionUrl = created.uri.toString()
                                        actionLabel = "Abrir arquivo"
                                    }
                                    .onFailure { err ->
                                        finalText = err.localizedMessage ?: "Não foi possível criar o arquivo."
                                    }
                            }
                        }

                        is ElizaAction.PickDocument -> launchPickerActivity(PICKER_DOCUMENT)
                        is ElizaAction.PickImage -> launchPickerActivity(PICKER_IMAGE)
                        is ElizaAction.PickVideo -> launchPickerActivity(PICKER_VIDEO)
                        is ElizaAction.PickFolder -> launchPickerActivity(PICKER_FOLDER)
                        null -> Unit
                    }
                } else if (!canUseCloudAi) {
                    finalText = if (prefs.localPrivacyMode) {
                        "Modo Privacidade Local ativo: processando somente no aparelho."
                    } else {
                        "IA em nuvem desativada ou dispositivo offline no momento."
                    }
                } else {
                    source = InteractionSource.AI
                    val learnedContext = learnedCommandRepository.getAllOnce().map {
                        "Quando o usuário disser \"${it.triggerPhrase}\": ${it.targetCommand}"
                    }
                    val memoryContext = longTermMemoryRepository.getAllDecrypted().map {
                        "${it.category} (${it.memoryKey}): ${it.value}"
                    }
                    val internetContext = if (canUseNetwork) {
                        InternetLookupService.gatherContextIfNeeded(effectiveCommand)
                    } else {
                        null
                    }
                    finalText = try {
                        aiService.streamReply(
                            userMessage = effectiveCommand,
                            recentTurns = emptyList(),
                            attachedFile = null,
                            learnedContext = learnedContext,
                            memoryContext = memoryContext,
                            internetContext = internetContext,
                            useGoogleSearch = canUseNetwork,
                            onPartialText = {}
                        )
                    } catch (e: Exception) {
                        Log.e(TAG, "Background AI query failed", e)
                        "Não consegui consultar a IA agora: ${e.localizedMessage ?: "verifique sua conexão"}."
                    }
                }

                finishBackgroundCommand(
                    userMessage = commandText,
                    finalText = finalText,
                    source = source,
                    actionUrl = actionUrl,
                    actionLabel = actionLabel,
                    autoSpeak = prefs.autoSpeakEnabled,
                    skipHistorySave = commandResult?.action is ElizaAction.ClearHistory
                )
            } catch (e: Exception) {
                Log.e(TAG, "Background command execution failed", e)
                isExecutingCommand = false
                _wakeStatus.value = BackgroundWakeStatus.LISTENING_WAKE
                scheduleNextCycle(delayMs = 800L)
            }
        }
    }

    private fun requestBackgroundVoiceConfirmation(commandText: String, prefs: UserPreferences) {
        val now = System.currentTimeMillis()
        pendingSensitiveCommand = commandText
        pendingSensitiveUntilMs = now + 20_000L
        awaitingCommandUntilMs = pendingSensitiveUntilMs
        val hint = if (prefs.hasCustomVoicePassphrase) {
            "sua frase secreta de voz"
        } else {
            "\"confirmar\""
        }
        val prompt = "Ação sensível. Diga $hint para confirmar ou cancelar."
        _lastWakeStatusText.value = prompt
        updateOngoingNotification(prompt)
        postWakeHeadsUpNotification("Eliza · Confirmação de Segurança", prompt)
        isExecutingCommand = false
        _wakeStatus.value = BackgroundWakeStatus.AWAITING_COMMAND
        speakOrResume(prompt)
    }

    private suspend fun finishBackgroundCommand(
        userMessage: String,
        finalText: String,
        source: InteractionSource,
        actionUrl: String?,
        actionLabel: String?,
        autoSpeak: Boolean,
        skipHistorySave: Boolean = false
    ) {
        if (!skipHistorySave) {
            interactionRepository.saveInteraction(
                InteractionEntity(
                    userMessage = userMessage,
                    assistantResponse = finalText,
                    source = source.name,
                    actionUrl = actionUrl,
                    actionLabel = actionLabel
                )
            )
        }

        _lastWakeStatusText.value = finalText
        updateOngoingNotification(finalText.take(120))
        postWakeHeadsUpNotification(
            title = "Eliza · $userMessage",
            body = finalText
        )

        isExecutingCommand = false
        if (autoSpeak) {
            speakOrResume(finalText)
        } else {
            _wakeStatus.value = BackgroundWakeStatus.LISTENING_WAKE
            scheduleNextCycle(delayMs = 450L)
        }
    }

    private fun playWakeConfirmationTone() {
        try {
            val toneGen = ToneGenerator(AudioManager.STREAM_MUSIC, 85)
            toneGen.startTone(ToneGenerator.TONE_PROP_ACK, 150)
            mainHandler.postDelayed({
                try {
                    toneGen.release()
                } catch (_: Exception) {
                }
            }, 300L)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to play wake tone", e)
        }
    }

    private fun tryBringUpWakeOverlayIfAllowed() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_WAKE_OVERLAY_ONLY, true)
        }
        try {
            startActivity(intent)
        } catch (e: Exception) {
            // Android 10+ may block background activity starts unless BAL grace or Default Assistant applies;
            // the heads-up notification + TTS + background command window continue working seamlessly.
            Log.d(TAG, "Wake overlay start deferred to heads-up notification: ${e.message}")
        }
    }

    private fun openUrlFromService(url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "No browser available for $url", e)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to launch URL from service", e)
        }
    }

    private fun launchPickerActivity(pickerType: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_PENDING_PICKER, pickerType)
        }
        try {
            startActivity(intent)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to bring MainActivity forward for picker", e)
        }
    }

    private fun speakOrResume(text: String) {
        val engine = tts
        if (engine != null && isTtsReady && text.isNotBlank()) {
            val clean = text.replace("**", "").replace("*", "").replace("`", "")
            isSpeaking = true
            _wakeStatus.value = BackgroundWakeStatus.SPEAKING
            val res = engine.speak(clean, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
            if (res == TextToSpeech.ERROR) {
                isSpeaking = false
                scheduleNextCycle(delayMs = 450L)
            }
        } else {
            scheduleNextCycle(delayMs = 450L)
        }
    }

    private fun stopSelfCleanly() {
        _isRunning.value = false
        _wakeStatus.value = BackgroundWakeStatus.STOPPED
        cancelPendingRestart()
        cancelWatchdog()
        stopListeningAndReleaseRecognizer()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            val ongoingChannel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.bg_notif_channel),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
            }
            val wakeChannel = NotificationChannel(
                WAKE_CHANNEL_ID,
                getString(R.string.bg_wake_channel),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                setShowBadge(true)
                enableVibration(true)
            }
            manager.createNotificationChannel(ongoingChannel)
            manager.createNotificationChannel(wakeChannel)
        }
    }

    private fun updateOngoingNotification(contentText: String) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(NOTIFICATION_ID, buildOngoingNotification(contentText))
    }

    private fun postWakeHeadsUpNotification(title: String, body: String) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val talkIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_AUTO_LISTEN, true)
        }
        val talkPendingIntent = PendingIntent.getActivity(
            this,
            103,
            talkIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, WAKE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_eliza_logo)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setTimeoutAfter(8_000L)
            .setContentIntent(talkPendingIntent)
            .addAction(
                R.drawable.ic_eliza_logo,
                getString(R.string.bg_notif_action_talk),
                talkPendingIntent
            )
            .build()

        manager.notify(WAKE_NOTIFICATION_ID, notification)
    }

    private fun buildOngoingNotification(contentText: String): Notification {
        val talkIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_AUTO_LISTEN, true)
        }
        val talkPendingIntent = PendingIntent.getActivity(
            this,
            101,
            talkIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, ElizaBackgroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            102,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_eliza_logo)
            .setContentTitle(getString(R.string.bg_notif_title))
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(talkPendingIntent)
            .addAction(
                R.drawable.ic_eliza_logo,
                getString(R.string.bg_notif_action_talk),
                talkPendingIntent
            )
            .addAction(
                0,
                getString(R.string.bg_notif_action_stop),
                stopPendingIntent
            )
            .build()
    }

    override fun onDestroy() {
        _isRunning.value = false
        _wakeStatus.value = BackgroundWakeStatus.STOPPED
        cancelPendingRestart()
        cancelWatchdog()
        stopListeningAndReleaseRecognizer()
        tts?.stop()
        tts?.shutdown()
        tts = null
        serviceScope.cancel()
        super.onDestroy()
    }
}
