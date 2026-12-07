package com.example.domain

import com.example.system.VolumeAction
import com.example.system.VolumeStream
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface ElizaAction {
    data class OpenUrl(val url: String, val label: String) : ElizaAction
    data class LaunchApp(val appName: String) : ElizaAction
    data class CloseApp(val appName: String) : ElizaAction
    data class AdjustVolume(val stream: VolumeStream, val action: VolumeAction) : ElizaAction
    data class SendWhatsApp(val recipient: String?, val message: String?) : ElizaAction
    data object MinimizeSelf : ElizaAction
    data object GoHome : ElizaAction
    data object OpenCalculator : ElizaAction
    data object ClearHistory : ElizaAction
    data object PickDocument : ElizaAction
    data object PickImage : ElizaAction
    data object PickFolder : ElizaAction
    data object PickVideo : ElizaAction
    data object SystemDiagnostics : ElizaAction
    data class CheckWeather(val city: String?, val includeForecast: Boolean) : ElizaAction
    data class CreateFile(
        val fileName: String,
        val explicitContent: String?,
        val generationTopic: String?
    ) : ElizaAction
    data class ToggleFlashlight(val enable: Boolean) : ElizaAction
    data class SetAlarm(val hour: Int, val minute: Int) : ElizaAction
    data class StartTimer(val seconds: Int) : ElizaAction
    data class DialPhone(val number: String?) : ElizaAction
    data class ControlSmartDevice(val deviceQuery: String, val turnOn: Boolean) : ElizaAction
    data object OpenControlCenter : ElizaAction
    data class AddCalendarEvent(val title: String, val location: String?) : ElizaAction
    data class AddTask(val title: String) : ElizaAction
    data class NavigateGps(val destination: String) : ElizaAction
    data class PlayMusic(val query: String) : ElizaAction
    data class TranslateQuery(val text: String, val targetLanguage: String) : ElizaAction
    data class LogHealth(val logType: String, val summary: String, val value: Float) : ElizaAction
    data class ToggleFocusMode(val enable: Boolean, val minutes: Int) : ElizaAction
}

fun ElizaAction?.isSensitiveAction(): Boolean = when (this) {
    is ElizaAction.SendWhatsApp,
    is ElizaAction.CreateFile,
    is ElizaAction.ClearHistory,
    is ElizaAction.DialPhone,
    is ElizaAction.ControlSmartDevice -> true
    else -> false
}

data class CommandResult(
    val responseText: String,
    val action: ElizaAction? = null,
    val autoLaunchWhenOnlineOnly: Boolean = false
)

object ElizaCommandEngine {

    private val ptBrLocale = Locale.forLanguageTag("pt-BR")

