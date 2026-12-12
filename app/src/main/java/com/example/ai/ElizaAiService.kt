package com.example.ai

import android.util.Log
import com.example.files.AttachedDeviceFile
import com.example.files.FilePayload
import com.example.system.InternetLookupContext
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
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
                    "principal e responda com precisão e naturalidade."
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
}
