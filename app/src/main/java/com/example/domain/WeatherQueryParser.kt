package com.example.domain

import java.text.Normalizer
import java.util.Locale

data class WeatherQuery(
    val city: String?,
    val includeForecast: Boolean
)

object WeatherQueryParser {

    private val ptBrLocale = Locale.forLanguageTag("pt-BR")

    private val explicitWeatherTriggers = listOf(
        "previsao do tempo",
        "clima",
        "temperatura",
        "vai chover",
        "pode chover",
        "chovendo",
        "vai fazer calor",
        "vai fazer frio",
        "meteorologia",
        "sensacao termica",
        "umidade do ar"
    )

    private val excludedHardwareKeywords = listOf(
        "bateria",
        "processador",
        "cpu",
        "gpu",
        "celular",
        "aparelho",
        "dispositivo",
        "telefone",
        "notebook",
        "pc"
    )

    fun parse(rawMessage: String): WeatherQuery? {
        val trimmed = rawMessage.trim()
        if (trimmed.isEmpty()) return null
        val normalized = stripAccents(trimmed.lowercase(ptBrLocale))

        if (excludedHardwareKeywords.any { normalized.contains(it) }) {
            return null
        }

        val matchesExplicit = explicitWeatherTriggers.any { normalized.contains(it) }
        val matchesTempo = Regex(
            "(?:como\\s+(?:esta|ta|vai\\s+ficar)|qual\\s+(?:e\\s+o|o)|ver|verifique|me\\s+diga\\s+o)\\s+(?:o\\s+)?tempo\\b|" +
                "^tempo\\s+(?:hoje|agora|amanha|em|no|na|para)\\b|" +
                "\\bo\\s+tempo\\s+(?:hoje|agora|amanha|em|no|na|para)\\b"
        ).containsMatchIn(normalized)

        if (!matchesExplicit && !matchesTempo) {
            return null
        }

        val includeForecast = normalized.contains("amanha") ||
            normalized.contains("semana") ||
            normalized.contains("previsao") ||
            normalized.contains("proximos dias") ||
            normalized.contains("depois")

        val city = extractCity(trimmed)
        return WeatherQuery(city = city, includeForecast = includeForecast)
    }

    private fun extractCity(original: String): String? {
        val primaryRegex = Regex(
            "(?i)\\b(?:em|na|no|para|pra)\\s+([\\p{L}][\\p{L}\\s'\\-]{1,45}?)(?=\\s+(?:hoje|agora|amanha|amanhã|essa\\s+semana|nesta\\s+semana|atualmente)\\b|[?!.,;]|$)"
        )
        for (match in primaryRegex.findAll(original).toList().asReversed()) {
            cleanCityCandidate(match.groupValues[1])?.let { return it }
        }

        val secondaryRegex = Regex(
            "(?i)\\b(?:de|da|do)\\s+([\\p{L}][\\p{L}\\s'\\-]{1,45}?)(?=\\s+(?:hoje|agora|amanha|amanhã|essa\\s+semana|nesta\\s+semana|atualmente)\\b|[?!.,;]|$)"
        )
        for (match in secondaryRegex.findAll(original).toList().asReversed()) {
            cleanCityCandidate(match.groupValues[1])?.let { return it }
        }
        return null
    }

    private fun cleanCityCandidate(raw: String): String? {
        val cleaned = raw
            .replace(Regex("(?i)^(?:cidade\\s+(?:de|da|do)\\s+|regiao\\s+(?:de|da|do)\\s+)"), "")
            .replace(Regex("(?i)\\s+(?:hoje|agora|amanha|amanhã|por\\s+favor)$"), "")
            .trim()
            .trim(',', '.', '?', '!', ':', ';', ' ')

        if (cleaned.length < 2) return null
        val norm = stripAccents(cleaned.lowercase(ptBrLocale))
        val nonCityTokens = setOf(
            "tempo", "clima", "ar", "chuva", "sol", "calor", "frio",
            "hoje", "agora", "amanha", "semana", "aqui", "meu local",
            "minha localizacao", "minha cidade", "meu bairro", "minha regiao",
            "localizacao", "dispositivo", "fora", "rua", "internet"
        )
        if (norm in nonCityTokens || norm.startsWith("minha ") || norm.startsWith("meu ")) {
            return null
        }
        return cleaned
    }

    private fun stripAccents(input: String): String {
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    }
}
