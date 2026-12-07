package com.example.domain

import java.text.Normalizer
import java.util.Locale

sealed interface LearnedCommandIntent {
    data class Teach(
        val triggerPhrase: String,
        val targetCommand: String,
        val isExecutableCommand: Boolean
    ) : LearnedCommandIntent

    data object ListLearned : LearnedCommandIntent
    data class Forget(val triggerPhrase: String) : LearnedCommandIntent
    data object ForgetAll : LearnedCommandIntent
}

object LearnedCommandParser {

    private val ptBrLocale = Locale.forLanguageTag("pt-BR")

    private val replyConnectors = listOf(
        "responda que", "responda", "responder", "diga que", "diga",
        "fale que", "fale", "me diga", "me lembre que", "me lembre"
    )

    private val actionConnectors = listOf(
        "voce deve", "você deve", "deve", "e para", "é para",
        "faca", "faça", "execute", "entao", "então"
    )

    fun parse(rawMessage: String): LearnedCommandIntent? {
        val trimmed = rawMessage.trim()
        if (trimmed.isEmpty()) return null
        val normalized = stripAccents(trimmed.lowercase(ptBrLocale))

        // 1. List learned commands
        if (normalized in setOf(
                "comandos ensinados",
                "comandos aprendidos",
                "meus comandos",
                "listar comandos",
                "listar comandos aprendidos",
                "listar comandos ensinados",
                "o que voce aprendeu",
                "o que voce lembra",
                "quais comandos voce aprendeu",
                "quais comandos eu te ensinei",
                "quais comandos voce lembra"
            ) ||
            (normalized.contains("comandos") && (normalized.contains("ensinei") || normalized.contains("aprendeu") || normalized.contains("ensinados")))
        ) {
            return LearnedCommandIntent.ListLearned
        }

        // 2. Forget all
        if (normalized.contains("esquecer tudo") || normalized.contains("esqueca tudo") ||
            normalized.contains("apagar todos os comandos") || normalized.contains("limpar comandos aprendidos") ||
            normalized.contains("limpar comandos ensinados")
        ) {
            return LearnedCommandIntent.ForgetAll
        }

        // 3. Forget single command
        val forgetRegex = Regex(
            "(?i)^(?:esquecer|esqueça|esqueca|apagar|apague|remover|remova|deletar|delete)\\s+(?:o\\s+comando\\s+|comando\\s+|que\\s+)?(.+?)[.!?]*$"
        )
        forgetRegex.find(trimmed)?.let { match ->
            val target = match.groupValues[1].trim()
            val normTarget = stripAccents(target.lowercase(ptBrLocale))
            if (target.isNotEmpty() && normTarget != "historico" && !normTarget.contains("historico")) {
                return LearnedCommandIntent.Forget(target)
            }
        }

        // 4. Conditional trigger teaching:
        // e.g. "aprenda que quando eu disser modo trabalho você deve abrir Spotify"
        // or "quando eu falar hora do filme, diminua o volume"
        val conditionalRegex = Regex(
            "(?i)^(?:(?:aprenda|aprender|ensinar|lembre|lembre-se|lembrar)\\s+(?:que\\s+)?)?(?:quando|toda\\s+vez\\s+que|sempre\\s+que|se)\\s+(?:eu\\s+)?(?:disser|falar|pedir|escrever|digitar|chamar)\\s+(.+)$"
        )
        conditionalRegex.find(trimmed)?.let { match ->
            val rest = match.groupValues[1].trim()
            splitConditionalRest(rest)?.let { (trigger, target, isExec) ->
                return LearnedCommandIntent.Teach(
                    triggerPhrase = cleanTrigger(trigger),
                    targetCommand = target,
                    isExecutableCommand = isExec
                )
            }
        }

        // 5. Explicit macro syntax:
        // "ensinar comando: <trigger> -> <target>" / "cadastrar comando <trigger> = <target>"
        // "aprenda o comando <trigger> para <target>"
        val explicitArrowRegex = Regex(
            "(?i)^(?:ensinar|aprenda|aprender|cadastrar|registrar|criar|salvar)\\s+(?:o\\s+)?comando\\s*[:\\-]?\\s*(.+?)\\s*(?:->|=>|=|:)\\s*(.+)$"
        )
        explicitArrowRegex.find(trimmed)?.let { match ->
            val trigger = cleanTrigger(match.groupValues[1])
            val target = match.groupValues[2].trim().trimEnd('.', '!')
            if (trigger.isNotEmpty() && target.isNotEmpty()) {
                val isExec = looksExecutable(target)
                return LearnedCommandIntent.Teach(trigger, target, isExec)
            }
        }

        val explicitParaRegex = Regex(
            "(?i)^(?:ensinar|aprenda|aprender|cadastrar|salvar)\\s+(?:o\\s+)?comando\\s+(.+?)\\s+para\\s+(.+)$"
        )
        explicitParaRegex.find(trimmed)?.let { match ->
            val trigger = cleanTrigger(match.groupValues[1])
            val target = match.groupValues[2].trim().trimEnd('.', '!')
            if (trigger.isNotEmpty() && target.isNotEmpty()) {
                val isExec = looksExecutable(target)
                return LearnedCommandIntent.Teach(trigger, target, isExec)
            }
        }

        // 6. Fact / memory teaching:
        // e.g. "lembre que minha placa é ABC1234" or "aprenda que meu e-mail é paulo@x.com"
        val factRegex = Regex(
            "(?i)^(?:lembre|lembre-se|lembrar|aprenda|aprender|guarde|guardar|memorize|memorizar|anote)\\s+(?:que\\s+)?(.+?)\\s+(é|e|são|sao|fica|vale|significa)\\s+(.+)$"
        )
        factRegex.find(trimmed)?.let { match ->
            val rawSubject = cleanTrigger(match.groupValues[1])
                .replace(Regex("(?i)^(?:o|a|os|as)\\s+"), "")
                .trim()
            val verb = match.groupValues[2].trim()
            val value = match.groupValues[3].trim().trimEnd('.')
            if (rawSubject.isNotEmpty() && value.isNotEmpty()) {
                return LearnedCommandIntent.Teach(
                    triggerPhrase = rawSubject,
                    targetCommand = "Você me ensinou que $rawSubject $verb $value.",
                    isExecutableCommand = false
                )
            }
        }

        return null
    }

