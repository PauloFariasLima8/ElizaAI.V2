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
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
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
import com.example.ai.AiOrchestrationModes
import com.example.ai.ElizaAiOrchestrator
import com.example.ai.ElizaAiService
import com.example.data.local.ElizaDatabase
import com.example.data.local.InteractionEntity
import com.example.data.local.InteractionSource
import com.example.data.preferences.UserPreferences
import com.example.data.preferences.UserPreferencesRepository
import com.example.data.repository.InteractionRepository
import com.example.data.repository.LearnedCommandRepository
import com.example.data.repository.LongTermMemoryRepository
import com.example.data.repository.VoiceProfileRepository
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
import com.example.system.AppCloseOutcome
import com.example.system.AppLaunchOutcome
import com.example.system.DeviceAppLauncher
import com.example.system.DeviceDiagnostics
import com.example.system.DeviceHardwareController
import com.example.system.DeviceMessagingHelper
import com.example.system.DeviceNavigationEngine
import com.example.system.DeviceProductivityController
import com.example.system.DeviceVolumeController
import com.example.system.DeviceWeatherService
import com.example.system.InternetLookupService
import com.example.system.NavigationOutcome
import com.example.system.NavigationRoutePlan
import com.example.system.SmartHomeController
import com.example.system.SmartHomeOutcome
import com.example.system.WeatherOutcome
import com.example.system.WhatsAppOutcome
import com.example.voice.ActiveMediaSnapshot
import com.example.voice.EnrolledVoiceCandidate
import com.example.voice.MusicPlaybackPreserver
import com.example.voice.SpeakerMatchResult
import com.example.voice.SpeakerRecognitionEngine
import com.example.voice.SpeakerVoiceRecorder
import com.example.voice.TtsDuckFocusHandle
import com.example.data.local.TaskEntity
import com.example.data.local.HealthLogEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID
import kotlin.math.sqrt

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
        const val OPEN_NOTIFICATION_ACCESS = "notification_access"
        const val OPEN_ACCESSIBILITY = "accessibility"
        const val OPEN_CAMERA_VISION = "camera_vision"
        const val OPEN_VOICE_PROFILES = "voice_profiles"
        const val OPEN_VOICE_ENROLL_OWNER = "voice_enroll_owner"
        const val OPEN_VOICE_ENROLL_GUEST = "voice_enroll_guest"
        const val OPEN_PROJECT_STUDIO = "project_studio"
        const val OPEN_CAPABILITIES_CENTER = "capabilities_center"
        const val EXTRA_CAPABILITIES_TAB = "extra_capabilities_tab"
        const val OPEN_BROWSER = "open_browser"
        const val EXTRA_BROWSER_URL = "extra_browser_url"
        const val EXTRA_BROWSER_AUTO_READ = "extra_browser_auto_read"
        const val EXTRA_CAMERA_PROMPT = "extra_camera_prompt"
        const val EXTRA_CAMERA_FRONT = "extra_camera_front"
        const val EXTRA_CAMERA_TECHNICAL_MODE = "extra_camera_technical_mode"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _isPausedForForeground = MutableStateFlow(false)
        val isPausedForForegroundFlow: StateFlow<Boolean> = _isPausedForForeground.asStateFlow()

        private val _wakeStatus = MutableStateFlow(BackgroundWakeStatus.STOPPED)
        val wakeStatus: StateFlow<BackgroundWakeStatus> = _wakeStatus.asStateFlow()

        private val _lastWakeStatusText = MutableStateFlow<String?>(null)
        val lastWakeStatusText: StateFlow<String?> = _lastWakeStatusText.asStateFlow()

        private val _backgroundRmsLevel = MutableStateFlow(0f)
        val backgroundRmsLevel: StateFlow<Float> = _backgroundRmsLevel.asStateFlow()

        @Volatile
        private var activeInstance: ElizaBackgroundService? = null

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
            val inst = activeInstance
            if (inst != null) {
                inst.mainHandler.post {
                    inst.serviceScope.launch {
                        inst.preferencesRepository.setBackgroundListening(false)
                    }
                    inst.stopSelfCleanly()
                }
                return
            }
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
            val inst = activeInstance
            if (inst != null) {
                inst.isPausedForForeground = true
                _isPausedForForeground.value = true
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    inst.pauseMicInternal()
                } else {
                    inst.mainHandler.post { inst.pauseMicInternal() }
                }
                return
            }
            val intent = Intent(context, ElizaBackgroundService::class.java).apply {
                action = ACTION_PAUSE_MIC
            }
            try {
                context.startService(intent)
            } catch (e: Exception) {
                Log.w(TAG, "Unable to pause background mic", e)
            }
        }

        suspend fun pauseMicAndAwaitRelease(context: Context, timeoutMs: Long = 650L) {
            if (!_isRunning.value) return
            pauseMic(context)
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                val inst = activeInstance ?: break
                if (!inst.isMicHeldByBackground && !inst.isListening && inst.speechRecognizer == null) {
                    break
                }
                delay(25L)
            }
        }

        fun resumeMic(context: Context) {
            if (!_isRunning.value) return
            val inst = activeInstance
            if (inst != null) {
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    inst.resumeMicInternal()
                } else {
                    inst.mainHandler.post { inst.resumeMicInternal() }
                }
                return
            }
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
    private lateinit var voiceProfileRepository: VoiceProfileRepository
    private lateinit var smartHomeController: SmartHomeController
    private lateinit var fileManager: DeviceFileManager
    private lateinit var speakerVoiceRecorder: SpeakerVoiceRecorder
    private val aiService by lazy { ElizaAiService() }
    private lateinit var aiOrchestrator: ElizaAiOrchestrator

    private var latestPrefs = UserPreferences()
    private var latestUserName: String? = null
    private var latestEnrolledVoiceCandidates: List<EnrolledVoiceCandidate> = emptyList()
    private var pendingSensitiveCommand: String? = null
    private var pendingSensitiveUntilMs = 0L
    private var pendingVoiceVerifyCommand: String? = null
    private var pendingVoiceVerifyUntilMs = 0L
    private var lastVerifiedSpeakerName: String? = null
    private var lastVerifiedSpeakerIsOwner: Boolean = true
    private var lastVerifiedSpeakerUntilMs = 0L

    private var tts: TextToSpeech? = null
    private val ttsDuckFocus = TtsDuckFocusHandle()
    private var isTtsReady = false
    private var isSpeaking = false

    private var speechRecognizer: SpeechRecognizer? = null
    private var passiveMonitorJob: Job? = null
    private var voiceVerifyJob: Job? = null
    @Volatile
    private var activePassiveRecorder: AudioRecord? = null
    @Volatile
    private var isMicHeldByBackground = false
    @Volatile
    private var isListening = false
    @Volatile
    private var isPausedForForeground = false
    private var isExecutingCommand = false
    private var awaitingCommandUntilMs = 0L
    private var lastPartialTranscript = ""
    private var consecutiveErrors = 0
    private var consecutiveEmptyWakeTriggers = 0
    private var avoidOfflineExtra = false
    private var pendingMediaSnapshot: ActiveMediaSnapshot? = null
    private var pendingRestoreRunnable: Runnable? = null
    private var lastPassivePreRollPcm: ShortArray? = null
    private var lastPassivePreRollAtMs: Long = 0L
    @Volatile
    private var activeBackgroundRoute: NavigationRoutePlan? = null

    private val restartRunnable = Runnable {
        resumeWakeEngine()
    }

    private val ttsSpeakingWatchdogRunnable = Runnable {
        if (isSpeaking) {
            Log.w(TAG, "TTS speaking watchdog expired; clearing speaking lock")
            isSpeaking = false
            ttsDuckFocus.abandon(applicationContext)
            if (_isRunning.value && !isPausedForForeground && !isExecutingCommand) {
                _wakeStatus.value = BackgroundWakeStatus.LISTENING_WAKE
                scheduleMusicRestore(delayMs = 200L)
                scheduleNextCycle(delayMs = 350L)
            }
        }
    }

    private val watchdogRunnable = Runnable {
        if (isListening) {
            Log.w(TAG, "SpeechRecognizer cycle watchdog triggered; returning to passive wake monitor")
            isListening = false
            _backgroundRmsLevel.value = 0f
            val salvaged = lastPartialTranscript
            lastPartialTranscript = ""
            recreateRecognizerLater()
            if (salvaged.isNotBlank() && WakeWordParser.parse(salvaged) != WakeWordMatch.None) {
                handleRecognizedTranscript(salvaged)
            } else {
                awaitingCommandUntilMs = 0L
                _wakeStatus.value = BackgroundWakeStatus.LISTENING_WAKE
                scheduleNextCycle(delayMs = 800L)
            }
        }
    }

    private fun pauseMicInternal() {
        isPausedForForeground = true
        _isPausedForForeground.value = true
        cancelPendingRestart()
        cancelWatchdog()
        stopPassiveWakeMonitor()
        cancelVoiceVerifyJob()
        stopListeningAndReleaseRecognizer()
    }

    private fun resumeMicInternal() {
        isPausedForForeground = false
        _isPausedForForeground.value = false
        if (_isRunning.value && !isExecutingCommand && !isSpeaking) {
            scheduleNextCycle(delayMs = 350L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        preferencesRepository = UserPreferencesRepository(applicationContext)
        val db = ElizaDatabase.getInstance(applicationContext)
        interactionRepository = InteractionRepository(db.interactionDao())
        learnedCommandRepository = LearnedCommandRepository(db.learnedCommandDao())
        longTermMemoryRepository = LongTermMemoryRepository(db.longTermMemoryDao())
        voiceProfileRepository = VoiceProfileRepository(db.voiceProfileDao())
        smartHomeController = SmartHomeController(db.smartDeviceDao())
        fileManager = DeviceFileManager(applicationContext)
        speakerVoiceRecorder = SpeakerVoiceRecorder(applicationContext)
        aiOrchestrator = ElizaAiOrchestrator(aiService, db.aiProviderDao())
        serviceScope.launch {
            preferencesRepository.preferences.collect { prefs ->
                latestPrefs = prefs
            }
        }
        serviceScope.launch {
            longTermMemoryRepository.userName.collect { name ->
                latestUserName = name
            }
        }
        serviceScope.launch {
            voiceProfileRepository.profiles.collect {
                latestEnrolledVoiceCandidates = voiceProfileRepository.getEnrolledCandidates()
            }
        }
        serviceScope.launch {
            ElizaNotificationHub.announcementEvents.collect { event ->
                if (_isRunning.value &&
                    latestPrefs.readNotificationsAloudEnabled &&
                    latestPrefs.autoSpeakEnabled &&
                    !isPausedForForeground &&
                    !isExecutingCommand
                ) {
                    val prompt = ElizaNotificationHub.buildAnnouncementPrompt(event.item, latestUserName)
                    awaitingCommandUntilMs = System.currentTimeMillis() + 18_000L
                    _wakeStatus.value = BackgroundWakeStatus.AWAITING_COMMAND
                    _lastWakeStatusText.value = prompt
                    updateOngoingNotification(prompt.take(120))
                    postWakeHeadsUpNotification(
                        title = if (event.item.isCall) "Eliza · Ligação recebida" else "Eliza · Nova mensagem",
                        body = prompt
                    )
                    stopListeningAndReleaseRecognizer()
                    speakOrResume(prompt)
                }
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
                pauseMicInternal()
                return START_NOT_STICKY
            }

            ACTION_RESUME_MIC -> {
                resumeMicInternal()
                return START_NOT_STICKY
            }
        }

        if (intent == null) {
            val shouldRun = runCatching {
                kotlinx.coroutines.runBlocking(Dispatchers.IO) {
                    preferencesRepository.preferences.first().backgroundListeningEnabled
                }
            }.getOrDefault(false)
            if (!shouldRun) {
                stopSelfCleanly()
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
        _isPausedForForeground.value = false
        scheduleNextCycle(delayMs = 250L)
        return START_STICKY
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
                    mainHandler.removeCallbacks(ttsSpeakingWatchdogRunnable)
                    isSpeaking = false
                    ttsDuckFocus.abandon(applicationContext)
                    mainHandler.post {
                        if (_isRunning.value && !isPausedForForeground && !isExecutingCommand) {
                            val inFollowUp = System.currentTimeMillis() <= awaitingCommandUntilMs
                            _wakeStatus.value = if (inFollowUp) {
                                BackgroundWakeStatus.AWAITING_COMMAND
                            } else {
                                BackgroundWakeStatus.LISTENING_WAKE
                            }
                            if (!inFollowUp) {
                                scheduleMusicRestore(delayMs = 200L)
                            }
                            scheduleNextCycle(delayMs = 200L)
                        }
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    mainHandler.removeCallbacks(ttsSpeakingWatchdogRunnable)
                    isSpeaking = false
                    ttsDuckFocus.abandon(applicationContext)
                    mainHandler.post {
                        scheduleMusicRestore(delayMs = 200L)
                        if (_isRunning.value && !isPausedForForeground && !isExecutingCommand) {
                            scheduleNextCycle(delayMs = 350L)
                        }
                    }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    mainHandler.removeCallbacks(ttsSpeakingWatchdogRunnable)
                    isSpeaking = false
                    ttsDuckFocus.abandon(applicationContext)
                    mainHandler.post {
                        scheduleMusicRestore(delayMs = 200L)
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

    private fun resumeWakeEngine() {
        if (!_isRunning.value || isPausedForForeground || isExecutingCommand || isSpeaking || isListening || voiceVerifyJob?.isActive == true) {
            return
        }
        val now = System.currentTimeMillis()
        if (pendingVoiceVerifyCommand != null && now <= pendingVoiceVerifyUntilMs) {
            startAcousticSpeakerVerifyStep()
            return
        } else if (pendingVoiceVerifyCommand != null) {
            pendingVoiceVerifyCommand = null
        }

        val inFollowUp = now <= awaitingCommandUntilMs || pendingSensitiveCommand != null
        val canUseCloudTranscribe = DeviceDiagnostics.isCurrentlyOnline(applicationContext) &&
            !latestPrefs.localPrivacyMode &&
            latestPrefs.internetAccessAllowed &&
            latestPrefs.aiAssistantEnabled
        if (inFollowUp &&
            pendingSensitiveCommand == null &&
            latestPrefs.voiceSpeakerLockEnabled &&
            latestEnrolledVoiceCandidates.isNotEmpty() &&
            canUseCloudTranscribe
        ) {
            startAcousticFollowUpCapture()
        } else if (inFollowUp) {
            startSpeechRecognizerOnce()
        } else {
            _wakeStatus.value = BackgroundWakeStatus.LISTENING_WAKE
            startPassiveWakeMonitor()
        }
    }

    private fun stopPassiveWakeMonitor() {
        passiveMonitorJob?.cancel()
        passiveMonitorJob = null
        try {
            val rec = activePassiveRecorder
            if (rec != null && rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                rec.stop()
            }
        } catch (_: Exception) {
        }
    }

    private fun cancelVoiceVerifyJob() {
        voiceVerifyJob?.cancel()
        voiceVerifyJob = null
        speakerVoiceRecorder.cancelCurrentRecording()
    }

    private fun startAcousticFollowUpCapture() {
        if (voiceVerifyJob?.isActive == true) return
        stopPassiveWakeMonitor()
        stopListeningAndReleaseRecognizer()
        _wakeStatus.value = BackgroundWakeStatus.AWAITING_COMMAND
        voiceVerifyJob = serviceScope.launch {
            try {
                val recorded = speakerVoiceRecorder.recordUtterance(
                    maxDurationMs = 7_000L,
                    minSpeechBeforeAutoStopMs = 550L,
                    silenceAutoStopMs = 1_050L,
                    preserveMusicPlayback = latestPrefs.preserveMusicPlaybackEnabled
                ) { rms ->
                    _backgroundRmsLevel.value = rms
                }
                _backgroundRmsLevel.value = 0f

                if (!_isRunning.value || isPausedForForeground) return@launch
                awaitingCommandUntilMs = 0L

                if (recorded == null || !recorded.hadClearSpeech) {
                    _wakeStatus.value = BackgroundWakeStatus.LISTENING_WAKE
                    scheduleNextCycle(delayMs = 500L)
                    return@launch
                }

                val candidates = latestEnrolledVoiceCandidates
                val ownerName = candidates.firstOrNull { it.isOwner }?.profileName ?: latestUserName
                when (val match = SpeakerRecognitionEngine.identifySpeaker(recorded.samples, candidates)) {
                    is SpeakerMatchResult.AudioTooQuiet -> {
                        _wakeStatus.value = BackgroundWakeStatus.LISTENING_WAKE
                        scheduleNextCycle(delayMs = 500L)
                    }

                    is SpeakerMatchResult.Unknown -> {
                        val denied = "Voz não reconhecida. Apenas ${ownerName ?: "o proprietário"} ou pessoas autorizadas podem enviar comandos."
                        _lastWakeStatusText.value = denied
                        updateOngoingNotification(denied.take(120))
                        speakOrResume(denied)
                    }

                    is SpeakerMatchResult.Matched -> {
                        if (!match.candidate.isAllowed) {
                            val denied = "Olá, ${match.candidate.profileName}. Reconheci sua voz, mas ${ownerName ?: "o proprietário"} ainda não permitiu seus comandos."
                            _lastWakeStatusText.value = denied
                            updateOngoingNotification(denied.take(120))
                            speakOrResume(denied)
                            return@launch
                        }

                        voiceProfileRepository.markVerified(match.candidate.id)
                        lastVerifiedSpeakerName = match.candidate.profileName
                        lastVerifiedSpeakerIsOwner = match.candidate.isOwner
                        lastVerifiedSpeakerUntilMs = System.currentTimeMillis() + 25_000L

                        val transcript = try {
                            aiService.transcribeVoiceWav(recorded.wavBytes)
                        } catch (_: Exception) {
                            ""
                        }

                        if (transcript.isBlank()) {
                            speakOrResume("Reconheci sua voz, ${match.candidate.profileName}, mas não entendi o comando.")
                        } else {
                            executeBackgroundCommand(
                                commandText = transcript,
                                skipSensitiveGate = false,
                                speakerVerifiedAlready = true,
                                spokenByOwner = match.candidate.isOwner
                            )
                        }
                    }
                }
            } finally {
                _backgroundRmsLevel.value = 0f
                voiceVerifyJob = null
            }
        }
    }

    private fun startAcousticSpeakerVerifyStep() {
        val pendingCmd = pendingVoiceVerifyCommand ?: return
        if (voiceVerifyJob?.isActive == true) return
        stopPassiveWakeMonitor()
        stopListeningAndReleaseRecognizer()
        _wakeStatus.value = BackgroundWakeStatus.AWAITING_COMMAND
        voiceVerifyJob = serviceScope.launch {
            try {
                val recorded = speakerVoiceRecorder.recordUtterance(
                    maxDurationMs = 3_800L,
                    minSpeechBeforeAutoStopMs = 550L,
                    silenceAutoStopMs = 900L,
                    preserveMusicPlayback = latestPrefs.preserveMusicPlaybackEnabled
                ) { rms ->
                    _backgroundRmsLevel.value = rms
                }
                _backgroundRmsLevel.value = 0f
                pendingVoiceVerifyCommand = null

                if (!_isRunning.value || isPausedForForeground) return@launch

                val candidates = latestEnrolledVoiceCandidates
                val ownerName = candidates.firstOrNull { it.isOwner }?.profileName ?: latestUserName
                if (recorded == null || !recorded.hadClearSpeech) {
                    speakOrResume("Não consegui confirmar sua voz. Comando bloqueado.")
                    return@launch
                }

                when (val match = SpeakerRecognitionEngine.identifySpeaker(recorded.samples, candidates)) {
                    is SpeakerMatchResult.Matched -> {
                        if (!match.candidate.isAllowed) {
                            speakOrResume("Olá, ${match.candidate.profileName}. Reconheci sua voz, mas ${ownerName ?: "o proprietário"} ainda não permitiu seus comandos.")
                        } else {
                            voiceProfileRepository.markVerified(match.candidate.id)
                            lastVerifiedSpeakerName = match.candidate.profileName
                            lastVerifiedSpeakerIsOwner = match.candidate.isOwner
                            lastVerifiedSpeakerUntilMs = System.currentTimeMillis() + 25_000L
                            executeBackgroundCommand(
                                commandText = pendingCmd,
                                skipSensitiveGate = false,
                                speakerVerifiedAlready = true,
                                spokenByOwner = match.candidate.isOwner
                            )
                        }
                    }

                    else -> {
                        speakOrResume("Voz não reconhecida. Apenas ${ownerName ?: "o proprietário"} ou pessoas autorizadas podem executar comandos.")
                    }
                }
            } finally {
                _backgroundRmsLevel.value = 0f
                voiceVerifyJob = null
            }
        }
    }

    private fun shouldSuspendAutoMicForMedia(): Boolean {
        return latestPrefs.preserveMusicPlaybackEnabled &&
            MusicPlaybackPreserver.isMusicPlaying(applicationContext)
    }

    /**
     * Passive low-overhead AudioRecord gate: stays open steadily without opening/closing SpeechRecognizer
     * in a loop, eliminating repeated mic chimes and mic indicator blinking. SpeechRecognizer only runs
     * once when sustained human speech onset is detected.
     * When video/music playback (YouTube, Instagram, Spotify, etc.) is active and media preservation is enabled,
     * the background microphone stays completely off so playback is never paused or interrupted.
     */
    private fun startPassiveWakeMonitor() {
        if (!_isRunning.value || isPausedForForeground || isExecutingCommand || isSpeaking || isListening) {
            return
        }
        if (passiveMonitorJob?.isActive == true) {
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

        _wakeStatus.value = BackgroundWakeStatus.LISTENING_WAKE
        _backgroundRmsLevel.value = 0f

        passiveMonitorJob = serviceScope.launch(Dispatchers.IO) {
            if (shouldSuspendAutoMicForMedia()) {
                withContext(Dispatchers.Main) {
                    updateOngoingNotification("Pausada enquanto vídeo ou música toca (toque para falar)")
                }
                while (isActive &&
                    _isRunning.value &&
                    !isPausedForForeground &&
                    !isExecutingCommand &&
                    !isSpeaking &&
                    !isListening &&
                    shouldSuspendAutoMicForMedia()
                ) {
                    delay(1_100L)
                }
                withContext(Dispatchers.Main) {
                    passiveMonitorJob = null
                    _backgroundRmsLevel.value = 0f
                    if (_isRunning.value && !isPausedForForeground && !isExecutingCommand && !isSpeaking && !isListening) {
                        updateOngoingNotification(getString(R.string.bg_notif_listening_idle))
                        scheduleNextCycle(delayMs = 450L)
                    }
                }
                return@launch
            }

            val sampleRate = 16_000
            val frameSize = 320 // 20ms per frame for fast wake-word handoff
            val minBuffer = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val bufferBytes = maxOf(if (minBuffer > 0) minBuffer * 2 else 4096, frameSize * 6)

            val recorder = createWakeAudioRecord(sampleRate, bufferBytes)
            if (recorder == null) {
                Log.w(TAG, "Unable to initialize passive AudioRecord wake monitor; waiting before retry")
                delay(4_000L)
                if (isActive) {
                    withContext(Dispatchers.Main) {
                        passiveMonitorJob = null
                        if (_isRunning.value && !isPausedForForeground && !isExecutingCommand && !isSpeaking && !isListening) {
                            scheduleNextCycle(delayMs = 250L)
                        }
                    }
                }
                return@launch
            }

            val echoCanceler = runCatching {
                if (AcousticEchoCanceler.isAvailable()) {
                    AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true }
                } else {
                    null
                }
            }.getOrNull()
            val noiseSuppressor = runCatching {
                if (NoiseSuppressor.isAvailable()) {
                    NoiseSuppressor.create(recorder.audioSessionId)?.apply { enabled = true }
                } else {
                    null
                }
            }.getOrNull()

            val samples = ShortArray(frameSize)
            val audioManager = applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            var musicActiveNow = MusicPlaybackPreserver.isMusicPlaying(applicationContext)
            var lastSysMusicActive = audioManager?.isMusicActive == true
            var noiseFloor = if (musicActiveNow) 0.022f else 0.008f
            var speechStreak = 0
            var missFrames = 0
            var warmUpFrames = 4
            var frameCounter = 0
            var requiredStreak = if (musicActiveNow) 8 else 5
            var lastEmittedRms = 0f
            var stoppedForMediaPlayback = false

            // Lightweight rolling ~1.8s PCM ring buffer (57KB) for pre-roll speaker identification
            val preRollCap = (sampleRate * 18) / 10
            val preRollRing = ShortArray(preRollCap)
            var preRollWritePos = 0
            var preRollTotalWritten = 0
            var readErrorCount = 0

            try {
                activePassiveRecorder = recorder
                isMicHeldByBackground = true
                recorder.startRecording()
                while (isActive &&
                    _isRunning.value &&
                    !isPausedForForeground &&
                    !isExecutingCommand &&
                    !isSpeaking &&
                    !isListening
                ) {
                    val read = recorder.read(samples, 0, frameSize)
                    if (read <= 0) {
                        readErrorCount++
                        if (readErrorCount > 15) break
                        delay(25L)
                        continue
                    }
                    readErrorCount = 0

                    for (i in 0 until read) {
                        preRollRing[preRollWritePos] = samples[i]
                        preRollWritePos = (preRollWritePos + 1) % preRollCap
                    }
                    preRollTotalWritten = minOf(preRollTotalWritten + read, preRollCap)

                    // Check system audio flag cheaply (~every 300ms), poll full MediaSession IPC every ~1s
                    if (frameCounter % 15 == 0) {
                        val sysMusicNow = audioManager?.isMusicActive == true
                        if (sysMusicNow != lastSysMusicActive || frameCounter % 50 == 0) {
                            lastSysMusicActive = sysMusicNow
                            musicActiveNow = sysMusicNow || MusicPlaybackPreserver.isMusicPlaying(applicationContext)
                            requiredStreak = if (musicActiveNow) 8 else 5
                            if (musicActiveNow && latestPrefs.preserveMusicPlaybackEnabled) {
                                stoppedForMediaPlayback = true
                                break
                            }
                        }
                    }
                    frameCounter++

                    var frameSum = 0.0
                    for (i in 0 until read) {
                        frameSum += samples[i] / 32768.0
                    }
                    val frameMean = frameSum / read

                    var sumSq = 0.0
                    var zeroCrossings = 0
                    var prev = (samples[0] / 32768.0) - frameMean
                    for (i in 0 until read) {
                        val norm = (samples[i] / 32768.0) - frameMean
                        sumSq += norm * norm
                        if ((norm >= 0.0 && prev < 0.0) || (norm < 0.0 && prev >= 0.0)) {
                            zeroCrossings++
                        }
                        prev = norm
                    }
                    val rms = sqrt(sumSq / read).toFloat()
                    val zcr = zeroCrossings.toFloat() / read.toFloat()

                    val maxFloor = if (musicActiveNow) 0.14f else 0.06f
                    if (warmUpFrames > 0) {
                        warmUpFrames--
                        noiseFloor = (noiseFloor * 0.7f + rms * 0.3f).coerceIn(0.004f, maxFloor)
                        continue
                    }

                    val speechThreshold = if (musicActiveNow) {
                        maxOf(noiseFloor * 3.0f, 0.036f)
                    } else {
                        maxOf(noiseFloor * 2.25f, 0.016f)
                    }
                    val validZcr = zcr in 0.01f..0.55f
                    val isSpeechLike = rms > speechThreshold && validZcr

                    if (isSpeechLike) {
                        missFrames = 0
                        speechStreak++
                        val nextRms = ((rms - noiseFloor) * 9f).coerceIn(0.10f, 1f)
                        if (kotlin.math.abs(nextRms - lastEmittedRms) > 0.05f) {
                            lastEmittedRms = nextRms
                            _backgroundRmsLevel.value = nextRms
                        }
                    } else {
                        missFrames++
                        if (missFrames > 2) {
                            speechStreak = 0
                            if (lastEmittedRms != 0f) {
                                lastEmittedRms = 0f
                                _backgroundRmsLevel.value = 0f
                            }
                        }
                        val upwardWeight = if (rms > noiseFloor) 0.05f else 0.04f
                        noiseFloor = (noiseFloor * (1f - upwardWeight) + rms * upwardWeight).coerceIn(0.004f, maxFloor)
                    }

                    if (speechStreak >= requiredStreak) {
                        break
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Passive wake monitor loop error", e)
            } finally {
                runCatching { echoCanceler?.release() }
                runCatching { noiseSuppressor?.release() }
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
                activePassiveRecorder = null
                isMicHeldByBackground = false
            }

            if (stoppedForMediaPlayback || shouldSuspendAutoMicForMedia()) {
                withContext(Dispatchers.Main) {
                    passiveMonitorJob = null
                    _backgroundRmsLevel.value = 0f
                    if (_isRunning.value && !isPausedForForeground && !isExecutingCommand && !isSpeaking && !isListening) {
                        scheduleNextCycle(delayMs = 300L)
                    }
                }
                return@launch
            }

            if (isActive &&
                speechStreak >= requiredStreak &&
                _isRunning.value &&
                !isPausedForForeground &&
                !isExecutingCommand &&
                !isSpeaking &&
                !isListening
            ) {
                if (preRollTotalWritten >= sampleRate / 2) {
                    val ordered = ShortArray(preRollTotalWritten)
                    val startIdx = if (preRollTotalWritten < preRollCap) 0 else preRollWritePos
                    for (i in 0 until preRollTotalWritten) {
                        ordered[i] = preRollRing[(startIdx + i) % preRollCap]
                    }
                    lastPassivePreRollPcm = ordered
                    lastPassivePreRollAtMs = System.currentTimeMillis()
                }
                withContext(Dispatchers.Main) {
                    passiveMonitorJob = null
                    if (_isRunning.value && !isPausedForForeground && !isExecutingCommand && !isSpeaking && !isListening) {
                        startSpeechRecognizerOnce()
                    }
                }
            } else {
                withContext(Dispatchers.Main) {
                    passiveMonitorJob = null
                    _backgroundRmsLevel.value = 0f
                    if (_isRunning.value && !isPausedForForeground && !isExecutingCommand && !isSpeaking && !isListening) {
                        scheduleNextCycle(delayMs = 450L)
                    }
                }
            }
        }
    }

    private fun createWakeAudioRecord(sampleRate: Int, bufferBytes: Int): AudioRecord? {
        val sources = intArrayOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC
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
                Log.w(TAG, "Missing mic permission for AudioRecord", e)
                return null
            } catch (e: Exception) {
                Log.w(TAG, "AudioRecord init failed for source=$source", e)
            }
        }
        return null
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
        _backgroundRmsLevel.value = 0f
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

        override fun onRmsChanged(rmsdB: Float) {
            val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            _backgroundRmsLevel.value = normalized
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            isListening = false
            _backgroundRmsLevel.value = 0f
        }

        override fun onError(error: Int) {
            isListening = false
            _backgroundRmsLevel.value = 0f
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
                consecutiveEmptyWakeTriggers = (consecutiveEmptyWakeTriggers + 1).coerceAtMost(5)
                0
            } else {
                consecutiveErrors + 1
            }

            // Release SpeechRecognizer cleanly so Android immediately releases its transient audio focus.
            recreateRecognizerLater()

            // Never loop SpeechRecognizer on silence or failed wake: return to passive AudioRecord gate.
            awaitingCommandUntilMs = 0L
            _wakeStatus.value = BackgroundWakeStatus.LISTENING_WAKE

            val hadMusicBefore = pendingMediaSnapshot?.wasPlaying == true
            if (hadMusicBefore) {
                scheduleMusicRestore(delayMs = 260L)
            }

            val baseCooldownMs = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 1_000L
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 1_500L
                else -> 1_400L
            }
            val cooldownMs = if (hadMusicBefore) maxOf(baseCooldownMs, 1_600L) else baseCooldownMs
            scheduleNextCycle(delayMs = cooldownMs)
        }

        override fun onResults(results: Bundle?) {
            isListening = false
            _backgroundRmsLevel.value = 0f
            cancelWatchdog()
            consecutiveErrors = 0
            recreateRecognizerLater()

            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val transcript = matches?.firstOrNull()?.trim().orEmpty()
                .ifBlank { lastPartialTranscript }
            lastPartialTranscript = ""

            if (transcript.isNotEmpty()) {
                handleRecognizedTranscript(transcript)
            } else {
                consecutiveEmptyWakeTriggers = (consecutiveEmptyWakeTriggers + 1).coerceAtMost(5)
                awaitingCommandUntilMs = 0L
                _wakeStatus.value = BackgroundWakeStatus.LISTENING_WAKE
                val hadMusicBefore = pendingMediaSnapshot?.wasPlaying == true
                if (hadMusicBefore) {
                    scheduleMusicRestore(delayMs = 240L)
                }
                scheduleNextCycle(delayMs = if (hadMusicBefore) 1_600L else 1_000L)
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

    private fun startSpeechRecognizerOnce() {
        if (!_isRunning.value || isPausedForForeground || isExecutingCommand || isSpeaking || isListening) {
            return
        }
        val inFollowUp = System.currentTimeMillis() <= awaitingCommandUntilMs
        if (!inFollowUp && shouldSuspendAutoMicForMedia()) {
            scheduleNextCycle(delayMs = 800L)
            return
        }
        stopPassiveWakeMonitor()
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

        cancelPendingMusicRestore()
        if (latestPrefs.preserveMusicPlaybackEnabled) {
            val currentSnapshot = MusicPlaybackPreserver.captureSnapshot(applicationContext)
            if (currentSnapshot.wasPlaying || pendingMediaSnapshot == null) {
                pendingMediaSnapshot = currentSnapshot
            }
        } else {
            pendingMediaSnapshot = null
        }

        _wakeStatus.value = if (inFollowUp) {
            BackgroundWakeStatus.AWAITING_COMMAND
        } else {
            BackgroundWakeStatus.LISTENING_WAKE
        }

        val recognizer = ensureRecognizer()
        if (recognizer == null) {
            awaitingCommandUntilMs = 0L
            scheduleMusicRestore(delayMs = 200L)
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
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1_500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1_100L)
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
            awaitingCommandUntilMs = 0L
            scheduleMusicRestore(delayMs = 240L)
            scheduleNextCycle(delayMs = 1_500L)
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
                consecutiveEmptyWakeTriggers = 0
                awaitingCommandUntilMs = now + ACTIVE_WINDOW_MS
                _wakeStatus.value = BackgroundWakeStatus.AWAITING_COMMAND
                val name = latestUserName
                val prompt = if (!name.isNullOrBlank()) {
                    "Sim, $name? Pode falar seu comando…"
                } else {
                    getString(R.string.bg_wake_listening)
                }
                _lastWakeStatusText.value = prompt
                playWakeConfirmationTone()
                postWakeHeadsUpNotification(
                    title = getString(R.string.bg_wake_title),
                    body = prompt
                )
                updateOngoingNotification(prompt)
                tryBringUpWakeOverlayIfAllowed()
                speakOrResume(if (!name.isNullOrBlank()) "Sim, $name? Pode falar." else "Sim, senhor? Pode falar.")
            }

            is WakeWordMatch.Command -> {
                consecutiveEmptyWakeTriggers = 0
                awaitingCommandUntilMs = 0L
                playWakeConfirmationTone()
                executeBackgroundCommand(match.commandText)
            }

            is WakeWordMatch.None -> {
                if (inFollowUpWindow) {
                    consecutiveEmptyWakeTriggers = 0
                    awaitingCommandUntilMs = 0L
                    executeBackgroundCommand(transcript)
                } else {
                    consecutiveEmptyWakeTriggers = (consecutiveEmptyWakeTriggers + 1).coerceAtMost(5)
                    _wakeStatus.value = BackgroundWakeStatus.LISTENING_WAKE
                    val hadMusicBefore = pendingMediaSnapshot?.wasPlaying == true
                    if (hadMusicBefore) {
                        scheduleMusicRestore(delayMs = 240L)
                    }
                    scheduleNextCycle(delayMs = if (hadMusicBefore) 1_600L else 1_000L)
                }
            }
        }
    }

    private fun executeBackgroundCommand(
        commandText: String,
        skipSensitiveGate: Boolean = false,
        speakerVerifiedAlready: Boolean = false,
        spokenByOwner: Boolean = true
    ) {
        stopPassiveWakeMonitor()

        val now = System.currentTimeMillis()
        var hasRecentVerifiedSpeaker = speakerVerifiedAlready || now <= lastVerifiedSpeakerUntilMs
        var effectiveOwner = if (speakerVerifiedAlready) spokenByOwner else lastVerifiedSpeakerIsOwner

        if (latestPrefs.voiceSpeakerLockEnabled &&
            latestEnrolledVoiceCandidates.isNotEmpty() &&
            !hasRecentVerifiedSpeaker
        ) {
            val preRoll = lastPassivePreRollPcm
            val preRollAgeMs = now - lastPassivePreRollAtMs
            lastPassivePreRollPcm = null
            if (preRoll != null && preRollAgeMs <= 7_500L) {
                when (val preMatch = SpeakerRecognitionEngine.identifySpeaker(preRoll, latestEnrolledVoiceCandidates)) {
                    is SpeakerMatchResult.Matched -> {
                        if (!preMatch.candidate.isAllowed) {
                            val ownerName = latestEnrolledVoiceCandidates.firstOrNull { it.isOwner }?.profileName ?: latestUserName
                            speakOrResume("Olá, ${preMatch.candidate.profileName}. Reconheci sua voz, mas ${ownerName ?: "o proprietário"} ainda não permitiu seus comandos.")
                            return
                        }
                        hasRecentVerifiedSpeaker = true
                        effectiveOwner = preMatch.candidate.isOwner
                        lastVerifiedSpeakerName = preMatch.candidate.profileName
                        lastVerifiedSpeakerIsOwner = preMatch.candidate.isOwner
                        lastVerifiedSpeakerUntilMs = now + 25_000L
                    }
                    else -> Unit
                }
            }
        }

        if (latestPrefs.voiceSpeakerLockEnabled &&
            latestEnrolledVoiceCandidates.isNotEmpty() &&
            !hasRecentVerifiedSpeaker
        ) {
            pendingVoiceVerifyCommand = commandText
            pendingVoiceVerifyUntilMs = now + 14_000L
            awaitingCommandUntilMs = pendingVoiceVerifyUntilMs
            isExecutingCommand = false
            _wakeStatus.value = BackgroundWakeStatus.AWAITING_COMMAND
            _lastWakeStatusText.value = "Confirmando voz…"
            updateOngoingNotification("Confirmando voz para: $commandText")
            speakOrResume("Confirmando sua voz, diga: sou eu, pode continuar.")
            return
        }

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

                val savedPref = LongTermMemoryParser.extractPreferenceOrProfile(commandText)
                if (savedPref != null) {
                    longTermMemoryRepository.savePreference(savedPref.category, savedPref.key, savedPref.value)
                    if (savedPref.category == "Perfil" && savedPref.key == "Nome do usuário") {
                        finishBackgroundCommand(
                            commandText,
                            "Prazer, ${savedPref.value}! Vou lembrar do seu nome a partir de agora.",
                            InteractionSource.COMMAND,
                            null,
                            null,
                            prefs.autoSpeakEnabled
                        )
                        return@launch
                    }
                }

                // Conversational yes/no follow-up when a notification/call prompt was just announced
                val activePrompt = ElizaNotificationHub.latestPendingPrompt.value
                if (activePrompt != null) {
                    when (ElizaNotificationHub.parseFollowUpDecision(commandText)) {
                        ElizaNotificationHub.NotificationFollowUpDecision.ACCEPT -> {
                            val reply = if (activePrompt.isCall) {
                                ElizaNotificationHub.answerActiveCall(applicationContext)
                            } else {
                                ElizaNotificationHub.readLatestMessageText(markDismissed = true)
                            }
                            finishBackgroundCommand(commandText, reply, InteractionSource.COMMAND, null, null, prefs.autoSpeakEnabled)
                            return@launch
                        }

                        ElizaNotificationHub.NotificationFollowUpDecision.DECLINE -> {
                            val reply = if (activePrompt.isCall) {
                                ElizaNotificationHub.declineActiveCall(applicationContext)
                            } else {
                                ElizaNotificationHub.dismissPrompt()
                                "Certo, notificação dispensada."
                            }
                            finishBackgroundCommand(commandText, reply, InteractionSource.COMMAND, null, null, prefs.autoSpeakEnabled)
                            return@launch
                        }

                        null -> Unit
                    }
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
                val currentName = latestUserName ?: longTermMemoryRepository.getUserNamePreference()
                val commandResult = ElizaCommandEngine.tryHandleCommand(
                    rawMessage = effectiveCommand,
                    aiEnabled = canUseCloudAi,
                    isOnline = canUseNetwork,
                    hasAttachedFile = false,
                    userName = currentName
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

                        is ElizaAction.OpenInBrowser -> {
                            actionUrl = action.url
                            actionLabel = action.label
                            val browserIntent = Intent(this@ElizaBackgroundService, MainActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                                putExtra(EXTRA_PENDING_PICKER, OPEN_BROWSER)
                                putExtra(EXTRA_BROWSER_URL, action.url)
                                putExtra(EXTRA_BROWSER_AUTO_READ, action.autoReadAfterLoad)
                            }
                            try {
                                startActivity(browserIntent)
                            } catch (e: Exception) {
                                Log.w(TAG, "Unable to launch in-app browser from service", e)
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
                            when (val outcome = DeviceAppLauncher.closeApp(applicationContext, action.appName)) {
                                is AppCloseOutcome.ClosedAutomatically -> {
                                    finalText = "Fechando ${outcome.appLabel} automaticamente."
                                }

                                is AppCloseOutcome.OpenedAppInfoFallback -> {
                                    finalText = "Abri as informações de ${outcome.appLabel} para você tocar em Forçar parada. Diga \"ativar fechamento de apps\" para automatizar."
                                }

                                is AppCloseOutcome.ClosedAllRecents -> {
                                    finalText = if (outcome.usedAccessibility) {
                                        "Limpando todos os aplicativos abertos."
                                    } else {
                                        "Voltei para a tela inicial."
                                    }
                                }

                                is AppCloseOutcome.NotInstalled -> {
                                    finalText = "Não encontrei ${outcome.requestedName} instalado neste dispositivo."
                                }

                                is AppCloseOutcome.Failed -> {
                                    finalText = outcome.message
                                }
                            }
                        }

                        is ElizaAction.CloseAllApps -> {
                            when (val outcome = DeviceAppLauncher.closeAllApps(applicationContext)) {
                                is AppCloseOutcome.ClosedAllRecents -> {
                                    finalText = if (outcome.usedAccessibility) {
                                        "Fechando todos os aplicativos recentes."
                                    } else {
                                        "Voltei para a tela inicial. Ative a Acessibilidade da ElizaAI para fechar todos os apps automaticamente."
                                    }
                                }

                                is AppCloseOutcome.Failed -> {
                                    finalText = outcome.message
                                }

                                else -> {
                                    finalText = "Voltei para a tela inicial."
                                }
                            }
                        }

                        is ElizaAction.CloseCurrentApp -> {
                            when (val outcome = DeviceAppLauncher.closeCurrentApp(applicationContext)) {
                                is AppCloseOutcome.ClosedAutomatically -> {
                                    finalText = "Fechando ${outcome.appLabel} automaticamente."
                                }

                                is AppCloseOutcome.OpenedAppInfoFallback -> {
                                    finalText = "Abri as informações de ${outcome.appLabel} para confirmar o encerramento."
                                }

                                is AppCloseOutcome.Failed -> {
                                    finalText = outcome.message
                                }

                                else -> Unit
                            }
                        }

                        is ElizaAction.OpenAccessibilitySettings -> {
                            if (!ElizaAccessibilityService.openAccessibilitySettings(applicationContext)) {
                                launchPickerActivity(OPEN_ACCESSIBILITY)
                            }
                            finalText = if (!ElizaAccessibilityService.isEnabled(applicationContext)) {
                                "Abri as configurações de Acessibilidade. Ative \"Fechamento Automático de Apps ElizaAI\" para eu fechar apps por voz."
                            } else {
                                "O serviço de Acessibilidade da ElizaAI já está ativo."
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
                            if (!canUseNetwork) {
                                finalText = DeviceProductivityController.launchNavigation(applicationContext, action.destination)
                            } else {
                                when (
                                    val outcome = DeviceNavigationEngine.calculateRoute(
                                        context = applicationContext,
                                        destinationQuery = action.destination,
                                        travelMode = action.travelMode
                                    )
                                ) {
                                    is NavigationOutcome.Success -> {
                                        val route = outcome.route
                                        activeBackgroundRoute = route
                                        actionUrl = route.externalMapsUrl
                                        actionLabel = "Abrir no Google Maps"
                                        val firstTwo = route.steps.take(2).joinToString(" Depois, ") { it.instructionPt }
                                        finalText = "Rota calculada para ${route.destinationName}: " +
                                            "${route.totalDistanceText}, cerca de ${route.totalDurationText}. " +
                                            if (firstTwo.isNotBlank()) "Primeiro passo: $firstTwo" else ""
                                    }

                                    is NavigationOutcome.Failure -> {
                                        finalText = outcome.message
                                        actionUrl = outcome.fallbackMapsUrl
                                        actionLabel = "Abrir no Google Maps"
                                    }
                                }
                            }
                        }

                        is ElizaAction.NextNavigationStep -> {
                            val current = activeBackgroundRoute
                            if (current == null || current.steps.isEmpty()) {
                                finalText = "Não há nenhuma rota ativa no momento. Diga para onde deseja ir."
                            } else {
                                val nextIndex = (current.currentStepIndex + 1).coerceAtMost(current.steps.lastIndex)
                                val updated = current.copy(currentStepIndex = nextIndex)
                                activeBackgroundRoute = updated
                                val step = updated.steps[nextIndex]
                                finalText = if (nextIndex >= updated.steps.lastIndex && current.currentStepIndex == nextIndex) {
                                    "Você chegou ao último passo: ${step.instructionPt}."
                                } else {
                                    "Passo ${nextIndex + 1} de ${updated.steps.size}: ${step.instructionPt} (${step.formattedDistance})."
                                }
                                actionUrl = updated.externalMapsUrl
                                actionLabel = "Abrir no Google Maps"
                            }
                        }

                        is ElizaAction.PreviousNavigationStep -> {
                            val current = activeBackgroundRoute
                            if (current == null || current.steps.isEmpty()) {
                                finalText = "Não há nenhuma rota ativa no momento."
                            } else {
                                val prevIndex = (current.currentStepIndex - 1).coerceAtLeast(0)
                                val updated = current.copy(currentStepIndex = prevIndex)
                                activeBackgroundRoute = updated
                                val step = updated.steps[prevIndex]
                                finalText = "Passo ${prevIndex + 1} de ${updated.steps.size}: ${step.instructionPt} (${step.formattedDistance})."
                                actionUrl = updated.externalMapsUrl
                                actionLabel = "Abrir no Google Maps"
                            }
                        }

                        is ElizaAction.RepeatNavigationStep -> {
                            val current = activeBackgroundRoute
                            if (current == null || current.steps.isEmpty()) {
                                finalText = "Não há nenhuma rota ativa no momento."
                            } else {
                                val step = current.steps[current.currentStepIndex.coerceIn(0, current.steps.lastIndex)]
                                finalText = "Passo ${current.currentStepIndex + 1} de ${current.steps.size}: ${step.instructionPt} (${step.formattedDistance})."
                                actionUrl = current.externalMapsUrl
                                actionLabel = "Abrir no Google Maps"
                            }
                        }

                        is ElizaAction.PlayMusic -> {
                            suppressNextMusicRestore()
                            finalText = DeviceProductivityController.playMusic(applicationContext, action.query)
                        }

                        is ElizaAction.ControlMedia -> {
                            suppressNextMusicRestore()
                            finalText = MusicPlaybackPreserver.dispatchMediaControl(applicationContext, action.action)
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

                        is ElizaAction.RecallUserName -> {
                            val storedName = currentName ?: longTermMemoryRepository.getUserNamePreference()
                            finalText = if (!storedName.isNullOrBlank()) {
                                "Claro, você é $storedName."
                            } else {
                                "Ainda não sei o seu nome. Diga \"meu nome é...\" que eu memorizo."
                            }
                        }

                        is ElizaAction.CheckWeatherAlerts -> {
                            if (!canUseNetwork) {
                                finalText = "O Modo Privacidade Local ou controle de rede bloqueou a verificação de alertas meteorológicos."
                            } else {
                                val targetCity = action.city ?: longTermMemoryRepository.getHomeCityPreference()
                                val report = DeviceWeatherService.fetchSafetyAlerts(applicationContext, targetCity)
                                finalText = report?.summaryText ?: "Não consegui consultar os alertas meteorológicos agora."
                                if (report != null) {
                                    actionUrl = report.sourceUrl
                                    actionLabel = "Ver previsão"
                                }
                            }
                        }

                        is ElizaAction.ReadNotifications -> {
                            finalText = if (!ElizaNotificationHub.isNotificationAccessEnabled(applicationContext)) {
                                launchPickerActivity(OPEN_NOTIFICATION_ACCESS)
                                "Ative a permissão de leitura de notificações da ElizaAI nas configurações que abri."
                            } else {
                                ElizaNotificationHub.buildUnreadSummary()
                            }
                        }

                        is ElizaAction.ReadLatestMessage -> {
                            finalText = if (!ElizaNotificationHub.isNotificationAccessEnabled(applicationContext)) {
                                launchPickerActivity(OPEN_NOTIFICATION_ACCESS)
                                "Ative o acesso às notificações da ElizaAI para eu ler suas mensagens."
                            } else {
                                ElizaNotificationHub.readLatestMessageText(markDismissed = true)
                            }
                        }

                        is ElizaAction.AnswerCall -> {
                            finalText = ElizaNotificationHub.answerActiveCall(applicationContext)
                        }

                        is ElizaAction.RejectCall -> {
                            finalText = ElizaNotificationHub.declineActiveCall(applicationContext)
                        }

                        is ElizaAction.ReplyNotification -> {
                            finalText = if (!ElizaNotificationHub.isNotificationAccessEnabled(applicationContext)) {
                                launchPickerActivity(OPEN_NOTIFICATION_ACCESS)
                                "Ative o acesso às notificações da ElizaAI para responder diretamente."
                            } else {
                                ElizaNotificationHub.replyToLatestNotification(applicationContext, action.message)
                            }
                        }

                        is ElizaAction.OpenNotificationAccessSettings -> launchPickerActivity(OPEN_NOTIFICATION_ACCESS)

                        is ElizaAction.SetOrchestrationMode -> {
                            preferencesRepository.setAiOrchestrationMode(action.mode)
                        }

                        is ElizaAction.OrchestratorStatus -> {
                            val all = ElizaDatabase.getInstance(applicationContext).aiProviderDao().getAllOnce()
                            val active = all.filter { it.enabled }
                            val modeName = when (prefs.aiOrchestrationMode) {
                                AiOrchestrationModes.COLLABORATIVE -> "Equipe"
                                AiOrchestrationModes.CONSENSUS -> "Consenso"
                                AiOrchestrationModes.EXTERNAL_PRIMARY -> "IA Externa"
                                AiOrchestrationModes.ELIZA_ONLY -> "Só Eliza"
                                else -> "Automática"
                            }
                            finalText = if (all.isEmpty()) {
                                "Modo do orquestrador: $modeName. Nenhuma IA externa conectada ainda."
                            } else {
                                "Modo $modeName com ${active.size} de ${all.size} IAs ativas: ${active.joinToString(", ") { it.displayName }}."
                            }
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

                        is ElizaAction.OpenObjectVisionCamera -> {
                            val visionIntent = Intent(this@ElizaBackgroundService, MainActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                                putExtra(EXTRA_PENDING_PICKER, OPEN_CAMERA_VISION)
                                action.prompt?.let { putExtra(EXTRA_CAMERA_PROMPT, it) }
                                putExtra(EXTRA_CAMERA_FRONT, action.useFrontCamera)
                                putExtra(EXTRA_CAMERA_TECHNICAL_MODE, action.technicalSchematicMode)
                            }
                            try {
                                startActivity(visionIntent)
                            } catch (e: Exception) {
                                Log.w(TAG, "Unable to launch camera vision UI from service", e)
                            }
                        }

                        is ElizaAction.EnrollVoiceProfile -> {
                            launchPickerActivity(
                                if (action.isOwner) OPEN_VOICE_ENROLL_OWNER else OPEN_VOICE_ENROLL_GUEST
                            )
                        }

                        is ElizaAction.OpenVoiceProfiles -> {
                            launchPickerActivity(OPEN_VOICE_PROFILES)
                        }

                        is ElizaAction.SetVoiceProfilePermission -> {
                            if (prefs.voiceSpeakerLockEnabled && !effectiveOwner) {
                                finalText = "Somente o proprietário pode autorizar ou bloquear comandos de outras vozes."
                            } else {
                                val updated = voiceProfileRepository.setPermissionByName(action.personName, action.allow)
                                finalText = if (updated != null) {
                                    if (action.allow) {
                                        "Pronto! Agora a voz de ${updated.profileName} está autorizada a enviar comandos."
                                    } else {
                                        "Certo, os comandos da voz de ${updated.profileName} foram bloqueados."
                                    }
                                } else {
                                    "Não encontrei nenhuma voz cadastrada com o nome ${action.personName}. Peça para ela cadastrar a voz primeiro."
                                }
                            }
                        }

                        is ElizaAction.ToggleVoiceSpeakerLock -> {
                            if (prefs.voiceSpeakerLockEnabled && !action.enable && !effectiveOwner) {
                                finalText = "Somente o proprietário pode desativar o bloqueio por reconhecimento de voz."
                            } else {
                                preferencesRepository.setVoiceSpeakerLockEnabled(action.enable)
                            }
                        }

                        is ElizaAction.IdentifyCurrentSpeaker -> {
                            val candidates = voiceProfileRepository.getEnrolledCandidates()
                            if (candidates.isEmpty()) {
                                finalText = "Nenhuma voz foi cadastrada ainda. Diga cadastrar minha voz para começar."
                            } else if (hasRecentVerifiedSpeaker && !lastVerifiedSpeakerName.isNullOrBlank()) {
                                val role = if (effectiveOwner) "Proprietário" else "Convidado autorizado"
                                finalText = "Você está falando como $lastVerifiedSpeakerName ($role)."
                            } else {
                                finalText = "Para identificar sua voz no app, abra a aba Vozes ou diga quem está falando no aplicativo."
                            }
                        }

                        is ElizaAction.OpenProjectStudio,
                        is ElizaAction.LinkProjectFolder,
                        is ElizaAction.ReviewProjectCode,
                        is ElizaAction.SuggestProjectImprovements,
                        is ElizaAction.ProvisionProjectArtifact -> {
                            launchPickerActivity(OPEN_PROJECT_STUDIO)
                        }

                        is ElizaAction.OpenCapabilitiesCenter -> {
                            val capIntent = Intent(this@ElizaBackgroundService, MainActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                                putExtra(EXTRA_PENDING_PICKER, OPEN_CAPABILITIES_CENTER)
                                putExtra(EXTRA_CAPABILITIES_TAB, action.initialTab)
                            }
                            try {
                                startActivity(capIntent)
                            } catch (e: Exception) {
                                Log.w(TAG, "Unable to launch capabilities dialog from service", e)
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
                        aiOrchestrator.orchestrateReply(
                            userMessage = effectiveCommand,
                            recentTurns = emptyList(),
                            attachedFile = null,
                            learnedContext = learnedContext,
                            memoryContext = memoryContext,
                            internetContext = internetContext,
                            useGoogleSearch = canUseNetwork,
                            orchestrationMode = prefs.aiOrchestrationMode,
                            onPartialText = {}
                        ).text
                    } catch (e: Exception) {
                        Log.e(TAG, "Background AI query failed", e)
                        "Não consegui consultar a IA agora: ${e.localizedMessage ?: "verifique sua conexão"}."
                    }
                }

                val suppressMediaRestore = commandResult?.action is ElizaAction.CloseApp ||
                    commandResult?.action is ElizaAction.CloseAllApps ||
                    commandResult?.action is ElizaAction.CloseCurrentApp ||
                    commandResult?.action is ElizaAction.PlayMusic ||
                    commandResult?.action is ElizaAction.ControlMedia
                if (suppressMediaRestore) {
                    suppressNextMusicRestore()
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
            scheduleMusicRestore(delayMs = 240L)
            scheduleNextCycle(delayMs = 450L)
        }
    }

    private fun playWakeConfirmationTone() {
        // Avoid playing tones on STREAM_MUSIC when music is playing so media players aren't disturbed.
        if (latestPrefs.preserveMusicPlaybackEnabled &&
            (MusicPlaybackPreserver.isMusicPlaying(applicationContext) || pendingMediaSnapshot?.wasPlaying == true)
        ) {
            return
        }
        try {
            val toneGen = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70)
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

    private fun scheduleMusicRestore(delayMs: Long) {
        cancelPendingMusicRestore()
        val snapshot = pendingMediaSnapshot ?: return
        if (!latestPrefs.preserveMusicPlaybackEnabled || !snapshot.wasPlaying) {
            pendingMediaSnapshot = null
            return
        }
        val runnable = Runnable {
            pendingRestoreRunnable = null
            if (isListening || isSpeaking || isExecutingCommand) {
                return@Runnable
            }
            val current = pendingMediaSnapshot ?: return@Runnable
            pendingMediaSnapshot = null
            MusicPlaybackPreserver.restorePlaybackIfNeeded(applicationContext, current)
        }
        pendingRestoreRunnable = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    private fun cancelPendingMusicRestore() {
        pendingRestoreRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRestoreRunnable = null
    }

    private fun suppressNextMusicRestore() {
        cancelPendingMusicRestore()
        pendingMediaSnapshot = null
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
        stopPassiveWakeMonitor()
        cancelPendingMusicRestore()
        mainHandler.removeCallbacks(ttsSpeakingWatchdogRunnable)
        val engine = tts
        if (engine != null && isTtsReady && text.isNotBlank()) {
            val clean = text.replace("**", "").replace("*", "").replace("`", "")
            isSpeaking = true
            _wakeStatus.value = BackgroundWakeStatus.SPEAKING
            ttsDuckFocus.request(applicationContext)
            val watchdogTimeoutMs = maxOf(6_000L, clean.length * 110L).coerceAtMost(28_000L)
            mainHandler.postDelayed(ttsSpeakingWatchdogRunnable, watchdogTimeoutMs)
            val res = engine.speak(clean, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
            if (res == TextToSpeech.ERROR) {
                mainHandler.removeCallbacks(ttsSpeakingWatchdogRunnable)
                isSpeaking = false
                ttsDuckFocus.abandon(applicationContext)
                scheduleMusicRestore(delayMs = 200L)
                scheduleNextCycle(delayMs = 450L)
            }
        } else {
            scheduleMusicRestore(delayMs = 200L)
            scheduleNextCycle(delayMs = 450L)
        }
    }

    private fun stopSelfCleanly() {
        _isRunning.value = false
        _wakeStatus.value = BackgroundWakeStatus.STOPPED
        mainHandler.removeCallbacks(ttsSpeakingWatchdogRunnable)
        cancelPendingRestart()
        cancelWatchdog()
        stopPassiveWakeMonitor()
        cancelVoiceVerifyJob()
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
        if (activeInstance === this) {
            activeInstance = null
        }
        _isRunning.value = false
        _isPausedForForeground.value = false
        _wakeStatus.value = BackgroundWakeStatus.STOPPED
        mainHandler.removeCallbacks(ttsSpeakingWatchdogRunnable)
        cancelPendingRestart()
        cancelWatchdog()
        cancelPendingMusicRestore()
        pendingMediaSnapshot = null
        lastPassivePreRollPcm = null
        activeBackgroundRoute = null
        stopPassiveWakeMonitor()
        cancelVoiceVerifyJob()
        stopListeningAndReleaseRecognizer()
        tts?.stop()
        tts?.shutdown()
        tts = null
        ttsDuckFocus.abandon(applicationContext)
        serviceScope.cancel()
        super.onDestroy()
    }
}
