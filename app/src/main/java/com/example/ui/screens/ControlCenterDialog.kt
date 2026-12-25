package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DevicesOther
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.local.AiProviderEntity
import com.example.data.local.AutonomousAgentEntity
import com.example.data.local.HealthLogEntity
import com.example.data.local.SmartDeviceEntity
import com.example.data.local.TaskEntity
import com.example.data.preferences.UserPreferences
import com.example.data.repository.DecryptedMemoryItem
import com.example.data.repository.SpeakerVoiceProfile
import com.example.security.BiometricCapabilityStatus
import com.example.service.ElizaAutonomousWorker
import com.example.ui.AiProviderStatusBanner
import com.example.ui.components.LiquidGlassPill
import com.example.ui.components.liquidGlassBorder
import com.example.ui.theme.ElizaGlassFill
import com.example.ui.theme.ElizaGlassFillElevated

data class DevicePermissionAudit(
    val micGranted: Boolean,
    val cameraGranted: Boolean = false,
    val notificationsGranted: Boolean,
    val notificationListenerGranted: Boolean,
    val contactsGranted: Boolean,
    val locationGranted: Boolean,
    val callControlGranted: Boolean,
    val accessibilityEnabled: Boolean = false,
    val biometricStatus: BiometricCapabilityStatus
)

