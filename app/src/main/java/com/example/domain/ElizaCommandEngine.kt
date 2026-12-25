package com.example.domain

import com.example.system.VolumeAction
import com.example.system.VolumeStream
import com.example.voice.MediaControlAction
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
    data class NavigateGps(val destination: String, val travelMode: String = "driving") : ElizaAction
    data object NextNavigationStep : ElizaAction
    data object PreviousNavigationStep : ElizaAction
    data object RepeatNavigationStep : ElizaAction
    data class OpenInBrowser(
        val url: String,
        val label: String = "Abrir no navegador",
        val autoReadAfterLoad: Boolean = false
    ) : ElizaAction
    data class PlayMusic(val query: String) : ElizaAction
    data class TranslateQuery(val text: String, val targetLanguage: String) : ElizaAction
    data class LogHealth(val logType: String, val summary: String, val value: Float) : ElizaAction
    data class ToggleFocusMode(val enable: Boolean, val minutes: Int) : ElizaAction
    data object RecallUserName : ElizaAction
    data class CheckWeatherAlerts(val city: String?) : ElizaAction
    data object ReadNotifications : ElizaAction
    data object ReadLatestMessage : ElizaAction
    data object AnswerCall : ElizaAction
    data object RejectCall : ElizaAction
    data class ReplyNotification(val message: String) : ElizaAction
    data object OpenNotificationAccessSettings : ElizaAction
    data class SetOrchestrationMode(val mode: String) : ElizaAction
    data object OrchestratorStatus : ElizaAction
    data object CloseAllApps : ElizaAction
    data object CloseCurrentApp : ElizaAction
    data object OpenAccessibilitySettings : ElizaAction
    data class ControlMedia(val action: MediaControlAction) : ElizaAction
    data class OpenObjectVisionCamera(
        val prompt: String? = null,
        val useFrontCamera: Boolean = false,
        val technicalSchematicMode: Boolean = false
    ) : ElizaAction
    data class EnrollVoiceProfile(val isOwner: Boolean) : ElizaAction
    data object OpenVoiceProfiles : ElizaAction
    data class SetVoiceProfilePermission(val personName: String, val allow: Boolean) : ElizaAction
    data class ToggleVoiceSpeakerLock(val enable: Boolean) : ElizaAction
    data object IdentifyCurrentSpeaker : ElizaAction
    data object OpenProjectStudio : ElizaAction
    data object LinkProjectFolder : ElizaAction
    data class ReviewProjectCode(val focusOrSnippet: String?) : ElizaAction
    data class SuggestProjectImprovements(val focus: String?) : ElizaAction
    data class ProvisionProjectArtifact(val target: String) : ElizaAction
    data class OpenCapabilitiesCenter(val initialTab: Int = 0) : ElizaAction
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
        userName: String? = null,
        now: Date = Date()
    ): CommandResult? {
        val trimmed = rawMessage.trim()
        val normalized = stripAccents(trimmed.lowercase(ptBrLocale))
        val cleanName = userName?.trim()?.takeIf { it.isNotBlank() }
        val honorific = cleanName ?: "senhor"

        if (hasAttachedFile) {
            return null
        }

        // 1. Greetings & Jarvis identity/help (100% offline capable)
        if (isGreeting(normalized)) {
            return CommandResult(
                responseText = if (isOnline) {
                    "Olá, $honorific. Eu sou a Eliza, todos os sistemas estão online. Em que posso ajudar?"
                } else {
                    "Olá, $honorific. Operando em modo offline no momento, mas pronta para controlar volume, abrir aplicativos, ler notificações, enviar mensagens no WhatsApp, ler arquivos e calcular."
                }
            )
        }

        if (normalized.contains("qual e o meu nome") || normalized.contains("qual meu nome") ||
            normalized.contains("como eu me chamo") || normalized.contains("como me chamo") ||
            normalized.contains("voce lembra meu nome") || normalized.contains("lembra meu nome") ||
            normalized.contains("lembra do meu nome") || normalized == "quem sou eu"
        ) {
            return CommandResult(
                responseText = if (cleanName != null) {
                    "Claro, você é $cleanName."
                } else {
                    "Ainda não sei o seu nome. Diga \"meu nome é...\" para eu memorizar."
                },
                action = ElizaAction.RecallUserName
            )
        }

        tryParseIdentityAndCapabilitiesCommand(trimmed, normalized, isOnline, aiEnabled)?.let { return it }

        if (normalized == "obrigado" || normalized == "obrigada" || normalized == "valeu" ||
            normalized.contains("obrigado eliza") || normalized.contains("obrigado jarvis")
        ) {
            return CommandResult(responseText = "À disposição, $honorific. É sempre um prazer ajudar.")
        }

        // 1b. Notifications, Messages & Incoming Call Voice Controls (100% offline capable)
        tryParseNotificationAndCallCommand(trimmed, normalized)?.let { return it }

        // 1c. Voice Recognition, Enrollment & Multi-Speaker Authorization
        tryParseVoiceProfileCommand(trimmed, normalized)?.let { return it }

        // 1d. Project Studio: Code Review, Suggestions & Provisioning
        tryParseProjectCommand(trimmed, normalized)?.let { return it }

        // 2. Device Volume Control (100% offline capable)
        tryParseVolumeCommand(normalized)?.let { return it }

        // 3. WhatsApp Messaging (before LaunchApp so "abrir whatsapp e mandar..." or "mandar mensagem no whatsapp..." works)
        tryParseWhatsAppCommand(trimmed, normalized)?.let { return it }

        // 3b. Media Player Controls (before CloseApp so "parar música" pauses playback instead of closing apps)
        tryParseMediaControlCommand(normalized)?.let { return it }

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

        // 5b. Weather safety, UV/sun, storm & natural disaster alerts
        if (normalized.contains("alerta de chuva") || normalized.contains("alerta meteorologico") ||
            normalized.contains("alertas do tempo") || normalized.contains("alertas climaticos") ||
            normalized.contains("desastre") || normalized.contains("terremoto") ||
            normalized.contains("indice uv") || normalized.contains("sol forte") ||
            normalized.contains("sol esta forte") || normalized.contains("sol muito forte") ||
            normalized.contains("risco de tempestade") || normalized.contains("aviso de chuva")
        ) {
            return if (!isOnline) {
                CommandResult(
                    responseText = "Estou offline no momento e preciso de conexão com a internet para verificar alertas de chuva, sol forte e desastres naturais."
                )
            } else {
                val city = WeatherQueryParser.parse("clima $trimmed")?.city
                CommandResult(
                    responseText = "Verificando alertas antecipados de chuva, índice UV e desastres naturais.",
                    action = ElizaAction.CheckWeatherAlerts(city = city)
                )
            }
        }

        // 5c. Live Weather & Forecast (Open-Meteo + Device/IP location + preventive alerts)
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

        // 7a2. Camera-based Object Identification & Visual Analysis
        tryParseCameraVisionCommand(trimmed, normalized)?.let { return it }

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

        if (normalized.contains("quais ias estao conectadas") ||
            normalized.contains("ias conectadas") ||
            normalized.contains("status do orquestrador") ||
            normalized.contains("modo de orquestracao")
        ) {
            return CommandResult(
                responseText = "Verificando o estado do orquestrador multi-IA.",
                action = ElizaAction.OrchestratorStatus
            )
        }

        val setTeamMode = normalized.contains("modo equipe") ||
            normalized.contains("modo colaborativo") ||
            normalized.contains("ativar equipe") ||
            normalized.contains("trabalhar em conjunto") ||
            normalized.contains("ias em conjunto")
        if (setTeamMode) {
            return CommandResult(
                responseText = "Ativando modo Equipe: agora eu coordeno suas IAs conectadas em conjunto com a Eliza.",
                action = ElizaAction.SetOrchestrationMode("COLLABORATIVE")
            )
        }
        if (normalized.contains("modo consenso")) {
            return CommandResult(
                responseText = "Ativando modo Consenso paralelo entre todas as IAs ativas.",
                action = ElizaAction.SetOrchestrationMode("CONSENSUS")
            )
        }
        if (normalized.contains("orquestracao automatica") || normalized.contains("modo automatico de ia")) {
            return CommandResult(
                responseText = "Ativando roteamento automático por especialidade.",
                action = ElizaAction.SetOrchestrationMode("ELIZA_AUTO")
            )
        }
        if (normalized.contains("usar ia externa") || normalized.contains("modo ia externa")) {
            return CommandResult(
                responseText = "Definindo a IA externa principal como padrão.",
                action = ElizaAction.SetOrchestrationMode("EXTERNAL_PRIMARY")
            )
        }
        if (normalized.contains("usar so eliza") || normalized.contains("modo so eliza")) {
            return CommandResult(
                responseText = "Usando somente a Eliza nativa no modo padrão.",
                action = ElizaAction.SetOrchestrationMode("ELIZA_ONLY")
            )
        }

        if (normalized.contains("abrir privacidade") || normalized.contains("controle de permissoes") ||
            normalized.contains("central de privacidade") || normalized.contains("configurar seguranca") ||
            normalized.contains("configurar biometria") || normalized.contains("casa inteligente") ||
            normalized.contains("agentes autonomos") || normalized.contains("memoria de longo prazo") ||
            normalized.contains("central eliza") || normalized.contains("orquestracao") ||
            normalized.contains("orquestrador") || normalized.contains("outras ias") ||
            normalized.contains("configurar ia") || normalized.contains("conectar ia") ||
            normalized.contains("adicionar ia") || normalized.contains("gerenciar ias") ||
            normalized.contains("adicionar api") || normalized.contains("conectar api") ||
            normalized.contains("configurar opencode") || normalized.contains("configurar openrouter") ||
            normalized.contains("configurar freebuff")
        ) {
            return CommandResult(
                responseText = "Abrindo a Central Eliza de IAs, Orquestração e Automações.",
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

        if (normalized in setOf(
                "proximo passo", "proximo passo da rota", "avancar passo", "avancar rota",
                "proxima direcao", "qual o proximo passo"
            )
        ) {
            return CommandResult(
                responseText = "Avançando para o próximo passo da rota.",
                action = ElizaAction.NextNavigationStep
            )
        }

        if (normalized in setOf("passo anterior", "voltar passo", "voltar na rota")) {
            return CommandResult(
                responseText = "Voltando ao passo anterior da rota.",
                action = ElizaAction.PreviousNavigationStep
            )
        }

        if (normalized in setOf("repetir passo", "repetir direcao", "repetir rota", "onde eu viro")) {
            return CommandResult(
                responseText = "Repetindo a instrução atual da rota.",
                action = ElizaAction.RepeatNavigationStep
            )
        }

        tryParseNavigationCommand(trimmed, normalized)?.let { return it }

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
        if (normalized.contains("wikipedia") &&
            !normalized.contains("wikipedia.") &&
            !normalized.contains("site ") &&
            !normalized.contains("navegador")
        ) {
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

        // 9b. Integrated Mini-Browser (explicit sites, URLs, domains, "pesquisar no navegador", or "abrir navegador")
        tryParseBrowserCommand(trimmed, normalized, isOnline, aiEnabled)?.let { return it }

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

    private fun tryParseMediaControlCommand(normalized: String): CommandResult? {
        if (normalized in setOf(
                "pausar musica", "pausar a musica", "pausa musica", "pausa a musica",
                "pause a musica", "parar musica", "parar a musica", "pare a musica"
            )
        ) {
            return CommandResult(
                responseText = "Pausando a música.",
                action = ElizaAction.ControlMedia(MediaControlAction.PAUSE)
            )
        }
        if (normalized in setOf(
                "continuar musica", "continuar a musica", "retomar musica", "retomar a musica",
                "voltar a musica", "tocar musica", "play na musica", "dar play", "despausar musica"
            )
        ) {
            return CommandResult(
                responseText = "Retomando a música.",
                action = ElizaAction.ControlMedia(MediaControlAction.PLAY)
            )
        }
        if (normalized in setOf(
                "proxima musica", "avancar musica", "pular musica", "passar musica", "proxima faixa"
            )
        ) {
            return CommandResult(
                responseText = "Pulando para a próxima música.",
                action = ElizaAction.ControlMedia(MediaControlAction.NEXT)
            )
        }
        if (normalized in setOf(
                "musica anterior", "voltar musica", "faixa anterior"
            )
        ) {
            return CommandResult(
                responseText = "Voltando para a música anterior.",
                action = ElizaAction.ControlMedia(MediaControlAction.PREVIOUS)
            )
        }
        return null
    }

    private fun tryParseCloseOrMinimizeCommand(trimmed: String, normalized: String): CommandResult? {
        if (normalized.contains("ativar fechamento de apps") ||
            normalized.contains("permissao para fechar apps") ||
            normalized.contains("configurar fechamento de apps") ||
            normalized.contains("ativar acessibilidade") ||
            normalized.contains("abrir acessibilidade")
        ) {
            return CommandResult(
                responseText = "Abrindo as configurações de Acessibilidade para ativar o fechamento automático de aplicativos pela Eliza.",
                action = ElizaAction.OpenAccessibilitySettings
            )
        }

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

        val closeCurrentKeywords = setOf(
            "fechar app atual", "fechar este app", "fechar esse app",
            "fechar aplicativo atual", "fechar este aplicativo", "fechar esse aplicativo",
            "fechar app aberto", "fechar o app aberto", "feche esse app", "feche este app"
        )
        if (normalized in closeCurrentKeywords) {
            return CommandResult(
                responseText = "Fechando o aplicativo atual.",
                action = ElizaAction.CloseCurrentApp
            )
        }

        val closeAllKeywords = setOf(
            "fechar apps", "fechar aplicativos", "fechar os apps", "fechar os aplicativos",
            "fechar todos os apps", "fechar todos os aplicativos", "feche todos os apps",
            "encerrar todos os apps", "limpar apps recentes", "limpar recentes",
            "fechar apps abertos", "fechar tudo", "fechar app", "fechar aplicativo"
        )
        if (normalized in closeAllKeywords) {
            return CommandResult(
                responseText = "Fechando os aplicativos abertos.",
                action = ElizaAction.CloseAllApps
            )
        }

        val closeAppRegex = Regex(
            "(?i)^(?:fechar|feche|encerrar|encerre|parar|pare|finalizar|finalize|matar|mate)\\s+(?:o\\s+|a\\s+|app\\s+|aplicativo\\s+)*(.+)$"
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
                responseText = "Fechando $targetApp.",
                action = ElizaAction.CloseApp(targetApp)
            )
        }

        return null
    }

    private fun tryParseNotificationAndCallCommand(trimmed: String, normalized: String): CommandResult? {
        if (normalized.contains("ativar leitor de notificacoes") ||
            normalized.contains("permissao de notificacoes") ||
            normalized.contains("acesso a notificacoes") ||
            normalized.contains("configurar leitura de notificacoes")
        ) {
            return CommandResult(
                responseText = "Abrindo as configurações do Android para ativar a leitura de notificações da Eliza.",
                action = ElizaAction.OpenNotificationAccessSettings
            )
        }

        if (normalized == "atender" || normalized.contains("atender ligacao") ||
            normalized.contains("atender a ligacao") || normalized.contains("atender chamada") ||
            normalized.contains("atender a chamada") || normalized.contains("atender telefone") ||
            normalized.contains("atenda")
        ) {
            return CommandResult(
                responseText = "Atendendo a ligação.",
                action = ElizaAction.AnswerCall
            )
        }

        if (normalized == "recusar" || normalized.contains("recusar ligacao") ||
            normalized.contains("recusar a ligacao") || normalized.contains("rejeitar ligacao") ||
            normalized.contains("rejeitar chamada") || normalized.contains("recusar chamada") ||
            normalized.contains("desligar chamada") || normalized.contains("recuse")
        ) {
            return CommandResult(
                responseText = "Recusando a ligação.",
                action = ElizaAction.RejectCall
            )
        }

        Regex("(?i)^(?:responder|responda)(?:\\s+(?:a\\s+mensagem|para\\s+(?:ele|ela)|a\\s+ele|a\\s+ela|a\\s+notifica[cç][aã]o))?\\s*(?:dizendo|falando|com)?\\s*[:,-]?\\s*(.+)$")
            .find(trimmed)?.let { m ->
                val replyBody = m.groupValues[1].trim()
                if (replyBody.isNotEmpty() && !replyBody.equals("mensagem", ignoreCase = true)) {
                    return CommandResult(
                        responseText = "Enviando resposta rápida.",
                        action = ElizaAction.ReplyNotification(replyBody)
                    )
                }
            }

        if (normalized == "ler" || normalized == "ouvir" ||
            normalized.contains("ler mensagem") || normalized.contains("ler a mensagem") ||
            normalized.contains("ouvir mensagem") || normalized.contains("ouvir a mensagem") ||
            normalized.contains("ler ultima mensagem") || normalized.contains("ler a ultima mensagem") ||
            normalized.contains("o que ele mandou") || normalized.contains("o que ela mandou") ||
            normalized.contains("quero ouvir") || normalized.contains("sim pode ler")
        ) {
            return CommandResult(
                responseText = "Lendo a mensagem mais recente.",
                action = ElizaAction.ReadLatestMessage
            )
        }

        if (normalized.contains("ler notificac") || normalized.contains("ler minhas notificac") ||
            normalized.contains("quais notificacoes") || normalized.contains("tenho notificac") ||
            normalized.contains("alguma notificacao") || normalized.contains("ler minhas mensagens") ||
            normalized.contains("ouvir notificac") || normalized.contains("minhas notificacoes")
        ) {
            return CommandResult(
                responseText = "Verificando suas notificações recentes.",
                action = ElizaAction.ReadNotifications
            )
        }

        return null
    }

    private fun tryParseCameraVisionCommand(trimmed: String, normalized: String): CommandResult? {
        val explicitVisionTrigger = normalized.contains("identificar objeto") ||
            normalized.contains("identifique objeto") ||
            normalized.contains("identifique este objeto") ||
            normalized.contains("identifique esse objeto") ||
            normalized.contains("identifica esse objeto") ||
            normalized.contains("identifica este objeto") ||
            normalized.contains("analisar objeto") ||
            normalized.contains("analise objeto") ||
            normalized.contains("analise este objeto") ||
            normalized.contains("analise esse objeto") ||
            normalized.contains("analisar o objeto") ||
            normalized.contains("analise o objeto") ||
            normalized.contains("reconhecer objeto") ||
            normalized.contains("ver objeto") ||
            normalized.contains("o que e isso") ||
            normalized.contains("o que e isto") ||
            normalized.contains("que objeto e esse") ||
            normalized.contains("que objeto e este") ||
            normalized.contains("o que tem na minha frente") ||
            normalized.contains("o que voce esta vendo") ||
            normalized.contains("olhar pela camera") ||
            normalized.contains("olhe pela camera") ||
            normalized.contains("ver pela camera") ||
            normalized.contains("veja pela camera") ||
            normalized.contains("analisar pela camera") ||
            normalized.contains("analise pela camera") ||
            normalized.contains("identificar pela camera") ||
            normalized.contains("identifique pela camera") ||
            normalized.contains("analisar com a camera") ||
            normalized.contains("identificar com a camera") ||
            normalized.contains("usar camera") ||
            normalized.contains("usar a camera") ||
            normalized.contains("use a camera") ||
            normalized.contains("camera da eliza") ||
            normalized.contains("visao da eliza") ||
            normalized.contains("abrir camera frontal") ||
            normalized.contains("abrir camera traseira") ||
            normalized.contains("camera frontal para") ||
            normalized.contains("camera traseira para") ||
            (normalized.contains("camera") && (normalized.contains("identific") || normalized.contains("analis") || normalized.contains("reconhec") || normalized.contains("objeto")))

        val technicalHardwareKeyword = normalized.contains("placa") ||
            normalized.contains("circuito") ||
            normalized.contains("pcb") ||
            normalized.contains("raspberry") ||
            normalized.contains("raspiberry") ||
            normalized.contains("raspi") ||
            normalized.contains("arduino") ||
            normalized.contains("esp32") ||
            normalized.contains("esp8266") ||
            normalized.contains("esquematico") ||
            normalized.contains("esquema") ||
            normalized.contains("pinagem") ||
            normalized.contains("pinout") ||
            normalized.contains("gpio") ||
            normalized.contains("componente") ||
            normalized.contains("hardware") ||
            normalized.contains("protoboard") ||
            normalized.contains("sensor") ||
            normalized.contains("solda") ||
            normalized.contains("modulo") ||
            normalized.contains("raio-x") ||
            normalized.contains("raio x")

        val hasScanOrCameraIntent = normalized.contains("camera") ||
            normalized.contains("foto") ||
            normalized.contains("escan") ||
            normalized.contains("analis") ||
            normalized.contains("identific") ||
            normalized.contains("olhar") ||
            normalized.contains("olhe") ||
            normalized.contains("ver ") ||
            normalized.contains("veja") ||
            normalized.contains("raio-x") ||
            normalized.contains("raio x")

        val explicitTechnicalScan = technicalHardwareKeyword && hasScanOrCameraIntent &&
            (normalized.contains("camera") ||
                normalized.contains("foto") ||
                normalized.contains("escan") ||
                normalized.contains("raio-x") ||
                normalized.contains("raio x") ||
                normalized.contains("analisar placa") ||
                normalized.contains("analise a placa") ||
                normalized.contains("analisar circuito") ||
                normalized.contains("analise o circuito") ||
                normalized.contains("analisar raspberry") ||
                normalized.contains("analisar raspiberry") ||
                normalized.contains("analisar arduino") ||
                normalized.contains("analisar esp32") ||
                normalized.contains("esquematico da placa") ||
                normalized.contains("esquematico desse") ||
                normalized.contains("esquematico deste") ||
                normalized.contains("componentes desta placa") ||
                normalized.contains("componentes dessa placa") ||
                normalized.contains("componentes da placa"))

        if (!explicitVisionTrigger && !explicitTechnicalScan) return null

        val useFront = normalized.contains("frontal") ||
            normalized.contains("camera da frente") ||
            normalized.contains("selfie")

        val genericCameraOnlyPhrases = setOf(
            "identificar objeto", "analisar objeto", "reconhecer objeto",
            "usar camera", "usar a camera", "use a camera", "camera da eliza",
            "visao da eliza", "abrir camera da eliza", "abrir camera frontal",
            "abrir camera traseira", "olhar pela camera", "ver pela camera",
            "analisar placa", "analisar circuito", "raio-x tecnico", "raio x tecnico"
        )
        val customPrompt = if (normalized in genericCameraOnlyPhrases) null else trimmed

        return CommandResult(
            responseText = when {
                technicalHardwareKeyword -> "Abrindo o Raio-X Técnico da Eliza para analisar componentes, pinagem e esquemático."
                useFront -> "Abrindo a câmera frontal da Eliza para identificar e analisar o objeto."
                else -> "Abrindo a câmera da Eliza para identificar e analisar o objeto."
            },
            action = ElizaAction.OpenObjectVisionCamera(
                prompt = customPrompt,
                useFrontCamera = useFront,
                technicalSchematicMode = technicalHardwareKeyword
            )
        )
    }

    private fun tryParseVoiceProfileCommand(trimmed: String, normalized: String): CommandResult? {
        if (normalized.contains("quem esta falando") ||
            normalized.contains("reconhecer minha voz") ||
            normalized.contains("identificar minha voz") ||
            normalized.contains("testar minha voz") ||
            normalized.contains("verificar minha voz")
        ) {
            return CommandResult(
                responseText = "Iniciando verificação acústica de voz.",
                action = ElizaAction.IdentifyCurrentSpeaker
            )
        }

        Regex(
            "(?i)^(?:permitir|autorizar|liberar|aceitar)(?:\\s+(?:a\\s+voz|voz|os\\s+comandos|comandos))?\\s+(?:de|da|do)\\s+(.+)$"
        ).find(trimmed)?.let { m ->
            val name = m.groupValues[1].trim()
            if (name.isNotBlank()) {
                return CommandResult(
                    responseText = "Atualizando permissão de voz para $name.",
                    action = ElizaAction.SetVoiceProfilePermission(personName = name, allow = true)
                )
            }
        }

        Regex(
            "(?i)^(?:bloquear|revogar|proibir|negar|remover\\s+permiss[aã]o)(?:\\s+(?:a\\s+voz|voz|os\\s+comandos|comandos))?\\s+(?:de|da|do)\\s+(.+)$"
        ).find(trimmed)?.let { m ->
            val name = m.groupValues[1].trim()
            if (name.isNotBlank()) {
                return CommandResult(
                    responseText = "Bloqueando permissão de voz para $name.",
                    action = ElizaAction.SetVoiceProfilePermission(personName = name, allow = false)
                )
            }
        }

        if (normalized.contains("so aceitar minha voz") ||
            normalized.contains("aceitar so minha voz") ||
            normalized.contains("aceitar somente minha voz") ||
            normalized.contains("apenas minha voz") ||
            normalized.contains("ativar bloqueio de voz") ||
            normalized.contains("ativar reconhecimento de voz") ||
            normalized.contains("restringir comandos por voz")
        ) {
            return CommandResult(
                responseText = "Ativando proteção por reconhecimento de voz.",
                action = ElizaAction.ToggleVoiceSpeakerLock(enable = true)
            )
        }

        if (normalized.contains("desativar bloqueio de voz") ||
            normalized.contains("desativar reconhecimento de voz") ||
            normalized.contains("aceitar qualquer voz") ||
            normalized.contains("liberar todas as vozes")
        ) {
            return CommandResult(
                responseText = "Desativando restrição por reconhecimento de voz.",
                action = ElizaAction.ToggleVoiceSpeakerLock(enable = false)
            )
        }

        if (normalized.contains("cadastrar minha voz") ||
            normalized.contains("gravar minha voz") ||
            normalized.contains("registrar minha voz") ||
            normalized.contains("cadastrar voz do proprietario") ||
            normalized.contains("cadastrar meu perfil de voz")
        ) {
            return CommandResult(
                responseText = "Abrindo o cadastro da sua voz principal.",
                action = ElizaAction.EnrollVoiceProfile(isOwner = true)
            )
        }

        if (normalized.contains("cadastrar outra voz") ||
            normalized.contains("cadastrar voz de outra pessoa") ||
            normalized.contains("cadastrar voz de convidado") ||
            normalized.contains("cadastrar voz de alguem") ||
            normalized.contains("adicionar outra voz") ||
            normalized.contains("cadastrar nova voz") ||
            normalized.contains("cadastrar voz") ||
            normalized.contains("adicionar voz")
        ) {
            val isGuest = normalized.contains("outra") ||
                normalized.contains("convidado") ||
                normalized.contains("alguem") ||
                normalized.contains("nova")
            return CommandResult(
                responseText = if (isGuest) {
                    "Abrindo o cadastro de voz para outra pessoa."
                } else {
                    "Abrindo o cadastro de voz da Eliza."
                },
                action = ElizaAction.EnrollVoiceProfile(isOwner = !isGuest)
            )
        }

        if (normalized.contains("gerenciar vozes") ||
            normalized.contains("vozes cadastradas") ||
            normalized.contains("vozes autorizadas") ||
            normalized.contains("lista de vozes") ||
            normalized.contains("abrir vozes") ||
            normalized.contains("perfis de voz")
        ) {
            return CommandResult(
                responseText = "Abrindo os perfis de voz cadastrados.",
                action = ElizaAction.OpenVoiceProfiles
            )
        }

        return null
    }

    private fun tryParseProjectCommand(trimmed: String, normalized: String): CommandResult? {
        if (normalized.contains("meus projetos") ||
            normalized.contains("abrir projetos") ||
            normalized.contains("abrir o projeto") ||
            normalized.contains("estudio de projetos") ||
            normalized.contains("gerenciar projetos") ||
            normalized.contains("ajudar com meus projetos") ||
            normalized.contains("ajudar no meu projeto") ||
            normalized.contains("analisar meu projeto")
        ) {
            return CommandResult(
                responseText = "Abrindo o Estúdio de Projetos da Eliza para revisar código, gerar sugestões e provisionar arquivos.",
                action = ElizaAction.OpenProjectStudio
            )
        }

        if (normalized.contains("vincular pasta") ||
            normalized.contains("conectar pasta do projeto") ||
            normalized.contains("selecionar pasta do projeto") ||
            normalized.contains("abrir pasta do projeto")
        ) {
            return CommandResult(
                responseText = "Selecione a pasta raiz do seu projeto para eu escanear e analisar.",
                action = ElizaAction.LinkProjectFolder
            )
        }

        if (normalized.contains("revisar codigo") ||
            normalized.contains("revisar o codigo") ||
            normalized.contains("revise o codigo") ||
            normalized.contains("revisar projeto") ||
            normalized.contains("revisar meu projeto") ||
            normalized.contains("auditar projeto") ||
            normalized.contains("auditar codigo") ||
            normalized.contains("fazer code review") ||
            normalized.contains("code review")
        ) {
            val focus = trimmed.substringAfter(':', "").trim().ifBlank { null }
            return CommandResult(
                responseText = "Iniciando revisão de código e auditoria técnica do projeto ativo.",
                action = ElizaAction.ReviewProjectCode(focusOrSnippet = focus)
            )
        }

        if (normalized.contains("sugestoes para o projeto") ||
            normalized.contains("sugestoes pro projeto") ||
            normalized.contains("sugestoes no projeto") ||
            normalized.contains("sugestoes de melhoria") ||
            normalized.contains("melhorar meu projeto") ||
            normalized.contains("melhorar o projeto") ||
            normalized.contains("melhorias para o codigo") ||
            normalized.contains("dar sugestoes no codigo")
        ) {
            return CommandResult(
                responseText = "Analisando arquitetura e gerando sugestões práticas para o seu projeto.",
                action = ElizaAction.SuggestProjectImprovements(focus = trimmed)
            )
        }

        Regex("(?i)^(?:provisionar|provisione|gerar\\s+estrutura|criar\\s+scaffold|criar\\s+template)\\s+(.+)$")
            .find(trimmed)?.let { m ->
                val target = m.groupValues[1].trim()
                if (target.isNotBlank()) {
                    return CommandResult(
                        responseText = "Preparando provisionamento para \"$target\" no Estúdio de Projetos.",
                        action = ElizaAction.ProvisionProjectArtifact(target = target)
                    )
                }
            }

        if (normalized.contains("provisionar projeto") ||
            normalized == "provisionar" ||
            normalized.contains("provisionar ambiente") ||
            normalized.contains("provisionar infra")
        ) {
            return CommandResult(
                responseText = "Abrindo a aba de provisionamento do Estúdio de Projetos.",
                action = ElizaAction.ProvisionProjectArtifact(target = trimmed)
            )
        }

        return null
    }

    private fun tryParseNavigationCommand(trimmed: String, normalized: String): CommandResult? {
        val isFoot = normalized.contains("a pe") || normalized.contains("caminhando") || normalized.contains("andando")
        val mode = if (isFoot) "foot" else "driving"

        val cleanedOriginal = trimmed
            .replace(Regex("(?i)\\b(?:a\\s+p[eé]|caminhando|andando|de\\s+carro)\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        val navRegex = Regex(
            "(?i)^(?:navegar|guiar|me\\s+guie|me\\s+guia|me\\s+leve|levar|ir|tra[cç]ar\\s+rota|criar\\s+rota|calcular\\s+rota|rota|guia|gps|como\\s+(?:eu\\s+)?(?:fa[cç]o\\s+para\\s+)?chegar)\\s+(?:a\\s+p[eé]\\s+)?(?:para|pra|pro|at[eé]|em|no|na|ao|aos|as)\\s+(?:o\\s+|a\\s+)?(.+)$"
        )
        navRegex.find(cleanedOriginal)?.let { match ->
            val dest = match.groupValues[1].trim().trimEnd('.', '?', '!')
            if (dest.isNotBlank()) {
                return CommandResult(
                    responseText = "Calculando rota passo a passo para \"$dest\".",
                    action = ElizaAction.NavigateGps(destination = dest, travelMode = mode)
                )
            }
        }
        return null
    }

    private fun tryParseBrowserCommand(
        trimmed: String,
        normalized: String,
        isOnline: Boolean,
        aiEnabled: Boolean
    ): CommandResult? {
        // If user asks Eliza to read/explain a link or internet page in chat with AI active, let AI + InternetLookupService handle it
        if (aiEnabled && isOnline && Regex("(?i)^(?:leia|resuma|explique|o\\s+que\\s+diz|veja\\s+o\\s+que\\s+tem)\\b").containsMatchIn(normalized)) {
            return null
        }

        if (normalized in setOf(
                "abrir navegador", "abrir o navegador", "mini navegador", "abrir mini navegador",
                "navegador", "abrir internet", "abrir browser", "abrir o browser"
            )
        ) {
            return CommandResult(
                responseText = if (isOnline) {
                    "Abrindo o mini-navegador integrado da Eliza."
                } else {
                    "Abrindo o mini-navegador da Eliza (sem conexão no momento)."
                },
                action = ElizaAction.OpenInBrowser("https://duckduckgo.com", "Abrir mini-navegador")
            )
        }

        val browserSearchRegex = Regex(
            "(?i)^(?:pesquisar|pesquise|buscar|busque|procurar|procure)\\s+(?:no|pelo)\\s+(?:mini\\s+)?(?:navegador|browser)\\s+(?:por\\s+|sobre\\s+)?(.+)$"
        )
        browserSearchRegex.find(trimmed)?.let { m ->
            val q = m.groupValues[1].trim()
            val encoded = URLEncoder.encode(q, StandardCharsets.UTF_8.name())
            return CommandResult(
                responseText = "Abrindo pesquisa por \"$q\" no mini-navegador da Eliza.",
                action = ElizaAction.OpenInBrowser("https://duckduckgo.com/?q=$encoded", "Abrir no navegador")
            )
        }

        val explicitSiteRegex = Regex(
            "(?i)^(?:abrir|abra|entrar|entra|acessar|acesse|visitar|visite|ir\\s+para|abrir\\s+e\\s+ler)\\s+(?:o\\s+|no\\s+|na\\s+)?(?:site|pagina|p[aá]gina|portal|url|link)\\s+(?:do\\s+|da\\s+|de\\s+)?(.+)$"
        )
        explicitSiteRegex.find(trimmed)?.let { m ->
            val rawTarget = m.groupValues[1].trim()
            val autoRead = normalized.contains("abrir e ler")
            val targetUrl = normalizeSiteOrSearchUrl(rawTarget)
            return CommandResult(
                responseText = "Abrindo \"$rawTarget\" no mini-navegador integrado.",
                action = ElizaAction.OpenInBrowser(targetUrl, "Abrir no navegador", autoReadAfterLoad = autoRead)
            )
        }

        val urlOrDomainRegex = Regex(
            "(?i)(https?://[^\\s\\])>\"']+|\\b(?:[a-z0-9-]+\\.)+(?:com(?:\\.br)?|org(?:\\.br)?|net|gov(?:\\.br)?|edu(?:\\.br)?|io|dev|ai|app|br)\\b(?:/[^\\s\\])>\"']*)?)"
        )
        val openVerbPrefix = Regex("(?i)^(?:abrir|abra|entrar|entra|acessar|acesse|visitar|visite)\\b")
        if (openVerbPrefix.containsMatchIn(normalized) || trimmed.startsWith("http", ignoreCase = true)) {
            urlOrDomainRegex.find(trimmed)?.let { m ->
                val rawUrl = m.groupValues[1].trim()
                val resolved = if (rawUrl.startsWith("http://", ignoreCase = true) ||
                    rawUrl.startsWith("https://", ignoreCase = true)
                ) {
                    rawUrl
                } else {
                    "https://$rawUrl"
                }
                return CommandResult(
                    responseText = "Abrindo $resolved no mini-navegador da Eliza.",
                    action = ElizaAction.OpenInBrowser(resolved, "Abrir no navegador")
                )
            }
        }

        return null
    }

    private fun normalizeSiteOrSearchUrl(rawTarget: String): String {
        val clean = rawTarget.trim()
        val domainPattern = Regex("^(?:[a-zA-Z0-9-]+\\.)+[a-zA-Z]{2,}(?:[/?#].*)?$")
        return when {
            clean.startsWith("https://", ignoreCase = true) ||
                clean.startsWith("http://", ignoreCase = true) -> clean
            !clean.contains(' ') && domainPattern.matches(clean) -> "https://$clean"
            else -> {
                val encoded = URLEncoder.encode(clean, StandardCharsets.UTF_8.name())
                "https://duckduckgo.com/?q=$encoded"
            }
        }
    }

    private fun tryParseIdentityAndCapabilitiesCommand(
        trimmed: String,
        normalized: String,
        isOnline: Boolean,
        aiEnabled: Boolean
    ): CommandResult? {
        // Explicit portfolio opening / reading
        val mentionsPortfolio = normalized.contains("portfolio")
        if (mentionsPortfolio) {
            if (Regex("(?i)^(?:abrir|abra|ver|mostrar|mostre|acessar|acesse|entrar)\\b").containsMatchIn(normalized)) {
                return CommandResult(
                    responseText = "Abrindo o portfólio oficial do meu criador, ${ElizaIdentityAndCapabilities.CREATOR_NAME}, no mini-navegador.",
                    action = ElizaAction.OpenInBrowser(
                        url = ElizaIdentityAndCapabilities.CREATOR_PORTFOLIO_URL,
                        label = "Portfólio de ${ElizaIdentityAndCapabilities.CREATOR_NAME}"
                    )
                )
            }
            if (aiEnabled && isOnline && Regex("(?i)\\b(?:leia|ler|resuma|resumir|o que tem|veja|projetos do|analise)\\b").containsMatchIn(normalized)) {
                return null
            }
            return CommandResult(
                responseText = ElizaIdentityAndCapabilities.buildCreatorSpeech(),
                action = ElizaAction.OpenInBrowser(
                    url = ElizaIdentityAndCapabilities.CREATOR_PORTFOLIO_URL,
                    label = "Portfólio de ${ElizaIdentityAndCapabilities.CREATOR_NAME}"
                )
            )
        }

        // Direct creator questions
        val isCreatorQuery = normalized.contains("quem te criou") ||
            normalized.contains("quem criou voce") ||
            normalized.contains("quem criou a eliza") ||
            normalized.contains("quem e seu criador") ||
            normalized.contains("quem e o seu criador") ||
            normalized.contains("qual o nome do seu criador") ||
            normalized.contains("quem desenvolveu voce") ||
            normalized.contains("quem te desenvolveu") ||
            normalized.contains("quem fez voce") ||
            normalized.contains("quem programou voce")

        val isAboutOrRoleQuery = normalized.contains("quem e voce") ||
            normalized.contains("voce e o jarvis") ||
            normalized.contains("fale sobre voce") ||
            normalized.contains("fala sobre voce") ||
            normalized.contains("diga sobre voce") ||
            normalized.contains("conte sobre voce") ||
            normalized.contains("sobre voce") ||
            normalized.contains("se apresente") ||
            normalized.contains("apresente-se") ||
            normalized.contains("quais suas funcoes") ||
            normalized.contains("quais sao suas funcoes") ||
            normalized.contains("qual sua funcao") ||
            normalized.contains("qual a sua funcao") ||
            normalized.contains("o que voce faz") ||
            normalized.contains("o que voce sabe fazer") ||
            normalized.contains("para que voce serve") ||
            normalized == "ajuda" ||
            normalized == "comandos"

        if (isCreatorQuery && !isAboutOrRoleQuery) {
            return CommandResult(
                responseText = ElizaIdentityAndCapabilities.buildCreatorSpeech()
            )
        }

        // Open / show improvements UI
        val isImprovementsUiQuery = normalized.contains("suas melhorias") ||
            normalized.contains("melhorias da eliza") ||
            normalized.contains("ver melhorias") ||
            normalized.contains("mostrar melhorias") ||
            normalized.contains("abrir melhorias") ||
            normalized.contains("quais suas melhorias") ||
            normalized.contains("quais sao suas melhorias") ||
            normalized.contains("o que melhorou") ||
            normalized.contains("novidades da eliza") ||
            normalized.contains("atualizacoes da eliza") ||
            normalized.contains("funcoes e melhorias") ||
            normalized.contains("melhorias e funcoes")

        if (isImprovementsUiQuery) {
            val openOnCapabilities = normalized.contains("funcoes") &&
                !normalized.startsWith("quais suas melhorias") &&
                !normalized.startsWith("ver melhorias")
            return CommandResult(
                responseText = if (openOnCapabilities) {
                    ElizaIdentityAndCapabilities.buildAllCapabilitiesAndExecutionSpeech()
                } else {
                    ElizaIdentityAndCapabilities.buildImprovementsSummarySpeech()
                },
                action = ElizaAction.OpenCapabilitiesCenter(initialTab = if (openOnCapabilities) 0 else 1)
            )
        }

        // Open / explain ALL functions + how each one executes
        val isAllFunctionsCatalogQuery = normalized.contains("cada funcao") ||
            normalized.contains("todas as funcoes") ||
            normalized.contains("central de funcoes") ||
            normalized.contains("abrir funcoes") ||
            normalized.contains("ver funcoes") ||
            normalized.contains("mostrar funcoes") ||
            normalized.contains("como voce executa suas funcoes") ||
            normalized.contains("como executa cada funcao") ||
            normalized.contains("como voce executa cada")

        if (isAllFunctionsCatalogQuery) {
            return CommandResult(
                responseText = ElizaIdentityAndCapabilities.buildAllCapabilitiesAndExecutionSpeech(),
                action = ElizaAction.OpenCapabilitiesCenter(initialTab = 0)
            )
        }

        // Explain a specific function and how Eliza executes it
        val isHowItExecutesQuery = normalized.contains("como voce executa") ||
            normalized.contains("como executa") ||
            normalized.contains("como voce faz para") ||
            normalized.contains("como voce faz pra") ||
            normalized.contains("como funciona a funcao") ||
            normalized.contains("como funciona o ") ||
            normalized.contains("como funciona a ") ||
            normalized.contains("como funciona seu ") ||
            normalized.contains("como funciona sua ") ||
            normalized.contains("explique a funcao") ||
            normalized.contains("explica a funcao") ||
            normalized.contains("fale sobre a funcao") ||
            normalized.contains("diga sobre a funcao") ||
            normalized.contains("como voce consegue ")

        if (isHowItExecutesQuery) {
            ElizaIdentityAndCapabilities.findCapabilityForQuery(trimmed)?.let { matchedCapability ->
                return CommandResult(
                    responseText = ElizaIdentityAndCapabilities.buildCapabilityExplanationSpeech(matchedCapability)
                )
            }
            if (normalized.contains("funcao") || normalized.contains("funcoes")) {
                return CommandResult(
                    responseText = ElizaIdentityAndCapabilities.buildAllCapabilitiesAndExecutionSpeech(),
                    action = ElizaAction.OpenCapabilitiesCenter(initialTab = 0)
                )
            }
        }

        if (isAboutOrRoleQuery) {
            return CommandResult(
                responseText = ElizaIdentityAndCapabilities.buildAboutAndRoleSpeech(isOnline)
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
