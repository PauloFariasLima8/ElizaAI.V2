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
import com.example.files.AttachedDeviceFile
import com.example.files.DeviceFileManager
import com.example.files.DeviceFolderEntry
import com.example.files.FilePayload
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
import com.example.system.DeviceProductivityController
import com.example.system.DeviceVolumeController
import com.example.system.DeviceWeatherService
import com.example.system.InternetLookupService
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
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TAG = "ElizaViewModel"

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
    val isStreaming: Boolean = false
)

data class PendingSensitiveAuth(
    val effectiveText: String,
    val actionLabel: String
)

data class CameraVisionRequest(
    val prompt: String? = null,
    val useFrontCamera: Boolean = false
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
    data class RequestCameraVision(val prompt: String? = null, val useFrontCamera: Boolean = false) : ElizaUiEvent
    data class PromptBiometricAuth(val reason: String) : ElizaUiEvent
}

class ElizaViewModel(application: Application) : AndroidViewModel(application) {

    private val database = ElizaDatabase.getInstance(application)
    private val interactionRepository = InteractionRepository(database.interactionDao())
    private val learnedCommandRepository = LearnedCommandRepository(database.learnedCommandDao())
    private val longTermMemoryRepository = LongTermMemoryRepository(database.longTermMemoryDao())
    private val voiceProfileRepository = VoiceProfileRepository(database.voiceProfileDao())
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

    private val _voiceEnrollmentState = MutableStateFlow<VoiceEnrollmentUiState?>(null)
    val voiceEnrollmentState: StateFlow<VoiceEnrollmentUiState?> = _voiceEnrollmentState.asStateFlow()

    private val _recognizedSpeakerLabel = MutableStateFlow<String?>(null)
    val recognizedSpeakerLabel: StateFlow<String?> = _recognizedSpeakerLabel.asStateFlow()

    private val _isVoiceRecording = MutableStateFlow(false)
    private val _voiceRmsLevel = MutableStateFlow(0f)

    private val _events = MutableSharedFlow<ElizaUiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<ElizaUiEvent> = _events.asSharedFlow()

