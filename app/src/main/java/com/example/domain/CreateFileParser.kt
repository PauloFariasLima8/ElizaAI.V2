package com.example.domain

import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CreateFileRequest(
    val fileName: String,
    val explicitContent: String?,
    val generationTopic: String?
)

object CreateFileParser {

    private val ptBrLocale = Locale.forLanguageTag("pt-BR")

    private val createTriggers = listOf(
        "crie um arquivo",
        "criar um arquivo",
        "criar arquivo",
        "crie arquivo",
        "fazer um arquivo",
        "faca um arquivo",
        "faça um arquivo",
        "gerar um arquivo",
        "gere um arquivo",
        "gerar arquivo",
        "gere arquivo",
        "novo arquivo",
        "escrever um arquivo",
        "escreva um arquivo",
        "escrever arquivo",
        "salve um arquivo",
        "salvar um arquivo",
        "salve em um arquivo",
        "salvar em arquivo"
    )

    private val generativePrefixRegex = Regex(
        "(?i)^(?:uma\\s+lista|um\\s+resumo|um\\s+texto|uma\\s+redacao|uma\\s+redação|uma\\s+receita|um\\s+roteiro|uma\\s+historia|uma\\s+história|um\\s+poema|uma\\s+carta|um\\s+email|um\\s+e-mail|um\\s+codigo|um\\s+código|ideias|dicas|exemplos)\\b"
    )

    fun parse(rawMessage: String, now: Date = Date()): CreateFileRequest? {
        val trimmed = rawMessage.trim()
        if (trimmed.isEmpty()) return null
        val normalized = stripAccents(trimmed.lowercase(ptBrLocale))

        if (createTriggers.none { normalized.contains(it) }) {
            return null
        }

        val defaultExtension = when {
            normalized.contains("markdown") || normalized.contains(".md") -> "md"
            normalized.contains("csv") -> "csv"
            normalized.contains("json") -> "json"
            normalized.contains("html") -> "html"
            else -> "txt"
        }

        // 1. Check for explicit content after colon (only if not part of "crie um arquivo:" empty)
        // First extract filename if provided
        val namedMatch = Regex(
            "(?i)\\b(?:chamado|com\\s+o\\s+nome\\s+de|com\\s+o\\s+nome|nomeado|nome)\\s+[\"“']?([\\p{L}0-9_\\-\\. ]{1,45}?)[\"”']?(?=\\s+(?:com\\b|sobre\\b|dizendo\\b|escrevendo\\b|contendo\\b)|:|[,;.!?]|$)"
        ).find(trimmed)

        val explicitExtMatch = Regex(
            "(?i)\\b([\\p{L}0-9_\\-]+\\.(?:txt|md|csv|json|log|html|xml))\\b"
        ).find(trimmed)

        val rawName = namedMatch?.groupValues?.get(1)?.trim()
            ?: explicitExtMatch?.groupValues?.get(1)?.trim()

        // 2. Extract literal content OR AI generation topic
        var explicitContent: String? = null
        var generationTopic: String? = null

        val contentMarkerRegex = Regex(
            "(?i)\\b(?:com\\s+o\\s+conteudo|com\\s+o\\s+conteúdo|com\\s+o\\s+texto|com\\s+conteudo|com\\s+conteúdo|com\\s+texto|escrevendo|dizendo|contendo)\\b\\s*[:,-]?\\s*(.+)$"
        )
        val contentMatch = contentMarkerRegex.find(trimmed)
        if (contentMatch != null) {
            val body = contentMatch.groupValues[1].trim()
                .removeSuffixNamedClause()
            if (body.isNotEmpty()) {
                if (generativePrefixRegex.containsMatchIn(stripAccents(body))) {
                    generationTopic = body
                } else {
                    explicitContent = body
                }
            }
        }

        if (explicitContent == null && generationTopic == null) {
            val comAiMatch = Regex(
                "(?i)\\bcom\\s+((?:uma\\s+lista|um\\s+resumo|um\\s+texto|uma\\s+receita|um\\s+roteiro|uma\\s+historia|uma\\s+história|um\\s+poema|uma\\s+carta|um\\s+email|um\\s+e-mail|ideias|dicas)\\b.+)$"
            ).find(trimmed)
            if (comAiMatch != null) {
                generationTopic = comAiMatch.groupValues[1].trim().removeSuffixNamedClause()
            }
        }

        if (explicitContent == null && generationTopic == null) {
            val colonIdx = trimmed.indexOf(':')
            if (colonIdx > 0 && colonIdx < trimmed.length - 1) {
                val afterColon = trimmed.substring(colonIdx + 1).trim()
                if (afterColon.isNotEmpty()) {
                    if (generativePrefixRegex.containsMatchIn(stripAccents(afterColon))) {
                        generationTopic = afterColon
                    } else {
                        explicitContent = afterColon
                    }
                }
            }
        }

        if (explicitContent == null && generationTopic == null) {
            val aboutRegex = Regex(
                "(?i)\\b(?:sobre|falando\\s+sobre|resumindo|explicando)\\s+(.+)$"
            )
            aboutRegex.find(trimmed)?.let { match ->
                val topic = match.groupValues[1].trim().removeSuffixNamedClause()
                if (topic.isNotEmpty()) {
                    generationTopic = topic
                }
            }
        }

        val finalFileName = sanitizeFileName(
            candidate = rawName ?: deriveFileNameFromTopic(generationTopic, now),
            defaultExtension = defaultExtension
        )

        return CreateFileRequest(
            fileName = finalFileName,
            explicitContent = explicitContent,
            generationTopic = generationTopic
        )
    }

    private fun String.removeSuffixNamedClause(): String {
        return replace(
            Regex("(?i)\\s+(?:chamado|com\\s+o\\s+nome|nomeado)\\s+[\"“']?[\\p{L}0-9_\\-\\. ]{1,45}[\"”']?\\s*$"),
            ""
        ).trim()
    }

    private fun deriveFileNameFromTopic(topic: String?, now: Date): String {
        if (!topic.isNullOrBlank()) {
            val slug = stripAccents(topic.lowercase(ptBrLocale))
                .replace(Regex("[^a-z0-9\\s]"), " ")
                .trim()
                .split(Regex("\\s+"))
                .filter { it.length > 2 && it !in setOf("sobre", "para", "uma", "com", "lista", "resumo", "texto") }
                .take(3)
                .joinToString("_")
            if (slug.isNotEmpty()) {
                return slug
            }
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", ptBrLocale).format(now)
        return "nota_$stamp"
    }

    internal fun sanitizeFileName(candidate: String, defaultExtension: String = "txt"): String {
        val cleaned = candidate
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .replace(Regex("\\s+"), "_")
            .trim('_', '.', ' ')
            .ifBlank { "nota_eliza" }

        return if (cleaned.contains('.') && cleaned.substringAfterLast('.').length in 1..5) {
            cleaned
        } else {
            "$cleaned.$defaultExtension"
        }
    }

    private fun stripAccents(input: String): String {
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    }
}