    fun tryHandleCommand(
        rawMessage: String,
        aiEnabled: Boolean,
        isOnline: Boolean = true,
        hasAttachedFile: Boolean = false,
        now: Date = Date()
    ): CommandResult? {
        val trimmed = rawMessage.trim()
        val normalized = stripAccents(trimmed.lowercase(ptBrLocale))

        if (hasAttachedFile) {
            return null
        }

        // 1. Greetings & Jarvis identity/help (100% offline capable)
        if (isGreeting(normalized)) {
            return CommandResult(
                responseText = if (isOnline) {
                    "Olá, senhor. Eu sou a Eliza, todos os sistemas estão online. Em que posso ajudar?"
                } else {
                    "Olá, senhor. Operando em modo offline no momento, mas pronta para controlar volume, abrir aplicativos, enviar mensagens no WhatsApp, ler arquivos e calcular."
                }
            )
        }

        if (normalized.contains("quem e voce") || normalized.contains("voce e o jarvis")) {
            return CommandResult(
                responseText = "Sou a Eliza, sua assistente pessoal no estilo Jarvis. Posso ajustar o volume do dispositivo, abrir apps, preparar mensagens no WhatsApp, pesquisar na internet, ler seus arquivos locais e conversar por voz mesmo offline."
            )
        }

        if (normalized == "obrigado" || normalized == "obrigada" || normalized == "valeu" ||
            normalized.contains("obrigado eliza") || normalized.contains("obrigado jarvis")
        ) {
            return CommandResult(responseText = "À disposição, senhor. É sempre um prazer ajudar.")
        }

        if (normalized == "ajuda" || normalized == "comandos" || normalized.contains("o que voce faz")) {
            return CommandResult(
                responseText = "Posso ajustar o volume (\"diminuir o volume\", \"volume em 50%\"), preparar mensagens no WhatsApp (\"mandar mensagem no WhatsApp para João dizendo oi\"), abrir apps (\"abrir WhatsApp\"), fechar ou gerenciar apps (\"fechar WhatsApp\", \"fechar Eliza\"), ler arquivos e pesquisar na internet."
            )
        }

        // 2. Device Volume Control (100% offline capable)
        tryParseVolumeCommand(normalized)?.let { return it }

        // 3. WhatsApp Messaging (before LaunchApp so "abrir whatsapp e mandar..." or "mandar mensagem no whatsapp..." works)
        tryParseWhatsAppCommand(trimmed, normalized)?.let { return it }

        // 4. Close App / Minimize Self / Home Screen (100% offline capable)
        tryParseCloseOrMinimizeCommand(trimmed, normalized)?.let { return it }

        // 5. Device Diagnostics (100% offline capable)
        if (normalized.contains("status do sistema") || normalized.contains("diagnostico") ||
            normalized.contains("nivel de bateria") || normalized == "bateria" ||
            normalized == "status" || normalized == "memoria" || normalized == "armazenamento"
        ) {
            return CommandResult(
                responseText = "Executando diagnóstico completo do dispositivo.",
                action = ElizaAction.SystemDiagnostics
            )
        }

        // 5b. Live Weather & Forecast (Open-Meteo + Device/IP location)
        WeatherQueryParser.parse(trimmed)?.let { weatherQuery ->
            val cityLabel = weatherQuery.city
            return if (!isOnline) {
                val queryText = if (cityLabel != null) "clima $cityLabel" else "clima hoje"
                val encoded = URLEncoder.encode(queryText, StandardCharsets.UTF_8.name())
                CommandResult(
                    responseText = "Estou offline no momento e preciso de conexão com a internet para consultar o clima atualizado.",
                    action = ElizaAction.OpenUrl(
                        "https://www.google.com/search?q=$encoded",
                        "Ver previsão quando online"
                    ),
                    autoLaunchWhenOnlineOnly = true
                )
            } else {
                CommandResult(
                    responseText = if (cityLabel != null) {
                        "Consultando o clima para $cityLabel."
                    } else {
                        "Consultando o clima para a sua região."
                    },
                    action = ElizaAction.CheckWeather(
                        city = cityLabel,
                        includeForecast = weatherQuery.includeForecast
                    )
                )
            }
        }

        // 6. Offline Math evaluation
        OfflineMathEvaluator.tryEvaluate(trimmed)?.let { mathResult ->
            return CommandResult(responseText = "O resultado é $mathResult.")
        }

        // 7a. Device File Creation (100% offline capable for explicit content, AI-assisted for topics)
        CreateFileParser.parse(trimmed, now = now)?.let { req ->
            return CommandResult(
                responseText = "Criando o arquivo \"${req.fileName}\".",
                action = ElizaAction.CreateFile(
                    fileName = req.fileName,
                    explicitContent = req.explicitContent,
                    generationTopic = req.generationTopic
                )
            )
        }

        // 7b. Device File Access (100% offline capable)
        if (normalized.contains("abrir arquivo") || normalized.contains("abra um arquivo") ||
            normalized.contains("ler arquivo") || normalized.contains("escolher arquivo") ||
            normalized.contains("anexar arquivo") || normalized.contains("analisar arquivo")
        ) {
            return CommandResult(
                responseText = "Abrindo o seletor de arquivos do dispositivo.",
                action = ElizaAction.PickDocument
            )
        }

        if (normalized.contains("analisar video") || normalized.contains("abrir video") ||
            normalized.contains("escolher video") || normalized.contains("analisar um video")
        ) {
            return CommandResult(
                responseText = "Abrindo a galeria de vídeos para análise multimodal.",
                action = ElizaAction.PickVideo
            )
        }

        if (normalized.contains("abrir imagem") || normalized.contains("escolher foto") ||
            normalized.contains("abrir foto") || normalized.contains("analisar imagem") ||
            normalized.contains("analisar foto") || normalized.contains("analisar tela") ||
            normalized.contains("captura de tela") || normalized.contains("analisar print")
        ) {
            return CommandResult(
                responseText = "Selecione a imagem ou captura de tela para análise.",
                action = ElizaAction.PickImage
            )
        }

        // 7c. Device Hardware, Timer, Alarm, Dialer, Control Center & Smart Home (IoT)
        if (normalized.contains("lanterna")) {
            val turnOff = normalized.contains("desligar") || normalized.contains("apagar") || normalized.contains("desativar")
            return CommandResult(
                responseText = if (turnOff) "Desligando a lanterna." else "Ligando a lanterna.",
                action = ElizaAction.ToggleFlashlight(enable = !turnOff)
            )
        }

        if (normalized.contains("abrir privacidade") || normalized.contains("controle de permissoes") ||
            normalized.contains("central de privacidade") || normalized.contains("configurar seguranca") ||
            normalized.contains("configurar biometria") || normalized.contains("casa inteligente") ||
            normalized.contains("agentes autonomos") || normalized.contains("memoria de longo prazo") ||
            normalized.contains("central eliza")
        ) {
            return CommandResult(
                responseText = "Abrindo a Central de Privacidade, Segurança, Memória e Automações.",
                action = ElizaAction.OpenControlCenter
            )
        }

        Regex("(?i)^(?:definir|colocar|criar|marcar|programar)\\s+(?:um\\s+)?alarme\\s+(?:para\\s+as?|as?)?\\s*(\\d{1,2})(?:[:h](\\d{2}))?")
            .find(normalized)?.let { m ->
                val hour = m.groupValues[1].toIntOrNull()
                val minute = m.groupValues[2].toIntOrNull() ?: 0
                if (hour != null && hour in 0..23 && minute in 0..59) {
                    return CommandResult(
                        responseText = String.format("Programando alarme para %02d:%02d.", hour, minute),
                        action = ElizaAction.SetAlarm(hour, minute)
                    )
                }
            }

        Regex("(?i)(?:timer|temporizador|cronometro|contar)\\s+(?:de\\s+|para\\s+)?(\\d{1,4})\\s*(hora|horas|h|minuto|minutos|min|segundo|segundos|seg|s)\\b")
            .find(normalized)?.let { m ->
                val amount = m.groupValues[1].toIntOrNull()
                val unit = m.groupValues[2].lowercase(ptBrLocale)
                if (amount != null && amount > 0) {
                    val secs = when {
                        unit.startsWith("h") -> amount * 3600
                        unit.startsWith("m") -> amount * 60
                        else -> amount
                    }
                    return CommandResult(
                        responseText = "Iniciando temporizador.",
                        action = ElizaAction.StartTimer(secs)
                    )
                }
            }

        if (normalized.startsWith("ligar para ") || normalized.startsWith("discar ") ||
            normalized == "abrir telefone" || normalized == "abrir discador"
        ) {
            val number = trimmed.filter { it.isDigit() || it == '+' }.ifBlank { null }
            return CommandResult(
                responseText = "Abrindo o discador do dispositivo.",
                action = ElizaAction.DialPhone(number)
            )
        }

        Regex("(?i)^(?:ligar|ligue|acender|acenda|ativar|ative|desligar|desligue|apagar|apague|desativar|desative)\\s+(?:o\\s+|a\\s+|os\\s+|as\\s+)?(.+)$")
            .find(trimmed)?.let { m ->
                val verb = stripAccents(trimmed.substringBefore(' ').lowercase(ptBrLocale))
                val target = m.groupValues[1].trim()
                val normTarget = stripAccents(target.lowercase(ptBrLocale))
                if (normTarget.isNotEmpty() && !normTarget.startsWith("para ") && !normTarget.startsWith("modo") && !normTarget.startsWith("foco")) {
                    val turnOn = verb in setOf("ligar", "ligue", "acender", "acenda", "ativar", "ative")
                    return CommandResult(
                        responseText = "Acionando dispositivo inteligente \"$target\".",
                        action = ElizaAction.ControlSmartDevice(deviceQuery = target, turnOn = turnOn)
                    )
                }
            }

        if (normalized.contains("abrir pasta") || normalized.contains("escolher pasta") ||
            normalized.contains("listar arquivos") || normalized.contains("acessar pasta") ||
            normalized.contains("arquivos do dispositivo")
        ) {
            return CommandResult(
                responseText = "Selecione a pasta do dispositivo que deseja listar.",
                action = ElizaAction.PickFolder
            )
        }

        // 7d. Productivity, Navigation, Music, Health & Focus Mode
        Regex("(?i)^(?:agendar\\s+evento|criar\\s+compromisso|marcar|adicionar\\s+ao\\s+calendario)\\s+(?:evento\\s+)?(.+)$")
            .find(trimmed)?.let { m ->
                val title = m.groupValues[1].trim()
                return CommandResult(
                    responseText = "Abrindo calendário para agendar \"$title\".",
                    action = ElizaAction.AddCalendarEvent(title, null)
                )
            }

        Regex("(?i)^(?:adicionar\\s+tarefa|criar\\s+tarefa|anotar\\s+tarefa|tarefa)\\s+(?:de\\s+|para\\s+)?(.+)$")
            .find(trimmed)?.let { m ->
                val title = m.groupValues[1].trim()
                return CommandResult(
                    responseText = "Adicionando tarefa \"$title\".",
                    action = ElizaAction.AddTask(title)
                )
            }

        Regex("(?i)^(?:navegar\\s+para|como\\s+chegar\\s+em|gps\\s+para|traçar\\s+rota\\s+para)\\s+(.+)$")
            .find(trimmed)?.let { m ->
                val dest = m.groupValues[1].trim()
                return CommandResult(
                    responseText = "Buscando rota GPS para \"$dest\".",
                    action = ElizaAction.NavigateGps(dest)
                )
            }

        Regex("(?i)^(?:tocar\\s+m[uú]sica|tocar|ouvir\\s+som|tocar\\s+no\\s+spotify)\\s+(?:de\\s+|sobre\\s+|por\\s+)?(.+)$")
            .find(trimmed)?.let { m ->
                val query = m.groupValues[1].trim()
                return CommandResult(
                    responseText = "Iniciando reprodução de \"$query\".",
                    action = ElizaAction.PlayMusic(query)
                )
            }

        Regex("(?i)^(?:traduzir|tradução)\\s+(?:do\\s+texto\\s+)?(.+?)\\s+(?:para|em)\\s+([\\p{L}]+)$")
            .find(trimmed)?.let { m ->
                val text = m.groupValues[1].trim()
                val lang = m.groupValues[2].trim()
                return CommandResult(
                    responseText = "Traduzindo para $lang.",
                    action = ElizaAction.TranslateQuery(text, lang)
                )
            }

        Regex("(?i)^(?:registrar\\s+(?:sa[uú]de|agua|peso|treino)|marcar\\s+agua)\\s+(?:de\\s+)?(.+)$")
            .find(trimmed)?.let { m ->
                val details = m.groupValues[1].trim()
                return CommandResult(
                    responseText = "Registrando: $details.",
                    action = ElizaAction.LogHealth("Saúde", details, 1f)
                )
            }

        if (normalized.contains("modo foco") || normalized.contains("silenciar notificacoes")) {
            val turnOff = normalized.contains("desligar") || normalized.contains("desativar")
            return CommandResult(
                responseText = if (turnOff) "Modo foco desativado." else "Modo foco ativado. Notificações irrelevantes silenciadas.",
                action = ElizaAction.ToggleFocusMode(enable = !turnOff, minutes = 30)
            )
        }

        // 8. Clock & Calendar (100% offline capable)
        if (normalized.contains("que horas") || normalized == "hora" ||
            normalized == "horas" || normalized.contains("hora atual")
        ) {
            val timeStr = SimpleDateFormat("HH:mm", ptBrLocale).format(now)
            return CommandResult(responseText = "Agora são $timeStr.")
        }

        if (normalized.contains("que dia") || normalized == "data" ||
            normalized.contains("data de hoje")
        ) {
            val dateStr = SimpleDateFormat("EEEE, d 'de' MMMM 'de' yyyy", ptBrLocale).format(now)
            return CommandResult(responseText = "Hoje é $dateStr.")
        }

        if (normalized.contains("limpar historico")) {
            return CommandResult(
                responseText = "Certo, limpando seu histórico local de conversas.",
                action = ElizaAction.ClearHistory
            )
        }

        // 9. Internet Search (Google / YouTube / Wikipedia)
        if (normalized.contains("wikipedia")) {
            val topic = trimmed
                .replace(Regex("(?i)wikip[eé]dia"), "")
                .replace(Regex("(?i)^\\s*(pesquisar|pesquise|buscar|sobre|na|no)\\s+"), "")
                .trim()
                .ifBlank { trimmed }
            val encoded = URLEncoder.encode(topic, StandardCharsets.UTF_8.name())
            val url = "https://pt.wikipedia.org/wiki/Special:Search?search=$encoded"
            return CommandResult(
                responseText = if (isOnline) {
                    "Pesquisando \"$topic\" na Wikipédia."
                } else {
                    "Sem conexão no momento. Quando estiver online, toque no botão abaixo para abrir \"$topic\" na Wikipédia."
                },
                action = ElizaAction.OpenUrl(url, "Ver na Wikipédia"),
                autoLaunchWhenOnlineOnly = true
            )
        }

        val youtubeSearchRegex = Regex(
            "(?i)^(?:pesquisar|pesquise|buscar|busque|procurar|procure)\\s+no\\s+youtube\\s+(?:por\\s+|sobre\\s+)?(.+)$"
        )
        youtubeSearchRegex.find(trimmed)?.let { match ->
            val query = match.groupValues[1].trim()
            val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
            val url = "https://www.youtube.com/results?search_query=$encoded"
            return CommandResult(
                responseText = if (isOnline) {
                    "Buscando \"$query\" no YouTube."
                } else {
                    "Você está offline. Deixei o link pronto para buscar \"$query\" no YouTube assim que a rede voltar."
                },
                action = ElizaAction.OpenUrl(url, "Buscar no YouTube"),
                autoLaunchWhenOnlineOnly = true
            )
        }

        // If user explicitly asks Eliza to research and answer ("pesquise e me diga", "pesquise e responda"),
        // let Gemini + InternetLookupService answer directly in chat when AI & internet are active.
        if (aiEnabled && isOnline && Regex(
                "(?i)^(?:pesquise|pesquisar|busque|buscar|procure|procurar)\\s+(?:na\\s+internet\\s+|na\\s+web\\s+|no\\s+google\\s+)?e\\s+(?:me\\s+diga|me\\s+responda|responda|explique|resuma)\\b"
            ).containsMatchIn(normalized)
        ) {
            return null
        }

        val webSearchRegex = Regex(
            "(?i)^(?:pesquise|pesquisar|buscar|busque|procure|procurar|google)(?:\\s+na\\s+internet|\\s+na\\s+web|\\s+no\\s+google)?(?:\\s+por|\\s+sobre)?\\s+(.+)$"
        )
        webSearchRegex.find(trimmed)?.let { match ->
            val query = match.groupValues[1].trim()
            val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
            val url = "https://www.google.com/search?q=$encoded"
            return CommandResult(
                responseText = if (isOnline) {
                    "Pesquisando na internet por \"$query\"."
                } else {
                    "Você está offline no momento. Assim que a conexão voltar, toque abaixo para abrir a busca por \"$query\"."
                },
                action = ElizaAction.OpenUrl(url, "Pesquisar no Google"),
                autoLaunchWhenOnlineOnly = true
            )
        }

        if (normalized == "pesquisar na internet" || normalized == "pesquise na internet" ||
            normalized == "abra o google" || normalized == "abrir google" || normalized == "abrir o google"
        ) {
            return CommandResult(
                responseText = if (isOnline) {
                    "Abrindo o Google para pesquisa."
                } else {
                    "Sem internet no momento. O atalho do Google está pronto abaixo para quando reconectar."
                },
                action = ElizaAction.OpenUrl("https://www.google.com", "Abrir Google"),
                autoLaunchWhenOnlineOnly = true
            )
        }

        // 10. Launch any requested Android app or system tool (100% offline capable!)
        val launchRegex = Regex(
            "(?i)^(?:abrir|abra|iniciar|inicie|executar|execute|rodar|rode|lancar|lançar)\\s+(?:o\\s+|a\\s+|app\\s+|aplicativo\\s+)*(.+)$"
        )
        launchRegex.find(trimmed)?.let { match ->
            val targetApp = match.groupValues[1].trim()
            if (targetApp.equals("calculadora", ignoreCase = true)) {
                return CommandResult(
                    responseText = "Abrindo a calculadora do dispositivo.",
                    action = ElizaAction.OpenCalculator
                )
            }
            return CommandResult(
                responseText = "Iniciando $targetApp.",
                action = ElizaAction.LaunchApp(targetApp)
            )
        }

        if (normalized == "calculadora") {
            return CommandResult(
                responseText = "Abrindo a calculadora do dispositivo.",
                action = ElizaAction.OpenCalculator
            )
        }

        // 11. When AI is disabled OR device is offline, handle gracefully without failing!
        if (!aiEnabled || !isOnline) {
            val encoded = URLEncoder.encode(trimmed, StandardCharsets.UTF_8.name())
            return CommandResult(
                responseText = if (!isOnline) {
                    "Estou operando offline no momento e não consigo consultar o Gemini para \"$trimmed\". Posso ajustar volume, abrir apps, calcular, ler arquivos ou verificar o status do sistema."
                } else {
                    "Modo comandos ativo. Pesquisando \"$trimmed\" no Google."
                },
                action = ElizaAction.OpenUrl(
                    "https://www.google.com/search?q=$encoded",
                    "Pesquisar no Google"
                ),
                autoLaunchWhenOnlineOnly = true
            )
        }

        return null
    }

