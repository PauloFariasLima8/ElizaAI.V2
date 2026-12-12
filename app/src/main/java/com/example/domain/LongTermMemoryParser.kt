package com.example.domain

import java.text.Normalizer
import java.util.Locale

data class ExtractedPreference(
    val category: String,
    val key: String,
    val value: String
)

object LongTermMemoryParser {

    private val ptBrLocale = Locale.forLanguageTag("pt-BR")

    fun extractPreferenceOrProfile(rawMessage: String): ExtractedPreference? {
        val trimmed = rawMessage.trim()
        if (trimmed.isEmpty() || trimmed.endsWith("?")) return null
        val normalized = stripAccents(trimmed.lowercase(ptBrLocale))

        // Avoid capturing command-teaching statements as passive preferences
        if (normalized.contains("quando eu disser") || normalized.contains("quando eu falar") ||
            normalized.startsWith("ensinar comando") || normalized.startsWith("aprenda o comando")
        ) {
            return null
        }

        Regex(
            "(?i)^(?:meu nome [eé]|eu me chamo|me chamo|pode me chamar de|me chame de|lembre(?:\\s+que)?\\s+(?:o\\s+)?meu nome\\s*[eé:]?|guarde\\s+(?:o\\s+)?meu nome\\s*[eé:]?)\\s+([\\p{L}][\\p{L}\\s'-]{1,40})[.!]?$"
        )
            .find(trimmed)?.let { m ->
                val cleanName = m.groupValues[1].trim().trimEnd('.', '!', ',', ':')
                if (cleanName.length >= 2) {
                    return ExtractedPreference("Perfil", "Nome do usuário", cleanName)
                }
            }

        Regex("(?i)^(?:eu moro em|moro em|minha cidade [eé]|estou morando em)\\s+([\\p{L}\\s,'-]{2,45})[.!]?$")
            .find(trimmed)?.let { m ->
                return ExtractedPreference("Localização", "Cidade", m.groupValues[1].trim())
            }

        Regex("(?i)^(?:eu prefiro|prefiro sempre|minha preferencia [eé]|minha preferência [eé])\\s+(.{3,100})[.!]?$")
            .find(trimmed)?.let { m ->
                val valText = m.groupValues[1].trim()
                return ExtractedPreference("Preferência", "Preferência pessoal", valText)
            }

        Regex("(?i)^(?:eu gosto muito de|eu gosto de|adoro)\\s+(.{2,80})[.!]?$")
            .find(trimmed)?.let { m ->
                val valText = m.groupValues[1].trim()
                return ExtractedPreference("Interesse", "Gosto pessoal", valText)
            }

        Regex("(?i)^(?:salvar|guardar|registrar)\\s+(?:minha\\s+)?prefer[eê]ncia\\s*[:\\-]?\\s*(.+)$")
            .find(trimmed)?.let { m ->
                val body = m.groupValues[1].trim()
                val eq = body.split(':', '=', limit = 2)
                return if (eq.size == 2 && eq[0].isNotBlank() && eq[1].isNotBlank()) {
                    ExtractedPreference("Preferência", eq[0].trim(), eq[1].trim())
                } else {
                    ExtractedPreference("Preferência", "Preferência", body)
                }
            }

        return null
    }

    private fun stripAccents(input: String): String {
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    }
}
