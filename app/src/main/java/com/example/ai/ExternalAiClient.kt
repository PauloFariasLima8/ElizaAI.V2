package com.example.ai

import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import com.example.data.local.AiProviderEntity
import com.example.files.AttachedDeviceFile
import com.example.files.FilePayload
import com.example.security.ElizaCryptoManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale

private const val TAG = "ExternalAiClient"
private const val CONNECT_TIMEOUT_MS = 12_000
private const val READ_TIMEOUT_MS = 35_000

object AiProviderTypes {
    const val OPENAI_COMPAT = "OPENAI_COMPAT"
    const val ANTHROPIC = "ANTHROPIC"
    const val GEMINI_KEY = "GEMINI_KEY"
}

data class AiProviderPreset(
    val id: String,
    val label: String,
    val defaultDisplayName: String,
    val providerType: String,
    val baseUrl: String,
    val defaultModel: String,
    val defaultSpecialty: String,
    val suggestedModels: List<String> = emptyList(),
    val supportsPublicToken: Boolean = false,
    val helperHint: String = ""
)

object AiProviderCatalog {
    val presets: List<AiProviderPreset> = listOf(
        AiProviderPreset(
            id = "opencode",
            label = "OpenCode Zen",
            defaultDisplayName = "OpenCode",
            providerType = AiProviderTypes.OPENAI_COMPAT,
            baseUrl = "https://opencode.ai/zen/v1/chat/completions",
            defaultModel = "big-pickle",
            defaultSpecialty = "codigo",
            suggestedModels = listOf(
                "big-pickle",
                "gpt-5-nano",
                "minimax-m2.5-free",
                "glm-5-free",
                "qwen3-coder",
                "claude-sonnet-4-5"
            ),
            supportsPublicToken = true,
            helperHint = "Gateway OpenCode Zen. Use sua chave Zen ou a chave pública gratuita (\"public\") para modelos free."
        ),
        AiProviderPreset(
            id = "openrouter",
            label = "OpenRouter",
            defaultDisplayName = "OpenRouter",
            providerType = AiProviderTypes.OPENAI_COMPAT,
            baseUrl = "https://openrouter.ai/api/v1/chat/completions",
            defaultModel = "openrouter/free",
            defaultSpecialty = "geral",
            suggestedModels = listOf(
                "openrouter/free",
                "deepseek/deepseek-r1:free",
                "qwen/qwen3-coder:free",
                "meta-llama/llama-3.3-70b-instruct:free",
                "openai/gpt-4o-mini",
                "anthropic/claude-3.5-sonnet"
            ),
            helperHint = "Roteador universal com modelos gratuitos (:free) e frontier usando uma única chave OpenRouter."
        ),
        AiProviderPreset(
            id = "freebuff",
            label = "Freebuff",
            defaultDisplayName = "Freebuff",
            providerType = AiProviderTypes.OPENAI_COMPAT,
            baseUrl = "https://",
            defaultModel = "deepseek-chat",
            defaultSpecialty = "codigo",
            suggestedModels = listOf(
                "deepseek-chat",
                "deepseek-v4.1-flash",
                "gpt-4o",
                "claude-sonnet-4"
            ),
            supportsPublicToken = true,
            helperHint = "Informe a URL HTTPS do seu gateway/túnel compatível com Freebuff e sua chave (ou \"public\")."
        ),
        AiProviderPreset(
            id = "openai",
            label = "OpenAI (GPT)",
            defaultDisplayName = "ChatGPT",
            providerType = AiProviderTypes.OPENAI_COMPAT,
            baseUrl = "https://api.openai.com/v1/chat/completions",
            defaultModel = "gpt-4o-mini",
            defaultSpecialty = "geral",
            suggestedModels = listOf("gpt-4o-mini", "gpt-4o", "o3-mini")
        ),
        AiProviderPreset(
            id = "anthropic",
            label = "Claude (Anthropic)",
            defaultDisplayName = "Claude",
            providerType = AiProviderTypes.ANTHROPIC,
            baseUrl = "https://api.anthropic.com/v1/messages",
            defaultModel = "claude-3-5-sonnet-latest",
            defaultSpecialty = "codigo",
            suggestedModels = listOf("claude-3-5-sonnet-latest", "claude-3-7-sonnet-latest", "claude-3-5-haiku-latest")
        ),
        AiProviderPreset(
            id = "deepseek",
            label = "DeepSeek",
            defaultDisplayName = "DeepSeek",
            providerType = AiProviderTypes.OPENAI_COMPAT,
            baseUrl = "https://api.deepseek.com/chat/completions",
            defaultModel = "deepseek-chat",
            defaultSpecialty = "codigo",
            suggestedModels = listOf("deepseek-chat", "deepseek-reasoner")
        ),
        AiProviderPreset(
            id = "groq",
            label = "Groq (Llama)",
            defaultDisplayName = "Groq",
            providerType = AiProviderTypes.OPENAI_COMPAT,
            baseUrl = "https://api.groq.com/openai/v1/chat/completions",
            defaultModel = "llama-3.3-70b-versatile",
            defaultSpecialty = "rapido",
            suggestedModels = listOf("llama-3.3-70b-versatile", "qwen-qwq-32b", "mixtral-8x7b-32768")
        ),
        AiProviderPreset(
            id = "xai",
            label = "Grok (xAI)",
            defaultDisplayName = "Grok",
            providerType = AiProviderTypes.OPENAI_COMPAT,
            baseUrl = "https://api.x.ai/v1/chat/completions",
            defaultModel = "grok-2-latest",
            defaultSpecialty = "pesquisa",
            suggestedModels = listOf("grok-2-latest", "grok-beta")
        ),
        AiProviderPreset(
            id = "mistral",
            label = "Mistral AI",
            defaultDisplayName = "Mistral",
            providerType = AiProviderTypes.OPENAI_COMPAT,
            baseUrl = "https://api.mistral.ai/v1/chat/completions",
            defaultModel = "mistral-large-latest",
            defaultSpecialty = "criativo",
            suggestedModels = listOf("mistral-large-latest", "codestral-latest")
        ),
        AiProviderPreset(
            id = "together",
            label = "Together AI",
            defaultDisplayName = "Together",
            providerType = AiProviderTypes.OPENAI_COMPAT,
            baseUrl = "https://api.together.xyz/v1/chat/completions",
            defaultModel = "meta-llama/Llama-3.3-70B-Instruct-Turbo",
            defaultSpecialty = "geral",
            suggestedModels = listOf(
                "meta-llama/Llama-3.3-70B-Instruct-Turbo",
                "Qwen/Qwen2.5-Coder-32B-Instruct"
            )
        ),
        AiProviderPreset(
            id = "gemini_key",
            label = "Gemini (Chave Própria)",
            defaultDisplayName = "Gemini API",
            providerType = AiProviderTypes.GEMINI_KEY,
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/models",
            defaultModel = "gemini-2.5-flash",
            defaultSpecialty = "pesquisa",
            suggestedModels = listOf("gemini-2.5-flash", "gemini-2.5-pro")
        ),
        AiProviderPreset(
            id = "custom",
            label = "Personalizada (OpenAI)",
            defaultDisplayName = "IA Personalizada",
            providerType = AiProviderTypes.OPENAI_COMPAT,
            baseUrl = "https://",
            defaultModel = "",
            defaultSpecialty = "geral",
            supportsPublicToken = true,
            helperHint = "Compatível com qualquer API HTTPS no formato OpenAI (/v1/chat/completions)."
        )
    )
}