@Composable
internal fun ControlCenterDialog(
    preferences: UserPreferences,
    permissionAudit: DevicePermissionAudit,
    memories: List<DecryptedMemoryItem>,
    smartDevices: List<SmartDeviceEntity>,
    autonomousAgents: List<AutonomousAgentEntity>,
    tasks: List<TaskEntity>,
    healthLogs: List<HealthLogEntity>,
    aiProviders: List<AiProviderEntity>,
    aiProviderStatusBanner: AiProviderStatusBanner? = null,
    onToggleLocalPrivacy: (Boolean) -> Unit,
    onToggleInternetAccess: (Boolean) -> Unit,
    onToggleWeatherSafetyAlerts: (Boolean) -> Unit,
    onToggleReadNotificationsAloud: (Boolean) -> Unit,
    onTogglePreserveMusicPlayback: (Boolean) -> Unit = {},
    onToggleSensitiveAuth: (Boolean) -> Unit,
    onToggleBiometricAuth: (Boolean) -> Unit,
    onToggleVoiceAuth: (Boolean) -> Unit,
    onSaveVoicePassphrase: (String) -> Unit,
    onTestBiometrics: () -> Unit,
    onRequestMicPermission: () -> Unit,
    onRequestCameraPermission: () -> Unit = {},
    onRequestNotificationPermission: () -> Unit,
    onRequestNotificationListenerAccess: () -> Unit,
    onRequestContactsPermission: () -> Unit,
    onRequestLocationPermission: () -> Unit,
    onRequestCallPermission: () -> Unit,
    onRequestAccessibilityPermission: () -> Unit = {},
    onOpenAppSettings: () -> Unit,
    onSaveMemory: (category: String, key: String, value: String) -> Unit,
    onDeleteMemory: (Long) -> Unit,
    onAddSmartDevice: (name: String, type: String, url: String, token: String) -> Unit,
    onTriggerSmartDevice: (SmartDeviceEntity, Boolean) -> Unit,
    onDeleteSmartDevice: (Long) -> Unit,
    onAddAutonomousAgent: (name: String, taskType: String, payload: String, intervalMinutes: Long) -> Unit,
    onToggleAutonomousAgent: (AutonomousAgentEntity) -> Unit,
    onRunAutonomousAgentNow: (Long) -> Unit,
    onDeleteAutonomousAgent: (Long) -> Unit,
    onAddTask: (String) -> Unit,
    onToggleTask: (Long, Boolean) -> Unit,
    onDeleteTask: (Long) -> Unit,
    onLogHealth: (String, String, Float) -> Unit,
    onDeleteHealthLog: (Long) -> Unit,
    onSelectOrchestrationMode: (String) -> Unit,
    onAddAiProvider: (String, String, String, String, String, String, Boolean) -> Unit,
    onToggleAiProvider: (AiProviderEntity) -> Unit,
    onSetDefaultAiProvider: (Long) -> Unit,
    onTestAiProvider: (AiProviderEntity) -> Unit,
    onDeleteAiProvider: (Long) -> Unit,
    voiceProfiles: List<SpeakerVoiceProfile> = emptyList(),
    onToggleVoiceSpeakerLock: (Boolean) -> Unit = {},
    onOpenVoiceEnrollment: (Boolean) -> Unit = {},
    onToggleVoiceProfileAllowed: (Long, Boolean) -> Unit = { _, _ -> },
    onDeleteVoiceProfile: (Long) -> Unit = {},
    onVerifyCurrentSpeaker: () -> Unit = {},
    initialTab: Int = 0,
    onDismiss: () -> Unit
) {
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab) }
    val tabs = listOf(
        "IAs & APIs",
        "Privacidade",
        "Segurança",
        "Memória",
        "IoT & Agentes",
        "Produtividade & Saúde",
        "Vozes"
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 560.dp),
            shape = RoundedCornerShape(30.dp),
            color = ElizaGlassFillElevated.copy(alpha = 0.96f),
            border = liquidGlassBorder(accentColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
            shadowElevation = 18.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Apple Control Center Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Shield,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Text(
                            text = stringResource(R.string.control_center_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("control_center_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.learned_close_button),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Segmented Liquid Glass Pill Tabs
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    tabs.forEachIndexed { index, title ->
                        LiquidGlassPill(
                            label = title,
                            selected = selectedTab == index,
                            accentColor = MaterialTheme.colorScheme.primary,
                            onClick = { selectedTab = index },
                            modifier = Modifier.testTag("control_tab_$index")
                        )
                    }
                }

                when (selectedTab) {
                    0 -> AiOrchestrationTab(
                        preferences = preferences,
                        aiProviders = aiProviders,
                        statusBanner = aiProviderStatusBanner,
                        onSelectOrchestrationMode = onSelectOrchestrationMode,
                        onAddAiProvider = onAddAiProvider,
                        onToggleAiProvider = onToggleAiProvider,
                        onSetDefaultAiProvider = onSetDefaultAiProvider,
                        onTestAiProvider = onTestAiProvider,
                        onDeleteAiProvider = onDeleteAiProvider
                    )

                    1 -> PrivacyAndPermissionsTab(
                        preferences = preferences,
                        audit = permissionAudit,
                        onToggleLocalPrivacy = onToggleLocalPrivacy,
                        onToggleInternetAccess = onToggleInternetAccess,
                        onToggleWeatherSafetyAlerts = onToggleWeatherSafetyAlerts,
                        onToggleReadNotificationsAloud = onToggleReadNotificationsAloud,
                        onTogglePreserveMusicPlayback = onTogglePreserveMusicPlayback,
                        onRequestMicPermission = onRequestMicPermission,
                        onRequestCameraPermission = onRequestCameraPermission,
                        onRequestNotificationPermission = onRequestNotificationPermission,
                        onRequestNotificationListenerAccess = onRequestNotificationListenerAccess,
                        onRequestContactsPermission = onRequestContactsPermission,
                        onRequestLocationPermission = onRequestLocationPermission,
                        onRequestCallPermission = onRequestCallPermission,
                        onRequestAccessibilityPermission = onRequestAccessibilityPermission,
                        onOpenAppSettings = onOpenAppSettings
                    )

                    2 -> SecurityAndBiometricsTab(
                        preferences = preferences,
                        biometricStatus = permissionAudit.biometricStatus,
                        onToggleSensitiveAuth = onToggleSensitiveAuth,
                        onToggleBiometricAuth = onToggleBiometricAuth,
                        onToggleVoiceAuth = onToggleVoiceAuth,
                        onSaveVoicePassphrase = onSaveVoicePassphrase,
                        onTestBiometrics = onTestBiometrics
                    )

                    3 -> LongTermMemoryTab(
                        memories = memories,
                        onSaveMemory = onSaveMemory,
                        onDeleteMemory = onDeleteMemory
                    )

                    4 -> SmartHomeAndAgentsTab(
                        smartDevices = smartDevices,
                        autonomousAgents = autonomousAgents,
                        onAddSmartDevice = onAddSmartDevice,
                        onTriggerSmartDevice = onTriggerSmartDevice,
                        onDeleteSmartDevice = onDeleteSmartDevice,
                        onAddAutonomousAgent = onAddAutonomousAgent,
                        onToggleAutonomousAgent = onToggleAutonomousAgent,
                        onRunAutonomousAgentNow = onRunAutonomousAgentNow,
                        onDeleteAutonomousAgent = onDeleteAutonomousAgent
                    )

                    5 -> ProductivityAndHealthTab(
                        tasks = tasks,
                        healthLogs = healthLogs,
                        onAddTask = onAddTask,
                        onToggleTask = onToggleTask,
                        onDeleteTask = onDeleteTask,
                        onLogHealth = onLogHealth,
                        onDeleteHealthLog = onDeleteHealthLog
                    )

                    6 -> VoiceProfilesTab(
                        preferences = preferences,
                        voiceProfiles = voiceProfiles,
                        onToggleVoiceSpeakerLock = onToggleVoiceSpeakerLock,
                        onOpenVoiceEnrollment = onOpenVoiceEnrollment,
                        onToggleVoiceProfileAllowed = onToggleVoiceProfileAllowed,
                        onDeleteVoiceProfile = onDeleteVoiceProfile,
                        onVerifyCurrentSpeaker = onVerifyCurrentSpeaker
                    )
                }
            }
        }
    }
}

