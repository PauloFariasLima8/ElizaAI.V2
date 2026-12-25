package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.domain.ElizaIdentityAndCapabilities
import com.example.files.AttachedDeviceFile
import com.example.files.FilePayload
import com.example.files.ProvisionFileSpec
import com.example.projects.HardwareComponentDetail
import com.example.projects.HardwareVisionHelper
import com.example.projects.HardwareVisionReport
import com.example.projects.WiringConnectionItem
import com.example.system.InternetLookupContext
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "ElizaAiService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class ChatTurn(
    val userText: String,
    val modelText: String
)

data class ProvisionPlanResult(
    val summary: String,
    val files: List<ProvisionFileSpec>
)

class ElizaAiService {

    private val elizaSystemInstruction: Content by lazy {
        content {
            text(
                "Você é Eliza, uma assistente pessoal inteligente no estilo Jarvis, precisa, " +
                    "cordial e eficiente, que se comunica em português do Brasil. Responda de forma " +
                    "clara, natural e objetiva (sem markdown pesado como tabelas ou excesso de " +
                    "asteriscos, pois suas respostas também são lidas em voz alta). Você tem acesso " +
                    "à internet (pesquisa na web e contexto em tempo real quando fornecido no prompt) " +
                    "e comandos nativos no aplicativo para consultar o clima, ajustar o volume, abrir " +
                    "ou gerenciar apps, preparar mensagens no WhatsApp e ler arquivos anexados. " +
                    "Quando houver dados em tempo real da internet no prompt, use-os como fonte " +
                    "principal e responda com precisão e naturalidade.\n\n" +
                    ElizaIdentityAndCapabilities.buildAiIdentityAndCapabilitiesContext()
            )
        }
    }