    private fun tryParseVolumeCommand(normalized: String): CommandResult? {
        val mentionsVolume = normalized.contains("volume") ||
            normalized.contains("som do aparelho") ||
            normalized.contains("som do dispositivo") ||
            normalized in setOf("mutar", "silenciar", "desmutar", "tirar do mudo") ||
            normalized.startsWith("mutar ") ||
            normalized.startsWith("silenciar ")

        if (!mentionsVolume) return null

        val stream = when {
            normalized.contains("alarme") || normalized.contains("despertador") -> VolumeStream.ALARM
            normalized.contains("toque") || normalized.contains("chamada") || normalized.contains("telefone") -> VolumeStream.RING
            normalized.contains("notificac") -> VolumeStream.NOTIFICATION
            else -> VolumeStream.MEDIA
        }

        val percentMatch = Regex("(?:volume|em|no|para|a)\\s*(\\d{1,3})\\s*%?").find(normalized)
        val action: VolumeAction? = when {
            normalized.contains("maximo") || normalized.contains("no talo") ||
                normalized.contains("volume total") || normalized.contains("volume 100") -> VolumeAction.Max

            normalized.contains("mutar") || normalized.contains("silenciar") ||
                normalized.contains("mudo") && !normalized.contains("tirar") ||
                normalized.contains("zerar") || normalized.contains("volume minimo") ||
                normalized.contains("volume no minimo") || normalized.contains("volume em 0") -> VolumeAction.Mute

            normalized.contains("desmutar") || normalized.contains("tirar do mudo") ||
                normalized.contains("ativar o som") || normalized.contains("reativar o volume") -> VolumeAction.Unmute

            percentMatch != null -> {
                val pct = percentMatch.groupValues[1].toIntOrNull()?.coerceIn(0, 100)
                if (pct != null) VolumeAction.SetPercent(pct) else null
            }

            normalized.contains("diminu") || normalized.contains("abaix") ||
                normalized.contains("baix") || normalized.contains("reduz") ||
                normalized.contains("menos volume") || normalized.contains("volume baixo") ||
                normalized.contains("para baixo") -> VolumeAction.Down

            normalized.contains("aument") || normalized.contains("subir") ||
                normalized.contains("sobe") || normalized.contains("elev") ||
                normalized.contains("mais volume") || normalized.contains("volume alto") ||
                normalized.contains("para cima") -> VolumeAction.Up

            else -> null
        }

        action ?: return null
        return CommandResult(
            responseText = "Ajustando o volume do dispositivo.",
            action = ElizaAction.AdjustVolume(stream = stream, action = action)
        )
    }