    private var lastFailedQuery: String? = null
    private var lastFailedAttachment: AttachedDeviceFile? = null
    private var pendingWhatsAppAction: ElizaAction.SendWhatsApp? = null
    private var pendingWeatherAction: Pair<String, ElizaAction.CheckWeather>? = null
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
                _voiceEnrollmentState.value = _voiceEnrollmentState.value?.copy(
                    isListeningName = false,
                    statusMessage = "Não ouvi seu nome ($errorMsg). Você pode falar novamente ou digitar abaixo.",
                    statusIsError = true
                )
            } else {
                awaitingOfflineSpeakerVerifyForTranscript = false
                _events.tryEmit(ElizaUiEvent.ShowNotice(errorMsg))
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
            combine(isListening, isSpeaking) { listening, speaking ->
                listening || speaking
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
                    _messages.value = _messages.value + ChatMessageItem(
                        id = "notif_${System.nanoTime()}",
                        isUser = false,
                        text = personalizedPrompt,
                        source = InteractionSource.COMMAND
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

    fun requestCameraVisionFlow(prompt: String? = null, useFrontCamera: Boolean = false) {
        _events.tryEmit(ElizaUiEvent.RequestCameraVision(prompt = prompt, useFrontCamera = useFrontCamera))
    }

    fun openCameraVision(prompt: String? = null, useFrontCamera: Boolean = false) {
        _cameraVisionRequest.value = CameraVisionRequest(prompt = prompt, useFrontCamera = useFrontCamera)
    }

    fun dismissCameraVision() {
        _cameraVisionRequest.value = null
    }

    fun analyzeCapturedCameraBitmap(bitmap: Bitmap, customPrompt: String?) {
        _cameraVisionRequest.value = null
        val timestampLabel = SimpleDateFormat("HH:mm:ss", Locale.forLanguageTag("pt-BR")).format(Date())
        val estimatedSize = runCatching {
            val baos = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 75, baos)
            baos.size().toLong()
        }.getOrDefault(0L)

        val capturedAttachment = AttachedDeviceFile(
            uri = Uri.parse("eliza://camera/capture_${System.currentTimeMillis()}.jpg"),
            displayName = "Câmera Eliza ($timestampLabel)",
            mimeType = "image/jpeg",
            sizeBytes = estimatedSize,
            payload = FilePayload.ImageBitmap(bitmap)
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
            _events.tryEmit(ElizaUiEvent.ShowNotice("Preencha nome, modelo e chave da API."))
            return
        }
        val validUrl = ExternalAiUrlValidator.validateHttpsEndpoint(baseUrl).getOrElse { err ->
            _events.tryEmit(ElizaUiEvent.ShowNotice(err.message ?: "URL da API inválida."))
            return
        }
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
            if (isFirstProvider && preferences.value.aiOrchestrationMode == AiOrchestrationModes.ELIZA_AUTO) {
                preferencesRepository.setAiOrchestrationMode(AiOrchestrationModes.COLLABORATIVE)
                _events.tryEmit(
                    ElizaUiEvent.ShowNotice(
                        "API \"$cleanName\" salva e modo Equipe ativado no orquestrador."
                    )
                )
            } else {
                _events.tryEmit(
                    ElizaUiEvent.ShowNotice("API \"$cleanName\" salva e criptografada no orquestrador.")
                )
            }
        }
    }

    fun toggleAiProvider(provider: AiProviderEntity) {
        viewModelScope.launch {
            aiProviderDao.setEnabled(provider.id, !provider.enabled)
        }
    }

    fun setDefaultAiProvider(id: Long) {
        viewModelScope.launch {
            aiProviderDao.setAsDefault(id)
            _events.tryEmit(ElizaUiEvent.ShowNotice("IA principal do orquestrador atualizada."))
        }
    }

    fun testAiProvider(provider: AiProviderEntity) {
        if (!isOnline.value || preferences.value.localPrivacyMode) {
            _events.tryEmit(ElizaUiEvent.ShowNotice("Conecte-se à internet e desative a Privacidade Local para testar a API."))
            return
        }
        viewModelScope.launch {
            _events.tryEmit(ElizaUiEvent.ShowNotice("Testando conexão com ${provider.displayName}…"))
            val res = externalAiClient.testConnection(provider)
            val notice = res.fold(
                onSuccess = { reply -> "${provider.displayName} respondeu: ${reply.take(80)}" },
                onFailure = { err -> "Falha em ${provider.displayName}: ${err.message ?: "verifique chave e endpoint"}" }
            )
            _events.tryEmit(ElizaUiEvent.ShowNotice(notice))
        }
    }

    fun deleteAiProvider(id: Long) {
        viewModelScope.launch {
            aiProviderDao.deleteById(id)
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
            if (prefs.backgroundListeningEnabled && !ElizaBackgroundService.isRunning.value) {
                ElizaBackgroundService.start(getApplication())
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
        ElizaBackgroundService.pauseMic(getApplication())
        val currentPrefs = preferences.value
        val onlineNow = isOnline.value
        val canUseNetwork = onlineNow && !currentPrefs.localPrivacyMode && currentPrefs.internetAccessAllowed
        val canTranscribeCloud = canUseNetwork && currentPrefs.aiAssistantEnabled

        viewModelScope.launch {
            val candidates = voiceProfileRepository.getEnrolledCandidates()
            if (currentPrefs.voiceSpeakerLockEnabled && candidates.isNotEmpty() && canTranscribeCloud) {
                startAcousticVerifiedVoiceCapture(candidates, currentPrefs)
            } else {
                awaitingOfflineSpeakerVerifyForTranscript =
                    currentPrefs.voiceSpeakerLockEnabled && candidates.isNotEmpty()
                val preferOffline = !onlineNow || currentPrefs.localPrivacyMode
                voiceManager.startListening(preferOffline = preferOffline)
            }
        }
    }

    private fun startAcousticVerifiedVoiceCapture(
        candidates: List<com.example.voice.EnrolledVoiceCandidate>,
        prefs: com.example.data.preferences.UserPreferences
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
            _events.tryEmit(ElizaUiEvent.ShowNotice("Confirmando sua voz… diga \"confirmar\" rapidamente."))
            if (prefs.autoSpeakEnabled) {
                voiceManager.speak("Confirmando sua voz, diga confirmar.")
                kotlinx.coroutines.delay(1_850L)
            }
            _isVoiceRecording.value = true
            try {
                val recorded = speakerVoiceRecorder.recordUtterance(
                    maxDurationMs = 3_400L,
                    minSpeechBeforeAutoStopMs = 500L,
                    silenceAutoStopMs = 850L,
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

                    else -> {
                        val blockedMsg = "Voz não reconhecida. Apenas ${ownerName ?: "o proprietário"} ou pessoas autorizadas podem executar comandos."
                        appendAndSaveLocalReply(transcript, blockedMsg, prefs.autoSpeakEnabled)
                    }
                }
            } finally {
                _isVoiceRecording.value = false
                _voiceRmsLevel.value = 0f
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
        ElizaBackgroundService.pauseMic(getApplication())
        voiceCaptureJob?.cancel()
        speakerVoiceRecorder.cancelCurrentRecording()
        awaitingEnrollmentNameFromSpeech = true
        _voiceEnrollmentState.value = _voiceEnrollmentState.value?.copy(
            isListeningName = true,
            isRecordingAcoustic = false,
            statusMessage = "Diga seu nome (ex: \"Meu nome é Paulo\").",
            statusIsError = false
        )
        val prefs = preferences.value
        val preferOffline = !isOnline.value || prefs.localPrivacyMode
        voiceManager.startListening(preferOffline = preferOffline)
    }

    fun recordAcousticSampleForEnrollment() {
        val current = _voiceEnrollmentState.value ?: return
        if (current.isRecordingAcoustic) return
        ElizaBackgroundService.pauseMic(getApplication())
        voiceManager.stopListening()
        awaitingEnrollmentNameFromSpeech = false
        voiceCaptureJob?.cancel()
        voiceCaptureJob = viewModelScope.launch {
            _isVoiceRecording.value = true
            _voiceEnrollmentState.value = _voiceEnrollmentState.value?.copy(
                isRecordingAcoustic = true,
                rmsLevel = 0f,
                statusMessage = "Gravando sua voz… fale em tom natural por cerca de 3 segundos.",
                statusIsError = false
            )
            try {
                val prefs = preferences.value
                val recorded = speakerVoiceRecorder.recordUtterance(
                    maxDurationMs = 4_800L,
                    minSpeechBeforeAutoStopMs = 1_100L,
                    silenceAutoStopMs = 1_050L,
                    preserveMusicPlayback = prefs.preserveMusicPlaybackEnabled
                ) { rms ->
                    _voiceRmsLevel.value = rms
                    _voiceEnrollmentState.value = _voiceEnrollmentState.value?.copy(rmsLevel = rms)
                }
                if (recorded == null || !recorded.hadClearSpeech) {
                    _voiceEnrollmentState.value = _voiceEnrollmentState.value?.copy(
                        isRecordingAcoustic = false,
                        rmsLevel = 0f,
                        statusMessage = "Amostra muito baixa ou silenciosa. Aproxime-se do microfone e fale uma frase completa.",
                        statusIsError = true
                    )
                    return@launch
                }
                val extracted = SpeakerRecognitionEngine.extractVoiceprint(recorded.samples)
                if (extracted == null || !extracted.quality.isSufficientForEnrollment) {
                    _voiceEnrollmentState.value = _voiceEnrollmentState.value?.copy(
                        isRecordingAcoustic = false,
                        rmsLevel = 0f,
                        statusMessage = "Fale um pouco mais (pelo menos 1,5s de voz clara) para criar a assinatura acústica.",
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
        speakerVoiceRecorder.cancelCurrentRecording()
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
            ElizaBackgroundService.pauseMic(getApplication())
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
            _messages.value = _messages.value + ChatMessageItem(
                id = loadingId,
                isUser = false,
                text = "",
                source = InteractionSource.COMMAND,
                isStreaming = true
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

        _messages.value = _messages.value + ChatMessageItem(
            id = "wa_${System.nanoTime()}",
            isUser = false,
            text = responseText,
            source = InteractionSource.COMMAND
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

    fun onLocationPermissionResult(@Suppress("UNUSED_PARAMETER") granted: Boolean) {
        val pending = pendingWeatherAction ?: return
        pendingWeatherAction = null
        executeWeatherLookup(userPrompt = pending.first, action = pending.second)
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
            _messages.value = _messages.value + ChatMessageItem(
                id = loadingId,
                isUser = false,
                text = "",
                source = InteractionSource.COMMAND,
                isStreaming = true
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
            _messages.value = _messages.value + userItem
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
        _messages.value = _messages.value + ChatMessageItem(
            id = "learned_${System.nanoTime()}",
            isUser = false,
            text = replyText,
            source = InteractionSource.COMMAND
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
                        _events.tryEmit(ElizaUiEvent.LaunchAction(action))
                    }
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
                    finalText = DeviceProductivityController.launchNavigation(getApplication(), action.destination)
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
                            _messages.value = _messages.value + ChatMessageItem(
                                id = loadingId,
                                isUser = false,
                                text = "",
                                source = InteractionSource.COMMAND,
                                isStreaming = true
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
                            useFrontCamera = action.useFrontCamera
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
            _messages.value = _messages.value + assistantItem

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

            _messages.value = _messages.value + ChatMessageItem(
                id = "file_${System.nanoTime()}",
                isUser = false,
                text = localPreview,
                source = InteractionSource.COMMAND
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
            _messages.value = _messages.value + ChatMessageItem(
                id = streamId,
                isUser = false,
                text = "",
                source = InteractionSource.AI,
                isStreaming = true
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
        return turns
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
        viewModelScope.launch {
            interactionRepository.clearHistory()
        }
    }

    override fun onCleared() {
        super.onCleared()
        voiceManager.release()
    }
}