    private fun createModel(
        modelName: String,
        level: ThinkingLevel,
        enableGoogleSearch: Boolean
    ): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            tools = if (enableGoogleSearch) listOf(Tool.googleSearch()) else null,
            systemInstruction = elizaSystemInstruction
        )

    private val primaryModel by lazy {
        // gemini-4-hydrogen defaults to HIGH and rejects MINIMAL with HTTP 400.
        createModel(modelName = "gemini-4-hydrogen", level = ThinkingLevel.LOW, enableGoogleSearch = false)
    }

    private val fallbackModel by lazy {
        createModel(modelName = "gemini-3.5-flash-lite", level = ThinkingLevel.MINIMAL, enableGoogleSearch = false)
    }

    private val primaryGroundedModel by lazy {
        createModel(modelName = "gemini-4-hydrogen", level = ThinkingLevel.LOW, enableGoogleSearch = true)
    }

    private val fallbackGroundedModel by lazy {
        createModel(modelName = "gemini-3.5-flash-lite", level = ThinkingLevel.MINIMAL, enableGoogleSearch = true)
    }

    private val provisionSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "summary" to Schema.string("Resumo curto em português do que foi provisionado."),
                "files" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "relativePath" to Schema.string("Caminho relativo do arquivo dentro do projeto, ex: Dockerfile ou src/server.ts"),
                            "content" to Schema.string("Conteúdo completo e válido do arquivo.")
                        ),
                        optionalProperties = emptyList()
                    ),
                    description = "Lista de arquivos de infraestrutura ou código a serem criados ou atualizados."
                )
            ),
            optionalProperties = emptyList()
        )
    }

    private fun createProvisionModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = provisionSchema
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = content {
                text(
                    "Você é um arquiteto de software e engenheiro DevOps sênior da ElizaAI. " +
                        "Gere artefatos de projeto completos, seguros, sem segredos hardcoded e prontos para execução."
                )
            }
        )

    private val primaryProvisionModel by lazy {
        createProvisionModel(modelName = "gemini-4-hydrogen", level = ThinkingLevel.LOW)
    }

    private val fallbackProvisionModel by lazy {
        createProvisionModel(modelName = "gemini-3.5-flash-lite", level = ThinkingLevel.MINIMAL)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private fun isUnsupportedSearchToolError(e: Exception): Boolean {
        val msg = e.message.orEmpty().lowercase()
        if ("app check" in msg) return false
        return "google_search" in msg ||
            "googlesearch" in msg ||
            "grounding" in msg ||
            ("tool" in msg && ("not supported" in msg || "unsupported" in msg || "invalid" in msg)) ||
            "billing" in msg
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun streamReply(
        userMessage: String,
        recentTurns: List<ChatTurn>,
        attachedFile: AttachedDeviceFile? = null,
        learnedContext: List<String> = emptyList(),
        memoryContext: List<String> = emptyList(),
        internetContext: InternetLookupContext? = null,
        useGoogleSearch: Boolean = false,
        onPartialText: (String) -> Unit
    ): String {
        val history = buildList {
            recentTurns.takeLast(8).forEach { turn ->
                add(content("user") { text(turn.userText) })
                add(content("model") { text(turn.modelText) })
            }
        }

        val contextHeader = buildString {
            if (memoryContext.isNotEmpty()) {
                append("Preferências e memória de longo prazo do usuário:\n")
                append(memoryContext.take(15).joinToString("\n") { "- $it" })
                append("\n\n")
            }
            if (learnedContext.isNotEmpty()) {
                append("Memórias e comandos que o usuário te ensinou anteriormente:\n")
                append(learnedContext.take(15).joinToString("\n") { "- $it" })
                append("\n\n")
            }
            if (internetContext != null) {
                append("Data e hora atual no dispositivo: ${internetContext.currentDateTime}\n")
                if (internetContext.summaryText.isNotBlank()) {
                    append("Informações atualizadas obtidas da internet:\n")
                    append(internetContext.summaryText)
                    append("\n\n")
                }
            }
        }

        val effectivePrompt = if (contextHeader.isEmpty()) {
            userMessage
        } else {
            "${contextHeader}Solicitação atual do usuário: $userMessage"
        }

        val promptContent: Content = if (attachedFile == null) {
            content("user") { text(effectivePrompt) }
        } else {
            content("user") {
                when (val payload = attachedFile.payload) {
                    is FilePayload.TextContent -> {
                        text(
                            "${contextHeader}Arquivo do dispositivo: ${attachedFile.displayName} " +
                                "(${attachedFile.mimeType})\n\n" +
                                "Conteúdo do arquivo:\n${payload.text}\n\n" +
                                "Solicitação do usuário: $userMessage"
                        )
                    }

                    is FilePayload.ImageBitmap -> {
                        image(payload.bitmap)
                        text("${contextHeader}Imagem ou captura de tela anexada (${attachedFile.displayName}): $userMessage")
                    }

                    is FilePayload.VideoDocument -> {
                        inlineData(payload.bytes, payload.mimeType)
                        text("${contextHeader}Vídeo anexado (${attachedFile.displayName}, duração ${payload.durationLabel}): $userMessage")
                    }

                    is FilePayload.BinaryDocument -> {
                        inlineData(payload.bytes, payload.mimeType)
                        text("${contextHeader}Arquivo anexado (${attachedFile.displayName}): $userMessage")
                    }
                }
            }
        }

        suspend fun streamFrom(primary: GenerativeModel, fallback: GenerativeModel): String {
            return runWithFallback(primary = primary, fallback = fallback) { model ->
                val chat = model.startChat(history = history)
                val accumulated = StringBuilder()
                chat.sendMessageStream(promptContent).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        accumulated.append(delta)
                        onPartialText(accumulated.toString())
                    }
                }
                accumulated.toString().trim()
            }
        }

        val fullText = if (useGoogleSearch && attachedFile == null) {
            try {
                streamFrom(primary = primaryGroundedModel, fallback = fallbackGroundedModel)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isUnsupportedSearchToolError(e)) {
                    Log.w(TAG, "Google Search grounding unsupported on this model/tier; using standard model with live context", e)
                    streamFrom(primary = primaryModel, fallback = fallbackModel)
                } else {
                    throw e
                }
            }
        } else {
            streamFrom(primary = primaryModel, fallback = fallbackModel)
        }

        if (fullText.isBlank()) {
            throw IllegalStateException("O modelo retornou uma resposta vazia.")
        }
        return fullText
    }

    suspend fun transcribeVoiceWav(wavBytes: ByteArray): String {
        if (wavBytes.size <= 44) return ""
        val prompt = content("user") {
            inlineData(wavBytes, "audio/wav")
            text(
                "Transcreva exatamente o que foi falado em português do Brasil neste áudio. " +
                    "Responda apenas com a transcrição limpa, sem aspas, sem prefixos e sem explicações. " +
                    "Se houver apenas silêncio ou ruído sem fala compreensível, responda exatamente VAZIO."
            )
        }
        val text = runWithFallback(primary = primaryModel, fallback = fallbackModel) { model ->
            val resp = model.generateContent(prompt)
            resp.text.orEmpty().trim()
        }
        if (text.equals("VAZIO", ignoreCase = true)) return ""
        return text.trim().trim('"', '“', '”')
    }

    suspend fun generateStructuredProvisionPlan(prompt: String): ProvisionPlanResult {
        val rawJson = runWithFallback(
            primary = primaryProvisionModel,
            fallback = fallbackProvisionModel
        ) { model ->
            val sb = StringBuilder()
            model.generateContentStream(content("user") { text(prompt) }).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    sb.append(delta)
                }
            }
            sb.toString().trim()
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException("O modelo não retornou um plano de provisionamento.")
        }

        val jsonObj = JSONObject(rawJson)
        val summary = jsonObj.optString("summary", "Arquivos provisionados pela Eliza.").trim()
        val filesArr = jsonObj.optJSONArray("files")
        val specs = buildList {
            if (filesArr != null) {
                for (i in 0 until filesArr.length()) {
                    val item = filesArr.optJSONObject(i) ?: continue
                    val path = item.optString("relativePath").trim().trimStart('/')
                    val body = item.optString("content")
                    if (path.isNotBlank() && body.isNotBlank()) {
                        add(ProvisionFileSpec(relativePath = path, content = body))
                    }
                }
            }
        }
        if (specs.isEmpty()) {
            throw IllegalStateException("Nenhum arquivo válido foi gerado no plano.")
        }
        return ProvisionPlanResult(summary = summary, files = specs)
    }

    private val hardwareVisionSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "title" to Schema.string("Nome e modelo exato do objeto, placa ou circuito identificado."),
                "category" to Schema.string("Categoria técnica, ex: Computador de Placa Única (SBC), Microcontrolador, PCB, Sensor, Protoboard, Mecânica."),
                "confidenceNote" to Schema.string("Grau de confiança e o que não está visível/legível na foto (sem inventar dados)."),
                "summary" to Schema.string("Resumo técnico claro e natural em português do Brasil explicando o que é e como usar em projetos."),
                "components" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "name" to Schema.string("Nome do componente visível."),
                            "locationOnImage" to Schema.string("Posição aproximada na imagem (ex: borda superior, centro, esquerda)."),
                            "function" to Schema.string("Explicação clara de como este componente funciona na prática."),
                            "specs" to Schema.string("Especificações técnicas relevantes (tensão, corrente, pinos, protocolo I2C/SPI/UART/PWM etc.)."),
                            "projectTip" to Schema.string("Dica prática ou cuidado ao integrar este componente em um projeto.")
                        ),
                        optionalProperties = emptyList()
                    ),
                    description = "Todos os principais componentes visíveis na imagem."
                ),
                "schematicDiagram" to Schema.string("Diagrama esquemático / blocos e conexões em texto monoespaçado ASCII/Unicode simples, até 70 colunas por linha."),
                "wiringConnections" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "pinOrPort" to Schema.string("Identificação do pino, conector ou porta."),
                            "signalOrRole" to Schema.string("Sinal elétrico ou função do pino/porta."),
                            "voltageOrProtocol" to Schema.string("Tensão elétrica ou protocolo de comunicação."),
                            "connectTo" to Schema.string("Onde conectar em um projeto típico.")
                        ),
                        optionalProperties = emptyList()
                    ),
                    description = "Pinagem e ligações principais recomendadas."
                ),
                "safetyNotes" to Schema.array(
                    items = Schema.string("Aviso técnico ou de segurança elétrica/térmica."),
                    description = "Cuidados críticos de energia, polaridade, tensão e manuseio."
                ),
                "projectIdeas" to Schema.array(
                    items = Schema.string("Ideia prática de projeto usando este objeto/placa."),
                    description = "Sugestões úteis de projetos."
                ),
                "nextSteps" to Schema.array(
                    items = Schema.string("Passo prático de montagem, configuração ou teste."),
                    description = "Próximos passos objetivos para colocar em funcionamento."
                )
            ),
            optionalProperties = emptyList()
        )
    }

    private fun createHardwareVisionModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = hardwareVisionSchema
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = content {
                text(
                    "Você é o módulo de engenharia eletrônica, robótica e análise de hardware da assistente Eliza " +
                        "(criada por ${ElizaIdentityAndCapabilities.CREATOR_NAME}). Analise fotos de placas (Raspberry Pi, " +
                        "Arduino, ESP32, PCBs), sensores, protoboards, circuitos e peças de projetos com precisão técnica " +
                        "em português do Brasil. Explique como cada componente funciona, entregue um diagrama esquemático " +
                        "limpo em ASCII/Unicode, liste pinagem/conexões e destaque avisos elétricos de segurança. " +
                        "Nunca invente marcas ou valores ilegíveis na foto."
                )
            }
        )

    private val primaryHardwareVisionModel by lazy {
        createHardwareVisionModel(modelName = "gemini-4-hydrogen", level = ThinkingLevel.LOW)
    }

    private val fallbackHardwareVisionModel by lazy {
        createHardwareVisionModel(modelName = "gemini-3.5-flash-lite", level = ThinkingLevel.MINIMAL)
    }

    suspend fun analyzeProjectHardwareImage(
        bitmap: Bitmap,
        customFocus: String? = null
    ): HardwareVisionReport {
        val promptContent = content("user") {
            image(bitmap)
            text(HardwareVisionHelper.buildAnalysisPrompt(customFocus))
        }

        val rawJson = runWithFallback(
            primary = primaryHardwareVisionModel,
            fallback = fallbackHardwareVisionModel
        ) { model ->
            val sb = StringBuilder()
            model.generateContentStream(promptContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    sb.append(delta)
                }
            }
            sb.toString().trim()
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException("O modelo não retornou dados da análise técnica da imagem.")
        }

        val obj = JSONObject(rawJson)
        val components = buildList {
            val arr = obj.optJSONArray("components") ?: return@buildList
            for (i in 0 until arr.length()) {
                val c = arr.optJSONObject(i) ?: continue
                val name = c.optString("name").trim()
                if (name.isBlank()) continue
                add(
                    HardwareComponentDetail(
                        name = name,
                        locationOnImage = c.optString("locationOnImage").trim(),
                        function = c.optString("function").trim(),
                        specs = c.optString("specs").trim(),
                        projectTip = c.optString("projectTip").trim()
                    )
                )
            }
        }
        val wiring = buildList {
            val arr = obj.optJSONArray("wiringConnections") ?: return@buildList
            for (i in 0 until arr.length()) {
                val w = arr.optJSONObject(i) ?: continue
                val pin = w.optString("pinOrPort").trim()
                if (pin.isBlank()) continue
                add(
                    WiringConnectionItem(
                        pinOrPort = pin,
                        signalOrRole = w.optString("signalOrRole").trim(),
                        voltageOrProtocol = w.optString("voltageOrProtocol").trim(),
                        connectTo = w.optString("connectTo").trim()
                    )
                )
            }
        }
        fun JSONObject.optStringList(key: String): List<String> = buildList {
            val arr = optJSONArray(key) ?: return@buildList
            for (i in 0 until arr.length()) {
                val value = arr.optString(i).trim()
                if (value.isNotBlank()) add(value)
            }
        }

        val title = obj.optString("title").trim().ifBlank { "Objeto / Hardware analisado" }
        return HardwareVisionReport(
            title = title,
            category = obj.optString("category").trim().ifBlank { "Hardware & Projetos" },
            confidenceNote = obj.optString("confidenceNote").trim(),
            summary = obj.optString("summary").trim(),
            components = components,
            schematicDiagram = obj.optString("schematicDiagram").trim(),
            wiringConnections = wiring,
            safetyNotes = obj.optStringList("safetyNotes"),
            projectIdeas = obj.optStringList("projectIdeas"),
            nextSteps = obj.optStringList("nextSteps"),
            rawUserPrompt = customFocus
        )
    }
}