@Composable
private fun PrivacyAndPermissionsTab(
    preferences: UserPreferences,
    audit: DevicePermissionAudit,
    onToggleLocalPrivacy: (Boolean) -> Unit,
    onToggleInternetAccess: (Boolean) -> Unit,
    onToggleWeatherSafetyAlerts: (Boolean) -> Unit,
    onToggleReadNotificationsAloud: (Boolean) -> Unit,
    onTogglePreserveMusicPlayback: (Boolean) -> Unit,
    onRequestMicPermission: () -> Unit,
    onRequestCameraPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onRequestNotificationListenerAccess: () -> Unit,
    onRequestContactsPermission: () -> Unit,
    onRequestLocationPermission: () -> Unit,
    onRequestCallPermission: () -> Unit,
    onRequestAccessibilityPermission: () -> Unit,
    onOpenAppSettings: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 400.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ToggleCard(
            title = "Modo Privacidade Local",
            subtitle = "Processa tudo no aparelho e bloqueia envio de dados para nuvem, clima ou buscas externas.",
            checked = preferences.localPrivacyMode,
            onCheckedChange = onToggleLocalPrivacy,
            testTag = "switch_local_privacy"
        )

        ToggleCard(
            title = "Conexão com a Internet em tempo real",
            subtitle = "Permite buscar clima, notícias, pesquisa web e dispositivos IoT quando fora do modo local.",
            checked = preferences.internetAccessAllowed && !preferences.localPrivacyMode,
            enabled = !preferences.localPrivacyMode,
            onCheckedChange = onToggleInternetAccess,
            testTag = "switch_internet_access"
        )

        ToggleCard(
            title = "Alertas de chuva, sol forte (UV) e desastres",
            subtitle = "Monitora previsão horária, índice UV alto, tempestades e alertas sísmicos para avisar com antecedência.",
            checked = preferences.weatherSafetyAlertsEnabled && !preferences.localPrivacyMode,
            enabled = !preferences.localPrivacyMode,
            onCheckedChange = onToggleWeatherSafetyAlerts,
            testTag = "switch_weather_safety"
        )

        ToggleCard(
            title = "Avisar e ler notificações e ligações",
            subtitle = "Anuncia mensagens e ligações recebidas por voz e pergunta se deseja ouvir ou atender.",
            checked = preferences.readNotificationsAloudEnabled,
            onCheckedChange = onToggleReadNotificationsAloud,
            testTag = "switch_read_notifications"
        )

        ToggleCard(
            title = "Preservar vídeos e música (YouTube, Instagram, players)",
            subtitle = "Suspende a escuta automática enquanto vídeos ou músicas tocam para não pausar a reprodução nem ativar o microfone sem parar.",
            checked = preferences.preserveMusicPlaybackEnabled,
            onCheckedChange = onTogglePreserveMusicPlayback,
            testTag = "switch_preserve_music"
        )

        Text(
            text = "Controle rigoroso de permissões",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 6.dp)
        )

        PermissionRow("Microfone (Voz e 2º plano)", audit.micGranted, onRequestMicPermission)
        PermissionRow("Câmera (Identificar e analisar objetos)", audit.cameraGranted, onRequestCameraPermission)
        PermissionRow("Notificações (Alertas e Agentes)", audit.notificationsGranted, onRequestNotificationPermission)
        PermissionRow("Leitor de notificações (Mensagens e chamadas)", audit.notificationListenerGranted, onRequestNotificationListenerAccess)
        PermissionRow("Atender / recusar ligações por voz", audit.callControlGranted, onRequestCallPermission)
        PermissionRow("Fechar apps automaticamente (Acessibilidade)", audit.accessibilityEnabled, onRequestAccessibilityPermission)
        PermissionRow("Contatos (WhatsApp por nome)", audit.contactsGranted, onRequestContactsPermission)
        PermissionRow("Localização aproximada (Clima)", audit.locationGranted, onRequestLocationPermission)

        OutlinedButton(
            onClick = onOpenAppSettings,
            shape = CircleShape,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Filled.Settings,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.size(6.dp))
            Text("Gerenciar permissões no Android")
        }
    }
}

