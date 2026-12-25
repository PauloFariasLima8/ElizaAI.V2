package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MarkChatUnread
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.InteractionSource
import com.example.data.local.LearnedCommandEntity
import com.example.data.preferences.UserPreferences
import com.example.files.AttachedDeviceFile
import com.example.files.DeviceFolderEntry
import com.example.files.FilePayload
import com.example.service.CapturedNotificationItem
import com.example.system.NavigationRoutePlan
import com.example.ui.AiRequestState
import com.example.ui.ChatMessageItem
import com.example.ui.PendingSensitiveAuth
import com.example.ui.components.ElizaOrb
import com.example.ui.components.LiquidGlassPill
import com.example.ui.components.LiquidGlassSurface
import com.example.ui.components.liquidGlassBorder
import com.example.ui.theme.ElizaGlassFill
import com.example.ui.theme.ElizaGlassFillElevated

private val QuickCommands = listOf(
    "Quem te criou?",
    "Quais suas funções?",
    "Mostrar melhorias",
    "Abrir navegador",
    "Abrir meus projetos",
    "Identificar objeto",
    "Me guie até a Avenida Paulista",
    "Clima hoje",
    "Alertas do tempo",
    "Ler notificações",
    "Criar arquivo de texto",
    "Status do sistema",
    "Abrir Câmera",
    "Pesquisar na internet tecnologia",
    "Abrir arquivo",
    "20% de 350",
    "Que horas são?"
)

