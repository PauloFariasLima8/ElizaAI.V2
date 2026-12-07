package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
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
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import com.example.ui.AiRequestState
import com.example.ui.ChatMessageItem
import com.example.ui.PendingSensitiveAuth
import com.example.ui.components.ElizaOrb

private val QuickCommands = listOf(
    "Clima hoje",
    "Criar arquivo de texto",
    "Status do sistema",
    "Abrir Câmera",
    "Abrir Configurações",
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
    onRetryAi: () -> Unit,
    onDismissError: () -> Unit,
    onCollapseOverlay: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val isThinking = aiState is AiRequestState.Loading || aiState is AiRequestState.Streaming
    var showAttachMenu by remember { mutableStateOf(false) }
    var showLearnedDialog by remember { mutableStateOf(false) }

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
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        val isCompactHeight = maxHeight < 640.dp
        val orbSize = if (isCompactHeight) 96.dp else 132.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .padding(horizontal = 16.dp)
        ) {
            // Top branding and mode toggles
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = onCollapseOverlay,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("collapse_overlay_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CloseFullscreen,
                            contentDescription = stringResource(R.string.cd_collapse_overlay),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                        Text(
                            text = stringResource(R.string.brand_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (isOnline) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            },
                            border = BorderStroke(
                                1.dp,
                                if (isOnline) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                                } else {
                                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)
                                }
                            ),
                            modifier = Modifier.testTag("connectivity_badge")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = if (isOnline) {
                                        Icons.Filled.Wifi
                                    } else {
                                        Icons.Filled.WifiOff
                                    },
                                    contentDescription = null,
                                    tint = if (isOnline) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.secondary
                                    },
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = if (isOnline) {
                                        stringResource(R.string.status_online)
                                    } else {
                                        stringResource(R.string.status_offline)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isOnline) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.secondary
                                    }
                                )
                            }
                        }
                    }
                    Text(
                        text = stringResource(R.string.brand_subtitle),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = preferences.aiAssistantEnabled,
                        onClick = onToggleAiMode,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("toggle_ai_mode_chip"),
                        label = {
                            Text(
                                text = if (preferences.aiAssistantEnabled) {
                                    stringResource(R.string.mode_ai_on)
                                } else {
                                    stringResource(R.string.mode_ai_off)
                                },
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = if (preferences.aiAssistantEnabled) {
                                    Icons.Filled.AutoAwesome
                                } else {
                                    Icons.Outlined.Terminal
                                },
                                contentDescription = stringResource(R.string.cd_ai_toggle),
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.primary,
                            selectedLeadingIconColor = MaterialTheme.colorScheme.primary
                        )
                    )

                    IconButton(
                        onClick = {
                            if (isSpeaking) onStopSpeaking() else onToggleAutoSpeak()
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("toggle_tts_button")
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
                            }
                        )
                    }
                }
            }

            // Animated giphy visual + live status banner
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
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

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isListening || isSpeaking) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item(key = "bg_chip") {
                        FilterChip(
                            selected = isBackgroundListening,
                            onClick = onToggleBackgroundListening,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("toggle_background_chip"),
                            label = {
                                Text(
                                    text = if (isBackgroundListening) {
                                        stringResource(R.string.bg_service_on)
                                    } else {
                                        stringResource(R.string.bg_service_off)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Hearing,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.primary,
                                selectedLeadingIconColor = MaterialTheme.colorScheme.primary
                            )
                        )
                    }

                    item(key = "learned_chip") {
                        AssistChip(
                            onClick = { showLearnedDialog = true },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("learned_commands_button"),
                            label = {
                                Text(
                                    text = stringResource(R.string.learned_chip_label, learnedCommands.size),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Bookmark,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                labelColor = MaterialTheme.colorScheme.onSurface
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        )
                    }

                    item(key = "control_center_chip") {
                        FilterChip(
                            selected = preferences.localPrivacyMode,
                            onClick = onOpenControlCenter,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("control_center_button"),
                            label = {
                                Text(
                                    text = if (preferences.localPrivacyMode) {
                                        stringResource(R.string.control_center_local_chip)
                                    } else {
                                        stringResource(R.string.control_center_chip)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (preferences.localPrivacyMode) {
                                        Icons.Filled.Lock
                                    } else {
                                        Icons.Filled.Shield
                                    },
                                    contentDescription = stringResource(R.string.cd_open_control_center),
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.primary,
                                selectedLeadingIconColor = MaterialTheme.colorScheme.primary
                            )
                        )
                    }

                    item(key = "assistant_chip") {
                        AssistChip(
                            onClick = onOpenAssistantSettings,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("system_assistant_button"),
                            label = {
                                Text(
                                    text = stringResource(R.string.action_system_assistant),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.RecordVoiceOver,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                labelColor = MaterialTheme.colorScheme.onSurface
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        )
                    }
                }
            }

            // Sensitive action authentication banner
            AnimatedVisibility(
                visible = pendingSensitiveAuth != null,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                pendingSensitiveAuth?.let { pending ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .testTag("sensitive_auth_banner"),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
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
                                    modifier = Modifier.testTag("sensitive_cancel_button")
                                ) {
                                    Text(stringResource(R.string.action_cancel))
                                }
                            }
                        }
                    }
                }
            }

            // Microphone permission banner if not granted
            AnimatedVisibility(
                visible = !hasMicPermission,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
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
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .testTag("ai_error_banner"),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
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

            Spacer(modifier = Modifier.height(8.dp))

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
                        onOpenUrl = onOpenUrl
                    )
                }

                if (messages.size <= 1) {
                    item(key = "empty_hint") {
                        Text(
                            text = stringResource(R.string.empty_chat_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp, start = 16.dp, end = 16.dp)
                        )
                    }
                }
            }

            // Quick command chips
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(QuickCommands) { command ->
                    AssistChip(
                        onClick = { onQuickCommand(command) },
                        label = {
                            Text(
                                text = command,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            labelColor = MaterialTheme.colorScheme.onSurface
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.testTag("quick_chip_${command.hashCode()}")
                    )
                }
            }

            // Attached file preview chip
            AnimatedVisibility(visible = attachedFile != null) {
                attachedFile?.let { file ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp)
                            .testTag("attached_file_banner"),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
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

            // Bottom unified voice + file + text bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledIconButton(
                    onClick = onOrbClick,
                    modifier = Modifier
                        .size(52.dp)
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
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    ) {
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
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(26.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { onSendText() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant
                    ),
                    trailingIcon = {
                        IconButton(
                            onClick = onSendText,
                            enabled = canSend,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("send_message_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = stringResource(R.string.cd_send_message),
                                tint = if (canSend) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                )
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
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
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
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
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
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("learned_trigger_input")
                )
                OutlinedTextField(
                    value = targetInput,
                    onValueChange = { targetInput = it },
                    label = { Text(stringResource(R.string.learned_target_label)) },
                    singleLine = true,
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
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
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
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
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
    onOpenUrl: (String) -> Unit
) {
    val isUser = item.isUser
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 520.dp),
            shape = RoundedCornerShape(
                topStart = 20.dp,
                topEnd = 20.dp,
                bottomStart = if (isUser) 20.dp else 6.dp,
                bottomEnd = if (isUser) 6.dp else 20.dp
            ),
            color = if (isUser) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
            border = BorderStroke(
                width = 1.dp,
                color = if (isUser) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                } else {
                    MaterialTheme.colorScheme.outline
                }
            )
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = when {
                            isUser -> stringResource(R.string.badge_user)
                            item.source == InteractionSource.AI -> stringResource(R.string.badge_ai)
                            else -> stringResource(R.string.badge_command)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isUser) {
                            MaterialTheme.colorScheme.primary
                        } else if (item.source == InteractionSource.AI) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    )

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
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                if (item.attachmentName != null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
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

                if (item.actionUrl != null) {
                    Button(
                        onClick = { onOpenUrl(item.actionUrl) },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("open_action_${item.id}")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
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