object ExternalAiUrlValidator {
    private val privateIpv4Regex = Regex(
        "^(?:127\\.|10\\.|192\\.168\\.|169\\.254\\.|0\\.0\\.0\\.0|172\\.(?:1[6-9]|2\\d|3[01])\\.).*$"
    )

    fun validateHttpsEndpoint(rawUrl: String): Result<String> {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Informe a URL HTTPS da API."))
        }
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return Result.failure(IllegalArgumentException("URL da API inválida."))
        }
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        if (scheme != "https") {
            return Result.failure(IllegalArgumentException("Por segurança, a URL da API deve iniciar com https://."))
        }
        val host = uri.host?.lowercase(Locale.ROOT)?.trim().orEmpty()
        if (host.isEmpty()) {
            return Result.failure(IllegalArgumentException("URL sem domínio válido."))
        }
        if (host == "localhost" ||
            host == "::1" ||
            host == "[::1]" ||
            host.endsWith(".local") ||
            host.endsWith(".internal") ||
            privateIpv4Regex.matches(host)
        ) {
            return Result.failure(IllegalArgumentException("Endereços locais ou privados não são permitidos como endpoint externo."))
        }
        return Result.success(trimmed)
    }

    fun resolveOpenAiChatCompletionsUrl(validUrl: String): String {
        val clean = validUrl.trim().trimEnd('/')
        val lower = clean.lowercase(Locale.ROOT)
        if (lower.endsWith("/chat/completions") ||
            lower.endsWith("/completions") ||
            lower.endsWith("/responses") ||
            lower.endsWith("/messages") ||
            lower.contains(":generatecontent")
        ) {
            return clean
        }
        val path = try {
            URI(clean).path.orEmpty().trimEnd('/')
        } catch (_: Exception) {
            ""
        }
        return if (path.isEmpty()) {
            "$clean/v1/chat/completions"
        } else {
            "$clean/chat/completions"
        }
    }

    fun resolveAnthropicMessagesUrl(validUrl: String): String {
        val clean = validUrl.trim().trimEnd('/')
        val lower = clean.lowercase(Locale.ROOT)
        return when {
            lower.endsWith("/messages") -> clean
            lower.endsWith("/v1") -> "$clean/messages"
            else -> "$clean/v1/messages"
        }
    }
}

