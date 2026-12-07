package com.example.ui

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.ChatTurn
import com.example.ai.ElizaAiService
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
import com.example.service.ElizaAutonomousWorker
import com.example.service.ElizaBackgroundService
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
import com.example.voice.VoiceAssistantManager
import kotlinx.coroutines.CancellationException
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
    val isStreaming: Boolean = false
)

data class PendingSensitiveAuth(
    val effectiveText: String,
    val actionLabel: String
)

sealed interface ElizaUiEvent {
    data class LaunchAction(val action: ElizaAction) : ElizaUiEvent
    data class ShowNotice(val message: String) : ElizaUiEvent
    data object RequestContactsPermission : ElizaUiEvent
    data object RequestLocationPermission : ElizaUiEvent
    data object OpenCreateFileEditor : ElizaUiEvent
    data object OpenControlCenterDialog : ElizaUiEvent
    data class PromptBiometricAuth(val reason: String) : ElizaUiEvent
}

class ElizaViewModel(application: Application) : AndroidViewModel(application) {

    private val database = ElizaDatabase.getInstance(application)
    private val interactionRepository = InteractionRepository(database.interactionDao())
    private val learnedCommandRepository = LearnedCommandRepository(database.learnedCommandDao())
    private val longTermMemoryRepository = LongTermMemoryRepository(database.longTermMemoryDao())
    private val smartHomeController = SmartHomeController(database.smartDeviceDao())
    private val autonomousAgentDao = database.autonomousAgentDao()
    private val preferencesRepository = UserPreferencesRepository(application)
    private val fileManager = DeviceFileManager(application)
    private val aiService by lazy { ElizaAiService() }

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

    private val _events = MutableSharedFlow<ElizaUiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<ElizaUiEvent> = _events.asSharedFlow()

    private var lastFailedQuery: String? = null
    private var lastFailedAttachment: AttachedDeviceFile? = null
    private var pendingWhatsAppAction: ElizaAction.SendWhatsApp? = null
    private var pendingWeatherAction: Pair<String, ElizaAction.CheckWeather>? = null
    private var hasPromptedLocationThisSession = false

    val voiceManager = VoiceAssistantManager(
        context = application,
        onSpeechResult = { transcript ->
            submitUserMessage(transcript)
        },
        onSpeechError = { errorMsg ->
            _events.tryEmit(ElizaUiEvent.ShowNotice(errorMsg))
        }
    )

    val isListening: StateFlow<Boolean> = voiceManager.isListening
    val isSpeaking: StateFlow<Boolean> = voiceManager.isSpeaking
    val isTtsReady: StateFlow<Boolean> = voiceManager.isTtsReady
    val partialTranscript: StateFlow<String> = voiceManager.partialTranscript
    val rmsLevel: StateFlow<Float> = voiceManager.rmsLevel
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
        val preferOffline = !isOnline.value || currentPrefs.localPrivacyMode
        voiceManager.startListening(preferOffline = preferOffline)
    }

    fun stopVoiceListening() {
        voiceManager.stopListening()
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
        allowLearnedLookup: Boolean = true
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
            LongTermMemoryParser.extractPreferenceOrProfile(effectiveText)?.let { pref ->
                viewModelScope.launch {
                    longTermMemoryRepository.savePreference(pref.category, pref.key, pref.value)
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
                                allowLearnedLookup = false
                            )
                        }
                    } else {
                        continueHandlingMessage(
                            effectiveText = effectiveText,
                            currentAttachment = null,
                            overrideAttachment = overrideAttachment,
                            skipSensitiveGate = false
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
            skipSensitiveGate = false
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
        skipSensitiveGate: Boolean = false
    ) {
        val currentPrefs = preferences.value
        val canUseNetwork = isOnline.value &&
            !currentPrefs.localPrivacyMode &&
            currentPrefs.internetAccessAllowed
        val canUseCloudAi = canUseNetwork && currentPrefs.aiAssistantEnabled

        val commandResult = ElizaCommandEngine.tryHandleCommand(
            rawMessage = effectiveText,
            aiEnabled = canUseCloudAi,
            isOnline = canUseNetwork,
            hasAttachedFile = currentAttachment != null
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
                    when (val outcome = DeviceAppLauncher.openAppInfoForForceStop(getApplication(), action.appName)) {
                        is AppLaunchOutcome.Launched -> {
                            finalText = "Por segurança do Android, apps de terceiros não podem encerrar outros aplicativos automaticamente. Abri as informações de ${outcome.appLabel} para você tocar em Forçar parada."
                        }

                        is AppLaunchOutcome.NotInstalled -> {
                            finalText = "Não encontrei \"${outcome.requestedName}\" instalado neste dispositivo."
                        }

                        is AppLaunchOutcome.Failed -> {
                            finalText = outcome.message
                        }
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
                    finalText = DeviceProductivityController.playMusic(getApplication(), action.query)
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
                val reply = aiService.streamReply(
                    userMessage = effectiveText,
                    recentTurns = recentTurns,
                    attachedFile = currentAttachment,
                    learnedContext = learnedList,
                    memoryContext = memoryList,
                    internetContext = internetContext,
                    useGoogleSearch = canUseNetwork && currentAttachment == null
                ) { partial ->
                    _aiState.value = AiRequestState.Streaming(partial)
                    updateAssistantBubble(streamId, partial, isStreaming = true)
                }

                lastFailedQuery = null
                lastFailedAttachment = null
                _aiState.value = AiRequestState.Idle
                updateAssistantBubble(streamId, reply, isStreaming = false)

                if (preferences.value.autoSpeakEnabled) {
                    voiceManager.speak(reply)
                }

                val savedUserPrompt = if (currentAttachment != null) {
                    "📎 ${currentAttachment.displayName} — $effectiveText"
                } else {
                    effectiveText
                }
                interactionRepository.saveInteraction(
                    InteractionEntity(
                        userMessage = savedUserPrompt,
                        assistantResponse = reply,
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

    private fun updateAssistantBubble(id: String, newText: String, isStreaming: Boolean) {
        _messages.value = _messages.value.map { item ->
            if (item.id == id) {
                item.copy(text = newText, isStreaming = isStreaming)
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
