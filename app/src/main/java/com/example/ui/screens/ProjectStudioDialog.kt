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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.local.ProjectWorkspaceEntity
import com.example.projects.AuditSeverity
import com.example.projects.ProvisionTemplateKind
import com.example.ui.ProjectStudioUiState
import com.example.ui.components.LiquidGlassPill
import com.example.ui.components.liquidGlassBorder
import com.example.ui.theme.ElizaGlassFill
import com.example.ui.theme.ElizaGlassFillElevated

@Composable
internal fun ProjectStudioDialog(
    state: ProjectStudioUiState,
    workspaces: List<ProjectWorkspaceEntity>,
    isOnline: Boolean,
    canUseCloudAi: Boolean,
    onSelectTab: (Int) -> Unit,
    onSelectWorkspace: (ProjectWorkspaceEntity) -> Unit,
    onDeleteWorkspace: (Long) -> Unit,
    onLinkLocalFolder: () -> Unit,
    onImportGithubRepo: (String) -> Unit,
    onRescanWorkspace: () -> Unit,
    onSelectFile: (String) -> Unit,
    onRunReview: (mode: String, snippetOrFile: String?) -> Unit,
    onSendReviewToChat: (String) -> Unit,
    onSpeakText: (String) -> Unit,
    onPreviewTemplate: (ProvisionTemplateKind, String) -> Unit,
    onPreviewAiProvision: (goal: String, projectName: String) -> Unit,
    onApplyPendingProvision: (projectName: String) -> Unit,
    onClearPendingProvision: () -> Unit,
    onSaveWebhook: (Long, String, String) -> Unit,
    onTriggerWebhook: (ProjectWorkspaceEntity) -> Unit,
    onOpenHardwareScanner: () -> Unit = {},
    onDismiss: () -> Unit
) {
    var showGithubInput by remember { mutableStateOf(false) }
    var githubInput by remember { mutableStateOf("") }
    var snippetInput by remember { mutableStateOf("") }
    var provisionGoalInput by remember { mutableStateOf("") }
    var projectNameInput by remember(state.provisionTargetName, state.activeWorkspace?.id) {
        mutableStateOf(
            state.provisionTargetName.ifBlank {
                state.activeWorkspace?.name ?: "MeuProjetoEliza"
            }
        )
    }
    var selectedPreviewFile by remember(state.pendingProvisionFiles) {
        mutableStateOf(state.pendingProvisionFiles.firstOrNull()?.relativePath)
    }
    var showWebhookBox by remember { mutableStateOf(false) }
    var webhookUrlInput by remember(state.activeWorkspace?.id) {
        mutableStateOf(state.activeWorkspace?.webhookUrl.orEmpty())
    }
    var webhookTokenInput by remember(state.activeWorkspace?.id) {
        mutableStateOf("")
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .widthIn(max = 680.dp)
                .heightIn(max = 760.dp)
                .testTag("project_studio_dialog"),
            shape = RoundedCornerShape(28.dp),
            color = ElizaGlassFill,
            border = liquidGlassBorder(accentColor = MaterialTheme.colorScheme.primary, width = 1.dp),
            shadowElevation = 16.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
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
                                imageVector = Icons.Filled.Code,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.project_studio_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val subtitle = state.activeWorkspace?.let { ws ->
                                "${ws.name} · ${ws.detectedStack}"
                            } ?: "Conecte uma pasta, repositório GitHub ou crie um projeto"
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("project_studio_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Fechar Estúdio de Projetos"
                        )
                    }
                }

                // Workspace switcher + Connect Actions
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onLinkLocalFolder,
                        shape = CircleShape,
                        modifier = Modifier.testTag("project_link_folder_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CreateNewFolder,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.project_studio_link_folder))
                    }

                    OutlinedButton(
                        onClick = { showGithubInput = !showGithubInput },
                        shape = CircleShape,
                        modifier = Modifier.testTag("project_github_toggle_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Code,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.project_studio_import_github))
                    }

                    OutlinedButton(
                        onClick = onOpenHardwareScanner,
                        shape = CircleShape,
                        modifier = Modifier.testTag("project_scan_hardware_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Memory,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.project_studio_scan_hardware))
                    }

                    if (state.activeWorkspace != null) {
                        OutlinedButton(
                            onClick = onRescanWorkspace,
                            enabled = !state.isScanning,
                            shape = CircleShape,
                            modifier = Modifier.testTag("project_rescan_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Reescanear")
                        }
                    }

                    workspaces.forEach { ws ->
                        val isSelected = state.activeWorkspace?.id == ws.id
                        Surface(
                            shape = CircleShape,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                            } else {
                                ElizaGlassFillElevated
                            },
                            border = liquidGlassBorder(
                                accentColor = if (isSelected) MaterialTheme.colorScheme.primary else null
                            ),
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { onSelectWorkspace(ws) }
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = ws.name,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Icon(
                                    imageVector = Icons.Filled.Delete,
                                    contentDescription = "Remover ${ws.name}",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .clickable { onDeleteWorkspace(ws.id) }
                                )
                            }
                        }
                    }
                }

                if (showGithubInput) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = githubInput,
                            onValueChange = { githubInput = it },
                            label = { Text("Repositório público (usuario/repo ou URL)") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("project_github_input")
                        )
                        Button(
                            onClick = {
                                if (githubInput.isNotBlank()) {
                                    onImportGithubRepo(githubInput)
                                    showGithubInput = false
                                }
                            },
                            enabled = isOnline && !state.isScanning && githubInput.isNotBlank(),
                            shape = CircleShape,
                            modifier = Modifier.testTag("project_github_import_confirm")
                        ) {
                            Text("Escanear")
                        }
                    }
                }

                // Status Feedback Banner
                if (!state.statusMessage.isNullOrBlank()) {
                    val accent = if (state.statusIsError) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.tertiary
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = accent.copy(alpha = 0.14f),
                        border = liquidGlassBorder(accentColor = accent, width = 0.8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (state.isScanning || state.isReviewing || state.isProvisioning) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                            }
                            Text(
                                text = state.statusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                // Tabs
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LiquidGlassPill(
                        label = "Visão & Arquivos (${state.scannedFiles.size})",
                        selected = state.selectedTab == 0,
                        icon = Icons.Filled.FolderOpen,
                        accentColor = MaterialTheme.colorScheme.primary,
                        onClick = { onSelectTab(0) },
                        modifier = Modifier.testTag("project_tab_overview")
                    )
                    LiquidGlassPill(
                        label = "Revisão & Sugestões",
                        selected = state.selectedTab == 1,
                        icon = Icons.Filled.AutoAwesome,
                        accentColor = MaterialTheme.colorScheme.secondary,
                        onClick = { onSelectTab(1) },
                        modifier = Modifier.testTag("project_tab_review")
                    )
                    LiquidGlassPill(
                        label = "Provisionar",
                        selected = state.selectedTab == 2,
                        icon = Icons.Filled.RocketLaunch,
                        accentColor = MaterialTheme.colorScheme.tertiary,
                        onClick = { onSelectTab(2) },
                        modifier = Modifier.testTag("project_tab_provision")
                    )
                }

                // Body
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when (state.selectedTab) {
                        0 -> ProjectOverviewTab(
                            state = state,
                            canUseCloudAi = canUseCloudAi,
                            onSelectFile = onSelectFile,
                            onReviewWholeProject = { onRunReview("REVIEW", null) },
                            onReviewSingleFile = { path -> onRunReview("FILE_REVIEW", path) },
                            onGoToReviewTab = { onSelectTab(1) },
                            onGoToProvisionTab = { onSelectTab(2) },
                            onLinkLocalFolder = onLinkLocalFolder
                        )

                        1 -> ProjectReviewTab(
                            state = state,
                            canUseCloudAi = canUseCloudAi,
                            snippetInput = snippetInput,
                            onSnippetChanged = { snippetInput = it },
                            onRunReview = onRunReview,
                            onSendReviewToChat = onSendReviewToChat,
                            onSpeakText = onSpeakText
                        )

                        else -> ProjectProvisionTab(
                            state = state,
                            canUseCloudAi = canUseCloudAi,
                            projectNameInput = projectNameInput,
                            onProjectNameChanged = { projectNameInput = it },
                            provisionGoalInput = provisionGoalInput,
                            onProvisionGoalChanged = { provisionGoalInput = it },
                            selectedPreviewFile = selectedPreviewFile,
                            onSelectPreviewFile = { selectedPreviewFile = it },
                            showWebhookBox = showWebhookBox,
                            onToggleWebhookBox = { showWebhookBox = !showWebhookBox },
                            webhookUrlInput = webhookUrlInput,
                            onWebhookUrlChanged = { webhookUrlInput = it },
                            webhookTokenInput = webhookTokenInput,
                            onWebhookTokenChanged = { webhookTokenInput = it },
                            onPreviewTemplate = { kind -> onPreviewTemplate(kind, projectNameInput) },
                            onPreviewAiProvision = { onPreviewAiProvision(provisionGoalInput, projectNameInput) },
                            onApplyPendingProvision = { onApplyPendingProvision(projectNameInput) },
                            onClearPendingProvision = onClearPendingProvision,
                            onSaveWebhook = { id -> onSaveWebhook(id, webhookUrlInput, webhookTokenInput) },
                            onTriggerWebhook = onTriggerWebhook
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectOverviewTab(
    state: ProjectStudioUiState,
    canUseCloudAi: Boolean,
    onSelectFile: (String) -> Unit,
    onReviewWholeProject: () -> Unit,
    onReviewSingleFile: (String) -> Unit,
    onGoToReviewTab: () -> Unit,
    onGoToProvisionTab: () -> Unit,
    onLinkLocalFolder: () -> Unit
) {
    if (state.activeWorkspace == null && state.scannedFiles.isEmpty()) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = ElizaGlassFillElevated,
            border = liquidGlassBorder(),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Pronto para ajudar nos seus projetos",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Vincule uma pasta do dispositivo (ou importe um repositório público do GitHub) para a Eliza mapear a arquitetura, auditar riscos de segurança, sugerir melhorias e provisionar Dockerfile, CI/CD ou novos módulos.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onLinkLocalFolder,
                        shape = CircleShape,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Vincular Pasta")
                    }
                    OutlinedButton(
                        onClick = onGoToReviewTab,
                        shape = CircleShape
                    ) {
                        Text("Colar Código")
                    }
                    OutlinedButton(
                        onClick = onGoToProvisionTab,
                        shape = CircleShape
                    ) {
                        Text("Criar Novo")
                    }
                }
            }
        }
        return
    }

    val totalLines = state.scannedFiles.sumOf { it.lineCount }
    val criticalCount = state.auditFindings.count { it.severity == AuditSeverity.CRITICAL }
    val warningCount = state.auditFindings.count { it.severity == AuditSeverity.WARNING }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = ElizaGlassFillElevated,
        border = liquidGlassBorder(),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.activeWorkspace?.detectedStack ?: "Projeto Escaneado",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "${state.scannedFiles.size} arquivos · $totalLines linhas · $criticalCount críticos · $warningCount atenções",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = onReviewWholeProject,
                    enabled = !state.isReviewing && state.scannedFiles.isNotEmpty(),
                    shape = CircleShape,
                    modifier = Modifier.testTag("project_quick_ai_review_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (canUseCloudAi) "Revisar c/ IA" else "Auditar")
                }
            }
        }
    }

    if (state.auditFindings.isNotEmpty()) {
        Text(
            text = "Auditoria Estática Automática",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        state.auditFindings.take(8).forEach { finding ->
            val accent = when (finding.severity) {
                AuditSeverity.CRITICAL -> MaterialTheme.colorScheme.error
                AuditSeverity.WARNING -> MaterialTheme.colorScheme.secondary
                AuditSeverity.INFO -> MaterialTheme.colorScheme.primary
            }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = accent.copy(alpha = 0.10f),
                border = liquidGlassBorder(accentColor = accent, width = 0.8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (finding.severity == AuditSeverity.CRITICAL) {
                                Icons.Filled.Security
                            } else {
                                Icons.Filled.Warning
                            },
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "[${finding.severity.labelPt}] ${finding.filePath}${finding.lineHint?.let { ":$it" }.orEmpty()}",
                            style = MaterialTheme.typography.labelMedium,
                            color = accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = finding.title,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = finding.recommendation,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (state.scannedFiles.isNotEmpty()) {
        Text(
            text = "Arquivos do Projeto",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        state.scannedFiles.forEach { file ->
            val selected = state.selectedFilePath == file.relativePath
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (selected) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                } else {
                    ElizaGlassFillElevated
                },
                border = liquidGlassBorder(
                    accentColor = if (selected) MaterialTheme.colorScheme.primary else null
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSelectFile(file.relativePath) }
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Description,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = file.relativePath,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = "${file.lineCount} ln",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (selected) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = file.content.take(900),
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(8.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            Button(
                                onClick = { onReviewSingleFile(file.relativePath) },
                                enabled = !state.isReviewing,
                                shape = CircleShape
                            ) {
                                Text("Revisar este arquivo")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectReviewTab(
    state: ProjectStudioUiState,
    canUseCloudAi: Boolean,
    snippetInput: String,
    onSnippetChanged: (String) -> Unit,
    onRunReview: (mode: String, snippetOrFile: String?) -> Unit,
    onSendReviewToChat: (String) -> Unit,
    onSpeakText: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Button(
            onClick = { onRunReview("REVIEW", null) },
            enabled = !state.isReviewing && state.scannedFiles.isNotEmpty(),
            shape = CircleShape,
            modifier = Modifier.testTag("project_action_code_review")
        ) {
            Text("Code Review")
        }
        OutlinedButton(
            onClick = { onRunReview("SUGGESTIONS", null) },
            enabled = !state.isReviewing && state.scannedFiles.isNotEmpty(),
            shape = CircleShape,
            modifier = Modifier.testTag("project_action_suggestions")
        ) {
            Text("Sugestões")
        }
        OutlinedButton(
            onClick = { onRunReview("SECURITY", null) },
            enabled = !state.isReviewing && state.scannedFiles.isNotEmpty(),
            shape = CircleShape
        ) {
            Text("Segurança")
        }
        OutlinedButton(
            onClick = { onRunReview("ARCHITECTURE", null) },
            enabled = !state.isReviewing && state.scannedFiles.isNotEmpty(),
            shape = CircleShape
        ) {
            Text("Arquitetura")
        }
    }

    OutlinedTextField(
        value = snippetInput,
        onValueChange = onSnippetChanged,
        label = { Text("Cole código ou faça uma pergunta sobre o projeto…") },
        minLines = 3,
        maxLines = 6,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("project_snippet_input")
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (canUseCloudAi) {
                "Usa o Orquestrador Multi-IA (Gemini + IAs externas ativas)"
            } else {
                "Modo offline: auditoria estática local ativa"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Button(
            onClick = { onRunReview("SNIPPET", snippetInput) },
            enabled = !state.isReviewing && snippetInput.isNotBlank(),
            shape = CircleShape,
            modifier = Modifier.testTag("project_analyze_snippet_button")
        ) {
            Text("Analisar Trecho")
        }
    }

    if (state.isReviewing) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Eliza analisando código…", style = MaterialTheme.typography.bodySmall)
        }
    }

    if (state.reviewOutput.isNotBlank()) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = ElizaGlassFillElevated,
            border = liquidGlassBorder(accentColor = MaterialTheme.colorScheme.primary, width = 0.8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = state.reviewProviderLabel ?: "Revisão Técnica ElizaAI",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(onClick = { onSpeakText(state.reviewOutput) }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = "Ouvir revisão"
                            )
                        }
                        IconButton(onClick = { onSendReviewToChat(state.reviewOutput) }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Enviar revisão para o chat"
                            )
                        }
                    }
                }
                Text(
                    text = state.reviewOutput,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun ProjectProvisionTab(
    state: ProjectStudioUiState,
    canUseCloudAi: Boolean,
    projectNameInput: String,
    onProjectNameChanged: (String) -> Unit,
    provisionGoalInput: String,
    onProvisionGoalChanged: (String) -> Unit,
    selectedPreviewFile: String?,
    onSelectPreviewFile: (String) -> Unit,
    showWebhookBox: Boolean,
    onToggleWebhookBox: () -> Unit,
    webhookUrlInput: String,
    onWebhookUrlChanged: (String) -> Unit,
    webhookTokenInput: String,
    onWebhookTokenChanged: (String) -> Unit,
    onPreviewTemplate: (ProvisionTemplateKind) -> Unit,
    onPreviewAiProvision: () -> Unit,
    onApplyPendingProvision: () -> Unit,
    onClearPendingProvision: () -> Unit,
    onSaveWebhook: (Long) -> Unit,
    onTriggerWebhook: (ProjectWorkspaceEntity) -> Unit
) {
    val activeTree = state.activeWorkspace?.treeUriString
    val destinationLabel = if (!activeTree.isNullOrBlank()) {
        "Destino de gravação: Pasta vinculada (${state.activeWorkspace.name})"
    } else {
        "Destino de gravação: Downloads/ElizaAI/Projetos/${projectNameInput.ifBlank { "MeuProjetoEliza" }}"
    }

    Text(
        text = destinationLabel,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.tertiary
    )

    if (activeTree.isNullOrBlank()) {
        OutlinedTextField(
            value = projectNameInput,
            onValueChange = onProjectNameChanged,
            label = { Text("Nome da pasta do projeto a provisionar") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("project_provision_name_input")
        )
    }

    Text(
        text = "Templates Prontos (100% Offline)",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurface
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ProvisionTemplateKind.entries.forEach { kind ->
            OutlinedButton(
                onClick = { onPreviewTemplate(kind) },
                shape = CircleShape,
                modifier = Modifier.testTag("provision_template_${kind.id}")
            ) {
                Icon(
                    imageVector = Icons.Filled.Build,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(kind.titlePt)
            }
        }
    }

    Text(
        text = "Provisionamento Personalizado com IA",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurface
    )

    OutlinedTextField(
        value = provisionGoalInput,
        onValueChange = onProvisionGoalChanged,
        label = { Text("Ex: API FastAPI com JWT + Dockerfile, ou regras Firestore") },
        minLines = 2,
        maxLines = 4,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("project_provision_goal_input")
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (canUseCloudAi) {
                "Gera múltiplos arquivos estruturados prontos para gravar"
            } else {
                "Ative o Gemini IA online para provisionamento personalizado"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Button(
            onClick = onPreviewAiProvision,
            enabled = canUseCloudAi && !state.isProvisioning && provisionGoalInput.isNotBlank(),
            shape = CircleShape,
            modifier = Modifier.testTag("project_provision_ai_button")
        ) {
            Text(if (state.isProvisioning) "Gerando…" else "Gerar com IA")
        }
    }

    if (state.pendingProvisionFiles.isNotEmpty()) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = ElizaGlassFillElevated,
            border = liquidGlassBorder(accentColor = MaterialTheme.colorScheme.tertiary, width = 1.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("project_provision_preview_card")
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = state.pendingProvisionSummary.ifBlank {
                        "Prévia de ${state.pendingProvisionFiles.size} arquivo(s) para provisionar"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.tertiary
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    state.pendingProvisionFiles.forEach { file ->
                        val active = (selectedPreviewFile ?: state.pendingProvisionFiles.first().relativePath) == file.relativePath
                        LiquidGlassPill(
                            label = file.relativePath,
                            selected = active,
                            icon = Icons.Filled.Description,
                            accentColor = MaterialTheme.colorScheme.primary,
                            onClick = { onSelectPreviewFile(file.relativePath) }
                        )
                    }
                }

                val currentFile = state.pendingProvisionFiles.firstOrNull {
                    it.relativePath == (selectedPreviewFile ?: state.pendingProvisionFiles.first().relativePath)
                } ?: state.pendingProvisionFiles.first()

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = currentFile.content.take(1_600),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(10.dp)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onClearPendingProvision) {
                        Text("Descartar")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = onApplyPendingProvision,
                        enabled = !state.isProvisioning,
                        shape = CircleShape,
                        modifier = Modifier.testTag("project_provision_write_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.RocketLaunch,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Gravar ${state.pendingProvisionFiles.size} arquivo(s)")
                    }
                }
            }
        }
    }

    // Optional HTTPS Deploy/Provision Webhook Integration
    state.activeWorkspace?.let { workspace ->
        TextButton(onClick = onToggleWebhookBox) {
            Text(
                if (showWebhookBox) "Ocultar Webhook de Deploy" else "Configurar Webhook de Deploy / CI"
            )
        }
        if (showWebhookBox) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = ElizaGlassFillElevated,
                border = liquidGlassBorder(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = webhookUrlInput,
                        onValueChange = onWebhookUrlChanged,
                        label = { Text("Endpoint HTTPS (Deploy Hook / CI Trigger)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = webhookTokenInput,
                        onValueChange = onWebhookTokenChanged,
                        label = { Text("Bearer Token opcional (criptografado)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onSaveWebhook(workspace.id) },
                            shape = CircleShape
                        ) {
                            Text("Salvar")
                        }
                        Button(
                            onClick = { onTriggerWebhook(workspace) },
                            enabled = workspace.webhookUrl.isNotBlank(),
                            shape = CircleShape
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Acionar Deploy")
                        }
                    }
                    if (!state.webhookStatusMessage.isNullOrBlank()) {
                        Text(
                            text = state.webhookStatusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}