class ExternalAiClient {

    suspend fun streamOrComplete(
        provider: AiProviderEntity,
        systemInstruction: String,
        recentTurns: List<ChatTurn>,
        promptText: String,
        attachedFile: AttachedDeviceFile? = null,
        allowStreaming: Boolean = true,
        onPartialText: (String) -> Unit = {}
    ): String = withContext(Dispatchers.IO) {
        val validUrl = ExternalAiUrlValidator.validateHttpsEndpoint(provider.baseUrl).getOrThrow()
        val apiKey = ElizaCryptoManager.decrypt(provider.encryptedApiKey).trim()
        require(apiKey.isNotEmpty()) {
            "A chave de API de \"${provider.displayName}\" não pôde ser lida. Cadastre novamente."
        }
        require(provider.modelId.isNotBlank()) {
            "Modelo não configurado para \"${provider.displayName}\"."
        }

        val reply = when (provider.providerType) {
            AiProviderTypes.ANTHROPIC -> callAnthropic(
                endpointUrl = ExternalAiUrlValidator.resolveAnthropicMessagesUrl(validUrl),
                apiKey = apiKey,
                modelId = provider.modelId.trim(),
                systemInstruction = systemInstruction,
                recentTurns = recentTurns,
                promptText = promptText,
                attachedFile = attachedFile,
                allowStreaming = allowStreaming,
                onPartialText = onPartialText
            )

            AiProviderTypes.GEMINI_KEY -> callGeminiRest(
                baseUrl = validUrl,
                apiKey = apiKey,
                modelId = provider.modelId.trim(),
                systemInstruction = systemInstruction,
                recentTurns = recentTurns,
                promptText = promptText,
                attachedFile = attachedFile
            )

            else -> callOpenAiCompatibleWithRetry(
                endpointUrl = ExternalAiUrlValidator.resolveOpenAiChatCompletionsUrl(validUrl),
                apiKey = apiKey,
                modelId = provider.modelId.trim(),
                systemInstruction = systemInstruction,
                recentTurns = recentTurns,
                promptText = promptText,
                attachedFile = attachedFile,
                allowStreaming = allowStreaming,
                onPartialText = onPartialText
            )
        }

        val cleanReply = reply.trim()
        if (cleanReply.isEmpty()) {
            throw IllegalStateException("A API \"${provider.displayName}\" retornou resposta vazia.")
        }
        cleanReply
    }

    suspend fun testConnection(provider: AiProviderEntity): Result<String> = runCatching {
        streamOrComplete(
            provider = provider,
            systemInstruction = "Responda de forma muito breve em português.",
            recentTurns = emptyList(),
            promptText = "Responda apenas: Conexão ativa com sucesso.",
            attachedFile = null,
            allowStreaming = false,
            onPartialText = {}
        )
    }