@Composable
fun AssistantScreen(
    messages: List<ChatMessageItem>,
    aiState: AiRequestState,
    inputText: String,
    attachedFile: AttachedDeviceFile?,
    folderEntries: List<DeviceFolderEntry>?,
    isOnline: Boolean,
    isListening: Boolean,
    isSpeaking: Boolean,
    partialTranscript: String,
    rmsLevel: Float,
    preferences: UserPreferences,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit,
    onOrbClick: () -> Unit,
    onInputChanged: (String) -> Unit,
    onSendText: () -> Unit,
    onQuickCommand: (String) -> Unit,
    onPickDocument: () -> Unit,
    onPickImage: () -> Unit,
    onPickVideo: () -> Unit = {},
    onOpenCameraVision: () -> Unit = {},
    onPickFolder: () -> Unit,
    onClearAttachment: () -> Unit,
    onSelectFolderFile: (DeviceFolderEntry) -> Unit,
    onDismissFolderDialog: () -> Unit,
    onToggleAutoSpeak: () -> Unit,
    onToggleAiMode: () -> Unit,
    isBackgroundListening: Boolean = false,
    onToggleBackgroundListening: () -> Unit = {},
    onOpenAssistantSettings: () -> Unit = {},
    onOpenControlCenter: () -> Unit = {},
    activeAiProvidersCount: Int = 0,
    onOpenOrchestrator: () -> Unit = onOpenControlCenter,
    voiceProfilesCount: Int = 0,
    ownerVoiceName: String? = null,
    voiceSpeakerLockActive: Boolean = false,
    onOpenVoiceProfiles: () -> Unit = onOpenControlCenter,
    projectsCount: Int = 0,
    onOpenProjectStudio: () -> Unit = {},
    onOpenCapabilities: () -> Unit = {},
    pendingSensitiveAuth: PendingSensitiveAuth? = null,
    onTriggerBiometricAuth: () -> Unit = {},
    onCancelSensitiveAuth: () -> Unit = {},
    learnedCommands: List<LearnedCommandEntity> = emptyList(),
    onTeachCustomCommand: (String, String) -> Unit = { _, _ -> },
    onDeleteLearnedCommand: (Long) -> Unit = {},
    pendingCreateFileName: String? = null,
    onOpenCreateFileDialog: () -> Unit = {},
    onCreateCustomTextFile: (String, String) -> Unit = { _, _ -> },
    onDismissCreateFileDialog: () -> Unit = {},
    onSpeakMessage: (String) -> Unit,
    onStopSpeaking: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenHardwareReport: (String) -> Unit = {},
    onRetryAi: () -> Unit,
    onDismissError: () -> Unit,
    hasNotificationListenerAccess: Boolean = true,
    onRequestNotificationListenerAccess: () -> Unit = {},
    pendingNotificationPrompt: CapturedNotificationItem? = null,
    onReadPendingNotification: () -> Unit = {},
    onAnswerIncomingCall: () -> Unit = {},
    onDeclineIncomingCall: () -> Unit = {},
    onDismissPendingNotification: () -> Unit = {},
    onOpenBrowser: () -> Unit = {},
    activeNavigationRoute: NavigationRoutePlan? = null,
    onOpenNavigationGuide: () -> Unit = {},
    onNextNavigationStep: () -> Unit = {},
    onSpeakNavigationStep: () -> Unit = {},
    onCollapseOverlay: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val isThinking = aiState is AiRequestState.Loading || aiState is AiRequestState.Streaming
    var showAttachMenu by remember { mutableStateOf(false) }
    var showLearnedDialog by remember { mutableStateOf(false) }
    var dismissedListenerBanner by remember { mutableStateOf(false) }

    LaunchedEffect(messages.size, messages.lastOrNull()?.text?.length) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    if (folderEntries != null) {
        FolderEntriesDialog(
            entries = folderEntries,
            onSelectEntry = onSelectFolderFile,
            onDismiss = onDismissFolderDialog
        )
    }

    if (showLearnedDialog) {
        LearnedCommandsDialog(
            commands = learnedCommands,
            onAddCommand = onTeachCustomCommand,
            onRunCommand = { trigger ->
                showLearnedDialog = false
                onQuickCommand(trigger)
            },
            onDeleteCommand = onDeleteLearnedCommand,
            onDismiss = { showLearnedDialog = false }
        )
    }

    if (pendingCreateFileName != null) {
        CreateTextFileDialog(
            initialFileName = pendingCreateFileName,
            onSave = onCreateCustomTextFile,
            onDismiss = onDismissCreateFileDialog
        )
    }

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
            val isCompactHeight = maxHeight < 640.dp
            val orbSize = if (isCompactHeight) 86.dp else 116.dp

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 760.dp)
                    .padding(horizontal = 16.dp)
            ) {
                // Floating Apple Liquid Glass Top Header
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = ElizaGlassFill,
                    border = liquidGlassBorder(),
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp, bottom = 6.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = ElizaGlassFillElevated,
                                border = liquidGlassBorder(),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(CircleShape)
                                    .clickable(onClick = onCollapseOverlay)
                                    .testTag("collapse_overlay_button")
                            ) {
                                Box(
                                    modifier = Modifier.size(40.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.CloseFullscreen,
                                        contentDescription = stringResource(R.string.cd_collapse_overlay),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.brand_title),
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    val badgeColor = if (isOnline) {
                                        MaterialTheme.colorScheme.tertiary
                                    } else {
                                        MaterialTheme.colorScheme.secondary
                                    }
                                    Surface(
                                        shape = CircleShape,
                                        color = badgeColor.copy(alpha = 0.16f),
                                        border = liquidGlassBorder(accentColor = badgeColor, width = 0.8.dp),
                                        modifier = Modifier.testTag("connectivity_badge")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (isOnline) Icons.Filled.Wifi else Icons.Filled.WifiOff,
                                                contentDescription = null,
                                                tint = badgeColor,
                                                modifier = Modifier.size(11.dp)
                                            )
                                            Text(
                                                text = if (isOnline) {
                                                    stringResource(R.string.status_online)
                                                } else {
                                                    stringResource(R.string.status_offline)
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = badgeColor
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = stringResource(R.string.brand_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            LiquidGlassPill(
                                label = if (preferences.aiAssistantEnabled) {
                                    stringResource(R.string.mode_ai_on)
                                } else {
                                    stringResource(R.string.mode_ai_off)
                                },
                                selected = preferences.aiAssistantEnabled,
                                icon = if (preferences.aiAssistantEnabled) {
                                    Icons.Filled.AutoAwesome
                                } else {
                                    Icons.Outlined.Terminal
                                },
                                accentColor = MaterialTheme.colorScheme.primary,
                                onClick = onToggleAiMode,
                                modifier = Modifier.testTag("toggle_ai_mode_chip")
                            )

                            Surface(
                                shape = CircleShape,
                                color = if (preferences.autoSpeakEnabled || isSpeaking) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                } else {
                                    ElizaGlassFillElevated
                                },
                                border = liquidGlassBorder(
                                    accentColor = if (preferences.autoSpeakEnabled || isSpeaking) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        null
                                    }
                                ),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(CircleShape)
                                    .clickable {
                                        if (isSpeaking) onStopSpeaking() else onToggleAutoSpeak()
                                    }
                                    .testTag("toggle_tts_button")
                            ) {
                                Box(
                                    modifier = Modifier.size(40.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = when {
                                            isSpeaking -> Icons.Filled.Stop
                                            preferences.autoSpeakEnabled -> Icons.AutoMirrored.Filled.VolumeUp
                                            else -> Icons.AutoMirrored.Filled.VolumeOff
                                        },
                                        contentDescription = if (isSpeaking) {
                                            stringResource(R.string.cd_stop_voice)
                                        } else {
                                            stringResource(R.string.cd_tts_toggle)
                                        },
                                        tint = if (preferences.autoSpeakEnabled || isSpeaking) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Spatial Orb Hero + Dynamic Island Live Status Pill
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    ElizaOrb(
                        isListening = isListening,
                        isThinking = isThinking,
                        isSpeaking = isSpeaking,
                        rmsLevel = rmsLevel,
                        orbSize = orbSize,
                        onClick = onOrbClick
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    val statusText = when {
                        isListening && partialTranscript.isNotBlank() -> "“$partialTranscript”"
                        isListening -> stringResource(R.string.status_listening)
                        isThinking -> stringResource(R.string.status_thinking)
                        isSpeaking -> stringResource(R.string.status_speaking)
                        else -> stringResource(R.string.status_ready)
                    }
                    val statusAccent by animateColorAsState(
                        targetValue = when {
                            isListening -> MaterialTheme.colorScheme.primary
                            isThinking -> MaterialTheme.colorScheme.secondary
                            isSpeaking -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                        label = "status_accent"
                    )

                    Surface(
                        shape = CircleShape,
                        color = ElizaGlassFillElevated,
                        border = liquidGlassBorder(
                            accentColor = if (isListening || isThinking || isSpeaking) statusAccent else null
                        ),
                        shadowElevation = 4.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(statusAccent)
                            )
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isListening || isThinking || isSpeaking) {
                                    statusAccent
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Expressive Liquid Glass Capability Pills
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        item(key = "bg_chip") {
                            LiquidGlassPill(
                                label = if (isBackgroundListening) {
                                    stringResource(R.string.bg_service_on)
                                } else {
                                    stringResource(R.string.bg_service_off)
                                },
                                selected = isBackgroundListening,
                                icon = Icons.Filled.Hearing,
                                accentColor = MaterialTheme.colorScheme.tertiary,
                                onClick = onToggleBackgroundListening,
                                modifier = Modifier.testTag("toggle_background_chip")
                            )
                        }

                        item(key = "learned_chip") {
                            LiquidGlassPill(
                                label = stringResource(R.string.learned_chip_label, learnedCommands.size),
                                selected = false,
                                icon = Icons.Filled.Bookmark,
                                accentColor = MaterialTheme.colorScheme.primary,
                                onClick = { showLearnedDialog = true },
                                modifier = Modifier.testTag("learned_commands_button")
                            )
                        }

                        item(key = "orchestrator_chip") {
                            LiquidGlassPill(
                                label = if (activeAiProvidersCount > 0) {
                                    "Orquestrador ($activeAiProvidersCount)"
                                } else {
                                    "Orquestrador"
                                },
                                selected = activeAiProvidersCount > 0,
                                icon = Icons.Filled.Groups,
                                accentColor = MaterialTheme.colorScheme.secondary,
                                onClick = onOpenOrchestrator,
                                modifier = Modifier.testTag("orchestrator_button")
                            )
                        }

                        item(key = "browser_chip") {
                            LiquidGlassPill(
                                label = stringResource(R.string.browser_chip_label),
                                selected = false,
                                icon = Icons.Filled.Language,
                                accentColor = MaterialTheme.colorScheme.primary,
                                onClick = onOpenBrowser,
                                modifier = Modifier.testTag("mini_browser_chip")
                            )
                        }

                        if (activeNavigationRoute != null) {
                            item(key = "nav_guide_chip") {
                                LiquidGlassPill(
                                    label = stringResource(R.string.nav_guide_chip_label),
                                    selected = true,
                                    icon = Icons.Filled.Navigation,
                                    accentColor = MaterialTheme.colorScheme.tertiary,
                                    onClick = onOpenNavigationGuide,
                                    modifier = Modifier.testTag("nav_guide_chip")
                                )
                            }
                        }

                        item(key = "projects_chip") {
                            LiquidGlassPill(
                                label = if (projectsCount > 0) {
                                    "${stringResource(R.string.projects_chip_label)} ($projectsCount)"
                                } else {
                                    stringResource(R.string.projects_chip_label)
                                },
                                selected = projectsCount > 0,
                                icon = Icons.Filled.Code,
                                accentColor = MaterialTheme.colorScheme.primary,
                                onClick = onOpenProjectStudio,
                                modifier = Modifier.testTag("projects_chip")
                            )
                        }

                        item(key = "voice_profiles_chip") {
                            LiquidGlassPill(
                                label = if (voiceSpeakerLockActive && !ownerVoiceName.isNullOrBlank()) {
                                    stringResource(R.string.voice_profiles_locked_chip, ownerVoiceName)
                                } else if (voiceProfilesCount > 0) {
                                    "${stringResource(R.string.voice_profiles_chip)} ($voiceProfilesCount)"
                                } else {
                                    stringResource(R.string.voice_profiles_chip)
                                },
                                selected = voiceSpeakerLockActive && voiceProfilesCount > 0,
                                icon = Icons.Filled.RecordVoiceOver,
                                accentColor = MaterialTheme.colorScheme.tertiary,
                                onClick = onOpenVoiceProfiles,
                                modifier = Modifier.testTag("voice_profiles_chip")
                            )
                        }

                        item(key = "capabilities_chip") {
                            LiquidGlassPill(
                                label = stringResource(R.string.capabilities_chip_label),
                                selected = false,
                                icon = Icons.Filled.AutoAwesome,
                                accentColor = MaterialTheme.colorScheme.primary,
                                onClick = onOpenCapabilities,
                                modifier = Modifier.testTag("capabilities_chip")
                            )
                        }

                        item(key = "control_center_chip") {
                            LiquidGlassPill(
                                label = if (preferences.localPrivacyMode) {
                                    stringResource(R.string.control_center_local_chip)
                                } else {
                                    stringResource(R.string.control_center_chip)
                                },
                                selected = preferences.localPrivacyMode,
                                icon = if (preferences.localPrivacyMode) Icons.Filled.Lock else Icons.Filled.Shield,
                                accentColor = MaterialTheme.colorScheme.secondary,
                                onClick = onOpenControlCenter,
                                modifier = Modifier.testTag("control_center_button")
                            )
                        }

                        item(key = "assistant_chip") {
                            LiquidGlassPill(
                                label = stringResource(R.string.action_system_assistant),
                                selected = false,
                                icon = Icons.Filled.RecordVoiceOver,
                                accentColor = MaterialTheme.colorScheme.primary,
                                onClick = onOpenAssistantSettings,
                                modifier = Modifier.testTag("system_assistant_button")
                            )
                        }
                    }
                }

                // Active step-by-step GPS guidance compact banner
                AnimatedVisibility(
                    visible = activeNavigationRoute != null,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    activeNavigationRoute?.let { route ->
                        LiquidGlassSurface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                                .testTag("active_nav_banner"),
                            shape = MaterialTheme.shapes.medium,
                            elevated = true,
                            accentBorder = MaterialTheme.colorScheme.tertiary,
                            tintColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Navigation,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable(onClick = onOpenNavigationGuide)
                                ) {
                                    Text(
                                        text = "${route.destinationName} (${route.totalDurationText})",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = route.currentStep?.instructionPt ?: "Toque para ver os passos",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = onSpeakNavigationStep,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("nav_banner_speak_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                        contentDescription = stringResource(R.string.nav_speak_step),
                                        tint = MaterialTheme.colorScheme.tertiary
                                    )
                                }
                                TextButton(
                                    onClick = onNextNavigationStep,
                                    modifier = Modifier.testTag("nav_banner_next_button")
                                ) {
                                    Text("Próximo")
                                }
                            }
                        }
                    }
                }

                // Sensitive action authentication banner
                AnimatedVisibility(
                    visible = pendingSensitiveAuth != null,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    pendingSensitiveAuth?.let { pending ->
                        LiquidGlassSurface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                                .testTag("sensitive_auth_banner"),
                            shape = MaterialTheme.shapes.medium,
                            elevated = true,
                            accentBorder = MaterialTheme.colorScheme.primary,
                            tintColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "${stringResource(R.string.sensitive_banner_title)} · ${pending.actionLabel}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = stringResource(R.string.sensitive_voice_confirm_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (preferences.biometricAuthEnabled) {
                                        Button(
                                            onClick = onTriggerBiometricAuth,
                                            shape = CircleShape,
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("sensitive_biometric_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Fingerprint,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(stringResource(R.string.sensitive_biometric_btn))
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = onCancelSensitiveAuth,
                                        shape = CircleShape,
                                        modifier = Modifier.testTag("sensitive_cancel_button")
                                    ) {
                                        Text(stringResource(R.string.action_cancel))
                                    }
                                }
                            }
                        }
                    }
                }

                // Interactive Incoming Call or Message Notification Banner
                AnimatedVisibility(
                    visible = pendingNotificationPrompt != null,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    pendingNotificationPrompt?.let { notifItem ->
                        val accent = if (notifItem.isCall) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                        LiquidGlassSurface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                                .testTag("notification_prompt_banner"),
                            shape = MaterialTheme.shapes.medium,
                            elevated = true,
                            accentBorder = accent,
                            tintColor = accent.copy(alpha = 0.14f)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = if (notifItem.isCall) Icons.Filled.Call else Icons.Filled.MarkChatUnread,
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (notifItem.isCall) {
                                                "Ligação recebida · ${notifItem.sender} (${notifItem.appName})"
                                            } else {
                                                "Mensagem de ${notifItem.sender} · ${notifItem.appName}"
                                            },
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (notifItem.isCall) {
                                                "Deseja atender ou recusar a ligação?"
                                            } else {
                                                "Quer ouvir o conteúdo da mensagem?"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (notifItem.isCall) {
                                        Button(
                                            onClick = onAnswerIncomingCall,
                                            shape = CircleShape,
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = MaterialTheme.colorScheme.tertiary,
                                                contentColor = MaterialTheme.colorScheme.onTertiary
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("notif_answer_call_button")
                                        ) {
                                            Icon(Icons.Filled.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(stringResource(R.string.notif_banner_answer_btn))
                                        }
                                        OutlinedButton(
                                            onClick = onDeclineIncomingCall,
                                            shape = CircleShape,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                                            colors = ButtonDefaults.outlinedButtonColors(
                                                contentColor = MaterialTheme.colorScheme.error
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("notif_decline_call_button")
                                        ) {
                                            Icon(Icons.Filled.CallEnd, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(stringResource(R.string.notif_banner_decline_btn))
                                        }
                                    } else {
                                        Button(
                                            onClick = onReadPendingNotification,
                                            shape = CircleShape,
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("notif_read_button")
                                        ) {
                                            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(stringResource(R.string.notif_banner_read_btn))
                                        }
                                        OutlinedButton(
                                            onClick = onDismissPendingNotification,
                                            shape = CircleShape,
                                            modifier = Modifier.testTag("notif_dismiss_button")
                                        ) {
                                            Text(stringResource(R.string.notif_banner_dismiss_btn))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Prompt user to enable Android Notification Listener access if reading notifications is active
                AnimatedVisibility(
                    visible = preferences.readNotificationsAloudEnabled &&
                        !hasNotificationListenerAccess &&
                        !dismissedListenerBanner,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    LiquidGlassSurface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .testTag("notif_listener_missing_banner"),
                        shape = MaterialTheme.shapes.medium,
                        elevated = true,
                        accentBorder = MaterialTheme.colorScheme.secondary,
                        tintColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.78f)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.NotificationsActive,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.notif_listener_banner_text),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = onRequestNotificationListenerAccess,
                                modifier = Modifier.testTag("grant_notif_listener_button")
                            ) {
                                Text(
                                    text = stringResource(R.string.notif_listener_banner_btn),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(
                                onClick = { dismissedListenerBanner = true },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.notif_banner_dismiss_btn),
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                // Microphone permission banner if not granted
                AnimatedVisibility(
                    visible = !hasMicPermission,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    LiquidGlassSurface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        shape = MaterialTheme.shapes.medium,
                        elevated = true,
                        accentBorder = MaterialTheme.colorScheme.secondary,
                        tintColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.80f)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.mic_permission_needed),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = onRequestMicPermission,
                                modifier = Modifier.testTag("grant_mic_button")
                            ) {
                                Text(
                                    text = stringResource(R.string.action_grant_mic),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                // Transparent AI error banner
                if (aiState is AiRequestState.Error) {
                    LiquidGlassSurface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .testTag("ai_error_banner"),
                        shape = MaterialTheme.shapes.medium,
                        elevated = true,
                        accentBorder = MaterialTheme.colorScheme.error,
                        tintColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = aiState.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = onDismissError,
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = stringResource(R.string.action_cancel),
                                        tint = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = onRetryAi,
                                shape = CircleShape,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                                ),
                                modifier = Modifier.testTag("retry_ai_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(text = stringResource(R.string.action_retry))
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Conversation feed
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("chat_feed"),
                    contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(items = messages, key = { it.id }) { item ->
                        ChatBubble(
                            item = item,
                            isSpeaking = isSpeaking,
                            onSpeakMessage = onSpeakMessage,
                            onStopSpeaking = onStopSpeaking,
                            onOpenUrl = onOpenUrl,
                            onOpenHardwareReport = onOpenHardwareReport
                        )
                    }

                    if (messages.size <= 1) {
                        item(key = "empty_hint") {
                            Surface(
                                shape = MaterialTheme.shapes.large,
                                color = ElizaGlassFill.copy(alpha = 0.55f),
                                border = liquidGlassBorder(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.empty_chat_hint),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        }
                    }
                }

                // Quick command glass pills
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(QuickCommands) { command ->
                        Surface(
                            shape = CircleShape,
                            color = ElizaGlassFill,
                            border = liquidGlassBorder(),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(CircleShape)
                                .clickable { onQuickCommand(command) }
                                .testTag("quick_chip_${command.hashCode()}")
                        ) {
                            Text(
                                text = command,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                // Attached file preview capsule
                AnimatedVisibility(visible = attachedFile != null) {
                    attachedFile?.let { file ->
                        LiquidGlassSurface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp)
                                .testTag("attached_file_banner"),
                            shape = RoundedCornerShape(18.dp),
                            elevated = true,
                            accentBorder = MaterialTheme.colorScheme.primary
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = when (file.payload) {
                                        is FilePayload.ImageBitmap -> Icons.Filled.Image
                                        is FilePayload.VideoDocument -> Icons.Filled.Videocam
                                        else -> Icons.Filled.Description
                                    },
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = file.displayName,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val subtitleText = when (val payload = file.payload) {
                                        is FilePayload.VideoDocument ->
                                            "Vídeo (${payload.durationLabel}) · ${file.formattedSize}"
                                        else -> "${file.mimeType} · ${file.formattedSize}"
                                    }
                                    if (file.formattedSize.isNotBlank()) {
                                        Text(
                                            text = subtitleText,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = onClearAttachment,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("remove_attachment_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = stringResource(R.string.cd_remove_attachment),
                                        tint = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }

                // Bottom unified Liquid Glass Input & Voice Capsule
                val micScale by animateFloatAsState(
                    targetValue = if (isListening) 1.07f else 1f,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "mic_btn_scale"
                )
                Surface(
                    shape = RoundedCornerShape(30.dp),
                    color = ElizaGlassFillElevated.copy(alpha = 0.90f),
                    border = liquidGlassBorder(
                        accentColor = if (isListening) MaterialTheme.colorScheme.error else null
                    ),
                    shadowElevation = 10.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp, top = 2.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilledIconButton(
                            onClick = onOrbClick,
                            modifier = Modifier
                                .size(48.dp)
                                .scale(micScale)
                                .testTag("mic_action_button"),
                            shape = CircleShape,
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = if (isListening) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                                contentColor = if (isListening) {
                                    MaterialTheme.colorScheme.onError
                                } else {
                                    MaterialTheme.colorScheme.onPrimary
                                }
                            )
                        ) {
                            Icon(
                                imageVector = if (isListening) Icons.Filled.Stop else Icons.Filled.Mic,
                                contentDescription = if (isListening) {
                                    stringResource(R.string.cd_mic_stop)
                                } else {
                                    stringResource(R.string.cd_mic_start)
                                }
                            )
                        }

                        Box {
                            IconButton(
                                onClick = { showAttachMenu = true },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("attach_file_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AttachFile,
                                    contentDescription = stringResource(R.string.cd_attach_file),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }

                            DropdownMenu(
                                expanded = showAttachMenu,
                                onDismissRequest = { showAttachMenu = false },
                                shape = MaterialTheme.shapes.medium,
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.file_menu_camera_vision)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Filled.PhotoCamera,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.tertiary
                                        )
                                    },
                                    onClick = {
                                        showAttachMenu = false
                                        onOpenCameraVision()
                                    },
                                    modifier = Modifier.testTag("menu_camera_vision")
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.file_menu_document)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Filled.Description,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    onClick = {
                                        showAttachMenu = false
                                        onPickDocument()
                                    },
                                    modifier = Modifier.testTag("menu_pick_document")
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.file_menu_image_or_screen)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Filled.Image,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    onClick = {
                                        showAttachMenu = false
                                        onPickImage()
                                    },
                                    modifier = Modifier.testTag("menu_pick_image")
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.file_menu_video)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Filled.Videocam,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    onClick = {
                                        showAttachMenu = false
                                        onPickVideo()
                                    },
                                    modifier = Modifier.testTag("menu_pick_video")
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.file_menu_folder)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Filled.FolderOpen,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary
                                        )
                                    },
                                    onClick = {
                                        showAttachMenu = false
                                        onPickFolder()
                                    },
                                    modifier = Modifier.testTag("menu_pick_folder")
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.file_menu_create_text)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.NoteAdd,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    },
                                    onClick = {
                                        showAttachMenu = false
                                        onOpenCreateFileDialog()
                                    },
                                    modifier = Modifier.testTag("menu_create_text_file")
                                )
                            }
                        }

                        val canSend = (inputText.isNotBlank() || attachedFile != null) && !isThinking
                        OutlinedTextField(
                            value = inputText,
                            onValueChange = onInputChanged,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("message_input_field"),
                            placeholder = {
                                Text(
                                    text = stringResource(R.string.input_placeholder),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            singleLine = true,
                            shape = CircleShape,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { onSendText() }),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color.Transparent,
                                unfocusedBorderColor = Color.Transparent,
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent
                            ),
                            trailingIcon = {
                                FilledIconButton(
                                    onClick = onSendText,
                                    enabled = canSend,
                                    shape = CircleShape,
                                    colors = IconButtonDefaults.filledIconButtonColors(
                                        containerColor = if (canSend) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                        } else {
                                            Color.Transparent
                                        },
                                        contentColor = if (canSend) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                        }
                                    ),
                                    modifier = Modifier
                                        .size(40.dp)
                                        .testTag("send_message_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Send,
                                        contentDescription = stringResource(R.string.cd_send_message),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }
    }

@Composable
internal fun FolderEntriesDialog(
    entries: List<DeviceFolderEntry>,
    onSelectEntry: (DeviceFolderEntry) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.large,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Text(
                text = stringResource(R.string.folder_dialog_title),
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            if (entries.isEmpty()) {
                Text(
                    text = stringResource(R.string.folder_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.folder_tap_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(entries, key = { it.uri.toString() }) { entry ->
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = ElizaGlassFill,
                                border = liquidGlassBorder(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !entry.isDirectory) {
                                        onSelectEntry(entry)
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = when {
                                            entry.isDirectory -> Icons.Filled.Folder
                                            entry.mimeType.startsWith("image/") -> Icons.Filled.Image
                                            else -> Icons.Filled.Description
                                        },
                                        contentDescription = null,
                                        tint = if (entry.isDirectory) {
                                            MaterialTheme.colorScheme.secondary
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        },
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = entry.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
internal fun LearnedCommandsDialog(
    commands: List<LearnedCommandEntity>,
    onAddCommand: (String, String) -> Unit,
    onRunCommand: (String) -> Unit,
    onDeleteCommand: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    var triggerInput by remember { mutableStateOf("") }
    var targetInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.large,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Text(
                text = stringResource(R.string.learned_dialog_title),
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = triggerInput,
                    onValueChange = { triggerInput = it },
                    label = { Text(stringResource(R.string.learned_trigger_label)) },
                    singleLine = true,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("learned_trigger_input")
                )
                OutlinedTextField(
                    value = targetInput,
                    onValueChange = { targetInput = it },
                    label = { Text(stringResource(R.string.learned_target_label)) },
                    singleLine = true,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("learned_target_input")
                )
                Button(
                    onClick = {
                        onAddCommand(triggerInput, targetInput)
                        triggerInput = ""
                        targetInput = ""
                    },
                    enabled = triggerInput.isNotBlank() && targetInput.isNotBlank(),
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("learned_save_button")
                ) {
                    Text(stringResource(R.string.learned_add_button))
                }

                if (commands.isEmpty()) {
                    Text(
                        text = stringResource(R.string.learned_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 240.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(commands, key = { it.id }) { cmd ->
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = ElizaGlassFill,
                                border = liquidGlassBorder(),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "“${cmd.triggerPhrase}”",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = cmd.targetCommand,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(
                                        onClick = { onRunCommand(cmd.triggerPhrase) },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.PlayArrow,
                                            contentDescription = cmd.triggerPhrase,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    IconButton(
                                        onClick = { onDeleteCommand(cmd.id) },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Delete,
                                            contentDescription = stringResource(R.string.cd_delete_learned),
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.learned_close_button))
            }
        }
    )
}

@Composable
internal fun CreateTextFileDialog(
    initialFileName: String,
    onSave: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var fileName by remember(initialFileName) { mutableStateOf(initialFileName) }
    var fileContent by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.large,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Text(
                text = stringResource(R.string.create_file_dialog_title),
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = fileName,
                    onValueChange = { fileName = it },
                    label = { Text(stringResource(R.string.create_file_name_label)) },
                    singleLine = true,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_file_name_input")
                )
                OutlinedTextField(
                    value = fileContent,
                    onValueChange = { fileContent = it },
                    label = { Text(stringResource(R.string.create_file_content_label)) },
                    minLines = 4,
                    maxLines = 8,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_file_content_input")
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(fileName, fileContent) },
                enabled = fileName.isNotBlank() && fileContent.isNotBlank(),
                shape = CircleShape,
                modifier = Modifier.testTag("create_file_save_button")
            ) {
                Text(stringResource(R.string.create_file_save_button))
            }
        }
    )
}

@Composable
private fun ChatBubble(
    item: ChatMessageItem,
    isSpeaking: Boolean,
    onSpeakMessage: (String) -> Unit,
    onStopSpeaking: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenHardwareReport: (String) -> Unit
) {
    val isUser = item.isUser
    val bubbleShape = RoundedCornerShape(
        topStart = 24.dp,
        topEnd = 24.dp,
        bottomStart = if (isUser) 24.dp else 8.dp,
        bottomEnd = if (isUser) 8.dp else 24.dp
    )
    val accentColor = when {
        isUser -> MaterialTheme.colorScheme.primary
        item.source == InteractionSource.AI -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.primary
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 520.dp),
            shape = bubbleShape,
            color = if (isUser) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
            } else {
                ElizaGlassFillElevated
            },
            border = liquidGlassBorder(
                accentColor = if (isUser) MaterialTheme.colorScheme.primary else null
            ),
            shadowElevation = if (isUser) 4.dp else 2.dp
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = accentColor.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = when {
                                isUser -> stringResource(R.string.badge_user)
                                item.source == InteractionSource.AI ->
                                    item.providerLabel?.takeIf { it.isNotBlank() }
                                        ?: stringResource(R.string.badge_ai)
                                else -> stringResource(R.string.badge_command)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = accentColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }

                    if (!isUser && !item.isStreaming && item.text.isNotBlank()) {
                        IconButton(
                            onClick = {
                                if (isSpeaking) onStopSpeaking() else onSpeakMessage(item.text)
                            },
                            modifier = Modifier
                                .size(32.dp)
                                .testTag("replay_tts_${item.id}")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = stringResource(R.string.cd_replay_voice),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }

                if (item.attachmentName != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ElizaGlassFill,
                        border = liquidGlassBorder()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AttachFile,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = item.attachmentName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (item.isStreaming && item.text.isBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = stringResource(R.string.status_thinking),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    Text(
                        text = if (item.isStreaming) "${item.text} ▍" else item.text,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                if (item.hardwareReportId != null && !item.isStreaming) {
                    Button(
                        onClick = { onOpenHardwareReport(item.hardwareReportId) },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("open_hardware_report_${item.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Memory,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.hardware_report_open_btn),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }

                if (item.actionUrl != null) {
                    Button(
                        onClick = { onOpenUrl(item.actionUrl) },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
                        modifier = Modifier.testTag("open_action_${item.id}")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = item.actionLabel ?: stringResource(R.string.action_open_link),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }
    }
}