    private fun splitConditionalRest(rest: String): Triple<String, String, Boolean>? {
        val normRest = stripAccents(rest.lowercase(ptBrLocale))

        // First try explicit reply connectors ("responda", "diga", "fale", "me lembre")
        for (conn in replyConnectors) {
            val idx = findWordBoundaryIndex(normRest, conn)
            if (idx > 0) {
                val trigger = rest.substring(0, idx).trim()
                val afterConn = rest.substring(idx + conn.length)
                    .trim()
                    .trimStart(':', ',', '-', ' ')
                    .trim()
                if (trigger.isNotEmpty() && afterConn.isNotEmpty()) {
                    return Triple(trigger, afterConn, false)
                }
            }
        }

        // Next try action connectors ("você deve", "deve", "é para", "faça", "execute", "então")
        for (conn in actionConnectors) {
            val idx = findWordBoundaryIndex(normRest, conn)
            if (idx > 0) {
                val trigger = rest.substring(0, idx).trim()
                val afterConn = rest.substring(idx + conn.length)
                    .trim()
                    .trimStart(':', ',', '-', ' ')
                    .trim()
                if (trigger.isNotEmpty() && afterConn.isNotEmpty()) {
                    return Triple(trigger, afterConn, looksExecutable(afterConn))
                }
            }
        }

        // Next try comma / colon / arrow separator: "modo trabalho, abra o Spotify"
        val sepMatch = Regex("^(.+?)\\s*(?:->|=>|[:,])\\s*(.+)$").find(rest)
        if (sepMatch != null) {
            val trigger = sepMatch.groupValues[1].trim()
            val target = sepMatch.groupValues[2].trim()
            if (trigger.isNotEmpty() && target.isNotEmpty()) {
                return Triple(trigger, target, looksExecutable(target))
            }
        }

        // Finally try known verb boundary inside the phrase: "modo trabalho abrir Spotify"
        val verbBoundary = Regex(
            "(?i)^(.+?)\\s+((?:abrir|abra|iniciar|inicie|fechar|feche|diminuir|diminua|abaixar|abaixa|aumentar|aumenta|subir|sobe|silenciar|silencie|mutar|mute|colocar|coloque|mandar|manda|mande|enviar|envia|envie|pesquisar|pesquise|buscar|busque|calcular|status)\\b.+)$"
        ).find(rest)
        if (verbBoundary != null) {
            val trigger = verbBoundary.groupValues[1].trim()
            val target = verbBoundary.groupValues[2].trim()
            if (trigger.isNotEmpty() && target.isNotEmpty()) {
                return Triple(trigger, target, true)
            }
        }

        return null
    }

    private fun findWordBoundaryIndex(haystack: String, needle: String): Int {
        val pattern = Regex("(?i)(?:^|[\\s,;:])${Regex.escape(needle)}(?:[\\s,:;]|$)")
        val match = pattern.find(haystack) ?: return -1
        return haystack.indexOf(needle, startIndex = match.range.first, ignoreCase = true)
    }

    private fun looksExecutable(target: String): Boolean {
        return ElizaCommandEngine.tryHandleCommand(
            rawMessage = target,
            aiEnabled = false,
            isOnline = true
        ) != null
    }

    private fun cleanTrigger(raw: String): String {
        return raw.trim()
            .trim('"', '\'', '“', '”', ',', '.', ':', ';', ' ')
            .trim()
    }

    private fun stripAccents(input: String): String {
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    }
}