    private suspend fun callOpenAiCompatibleWithRetry(
        endpointUrl: String,
        apiKey: String,
        modelId: String,
        systemInstruction: String,
        recentTurns: List<ChatTurn>,
        promptText: String,
        attachedFile: AttachedDeviceFile?,
        allowStreaming: Boolean,
        onPartialText: (String) -> Unit
    ): String {
        if (!allowStreaming) {
            return callOpenAiCompatible(
                endpointUrl = endpointUrl,
                apiKey = apiKey,
                modelId = modelId,
                systemInstruction = systemInstruction,
                recentTurns = recentTurns,
                promptText = promptText,
                attachedFile = attachedFile,
                stream = false,
                onPartialText = onPartialText
            )
        }
        return try {
            val streamed = callOpenAiCompatible(
                endpointUrl = endpointUrl,
                apiKey = apiKey,
                modelId = modelId,
                systemInstruction = systemInstruction,
                recentTurns = recentTurns,
                promptText = promptText,
                attachedFile = attachedFile,
                stream = true,
                onPartialText = onPartialText
            )
            if (streamed.isNotBlank()) {
                streamed
            } else {
                callOpenAiCompatible(
                    endpointUrl = endpointUrl,
                    apiKey = apiKey,
                    modelId = modelId,
                    systemInstruction = systemInstruction,
                    recentTurns = recentTurns,
                    promptText = promptText,
                    attachedFile = attachedFile,
                    stream = false,
                    onPartialText = onPartialText
                )
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            val msg = e.message.orEmpty()
            // Retry without streaming if provider dislikes stream=true (except explicit auth/quota errors)
            val isAuthOrQuota = msg.contains("HTTP 401") || msg.contains("HTTP 403") || msg.contains("HTTP 429")
            if (isAuthOrQuota) throw e
            Log.w(TAG, "Streaming OpenAI call failed ($msg); retrying non-streaming", e)
            callOpenAiCompatible(
                endpointUrl = endpointUrl,
                apiKey = apiKey,
                modelId = modelId,
                systemInstruction = systemInstruction,
                recentTurns = recentTurns,
                promptText = promptText,
                attachedFile = attachedFile,
                stream = false,
                onPartialText = onPartialText
            )
        }
    }

    private suspend fun callOpenAiCompatible(
        endpointUrl: String,
        apiKey: String,
        modelId: String,
        systemInstruction: String,
        recentTurns: List<ChatTurn>,
        promptText: String,
        attachedFile: AttachedDeviceFile?,
        stream: Boolean,
        onPartialText: (String) -> Unit
    ): String {
        val messagesArray = JSONArray().apply {
            if (systemInstruction.isNotBlank()) {
                put(
                    JSONObject()
                        .put("role", "system")
                        .put("content", systemInstruction)
                )
            }
            recentTurns.takeLast(8).forEach { turn ->
                put(JSONObject().put("role", "user").put("content", turn.userText))
                put(JSONObject().put("role", "assistant").put("content", turn.modelText))
            }
            put(buildOpenAiUserMessage(promptText, attachedFile))
        }

        val body = JSONObject().apply {
            put("model", modelId)
            put("messages", messagesArray)
            if (stream) {
                put("stream", true)
            }
        }.toString()

        val extraHeaders = mutableMapOf(
            "Authorization" to "Bearer $apiKey",
            "Accept" to if (stream) "text/event-stream, application/json" else "application/json"
        )
        if (endpointUrl.contains("openrouter.ai", ignoreCase = true)) {
            extraHeaders["HTTP-Referer"] = "https://eliza-ai.app"
            extraHeaders["X-Title"] = "ElizaAI"
        }

        val conn = openPostConnection(
            urlStr = endpointUrl,
            headers = extraHeaders,
            bodyJson = body
        )

        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                val errBody = readStreamSafely(conn.errorStream ?: conn.inputStream)
                throw IllegalStateException(formatHttpError(code, errBody))
            }

            val contentType = conn.contentType.orEmpty().lowercase(Locale.ROOT)
            val reader = BufferedReader(InputStreamReader(conn.inputStream, StandardCharsets.UTF_8))
            val firstLine = reader.readLine()
            val looksLikeSse = contentType.contains("text/event-stream") ||
                firstLine?.trim()?.let { it.startsWith("data:") || it.startsWith("event:") || it.startsWith(":") } == true

            if (looksLikeSse) {
                val accumulated = StringBuilder()
                reader.use {
                    var line: String? = firstLine
                    while (line != null) {
                        currentCoroutineContext().ensureActive()
                        val raw = line.trim()
                        if (raw.startsWith("data:")) {
                            val data = raw.removePrefix("data:").trim()
                            if (data == "[DONE]") break
                            if (data.isNotEmpty()) {
                                val piece = extractOpenAiDeltaOrMessageText(data)
                                if (piece.isNotEmpty()) {
                                    accumulated.append(piece)
                                    onPartialText(accumulated.toString())
                                }
                            }
                        }
                        line = it.readLine()
                    }
                }
                return accumulated.toString()
            } else {
                val rawJson = reader.use {
                    buildString {
                        if (firstLine != null) append(firstLine).append('\n')
                        append(it.readText())
                    }
                }
                val content = extractOpenAiNonStreamText(rawJson)
                if (content.isNotBlank()) {
                    onPartialText(content)
                }
                return content
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun extractOpenAiDeltaOrMessageText(jsonStr: String): String {
        return try {
            val obj = JSONObject(jsonStr)
            val choices = obj.optJSONArray("choices") ?: return ""
            if (choices.length() == 0) return ""
            val first = choices.optJSONObject(0) ?: return ""
            val delta = first.optJSONObject("delta")
            if (delta != null) {
                val content = extractFlexibleContentField(delta.opt("content"))
                if (content.isNotEmpty()) return content
            }
            val msg = first.optJSONObject("message")
            if (msg != null) {
                val content = extractFlexibleContentField(msg.opt("content"))
                if (content.isNotEmpty()) return content
            }
            first.optString("text").takeIf { it.isNotEmpty() }.orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    private fun extractOpenAiNonStreamText(rawJson: String): String {
        val obj = JSONObject(rawJson)
        val firstChoice = obj.optJSONArray("choices")?.optJSONObject(0)
        if (firstChoice != null) {
            val msg = firstChoice.optJSONObject("message")
            if (msg != null) {
                val txt = extractFlexibleContentField(msg.opt("content"))
                if (txt.isNotBlank()) return txt
                val reasoning = msg.optString("reasoning_content")
                if (reasoning.isNotBlank()) return reasoning
            }
            val choiceText = firstChoice.optString("text")
            if (choiceText.isNotBlank()) return choiceText
        }
        val outputText = obj.optString("output_text")
        if (outputText.isNotBlank()) return outputText
        val outputArr = obj.optJSONArray("output")
        if (outputArr != null) {
            val sb = StringBuilder()
            for (i in 0 until outputArr.length()) {
                val item = outputArr.optJSONObject(i) ?: continue
                val contentArr = item.optJSONArray("content") ?: continue
                for (j in 0 until contentArr.length()) {
                    val part = contentArr.optJSONObject(j) ?: continue
                    val t = part.optString("text")
                    if (t.isNotBlank()) sb.append(t)
                }
            }
            if (sb.isNotBlank()) return sb.toString()
        }
        return ""
    }

    private fun extractFlexibleContentField(raw: Any?): String {
        return when (raw) {
            is String -> raw
            is JSONArray -> buildString {
                for (i in 0 until raw.length()) {
                    when (val el = raw.opt(i)) {
                        is String -> append(el)
                        is JSONObject -> {
                            val t = el.optString("text")
                            if (t.isNotEmpty()) append(t)
                        }
                    }
                }
            }
            else -> ""
        }
    }

    private suspend fun callAnthropic(
        endpointUrl: String,
        apiKey: String,
        modelId: String,
        systemInstruction: String,
        recentTurns: List<ChatTurn>,
        promptText: String,
        attachedFile: AttachedDeviceFile?,
        allowStreaming: Boolean,
        onPartialText: (String) -> Unit
    ): String {
        val messagesArray = JSONArray().apply {
            recentTurns.takeLast(8).forEach { turn ->
                put(JSONObject().put("role", "user").put("content", turn.userText))
                put(JSONObject().put("role", "assistant").put("content", turn.modelText))
            }
            put(buildAnthropicUserMessage(promptText, attachedFile))
        }

        val body = JSONObject().apply {
            put("model", modelId)
            put("max_tokens", 2048)
            if (systemInstruction.isNotBlank()) {
                put("system", systemInstruction)
            }
            put("messages", messagesArray)
            if (allowStreaming) {
                put("stream", true)
            }
        }.toString()

        val conn = openPostConnection(
            urlStr = endpointUrl,
            headers = mapOf(
                "x-api-key" to apiKey,
                "anthropic-version" to "2023-06-01",
                "Accept" to if (allowStreaming) "text/event-stream, application/json" else "application/json"
            ),
            bodyJson = body
        )

        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                val errBody = readStreamSafely(conn.errorStream ?: conn.inputStream)
                throw IllegalStateException(formatHttpError(code, errBody))
            }

            val contentType = conn.contentType.orEmpty().lowercase(Locale.ROOT)
            val reader = BufferedReader(InputStreamReader(conn.inputStream, StandardCharsets.UTF_8))
            val firstLine = reader.readLine()
            val looksLikeSse = contentType.contains("text/event-stream") ||
                firstLine?.trim()?.let { it.startsWith("data:") || it.startsWith("event:") } == true

            if (looksLikeSse) {
                val accumulated = StringBuilder()
                reader.use {
                    var line: String? = firstLine
                    while (line != null) {
                        currentCoroutineContext().ensureActive()
                        val raw = line.trim()
                        if (raw.startsWith("data:")) {
                            val data = raw.removePrefix("data:").trim()
                            if (data.isNotEmpty()) {
                                try {
                                    val obj = JSONObject(data)
                                    if (obj.optString("type") == "content_block_delta") {
                                        val text = obj.optJSONObject("delta")?.optString("text").orEmpty()
                                        if (text.isNotEmpty()) {
                                            accumulated.append(text)
                                            onPartialText(accumulated.toString())
                                        }
                                    }
                                } catch (_: Exception) {
                                }
                            }
                        }
                        line = it.readLine()
                    }
                }
                return accumulated.toString()
            } else {
                val rawJson = reader.use {
                    buildString {
                        if (firstLine != null) append(firstLine).append('\n')
                        append(it.readText())
                    }
                }
                val obj = JSONObject(rawJson)
                val contentArr = obj.optJSONArray("content")
                val text = buildString {
                    if (contentArr != null) {
                        for (i in 0 until contentArr.length()) {
                            val item = contentArr.optJSONObject(i) ?: continue
                            if (item.optString("type") == "text") {
                                append(item.optString("text"))
                            }
                        }
                    }
                }
                if (text.isNotBlank()) {
                    onPartialText(text)
                }
                return text
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun callGeminiRest(
        baseUrl: String,
        apiKey: String,
        modelId: String,
        systemInstruction: String,
        recentTurns: List<ChatTurn>,
        promptText: String,
        attachedFile: AttachedDeviceFile?
    ): String {
        val cleanBase = baseUrl.trimEnd('/')
        val cleanModel = modelId.trim().removePrefix("models/")
        val fullEndpoint = when {
            cleanBase.contains(":generateContent") -> cleanBase
            cleanBase.endsWith("/models") -> "$cleanBase/$cleanModel:generateContent"
            else -> "$cleanBase/models/$cleanModel:generateContent"
        }

        val contentsArray = JSONArray().apply {
            recentTurns.takeLast(8).forEach { turn ->
                put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", JSONArray().put(JSONObject().put("text", turn.userText)))
                )
                put(
                    JSONObject()
                        .put("role", "model")
                        .put("parts", JSONArray().put(JSONObject().put("text", turn.modelText)))
                )
            }
            val parts = JSONArray()
            if (attachedFile != null) {
                when (val payload = attachedFile.payload) {
                    is FilePayload.ImageBitmap -> {
                        val b64 = bitmapToBase64Jpeg(payload.bitmap)
                        parts.put(
                            JSONObject().put(
                                "inline_data",
                                JSONObject().put("mime_type", "image/jpeg").put("data", b64)
                            )
                        )
                    }
                    is FilePayload.TextContent -> {
                        parts.put(JSONObject().put("text", "Arquivo (${attachedFile.displayName}):\n${payload.text}"))
                    }
                    else -> Unit
                }
            }
            parts.put(JSONObject().put("text", promptText))
            put(JSONObject().put("role", "user").put("parts", parts))
        }

        val body = JSONObject().apply {
            if (systemInstruction.isNotBlank()) {
                put(
                    "system_instruction",
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
                )
            }
            put("contents", contentsArray)
        }.toString()

        val conn = openPostConnection(
            urlStr = fullEndpoint,
            headers = mapOf(
                "x-goog-api-key" to apiKey,
                "Accept" to "application/json"
            ),
            bodyJson = body
        )

        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                val errBody = readStreamSafely(conn.errorStream ?: conn.inputStream)
                throw IllegalStateException(formatHttpError(code, errBody))
            }
            val rawJson = readStreamSafely(conn.inputStream)
            val obj = JSONObject(rawJson)
            val parts = obj.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
            return buildString {
                if (parts != null) {
                    for (i in 0 until parts.length()) {
                        append(parts.optJSONObject(i)?.optString("text").orEmpty())
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun buildOpenAiUserMessage(
        promptText: String,
        attachedFile: AttachedDeviceFile?
    ): JSONObject {
        val payload = attachedFile?.payload
        return when (payload) {
            is FilePayload.ImageBitmap -> {
                val b64 = bitmapToBase64Jpeg(payload.bitmap)
                val parts = JSONArray()
                    .put(JSONObject().put("type", "text").put("text", promptText))
                    .put(
                        JSONObject()
                            .put("type", "image_url")
                            .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64"))
                    )
                JSONObject().put("role", "user").put("content", parts)
            }

            is FilePayload.TextContent -> {
                val full = "Arquivo (${attachedFile.displayName}):\n${payload.text}\n\n$promptText"
                JSONObject().put("role", "user").put("content", full)
            }

            else -> JSONObject().put("role", "user").put("content", promptText)
        }
    }

    private fun buildAnthropicUserMessage(
        promptText: String,
        attachedFile: AttachedDeviceFile?
    ): JSONObject {
        val payload = attachedFile?.payload
        return when (payload) {
            is FilePayload.ImageBitmap -> {
                val b64 = bitmapToBase64Jpeg(payload.bitmap)
                val parts = JSONArray()
                    .put(
                        JSONObject()
                            .put("type", "image")
                            .put(
                                "source",
                                JSONObject()
                                    .put("type", "base64")
                                    .put("media_type", "image/jpeg")
                                    .put("data", b64)
                            )
                    )
                    .put(JSONObject().put("type", "text").put("text", promptText))
                JSONObject().put("role", "user").put("content", parts)
            }

            is FilePayload.TextContent -> {
                val full = "Arquivo (${attachedFile.displayName}):\n${payload.text}\n\n$promptText"
                JSONObject().put("role", "user").put("content", full)
            }

            else -> JSONObject().put("role", "user").put("content", promptText)
        }
    }

    private fun openPostConnection(
        urlStr: String,
        headers: Map<String, String>,
        bodyJson: String
    ): HttpURLConnection {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { writer ->
            writer.write(bodyJson)
            writer.flush()
        }
        return conn
    }

    private fun readStreamSafely(stream: java.io.InputStream?): String {
        if (stream == null) return ""
        return try {
            BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).use { it.readText() }
        } catch (e: Exception) {
            Log.w(TAG, "Failed reading HTTP response stream", e)
            ""
        }
    }

    private fun formatHttpError(code: Int, rawBody: String): String {
        val extracted = try {
            val json = JSONObject(rawBody)
            json.optJSONObject("error")?.optString("message")
                ?.takeIf { it.isNotBlank() }
                ?: json.optString("message").takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
        return when (code) {
            401, 403 -> "Chave de API inválida ou sem permissão (HTTP $code)."
            404 -> "Endpoint ou modelo não encontrado na API (HTTP 404)."
            429 -> "Limite de requisições ou cota da API atingido (HTTP 429)."
            else -> extracted?.let { "Erro na API ($code): ${it.take(140)}" }
                ?: "Falha na API externa (HTTP $code)."
        }
    }

    private fun bitmapToBase64Jpeg(bitmap: Bitmap): String {
        val baos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 82, baos)
        return Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
    }
}
