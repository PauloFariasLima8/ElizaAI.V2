package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiOrchestrationModes
import com.example.ai.ChatTurn
import com.example.ai.ElizaAiOrchestrator
import com.example.ai.ElizaAiService
import com.example.ai.ExternalAiClient
import com.example.ai.ExternalAiUrlValidator
import com.example.ai.OrchestrationRoutingParser
import com.example.data.local.AiProviderEntity
import com.example.data.local.AutonomousAgentEntity
import com.example.data.local.ElizaDatabase
import com.example.data.local.InteractionEntity
import com.example.data.local.InteractionSource
import com.example.data.local.LearnedCommandEntity
import com.example.data.local.SmartDeviceEntity
import com.example.data.preferences.UserPreferencesRepository
import com.example.data.repository.DecryptedMemoryItem
import com.example.data.repository.InteractionRepository
import com.example.data.repository.LearnedCommandRepository
import com.example.data.repository.LongTermMemoryRepository
import com.example.data.repository.SpeakerVoiceProfile
import com.example.data.repository.VoiceProfileRepository
import com.example.domain.ElizaAction
import com.example.domain.ElizaCommandEngine
import com.example.domain.LearnedCommandIntent
import com.example.domain.LearnedCommandParser
import com.example.domain.LongTermMemoryParser
import com.example.domain.isSensitiveAction
import com.example.data.local.ProjectWorkspaceEntity
import com.example.files.AttachedDeviceFile
import com.example.files.DeviceFileManager
import com.example.files.DeviceFolderEntry
import com.example.files.FilePayload
import com.example.files.ProjectSourceFile
import com.example.files.ProvisionFileSpec
import com.example.projects.HardwareVisionHelper
import com.example.projects.HardwareVisionReport
import com.example.projects.ProjectAuditFinding
import com.example.projects.ProjectWorkspaceEngine
import com.example.projects.ProjectWorkspaceRepository
import com.example.projects.ProvisionTemplateKind
import com.example.security.ElizaCryptoManager
import com.example.service.BackgroundWakeStatus
import com.example.service.CapturedNotificationItem
import com.example.service.ElizaAccessibilityService
import com.example.service.ElizaAutonomousWorker
import com.example.service.ElizaBackgroundService
import com.example.service.ElizaNotificationHub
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
import com.example.system.WhatsAppOutcome
import com.example.data.local.TaskEntity
import com.example.data.local.HealthLogEntity
import com.example.system.WeatherOutcome
import com.example.voice.MusicPlaybackPreserver
import com.example.voice.SpeakerMatchResult
import com.example.voice.SpeakerRecognitionEngine
import com.example.voice.SpeakerVoiceRecorder
import com.example.voice.VoiceAssistantManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TAG = "ElizaViewModel"
private const val MAX_IN_MEMORY_CHAT_ITEMS = 60

sealed interface AiRequestState {
    data object Idle : AiRequestState
    data object Loading : AiRequestState
    data class Streaming(val partialText: String) : AiRequestState
    data class Error(val message: String) : AiRequestState
}

data class ChatMessageItem(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val source: InteractionSource? = null,
    val actionUrl: String? = null,
    val actionLabel: String? = null,
    val attachmentName: String? = null,
    val providerLabel: String? = null,
    val isStreaming: Boolean = false,
    val hardwareReportId: String? = null
)

data class PendingSensitiveAuth(
    val effectiveText: String,
    val actionLabel: String
)

data class CameraVisionRequest(
    val prompt: String? = null,
    val useFrontCamera: Boolean = false,
    val technicalSchematicMode: Boolean = false
)

data class AiProviderStatusBanner(
    val message: String,
    val isError: Boolean,
    val isLoading: Boolean = false
)

data class BrowserModalRequest(
    val url: String,
    val autoReadAfterLoad: Boolean = false
)

data class VoiceEnrollmentUiState(
    val isOwner: Boolean = true,
    val personName: String = "",
    val guestInitiallyAllowed: Boolean = false,
    val isListeningName: Boolean = false,
    val isRecordingAcoustic: Boolean = false,
    val rmsLevel: Float = 0f,
    val capturedEmbedding: FloatArray? = null,
    val statusMessage: String? = null,
    val statusIsError: Boolean = false
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VoiceEnrollmentUiState) return false
        return isOwner == other.isOwner &&
            personName == other.personName &&
            guestInitiallyAllowed == other.guestInitiallyAllowed &&
            isListeningName == other.isListeningName &&
            isRecordingAcoustic == other.isRecordingAcoustic &&
            rmsLevel == other.rmsLevel &&
            (capturedEmbedding?.contentEquals(other.capturedEmbedding) ?: (other.capturedEmbedding == null)) &&
            statusMessage == other.statusMessage &&
            statusIsError == other.statusIsError
    }

    override fun hashCode(): Int {
        var result = isOwner.hashCode()
        result = 31 * result + personName.hashCode()
        result = 31 * result + guestInitiallyAllowed.hashCode()
        result = 31 * result + isListeningName.hashCode()
        result = 31 * result + isRecordingAcoustic.hashCode()
        result = 31 * result + rmsLevel.hashCode()
        result = 31 * result + (capturedEmbedding?.contentHashCode() ?: 0)
        result = 31 * result + (statusMessage?.hashCode() ?: 0)
        result = 31 * result + statusIsError.hashCode()
        return result
    }
}

data class ProjectStudioUiState(
    val activeWorkspace: ProjectWorkspaceEntity? = null,
    val selectedTab: Int = 0,
    val scannedFiles: List<ProjectSourceFile> = emptyList(),
    val selectedFilePath: String? = null,
    val auditFindings: List<ProjectAuditFinding> = emptyList(),
    val isScanning: Boolean = false,
    val isReviewing: Boolean = false,
    val reviewOutput: String = "",
    val reviewProviderLabel: String? = null,
    val isProvisioning: Boolean = false,
    val pendingProvisionSummary: String = "",
    val pendingProvisionFiles: List<ProvisionFileSpec> = emptyList(),
    val provisionTargetName: String = "MeuProjetoEliza",
    val webhookStatusMessage: String? = null,
    val statusMessage: String? = null,
    val statusIsError: Boolean = false
)

sealed interface ElizaUiEvent {
    data class LaunchAction(val action: ElizaAction) : ElizaUiEvent
    data class ShowNotice(val message: String) : ElizaUiEvent
    data object RequestContactsPermission : ElizaUiEvent
    data object RequestLocationPermission : ElizaUiEvent
    data object OpenNotificationAccessSettings : ElizaUiEvent
    data object OpenAccessibilitySettings : ElizaUiEvent
    data object OpenCreateFileEditor : ElizaUiEvent
    data object OpenControlCenterDialog : ElizaUiEvent
    data object OpenVoiceProfilesTab : ElizaUiEvent
    data object OpenProjectStudioModal : ElizaUiEvent
    data class OpenCapabilitiesModal(val initialTab: Int = 0) : ElizaUiEvent
    data object OpenProjectFolderPicker : ElizaUiEvent
    data class RequestCameraVision(
        val prompt: String? = null,
        val useFrontCamera: Boolean = false,
        val technicalSchematicMode: Boolean = false
    ) : ElizaUiEvent
    data class PromptBiometricAuth(val reason: String) : ElizaUiEvent
}

class ElizaViewModel(application: Application) : AndroidViewModel(application) {

    private val database = ElizaDatabase.getInstance(application)
    private val interactionRepository = InteractionRepository(database.interactionDao())
    private val learnedCommandRepository = LearnedCommandRepository(database.learnedCommandDao())
    private val longTermMemoryRepository = LongTermMemoryRepository(database.longTermMemoryDao())
    private val voiceProfileRepository = VoiceProfileRepository(database.voiceProfileDao())
    private val projectWorkspaceRepository = ProjectWorkspaceRepository(database.projectWorkspaceDao())
    private val smartHomeController = SmartHomeController(database.smartDeviceDao())
    private val autonomousAgentDao = database.autonomousAgentDao()
    private val aiProviderDao = database.aiProviderDao()
    private val preferencesRepository = UserPreferencesRepository(application)
    private val fileManager = DeviceFileManager(application)
    private val speakerVoiceRecorder = SpeakerVoiceRecorder(application)
    private val aiService by lazy { ElizaAiService() }
    private val externalAiClient by lazy { ExternalAiClient() }
    private val aiOrchestrator by lazy { ElizaAiOrchestrator(aiService, aiProviderDao, externalAiClient) }