@Composable
private fun SecurityAndBiometricsTab(
    preferences: UserPreferences,
    biometricStatus: BiometricCapabilityStatus,
    onToggleSensitiveAuth: (Boolean) -> Unit,
    onToggleBiometricAuth: (Boolean) -> Unit,
    onToggleVoiceAuth: (Boolean) -> Unit,
    onSaveVoicePassphrase: (String) -> Unit,
    onTestBiometrics: () -> Unit
) {
    var phraseInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 400.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
            border = liquidGlassBorder(accentColor = MaterialTheme.colorScheme.primary)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Criptografia de ponta a ponta",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Memórias e tokens protegidos no Keystore do aparelho; tráfego externo restrito a conexões criptografadas (TLS/HTTPS).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        ToggleCard(
            title = "Confirmar ações sensíveis",
            subtitle = "Exige confirmação antes de enviar WhatsApp, criar arquivos, ligar, acionar IoT ou apagar histórico.",
            checked = preferences.sensitiveAuthEnabled,
            onCheckedChange = onToggleSensitiveAuth,
            testTag = "switch_sensitive_auth"
        )

        ToggleCard(
            title = "Biometria & Reconhecimento Facial",
            subtitle = when (biometricStatus) {
                BiometricCapabilityStatus.BIOMETRIC_AVAILABLE -> "Sensor facial/digital pronto neste aparelho."
                BiometricCapabilityStatus.DEVICE_CREDENTIAL_ONLY -> "Usará o PIN/padrão de desbloqueio do sistema."
                BiometricCapabilityStatus.UNAVAILABLE -> "Nenhuma biometria ou bloqueio configurado."
            },
            checked = preferences.biometricAuthEnabled,
            onCheckedChange = onToggleBiometricAuth,
            testTag = "switch_biometric_auth"
        )

        ToggleCard(
            title = "Confirmação por frase de voz",
            subtitle = if (preferences.hasCustomVoicePassphrase) {
                "Frase secreta personalizada ativa."
            } else {
                "Padrão ativo: diga \"confirmar\" quando solicitado."
            },
            checked = preferences.voiceAuthEnabled,
            onCheckedChange = onToggleVoiceAuth,
            testTag = "switch_voice_auth"
        )

        OutlinedTextField(
            value = phraseInput,
            onValueChange = { phraseInput = it },
            label = { Text("Nova frase secreta de voz") },
            singleLine = true,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("voice_passphrase_input")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    onSaveVoicePassphrase(phraseInput)
                    phraseInput = ""
                },
                enabled = phraseInput.isNotBlank(),
                shape = CircleShape,
                modifier = Modifier
                    .weight(1f)
                    .testTag("save_passphrase_button")
            ) {
                Text("Salvar frase")
            }
            OutlinedButton(
                onClick = onTestBiometrics,
                shape = CircleShape,
                modifier = Modifier.testTag("test_biometrics_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Fingerprint,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.size(4.dp))
                Text("Testar")
            }
        }
    }
}