    private fun tryParseWhatsAppCommand(trimmed: String, normalized: String): CommandResult? {
        val mentionsWhatsApp = normalized.contains("whatsapp") ||
            normalized.contains("whats") ||
            Regex("\\bzap\\b").containsMatchIn(normalized)

        val mentionsSend = normalized.contains("mandar") ||
            normalized.contains("manda") ||
            normalized.contains("mande") ||
            normalized.contains("enviar") ||
            normalized.contains("envia") ||
            normalized.contains("envie") ||
            normalized.contains("escrever") ||
            normalized.contains("escreva") ||
            normalized.contains("mensagem") ||
            normalized.contains("recado")

        if (!mentionsWhatsApp || !mentionsSend) return null

        // Clean helper phrase parts on original text while keeping message case intact
        val cleaned = trimmed
            .replace(Regex("(?i)\\b(?:pelo|no|via|usando\\s+o|com\\s+o)\\s+(?:whatsapp|whats|zap)\\b"), " ")
            .replace(Regex("(?i)^(?:por\\s+favor\\s+)?(?:voce\\s+pode\\s+|pode\\s+|consegue\\s+)?(?:mandar|manda|mande|enviar|envia|envie|escrever|escreva)\\s+(?:uma\\s+|um\\s+)?(?:mensagem|recado|whatsapp|whats|zap)\\s*"), "")
            .replace(Regex("\\s+"), " ")
            .trim()

        var recipient: String? = null
        var message: String? = null

        val messageMarkerRegex = Regex(
            "(?i)\\b(?:dizendo\\s+que|dizendo|falando\\s+que|falando|com\\s+a\\s+mensagem|com\\s+o\\s+texto|escrito)\\b\\s*[:,-]?\\s*(.+)$"
        )
        val colonIndex = cleaned.indexOf(':')

        val beforeMessage: String
        val msgMatch = messageMarkerRegex.find(cleaned)
        if (msgMatch != null) {
            message = msgMatch.groupValues[1].trim().ifBlank { null }
            beforeMessage = cleaned.substring(0, msgMatch.range.first).trim()
        } else if (colonIndex >= 0) {
            beforeMessage = cleaned.substring(0, colonIndex).trim()
            message = cleaned.substring(colonIndex + 1).trim().ifBlank { null }
        } else {
            beforeMessage = cleaned
        }

        val recipientMatch = Regex("(?i)^(?:para|pra|pro)\\s+(?:o\\s+|a\\s+)?(.+)$")
            .find(beforeMessage)
        val rawRecipient = (recipientMatch?.groupValues?.get(1) ?: beforeMessage)
            .trim()
            .trimEnd(',', '.', ';', ':')
            .trim()

        if (rawRecipient.isNotEmpty()) {
            val normRec = stripAccents(rawRecipient.lowercase(ptBrLocale))
            if (normRec !in setOf("alguem", "uma pessoa", "um contato", "contato", "pessoa")) {
                recipient = rawRecipient
            }
        }

        return CommandResult(
            responseText = "Preparando sua mensagem no WhatsApp.",
            action = ElizaAction.SendWhatsApp(recipient = recipient, message = message)
        )
    }

