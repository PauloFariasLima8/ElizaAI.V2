package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.service.BackgroundWakeStatus
import com.example.service.CapturedNotificationItem
import com.example.ui.AiRequestState
import com.example.ui.ChatMessageItem
import com.example.ui.components.ElizaOrb
import com.example.ui.components.liquidGlassBorder
import com.example.ui.theme.ElizaGlassFillElevated

@Composable
fun OverlayAssistantScreen(
    messages: List<ChatMessageItem>,
    aiState: AiRequestState,
    isListening: Boolean,
    isSpeaking: Boolean,
    partialTranscript: String,
    rmsLevel: Float,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit,
    onExpandFullApp: () -> Unit,
    onOrbClick: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onRetryAi: () -> Unit,
    backgroundWakeStatus: BackgroundWakeStatus = BackgroundWakeStatus.STOPPED,
    backgroundStatusText: String? = null,
    pendingNotificationPrompt: CapturedNotificationItem? = null,
    onReadPendingNotification: () -> Unit = {},
    onAnswerIncomingCall: () -> Unit = {},
    onDeclineIncomingCall: () -> Unit = {},
    onDismissPendingNotification: () -> Unit = {},
    onOpenCameraVision: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val effectiveListening = isListening || backgroundWakeStatus == BackgroundWakeStatus.AWAITING_COMMAND
    val effectiveSpeaking = isSpeaking || backgroundWakeStatus == BackgroundWakeStatus.SPEAKING
    val effectiveThinking = aiState is AiRequestState.Loading ||
        aiState is AiRequestState.Streaming ||
        backgroundWakeStatus == BackgroundWakeStatus.EXECUTING
    val latestReply = messages.lastOrNull { !it.isUser && it.id != "welcome" }

    val capsuleAccent by animateColorAsState(
        targetValue = when {
            aiState is AiRequestState.Error -> MaterialTheme.colorScheme.error
            effectiveListening -> MaterialTheme.colorScheme.primary
            effectiveThinking -> MaterialTheme.colorScheme.secondary
            effectiveSpeaking -> MaterialTheme.colorScheme.tertiary
            else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
        },
        animationSpec = spring(),
        label = "overlay_accent"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        // Top-left Liquid Glass capsule button to expand into the full app
        Surface(
            shape = CircleShape,
            color = ElizaGlassFillElevated.copy(alpha = 0.84f),
            border = liquidGlassBorder(accentColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)),
            shadowElevation = 10.dp,
            modifier = Modifier
                .align(Alignment.TopStart)
                .minimumInteractiveComponentSize()
                .clip(CircleShape)
                .clickable(onClick = onExpandFullApp)
                .testTag("expand_full_app_button")
        ) {
            Row(
                modifier = Modifier.padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.94f),
                    modifier = Modifier.size(34.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_eliza_logo),
                        contentDescription = stringResource(R.string.cd_expand_full_app),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(4.dp)
                    )
                }
                Text(
                    text = stringResource(R.string.brand_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Icon(
                    imageVector = Icons.Filled.OpenInFull,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        // Top-right quick camera scanner pill to identify/analyze objects
        Surface(
            shape = CircleShape,
            color = ElizaGlassFillElevated.copy(alpha = 0.84f),
            border = liquidGlassBorder(accentColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f)),
            shadowElevation = 10.dp,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .minimumInteractiveComponentSize()
                .clip(CircleShape)
                .clickable(onClick = onOpenCameraVision)
                .testTag("overlay_camera_vision_button")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.PhotoCamera,
                    contentDescription = stringResource(R.string.file_menu_camera_vision),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Visão",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        // Translucent spatial stage: Liquid Glass orb + Dynamic Island phrase badge
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .padding(bottom = 44.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            ElizaOrb(
                isListening = effectiveListening,
                isThinking = effectiveThinking,
                isSpeaking = effectiveSpeaking,
                rmsLevel = rmsLevel,
                orbSize = 220.dp,
                featherEdges = true,
                onClick = onOrbClick
            )

            Spacer(modifier = Modifier.height(14.dp))

            val isBackgroundActiveWake = backgroundWakeStatus == BackgroundWakeStatus.AWAITING_COMMAND ||
                backgroundWakeStatus == BackgroundWakeStatus.EXECUTING ||
                backgroundWakeStatus == BackgroundWakeStatus.SPEAKING

            val displayPhrase = when {
                isListening && partialTranscript.isNotBlank() -> "“$partialTranscript”"
                isListening -> stringResource(R.string.status_listening)
                isBackgroundActiveWake && !backgroundStatusText.isNullOrBlank() -> backgroundStatusText
                backgroundWakeStatus == BackgroundWakeStatus.AWAITING_COMMAND -> stringResource(R.string.bg_wake_listening)
                effectiveThinking && latestReply?.text.isNullOrBlank() -> stringResource(R.string.status_thinking)
                aiState is AiRequestState.Error -> aiState.message
                latestReply != null -> if (latestReply.isStreaming) {
                    "${latestReply.text} ▍"
                } else {
                    latestReply.text
                }
                else -> stringResource(R.string.overlay_prompt_idle)
            }

            Surface(
                shape = RoundedCornerShape(26.dp),
                color = ElizaGlassFillElevated.copy(alpha = 0.80f),
                border = liquidGlassBorder(accentColor = capsuleAccent, width = 1.dp),
                shadowElevation = 12.dp,
                modifier = Modifier.testTag("overlay_phrase_badge")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (effectiveListening || effectiveThinking || effectiveSpeaking) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(capsuleAccent)
                            )
                            Text(
                                text = when {
                                    effectiveListening -> stringResource(R.string.status_listening)
                                    effectiveThinking -> stringResource(R.string.status_thinking)
                                    else -> stringResource(R.string.status_speaking)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = capsuleAccent
                            )
                        }
                    } else if (!latestReply?.providerLabel.isNullOrBlank() && aiState !is AiRequestState.Error) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = latestReply?.providerLabel.orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                            )
                        }
                    }

                    Text(
                        text = displayPhrase,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (aiState is AiRequestState.Error) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        textAlign = TextAlign.Center
                    )
                }
            }

            if (pendingNotificationPrompt != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (pendingNotificationPrompt.isCall) {
                        Button(
                            onClick = onAnswerIncomingCall,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.tertiary,
                                contentColor = MaterialTheme.colorScheme.onTertiary
                            ),
                            modifier = Modifier.testTag("overlay_answer_call_button")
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
                                containerColor = ElizaGlassFillElevated.copy(alpha = 0.85f),
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier.testTag("overlay_decline_call_button")
                        ) {
                            Icon(Icons.Filled.CallEnd, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.notif_banner_decline_btn))
                        }
                    } else {
                        Button(
                            onClick = onReadPendingNotification,
                            shape = CircleShape,
                            modifier = Modifier.testTag("overlay_read_notif_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.notif_banner_read_btn))
                        }
                        OutlinedButton(
                            onClick = onDismissPendingNotification,
                            shape = CircleShape,
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = ElizaGlassFillElevated.copy(alpha = 0.85f)
                            ),
                            modifier = Modifier.testTag("overlay_dismiss_notif_button")
                        ) {
                            Text(stringResource(R.string.notif_banner_dismiss_btn))
                        }
                    }
                }
            }

            if (aiState is AiRequestState.Error) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = CircleShape,
                    color = ElizaGlassFillElevated.copy(alpha = 0.86f),
                    border = liquidGlassBorder(accentColor = MaterialTheme.colorScheme.error)
                ) {
                    TextButton(onClick = onRetryAi) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.action_retry))
                    }
                }
            } else if (!hasMicPermission && !isListening && latestReply == null) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = CircleShape,
                    color = ElizaGlassFillElevated.copy(alpha = 0.86f),
                    border = liquidGlassBorder(accentColor = MaterialTheme.colorScheme.primary)
                ) {
                    TextButton(onClick = onRequestMicPermission) {
                        Text(
                            text = stringResource(R.string.action_grant_mic),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            val actionUrl = latestReply?.actionUrl
            if (actionUrl != null && !effectiveListening && !effectiveThinking) {
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = { onOpenUrl(actionUrl) },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 8.dp),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = latestReply.actionLabel ?: stringResource(R.string.action_open_link),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}
