package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.AiOrchestrationModes
import com.example.ai.AiProviderCatalog
import com.example.ai.ExternalAiUrlValidator
import com.example.data.local.AiProviderEntity
import com.example.data.preferences.UserPreferences
import com.example.ui.AiProviderStatusBanner
import com.example.ui.components.LiquidGlassPill
import com.example.ui.components.liquidGlassBorder
import com.example.ui.theme.ElizaGlassFill

@Composable
internal fun AiOrchestrationTab(
    preferences: UserPreferences,
    aiProviders: List<AiProviderEntity>,
    statusBanner: AiProviderStatusBanner? = null,
    onSelectOrchestrationMode: (String) -> Unit,
    onAddAiProvider: (
        displayName: String,
        providerType: String,
        baseUrl: String,
        modelId: String,
        apiKey: String,
        specialty: String,
        setAsDefault: Boolean
    ) -> Unit,
    onToggleAiProvider: (AiProviderEntity) -> Unit,
    onSetDefaultAiProvider: (Long) -> Unit,
    onTestAiProvider: (AiProviderEntity) -> Unit,
    onDeleteAiProvider: (Long) -> Unit
) {
    val defaultPreset = AiProviderCatalog.presets.first()
    var selectedPresetId by remember { mutableStateOf(defaultPreset.id) }
    var displayName by remember { mutableStateOf(defaultPreset.defaultDisplayName) }
    var providerType by remember { mutableStateOf(defaultPreset.providerType) }
    var baseUrl by remember { mutableStateOf(defaultPreset.baseUrl) }
    var modelId by remember { mutableStateOf(defaultPreset.defaultModel) }
    var specialty by remember { mutableStateOf(defaultPreset.defaultSpecialty) }
    var apiKey by remember { mutableStateOf("") }
    var showApiKey by remember { mutableStateOf(false) }

    val selectedPreset = remember(selectedPresetId) {
        AiProviderCatalog.presets.firstOrNull { it.id == selectedPresetId } ?: defaultPreset
    }
    val activeProvidersCount = remember(aiProviders) { aiProviders.count { it.enabled } }

    val specialties = listOf("geral", "codigo", "pesquisa", "criativo", "rapido")
    val modeOptions = listOf(
        AiOrchestrationModes.COLLABORATIVE to "Equipe (Co-op)",
        AiOrchestrationModes.ELIZA_AUTO to "Automática",
        AiOrchestrationModes.CONSENSUS to "Consenso",
        AiOrchestrationModes.EXTERNAL_PRIMARY to "IA Externa",
        AiOrchestrationModes.ELIZA_ONLY to "Só Eliza"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 440.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (statusBanner != null) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = when {
                    statusBanner.isError -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
                    statusBanner.isLoading -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f)
                    else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f)
                },
                border = liquidGlassBorder(
                    accentColor = if (statusBanner.isError) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("ai_provider_status_banner")
            ) {
                Text(
                    text = statusBanner.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = when {
                        statusBanner.isError -> MaterialTheme.colorScheme.onErrorContainer
                        statusBanner.isLoading -> MaterialTheme.colorScheme.onSecondaryContainer
                        else -> MaterialTheme.colorScheme.onPrimaryContainer
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                )
            }
        }

        // Orchestration strategy selector & active team status
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = ElizaGlassFill,
            border = liquidGlassBorder(accentColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f))
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (preferences.aiOrchestrationMode == AiOrchestrationModes.COLLABORATIVE) {
                                Icons.Filled.Groups
                            } else {
                                Icons.Filled.AutoAwesome
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Orquestrador Multi-IA",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = if (activeProvidersCount == 0) {
                                "Só Eliza"
                            } else {
                                "Eliza + $activeProvidersCount IA(s)"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    modeOptions.forEach { (modeKey, modeLabel) ->
                        LiquidGlassPill(
                            label = modeLabel,
                            selected = preferences.aiOrchestrationMode == modeKey,
                            accentColor = MaterialTheme.colorScheme.secondary,
                            onClick = { onSelectOrchestrationMode(modeKey) },
                            modifier = Modifier.testTag("orch_mode_$modeKey")
                        )
                    }
                }

                val modeDescription = when (preferences.aiOrchestrationMode) {
                    AiOrchestrationModes.COLLABORATIVE ->
                        "Eliza coordena suas IAs por especialidade (código, pesquisa, criação) em conjunto e integra tudo na melhor resposta."
                    AiOrchestrationModes.EXTERNAL_PRIMARY ->
                        "Envia suas perguntas para a IA externa principal e usa a Eliza nativa como backup automático."
                    AiOrchestrationModes.CONSENSUS ->
                        "Consulta a Eliza nativa e até 4 IAs externas em paralelo, combinando os melhores pontos em uma resposta única."
                    AiOrchestrationModes.ELIZA_ONLY ->
                        "Usa apenas a Eliza nativa, exceto quando você pedir por voz/texto (ex: \"Pergunte ao OpenCode...\")."
                    else ->
                        "Escolhe a melhor IA por especialidade ou failover automático. Diga também \"Pergunte ao OpenCode e ao OpenRouter...\"."
                }
                Text(
                    text = modeDescription,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Add external AI provider form
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = ElizaGlassFill,
            border = liquidGlassBorder()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Conectar nova IA (OpenCode, Freebuff, OpenRouter…)",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AiProviderCatalog.presets.forEach { preset ->
                        LiquidGlassPill(
                            label = preset.label,
                            selected = selectedPresetId == preset.id,
                            accentColor = MaterialTheme.colorScheme.primary,
                            onClick = {
                                selectedPresetId = preset.id
                                displayName = preset.defaultDisplayName
                                providerType = preset.providerType
                                baseUrl = preset.baseUrl
                                modelId = preset.defaultModel
                                specialty = preset.defaultSpecialty
                            },
                            modifier = Modifier.testTag("ai_preset_${preset.id}")
                        )
                    }
                }

                if (selectedPreset.helperHint.isNotBlank()) {
                    Text(
                        text = selectedPreset.helperHint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }

                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Nome da IA (ex: OpenCode, OpenRouter, Freebuff)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ai_provider_name_input")
                )

                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("Endpoint HTTPS da API") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ai_provider_url_input")
                )

                OutlinedTextField(
                    value = modelId,
                    onValueChange = { modelId = it },
                    label = { Text("Modelo (ex: big-pickle, openrouter/free)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ai_provider_model_input")
                )

                if (selectedPreset.suggestedModels.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        selectedPreset.suggestedModels.forEach { suggested ->
                            LiquidGlassPill(
                                label = suggested,
                                selected = modelId == suggested,
                                accentColor = MaterialTheme.colorScheme.primary,
                                onClick = { modelId = suggested }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = {
                        Text(
                            if (selectedPreset.supportsPublicToken) {
                                "Sua chave de API (ou \"public\" para modelos free)"
                            } else {
                                "Sua chave de API"
                            }
                        )
                    },
                    singleLine = true,
                    visualTransformation = if (showApiKey) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        IconButton(
                            onClick = { showApiKey = !showApiKey },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = if (showApiKey) {
                                    Icons.Filled.VisibilityOff
                                } else {
                                    Icons.Filled.Visibility
                                },
                                contentDescription = if (showApiKey) {
                                    "Ocultar chave"
                                } else {
                                    "Mostrar chave"
                                }
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ai_provider_key_input")
                )

                if (selectedPreset.supportsPublicToken) {
                    LiquidGlassPill(
                        label = "Usar chave pública gratuita (public)",
                        selected = apiKey == "public",
                        icon = Icons.Filled.Key,
                        accentColor = MaterialTheme.colorScheme.tertiary,
                        onClick = { apiKey = "public" },
                        modifier = Modifier.testTag("use_public_key_chip")
                    )
                }

                Text(
                    text = "Papel na equipe (especialidade):",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    specialties.forEach { spec ->
                        LiquidGlassPill(
                            label = spec.replaceFirstChar { it.uppercase() },
                            selected = specialty == spec,
                            accentColor = MaterialTheme.colorScheme.tertiary,
                            onClick = { specialty = spec }
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Chave criptografada no aparelho via Android Keystore (AES-256-GCM).",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Button(
                    onClick = {
                        if (displayName.isNotBlank() && baseUrl.isNotBlank() && modelId.isNotBlank() && apiKey.isNotBlank()) {
                            val urlOk = ExternalAiUrlValidator.validateHttpsEndpoint(baseUrl).isSuccess
                            onAddAiProvider(
                                displayName,
                                providerType,
                                baseUrl,
                                modelId,
                                apiKey,
                                specialty,
                                aiProviders.isEmpty()
                            )
                            if (urlOk) {
                                apiKey = ""
                            }
                        }
                    },
                    enabled = displayName.isNotBlank() && baseUrl.isNotBlank() && modelId.isNotBlank() && apiKey.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("save_ai_provider_button")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Adicionar IA à Equipe")
                }
            }
        }

        // Registered AI providers list
        if (aiProviders.isEmpty()) {
            Text(
                text = "Nenhuma API externa conectada ainda. Conecte OpenCode, Freebuff, OpenRouter ou outras IAs acima para trabalhar em conjunto com a Eliza.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        } else {
            Text(
                text = "Equipe de IAs Conectadas (${aiProviders.size})",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )

            aiProviders.forEach { provider ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = ElizaGlassFill,
                    border = liquidGlassBorder(
                        accentColor = if (provider.isDefault && provider.enabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            null
                        }
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = buildString {
                                        append(provider.displayName)
                                        if (provider.isDefault) append(" ★ Principal")
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${provider.modelId} • ${provider.specialty} • Chave protegida",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Switch(
                                checked = provider.enabled,
                                onCheckedChange = { onToggleAiProvider(provider) }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = { onTestAiProvider(provider) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Testar")
                            }

                            if (!provider.isDefault) {
                                OutlinedButton(
                                    onClick = { onSetDefaultAiProvider(provider.id) },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Star,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text("Principal")
                                }
                            }

                            IconButton(
                                onClick = { onDeleteAiProvider(provider.id) },
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Delete,
                                    contentDescription = "Remover ${provider.displayName}",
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
