package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.service.BackgroundWakeStatus
import com.example.ui.AiRequestState
import com.example.ui.ChatMessageItem
import com.example.ui.components.ElizaOrb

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
    modifier: Modifier = Modifier
) {
    val effectiveListening = isListening || backgroundWakeStatus == BackgroundWakeStatus.AWAITING_COMMAND
    val effectiveSpeaking = isSpeaking || backgroundWakeStatus == BackgroundWakeStatus.SPEAKING
    val effectiveThinking = aiState is AiRequestState.Loading ||
        aiState is AiRequestState.Streaming ||
        backgroundWakeStatus == BackgroundWakeStatus.EXECUTING
    val latestReply = messages.lastOrNull { !it.isUser && it.id != "welcome" }

    Box(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        // Top-left app icon to open the full app
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.92f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)),
            shadowElevation = 4.dp,
            modifier = Modifier
                .align(Alignment.TopStart)
                .minimumInteractiveComponentSize()
                .clickable(onClick = onExpandFullApp)
                .testTag("expand_full_app_button")
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_eliza_logo),
                contentDescription = stringResource(R.string.cd_expand_full_app),
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .size(44.dp)
                    .padding(6.dp)
            )
        }

        // Only giphy + prompt/reply text; bottom area stays completely open and transparent
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .padding(bottom = 48.dp),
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

            Spacer(modifier = Modifier.height(10.dp))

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
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.background.copy(alpha = 0.56f),
                modifier = Modifier.testTag("overlay_phrase_badge")
            ) {
                Text(
                    text = displayPhrase,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (aiState is AiRequestState.Error) {
                        MaterialTheme.colorScheme.error
                    } else if (effectiveListening || effectiveSpeaking) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onBackground
                    },
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                )
            }

            if (aiState is AiRequestState.Error) {
                Spacer(modifier = Modifier.height(6.dp))
                TextButton(onClick = onRetryAi) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(R.string.action_retry))
                }
            } else if (!hasMicPermission && !isListening && latestReply == null) {
                Spacer(modifier = Modifier.height(6.dp))
                TextButton(onClick = onRequestMicPermission) {
                    Text(
                        text = stringResource(R.string.action_grant_mic),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            val actionUrl = latestReply?.actionUrl
            if (actionUrl != null && !effectiveListening && !effectiveThinking) {
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = { onOpenUrl(actionUrl) },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = latestReply.actionLabel ?: stringResource(R.string.action_open_link),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}
