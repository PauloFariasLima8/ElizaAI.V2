package com.example.projects

import com.example.ai.ExternalAiUrlValidator
import com.example.data.local.ProjectWorkspaceDao
import com.example.data.local.ProjectWorkspaceEntity
import com.example.security.ElizaCryptoManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import java.util.Locale

class ProjectWorkspaceRepository(private val dao: ProjectWorkspaceDao) {

    private val ptBrLocale = Locale.forLanguageTag("pt-BR")

    val workspaces: Flow<List<ProjectWorkspaceEntity>> = dao.observeAll()

    suspend fun getAllOnce(): List<ProjectWorkspaceEntity> = dao.getAllOnce()

    suspend fun upsertSafWorkspace(
        name: String,
        treeUriString: String,
        detectedStack: String
    ): ProjectWorkspaceEntity {
        val existing = dao.getAllOnce().firstOrNull { it.treeUriString == treeUriString }
        val cleanName = name.trim().ifBlank { "Projeto Local" }
        val now = System.currentTimeMillis()
        if (existing != null) {
            dao.updateAudit(existing.id, detectedStack, existing.lastReviewSummary, now)
            return existing.copy(detectedStack = detectedStack, lastAuditedAt = now)
        }
        val entity = ProjectWorkspaceEntity(
            name = cleanName,
            normalizedName = normalize(cleanName),
            sourceType = "SAF_FOLDER",
            treeUriString = treeUriString,
            detectedStack = detectedStack,
            lastAuditedAt = now,
            createdAt = now
        )
        val id = dao.insert(entity)
        return entity.copy(id = id)
    }

    suspend fun upsertGithubWorkspace(
        repoSlug: String,
        detectedStack: String,
        summary: String = ""
    ): ProjectWorkspaceEntity {
        val normSlug = normalize(repoSlug)
        val existing = dao.getAllOnce().firstOrNull { normalize(it.githubRepo) == normSlug }
        val now = System.currentTimeMillis()
        if (existing != null) {
            dao.updateAudit(existing.id, detectedStack, summary.ifBlank { existing.lastReviewSummary }, now)
            return existing.copy(detectedStack = detectedStack, lastAuditedAt = now)
        }
        val entity = ProjectWorkspaceEntity(
            name = repoSlug.substringAfterLast('/'),
            normalizedName = normSlug,
            sourceType = "GITHUB",
            githubRepo = repoSlug,
            detectedStack = detectedStack,
            lastReviewSummary = summary,
            lastAuditedAt = now,
            createdAt = now
        )
        val id = dao.insert(entity)
        return entity.copy(id = id)
    }

    suspend fun updateAudit(id: Long, stack: String, summary: String) {
        dao.updateAudit(id, stack, summary, System.currentTimeMillis())
    }

    suspend fun updateDeployWebhook(id: Long, webhookUrl: String, authToken: String): Result<Unit> {
        val cleanUrl = webhookUrl.trim()
        if (cleanUrl.isNotEmpty()) {
            val validated = ExternalAiUrlValidator.validateHttpsEndpoint(cleanUrl)
            if (validated.isFailure) {
                return Result.failure(validated.exceptionOrNull() ?: IllegalArgumentException("URL inválida."))
            }
        }
        val encrypted = if (authToken.isBlank()) "" else ElizaCryptoManager.encrypt(authToken.trim())
        dao.updateWebhook(id, cleanUrl, encrypted)
        return Result.success(Unit)
    }

    suspend fun triggerDeployWebhook(
        workspace: ProjectWorkspaceEntity,
        actionLabel: String = "provision"
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val validUrl = ExternalAiUrlValidator.validateHttpsEndpoint(workspace.webhookUrl).getOrThrow()
            val conn = (URL(validUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 12_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
                if (workspace.encryptedWebhookToken.isNotBlank()) {
                    val token = ElizaCryptoManager.decrypt(workspace.encryptedWebhookToken)
                    if (token.isNotBlank()) {
                        setRequestProperty("Authorization", "Bearer $token")
                    }
                }
            }
            try {
                val payload = """{"project":"${escapeJson(workspace.name)}","stack":"${escapeJson(workspace.detectedStack)}","action":"${escapeJson(actionLabel)}"}"""
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(payload)
                    writer.flush()
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val body = stream?.bufferedReader()?.readText()?.trim().orEmpty()
                if (code !in 200..299) {
                    throw IllegalStateException("Webhook retornou HTTP $code${if (body.isNotBlank()) ": ${body.take(120)}" else ""}")
                }
                "Pipeline de provisionamento acionado para ${workspace.name} (HTTP $code)."
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun deleteWorkspace(id: Long) {
        dao.deleteById(id)
    }

    private fun normalize(text: String): String {
        return Normalizer.normalize(text.lowercase(ptBrLocale), Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .trim()
    }

    private fun escapeJson(value: String): String {
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
    }
}
