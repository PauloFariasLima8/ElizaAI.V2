package com.example.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.example.ui.VoiceEnrollmentUiState
import com.example.ui.components.LiquidGlassPill
import com.example.ui.components.liquidGlassBorder
import com.example.ui.theme.ElizaGlassFill
import com.example.ui.theme.ElizaGlassFillElevated

@Composable
internal fun VoiceEnrollmentDialog(
    state: VoiceEnrollmentUiState,
    onChangeRoleIsOwner: (Boolean) -> Unit,
    onChangeGuestAllowed: (Boolean) -> Unit,
    onUpdateNameText: (String) -> Unit,
    onListenNameClick: () -> Unit,
    onRecordAcousticSampleClick: () -> Unit,
    onCancelRecordingClick: () -> Unit,
    onSaveProfileClick: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 520.dp),
            shape = RoundedCornerShape(30.dp),
            color = ElizaGlassFillElevated.copy(alpha = 0.97f),
            border = liquidGlassBorder(accentColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
            shadowElevation = 18.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 640.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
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
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (state.isOwner) Icons.Filled.RecordVoiceOver else Icons.Filled.PersonAdd,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Text(
                            text = if (state.isOwner) {
                                stringResource(R.string.voice_enroll_title_owner)
                            } else {
                                stringResource(R.string.voice_enroll_title_guest)
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("voice_enroll_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.learned_close_button),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Role selection pills: Owner vs Other Person
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LiquidGlassPill(
                        label = "Minha Voz (Proprietário)",
                        selected = state.isOwner,
                        icon = Icons.Filled.Shield,
                        accentColor = MaterialTheme.colorScheme.primary,
                        onClick = { onChangeRoleIsOwner(true) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("voice_role_owner_pill")
                    )
                    LiquidGlassPill(
                        label = "Outra Pessoa",
                        selected = !state.isOwner,
                        icon = Icons.Filled.PersonAdd,
                        accentColor = MaterialTheme.colorScheme.secondary,
                        onClick = { onChangeRoleIsOwner(false) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("voice_role_guest_pill")
                    )
                }

                // Step 1: Say your name aloud (and confirm)
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = ElizaGlassFill,
                    border = liquidGlassBorder(
                        accentColor = if (state.personName.isNotBlank()) {
                            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.7f)
                        } else {
                            null
                        }
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "1. Diga seu nome em voz alta",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Toque abaixo e diga, por exemplo: \"Meu nome é Paulo\". A Eliza vai lembrar do seu nome e associar à sua voz.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedButton(
                            onClick = if (state.isListeningName) onCancelRecordingClick else onListenNameClick,
                            enabled = !state.isRecordingAcoustic,
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("voice_enroll_listen_name_button")
                        ) {
                            if (state.isListeningName) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.size(8.dp))
                                Text("Ouvindo seu nome… (toque para parar)")
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Mic,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.size(6.dp))
                                Text(stringResource(R.string.voice_enroll_listen_name))
                            }
                        }

                        OutlinedTextField(
                            value = state.personName,
                            onValueChange = onUpdateNameText,
                            label = { Text("Nome reconhecido") },
                            placeholder = { Text("Ex: Paulo ou Rita") },
                            singleLine = true,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("voice_enroll_name_input")
                        )
                    }
                }

                // Step 2: Acoustic Voiceprint Sampling
                val hasGoodSample = state.capturedEmbedding != null
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = ElizaGlassFill,
                    border = liquidGlassBorder(
                        accentColor = if (hasGoodSample) {
                            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.8f)
                        } else if (state.isRecordingAcoustic) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            null
                        }
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "2. Gravar assinatura acústica da voz",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            if (hasGoodSample) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = "Amostra válida",
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        val suggestedName = state.personName.ifBlank { "seu nome" }
                        Text(
                            text = "Fale em tom natural por ~3 segundos: \"Olá Eliza, eu sou $suggestedName, pode reconhecer a minha voz.\"",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        val isCapturingAudio = state.isRecordingAcoustic || state.isListeningName
                        // Animated RMS audio bar visualizer
                        val animatedRms by animateFloatAsState(
                            targetValue = if (isCapturingAudio) state.rmsLevel else 0f,
                            animationSpec = spring(),
                            label = "voice_enroll_rms"
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(30.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.45f))
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val multipliers = listOf(0.45f, 0.72f, 0.95f, 1.0f, 0.85f, 0.65f, 0.90f, 0.50f)
                            multipliers.forEach { mult ->
                                val level = if (isCapturingAudio) {
                                    (0.18f + animatedRms * mult).coerceIn(0.15f, 1f)
                                } else if (hasGoodSample) {
                                    0.45f * mult
                                } else {
                                    0.15f
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height((22.dp * level).coerceAtLeast(4.dp))
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                isCapturingAudio -> MaterialTheme.colorScheme.primary
                                                hasGoodSample -> MaterialTheme.colorScheme.tertiary
                                                else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                            }
                                        )
                                )
                            }
                        }

                        if (!state.statusMessage.isNullOrBlank()) {
                            Text(
                                text = state.statusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (state.statusIsError) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.tertiary
                                }
                            )
                        }

                        if (state.isRecordingAcoustic) {
                            Button(
                                onClick = onCancelRecordingClick,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error
                                ),
                                shape = CircleShape,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("voice_enroll_stop_sample_button")
                            ) {
                                Text("Concluir / Parar gravação")
                            }
                        } else {
                            Button(
                                onClick = onRecordAcousticSampleClick,
                                enabled = !state.isListeningName,
                                shape = CircleShape,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("voice_enroll_record_sample_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.GraphicEq,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.size(6.dp))
                                Text(
                                    if (hasGoodSample) {
                                        "Reforçar com outra frase"
                                    } else {
                                        stringResource(R.string.voice_enroll_record_sample)
                                    }
                                )
                            }
                        }
                    }
                }

                // Owner permission switch for guest voices
                if (!state.isOwner) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = ElizaGlassFill,
                        border = liquidGlassBorder(
                            accentColor = if (state.guestInitiallyAllowed) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                null
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Permitir comandos desta pessoa agora",
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Text(
                                    text = if (state.guestInitiallyAllowed) {
                                        "Autorizado: esta pessoa poderá enviar comandos de voz."
                                    } else {
                                        "Bloqueado por padrão: somente você (proprietário) pode liberar quando quiser."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = state.guestInitiallyAllowed,
                                onCheckedChange = onChangeGuestAllowed,
                                modifier = Modifier.testTag("voice_enroll_guest_allowed_switch")
                            )
                        }
                    }
                }

                Button(
                    onClick = onSaveProfileClick,
                    enabled = state.personName.isNotBlank() &&
                        state.capturedEmbedding != null &&
                        !state.isRecordingAcoustic &&
                        !state.isListeningName,
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .testTag("voice_enroll_save_button")
                ) {
                    Text(stringResource(R.string.voice_enroll_save))
                }
            }
        }
    }
}