@Composable
private fun LongTermMemoryTab(
    memories: List<DecryptedMemoryItem>,
    onSaveMemory: (String, String, String) -> Unit,
    onDeleteMemory: (Long) -> Unit
) {
    var keyInput by remember { mutableStateOf("") }
    var valueInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Preferências e fatos salvos com criptografia local:",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedTextField(
                value = keyInput,
                onValueChange = { keyInput = it },
                label = { Text("Chave (ex: Cidade)") },
                singleLine = true,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier
                    .weight(0.9f)
                    .testTag("memory_key_input")
            )
            OutlinedTextField(
                value = valueInput,
                onValueChange = { valueInput = it },
                label = { Text("Valor (ex: Curitiba)") },
                singleLine = true,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier
                    .weight(1.1f)
                    .testTag("memory_value_input")
            )
        }
        Button(
            onClick = {
                onSaveMemory("Preferência", keyInput, valueInput)
                keyInput = ""
                valueInput = ""
            },
            enabled = keyInput.isNotBlank() && valueInput.isNotBlank(),
            shape = CircleShape,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("memory_save_button")
        ) {
            Icon(imageVector = Icons.Filled.Psychology, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.size(6.dp))
            Text("Salvar na memória de longo prazo")
        }

        if (memories.isEmpty()) {
            Text(
                text = "Nenhuma preferência gravada. Diga por exemplo: \"Moro em São Paulo\" ou \"Lembre que prefiro respostas curtas\".",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(memories, key = { it.id }) { item ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = ElizaGlassFill,
                        border = liquidGlassBorder()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${item.category} · ${item.memoryKey}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = item.value,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = { onDeleteMemory(item.id) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Delete,
                                    contentDescription = stringResource(R.string.cd_delete_item),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SmartHomeAndAgentsTab(
    smartDevices: List<SmartDeviceEntity>,
    autonomousAgents: List<AutonomousAgentEntity>,
    onAddSmartDevice: (String, String, String, String) -> Unit,
    onTriggerSmartDevice: (SmartDeviceEntity, Boolean) -> Unit,
    onDeleteSmartDevice: (Long) -> Unit,
    onAddAutonomousAgent: (String, String, String, Long) -> Unit,
    onToggleAutonomousAgent: (AutonomousAgentEntity) -> Unit,
    onRunAutonomousAgentNow: (Long) -> Unit,
    onDeleteAutonomousAgent: (Long) -> Unit
) {
    var devName by remember { mutableStateOf("") }
    var devUrl by remember { mutableStateOf("") }
    var devToken by remember { mutableStateOf("") }

    var agentName by remember { mutableStateOf("") }
    var agentPayload by remember { mutableStateOf("") }
    var selectedTaskType by remember { mutableStateOf(ElizaAutonomousWorker.TYPE_WEATHER) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 400.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Casa Inteligente & IoT",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )
        OutlinedTextField(
            value = devName,
            onValueChange = { devName = it },
            label = { Text("Nome (ex: Luz da Sala)") },
            singleLine = true,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("iot_name_input")
        )
        OutlinedTextField(
            value = devUrl,
            onValueChange = { devUrl = it },
            label = { Text("Webhook HTTPS (Home Assistant / Tuya)") },
            singleLine = true,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("iot_url_input")
        )
        OutlinedTextField(
            value = devToken,
            onValueChange = { devToken = it },
            label = { Text("Token Bearer (opcional, salvo criptografado)") },
            singleLine = true,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("iot_token_input")
        )
        Button(
            onClick = {
                onAddSmartDevice(devName, "IoT", devUrl, devToken)
                devName = ""
                devUrl = ""
                devToken = ""
            },
            enabled = devName.isNotBlank() && devUrl.isNotBlank(),
            shape = CircleShape,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("iot_add_button")
        ) {
            Icon(imageVector = Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.size(6.dp))
            Text("Cadastrar dispositivo IoT")
        }

        smartDevices.forEach { dev ->
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = ElizaGlassFill,
                border = liquidGlassBorder()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.DevicesOther,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(dev.name, style = MaterialTheme.typography.labelMedium)
                        Text(
                            text = if (dev.isOn) "Estado: Ligado" else "Estado: Desligado",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { onTriggerSmartDevice(dev, !dev.isOn) },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PowerSettingsNew,
                            contentDescription = "Alternar ${dev.name}",
                            tint = if (dev.isOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { onDeleteSmartDevice(dev.id) },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.cd_delete_item),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Agentes Autônomos em 2º plano",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val types = listOf(
                ElizaAutonomousWorker.TYPE_WEATHER to "Clima",
                ElizaAutonomousWorker.TYPE_NEWS to "Notícias",
                ElizaAutonomousWorker.TYPE_DIAGNOSTICS to "Sistema"
            )
            types.forEach { (typeKey, label) ->
                LiquidGlassPill(
                    label = label,
                    selected = selectedTaskType == typeKey,
                    onClick = { selectedTaskType = typeKey }
                )
            }
        }
        OutlinedTextField(
            value = agentName,
            onValueChange = { agentName = it },
            label = { Text("Nome do agente (ex: Resumo matinal)") },
            singleLine = true,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("agent_name_input")
        )
        OutlinedTextField(
            value = agentPayload,
            onValueChange = { agentPayload = it },
            label = { Text("Cidade ou tema (opcional)") },
            singleLine = true,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("agent_payload_input")
        )
        Button(
            onClick = {
                onAddAutonomousAgent(agentName, selectedTaskType, agentPayload, 60L)
                agentName = ""
                agentPayload = ""
            },
            enabled = agentName.isNotBlank(),
            shape = CircleShape,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("agent_add_button")
        ) {
            Icon(imageVector = Icons.Filled.Security, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.size(6.dp))
            Text("Ativar agente a cada 1h")
        }

        autonomousAgents.forEach { agent ->
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = ElizaGlassFill,
                border = liquidGlassBorder()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(agent.name, style = MaterialTheme.typography.labelMedium)
                        Text(
                            text = agent.lastResultSummary.ifBlank { "Aguardando próxima execução periódica." },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = { onRunAutonomousAgentNow(agent.id) },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = "Executar ${agent.name}",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    Switch(
                        checked = agent.enabled,
                        onCheckedChange = { onToggleAutonomousAgent(agent) }
                    )
                    IconButton(
                        onClick = { onDeleteAutonomousAgent(agent.id) },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.cd_delete_item),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProductivityAndHealthTab(
    tasks: List<TaskEntity>,
    healthLogs: List<HealthLogEntity>,
    onAddTask: (String) -> Unit,
    onToggleTask: (Long, Boolean) -> Unit,
    onDeleteTask: (Long) -> Unit,
    onLogHealth: (String, String, Float) -> Unit,
    onDeleteHealthLog: (Long) -> Unit
) {
    var taskInput by remember { mutableStateOf("") }
    var healthInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 400.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Gerenciador de Tarefas",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = taskInput,
                onValueChange = { taskInput = it },
                label = { Text("Nova tarefa (ex: Comprar café)") },
                singleLine = true,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier
                    .weight(1f)
                    .testTag("task_input")
            )
            Button(
                onClick = {
                    onAddTask(taskInput)
                    taskInput = ""
                },
                enabled = taskInput.isNotBlank(),
                shape = CircleShape,
                modifier = Modifier.testTag("task_add_button")
            ) {
                Icon(imageVector = Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            }
        }

        tasks.forEach { task ->
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = ElizaGlassFill,
                border = liquidGlassBorder()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = task.isCompleted,
                        onCheckedChange = { checked -> onToggleTask(task.id, checked) }
                    )
                    Spacer(modifier = Modifier.size(4.dp))
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { onDeleteTask(task.id) },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.cd_delete_item),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Saúde & Bem-estar",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = healthInput,
                onValueChange = { healthInput = it },
                label = { Text("Registro (ex: 500ml de água ou 30 min caminhada)") },
                singleLine = true,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier
                    .weight(1f)
                    .testTag("health_input")
            )
            Button(
                onClick = {
                    onLogHealth("Bem-estar", healthInput, 1f)
                    healthInput = ""
                },
                enabled = healthInput.isNotBlank(),
                shape = CircleShape,
                modifier = Modifier.testTag("health_add_button")
            ) {
                Icon(imageVector = Icons.Filled.Favorite, contentDescription = null, modifier = Modifier.size(16.dp))
            }
        }

        healthLogs.forEach { log ->
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = ElizaGlassFill,
                border = liquidGlassBorder()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Favorite,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = log.summary,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { onDeleteHealthLog(log.id) },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.cd_delete_item),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceProfilesTab(
    preferences: UserPreferences,
    voiceProfiles: List<SpeakerVoiceProfile>,
    onToggleVoiceSpeakerLock: (Boolean) -> Unit,
    onOpenVoiceEnrollment: (Boolean) -> Unit,
    onToggleVoiceProfileAllowed: (Long, Boolean) -> Unit,
    onDeleteVoiceProfile: (Long) -> Unit,
    onVerifyCurrentSpeaker: () -> Unit
) {
    val ownerProfile = voiceProfiles.firstOrNull { it.isOwner }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 420.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ToggleCard(
            title = "Reconhecer voz e restringir comandos",
            subtitle = if (ownerProfile != null) {
                "Quando ativo, apenas ${ownerProfile.profileName} e pessoas autorizadas podem dar comandos de voz."
            } else {
                "Cadastre sua voz primeiro para bloquear comandos de desconhecidos."
            },
            checked = preferences.voiceSpeakerLockEnabled,
            onCheckedChange = onToggleVoiceSpeakerLock,
            testTag = "switch_voice_speaker_lock"
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { onOpenVoiceEnrollment(true) },
                shape = CircleShape,
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .testTag("enroll_owner_voice_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.RecordVoiceOver,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text(if (ownerProfile == null) "Cadastrar Minha Voz" else "Atualizar Minha Voz")
            }

            OutlinedButton(
                onClick = { onOpenVoiceEnrollment(false) },
                shape = CircleShape,
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .testTag("enroll_guest_voice_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.PersonAdd,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text("Outra Pessoa")
            }
        }

        if (voiceProfiles.isNotEmpty()) {
            OutlinedButton(
                onClick = onVerifyCurrentSpeaker,
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("verify_speaker_now_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.GraphicEq,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text("Testar: Quem está falando agora?")
            }
        }

        if (voiceProfiles.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = ElizaGlassFill,
                border = liquidGlassBorder()
            ) {
                Text(
                    text = "Nenhuma voz cadastrada ainda. Toque em \"Cadastrar Minha Voz\", diga seu nome e grave uma frase curta para a Eliza lembrar quem é você.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp)
                )
            }
        } else {
            voiceProfiles.forEach { profile ->
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = ElizaGlassFill,
                    border = liquidGlassBorder(
                        accentColor = when {
                            profile.isOwner -> MaterialTheme.colorScheme.primary
                            profile.isAllowed -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                        }
                    ),
                    modifier = Modifier.testTag("voice_profile_card_${profile.id}")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = profile.profileName,
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Surface(
                                    shape = CircleShape,
                                    color = if (profile.isOwner) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                    } else if (profile.isAllowed) {
                                        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f)
                                    } else {
                                        MaterialTheme.colorScheme.error.copy(alpha = 0.16f)
                                    }
                                ) {
                                    Text(
                                        text = when {
                                            profile.isOwner -> "Proprietário"
                                            profile.isAllowed -> "Permitido"
                                            else -> "Bloqueado"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = when {
                                            profile.isOwner -> MaterialTheme.colorScheme.primary
                                            profile.isAllowed -> MaterialTheme.colorScheme.tertiary
                                            else -> MaterialTheme.colorScheme.error
                                        },
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text(
                                text = "${profile.sampleCount} amostra(s) acústica(s) · " +
                                    if (profile.isOwner) {
                                        "Acesso total garantido"
                                    } else if (profile.isAllowed) {
                                        "Autorizado por você a usar comandos"
                                    } else {
                                        "Aguardando sua permissão"
                                    },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (!profile.isOwner) {
                            Switch(
                                checked = profile.isAllowed,
                                onCheckedChange = { allowed ->
                                    onToggleVoiceProfileAllowed(profile.id, allowed)
                                },
                                modifier = Modifier.testTag("voice_profile_allow_switch_${profile.id}")
                            )
                        }

                        IconButton(
                            onClick = { onDeleteVoiceProfile(profile.id) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("voice_profile_delete_${profile.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = "Remover perfil de voz ${profile.profileName}",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleCard(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = ElizaGlassFill,
        border = liquidGlassBorder(accentColor = if (checked) MaterialTheme.colorScheme.primary else null)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.labelLarge)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = checked,
                enabled = enabled,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.testTag(testTag)
            )
        }
    }
}

@Composable
private fun PermissionRow(
    label: String,
    granted: Boolean,
    onRequest: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = ElizaGlassFill,
        border = liquidGlassBorder()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f)
            )
            if (granted) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = "Concedida",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            } else {
                TextButton(onClick = onRequest) {
                    Text("Permitir")
                }
            }
        }
    }
}