    val isOnline: StateFlow<Boolean> = DeviceDiagnostics.observeOnlineStatus(application)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = DeviceDiagnostics.isCurrentlyOnline(application)
        )

    private val _messages = MutableStateFlow(
        listOf(
            ChatMessageItem(
                id = "welcome",
                isUser = false,
                text = "Olá, senhor. Eu sou a Eliza, todos os sistemas prontos. Em que posso ajudar hoje?",
                source = InteractionSource.COMMAND
            )
        )
    )
    val messages: StateFlow<List<ChatMessageItem>> = _messages.asStateFlow()

    private val _aiState = MutableStateFlow<AiRequestState>(AiRequestState.Idle)
    val aiState: StateFlow<AiRequestState> = _aiState.asStateFlow()

    private val _inputText = MutableStateFlow("")
    val inputText: StateFlow<String> = _inputText.asStateFlow()

    private val _attachedFile = MutableStateFlow<AttachedDeviceFile?>(null)
    val attachedFile: StateFlow<AttachedDeviceFile?> = _attachedFile.asStateFlow()

    private val _folderEntries = MutableStateFlow<List<DeviceFolderEntry>?>(null)
    val folderEntries: StateFlow<List<DeviceFolderEntry>?> = _folderEntries.asStateFlow()

    private val _pendingCreateFileName = MutableStateFlow<String?>(null)
    val pendingCreateFileName: StateFlow<String?> = _pendingCreateFileName.asStateFlow()

    private val _pendingSensitiveAuth = MutableStateFlow<PendingSensitiveAuth?>(null)
    val pendingSensitiveAuth: StateFlow<PendingSensitiveAuth?> = _pendingSensitiveAuth.asStateFlow()

    private val _cameraVisionRequest = MutableStateFlow<CameraVisionRequest?>(null)
    val cameraVisionRequest: StateFlow<CameraVisionRequest?> = _cameraVisionRequest.asStateFlow()

    private val _activeHardwareReport = MutableStateFlow<HardwareVisionReport?>(null)
    val activeHardwareReport: StateFlow<HardwareVisionReport?> = _activeHardwareReport.asStateFlow()

    private val _isAnalyzingHardware = MutableStateFlow(false)
    val isAnalyzingHardware: StateFlow<Boolean> = _isAnalyzingHardware.asStateFlow()

    private val hardwareReportsById = LinkedHashMap<String, HardwareVisionReport>()

    private val _voiceEnrollmentState = MutableStateFlow<VoiceEnrollmentUiState?>(null)
    val voiceEnrollmentState: StateFlow<VoiceEnrollmentUiState?> = _voiceEnrollmentState.asStateFlow()

    private val _recognizedSpeakerLabel = MutableStateFlow<String?>(null)
    val recognizedSpeakerLabel: StateFlow<String?> = _recognizedSpeakerLabel.asStateFlow()

    private val _showProjectStudio = MutableStateFlow(false)
    val showProjectStudio: StateFlow<Boolean> = _showProjectStudio.asStateFlow()

    private val _projectStudioState = MutableStateFlow(ProjectStudioUiState())
    val projectStudioState: StateFlow<ProjectStudioUiState> = _projectStudioState.asStateFlow()

    private val _isVoiceRecording = MutableStateFlow(false)
    private val _voiceRmsLevel = MutableStateFlow(0f)

    private val _aiProviderStatusBanner = MutableStateFlow<AiProviderStatusBanner?>(null)
    val aiProviderStatusBanner: StateFlow<AiProviderStatusBanner?> = _aiProviderStatusBanner.asStateFlow()

    private val _browserRequest = MutableStateFlow<BrowserModalRequest?>(null)
    val browserRequest: StateFlow<BrowserModalRequest?> = _browserRequest.asStateFlow()

    private val _activeNavigationRoute = MutableStateFlow<NavigationRoutePlan?>(null)
    val activeNavigationRoute: StateFlow<NavigationRoutePlan?> = _activeNavigationRoute.asStateFlow()

    private val _showNavigationGuide = MutableStateFlow(false)
    val showNavigationGuide: StateFlow<Boolean> = _showNavigationGuide.asStateFlow()

    private val _events = MutableSharedFlow<ElizaUiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<ElizaUiEvent> = _events.asSharedFlow()

    private var lastFailedQuery: String? = null
    private var lastFailedAttachment: AttachedDeviceFile? = null
    private var pendingWhatsAppAction: ElizaAction.SendWhatsApp? = null
    private var pendingWeatherAction: Pair<String, ElizaAction.CheckWeather>? = null
    private var pendingNavigationAction: Pair<String, ElizaAction.NavigateGps>? = null
    private var hasPromptedLocationThisSession = false
    private var awaitingEnrollmentNameFromSpeech = false
    private var awaitingOfflineSpeakerVerifyForTranscript = false
    private var voiceCaptureJob: Job? = null

    val voiceManager = VoiceAssistantManager(
        context = application,
        onSpeechResult = { transcript ->
            if (awaitingEnrollmentNameFromSpeech) {
                awaitingEnrollmentNameFromSpeech = false
                val extracted = SpeakerRecognitionEngine.extractSpokenName(transcript)
                val finalName = extracted.ifBlank { transcript.trim() }
                _voiceEnrollmentState.value = _voiceEnrollmentState.value?.copy(
                    personName = finalName,
                    isListeningName = false,
                    statusMessage = if (extracted.isNotBlank()) {
                        "Nome \"$finalName\" reconhecido! Agora grave sua amostra de voz."
                    } else {
                        "Ouvi \"$finalName\". Ajuste o nome se precisar e grave sua amostra de voz."
                    },
                    statusIsError = false
                )
            } else if (awaitingOfflineSpeakerVerifyForTranscript) {
                awaitingOfflineSpeakerVerifyForTranscript = false
                verifyOfflineTranscriptSpeakerAndRun(transcript)
            } else {
                submitUserMessage(transcript)
            }
        },
        onSpeechError = { errorMsg ->
            if (awaitingEnrollmentNameFromSpeech) {
                awaitingEnrollmentNameFromSpeech = false
                val prefs = preferences.value
                val canTranscribeFallback = isOnline.value &&
                    !prefs.localPrivacyMode &&
                    prefs.internetAccessAllowed &&
                    prefs.aiAssistantEnabled
                if (canTranscribeFallback && _voiceEnrollmentState.value != null) {
                    listenNameViaCloudRecorderFallback()
                } else {
                    _voiceEnrollmentState.value = _voiceEnrollmentState.value?.copy(
                        isListeningName = false,
                        rmsLevel = 0f,
                        statusMessage = "Não consegui ouvir seu nome ($errorMsg). Digite seu nome abaixo e grave sua amostra de voz.",
                        statusIsError = true
                    )
                }
            } else {
                awaitingOfflineSpeakerVerifyForTranscript = false
                _events.tryEmit(ElizaUiEvent.ShowNotice(errorMsg))
            }
        },
        onListeningFinished = {
            if (_voiceEnrollmentState.value == null && !_isVoiceRecording.value) {
                ElizaBackgroundService.resumeMic(getApplication())
            }
        }
    )

    val isListening: StateFlow<Boolean> = combine(
        voiceManager.isListening,
        _isVoiceRecording
    ) { srListening, pcmListening ->
        srListening || pcmListening
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = false
    )
    val isSpeaking: StateFlow<Boolean> = voiceManager.isSpeaking
    val isTtsReady: StateFlow<Boolean> = voiceManager.isTtsReady
    val partialTranscript: StateFlow<String> = voiceManager.partialTranscript
    val rmsLevel: StateFlow<Float> = combine(
        voiceManager.rmsLevel,
        _voiceRmsLevel,
        ElizaBackgroundService.backgroundRmsLevel
    ) { fgRms, pcmRms, bgRms ->
        maxOf(fgRms, pcmRms, bgRms)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = 0f
    )
    val isSpeechAvailable: Boolean get() = voiceManager.isSpeechRecognitionAvailable

    val preferences = preferencesRepository.preferences.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = com.example.data.preferences.UserPreferences()
    )

    val isBackgroundListening: StateFlow<Boolean> = combine(
        preferences,
        ElizaBackgroundService.isRunning
    ) { prefs, serviceRunning ->
        prefs.backgroundListeningEnabled && serviceRunning
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ElizaBackgroundService.isRunning.value
    )

    val backgroundWakeStatus: StateFlow<BackgroundWakeStatus> = ElizaBackgroundService.wakeStatus
    val backgroundStatusText: StateFlow<String?> = ElizaBackgroundService.lastWakeStatusText

    val userName: StateFlow<String?> = longTermMemoryRepository.userName.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = null
    )

    val pendingNotificationPrompt: StateFlow<CapturedNotificationItem?> = ElizaNotificationHub.latestPendingPrompt
    val activeIncomingCall: StateFlow<CapturedNotificationItem?> = ElizaNotificationHub.activeIncomingCall
    val capturedNotifications: StateFlow<List<CapturedNotificationItem>> = ElizaNotificationHub.notifications

    init {
        viewModelScope.launch {
            combine(isListening, isSpeaking, _voiceEnrollmentState) { listening, speaking, enrollment ->
                listening || speaking || enrollment != null
            }
                .distinctUntilChanged()
                .collect { foregroundAudioActive ->
                    if (foregroundAudioActive) {
                        ElizaBackgroundService.pauseMic(getApplication())
                    } else {
                        ElizaBackgroundService.resumeMic(getApplication())
                    }
                }
        }

        viewModelScope.launch {
            voiceManager.rmsLevel.collect { srRms ->
                val cur = _voiceEnrollmentState.value
                if (cur != null && cur.isListeningName && !cur.isRecordingAcoustic) {
                    _voiceEnrollmentState.value = cur.copy(rmsLevel = srRms)
                }
            }
        }

        viewModelScope.launch {
            longTermMemoryRepository.userName.collect { savedName ->
                val greeting = if (!savedName.isNullOrBlank()) {
                    "Olá, $savedName. Eu sou a Eliza, todos os sistemas prontos. Em que posso ajudar hoje?"
                } else {
                    "Olá, senhor. Eu sou a Eliza, todos os sistemas prontos. Em que posso ajudar hoje?"
                }
                _messages.value = _messages.value.map { msg ->
                    if (msg.id == "welcome") msg.copy(text = greeting) else msg
                }
            }
        }

        viewModelScope.launch {
            preferencesRepository.preferences.collect { prefs ->
                voiceManager.setPreserveMusicPlayback(prefs.preserveMusicPlaybackEnabled)
                ElizaAutonomousWorker.syncWeatherSafetyMonitor(
                    getApplication(),
                    prefs.weatherSafetyAlertsEnabled
                )
            }
        }

        viewModelScope.launch {
            ElizaNotificationHub.announcementEvents.collect { event ->
                val prefs = preferences.value
                val knownName = userName.value ?: longTermMemoryRepository.getUserNamePreference()
                val personalizedPrompt = ElizaNotificationHub.buildAnnouncementPrompt(event.item, knownName)
                if (prefs.readNotificationsAloudEnabled) {
                    appendMessageItem(
                        ChatMessageItem(
                            id = "notif_${System.nanoTime()}",
                            isUser = false,
                            text = personalizedPrompt,
                            source = InteractionSource.COMMAND
                        )
                    )
                    val bgHandlesAudio = ElizaBackgroundService.isRunning.value &&
                        !ElizaBackgroundService.isPausedForForegroundFlow.value
                    if (prefs.autoSpeakEnabled && !bgHandlesAudio) {
                        voiceManager.speak(personalizedPrompt)
                    }
                }
            }
        }
    }

    val historyItems: StateFlow<List<InteractionEntity>> = interactionRepository.interactions
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    val learnedCommands: StateFlow<List<LearnedCommandEntity>> = learnedCommandRepository.learnedCommands
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    val longTermMemories: StateFlow<List<DecryptedMemoryItem>> = longTermMemoryRepository.memories
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    val smartDevices: StateFlow<List<SmartDeviceEntity>> = smartHomeController.observeDevices()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    val autonomousAgents: StateFlow<List<AutonomousAgentEntity>> = autonomousAgentDao.observeAll()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    val tasks: StateFlow<List<TaskEntity>> = database.taskDao().observeAll()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    val healthLogs: StateFlow<List<HealthLogEntity>> = database.healthLogDao().observeAll()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    val aiProviders: StateFlow<List<AiProviderEntity>> = aiProviderDao.observeAll()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    val voiceProfiles: StateFlow<List<SpeakerVoiceProfile>> = voiceProfileRepository.profiles
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    val projectWorkspaces: StateFlow<List<ProjectWorkspaceEntity>> = projectWorkspaceRepository.workspaces
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    private val _historyFilter = MutableStateFlow("")
    val historyFilter: StateFlow<String> = _historyFilter.asStateFlow()

    val filteredHistory: StateFlow<List<InteractionEntity>> = combine(
        historyItems,
        _historyFilter
    ) { items, query ->
        val clean = query.trim().lowercase()
        if (clean.isEmpty()) {
            items
        } else {
            items.filter {
                it.userMessage.lowercase().contains(clean) ||
                    it.assistantResponse.lowercase().contains(clean)
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = emptyList()
    )

    fun onInputTextChanged(newValue: String) {
        _inputText.value = newValue
    }

    fun onHistoryFilterChanged(newValue: String) {
        _historyFilter.value = newValue
    }

    fun toggleAutoSpeak() {
        val next = !preferences.value.autoSpeakEnabled
        viewModelScope.launch {
            preferencesRepository.setAutoSpeak(next)
            if (!next) {
                voiceManager.stopSpeaking()
            }
        }
    }

    fun toggleAiAssistant() {
        val next = !preferences.value.aiAssistantEnabled
        viewModelScope.launch {
            preferencesRepository.setAiAssistant(next)
        }
    }

    fun setLocalPrivacyMode(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setLocalPrivacyMode(enabled)
            _events.tryEmit(
                ElizaUiEvent.ShowNotice(
                    if (enabled) {
                        "Modo Privacidade Local ativado: processamento 100% no aparelho."
                    } else {
                        "Modo Privacidade Local desativado."
                    }
                )
            )
        }
    }

    fun setInternetAccessAllowed(allowed: Boolean) {
        viewModelScope.launch { preferencesRepository.setInternetAccessAllowed(allowed) }
    }

    fun setSensitiveAuthEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setSensitiveAuthEnabled(enabled) }
    }

    fun setBiometricAuthEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setBiometricAuthEnabled(enabled) }
    }

    fun setVoiceAuthEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setVoiceAuthEnabled(enabled) }
    }

    fun setWeatherSafetyAlertsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setWeatherSafetyAlertsEnabled(enabled)
            ElizaAutonomousWorker.syncWeatherSafetyMonitor(getApplication(), enabled)
        }
    }

    fun setReadNotificationsAloudEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setReadNotificationsAloudEnabled(enabled) }
        if (enabled && !ElizaNotificationHub.isNotificationAccessEnabled(getApplication())) {
            _events.tryEmit(
                ElizaUiEvent.ShowNotice("Ative \"Leitor de Notificações ElizaAI\" para a Eliza anunciar mensagens e ligações.")
            )
            _events.tryEmit(ElizaUiEvent.OpenNotificationAccessSettings)
        }
    }

    fun setPreserveMusicPlayback(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setPreserveMusicPlayback(enabled) }
    }

    fun requestCameraVisionFlow(
        prompt: String? = null,
        useFrontCamera: Boolean = false,
        technicalSchematicMode: Boolean = false
    ) {
        _events.tryEmit(
            ElizaUiEvent.RequestCameraVision(
                prompt = prompt,
                useFrontCamera = useFrontCamera,
                technicalSchematicMode = technicalSchematicMode
            )
        )
    }

    fun openCameraVision(
        prompt: String? = null,
        useFrontCamera: Boolean = false,
        technicalSchematicMode: Boolean = false
    ) {
        _cameraVisionRequest.value = CameraVisionRequest(
            prompt = prompt,
            useFrontCamera = useFrontCamera,
            technicalSchematicMode = technicalSchematicMode
        )
    }

    fun dismissCameraVision() {
        _cameraVisionRequest.value = null
    }

    fun openHardwareReportById(id: String) {
        val report = hardwareReportsById[id]
        if (report != null) {
            _activeHardwareReport.value = report
        } else {
            _events.tryEmit(ElizaUiEvent.ShowNotice("Este relatório técnico não está mais em memória. Tire uma nova foto para reanalisar."))
        }
    }

    fun dismissHardwareReport() {
        _activeHardwareReport.value = null
    }

    fun saveHardwareReportMarkdown(report: HardwareVisionReport) {
        val fileName = HardwareVisionHelper.buildSafeMarkdownFileName(report.title)
        val markdown = HardwareVisionHelper.buildMarkdownExport(report)
        viewModelScope.launch {
            val result = fileManager.createTextFile(fileName, markdown)
            result.onSuccess { created ->
                _events.tryEmit(
                    ElizaUiEvent.ShowNotice("Esquemático salvo em ${created.locationDescription}/${created.displayName}")
                )
            }.onFailure { err ->
                _events.tryEmit(
                    ElizaUiEvent.ShowNotice(err.localizedMessage ?: "Não foi possível salvar o arquivo Markdown.")
                )
            }
        }
    }

    fun sendHardwareReportToChat(report: HardwareVisionReport) {
        val summary = HardwareVisionHelper.buildCompactChatSummary(report)
        appendMessageItem(
            ChatMessageItem(
                id = "hw_share_${System.nanoTime()}",
                isUser = false,
                text = summary,
                source = InteractionSource.AI,
                providerLabel = "Raio-X Técnico",
                hardwareReportId = report.id
            )
        )
        _activeHardwareReport.value = null
        _events.tryEmit(ElizaUiEvent.ShowNotice("Relatório enviado ao chat."))
    }

    fun provisionFromHardwareReport(report: HardwareVisionReport) {
        val safeTargetName = report.title
            .replace(Regex("[^A-Za-z0-9]+"), "")
            .take(24)
            .ifBlank { "ProjetoHardware" }
        val componentNames = report.components.take(6).joinToString(", ") { it.name }
        val goal = buildString {
            append("Crie um projeto inicial completo e bem documentado para trabalhar com ${report.title}.")
            if (componentNames.isNotBlank()) {
                append(" Considere estes componentes detectados: $componentNames.")
            }
            if (report.wiringConnections.isNotEmpty()) {
                val pins = report.wiringConnections.take(5).joinToString("; ") { "${it.pinOrPort} -> ${it.connectTo}" }
                append(" Inclua instruções e constantes para esta pinagem: $pins.")
            }
            append(" Inclua código de teste inicial (Python/C++/Arduino conforme o hardware), arquivo README.md e checklist de segurança elétrica.")
        }
        _activeHardwareReport.value = null
        _projectStudioState.update {
            it.copy(
                selectedTab = 2,
                provisionTargetName = safeTargetName,
                statusMessage = null,
                statusIsError = false
            )
        }
        _showProjectStudio.value = true
        _events.tryEmit(ElizaUiEvent.OpenProjectStudioModal)
        previewAiProvision(goal = goal, targetNameInput = safeTargetName)
    }

    fun analyzeCapturedCameraBitmap(
        bitmap: Bitmap,
        customPrompt: String?,
        technicalSchematicMode: Boolean = false
    ) {
        _cameraVisionRequest.value = null
        val shouldRunTechnical = technicalSchematicMode ||
            (!customPrompt.isNullOrBlank() && HardwareVisionHelper.isHardwareOrProjectAnalysisQuery(customPrompt))
        if (shouldRunTechnical) {
            analyzeHardwareImageForProject(bitmap, customPrompt)
            return
        }
        val boundedBitmap = scaleBitmapToMaxDimension(bitmap, 1024)
        val timestampLabel = SimpleDateFormat("HH:mm:ss", Locale.forLanguageTag("pt-BR")).format(Date())
        val estimatedSize = runCatching {
            val baos = ByteArrayOutputStream()
            boundedBitmap.compress(Bitmap.CompressFormat.JPEG, 78, baos)
            baos.size().toLong()
        }.getOrDefault(0L)

        val capturedAttachment = AttachedDeviceFile(
            uri = Uri.parse("eliza://camera/capture_${System.currentTimeMillis()}.jpg"),
            displayName = "Câmera Eliza ($timestampLabel)",
            mimeType = "image/jpeg",
            sizeBytes = estimatedSize,
            payload = FilePayload.ImageBitmap(boundedBitmap)
        )
        val promptToSend = if (customPrompt.isNullOrBlank()) {
            "Identifique e analise o objeto ou cena mostrada nesta foto da câmera: informe o que é, principais características, função e detalhes úteis em português do Brasil."
        } else {
            "Analise esta imagem capturada pela câmera e responda ao pedido: ${customPrompt.trim()}"
        }
        submitUserMessage(
            rawText = promptToSend,
            appendUserBubble = true,
            overrideAttachment = capturedAttachment,
            allowLearnedLookup = false
        )
    }

    private fun analyzeHardwareImageForProject(
        sourceBitmap: Bitmap,
        customFocus: String?,
        appendUserBubble: Boolean = true
    ) {
        val currentPrefs = preferences.value
        val canUseCloudAi = isOnline.value &&
            !currentPrefs.localPrivacyMode &&
            currentPrefs.internetAccessAllowed &&
            currentPrefs.aiAssistantEnabled

        if (!canUseCloudAi) {
            val reason = when {
                currentPrefs.localPrivacyMode -> "Modo Privacidade Local ativo"
                !isOnline.value -> "Sem conexão com a internet"
                else -> "IA em nuvem desativada"
            }
            appendAndSaveLocalReply(
                userPrompt = customFocus?.takeIf { it.isNotBlank() } ?: "Raio-X técnico de imagem",
                replyText = "($reason) Para analisar componentes, pinagem e gerar o esquemático de placas e objetos pela foto, conecte-se à internet com a IA ativada e o Modo Privacidade Local desligado.",
                autoSpeak = currentPrefs.autoSpeakEnabled
            )
            return
        }

        if (_isAnalyzingHardware.value || _aiState.value is AiRequestState.Loading || _aiState.value is AiRequestState.Streaming) {
            _events.tryEmit(ElizaUiEvent.ShowNotice("Aguarde a análise anterior terminar."))
            return
        }

        val timestampLabel = SimpleDateFormat("HH:mm:ss", Locale.forLanguageTag("pt-BR")).format(Date())
        val analysisBitmap = scaleBitmapToMaxDimension(sourceBitmap, 1024)
        val thumbnailBitmap = runCatching {
            val longest = maxOf(analysisBitmap.width, analysisBitmap.height)
            if (longest <= 420) {
                analysisBitmap.copy(analysisBitmap.config ?: Bitmap.Config.ARGB_8888, false)
            } else {
                val scale = 420f / longest.toFloat()
                val tw = (analysisBitmap.width * scale).toInt().coerceAtLeast(1)
                val th = (analysisBitmap.height * scale).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(analysisBitmap, tw, th, true)
            }
        }.getOrNull()

        if (appendUserBubble) {
            appendMessageItem(
                ChatMessageItem(
                    id = "user_hw_${System.nanoTime()}",
                    isUser = true,
                    text = customFocus?.takeIf { it.isNotBlank() }
                        ?: "Analisar componentes, funcionamento e esquemático desta imagem.",
                    attachmentName = "Raio-X Técnico ($timestampLabel)"
                )
            )
        }

        val loadingId = "hw_loading_${System.nanoTime()}"
        appendMessageItem(
            ChatMessageItem(
                id = loadingId,
                isUser = false,
                text = "Analisando componentes, pinagem e gerando esquemático em blocos…",
                source = InteractionSource.AI,
                providerLabel = "Raio-X Técnico",
                isStreaming = true
            )
        )

        viewModelScope.launch {
            _isAnalyzingHardware.value = true
            _aiState.value = AiRequestState.Loading
            try {
                val rawReport = aiService.analyzeProjectHardwareImage(
                    bitmap = analysisBitmap,
                    customFocus = customFocus
                )
                val report = rawReport.copy(
                    previewThumbnail = thumbnailBitmap,
                    rawUserPrompt = customFocus
                )
                cacheHardwareReport(report)
                val compactSummary = HardwareVisionHelper.buildCompactChatSummary(report)
                _messages.value = _messages.value.map { item ->
                    if (item.id == loadingId) {
                        item.copy(
                            text = compactSummary,
                            isStreaming = false,
                            hardwareReportId = report.id
                        )
                    } else {
                        item
                    }
                }
                _activeHardwareReport.value = report
                _aiState.value = AiRequestState.Idle

                interactionRepository.saveInteraction(
                    InteractionEntity(
                        userMessage = customFocus?.takeIf { it.isNotBlank() } ?: "Raio-X Técnico ($timestampLabel)",
                        assistantResponse = compactSummary,
                        source = InteractionSource.AI.name
                    )
                )
                if (preferences.value.autoSpeakEnabled) {
                    voiceManager.speak(HardwareVisionHelper.buildSpokenSummary(report))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (te: TimeoutCancellationException) {
                val msg = "A análise técnica demorou mais do que o esperado. Tente novamente com uma foto mais nítida ou conexão mais estável."
                replaceLoadingWithError(loadingId, msg)
                _aiState.value = AiRequestState.Error(msg)
            } catch (e: Exception) {
                Log.e(TAG, "Hardware vision analysis failed", e)
                val msg = "Não foi possível concluir o Raio-X técnico da imagem: ${e.localizedMessage ?: "erro de IA"}."
                replaceLoadingWithError(loadingId, msg)
                _aiState.value = AiRequestState.Error(msg)
            } finally {
                _isAnalyzingHardware.value = false
            }
        }
    }

    private fun cacheHardwareReport(report: HardwareVisionReport) {
        hardwareReportsById[report.id] = report
        while (hardwareReportsById.size > 6) {
            val oldestKey = hardwareReportsById.entries.firstOrNull()?.key ?: break
            val removed = hardwareReportsById.remove(oldestKey)
            removed?.previewThumbnail?.let { thumb ->
                if (!thumb.isRecycled) thumb.recycle()
            }
        }
    }

    private fun replaceLoadingWithError(loadingId: String, errorText: String) {
        _messages.value = _messages.value.map { item ->
            if (item.id == loadingId) {
                item.copy(
                    text = errorText,
                    isStreaming = false
                )
            } else {
                item
            }
        }
    }

    private fun scaleBitmapToMaxDimension(source: Bitmap, maxDim: Int): Bitmap {
        val w = source.width
        val h = source.height
        if (w <= maxDim && h <= maxDim) return source
        val scale = if (w >= h) maxDim.toFloat() / w.toFloat() else maxDim.toFloat() / h.toFloat()
        val targetW = (w * scale).toInt().coerceAtLeast(1)
        val targetH = (h * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(source, targetW, targetH, true)
        if (scaled !== source && !source.isRecycled) {
            source.recycle()
        }
        return scaled
    }

    fun readLatestPendingNotification() {
        val text = ElizaNotificationHub.readLatestMessageText(markDismissed = true)
        appendAndSaveLocalReply("Ler notificação", text, preferences.value.autoSpeakEnabled)
    }

    fun dismissPendingNotification() {
        ElizaNotificationHub.dismissPrompt()
    }

    fun answerIncomingCall() {
        val resultText = ElizaNotificationHub.answerActiveCall(getApplication())
        appendAndSaveLocalReply("Atender ligação", resultText, preferences.value.autoSpeakEnabled)
    }

    fun declineIncomingCall() {
        val resultText = ElizaNotificationHub.declineActiveCall(getApplication())
        appendAndSaveLocalReply("Recusar ligação", resultText, preferences.value.autoSpeakEnabled)
    }

    fun setVoicePassphrase(phrase: String) {
        viewModelScope.launch {
            preferencesRepository.setVoicePassphrase(phrase)
            _events.tryEmit(
                ElizaUiEvent.ShowNotice(
                    if (phrase.isBlank()) {
                        "Confirmação de voz restaurada para padrão (\"confirmar\")."
                    } else {
                        "Frase secreta de voz atualizada e protegida."
                    }
                )
            )
        }
    }

    fun saveLongTermMemory(category: String, key: String, value: String) {
        viewModelScope.launch {
            longTermMemoryRepository.savePreference(category, key, value)
            _events.tryEmit(ElizaUiEvent.ShowNotice("Preferência criptografada e salva na memória."))
        }
    }

    fun deleteLongTermMemory(id: Long) {
        viewModelScope.launch { longTermMemoryRepository.deleteMemory(id) }
    }

    fun clearAllLongTermMemories() {
        viewModelScope.launch { longTermMemoryRepository.clearAll() }
    }

    fun addSmartDevice(name: String, deviceType: String, endpointUrl: String, authToken: String) {
        viewModelScope.launch {
            smartHomeController.addDevice(
                name = name,
                deviceType = deviceType,
                endpointUrl = endpointUrl,
                httpMethod = "POST",
                authToken = authToken
            ).onSuccess {
                _events.tryEmit(ElizaUiEvent.ShowNotice("Dispositivo \"$name\" salvo com token criptografado."))
            }.onFailure { err ->
                _events.tryEmit(ElizaUiEvent.ShowNotice(err.localizedMessage ?: "Erro ao salvar dispositivo."))
            }
        }
    }

    fun triggerSmartDevice(device: SmartDeviceEntity, turnOn: Boolean) {
        val prefs = preferences.value
        val allowNet = isOnline.value && !prefs.localPrivacyMode && prefs.internetAccessAllowed
        if (!allowNet) {
            _events.tryEmit(ElizaUiEvent.ShowNotice("Acesso à rede bloqueado pelo Modo Privacidade Local ou dispositivo offline."))
            return
        }
        viewModelScope.launch {
            val outcome = smartHomeController.triggerDevice(device, turnOn)
            val msg = when (outcome) {
                is SmartHomeOutcome.Triggered -> outcome.message
                is SmartHomeOutcome.CompanionAppLaunched -> "Abrindo ${outcome.appName}."
                is SmartHomeOutcome.NotConfigured -> outcome.message
                is SmartHomeOutcome.Failed -> outcome.message
            }
            _events.tryEmit(ElizaUiEvent.ShowNotice(msg))
        }
    }

    fun deleteSmartDevice(id: Long) {
        viewModelScope.launch { smartHomeController.deleteDevice(id) }
    }

    fun addAutonomousAgent(name: String, taskType: String, payload: String, intervalMinutes: Long) {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return
        viewModelScope.launch {
            autonomousAgentDao.insert(
                AutonomousAgentEntity(
                    name = cleanName,
                    taskType = taskType,
                    payload = payload.trim(),
                    intervalMinutes = intervalMinutes.coerceAtLeast(15L),
                    enabled = true
                )
            )
            ElizaAutonomousWorker.syncSchedule(getApplication(), autonomousAgentDao)
            _events.tryEmit(ElizaUiEvent.ShowNotice("Agente autônomo \"$cleanName\" agendado em segundo plano."))
        }
    }

    fun toggleAutonomousAgent(agent: AutonomousAgentEntity) {
        viewModelScope.launch {
            autonomousAgentDao.setEnabled(agent.id, !agent.enabled)
            ElizaAutonomousWorker.syncSchedule(getApplication(), autonomousAgentDao)
        }
    }

    fun runAutonomousAgentNow(agentId: Long) {
        ElizaAutonomousWorker.runAgentNow(getApplication(), agentId)
        _events.tryEmit(ElizaUiEvent.ShowNotice("Agente executado em segundo plano. Aguarde a notificação."))
    }

    fun deleteAutonomousAgent(id: Long) {
        viewModelScope.launch {
            autonomousAgentDao.deleteById(id)
            ElizaAutonomousWorker.syncSchedule(getApplication(), autonomousAgentDao)
        }
    }

    fun addTask(title: String) {
        val clean = title.trim()
        if (clean.isBlank()) return
        viewModelScope.launch { database.taskDao().insert(TaskEntity(title = clean)) }
    }

    fun toggleTaskCompleted(id: Long, completed: Boolean) {
        viewModelScope.launch { database.taskDao().setCompleted(id, completed) }
    }

    fun deleteTask(id: Long) {
        viewModelScope.launch { database.taskDao().deleteById(id) }
    }

    fun logHealth(type: String, summary: String, value: Float) {
        val clean = summary.trim()
        if (clean.isBlank()) return
        viewModelScope.launch { database.healthLogDao().insert(HealthLogEntity(logType = type, summary = clean, numericValue = value)) }
    }

    fun deleteHealthLog(id: Long) {
        viewModelScope.launch { database.healthLogDao().deleteById(id) }
    }

    fun setAiOrchestrationMode(mode: String) {
        viewModelScope.launch {
            preferencesRepository.setAiOrchestrationMode(mode)
        }
    }

    fun clearAiProviderBanner() {
        _aiProviderStatusBanner.value = null
    }

    fun addAiProvider(
        displayName: String,
        providerType: String,
        baseUrl: String,
        modelId: String,
        apiKey: String,
        specialty: String,
        setAsDefault: Boolean
    ) {
        val cleanName = displayName.trim()
        val cleanModel = modelId.trim()
        val cleanKey = apiKey.trim()
        if (cleanName.isEmpty() || cleanModel.isEmpty() || cleanKey.isEmpty()) {
            val msg = "Preencha nome, modelo e chave da API."
            _aiProviderStatusBanner.value = AiProviderStatusBanner(msg, isError = true)
            _events.tryEmit(ElizaUiEvent.ShowNotice(msg))
            return
        }
        val validUrl = ExternalAiUrlValidator.validateHttpsEndpoint(baseUrl).getOrElse { err ->
            val msg = err.message ?: "URL da API inválida."
            _aiProviderStatusBanner.value = AiProviderStatusBanner(msg, isError = true)
            _events.tryEmit(ElizaUiEvent.ShowNotice(msg))
            return
        }
        _aiProviderStatusBanner.value = AiProviderStatusBanner("Salvando \"$cleanName\"…", isError = false, isLoading = true)
        viewModelScope.launch {
            val isFirstProvider = aiProviderDao.getAllOnce().isEmpty()
            val encryptedKey = ElizaCryptoManager.encrypt(cleanKey)
            if (setAsDefault) {
                aiProviderDao.clearDefaults()
            }
            aiProviderDao.insert(
                AiProviderEntity(
                    displayName = cleanName,
                    normalizedName = OrchestrationRoutingParser.normalize(cleanName),
                    providerType = providerType,
                    baseUrl = validUrl,
                    modelId = cleanModel,
                    encryptedApiKey = encryptedKey,
                    specialty = specialty.trim().ifBlank { "geral" },
                    enabled = true,
                    isDefault = setAsDefault
                )
            )
            val msg = if (isFirstProvider && preferences.value.aiOrchestrationMode == AiOrchestrationModes.ELIZA_AUTO) {
                preferencesRepository.setAiOrchestrationMode(AiOrchestrationModes.COLLABORATIVE)
                "API \"$cleanName\" salva e modo Equipe ativado no orquestrador."
            } else {
                "API \"$cleanName\" salva e criptografada no orquestrador. Toque em Testar (▶) para validar."
            }
            _aiProviderStatusBanner.value = AiProviderStatusBanner(msg, isError = false)
            _events.tryEmit(ElizaUiEvent.ShowNotice(msg))
        }
    }

    fun toggleAiProvider(provider: AiProviderEntity) {
        viewModelScope.launch {
            val next = !provider.enabled
            aiProviderDao.setEnabled(provider.id, next)
            _aiProviderStatusBanner.value = AiProviderStatusBanner(
                "${provider.displayName} ${if (next) "ativada" else "pausada"} no orquestrador.",
                isError = false
            )
        }
    }

    fun setDefaultAiProvider(id: Long) {
        viewModelScope.launch {
            aiProviderDao.setAsDefault(id)
            val msg = "IA principal do orquestrador atualizada."
            _aiProviderStatusBanner.value = AiProviderStatusBanner(msg, isError = false)
            _events.tryEmit(ElizaUiEvent.ShowNotice(msg))
        }
    }

    fun testAiProvider(provider: AiProviderEntity) {
        if (!isOnline.value || preferences.value.localPrivacyMode) {
            val msg = "Conecte-se à internet e desative a Privacidade Local para testar a API."
            _aiProviderStatusBanner.value = AiProviderStatusBanner(msg, isError = true)
            _events.tryEmit(ElizaUiEvent.ShowNotice(msg))
            return
        }
        viewModelScope.launch {
            val testingMsg = "Testando conexão com ${provider.displayName} (${provider.modelId})…"
            _aiProviderStatusBanner.value = AiProviderStatusBanner(testingMsg, isError = false, isLoading = true)
            _events.tryEmit(ElizaUiEvent.ShowNotice(testingMsg))
            val res = externalAiClient.testConnection(provider)
            res.fold(
                onSuccess = { reply ->
                    val okMsg = "${provider.displayName} conectada: ${reply.take(90)}"
                    _aiProviderStatusBanner.value = AiProviderStatusBanner(okMsg, isError = false)
                    _events.tryEmit(ElizaUiEvent.ShowNotice(okMsg))
                },
                onFailure = { err ->
                    val errMsg = "Falha em ${provider.displayName}: ${err.message ?: "verifique chave, modelo e URL"}"
                    _aiProviderStatusBanner.value = AiProviderStatusBanner(errMsg, isError = true)
                    _events.tryEmit(ElizaUiEvent.ShowNotice(errMsg))
                }
            )
        }
    }

    fun deleteAiProvider(id: Long) {
        viewModelScope.launch {
            aiProviderDao.deleteById(id)
            _aiProviderStatusBanner.value = AiProviderStatusBanner("Provedor removido do orquestrador.", isError = false)
        }
    }

    fun onBiometricAuthSucceeded() {
        val pending = _pendingSensitiveAuth.value ?: return
        _pendingSensitiveAuth.value = null
        continueHandlingMessage(
            effectiveText = pending.effectiveText,
            currentAttachment = null,
            overrideAttachment = null,
            skipSensitiveGate = true
        )
    }

    fun cancelPendingSensitiveAuth() {
        val pending = _pendingSensitiveAuth.value ?: return
        _pendingSensitiveAuth.value = null
        appendAndSaveLocalReply(
            pending.effectiveText,
            "Ação sensível cancelada por segurança.",
            preferences.value.autoSpeakEnabled
        )
    }

    fun submitVoiceAuthConfirmation(spokenOrTyped: String) {
        val pending = _pendingSensitiveAuth.value ?: return
        val prefs = preferences.value
        val norm = ElizaCryptoManager.normalizePassphrase(spokenOrTyped)
        if (norm in setOf("cancelar", "cancela", "nao", "parar")) {
            cancelPendingSensitiveAuth()
            return
        }
        val ok = ElizaCryptoManager.verifyVoicePassphrase(
            candidate = spokenOrTyped,
            storedHashBase64 = prefs.voicePassphraseHash,
            saltBase64 = prefs.voicePassphraseSalt
        )
        if (ok) {
            _pendingSensitiveAuth.value = null
            continueHandlingMessage(
                effectiveText = pending.effectiveText,
                currentAttachment = null,
                overrideAttachment = null,
                skipSensitiveGate = true
            )
        } else {
            val hint = "Frase secreta incorreta. Tente novamente ou use a biometria/facial."
            appendAndSaveLocalReply(spokenOrTyped, hint, prefs.autoSpeakEnabled)
        }
    }

    fun enableBackgroundListening() {
        viewModelScope.launch {
            preferencesRepository.setBackgroundListening(true)
            ElizaBackgroundService.start(getApplication())
            _events.tryEmit(
                ElizaUiEvent.ShowNotice(
                    "Escuta em 2º plano ativada. Diga \"Eliza\" ou \"Jarvis\" a qualquer momento."
                )
            )
        }
    }

    fun disableBackgroundListening() {
        viewModelScope.launch {
            preferencesRepository.setBackgroundListening(false)
            ElizaBackgroundService.stop(getApplication())
            _events.tryEmit(
                ElizaUiEvent.ShowNotice("Escuta em 2º plano desativada.")
            )
        }
    }

    fun ensureBackgroundServiceIfEnabled(hasMicPermission: Boolean) {
        if (!hasMicPermission) return
        viewModelScope.launch {
            val prefs = preferencesRepository.preferences.first()
            if (!prefs.backgroundListeningEnabled) return@launch
            if (!ElizaBackgroundService.isRunning.value) {
                ElizaBackgroundService.start(getApplication())
            } else if (!isListening.value && !isSpeaking.value && _voiceEnrollmentState.value == null) {
                ElizaBackgroundService.resumeMic(getApplication())
            }
        }
    }

    fun onAppBackgrounded() {
        val foregroundAudioActive = isListening.value || isSpeaking.value || _voiceEnrollmentState.value != null
        if (foregroundAudioActive) return
        if (ElizaBackgroundService.isRunning.value) {
            ElizaBackgroundService.resumeMic(getApplication())
        } else {
            viewModelScope.launch {
                val prefs = preferencesRepository.preferences.first()
                val hasMic = android.content.pm.PackageManager.PERMISSION_GRANTED ==
                    androidx.core.content.ContextCompat.checkSelfPermission(
                        getApplication(),
                        android.Manifest.permission.RECORD_AUDIO
                    )
                if (prefs.backgroundListeningEnabled && hasMic) {
                    ElizaBackgroundService.start(getApplication())
                }
            }
        }
    }

    fun speakMessage(text: String) {
        voiceManager.speak(text)
    }

    fun stopSpeaking() {
        voiceManager.stopSpeaking()
    }

    fun startVoiceListening() {
        val currentPrefs = preferences.value
        val onlineNow = isOnline.value
        val canUseNetwork = onlineNow && !currentPrefs.localPrivacyMode && currentPrefs.internetAccessAllowed
        val canTranscribeCloud = canUseNetwork && currentPrefs.aiAssistantEnabled

        viewModelScope.launch {
            ElizaBackgroundService.pauseMicAndAwaitRelease(getApplication())
            val candidates = voiceProfileRepository.getEnrolledCandidates()
            val shouldPreserveActiveMedia = currentPrefs.preserveMusicPlaybackEnabled &&
                MusicPlaybackPreserver.isMusicPlaying(getApplication())
            val enforceSpeakerMatch = currentPrefs.voiceSpeakerLockEnabled && candidates.isNotEmpty()
            if (canTranscribeCloud && (enforceSpeakerMatch || shouldPreserveActiveMedia)) {
                startAcousticVerifiedVoiceCapture(
                    candidates = candidates,
                    prefs = currentPrefs,
                    enforceSpeakerMatch = enforceSpeakerMatch
                )
            } else {
                awaitingOfflineSpeakerVerifyForTranscript = enforceSpeakerMatch
                val preferOffline = !onlineNow || currentPrefs.localPrivacyMode
                voiceManager.startListening(
                    preferOffline = preferOffline,
                    allowOnlineFallback = canUseNetwork
                )
            }
        }
    }

    private fun startAcousticVerifiedVoiceCapture(
        candidates: List<com.example.voice.EnrolledVoiceCandidate>,
        prefs: com.example.data.preferences.UserPreferences,
        enforceSpeakerMatch: Boolean = true
    ) {
        voiceCaptureJob?.cancel()
        voiceManager.stopListening()
        voiceCaptureJob = viewModelScope.launch {
            _isVoiceRecording.value = true
            try {
                val recorded = speakerVoiceRecorder.recordUtterance(
                    maxDurationMs = 7_500L,
                    minSpeechBeforeAutoStopMs = 600L,
                    silenceAutoStopMs = 1_100L,
                    preserveMusicPlayback = prefs.preserveMusicPlaybackEnabled
                ) { rms ->
                    _voiceRmsLevel.value = rms
                }
                _isVoiceRecording.value = false
                _voiceRmsLevel.value = 0f

                if (recorded == null || !recorded.hadClearSpeech) {
                    _events.tryEmit(ElizaUiEvent.ShowNotice("Não ouvi voz clara suficiente. Tente novamente."))
                    return@launch
                }

                if (!enforceSpeakerMatch) {
                    _aiState.value = AiRequestState.Loading
                    val transcript = try {
                        aiService.transcribeVoiceWav(recorded.wavBytes)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Cloud transcription failed while preserving active media", e)
                        ""
                    } finally {
                        _aiState.value = AiRequestState.Idle
                    }

                    if (transcript.isBlank()) {
                        _events.tryEmit(
                            ElizaUiEvent.ShowNotice("Não consegui entender o comando de voz. Tente novamente.")
                        )
                        return@launch
                    }

                    submitUserMessage(
                        rawText = transcript,
                        isAuthorizedOwnerOrUi = true
                    )
                    return@launch
                }

                val ownerName = candidates.firstOrNull { it.isOwner }?.profileName ?: userName.value
                when (val match = SpeakerRecognitionEngine.identifySpeaker(recorded.samples, candidates)) {
                    is SpeakerMatchResult.AudioTooQuiet -> {
                        _events.tryEmit(ElizaUiEvent.ShowNotice("Áudio muito baixo para reconhecer sua voz."))
                    }

                    is SpeakerMatchResult.Unknown -> {
                        _recognizedSpeakerLabel.value = null
                        val blockedMsg = "Voz não reconhecida. Quando o bloqueio de voz está ativo, " +
                            "apenas ${ownerName ?: "o proprietário"} ou pessoas autorizadas podem enviar comandos."
                        appendAndSaveLocalReply("Comando de voz (voz desconhecida)", blockedMsg, prefs.autoSpeakEnabled)
                    }

                    is SpeakerMatchResult.Matched -> {
                        if (!match.candidate.isAllowed) {
                            _recognizedSpeakerLabel.value = "${match.candidate.profileName} (bloqueado)"
                            val blockedMsg = "Olá, ${match.candidate.profileName}. Reconheci sua voz, " +
                                "mas ${ownerName ?: "o proprietário"} ainda não permitiu seus comandos. " +
                                "Peça para liberar seu acesso na aba Vozes."
                            appendAndSaveLocalReply("Comando de voz (${match.candidate.profileName})", blockedMsg, prefs.autoSpeakEnabled)
                            return@launch
                        }

                        voiceProfileRepository.markVerified(match.candidate.id)
                        _recognizedSpeakerLabel.value = match.candidate.profileName
                        if (match.candidate.isOwner && match.confidence >= 0.80f) {
                            SpeakerRecognitionEngine.extractVoiceprint(recorded.samples)?.let { samplePrint ->
                                val refined = SpeakerRecognitionEngine.mergeEmbeddings(
                                    match.candidate.embedding,
                                    3,
                                    samplePrint.embedding
                                )
                                voiceProfileRepository.enrollOrUpdateVoice(
                                    profileName = match.candidate.profileName,
                                    isOwner = true,
                                    isAllowed = true,
                                    embedding = refined
                                )
                            }
                        }
                        _aiState.value = AiRequestState.Loading
                        val transcript = try {
                            aiService.transcribeVoiceWav(recorded.wavBytes)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w(TAG, "Cloud transcription failed after speaker match", e)
                            ""
                        } finally {
                            _aiState.value = AiRequestState.Idle
                        }

                        if (transcript.isBlank()) {
                            _events.tryEmit(
                                ElizaUiEvent.ShowNotice(
                                    "Voz de ${match.candidate.profileName} reconhecida, mas não entendi o comando. Tente novamente."
                                )
                            )
                            return@launch
                        }

                        submitUserMessage(
                            rawText = transcript,
                            isAuthorizedOwnerOrUi = match.candidate.isOwner
                        )
                    }
                }
            } finally {
                _isVoiceRecording.value = false
                _voiceRmsLevel.value = 0f
                ElizaBackgroundService.resumeMic(getApplication())
            }
        }
    }

    private fun verifyOfflineTranscriptSpeakerAndRun(transcript: String) {
        voiceCaptureJob?.cancel()
        voiceCaptureJob = viewModelScope.launch {
            val prefs = preferences.value
            val candidates = voiceProfileRepository.getEnrolledCandidates()
            if (!prefs.voiceSpeakerLockEnabled || candidates.isEmpty()) {
                submitUserMessage(transcript)
                return@launch
            }
            val ownerName = candidates.firstOrNull { it.isOwner }?.profileName ?: userName.value
            _events.tryEmit(ElizaUiEvent.ShowNotice("Confirmando sua voz… diga \"sou eu, pode continuar\"."))
            if (prefs.autoSpeakEnabled) {
                voiceManager.speak("Confirmando sua voz, diga: sou eu, pode continuar.")
                kotlinx.coroutines.delay(2_100L)
            }
            _isVoiceRecording.value = true
            try {
                val recorded = speakerVoiceRecorder.recordUtterance(
                    maxDurationMs = 3_800L,
                    minSpeechBeforeAutoStopMs = 550L,
                    silenceAutoStopMs = 900L,
                    preserveMusicPlayback = prefs.preserveMusicPlaybackEnabled
                ) { rms ->
                    _voiceRmsLevel.value = rms
                }
                _isVoiceRecording.value = false
                _voiceRmsLevel.value = 0f

                if (recorded == null || !recorded.hadClearSpeech) {
                    appendAndSaveLocalReply(
                        transcript,
                        "Não consegui confirmar sua voz a tempo. Comando bloqueado por segurança.",
                        prefs.autoSpeakEnabled
                    )
                    return@launch
                }
                when (val match = SpeakerRecognitionEngine.identifySpeaker(recorded.samples, candidates)) {
                    is SpeakerMatchResult.Matched -> {
                        if (!match.candidate.isAllowed) {
                            val blockedMsg = "Olá, ${match.candidate.profileName}. Reconheci sua voz, mas ${ownerName ?: "o proprietário"} ainda não permitiu seus comandos."
                            appendAndSaveLocalReply(transcript, blockedMsg, prefs.autoSpeakEnabled)
                        } else {
                            voiceProfileRepository.markVerified(match.candidate.id)
                            _recognizedSpeakerLabel.value = match.candidate.profileName
                            submitUserMessage(transcript, isAuthorizedOwnerOrUi = match.candidate.isOwner)
                        }
                    }

                    is SpeakerMatchResult.Unknown -> {
                        val pct = (match.bestConfidence * 100).toInt()
                        val blockedMsg = "Voz não reconhecida ($pct% de similaridade). Apenas ${ownerName ?: "o proprietário"} ou pessoas autorizadas podem executar comandos."
                        appendAndSaveLocalReply(transcript, blockedMsg, prefs.autoSpeakEnabled)
                    }

                    is SpeakerMatchResult.AudioTooQuiet -> {
                        val blockedMsg = "Áudio muito baixo para confirmar sua voz. Aproxime-se do microfone e tente novamente."
                        appendAndSaveLocalReply(transcript, blockedMsg, prefs.autoSpeakEnabled)
                    }
                }
            } finally {
                _isVoiceRecording.value = false
                _voiceRmsLevel.value = 0f
                ElizaBackgroundService.resumeMic(getApplication())
            }
        }
    }

    fun stopVoiceListening() {
        awaitingEnrollmentNameFromSpeech = false
        awaitingOfflineSpeakerVerifyForTranscript = false
        voiceCaptureJob?.cancel()
        speakerVoiceRecorder.cancelCurrentRecording()
        voiceManager.stopListening()
        _isVoiceRecording.value = false
        _voiceRmsLevel.value = 0f
        ElizaBackgroundService.resumeMic(getApplication())
    }

    fun openVoiceEnrollment(isOwner: Boolean = true) {
        ElizaBackgroundService.pauseMic(getApplication())
        voiceManager.stopListening()
        speakerVoiceRecorder.cancelCurrentRecording()
        val prefillName = if (isOwner) {
            userName.value.orEmpty()
        } else {
            ""
        }
        _voiceEnrollmentState.value = VoiceEnrollmentUiState(
            isOwner = isOwner,
            personName = prefillName,
            guestInitiallyAllowed = false
        )
    }

    fun dismissVoiceEnrollment() {
        awaitingEnrollmentNameFromSpeech = false
        voiceCaptureJob?.cancel()
        speakerVoiceRecorder.cancelCurrentRecording()
        voiceManager.stopListening()
        _isVoiceRecording.value = false
        _voiceRmsLevel.value = 0f
        _voiceEnrollmentState.value = null
        ElizaBackgroundService.resumeMic(getApplication())
    }

    fun setEnrollmentRoleIsOwner(isOwner: Boolean) {
        _voiceEnrollmentState.value = _voiceEnrollmentState.value?.copy(
            isOwner = isOwner,
            personName = if (isOwner && _voiceEnrollmentState.value?.personName.isNullOrBlank()) {
                userName.value.orEmpty()
            } else if (!isOwner && _voiceEnrollmentState.value?.personName == userName.value) {
                ""
            } else {
                _voiceEnrollmentState.value?.personName.orEmpty()
            },
            guestInitiallyAllowed = if (isOwner) true else false,
            statusMessage = null,
            statusIsError = false
        )
    }

    fun setEnrollmentGuestAllowed(allowed: Boolean) {
        _voiceEnrollmentState.value = _voiceEnrollmentState.value?.copy(
            guestInitiallyAllowed = allowed
        )
    }

    fun updateEnrollmentName(name: String) {
        _voiceEnrollmentState.value = _voiceEnrollmentState.value?.copy(
            personName = name,
            statusIsError = false
        )
    }

    fun listenNameForVoiceEnrollment() {
        if (_voiceEnrollmentState.value == null) return
        voiceCaptureJob?.cancel()
        speakerVoiceRecorder.cancelCurrentRecording()
        voiceManager.stopListening()
        awaitingEnrollmentNameFromSpeech = true
        _voiceEnrollmentState.value = _voiceEnrollmentState.value?.copy(
            isListeningName = true,
            isRecordingAcoustic = false,
            rmsLevel = 0f,
            statusMessage = "Diga seu nome (ex: \"Meu nome é Paulo\").",
            statusIsError = false
        )
        val prefs = preferences.value
        val onlineNow = isOnline.value
        val canTranscribeFallback = onlineNow &&
            !prefs.localPrivacyMode &&
            prefs.internetAccessAllowed &&
            prefs.aiAssistantEnabled

        voiceCaptureJob = viewModelScope.launch {
            ElizaBackgroundService.pauseMicAndAwaitRelease(getApplication())
            if (_voiceEnrollmentState.value == null || !awaitingEnrollmentNameFromSpeech) return@launch
            if (!voiceManager.isSpeechRecognitionAvailable) {
                awaitingEnrollmentNameFromSpeech = false
                if (canTranscribeFallback) {
                    listenNameViaCloudRecorderFallback()
                } else {
                    _voiceEnrollmentState.value = _voiceEnrollmentState.value?.copy(
                        isListeningName = false,
                        rmsLevel = 0f,
                        statusMessage = "Reconhecimento de fala indisponível no aparelho. Digite seu nome abaixo e grave sua amostra de voz.",
                        statusIsError = true
                    )
                }
                return@launch
            }
            val preferOffline = !onlineNow || prefs.localPrivacyMode
            voiceManager.startListening(
                preferOffline = preferOffline,
                allowOnlineFallback = onlineNow && !prefs.localPrivacyMode && prefs.internetAccessAllowed
            )
        }
    }

    private fun listenNameViaCloudRecorderFallback() {
        if (_voiceEnrollmentState.value == null) return
        voiceCaptureJob?.cancel()
        voiceCaptureJob = viewModelScope.launch {
            _isVoiceRecording.value = true
            _voiceEnrollmentState.value = _voiceEnrollmentState.value?.copy(
                isListeningName = true,
                isRecordingAcoustic = false,
                rmsLevel = 0f,
                statusMessage = "Capturando sua voz diretamente… diga: \"Meu nome é Paulo\".",
                statusIsError = false
            )
            try {
                ElizaBackgroundService.pauseMicAndAwaitRelease(getApplication())
                val prefs = preferences.value
                val recorded = speakerVoiceRecorder.recordUtterance(
                    maxDurationMs = 4_500L,
                    minSpeechBeforeAutoStopMs = 700L,
                    silenceAutoStopMs = 1_000L,
                    preserveMusicPlayback = prefs.preserveMusicPlaybackEnabled
                ) { rms ->
                    _voiceRmsLevel.value = rms
                    _voiceEnrollmentState.value = _voiceEnrollmentState.value?.copy(rmsLevel = rms)
                }
                if (recorded == null) {
                    _voiceEnrollmentState.value = _voiceEnrollmentState.value?.copy(
                        isListeningName = false,
                        rmsLevel = 0f,
                        statusMessage = "Não consegui acessar o microfone. Digite seu nome abaixo e grave a amostra de voz.",
                        statusIsError = true
                    )
                    return@launch
                }

                val extractedVoice = SpeakerRecognitionEngine.extractVoiceprint(recorded.samples)
                val transcript = try {
                    aiService.transcribeVoiceWav(recorded.wavBytes)
                } catch (_: Exception) {
                    ""
                }

                val spokenName = if (transcript.isNotBlank()) {
                    SpeakerRecognitionEngine.extractSpokenName(transcript).ifBlank { transcript.trim() }
                } else {
                    ""
                }

                val currentState = _voiceEnrollmentState.value ?: return@launch
                val validVoiceprint = extractedVoice?.takeIf { it.quality.isSufficientForEnrollment }
                val mergedEmbedding = if (validVoiceprint != null) {
                    val prev = currentState.capturedEmbedding
                    if (prev != null) {
                        SpeakerRecognitionEngine.mergeEmbeddings(prev, 1, validVoiceprint.embedding)
                    } else {
                        validVoiceprint.embedding
                    }
                } else {
                    currentState.capturedEmbedding
                }

                if (spokenName.isNotBlank()) {
                    val msg = if (validVoiceprint != null && currentState.capturedEmbedding == null) {
                        "Nome \"$spokenName\" e amostra inicial de voz capturados! Toque em Salvar ou reforce sua voz abaixo."
                    } else {
                        "Nome \"$spokenName\" reconhecido! Agora grave sua assinatura acústica abaixo."
                    }
                    _voiceEnrollmentState.value = currentState.copy(
                        personName = spokenName,
                        isListeningName = false,
                        rmsLevel = 0f,
                        capturedEmbedding = mergedEmbedding,
                        statusMessage = msg,
                        statusIsError = false
                    )
                } else {
                    _voiceEnrollmentState.value = currentState.copy(
                        isListeningName = false,
                        rmsLevel = 0f,
                        capturedEmbedding = mergedEmbedding,
                        statusMessage = if (validVoiceprint != null) {
                            "Amostra de voz capturada, mas não entendi o nome. Digite seu nome acima e toque em Salvar."
                        } else {
                            "Não entendi o nome falado. Digite seu nome abaixo e toque em Gravar amostra de voz."
                        },
                        statusIsError = validVoiceprint == null
                    )
                }
            } finally {
                _isVoiceRecording.value = false
                _voiceRmsLevel.value = 0f
            }
        }
    }

    fun recordAcousticSampleForEnrollment() {
        val current = _voiceEnrollmentState.value ?: return
        if (current.isRecordingAcoustic) return
        voiceManager.stopListening()
        awaitingEnrollmentNameFromSpeech = false
        voiceCaptureJob?.cancel()
        voiceCaptureJob = viewModelScope.launch {
            _isVoiceRecording.value = true
            _voiceEnrollmentState.value = _voiceEnrollmentState.value?.copy(
                isListeningName = false,
                isRecordingAcoustic = true,
                rmsLevel = 0f,
                statusMessage = "Gravando sua voz… fale em tom natural por cerca de 3 segundos.",
                statusIsError = false
            )
            try {
                ElizaBackgroundService.pauseMicAndAwaitRelease(getApplication())
                val prefs = preferences.value
                val recorded = speakerVoiceRecorder.recordUtterance(
                    maxDurationMs = 5_000L,
                    minSpeechBeforeAutoStopMs = 950L,
                    silenceAutoStopMs = 1_050L,
                    preserveMusicPlayback = prefs.preserveMusicPlaybackEnabled
                ) { rms ->
                    _voiceRmsLevel.value = rms
                    _voiceEnrollmentState.value = _voiceEnrollmentState.value?.copy(rmsLevel = rms)
                }
                if (recorded == null) {
                    _voiceEnrollmentState.value = _voiceEnrollmentState.value?.copy(
                        isRecordingAcoustic = false,
                        rmsLevel = 0f,
                        statusMessage = "Não foi possível abrir o microfone. Verifique a permissão de áudio e tente novamente.",
                        statusIsError = true
                    )
                    return@launch
                }
                val extracted = SpeakerRecognitionEngine.extractVoiceprint(recorded.samples)
                if (extracted == null) {
                    _voiceEnrollmentState.value = _voiceEnrollmentState.value?.copy(
                        isRecordingAcoustic = false,
                        rmsLevel = 0f,
                        statusMessage = "Áudio muito baixo ou mudo. Fale mais perto do microfone em tom natural.",
                        statusIsError = true
                    )
                    return@launch
                }
                if (!extracted.quality.isSufficientForEnrollment) {
                    _voiceEnrollmentState.value = _voiceEnrollmentState.value?.copy(
                        isRecordingAcoustic = false,
                        rmsLevel = 0f,
                        statusMessage = "Captei apenas ${extracted.quality.durationMs}ms de fala. Fale uma frase completa (cerca de 2 segundos).",
                        statusIsError = true
                    )
                    return@launch
                }
                val prevEmbedding = _voiceEnrollmentState.value?.capturedEmbedding
                val finalEmbedding = if (prevEmbedding != null) {
                    SpeakerRecognitionEngine.mergeEmbeddings(prevEmbedding, 1, extracted.embedding)
                } else {
                    extracted.embedding
                }
                val msg = if (prevEmbedding != null) {
                    "Amostra reforçada (${extracted.quality.durationMs}ms de voz). Assinatura ainda mais precisa!"
                } else {
                    "Voz capturada com sucesso (${extracted.quality.durationMs}ms de voz). Toque em Salvar ou reforce com outra frase."
                }
                _voiceEnrollmentState.value = _voiceEnrollmentState.value?.copy(
                    isRecordingAcoustic = false,
                    rmsLevel = 0f,
                    capturedEmbedding = finalEmbedding,
                    statusMessage = msg,
                    statusIsError = false
                )
            } finally {
                _isVoiceRecording.value = false
                _voiceRmsLevel.value = 0f
            }
        }
    }

    fun cancelActiveVoiceRecording() {
        awaitingEnrollmentNameFromSpeech = false
        voiceManager.stopListening()
        speakerVoiceRecorder.cancelCurrentRecording()
        _voiceEnrollmentState.value = _voiceEnrollmentState.value?.copy(
            isListeningName = false,
            rmsLevel = 0f
        )
    }

    fun saveVoiceEnrollment() {
        val state = _voiceEnrollmentState.value ?: return
        val cleanName = state.personName.trim()
        val embedding = state.capturedEmbedding ?: return
        if (cleanName.isEmpty()) return

        viewModelScope.launch {
            voiceProfileRepository.enrollOrUpdateVoice(
                profileName = cleanName,
                isOwner = state.isOwner,
                isAllowed = if (state.isOwner) true else state.guestInitiallyAllowed,
                embedding = embedding
            )
            if (state.isOwner) {
                longTermMemoryRepository.savePreference("Perfil", "Nome do usuário", cleanName)
                preferencesRepository.setVoiceSpeakerLockEnabled(true)
            }
            _voiceEnrollmentState.value = null
            val confirmation = if (state.isOwner) {
                "Perfeito, $cleanName! Cadastrei sua voz de proprietário, memorizei seu nome e ativei o reconhecimento de voz. Só aceitarei seus comandos ou de quem você permitir."
            } else if (state.guestInitiallyAllowed) {
                "Voz de $cleanName cadastrada e já autorizada a enviar comandos."
            } else {
                "Voz de $cleanName cadastrada como bloqueada por padrão. Somente você pode liberar quando quiser na aba Vozes."
            }
            appendAndSaveLocalReply("Cadastrar voz de $cleanName", confirmation, preferences.value.autoSpeakEnabled)
            _events.tryEmit(ElizaUiEvent.ShowNotice("Perfil de voz \"$cleanName\" salvo."))
            ElizaBackgroundService.resumeMic(getApplication())
        }
    }

    fun setVoiceSpeakerLockEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setVoiceSpeakerLockEnabled(enabled)
            _events.tryEmit(
                ElizaUiEvent.ShowNotice(
                    if (enabled) {
                        "Bloqueio por reconhecimento de voz ativado."
                    } else {
                        "Bloqueio por reconhecimento de voz desativado."
                    }
                )
            )
        }
    }

    fun setVoiceProfileAllowed(profileId: Long, allowed: Boolean) {
        viewModelScope.launch {
            voiceProfileRepository.setProfileAllowed(profileId, allowed)
        }
    }

    fun deleteVoiceProfile(profileId: Long) {
        viewModelScope.launch {
            voiceProfileRepository.deleteProfile(profileId)
        }
    }

    fun verifyCurrentSpeakerOnce() {
        voiceCaptureJob?.cancel()
        voiceManager.stopListening()
        voiceCaptureJob = viewModelScope.launch {
            val candidates = voiceProfileRepository.getEnrolledCandidates()
            val prefs = preferences.value
            if (candidates.isEmpty()) {
                appendAndSaveLocalReply(
                    "Quem está falando?",
                    "Nenhuma voz foi cadastrada ainda. Abra Vozes na Central Eliza ou diga \"cadastrar minha voz\".",
                    prefs.autoSpeakEnabled
                )
                return@launch
            }
            ElizaBackgroundService.pauseMicAndAwaitRelease(getApplication())
            _isVoiceRecording.value = true
            _events.tryEmit(ElizaUiEvent.ShowNotice("Fale uma frase curta para identificar quem está falando…"))
            try {
                val recorded = speakerVoiceRecorder.recordUtterance(
                    maxDurationMs = 4_000L,
                    minSpeechBeforeAutoStopMs = 700L,
                    silenceAutoStopMs = 950L,
                    preserveMusicPlayback = prefs.preserveMusicPlaybackEnabled
                ) { rms ->
                    _voiceRmsLevel.value = rms
                }
                _isVoiceRecording.value = false
                _voiceRmsLevel.value = 0f

                if (recorded == null || !recorded.hadClearSpeech) {
                    appendAndSaveLocalReply(
                        "Quem está falando?",
                        "Não ouvi voz clara suficiente para identificar.",
                        prefs.autoSpeakEnabled
                    )
                    return@launch
                }
                val ownerName = candidates.firstOrNull { it.isOwner }?.profileName
                val reply = when (val match = SpeakerRecognitionEngine.identifySpeaker(recorded.samples, candidates)) {
                    is SpeakerMatchResult.AudioTooQuiet ->
                        "Áudio muito baixo para identificar a voz."
                    is SpeakerMatchResult.Unknown -> {
                        _recognizedSpeakerLabel.value = null
                        "Não reconheci esta voz (similaridade ${(match.bestConfidence * 100).toInt()}%)." +
                            if (!ownerName.isNullOrBlank()) " Apenas $ownerName ou pessoas autorizadas estão cadastradas." else ""
                    }
                    is SpeakerMatchResult.Matched -> {
                        voiceProfileRepository.markVerified(match.candidate.id)
                        _recognizedSpeakerLabel.value = match.candidate.profileName
                        val pct = (match.confidence * 100).toInt()
                        val role = when {
                            match.candidate.isOwner -> "Proprietário"
                            match.candidate.isAllowed -> "Convidado autorizado"
                            else -> "Convidado bloqueado"
                        }
                        "Voz reconhecida: ${match.candidate.profileName} ($role · $pct% de confiança)."
                    }
                }
                appendAndSaveLocalReply("Quem está falando?", reply, prefs.autoSpeakEnabled)
            } finally {
                _isVoiceRecording.value = false
                _voiceRmsLevel.value = 0f
                ElizaBackgroundService.resumeMic(getApplication())
            }
        }
    }

    fun attachFileFromUri(uri: Uri, persistPermission: Boolean = true) {
        if (persistPermission) {
            fileManager.tryTakePersistableReadPermission(uri)
        }
        viewModelScope.launch {
            val result = fileManager.readFile(uri)
            result.onSuccess { file ->
                _attachedFile.value = file
                _folderEntries.value = null
                _events.tryEmit(
                    ElizaUiEvent.ShowNotice(
                        "Arquivo \"${file.displayName}\" carregado. Pergunte ou toque em enviar."
                    )
                )
            }.onFailure { err ->
                Log.e(TAG, "Failed to read device file", err)
                _events.tryEmit(
                    ElizaUiEvent.ShowNotice(
                        err.localizedMessage ?: "Não foi possível ler este arquivo."
                    )
                )
            }
        }
    }

    fun clearAttachedFile() {
        _attachedFile.value = null
    }

    fun loadFolderContents(treeUri: Uri) {
        fileManager.tryTakePersistableReadPermission(treeUri)
        viewModelScope.launch {
            fileManager.listFolderContents(treeUri)
                .onSuccess { entries ->
                    _folderEntries.value = entries
                }
                .onFailure { err ->
                    Log.e(TAG, "Failed to list folder", err)
                    _events.tryEmit(
                        ElizaUiEvent.ShowNotice(
                            err.localizedMessage ?: "Não foi possível listar a pasta."
                        )
                    )
                }
        }
    }

    fun dismissFolderDialog() {
        _folderEntries.value = null
    }

    fun openCreateFileDialog(initialFileName: String = "nota_eliza.txt") {
        _pendingCreateFileName.value = initialFileName
    }

    fun dismissCreateFileDialog() {
        _pendingCreateFileName.value = null
    }

    fun createCustomTextFile(fileName: String, contentText: String) {
        val cleanName = com.example.domain.CreateFileParser.sanitizeFileName(fileName)
        _pendingCreateFileName.value = null
        executeCreateFile(
            userPrompt = "Criar arquivo \"$cleanName\"",
            action = ElizaAction.CreateFile(
                fileName = cleanName,
                explicitContent = contentText,
                generationTopic = null
            )
        )
    }

    private fun executeCreateFile(userPrompt: String, action: ElizaAction.CreateFile) {
        val loadingId = "create_file_${System.nanoTime()}"
        val onlineNow = isOnline.value
        val currentPrefs = preferences.value
        val canUseNetwork = onlineNow && !currentPrefs.localPrivacyMode && currentPrefs.internetAccessAllowed
        val aiEnabled = canUseNetwork && currentPrefs.aiAssistantEnabled

        viewModelScope.launch {
            _aiState.value = AiRequestState.Loading
            appendMessageItem(
                ChatMessageItem(
                    id = loadingId,
                    isUser = false,
                    text = "",
                    source = InteractionSource.COMMAND,
                    isStreaming = true
                )
            )

            try {
                val finalContent = when {
                    action.explicitContent != null -> action.explicitContent
                    action.generationTopic != null && aiEnabled -> {
                        val internetContext = InternetLookupService.gatherContextIfNeeded(action.generationTopic)
                        val generationPrompt =
                            "Escreva exclusivamente o conteúdo pronto para salvar no arquivo de texto " +
                                "\"${action.fileName}\" sobre: ${action.generationTopic}. " +
                                "Não inclua introduções conversacionais, nem cercas de código markdown."
                        aiService.streamReply(
                            userMessage = generationPrompt,
                            recentTurns = emptyList(),
                            attachedFile = null,
                            learnedContext = emptyList(),
                            internetContext = internetContext,
                            useGoogleSearch = true,
                            onPartialText = {}
                        )
                    }
                    action.generationTopic != null -> {
                        "${action.generationTopic}\n\n(Arquivo criado localmente pela ElizaAI)"
                    }
                    else -> ""
                }

                val result = fileManager.createTextFile(action.fileName, finalContent)
                result.onSuccess { created ->
                    _aiState.value = AiRequestState.Idle
                    val preview = finalContent.trim().take(240).let { snippet ->
                        if (finalContent.trim().length > 240) "$snippet…" else snippet
                    }
                    val replyText = buildString {
                        append("Arquivo \"${created.displayName}\" criado e salvo em ${created.locationDescription}.")
                        if (preview.isNotBlank()) {
                            append("\n\nConteúdo:\n$preview")
                        }
                    }
                    val urlString = created.uri.toString()
                    _messages.value = _messages.value.map { item ->
                        if (item.id == loadingId) {
                            item.copy(
                                text = replyText,
                                actionUrl = urlString,
                                actionLabel = "Abrir arquivo",
                                isStreaming = false
                            )
                        } else {
                            item
                        }
                    }
                    if (preferences.value.autoSpeakEnabled) {
                        voiceManager.speak("Arquivo ${created.displayName} criado e salvo em ${created.locationDescription}.")
                    }
                    interactionRepository.saveInteraction(
                        InteractionEntity(
                            userMessage = userPrompt,
                            assistantResponse = replyText,
                            source = InteractionSource.COMMAND.name,
                            actionUrl = urlString,
                            actionLabel = "Abrir arquivo"
                        )
                    )
                }.onFailure { err ->
                    Log.e(TAG, "Failed to create device file", err)
                    removeBubble(loadingId)
                    _aiState.value = AiRequestState.Error(
                        err.localizedMessage ?: "Não foi possível criar o arquivo."
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "CreateFile failed", e)
                removeBubble(loadingId)
                _aiState.value = AiRequestState.Error(
                    e.localizedMessage ?: "Falha ao criar o arquivo."
                )
            }
        }
    }

    fun submitTypedInput() {
        val text = _inputText.value.trim()
        val hasFile = _attachedFile.value != null
        if (text.isEmpty() && !hasFile) return
        val effectivePrompt = text.ifEmpty { "Analise e resuma este arquivo." }
        _inputText.value = ""
        submitUserMessage(effectivePrompt)
    }

    fun retryLastFailedQuery() {
        val query = lastFailedQuery ?: return
        val attachment = lastFailedAttachment
        submitUserMessage(query, appendUserBubble = false, overrideAttachment = attachment)
    }

    fun dismissError() {
        _aiState.value = AiRequestState.Idle
    }

    fun onContactsPermissionResult(granted: Boolean) {
        val pending = pendingWhatsAppAction ?: return
        pendingWhatsAppAction = null

        val responseText = when (
            val outcome = DeviceMessagingHelper.sendWhatsAppMessage(
                context = getApplication(),
                recipientQuery = pending.recipient,
                messageBody = pending.message,
                allowPermissionPrompt = false
            )
        ) {
            is WhatsAppOutcome.Opened -> outcome.message
            is WhatsAppOutcome.NotInstalled -> "WhatsApp não está instalado neste dispositivo."
            is WhatsAppOutcome.Failed -> outcome.message
            is WhatsAppOutcome.NeedsContactsPermission ->
                "Abri o WhatsApp para você escolher o contato manualmente."
        }

        appendMessageItem(
            ChatMessageItem(
                id = "wa_${System.nanoTime()}",
                isUser = false,
                text = responseText,
                source = InteractionSource.COMMAND
            )
        )
        if (preferences.value.autoSpeakEnabled) {
            voiceManager.speak(responseText)
        }
        viewModelScope.launch {
            interactionRepository.saveInteraction(
                InteractionEntity(
                    userMessage = "WhatsApp para ${pending.recipient ?: "contato"}",
                    assistantResponse = responseText,
                    source = InteractionSource.COMMAND.name
                )
            )
        }
    }

    fun openProjectStudio(initialTab: Int? = null) {
        _projectStudioState.update { state ->
            state.copy(
                selectedTab = initialTab ?: state.selectedTab,
                statusMessage = null,
                statusIsError = false
            )
        }
        _showProjectStudio.value = true
        _events.tryEmit(ElizaUiEvent.OpenProjectStudioModal)
        if (_projectStudioState.value.activeWorkspace == null) {
            val latest = projectWorkspaces.value.firstOrNull()
            if (latest != null) {
                selectProjectWorkspace(latest)
            }
        }
    }

    fun dismissProjectStudio() {
        _showProjectStudio.value = false
    }

    fun setProjectStudioTab(tabIndex: Int) {
        _projectStudioState.update { it.copy(selectedTab = tabIndex.coerceIn(0, 2)) }
    }

    fun selectProjectFile(relativePath: String) {
        _projectStudioState.update { state ->
            val next = if (state.selectedFilePath == relativePath) null else relativePath
            state.copy(selectedFilePath = next)
        }
    }

    fun linkLocalProjectFolder(treeUri: Uri) {
        _showProjectStudio.value = true
        _events.tryEmit(ElizaUiEvent.OpenProjectStudioModal)
        val hasWrite = fileManager.tryTakePersistableReadWritePermission(treeUri)
        val folderName = fileManager.extractTreeDisplayName(treeUri)
        viewModelScope.launch {
            _projectStudioState.update {
                it.copy(
                    isScanning = true,
                    selectedTab = 0,
                    statusMessage = "Escaneando arquivos de \"$folderName\"…",
                    statusIsError = false
                )
            }
            val scanResult = fileManager.scanProjectTree(treeUri)
            scanResult.onSuccess { files ->
                val stack = ProjectWorkspaceEngine.detectStack(
                    paths = files.map { it.relativePath },
                    sampleTextMap = files.take(8).associate { it.relativePath to it.content }
                )
                val findings = ProjectWorkspaceEngine.auditProjectFiles(files)
                val workspace = projectWorkspaceRepository.upsertSafWorkspace(
                    name = folderName,
                    treeUriString = treeUri.toString(),
                    detectedStack = stack
                )
                val summary = ProjectWorkspaceEngine.formatAuditReport(workspace.name, stack, files, findings)
                projectWorkspaceRepository.updateAudit(workspace.id, stack, summary)
                _projectStudioState.update {
                    it.copy(
                        activeWorkspace = workspace.copy(lastReviewSummary = summary),
                        scannedFiles = files,
                        selectedFilePath = null,
                        auditFindings = findings,
                        isScanning = false,
                        provisionTargetName = workspace.name,
                        statusMessage = if (hasWrite) {
                            "${files.size} arquivos carregados ($stack). Permissão de leitura e gravação ativa."
                        } else {
                            "${files.size} arquivos carregados ($stack). Leitura ativa."
                        },
                        statusIsError = false
                    )
                }
            }.onFailure { err ->
                _projectStudioState.update {
                    it.copy(
                        isScanning = false,
                        statusMessage = err.localizedMessage ?: "Não foi possível escanear esta pasta.",
                        statusIsError = true
                    )
                }
            }
        }
    }

    fun importGithubProject(repoInput: String) {
        val currentPrefs = preferences.value
        val canUseNet = isOnline.value && !currentPrefs.localPrivacyMode && currentPrefs.internetAccessAllowed
        if (!canUseNet) {
            _projectStudioState.update {
                it.copy(
                    statusMessage = "Rede bloqueada ou offline. Conecte-se para escanear um repositório do GitHub.",
                    statusIsError = true
                )
            }
            return
        }
        viewModelScope.launch {
            _projectStudioState.update {
                it.copy(
                    isScanning = true,
                    selectedTab = 0,
                    statusMessage = "Lendo árvore de arquivos de \"$repoInput\" no GitHub…",
                    statusIsError = false
                )
            }
            ProjectWorkspaceEngine.fetchPublicGithubProject(repoInput)
                .onSuccess { (slug, stack, files) ->
                    val findings = ProjectWorkspaceEngine.auditProjectFiles(files)
                    val summary = ProjectWorkspaceEngine.formatAuditReport(slug, stack, files, findings)
                    val workspace = projectWorkspaceRepository.upsertGithubWorkspace(
                        repoSlug = slug,
                        detectedStack = stack,
                        summary = summary
                    )
                    _projectStudioState.update {
                        it.copy(
                            activeWorkspace = workspace,
                            scannedFiles = files,
                            selectedFilePath = null,
                            auditFindings = findings,
                            isScanning = false,
                            provisionTargetName = workspace.name,
                            statusMessage = "Repositório $slug carregado (${files.size} arquivos · $stack).",
                            statusIsError = false
                        )
                    }
                }
                .onFailure { err ->
                    _projectStudioState.update {
                        it.copy(
                            isScanning = false,
                            statusMessage = err.localizedMessage ?: "Falha ao ler repositório do GitHub.",
                            statusIsError = true
                        )
                    }
                }
        }
    }

    fun selectProjectWorkspace(workspace: ProjectWorkspaceEntity) {
        viewModelScope.launch {
            _projectStudioState.update {
                it.copy(
                    activeWorkspace = workspace,
                    provisionTargetName = workspace.name,
                    reviewOutput = workspace.lastReviewSummary.ifBlank { it.reviewOutput },
                    statusMessage = "Carregando ${workspace.name}…",
                    statusIsError = false
                )
            }
            rescanWorkspaceEntity(workspace)
        }
    }

    fun rescanActiveWorkspace() {
        val current = _projectStudioState.value.activeWorkspace ?: return
        viewModelScope.launch {
            rescanWorkspaceEntity(current)
        }
    }

    private suspend fun rescanWorkspaceEntity(workspace: ProjectWorkspaceEntity) {
        _projectStudioState.update { it.copy(isScanning = true, statusIsError = false) }
        if (workspace.sourceType == "SAF_FOLDER" && workspace.treeUriString.isNotBlank()) {
            val uri = runCatching { Uri.parse(workspace.treeUriString) }.getOrNull()
            if (uri == null) {
                _projectStudioState.update {
                    it.copy(isScanning = false, statusMessage = "URI da pasta inválida.", statusIsError = true)
                }
                return
            }
            fileManager.scanProjectTree(uri)
                .onSuccess { files ->
                    val stack = ProjectWorkspaceEngine.detectStack(
                        paths = files.map { it.relativePath },
                        sampleTextMap = files.take(8).associate { it.relativePath to it.content }
                    )
                    val findings = ProjectWorkspaceEngine.auditProjectFiles(files)
                    projectWorkspaceRepository.updateAudit(workspace.id, stack, workspace.lastReviewSummary)
                    _projectStudioState.update {
                        it.copy(
                            activeWorkspace = workspace.copy(detectedStack = stack),
                            scannedFiles = files,
                            auditFindings = findings,
                            isScanning = false,
                            statusMessage = "${files.size} arquivos atualizados ($stack).",
                            statusIsError = false
                        )
                    }
                }
                .onFailure {
                    _projectStudioState.update {
                        it.copy(
                            isScanning = false,
                            statusMessage = "Permissão da pasta expirou ou foi movida. Toque em \"Vincular pasta\" novamente.",
                            statusIsError = true
                        )
                    }
                }
        } else if (workspace.sourceType == "GITHUB" && workspace.githubRepo.isNotBlank()) {
            val prefs = preferences.value
            if (!isOnline.value || prefs.localPrivacyMode || !prefs.internetAccessAllowed) {
                _projectStudioState.update {
                    it.copy(
                        isScanning = false,
                        scannedFiles = emptyList(),
                        auditFindings = emptyList(),
                        statusMessage = "Modo offline: última revisão salva restaurada para ${workspace.name}.",
                        statusIsError = false
                    )
                }
                return
            }
            ProjectWorkspaceEngine.fetchPublicGithubProject(workspace.githubRepo)
                .onSuccess { (_, stack, files) ->
                    val findings = ProjectWorkspaceEngine.auditProjectFiles(files)
                    _projectStudioState.update {
                        it.copy(
                            activeWorkspace = workspace.copy(detectedStack = stack),
                            scannedFiles = files,
                            auditFindings = findings,
                            isScanning = false,
                            statusMessage = "${files.size} arquivos sincronizados de ${workspace.githubRepo}.",
                            statusIsError = false
                        )
                    }
                }
                .onFailure { err ->
                    _projectStudioState.update {
                        it.copy(
                            isScanning = false,
                            statusMessage = err.localizedMessage ?: "Não foi possível sincronizar o repositório.",
                            statusIsError = true
                        )
                    }
                }
        } else {
            _projectStudioState.update { it.copy(isScanning = false, statusMessage = null) }
        }
    }

    fun deleteProjectWorkspace(workspaceId: Long) {
        viewModelScope.launch {
            projectWorkspaceRepository.deleteWorkspace(workspaceId)
            _projectStudioState.update { state ->
                if (state.activeWorkspace?.id == workspaceId) {
                    ProjectStudioUiState(selectedTab = state.selectedTab)
                } else {
                    state
                }
            }
        }
    }

    fun runProjectReview(mode: String, snippetOrFile: String? = null) {
        val studio = _projectStudioState.value
        val prefs = preferences.value
        val canUseNet = isOnline.value && !prefs.localPrivacyMode && prefs.internetAccessAllowed
        val canUseCloudAi = canUseNet && prefs.aiAssistantEnabled

        viewModelScope.launch {
            _projectStudioState.update {
                it.copy(
                    selectedTab = 1,
                    isReviewing = true,
                    statusMessage = "Analisando projeto com ElizaAI…",
                    statusIsError = false
                )
            }

            if (mode != "SNIPPET" && studio.scannedFiles.isEmpty()) {
                _projectStudioState.update {
                    it.copy(
                        isReviewing = false,
                        statusMessage = "Vincule uma pasta ou importe um repositório antes, ou cole um trecho de código abaixo.",
                        statusIsError = true
                    )
                }
                return@launch
            }

            if (!canUseCloudAi) {
                val report = if (mode == "SNIPPET" && !snippetOrFile.isNullOrBlank()) {
                    val pseudo = ProjectSourceFile(
                        relativePath = "trecho_colado.txt",
                        content = snippetOrFile,
                        sizeBytes = snippetOrFile.toByteArray().size.toLong(),
                        lineCount = snippetOrFile.lines().size
                    )
                    val findings = ProjectWorkspaceEngine.auditProjectFiles(listOf(pseudo))
                    ProjectWorkspaceEngine.formatAuditReport("Trecho Colado", "Análise Estática", listOf(pseudo), findings)
                } else {
                    val wsName = studio.activeWorkspace?.name ?: "Projeto Local"
                    val stack = studio.activeWorkspace?.detectedStack ?: "Projeto"
                    ProjectWorkspaceEngine.formatAuditReport(wsName, stack, studio.scannedFiles, studio.auditFindings)
                }
                _projectStudioState.update {
                    it.copy(
                        isReviewing = false,
                        reviewOutput = report,
                        reviewProviderLabel = "Auditor Estático Local (Offline)",
                        statusMessage = "Auditoria local concluída.",
                        statusIsError = false
                    )
                }
                return@launch
            }

            val wsName = studio.activeWorkspace?.name ?: "Projeto"
            val stack = studio.activeWorkspace?.detectedStack ?: "Software"
            val focusedPath = if (mode == "FILE_REVIEW") snippetOrFile else null
            val projectContext = if (studio.scannedFiles.isNotEmpty()) {
                ProjectWorkspaceEngine.buildProjectContextForAi(
                    projectName = wsName,
                    stack = stack,
                    files = studio.scannedFiles,
                    findings = studio.auditFindings,
                    focusedFilePath = focusedPath
                )
            } else {
                ""
            }

            val prompt = when (mode) {
                "SUGGESTIONS" -> "Faça uma análise construtiva do projeto abaixo em português do Brasil e forneça sugestões priorizadas de melhoria: refatorações, performance, UX/DX, testes e próximos arquivos que vale provisionar.\n\n$projectContext"
                "SECURITY" -> "Faça uma auditoria focada em segurança, vulnerabilidades, tratamento de erros, validação de entradas, permissões e segredos expostos no projeto abaixo (em português do Brasil).\n\n$projectContext"
                "ARCHITECTURE" -> "Avalie a arquitetura, organização de pastas, modularização e escalabilidade do projeto abaixo e proponha um plano técnico objetivo em português do Brasil.\n\n$projectContext"
                "FILE_REVIEW" -> "Faça um code review detalhado focando especialmente no arquivo \"$focusedPath\" no contexto do projeto abaixo (em português do Brasil), apontando bugs, edge cases e melhorias concretas com trechos corrigidos quando útil.\n\n$projectContext"
                "SNIPPET" -> buildString {
                    append("Revise e responda em português do Brasil sobre o seguinte código/solicitação técnica. Aponte bugs, riscos de segurança e sugestões práticas de melhoria:\n\n")
                    append(snippetOrFile.orEmpty())
                    if (projectContext.isNotBlank()) {
                        append("\n\nContexto resumido do projeto ativo:\n")
                        append(projectContext.take(6_000))
                    }
                }
                else -> "Faça um Code Review técnico completo em português do Brasil do projeto abaixo: liste bugs potenciais, riscos de segurança, dívidas técnicas e sugestões acionáveis por arquivo.\n\n$projectContext"
            }

            try {
                val res = aiOrchestrator.orchestrateReply(
                    userMessage = prompt,
                    recentTurns = emptyList(),
                    attachedFile = null,
                    learnedContext = emptyList(),
                    memoryContext = emptyList(),
                    internetContext = null,
                    useGoogleSearch = false,
                    orchestrationMode = prefs.aiOrchestrationMode
                ) { partial ->
                    _projectStudioState.update { it.copy(reviewOutput = partial) }
                }
                studio.activeWorkspace?.let { ws ->
                    projectWorkspaceRepository.updateAudit(ws.id, stack, res.text)
                }
                _projectStudioState.update {
                    it.copy(
                        isReviewing = false,
                        reviewOutput = res.text,
                        reviewProviderLabel = res.providerLabel,
                        statusMessage = "Revisão concluída (${res.providerLabel}).",
                        statusIsError = false
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Project AI review failed", e)
                _projectStudioState.update {
                    it.copy(
                        isReviewing = false,
                        statusMessage = e.localizedMessage ?: "Falha na revisão com IA.",
                        statusIsError = true
                    )
                }
            }
        }
    }

    fun sendProjectReviewToChat(reviewText: String) {
        if (reviewText.isBlank()) return
        val wsName = _projectStudioState.value.activeWorkspace?.name ?: "Projeto"
        appendAndSaveLocalReply(
            userPrompt = "Revisão técnica: $wsName",
            replyText = reviewText,
            autoSpeak = false
        )
        _showProjectStudio.value = false
        _events.tryEmit(ElizaUiEvent.ShowNotice("Revisão enviada para a conversa principal."))
    }

    fun previewTemplateProvision(kind: ProvisionTemplateKind, targetNameInput: String) {
        val studio = _projectStudioState.value
        val name = studio.activeWorkspace?.name ?: targetNameInput.trim().ifBlank { "MeuProjetoEliza" }
        val stack = studio.activeWorkspace?.detectedStack ?: when (kind) {
            ProvisionTemplateKind.STARTER_NODE_TS_API -> "Node.js API · TypeScript"
            ProvisionTemplateKind.STARTER_PYTHON_FASTAPI -> "Python FastAPI"
            ProvisionTemplateKind.STARTER_KOTLIN_MODULE -> "Android / Kotlin"
            else -> "Projeto"
        }
        val files = ProjectWorkspaceEngine.buildTemplateFiles(
            kind = kind,
            projectName = name,
            detectedStack = stack,
            files = studio.scannedFiles,
            findings = studio.auditFindings
        )
        _projectStudioState.update {
            it.copy(
                selectedTab = 2,
                provisionTargetName = name,
                pendingProvisionSummary = "Template \"${kind.titlePt}\" pronto (${files.size} arquivo(s))",
                pendingProvisionFiles = files,
                statusMessage = "Prévia gerada! Revise os arquivos e toque em Gravar.",
                statusIsError = false
            )
        }
    }

    fun previewAiProvision(goal: String, targetNameInput: String) {
        val cleanGoal = goal.trim()
        if (cleanGoal.isBlank()) return
        val prefs = preferences.value
        val canUseCloudAi = isOnline.value && !prefs.localPrivacyMode && prefs.internetAccessAllowed && prefs.aiAssistantEnabled
        if (!canUseCloudAi) {
            _projectStudioState.update {
                it.copy(
                    statusMessage = "Conecte-se ao Gemini IA online ou escolha um dos templates offline acima.",
                    statusIsError = true
                )
            }
            return
        }

        val studio = _projectStudioState.value
        val name = studio.activeWorkspace?.name ?: targetNameInput.trim().ifBlank { "MeuProjetoEliza" }
        val stack = studio.activeWorkspace?.detectedStack ?: "A definir conforme pedido"
        val contextSnippet = if (studio.scannedFiles.isNotEmpty()) {
            ProjectWorkspaceEngine.buildProjectContextForAi(
                projectName = name,
                stack = stack,
                files = studio.scannedFiles,
                findings = studio.auditFindings,
                maxPromptChars = 10_000
            )
        } else {
            "Projeto novo sem arquivos prévios."
        }

        viewModelScope.launch {
            _projectStudioState.update {
                it.copy(
                    selectedTab = 2,
                    isProvisioning = true,
                    provisionTargetName = name,
                    statusMessage = "Provisionando arquivos com Gemini…",
                    statusIsError = false
                )
            }
            try {
                val plan = aiService.generateStructuredProvisionPlan(
                    "Solicitação de provisionamento: $cleanGoal\n" +
                        "Nome do projeto: $name\n" +
                        "Stack atual: $stack\n\n" +
                        "Contexto existente:\n$contextSnippet\n\n" +
                        "Gere somente arquivos necessários, completos, limpos e seguros."
                )
                _projectStudioState.update {
                    it.copy(
                        isProvisioning = false,
                        pendingProvisionSummary = plan.summary,
                        pendingProvisionFiles = plan.files,
                        statusMessage = "Prévia de ${plan.files.size} arquivo(s) gerada! Confira antes de gravar.",
                        statusIsError = false
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI project provisioning failed", e)
                _projectStudioState.update {
                    it.copy(
                        isProvisioning = false,
                        statusMessage = e.localizedMessage ?: "Não foi possível gerar o provisionamento.",
                        statusIsError = true
                    )
                }
            }
        }
    }

    fun clearPendingProvision() {
        _projectStudioState.update {
            it.copy(pendingProvisionSummary = "", pendingProvisionFiles = emptyList())
        }
    }

    fun applyPendingProvision(targetNameInput: String) {
        val studio = _projectStudioState.value
        val files = studio.pendingProvisionFiles
        if (files.isEmpty()) return

        viewModelScope.launch {
            _projectStudioState.update {
                it.copy(isProvisioning = true, statusMessage = "Gravando arquivos…", statusIsError = false)
            }

            val linkedTree = studio.activeWorkspace?.treeUriString
                ?.takeIf { studio.activeWorkspace.sourceType == "SAF_FOLDER" && it.isNotBlank() }
                ?.let { runCatching { Uri.parse(it) }.getOrNull() }

            if (linkedTree != null) {
                var written = 0
                var lastErr: Throwable? = null
                for (spec in files) {
                    fileManager.writeFileInProjectTree(linkedTree, spec.relativePath, spec.content)
                        .onSuccess { written++ }
                        .onFailure { lastErr = it }
                }
                if (written > 0) {
                    val activeWs = studio.activeWorkspace
                    activeWs?.let { rescanWorkspaceEntity(it) }
                    val msg = "$written de ${files.size} arquivo(s) gravados na pasta \"${activeWs?.name.orEmpty()}\"."
                    _projectStudioState.update {
                        it.copy(
                            isProvisioning = false,
                            pendingProvisionFiles = emptyList(),
                            pendingProvisionSummary = "",
                            statusMessage = msg,
                            statusIsError = written < files.size
                        )
                    }
                    appendAndSaveLocalReply(
                        "Provisionar ${studio.activeWorkspace.name}",
                        msg,
                        preferences.value.autoSpeakEnabled
                    )
                } else {
                    _projectStudioState.update {
                        it.copy(
                            isProvisioning = false,
                            statusMessage = lastErr?.localizedMessage ?: "Sem permissão de escrita na pasta vinculada. Re-vincule a pasta ou crie em Downloads.",
                            statusIsError = true
                        )
                    }
                }
            } else {
                val projName = targetNameInput.trim()
                    .ifBlank { studio.activeWorkspace?.name ?: "ProjetoEliza" }
                fileManager.createProjectFilesInDownloads(projName, files)
                    .onSuccess { created ->
                        val msg = "${created.size} arquivo(s) provisionados em Downloads/ElizaAI/Projetos/$projName."
                        _projectStudioState.update {
                            it.copy(
                                isProvisioning = false,
                                pendingProvisionFiles = emptyList(),
                                pendingProvisionSummary = "",
                                statusMessage = msg,
                                statusIsError = false
                            )
                        }
                        appendAndSaveLocalReply(
                            "Provisionar $projName",
                            "$msg\n" + created.joinToString("\n") { "• ${it.displayName}" },
                            preferences.value.autoSpeakEnabled
                        )
                    }
                    .onFailure { err ->
                        _projectStudioState.update {
                            it.copy(
                                isProvisioning = false,
                                statusMessage = err.localizedMessage ?: "Falha ao gravar os arquivos provisionados.",
                                statusIsError = true
                            )
                        }
                    }
            }
        }
    }

    fun saveProjectWebhook(workspaceId: Long, webhookUrl: String, authToken: String) {
        viewModelScope.launch {
            projectWorkspaceRepository.updateDeployWebhook(workspaceId, webhookUrl, authToken)
                .onSuccess {
                    val refreshed = projectWorkspaceRepository.getAllOnce().firstOrNull { it.id == workspaceId }
                    _projectStudioState.update {
                        it.copy(
                            activeWorkspace = refreshed ?: it.activeWorkspace,
                            webhookStatusMessage = if (webhookUrl.isBlank()) "Webhook removido." else "Webhook HTTPS salvo com segurança."
                        )
                    }
                }
                .onFailure { err ->
                    _projectStudioState.update {
                        it.copy(webhookStatusMessage = err.localizedMessage ?: "URL de webhook inválida.")
                    }
                }
        }
    }

    fun triggerProjectWebhook(workspace: ProjectWorkspaceEntity) {
        val prefs = preferences.value
        if (!isOnline.value || prefs.localPrivacyMode || !prefs.internetAccessAllowed) {
            _projectStudioState.update {
                it.copy(webhookStatusMessage = "Conecte-se e libere o acesso à internet para acionar o deploy.")
            }
            return
        }
        viewModelScope.launch {
            _projectStudioState.update { it.copy(webhookStatusMessage = "Acionando pipeline…") }
            projectWorkspaceRepository.triggerDeployWebhook(workspace)
                .onSuccess { msg ->
                    _projectStudioState.update { it.copy(webhookStatusMessage = msg) }
                }
                .onFailure { err ->
                    _projectStudioState.update {
                        it.copy(webhookStatusMessage = err.localizedMessage ?: "Falha ao acionar webhook.")
                    }
                }
        }
    }

    fun openInBrowser(url: String, autoReadAfterLoad: Boolean = false) {
        _browserRequest.value = BrowserModalRequest(
            url = url.ifBlank { "https://duckduckgo.com" },
            autoReadAfterLoad = autoReadAfterLoad
        )
    }

    fun dismissBrowser() {
        _browserRequest.value = null
    }

    fun summarizeBrowserPage(url: String, title: String, extractedText: String) {
        _browserRequest.value = null
        val cleanText = extractedText.trim()
        if (cleanText.isBlank()) {
            appendAndSaveLocalReply(
                "Ler página: $url",
                "Não encontrei texto legível suficiente na página \"$title\" ($url).",
                preferences.value.autoSpeakEnabled
            )
            return
        }

        val currentPrefs = preferences.value
        val canUseNetwork = isOnline.value && !currentPrefs.localPrivacyMode && currentPrefs.internetAccessAllowed
        val canUseCloudAi = canUseNetwork && currentPrefs.aiAssistantEnabled
        if (!canUseCloudAi) {
            val preview = "Resumo local de \"$title\" ($url):\n\n${cleanText.take(900)}"
            appendAndSaveLocalReply("Ler página: $title", preview, currentPrefs.autoSpeakEnabled)
            return
        }

        val streamId = "web_${System.nanoTime()}"
        val userLabel = "Ler página: $title ($url)"
        appendMessageItem(
            ChatMessageItem(
                id = "user_web_${System.nanoTime()}",
                isUser = true,
                text = userLabel
            )
        )

        viewModelScope.launch {
            _aiState.value = AiRequestState.Loading
            appendMessageItem(
                ChatMessageItem(
                    id = streamId,
                    isUser = false,
                    text = "",
                    source = InteractionSource.AI,
                    actionUrl = url,
                    actionLabel = "Voltar à página",
                    isStreaming = true
                )
            )
            try {
                val prompt = "Você está lendo a página aberta no mini-navegador da Eliza.\n" +
                    "Título: $title\nURL: $url\n\n" +
                    "Conteúdo visível da página:\n${cleanText.take(4500)}\n\n" +
                    "Resuma de forma clara e objetiva em português do Brasil os principais pontos e informações úteis dessa página."
                val res = aiOrchestrator.orchestrateReply(
                    userMessage = prompt,
                    recentTurns = emptyList(),
                    attachedFile = null,
                    learnedContext = emptyList(),
                    memoryContext = emptyList(),
                    internetContext = null,
                    useGoogleSearch = false,
                    orchestrationMode = currentPrefs.aiOrchestrationMode
                ) { partial ->
                    _aiState.value = AiRequestState.Streaming(partial)
                    updateAssistantBubble(streamId, partial, isStreaming = true)
                }
                _aiState.value = AiRequestState.Idle
                updateAssistantBubble(
                    id = streamId,
                    newText = res.text,
                    isStreaming = false,
                    providerLabel = res.providerLabel
                )
                if (preferences.value.autoSpeakEnabled) {
                    voiceManager.speak(res.text)
                }
                interactionRepository.saveInteraction(
                    InteractionEntity(
                        userMessage = userLabel,
                        assistantResponse = res.text,
                        source = InteractionSource.AI.name,
                        actionUrl = url,
                        actionLabel = "Abrir no navegador"
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Browser summary failed", e)
                val fallback = "Conteúdo principal de \"$title\":\n\n${cleanText.take(750)}"
                _aiState.value = AiRequestState.Idle
                updateAssistantBubble(streamId, fallback, isStreaming = false)
            }
        }
    }

    fun openNavigationGuide() {
        if (_activeNavigationRoute.value != null) {
            _showNavigationGuide.value = true
        }
    }

    fun dismissNavigationGuide() {
        _showNavigationGuide.value = false
    }

    fun selectNavigationStep(index: Int) {
        val route = _activeNavigationRoute.value ?: return
        val clamped = index.coerceIn(0, route.steps.lastIndex.coerceAtLeast(0))
        _activeNavigationRoute.value = route.copy(currentStepIndex = clamped)
    }

    fun nextNavigationStep(announceVoice: Boolean = true): String {
        val route = _activeNavigationRoute.value
            ?: return "Nenhuma rota ativa no momento. Diga por exemplo: \"me guie até a Avenida Paulista\"."
        val nextIdx = (route.currentStepIndex + 1).coerceAtMost(route.steps.lastIndex)
        val updated = route.copy(currentStepIndex = nextIdx)
        _activeNavigationRoute.value = updated
        val step = updated.currentStep
        val msg = if (nextIdx == updated.steps.lastIndex && route.currentStepIndex == nextIdx) {
            "Você já está no último passo: ${step?.instructionPt ?: "chegada ao destino"}."
        } else {
            "Passo ${nextIdx + 1} de ${updated.steps.size}: ${step?.instructionPt.orEmpty()}"
        }
        if (announceVoice && preferences.value.autoSpeakEnabled) {
            voiceManager.speak(msg)
        }
        return msg
    }

    fun previousNavigationStep(announceVoice: Boolean = true): String {
        val route = _activeNavigationRoute.value
            ?: return "Nenhuma rota ativa no momento."
        val prevIdx = (route.currentStepIndex - 1).coerceAtLeast(0)
        val updated = route.copy(currentStepIndex = prevIdx)
        _activeNavigationRoute.value = updated
        val step = updated.currentStep
        val msg = "Passo ${prevIdx + 1} de ${updated.steps.size}: ${step?.instructionPt.orEmpty()}"
        if (announceVoice && preferences.value.autoSpeakEnabled) {
            voiceManager.speak(msg)
        }
        return msg
    }

    fun speakCurrentNavigationStep(): String {
        val route = _activeNavigationRoute.value
            ?: return "Nenhuma rota ativa no momento."
        val step = route.currentStep ?: return "Nenhuma instrução disponível."
        val msg = "Passo ${route.currentStepIndex + 1} de ${route.steps.size}: ${step.instructionPt}"
        voiceManager.speak(msg)
        return msg
    }

    fun recalculateNavigationRoute() {
        val route = _activeNavigationRoute.value ?: return
        executeNavigationGuidance(
            userPrompt = "Recalcular rota para ${route.destinationName}",
            action = ElizaAction.NavigateGps(route.destinationName, route.travelMode),
            openModal = true
        )
    }

    fun onLocationPermissionResult(@Suppress("UNUSED_PARAMETER") granted: Boolean) {
        pendingWeatherAction?.let { pending ->
            pendingWeatherAction = null
            executeWeatherLookup(userPrompt = pending.first, action = pending.second)
        }
        pendingNavigationAction?.let { pendingNav ->
            pendingNavigationAction = null
            executeNavigationGuidance(userPrompt = pendingNav.first, action = pendingNav.second)
        }
    }

    private fun executeNavigationGuidance(
        userPrompt: String,
        action: ElizaAction.NavigateGps,
        openModal: Boolean = true
    ) {
        val currentPrefs = preferences.value
        val canUseNetwork = isOnline.value && !currentPrefs.localPrivacyMode && currentPrefs.internetAccessAllowed
        if (!canUseNetwork) {
            val mapsUrl = DeviceNavigationEngine.buildGoogleMapsDirectionUrl(action.destination, action.travelMode)
            val fallback = DeviceProductivityController.launchNavigation(getApplication(), action.destination)
            appendMessageItem(
                ChatMessageItem(
                    id = "nav_off_${System.nanoTime()}",
                    isUser = false,
                    text = "$fallback (Modo offline ou Privacidade Local ativo — sem cálculo de rota online pela Eliza.)",
                    source = InteractionSource.COMMAND,
                    actionUrl = mapsUrl,
                    actionLabel = "Abrir no Google Maps"
                )
            )
            if (currentPrefs.autoSpeakEnabled) {
                voiceManager.speak(fallback)
            }
            return
        }

        val loadingId = "nav_${System.nanoTime()}"
        viewModelScope.launch {
            _aiState.value = AiRequestState.Loading
            appendMessageItem(
                ChatMessageItem(
                    id = loadingId,
                    isUser = false,
                    text = "",
                    source = InteractionSource.COMMAND,
                    isStreaming = true
                )
            )
            try {
                when (
                    val outcome = DeviceNavigationEngine.calculateRoute(
                        context = getApplication(),
                        destinationQuery = action.destination,
                        travelMode = action.travelMode
                    )
                ) {
                    is NavigationOutcome.Success -> {
                        _aiState.value = AiRequestState.Idle
                        val route = outcome.route
                        _activeNavigationRoute.value = route
                        if (openModal) {
                            _showNavigationGuide.value = true
                        }
                        val firstSteps = route.steps.take(3).mapIndexed { idx, step ->
                            "${idx + 1}. ${step.instructionPt}"
                        }.joinToString("\n")
                        val replyText = buildString {
                            append("Rota para ${route.destinationName} (${if (route.isFoot) "a pé" else "de carro"}): ")
                            append("${route.totalDistanceText} · tempo estimado ${route.totalDurationText}.\n")
                            append("Origem: ${route.originLabel}\n\n")
                            append("Primeiros passos:\n")
                            append(firstSteps)
                            if (route.steps.size > 3) {
                                append("\n\nDiga \"próximo passo\" ou toque no Guia GPS acima para acompanhar tudo passo a passo.")
                            }
                        }
                        _messages.value = _messages.value.map { item ->
                            if (item.id == loadingId) {
                                item.copy(
                                    text = replyText,
                                    actionUrl = route.externalMapsUrl,
                                    actionLabel = "Abrir no Google Maps",
                                    isStreaming = false
                                )
                            } else {
                                item
                            }
                        }
                        val spoken = "Rota traçada para ${route.destinationName}, ${route.totalDistanceText}, cerca de ${route.totalDurationText}. " +
                            "Primeiro passo: ${route.steps.firstOrNull()?.instructionPt.orEmpty()}"
                        if (preferences.value.autoSpeakEnabled) {
                            voiceManager.speak(spoken)
                        }
                        interactionRepository.saveInteraction(
                            InteractionEntity(
                                userMessage = userPrompt,
                                assistantResponse = replyText,
                                source = InteractionSource.COMMAND.name,
                                actionUrl = route.externalMapsUrl,
                                actionLabel = "Abrir no Google Maps"
                            )
                        )
                    }

                    is NavigationOutcome.Failure -> {
                        _aiState.value = AiRequestState.Idle
                        _messages.value = _messages.value.map { item ->
                            if (item.id == loadingId) {
                                item.copy(
                                    text = outcome.message,
                                    actionUrl = outcome.fallbackMapsUrl,
                                    actionLabel = if (outcome.fallbackMapsUrl != null) "Abrir no Google Maps" else null,
                                    isStreaming = false
                                )
                            } else {
                                item
                            }
                        }
                        if (preferences.value.autoSpeakEnabled) {
                            voiceManager.speak(outcome.message)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Navigation guidance failed", e)
                removeBubble(loadingId)
                _aiState.value = AiRequestState.Error(e.localizedMessage ?: "Falha ao calcular rota GPS.")
            }
        }
    }

    private fun executeWeatherLookup(userPrompt: String, action: ElizaAction.CheckWeather) {
        val currentPrefs = preferences.value
        val canUseNetwork = isOnline.value && !currentPrefs.localPrivacyMode && currentPrefs.internetAccessAllowed
        if (!canUseNetwork) {
            appendAndSaveLocalReply(
                userPrompt,
                "O Modo Privacidade Local ou o controle de rede está bloqueando consultas climáticas na internet.",
                currentPrefs.autoSpeakEnabled
            )
            return
        }

        val loadingId = "weather_${System.nanoTime()}"
        viewModelScope.launch {
            _aiState.value = AiRequestState.Loading
            appendMessageItem(
                ChatMessageItem(
                    id = loadingId,
                    isUser = false,
                    text = "",
                    source = InteractionSource.COMMAND,
                    isStreaming = true
                )
            )

            try {
                val targetCity = action.city ?: longTermMemoryRepository.getHomeCityPreference()
                when (
                    val outcome = DeviceWeatherService.fetchWeather(
                        context = getApplication(),
                        requestedCity = targetCity,
                        includeForecast = action.includeForecast
                    )
                ) {
                    is WeatherOutcome.Success -> {
                        _aiState.value = AiRequestState.Idle
                        _messages.value = _messages.value.map { item ->
                            if (item.id == loadingId) {
                                item.copy(
                                    text = outcome.summaryText,
                                    actionUrl = outcome.sourceUrl,
                                    actionLabel = "Ver previsão completa",
                                    isStreaming = false
                                )
                            } else {
                                item
                            }
                        }
                        if (preferences.value.autoSpeakEnabled) {
                            voiceManager.speak(outcome.summaryText)
                        }
                        interactionRepository.saveInteraction(
                            InteractionEntity(
                                userMessage = userPrompt,
                                assistantResponse = outcome.summaryText,
                                source = InteractionSource.COMMAND.name,
                                actionUrl = outcome.sourceUrl,
                                actionLabel = "Ver previsão completa"
                            )
                        )
                    }

                    is WeatherOutcome.Failure -> {
                        _aiState.value = AiRequestState.Idle
                        _messages.value = _messages.value.map { item ->
                            if (item.id == loadingId) {
                                item.copy(text = outcome.message, isStreaming = false)
                            } else {
                                item
                            }
                        }
                        if (preferences.value.autoSpeakEnabled) {
                            voiceManager.speak(outcome.message)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Weather lookup failed", e)
                removeBubble(loadingId)
                _aiState.value = AiRequestState.Error(
                    e.localizedMessage ?: "Falha ao consultar o clima."
                )
            }
        }
    }

    fun teachCustomCommand(triggerPhrase: String, targetCommand: String) {
        val cleanTrigger = triggerPhrase.trim()
        val cleanTarget = targetCommand.trim()
        if (cleanTrigger.isEmpty() || cleanTarget.isEmpty()) return
        val isExec = ElizaCommandEngine.tryHandleCommand(
            rawMessage = cleanTarget,
            aiEnabled = false,
            isOnline = true
        ) != null
        viewModelScope.launch {
            learnedCommandRepository.teachCommand(cleanTrigger, cleanTarget, isExec)
            _events.tryEmit(
                ElizaUiEvent.ShowNotice("Comando \"$cleanTrigger\" salvo na memória.")
            )
        }
    }

    fun deleteLearnedCommand(id: Long) {
        viewModelScope.launch {
            learnedCommandRepository.deleteById(id)
        }
    }

    fun clearAllLearnedCommands() {
        viewModelScope.launch {
            learnedCommandRepository.clearAll()
        }
    }

    fun submitUserMessage(
        rawText: String,
        appendUserBubble: Boolean = true,
        overrideAttachment: AttachedDeviceFile? = null,
        allowLearnedLookup: Boolean = true,
        isAuthorizedOwnerOrUi: Boolean = true
    ) {
        val cleanText = rawText.trim()
        val currentAttachment = overrideAttachment ?: _attachedFile.value
        if (cleanText.isEmpty() && currentAttachment == null) return
        if (_aiState.value is AiRequestState.Loading || _aiState.value is AiRequestState.Streaming) {
            return
        }

        val effectiveText = cleanText.ifEmpty { "Analise e resuma este arquivo." }

        if (appendUserBubble) {
            val userItem = ChatMessageItem(
                id = "user_${System.nanoTime()}",
                isUser = true,
                text = effectiveText,
                attachmentName = currentAttachment?.displayName
            )
            appendMessageItem(userItem)
        }

        if (_pendingSensitiveAuth.value != null && currentAttachment == null && allowLearnedLookup) {
            submitVoiceAuthConfirmation(effectiveText)
            return
        }

        val currentPrefs = preferences.value

        if (currentAttachment == null) {
            val savedPref = LongTermMemoryParser.extractPreferenceOrProfile(effectiveText)
            if (savedPref != null) {
                viewModelScope.launch {
                    longTermMemoryRepository.savePreference(savedPref.category, savedPref.key, savedPref.value)
                    if (savedPref.category == "Perfil" && savedPref.key == "Nome do usuário") {
                        appendAndSaveLocalReply(
                            effectiveText,
                            "Prazer, ${savedPref.value}! Vou lembrar do seu nome e chamá-lo(a) assim a partir de agora.",
                            currentPrefs.autoSpeakEnabled
                        )
                    }
                }
                if (savedPref.category == "Perfil" && savedPref.key == "Nome do usuário") {
                    return
                }
            }

            // Conversational follow-up when Eliza asked about a newly received notification or call
            val activePrompt = ElizaNotificationHub.latestPendingPrompt.value
            if (activePrompt != null && allowLearnedLookup) {
                when (ElizaNotificationHub.parseFollowUpDecision(effectiveText)) {
                    ElizaNotificationHub.NotificationFollowUpDecision.ACCEPT -> {
                        val reply = if (activePrompt.isCall) {
                            ElizaNotificationHub.answerActiveCall(getApplication())
                        } else {
                            ElizaNotificationHub.readLatestMessageText(markDismissed = true)
                        }
                        appendAndSaveLocalReply(effectiveText, reply, currentPrefs.autoSpeakEnabled)
                        return
                    }

                    ElizaNotificationHub.NotificationFollowUpDecision.DECLINE -> {
                        val reply = if (activePrompt.isCall) {
                            ElizaNotificationHub.declineActiveCall(getApplication())
                        } else {
                            ElizaNotificationHub.dismissPrompt()
                            "Certo, deixei a notificação dispensada."
                        }
                        appendAndSaveLocalReply(effectiveText, reply, currentPrefs.autoSpeakEnabled)
                        return
                    }

                    null -> Unit
                }
            }

            when (val learnedIntent = LearnedCommandParser.parse(effectiveText)) {
                is LearnedCommandIntent.Teach -> {
                    viewModelScope.launch {
                        learnedCommandRepository.teachCommand(
                            triggerPhrase = learnedIntent.triggerPhrase,
                            targetCommand = learnedIntent.targetCommand,
                            isExecutableCommand = learnedIntent.isExecutableCommand
                        )
                        val reply = if (learnedIntent.isExecutableCommand) {
                            "Aprendido! Sempre que você disser \"${learnedIntent.triggerPhrase}\", vou executar \"${learnedIntent.targetCommand}\"."
                        } else {
                            "Memorizado! Quando você disser \"${learnedIntent.triggerPhrase}\", vou lembrar: ${learnedIntent.targetCommand}"
                        }
                        appendAndSaveLocalReply(effectiveText, reply, currentPrefs.autoSpeakEnabled)
                    }
                    return
                }

                is LearnedCommandIntent.ListLearned -> {
                    viewModelScope.launch {
                        val all = learnedCommandRepository.getAllOnce()
                        val reply = if (all.isEmpty()) {
                            "Você ainda não me ensinou nenhum comando personalizado. Experimente dizer: \"Quando eu disser modo trabalho, abrir Spotify\"."
                        } else {
                            "Eu lembro de ${all.size} comando(s) que você me ensinou:\n" +
                                all.joinToString("\n") { "• \"${it.triggerPhrase}\" → ${it.targetCommand}" }
                        }
                        appendAndSaveLocalReply(effectiveText, reply, currentPrefs.autoSpeakEnabled)
                    }
                    return
                }

                is LearnedCommandIntent.Forget -> {
                    viewModelScope.launch {
                        val removed = learnedCommandRepository.forgetByPhrase(learnedIntent.triggerPhrase)
                        val reply = if (removed) {
                            "Pronto, esqueci o comando \"${learnedIntent.triggerPhrase}\"."
                        } else {
                            "Não encontrei nenhum comando ensinado com o nome \"${learnedIntent.triggerPhrase}\"."
                        }
                        appendAndSaveLocalReply(effectiveText, reply, currentPrefs.autoSpeakEnabled)
                    }
                    return
                }

                is LearnedCommandIntent.ForgetAll -> {
                    if (currentPrefs.sensitiveAuthEnabled) {
                        _pendingSensitiveAuth.value = PendingSensitiveAuth(
                            effectiveText = effectiveText,
                            actionLabel = "Apagar todos os comandos ensinados"
                        )
                        val promptText = if (currentPrefs.biometricAuthEnabled) {
                            "Ação sensível: confirme com biometria/facial ou diga sua frase secreta."
                        } else {
                            "Ação sensível: diga sua frase de confirmação para apagar todos os comandos."
                        }
                        appendAndSaveLocalReply(effectiveText, promptText, currentPrefs.autoSpeakEnabled)
                        if (currentPrefs.biometricAuthEnabled) {
                            _events.tryEmit(ElizaUiEvent.PromptBiometricAuth("Apagar todos os comandos ensinados"))
                        }
                    } else {
                        viewModelScope.launch {
                            learnedCommandRepository.clearAll()
                            appendAndSaveLocalReply(
                                effectiveText,
                                "Todos os comandos personalizados que você me ensinou foram apagados.",
                                currentPrefs.autoSpeakEnabled
                            )
                        }
                    }
                    return
                }

                null -> Unit
            }

            if (allowLearnedLookup) {
                viewModelScope.launch {
                    val matched = learnedCommandRepository.findMatchingCommand(effectiveText)
                    if (matched != null) {
                        if (!matched.isExecutableCommand) {
                            appendAndSaveLocalReply(
                                effectiveText,
                                matched.targetCommand,
                                currentPrefs.autoSpeakEnabled
                            )
                        } else {
                            submitUserMessage(
                                rawText = matched.targetCommand,
                                appendUserBubble = false,
                                overrideAttachment = null,
                                allowLearnedLookup = false,
                                isAuthorizedOwnerOrUi = isAuthorizedOwnerOrUi
                            )
                        }
                    } else {
                        continueHandlingMessage(
                            effectiveText = effectiveText,
                            currentAttachment = null,
                            overrideAttachment = overrideAttachment,
                            skipSensitiveGate = false,
                            isAuthorizedOwnerOrUi = isAuthorizedOwnerOrUi
                        )
                    }
                }
                return
            }
        }

        continueHandlingMessage(
            effectiveText = effectiveText,
            currentAttachment = currentAttachment,
            overrideAttachment = overrideAttachment,
            skipSensitiveGate = false,
            isAuthorizedOwnerOrUi = isAuthorizedOwnerOrUi
        )
    }

    private fun appendAndSaveLocalReply(
        userPrompt: String,
        replyText: String,
        autoSpeak: Boolean
    ) {
        _aiState.value = AiRequestState.Idle
        appendMessageItem(
            ChatMessageItem(
                id = "learned_${System.nanoTime()}",
                isUser = false,
                text = replyText,
                source = InteractionSource.COMMAND
            )
        )
        if (autoSpeak) {
            voiceManager.speak(replyText)
        }
        viewModelScope.launch {
            interactionRepository.saveInteraction(
                InteractionEntity(
                    userMessage = userPrompt,
                    assistantResponse = replyText,
                    source = InteractionSource.COMMAND.name
                )
            )
        }
    }

    private fun continueHandlingMessage(
        effectiveText: String,
        currentAttachment: AttachedDeviceFile?,
        overrideAttachment: AttachedDeviceFile?,
        skipSensitiveGate: Boolean = false,
        isAuthorizedOwnerOrUi: Boolean = true
    ) {
        val currentPrefs = preferences.value
        val canUseNetwork = isOnline.value &&
            !currentPrefs.localPrivacyMode &&
            currentPrefs.internetAccessAllowed
        val canUseCloudAi = canUseNetwork && currentPrefs.aiAssistantEnabled

        val knownUserName = userName.value
        val commandResult = ElizaCommandEngine.tryHandleCommand(
            rawMessage = effectiveText,
            aiEnabled = canUseCloudAi,
            isOnline = canUseNetwork,
            hasAttachedFile = currentAttachment != null,
            userName = knownUserName
        )

        if (commandResult != null && currentAttachment == null) {
            if (!skipSensitiveGate && currentPrefs.sensitiveAuthEnabled && commandResult.action.isSensitiveAction()) {
                val actionDesc = when (commandResult.action) {
                    is ElizaAction.SendWhatsApp -> "Enviar mensagem no WhatsApp"
                    is ElizaAction.CreateFile -> "Criar arquivo no dispositivo"
                    is ElizaAction.ClearHistory -> "Limpar histórico local"
                    is ElizaAction.DialPhone -> "Realizar ligação telefônica"
                    is ElizaAction.ControlSmartDevice -> "Acionar dispositivo inteligente"
                    else -> "Executar ação sensível"
                }
                _pendingSensitiveAuth.value = PendingSensitiveAuth(
                    effectiveText = effectiveText,
                    actionLabel = actionDesc
                )
                val promptText = buildString {
                    append("Ação sensível ($actionDesc). ")
                    if (currentPrefs.voiceAuthEnabled) {
                        val hintPhrase = if (currentPrefs.hasCustomVoicePassphrase) "sua frase secreta de voz" else "\"confirmar\""
                        append("Diga $hintPhrase")
                    }
                    if (currentPrefs.biometricAuthEnabled) {
                        append(if (currentPrefs.voiceAuthEnabled) " ou confirme com biometria/facial." else "Confirme com biometria/facial.")
                    }
                }
                appendAndSaveLocalReply(effectiveText, promptText, currentPrefs.autoSpeakEnabled)
                if (currentPrefs.biometricAuthEnabled) {
                    _events.tryEmit(ElizaUiEvent.PromptBiometricAuth(actionDesc))
                }
                return
            }

            if (skipSensitiveGate && commandResult.action is ElizaAction.ClearHistory &&
                effectiveText.lowercase().contains("esquecer tudo")
            ) {
                viewModelScope.launch {
                    learnedCommandRepository.clearAll()
                    appendAndSaveLocalReply(
                        effectiveText,
                        "Todos os comandos personalizados que você me ensinou foram apagados.",
                        currentPrefs.autoSpeakEnabled
                    )
                }
                return
            }

            lastFailedQuery = null
            lastFailedAttachment = null
            _aiState.value = AiRequestState.Idle

            var finalText = commandResult.responseText
            var actionUrl: String? = null
            var actionLabel: String? = null

            when (val action = commandResult.action) {
                is ElizaAction.OpenUrl -> {
                    actionUrl = action.url
                    actionLabel = action.label
                    if (!commandResult.autoLaunchWhenOnlineOnly || canUseNetwork) {
                        openInBrowser(action.url)
                    }
                }

                is ElizaAction.OpenInBrowser -> {
                    actionUrl = action.url
                    actionLabel = action.label
                    openInBrowser(action.url, autoReadAfterLoad = action.autoReadAfterLoad)
                }

                is ElizaAction.LaunchApp -> {
                    when (val outcome = DeviceAppLauncher.launchApp(getApplication(), action.appName)) {
                        is AppLaunchOutcome.Launched -> {
                            finalText = "Iniciando ${outcome.appLabel}."
                        }

                        is AppLaunchOutcome.NotInstalled -> {
                            finalText = "Não encontrei \"${outcome.requestedName}\" instalado neste aparelho. " +
                                if (canUseNetwork) {
                                    "Você pode abrir na Play Store ou na web pelo botão abaixo."
                                } else {
                                    "Sem rede ou Modo Privacidade Local ativo."
                                }
                            actionUrl = outcome.fallbackUrl
                            actionLabel = if (outcome.fallbackUrl.contains("play.google.com")) {
                                "Buscar na Play Store"
                            } else {
                                "Abrir na Web"
                            }
                        }

                        is AppLaunchOutcome.Failed -> {
                            finalText = outcome.message
                        }
                    }
                }

                is ElizaAction.AdjustVolume -> {
                    finalText = DeviceVolumeController.applyVolumeChange(
                        context = getApplication(),
                        stream = action.stream,
                        action = action.action
                    )
                }

                is ElizaAction.SendWhatsApp -> {
                    when (
                        val outcome = DeviceMessagingHelper.sendWhatsAppMessage(
                            context = getApplication(),
                            recipientQuery = action.recipient,
                            messageBody = action.message,
                            allowPermissionPrompt = true
                        )
                    ) {
                        is WhatsAppOutcome.Opened -> {
                            finalText = outcome.message
                        }

                        is WhatsAppOutcome.NeedsContactsPermission -> {
                            pendingWhatsAppAction = action
                            finalText = "Preciso da permissão de contatos para localizar \"${outcome.recipientQuery}\" na sua agenda."
                            _events.tryEmit(ElizaUiEvent.RequestContactsPermission)
                        }

                        is WhatsAppOutcome.NotInstalled -> {
                            finalText = "O WhatsApp não está instalado neste dispositivo."
                            actionUrl = outcome.fallbackUrl
                            actionLabel = "Instalar WhatsApp"
                        }

                        is WhatsAppOutcome.Failed -> {
                            finalText = outcome.message
                        }
                    }
                }

                is ElizaAction.CloseApp -> {
                    voiceManager.suppressNextMusicRestore()
                    when (val outcome = DeviceAppLauncher.closeApp(getApplication(), action.appName)) {
                        is AppCloseOutcome.ClosedAutomatically -> {
                            finalText = "Fechando ${outcome.appLabel} automaticamente."
                        }

                        is AppCloseOutcome.OpenedAppInfoFallback -> {
                            finalText = "Abri as informações de ${outcome.appLabel} para você tocar em \"Forçar parada\". " +
                                "Para fechar apps automaticamente por voz, diga \"ativar fechamento de apps\"."
                        }

                        is AppCloseOutcome.ClosedAllRecents -> {
                            finalText = if (outcome.usedAccessibility) {
                                "Limpando todos os aplicativos abertos."
                            } else {
                                "Voltei para a tela inicial. Ative a Acessibilidade da ElizaAI para fechar todos os apps automaticamente."
                            }
                        }

                        is AppCloseOutcome.NotInstalled -> {
                            finalText = "Não encontrei \"${outcome.requestedName}\" instalado neste dispositivo."
                        }

                        is AppCloseOutcome.Failed -> {
                            finalText = outcome.message
                        }
                    }
                }

                is ElizaAction.CloseAllApps -> {
                    voiceManager.suppressNextMusicRestore()
                    when (val outcome = DeviceAppLauncher.closeAllApps(getApplication())) {
                        is AppCloseOutcome.ClosedAllRecents -> {
                            finalText = if (outcome.usedAccessibility) {
                                "Fechando todos os aplicativos recentes."
                            } else {
                                "Voltei para a tela inicial. Para fechar todos os apps automaticamente, diga \"ativar fechamento de apps\" e ative a Acessibilidade."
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
                    voiceManager.suppressNextMusicRestore()
                    when (val outcome = DeviceAppLauncher.closeCurrentApp(getApplication())) {
                        is AppCloseOutcome.ClosedAutomatically -> {
                            finalText = "Fechando ${outcome.appLabel} automaticamente."
                        }

                        is AppCloseOutcome.OpenedAppInfoFallback -> {
                            finalText = "Abri as informações de ${outcome.appLabel} para você confirmar o encerramento."
                        }

                        is AppCloseOutcome.Failed -> {
                            finalText = outcome.message
                        }

                        else -> Unit
                    }
                }

                is ElizaAction.OpenAccessibilitySettings -> {
                    _events.tryEmit(ElizaUiEvent.OpenAccessibilitySettings)
                    finalText = if (!ElizaAccessibilityService.isEnabled(getApplication())) {
                        "Abri a Acessibilidade do Android. Ative \"Fechamento Automático de Apps ElizaAI\" para que eu possa fechar aplicativos automaticamente."
                    } else {
                        "O serviço de Acessibilidade da ElizaAI já está ativo. Posso fechar aplicativos automaticamente quando você pedir."
                    }
                }

                is ElizaAction.MinimizeSelf -> {
                    _events.tryEmit(ElizaUiEvent.LaunchAction(action))
                }

                is ElizaAction.GoHome -> {
                    DeviceAppLauncher.goToHomeScreen(getApplication())
                }

                is ElizaAction.SystemDiagnostics -> {
                    finalText = DeviceDiagnostics.buildJarvisStatusReport(getApplication())
                }

                is ElizaAction.CheckWeather -> {
                    if (action.city == null &&
                        !DeviceWeatherService.hasLocationPermission(getApplication()) &&
                        !hasPromptedLocationThisSession
                    ) {
                        hasPromptedLocationThisSession = true
                        pendingWeatherAction = Pair(effectiveText, action)
                        _events.tryEmit(ElizaUiEvent.RequestLocationPermission)
                    } else {
                        executeWeatherLookup(userPrompt = effectiveText, action = action)
                    }
                    return
                }

                is ElizaAction.ClearHistory -> {
                    viewModelScope.launch { interactionRepository.clearHistory() }
                }

                is ElizaAction.ToggleFlashlight -> {
                    finalText = DeviceHardwareController.setFlashlight(getApplication(), action.enable)
                }

                is ElizaAction.SetAlarm -> {
                    finalText = DeviceHardwareController.setAlarm(getApplication(), action.hour, action.minute)
                }

                is ElizaAction.StartTimer -> {
                    finalText = DeviceHardwareController.startTimer(getApplication(), action.seconds)
                }

                is ElizaAction.DialPhone -> {
                    finalText = DeviceHardwareController.openDialer(getApplication(), action.number)
                }

                is ElizaAction.ControlSmartDevice -> {
                    viewModelScope.launch {
                        val outcome = smartHomeController.executeCommand(
                            context = getApplication(),
                            deviceQuery = action.deviceQuery,
                            turnOn = action.turnOn,
                            internetAllowed = canUseNetwork
                        )
                        val reply = when (outcome) {
                            is SmartHomeOutcome.Triggered -> outcome.message
                            is SmartHomeOutcome.CompanionAppLaunched -> "Abrindo ${outcome.appName}."
                            is SmartHomeOutcome.NotConfigured -> outcome.message
                            is SmartHomeOutcome.Failed -> outcome.message
                        }
                        appendAndSaveLocalReply(effectiveText, reply, currentPrefs.autoSpeakEnabled)
                    }
                    return
                }

                is ElizaAction.OpenControlCenter -> {
                    _events.tryEmit(ElizaUiEvent.OpenControlCenterDialog)
                }

                is ElizaAction.AddCalendarEvent -> {
                    finalText = DeviceProductivityController.openCalendarEvent(getApplication(), action.title, action.location)
                }

                is ElizaAction.AddTask -> {
                    viewModelScope.launch {
                        database.taskDao().insert(TaskEntity(title = action.title))
                        appendAndSaveLocalReply(effectiveText, "Tarefa \"${action.title}\" adicionada com sucesso.", currentPrefs.autoSpeakEnabled)
                    }
                    return
                }

                is ElizaAction.NavigateGps -> {
                    if (!DeviceNavigationEngine.hasFineOrCoarseLocationPermission(getApplication()) &&
                        !hasPromptedLocationThisSession
                    ) {
                        hasPromptedLocationThisSession = true
                        pendingNavigationAction = Pair(effectiveText, action)
                        _events.tryEmit(ElizaUiEvent.RequestLocationPermission)
                    } else {
                        executeNavigationGuidance(userPrompt = effectiveText, action = action)
                    }
                    return
                }

                is ElizaAction.NextNavigationStep -> {
                    finalText = nextNavigationStep(announceVoice = false)
                }

                is ElizaAction.PreviousNavigationStep -> {
                    finalText = previousNavigationStep(announceVoice = false)
                }

                is ElizaAction.RepeatNavigationStep -> {
                    finalText = speakCurrentNavigationStep()
                }

                is ElizaAction.PlayMusic -> {
                    voiceManager.suppressNextMusicRestore()
                    finalText = DeviceProductivityController.playMusic(getApplication(), action.query)
                }

                is ElizaAction.ControlMedia -> {
                    voiceManager.suppressNextMusicRestore()
                    finalText = MusicPlaybackPreserver.dispatchMediaControl(getApplication(), action.action)
                }

                is ElizaAction.TranslateQuery -> {
                    viewModelScope.launch {
                        _aiState.value = AiRequestState.Loading
                        try {
                            val trans = aiService.streamReply(
                                userMessage = "Traduza o seguinte texto para ${action.targetLanguage}: \"${action.text}\". Responda exclusivamente com a tradução pronta, sem introduções.",
                                recentTurns = emptyList(),
                                attachedFile = null,
                                learnedContext = emptyList(),
                                internetContext = null,
                                useGoogleSearch = false,
                                onPartialText = {}
                            )
                            appendAndSaveLocalReply(effectiveText, "Tradução (${action.targetLanguage}):\n\n$trans", currentPrefs.autoSpeakEnabled)
                        } catch (e: Exception) {
                            appendAndSaveLocalReply(effectiveText, "Falha ao traduzir: ${e.localizedMessage ?: "erro de IA"}", currentPrefs.autoSpeakEnabled)
                        }
                    }
                    return
                }

                is ElizaAction.LogHealth -> {
                    viewModelScope.launch {
                        database.healthLogDao().insert(HealthLogEntity(logType = action.logType, summary = action.summary, numericValue = action.value))
                        appendAndSaveLocalReply(effectiveText, "Registro de saúde salvo: ${action.summary}.", currentPrefs.autoSpeakEnabled)
                    }
                    return
                }

                is ElizaAction.ToggleFocusMode -> {
                    finalText = if (action.enable) "Modo Foco ativado. Notificações irrelevantes silenciadas." else "Modo Foco desativado."
                }

                is ElizaAction.RecallUserName -> {
                    viewModelScope.launch {
                        val storedName = longTermMemoryRepository.getUserNamePreference()
                        val reply = if (!storedName.isNullOrBlank()) {
                            "Claro, você é $storedName."
                        } else {
                            "Ainda não sei o seu nome. Diga \"meu nome é...\" que eu guardo na memória."
                        }
                        appendAndSaveLocalReply(effectiveText, reply, currentPrefs.autoSpeakEnabled)
                    }
                    return
                }

                is ElizaAction.CheckWeatherAlerts -> {
                    if (!canUseNetwork) {
                        finalText = "O Modo Privacidade Local ou controle de rede bloqueou a verificação de alertas meteorológicos."
                    } else {
                        val loadingId = "weather_alert_${System.nanoTime()}"
                        viewModelScope.launch {
                            _aiState.value = AiRequestState.Loading
                            appendMessageItem(
                                ChatMessageItem(
                                    id = loadingId,
                                    isUser = false,
                                    text = "",
                                    source = InteractionSource.COMMAND,
                                    isStreaming = true
                                )
                            )
                            val targetCity = action.city ?: longTermMemoryRepository.getHomeCityPreference()
                            val report = DeviceWeatherService.fetchSafetyAlerts(getApplication(), targetCity)
                            _aiState.value = AiRequestState.Idle
                            val replyText = report?.summaryText
                                ?: "Não consegui consultar os alertas meteorológicos agora."
                            _messages.value = _messages.value.map { item ->
                                if (item.id == loadingId) {
                                    item.copy(
                                        text = replyText,
                                        actionUrl = report?.sourceUrl,
                                        actionLabel = if (report != null) "Ver previsão" else null,
                                        isStreaming = false
                                    )
                                } else {
                                    item
                                }
                            }
                            if (preferences.value.autoSpeakEnabled) {
                                voiceManager.speak(replyText)
                            }
                        }
                        return
                    }
                }

                is ElizaAction.ReadNotifications -> {
                    finalText = if (!ElizaNotificationHub.isNotificationAccessEnabled(getApplication())) {
                        _events.tryEmit(ElizaUiEvent.OpenNotificationAccessSettings)
                        "Para ler suas notificações, ative a permissão \"Leitor de Notificações ElizaAI\" que acabei de abrir nas configurações."
                    } else {
                        ElizaNotificationHub.buildUnreadSummary()
                    }
                }

                is ElizaAction.ReadLatestMessage -> {
                    finalText = if (!ElizaNotificationHub.isNotificationAccessEnabled(getApplication())) {
                        _events.tryEmit(ElizaUiEvent.OpenNotificationAccessSettings)
                        "Ative o acesso às notificações da ElizaAI nas configurações do Android para eu ler suas mensagens."
                    } else {
                        ElizaNotificationHub.readLatestMessageText(markDismissed = true)
                    }
                }

                is ElizaAction.AnswerCall -> {
                    finalText = ElizaNotificationHub.answerActiveCall(getApplication())
                }

                is ElizaAction.RejectCall -> {
                    finalText = ElizaNotificationHub.declineActiveCall(getApplication())
                }

                is ElizaAction.ReplyNotification -> {
                    finalText = if (!ElizaNotificationHub.isNotificationAccessEnabled(getApplication())) {
                        _events.tryEmit(ElizaUiEvent.OpenNotificationAccessSettings)
                        "Ative o acesso às notificações da ElizaAI para responder mensagens diretamente."
                    } else {
                        ElizaNotificationHub.replyToLatestNotification(getApplication(), action.message)
                    }
                }

                is ElizaAction.OpenNotificationAccessSettings -> {
                    _events.tryEmit(ElizaUiEvent.OpenNotificationAccessSettings)
                }

                is ElizaAction.SetOrchestrationMode -> {
                    setAiOrchestrationMode(action.mode)
                }

                is ElizaAction.OrchestratorStatus -> {
                    viewModelScope.launch {
                        val all = aiProviderDao.getAllOnce()
                        val active = all.filter { it.enabled }
                        val modeName = when (preferences.value.aiOrchestrationMode) {
                            AiOrchestrationModes.COLLABORATIVE -> "Equipe (Co-op)"
                            AiOrchestrationModes.CONSENSUS -> "Consenso Paralelo"
                            AiOrchestrationModes.EXTERNAL_PRIMARY -> "IA Externa Principal"
                            AiOrchestrationModes.ELIZA_ONLY -> "Só Eliza Nativa"
                            else -> "Automática por Especialidade"
                        }
                        val reply = if (all.isEmpty()) {
                            "Modo atual do orquestrador: $modeName. Nenhuma IA externa cadastrada ainda — abra Central Eliza → IAs & APIs para conectar OpenCode, Freebuff, OpenRouter ou outras APIs."
                        } else {
                            val listText = all.joinToString("\n") { p ->
                                val status = if (p.enabled) "Ativa" else "Desativada"
                                "• ${p.displayName} (${p.modelId} · ${p.specialty}) — $status"
                            }
                            "Modo do orquestrador: $modeName (${active.size} de ${all.size} IAs ativas):\n$listText"
                        }
                        appendAndSaveLocalReply(effectiveText, reply, currentPrefs.autoSpeakEnabled)
                    }
                    return
                }

                is ElizaAction.CreateFile -> {
                    if (action.explicitContent == null && action.generationTopic == null) {
                        _pendingCreateFileName.value = action.fileName
                        _events.tryEmit(ElizaUiEvent.OpenCreateFileEditor)
                        val promptReply = "Abri o editor para você criar o arquivo \"${action.fileName}\". " +
                            "Você também pode pedir direto, por exemplo: \"crie um arquivo chamado notas.txt com o texto lembrar da reunião\"."
                        appendAndSaveLocalReply(effectiveText, promptReply, currentPrefs.autoSpeakEnabled)
                    } else {
                        executeCreateFile(userPrompt = effectiveText, action = action)
                    }
                    return
                }

                is ElizaAction.OpenObjectVisionCamera -> {
                    _events.tryEmit(
                        ElizaUiEvent.RequestCameraVision(
                            prompt = action.prompt,
                            useFrontCamera = action.useFrontCamera,
                            technicalSchematicMode = action.technicalSchematicMode
                        )
                    )
                }

                is ElizaAction.EnrollVoiceProfile -> {
                    openVoiceEnrollment(action.isOwner)
                }

                is ElizaAction.OpenVoiceProfiles -> {
                    _events.tryEmit(ElizaUiEvent.OpenVoiceProfilesTab)
                }

                is ElizaAction.SetVoiceProfilePermission -> {
                    if (currentPrefs.voiceSpeakerLockEnabled && !isAuthorizedOwnerOrUi) {
                        finalText = "Somente o proprietário pode autorizar ou bloquear comandos de outras vozes."
                    } else {
                        viewModelScope.launch {
                            val updated = voiceProfileRepository.setPermissionByName(action.personName, action.allow)
                            val reply = if (updated != null) {
                                if (action.allow) {
                                    "Pronto! Agora a voz de ${updated.profileName} está autorizada a enviar comandos."
                                } else {
                                    "Certo, os comandos da voz de ${updated.profileName} foram bloqueados."
                                }
                            } else {
                                "Não encontrei nenhuma voz cadastrada com o nome \"${action.personName}\". Peça para ela cadastrar a voz primeiro na aba Vozes."
                            }
                            appendAndSaveLocalReply(effectiveText, reply, currentPrefs.autoSpeakEnabled)
                        }
                        return
                    }
                }

                is ElizaAction.ToggleVoiceSpeakerLock -> {
                    if (currentPrefs.voiceSpeakerLockEnabled && !action.enable && !isAuthorizedOwnerOrUi) {
                        finalText = "Somente o proprietário pode desativar a restrição por reconhecimento de voz."
                    } else {
                        setVoiceSpeakerLockEnabled(action.enable)
                    }
                }

                is ElizaAction.IdentifyCurrentSpeaker -> {
                    verifyCurrentSpeakerOnce()
                    return
                }

                is ElizaAction.OpenProjectStudio -> {
                    openProjectStudio(initialTab = 0)
                }

                is ElizaAction.LinkProjectFolder -> {
                    openProjectStudio(initialTab = 0)
                    _events.tryEmit(ElizaUiEvent.OpenProjectFolderPicker)
                }

                is ElizaAction.ReviewProjectCode -> {
                    val studio = _projectStudioState.value
                    openProjectStudio(initialTab = 1)
                    if (!action.focusOrSnippet.isNullOrBlank() && studio.scannedFiles.isEmpty()) {
                        runProjectReview("SNIPPET", action.focusOrSnippet)
                    } else if (studio.scannedFiles.isNotEmpty()) {
                        runProjectReview("REVIEW", action.focusOrSnippet)
                    } else {
                        finalText = "Abri o Estúdio de Projetos. Vincule a pasta do projeto, importe um repositório GitHub ou cole o código para eu revisar."
                    }
                }

                is ElizaAction.SuggestProjectImprovements -> {
                    val studio = _projectStudioState.value
                    openProjectStudio(initialTab = 1)
                    if (studio.scannedFiles.isNotEmpty()) {
                        runProjectReview("SUGGESTIONS", action.focus)
                    } else {
                        finalText = "Abri o Estúdio de Projetos. Conecte uma pasta ou repositório para que eu analise e gere sugestões de melhoria."
                    }
                }

                is ElizaAction.ProvisionProjectArtifact -> {
                    openProjectStudio(initialTab = 2)
                    val normTarget = action.target.lowercase()
                    val matchedTemplate = when {
                        "docker" in normTarget || "container" in normTarget -> ProvisionTemplateKind.DOCKER_STACK
                        "github action" in normTarget || "workflow" in normTarget || Regex("\\bci\\b").containsMatchIn(normTarget) -> ProvisionTemplateKind.GITHUB_ACTIONS_CI
                        "gitignore" in normTarget || "env" in normTarget || "higiene" in normTarget -> ProvisionTemplateKind.SECURITY_HYGIENE
                        "readme" in normTarget || "document" in normTarget -> ProvisionTemplateKind.TECH_README
                        "fastapi" in normTarget || "python" in normTarget -> ProvisionTemplateKind.STARTER_PYTHON_FASTAPI
                        "node" in normTarget || "typescript" in normTarget || "express" in normTarget -> ProvisionTemplateKind.STARTER_NODE_TS_API
                        "kotlin" in normTarget || "compose" in normTarget || "viewmodel" in normTarget -> ProvisionTemplateKind.STARTER_KOTLIN_MODULE
                        else -> null
                    }
                    if (matchedTemplate != null) {
                        previewTemplateProvision(matchedTemplate, _projectStudioState.value.provisionTargetName)
                    } else {
                        previewAiProvision(action.target, _projectStudioState.value.provisionTargetName)
                    }
                }

                is ElizaAction.OpenCapabilitiesCenter -> {
                    _events.tryEmit(ElizaUiEvent.OpenCapabilitiesModal(action.initialTab))
                }

                is ElizaAction.OpenCalculator,
                is ElizaAction.PickDocument,
                is ElizaAction.PickImage,
                is ElizaAction.PickVideo,
                is ElizaAction.PickFolder -> {
                    _events.tryEmit(ElizaUiEvent.LaunchAction(action))
                }

                null -> Unit
            }

            val assistantItem = ChatMessageItem(
                id = "cmd_${System.nanoTime()}",
                isUser = false,
                text = finalText,
                source = InteractionSource.COMMAND,
                actionUrl = actionUrl,
                actionLabel = actionLabel
            )
            appendMessageItem(assistantItem)

            if (currentPrefs.autoSpeakEnabled) {
                voiceManager.speak(finalText)
            }

            if (commandResult.action !is ElizaAction.ClearHistory) {
                viewModelScope.launch {
                    interactionRepository.saveInteraction(
                        InteractionEntity(
                            userMessage = effectiveText,
                            assistantResponse = finalText,
                            source = InteractionSource.COMMAND.name,
                            actionUrl = actionUrl,
                            actionLabel = actionLabel
                        )
                    )
                }
            }
            return
        }

        // Handle attached file locally when offline, local privacy mode is active, OR AI mode is disabled
        if (currentAttachment != null && !canUseCloudAi) {
            _attachedFile.value = null
            val reason = when {
                currentPrefs.localPrivacyMode -> "Modo Privacidade Local ativo"
                !canUseNetwork -> "Modo offline ativo"
                else -> "Modo comandos ativo"
            }
            val localPreview = when (val payload = currentAttachment.payload) {
                is FilePayload.TextContent -> {
                    val snippet = payload.text.take(650)
                    "($reason) Arquivo \"${currentAttachment.displayName}\" lido localmente:\n\n$snippet"
                }

                is FilePayload.ImageBitmap -> {
                    "($reason) Imagem \"${currentAttachment.displayName}\" carregada (${payload.bitmap.width}x${payload.bitmap.height}). Desative o Modo Privacidade Local e conecte-se ao Gemini IA para análise visual."
                }

                is FilePayload.VideoDocument -> {
                    "($reason) Vídeo \"${currentAttachment.displayName}\" carregado localmente (${payload.durationLabel}). Conecte-se com o Gemini IA ativo para análise multimodal de vídeo."
                }

                is FilePayload.BinaryDocument -> {
                    "($reason) Arquivo \"${currentAttachment.displayName}\" (${currentAttachment.formattedSize}) carregado localmente. Conecte-se com o Gemini IA ativo para analisá-lo."
                }
            }

            appendMessageItem(
                ChatMessageItem(
                    id = "file_${System.nanoTime()}",
                    isUser = false,
                    text = localPreview,
                    source = InteractionSource.COMMAND
                )
            )
            if (currentPrefs.autoSpeakEnabled) {
                voiceManager.speak(localPreview)
            }
            viewModelScope.launch {
                interactionRepository.saveInteraction(
                    InteractionEntity(
                        userMessage = "📎 ${currentAttachment.displayName} — $effectiveText",
                        assistantResponse = localPreview,
                        source = InteractionSource.COMMAND.name
                    )
                )
            }
            return
        }

        // Route gallery image attachments with hardware/schematic intent to structured Raio-X report
        val payload = currentAttachment?.payload
        if (payload is FilePayload.ImageBitmap &&
            overrideAttachment == null &&
            canUseCloudAi &&
            HardwareVisionHelper.isHardwareOrProjectAnalysisQuery(effectiveText)
        ) {
            _attachedFile.value = null
            analyzeHardwareImageForProject(
                sourceBitmap = payload.bitmap,
                customFocus = effectiveText,
                appendUserBubble = false
            )
            return
        }

        // Route to Gemini AI when online, privacy mode permits, and AI is enabled
        if (overrideAttachment == null) {
            _attachedFile.value = null
        }

        lastFailedQuery = effectiveText
        lastFailedAttachment = currentAttachment
        val streamId = "ai_${System.nanoTime()}"
        val recentTurns = buildRecentTurns()

        viewModelScope.launch {
            _aiState.value = AiRequestState.Loading
            appendMessageItem(
                ChatMessageItem(
                    id = streamId,
                    isUser = false,
                    text = "",
                    source = InteractionSource.AI,
                    isStreaming = true
                )
            )

            try {
                val learnedList = learnedCommandRepository.getAllOnce().map {
                    "Quando o usuário disser \"${it.triggerPhrase}\": ${it.targetCommand}"
                }
                val memoryList = longTermMemoryRepository.getAllDecrypted().map {
                    "${it.category} (${it.memoryKey}): ${it.value}"
                }
                val internetContext = if (canUseNetwork && currentAttachment == null) {
                    InternetLookupService.gatherContextIfNeeded(effectiveText)
                } else {
                    null
                }
                val result = aiOrchestrator.orchestrateReply(
                    userMessage = effectiveText,
                    recentTurns = recentTurns,
                    attachedFile = currentAttachment,
                    learnedContext = learnedList,
                    memoryContext = memoryList,
                    internetContext = internetContext,
                    useGoogleSearch = canUseNetwork && currentAttachment == null,
                    orchestrationMode = currentPrefs.aiOrchestrationMode
                ) { partial ->
                    _aiState.value = AiRequestState.Streaming(partial)
                    updateAssistantBubble(streamId, partial, isStreaming = true)
                }

                lastFailedQuery = null
                lastFailedAttachment = null
                _aiState.value = AiRequestState.Idle
                updateAssistantBubble(
                    id = streamId,
                    newText = result.text,
                    isStreaming = false,
                    providerLabel = result.providerLabel
                )

                if (preferences.value.autoSpeakEnabled) {
                    voiceManager.speak(result.text)
                }

                val savedUserPrompt = if (currentAttachment != null) {
                    "📎 ${currentAttachment.displayName} — $effectiveText"
                } else {
                    effectiveText
                }
                interactionRepository.saveInteraction(
                    InteractionEntity(
                        userMessage = savedUserPrompt,
                        assistantResponse = result.text,
                        source = InteractionSource.AI.name
                    )
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Gemini request timed out", e)
                removeBubble(streamId)
                _aiState.value = AiRequestState.Error(
                    "Tempo esgotado ao consultar o Gemini. Verifique sua conexão e tente novamente."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Gemini request failed", e)
                removeBubble(streamId)
                _aiState.value = AiRequestState.Error(
                    e.localizedMessage ?: "Falha ao obter resposta da IA."
                )
            }
        }
    }

    private fun appendMessageItem(item: ChatMessageItem) {
        _messages.update { current ->
            val combined = current + item
            if (combined.size <= MAX_IN_MEMORY_CHAT_ITEMS) {
                combined
            } else {
                val welcome = combined.firstOrNull { it.id == "welcome" }
                val tailCount = if (welcome != null) MAX_IN_MEMORY_CHAT_ITEMS - 1 else MAX_IN_MEMORY_CHAT_ITEMS
                val tail = combined.filterNot { it.id == "welcome" }.takeLast(tailCount)
                if (welcome != null) listOf(welcome) + tail else tail
            }
        }
    }

    private fun buildRecentTurns(): List<ChatTurn> {
        val current = _messages.value.filter { !it.isStreaming && it.id != "welcome" }
        val turns = mutableListOf<ChatTurn>()
        var pendingUser: String? = null
        for (item in current) {
            if (item.isUser) {
                pendingUser = item.text
            } else if (pendingUser != null) {
                turns.add(ChatTurn(userText = pendingUser, modelText = item.text))
                pendingUser = null
            }
        }
        return turns.takeLast(12)
    }

    private fun updateAssistantBubble(
        id: String,
        newText: String,
        isStreaming: Boolean,
        providerLabel: String? = null
    ) {
        _messages.value = _messages.value.map { item ->
            if (item.id == id) {
                item.copy(
                    text = newText,
                    isStreaming = isStreaming,
                    providerLabel = providerLabel ?: item.providerLabel
                )
            } else {
                item
            }
        }
    }

    private fun removeBubble(id: String) {
        _messages.value = _messages.value.filterNot { it.id == id }
    }

    fun deleteHistoryItem(id: Long) {
        viewModelScope.launch {
            interactionRepository.deleteInteraction(id)
        }
    }

    fun clearAllHistory() {
        lastFailedQuery = null
        lastFailedAttachment = null
        viewModelScope.launch {
            interactionRepository.clearHistory()
        }
    }

    override fun onCleared() {
        super.onCleared()
        voiceManager.release()
    }
}
