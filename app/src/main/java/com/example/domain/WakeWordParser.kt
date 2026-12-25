package com.example.domain

import java.text.Normalizer
import java.util.Locale

sealed interface WakeWordMatch {
    data object None : WakeWordMatch
    data object WakeOnly : WakeWordMatch
    data class Command(val commandText: String) : WakeWordMatch
}

object WakeWordParser {

    private val ptBrLocale = Locale.forLanguageTag("pt-BR")

    private val wakePrefixRegex = Regex(
        pattern = "^(?:(?:ei|oi|ola|ok|hey|fala|alo|e\\s+ai|bom\\s+dia|boa\\s+tarde|boa\\s+noite|escuta|escuta\\s+aqui|o|a)[,\\s]+)?(?:eliza|elisa|elissa|elyza|iliza|ilisa|heliza|helisa|aliza|alisa|e\\s+liza|e\\s+lisa|jarvis)\\b[\\s,.:;!?-]*(.*)$",
        options = setOf(RegexOption.IGNORE_CASE)
    )

    private val greetedLizaRegex = Regex(
        pattern = "^(?:(?:ei|oi|ola|ok|hey|fala|alo|e\\s+ai)[,\\s]+)?(?:liza|lisa)\\b[\\s,.:;!?-]*(.*)$",
        options = setOf(RegexOption.IGNORE_CASE)
    )

    private val callPhraseRegex = Regex(
        pattern = "^(?:quero\\s+falar\\s+com\\s+a|chamar\\s+a|falar\\s+com\\s+a|chama\\s+a)\\s+(?:eliza|elisa|heliza|jarvis)\\b[\\s,.:;!?-]*(.*)$",
        options = setOf(RegexOption.IGNORE_CASE)
    )

    private val trailingWakeRegex = Regex(
        pattern = "^(.+?)[\\s,.:;!?-]+(?:ei|oi|ola)?[\\s,]*(?:eliza|elisa|heliza|helisa|jarvis)[\\s,.!?]*$",
        options = setOf(RegexOption.IGNORE_CASE)
    )

    fun parse(transcript: String): WakeWordMatch {
        val clean = transcript.trim()
        if (clean.isEmpty()) return WakeWordMatch.None

        val normalized = stripAccents(clean)

        val prefixMatch = wakePrefixRegex.find(normalized)
            ?: greetedLizaRegex.find(normalized)
            ?: callPhraseRegex.find(normalized)

        if (prefixMatch != null) {
            val remainderStartInNormalized = prefixMatch.groups[1]?.range?.first ?: normalized.length
            val rawRemainder = extractMatchingTail(clean, remainderStartInNormalized)
                .trim()
                .trimStart(',', '.', ':', ';', '!', '?', '-', ' ')
                .trim()

            return classifyRemainder(rawRemainder)
        }

        val trailingMatch = trailingWakeRegex.find(normalized)
        if (trailingMatch != null) {
            val cmdEnd = trailingMatch.groups[1]?.range?.last?.plus(1) ?: 0
            val rawCommand = clean.take(cmdEnd.coerceAtMost(clean.length))
                .trim()
                .trimEnd(',', '.', ':', ';', '!', '?', '-', ' ')
                .trim()
            return if (rawCommand.isEmpty()) {
                WakeWordMatch.WakeOnly
            } else {
                WakeWordMatch.Command(rawCommand)
            }
        }

        return WakeWordMatch.None
    }

    private fun classifyRemainder(rawRemainder: String): WakeWordMatch {
        if (rawRemainder.isEmpty()) return WakeWordMatch.WakeOnly
        val normRemainder = stripAccents(rawRemainder).lowercase(ptBrLocale)
        return if (normRemainder in setOf(
                "por favor",
                "pfv",
                "senhora",
                "assistente",
                "esta ai",
                "ta ai",
                "voce esta ai",
                "pode ouvir",
                "me escuta",
                "acorda"
            )
        ) {
            WakeWordMatch.WakeOnly
        } else {
            WakeWordMatch.Command(rawRemainder)
        }
    }

    private fun stripAccents(input: String): String {
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    }

    private fun extractMatchingTail(original: String, normalizedStart: Int): String {
        if (normalizedStart >= original.length) return ""
        return original.substring(normalizedStart.coerceAtLeast(0))
    }
}