    private fun tryParseCloseOrMinimizeCommand(trimmed: String, normalized: String): CommandResult? {
        val selfKeywords = setOf(
            "fechar eliza", "feche a eliza", "fechar a eliza", "fechar assistente",
            "minimizar eliza", "minimizar", "sair da eliza", "fechar voce"
        )
        if (normalized in selfKeywords) {
            return CommandResult(
                responseText = "Certo, senhor. Minimizando a tela.",
                action = ElizaAction.MinimizeSelf
            )
        }

        if (normalized == "ir para tela inicial" || normalized == "voltar para tela inicial" ||
            normalized == "tela inicial" || normalized == "ir para home"
        ) {
            return CommandResult(
                responseText = "Voltando para a tela inicial.",
                action = ElizaAction.GoHome
            )
        }

        val genericCloseAll = setOf(
            "fechar apps", "fechar aplicativos", "fechar os apps", "fechar os aplicativos",
            "fechar todos os apps", "fechar todos os aplicativos", "fechar app", "fechar aplicativo"
        )
        if (normalized in genericCloseAll) {
            return CommandResult(
                responseText = "Por segurança do Android, nenhum aplicativo de terceiros pode encerrar outros apps em segundo plano diretamente. Voltei à tela inicial — diga o nome de um app específico (ex: \"fechar WhatsApp\") para eu abrir a tela de Forçar parada dele.",
                action = ElizaAction.GoHome
            )
        }

        val closeAppRegex = Regex(
            "(?i)^(?:fechar|feche|encerrar|encerre|parar|pare|finalizar|finalize)\\s+(?:o\\s+|a\\s+|app\\s+|aplicativo\\s+)*(.+)$"
        )
        closeAppRegex.find(trimmed)?.let { match ->
            val targetApp = match.groupValues[1].trim()
            val normTarget = stripAccents(targetApp.lowercase(ptBrLocale))
            if (normTarget in setOf("eliza", "elisa", "a eliza", "assistente", "app", "aplicativo")) {
                return CommandResult(
                    responseText = "Minimizando a Eliza.",
                    action = ElizaAction.MinimizeSelf
                )
            }
            return CommandResult(
                responseText = "Abrindo as informações de $targetApp para forçar parada.",
                action = ElizaAction.CloseApp(targetApp)
            )
        }

        return null
    }

    private fun isGreeting(normalized: String): Boolean {
        val exactGreetings = setOf(
            "oi", "ola", "ei eliza", "oi eliza", "ola eliza",
            "ei jarvis", "oi jarvis", "ola jarvis", "jarvis", "eliza",
            "bom dia", "boa tarde", "boa noite"
        )
        if (normalized in exactGreetings) return true
        return Regex("^(oi|ola)\\b").containsMatchIn(normalized) && normalized.length <= 22
    }

    private fun stripAccents(input: String): String {
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    }
}
