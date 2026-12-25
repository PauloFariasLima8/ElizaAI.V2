package com.example.ai

import android.util.Log
import com.example.data.local.AiProviderDao
import com.example.data.local.AiProviderEntity
import com.example.files.AttachedDeviceFile
import com.example.files.FilePayload
import com.example.system.InternetLookupContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.text.Normalizer
import java.util.Locale

private const val TAG = "ElizaAiOrchestrator"

object AiOrchestrationModes {
    const val COLLABORATIVE = "COLLABORATIVE"
    const val ELIZA_AUTO = "ELIZA_AUTO"
    const val EXTERNAL_PRIMARY = "EXTERNAL_PRIMARY"
    const val CONSENSUS = "CONSENSUS"
    const val ELIZA_ONLY = "ELIZA_ONLY"
}

data class OrchestratedAiResult(
    val text: String,
    val providerLabel: String
)

sealed interface DirectProviderIntent {
    data object None : DirectProviderIntent
    data class Matched(val provider: AiProviderEntity, val cleanPrompt: String) : DirectProviderIntent
    data class MatchedTeam(val providers: List<AiProviderEntity>, val cleanPrompt: String) : DirectProviderIntent
    data class AllEnabledTeam(val cleanPrompt: String) : DirectProviderIntent
    data class Unconfigured(val requestedName: String) : DirectProviderIntent
}

object OrchestrationRoutingParser {

    private val ptBrLocale = Locale.forLanguageTag("pt-BR")

    private val directAskRegex = Regex(
        pattern = "^(?:pergunte|pergunta|consulte|consulta|use|usar|chame|chama|fale|manda|envie|pede|orquestre|orquestra)\\s+(?:ao|a|o|para\\s+o|para\\s+a|pro|pra|com\\s+o|com\\s+a)\\s+([a-z0-9._-]+)(?:\\s+(?:sobre|para|que|:|-))?[\\s,:-]*(.*)$",
        options = setOf(RegexOption.IGNORE_CASE)
    )

    private val dualAskRegex = Regex(
        pattern = "^(?:pergunte|pergunta|consulte|consulta|compare|compara|orquestre|orquestra|trabalhem\\s+juntos|junte|peca\\s+para)\\s+(?:ao|a|o|para\\s+o|com\\s+o|com)?\\s*([a-z0-9._-]+)\\s+(?:e|com|\\+)\\s+(?:ao|a|o|para\\s+o|com\\s+o)?\\s*([a-z0-9._-]+)(?:\\s+(?:sobre|para|que|:|-))?[\\s,:-]*(.*)$",
        options = setOf(RegexOption.IGNORE_CASE)
    )

    private val teamPrefixRegex = Regex(
        pattern = "^(?:em\\s+equipe|modo\\s+equipe|todas\\s+as\\s+ias|com\\s+todas\\s+as\\s+ias|trabalhem\\s+juntos|junte\\s+as\\s+ias)[\\s,:-]+(.+)$",
        options = setOf(RegexOption.IGNORE_CASE)
    )

    private val viaProviderRegex = Regex(
        pattern = "^(?:via|pelo|pela|no|na)\\s+([a-z0-9._-]+)[\\s,:-]+(.+)$",
        options = setOf(RegexOption.IGNORE_CASE)
    )

    private val knownAliases = mapOf(
        "opencode" to listOf("opencode", "zen", "big-pickle"),
        "zen" to listOf("opencode", "zen"),
        "freebuff" to listOf("freebuff", "codebuff"),
        "codebuff" to listOf("freebuff", "codebuff"),
        "openrouter" to listOf("openrouter"),
        "gpt" to listOf("chatgpt", "gpt", "openai"),
        "chatgpt" to listOf("chatgpt", "gpt", "openai"),
        "openai" to listOf("openai", "chatgpt", "gpt"),
        "claude" to listOf("claude", "anthropic"),
        "anthropic" to listOf("anthropic", "claude"),
        "groq" to listOf("groq", "llama"),
        "llama" to listOf("llama", "groq", "together"),
        "deepseek" to listOf("deepseek"),
        "mistral" to listOf("mistral"),
        "together" to listOf("together"),
        "qwen" to listOf("qwen", "opencode", "openrouter"),
        "glm" to listOf("glm", "opencode"),
        "grok" to listOf("grok", "xai"),
        "xai" to listOf("xai", "grok")
    )

    private val codeKeywords = listOf(
        "codigo", "código", "programar", "python", "kotlin", "java", "javascript",
        "typescript", "sql", "bug", "erro de compilacao", "script", "regex", "api",
        "funcao", "função", "classe", "refatorar", "debug", "html", "css", "compose"
    )
    private val creativeKeywords = listOf(
        "poema", "historia", "história", "roteiro", "redacao", "redação",
        "criativo", "musica", "música", "slogan", "texto criativo"
    )
    private val researchKeywords = listOf(
        "pesquise", "pesquisa", "compare", "comparacao", "comparação", "analise profunda",
        "artigo", "estudo", "explicacao detalhada", "explicação detalhada"
    )

    fun extractDirectTarget(
        userMessage: String,
        providers: List<AiProviderEntity>
    ): DirectProviderIntent {
        val clean = userMessage.trim()
        val norm = normalize(clean)

        teamPrefixRegex.find(norm)?.let { teamMatch ->
            val tailIndex = teamMatch.groups[1]?.range?.first ?: 0
            val cleanPrompt = clean.substring(tailIndex).trim().trimStart(':', ',', '-', ' ').trim()
            if (cleanPrompt.isNotEmpty()) {
                return DirectProviderIntent.AllEnabledTeam(cleanPrompt)
            }
        }

        dualAskRegex.find(norm)?.let { dualMatch ->
            val tokenA = dualMatch.groupValues[1].trim()
            val tokenB = dualMatch.groupValues[2].trim()
            val tailIndex = dualMatch.groups[3]?.range?.first ?: clean.length
            val cleanPrompt = if (tailIndex < clean.length) {
                clean.substring(tailIndex).trim().trimStart(':', ',', '-', ' ').trim()
            } else {
                ""
            }.ifBlank { clean }

            val matchedList = listOfNotNull(
                matchProviderByToken(tokenA, providers),
                matchProviderByToken(tokenB, providers)
            ).distinctBy { it.id }

            if (matchedList.size >= 2) {
                return DirectProviderIntent.MatchedTeam(matchedList, cleanPrompt)
            }
            if (matchedList.size == 1 && (tokenA in knownAliases || tokenB in knownAliases)) {
                return DirectProviderIntent.MatchedTeam(matchedList, cleanPrompt)
            }
            val missingToken = listOf(tokenA, tokenB).firstOrNull { it in knownAliases }
            if (missingToken != null && matchedList.isEmpty()) {
                return DirectProviderIntent.Unconfigured(missingToken.replaceFirstChar { it.uppercase() })
            }
        }

        val directMatch = directAskRegex.find(norm) ?: viaProviderRegex.find(norm)
        if (directMatch != null) {
            val targetToken = directMatch.groupValues[1].trim()
            val tailIndex = directMatch.groups[2]?.range?.first ?: clean.length
            val cleanPrompt = if (tailIndex < clean.length) {
                clean.substring(tailIndex).trim().trimStart(':', ',', '-', ' ').trim()
            } else {
                ""
            }.ifBlank { clean }

            val matchedProvider = matchProviderByToken(targetToken, providers)
            if (matchedProvider != null) {
                return DirectProviderIntent.Matched(matchedProvider, cleanPrompt)
            }
            if (targetToken in knownAliases) {
                return DirectProviderIntent.Unconfigured(targetToken.replaceFirstChar { it.uppercase() })
            }
        }
        return DirectProviderIntent.None
    }

    fun selectSpecialtyProvider(
        userMessage: String,
        providers: List<AiProviderEntity>
    ): AiProviderEntity? {
        val enabled = providers.filter { it.enabled }
        if (enabled.isEmpty()) return null
        val norm = normalize(userMessage)
        val wantedSpecialty = when {
            codeKeywords.any { norm.contains(it) } -> "codigo"
            creativeKeywords.any { norm.contains(it) } -> "criativo"
            researchKeywords.any { norm.contains(it) } -> "pesquisa"
            else -> null
        } ?: return null

        return enabled.firstOrNull { normalize(it.specialty) == wantedSpecialty }
    }

    private val modelFamilyTokens = setOf("llama", "qwen", "glm")

    private fun matchProviderByToken(
        token: String,
        providers: List<AiProviderEntity>
    ): AiProviderEntity? {
        val normToken = normalize(token)
        val candidates = knownAliases[normToken] ?: listOf(normToken)
        // 1. Match by provider displayName / normalizedName / baseUrl first
        providers.firstOrNull { p ->
            val pNorm = normalize(p.displayName)
            val uNorm = normalize(p.baseUrl)
            candidates.any { alias ->
                pNorm.contains(alias) || uNorm.contains(alias)
            }
        }?.let { return it }

        // 2. Match by modelId only for model-family aliases (e.g. llama, qwen, glm)
        if (normToken in modelFamilyTokens || normToken !in knownAliases) {
            return providers.firstOrNull { p ->
                val mNorm = normalize(p.modelId)
                candidates.any { alias -> mNorm.contains(alias) }
            }
        }
        return null
    }

    fun normalize(text: String): String {
        val decomposed = Normalizer.normalize(text.lowercase(ptBrLocale), Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "").trim()
    }
}

class ElizaAiOrchestrator(
    private val builtInAi: ElizaAiService,
    private val aiProviderDao: AiProviderDao,
    private val externalClient: ExternalAiClient = ExternalAiClient()
) {

    private val externalSystemInstruction =
        "Você é parte de um sistema multi-IA orquestrado pela Eliza (assistente estilo Jarvis). " +
            "Responda com precisão, objetividade e naturalidade em português do Brasil sem markdown pesado " +
            "(evite tabelas ou excesso de asteriscos, pois a resposta pode ser lida em voz alta). " +
            "Use os dados de memória e contexto em tempo real fornecidos quando relevantes.\n\n" +
            com.example.domain.ElizaIdentityAndCapabilities.buildAiIdentityAndCapabilitiesContext()

    suspend fun orchestrateReply(
        userMessage: String,
        recentTurns: List<ChatTurn>,
        attachedFile: AttachedDeviceFile? = null,
        learnedContext: List<String> = emptyList(),
        memoryContext: List<String> = emptyList(),
        internetContext: InternetLookupContext? = null,
        useGoogleSearch: Boolean = false,
        orchestrationMode: String = AiOrchestrationModes.ELIZA_AUTO,
        onPartialText: (String) -> Unit
    ): OrchestratedAiResult {
        val allProviders = aiProviderDao.getAllOnce()
        val enabledProviders = allProviders.filter { it.enabled }

        // 1. Check if user explicitly requested one or multiple AIs by name
        when (val direct = OrchestrationRoutingParser.extractDirectTarget(userMessage, allProviders)) {
            is DirectProviderIntent.Matched -> {
                if (!direct.provider.enabled) {
                    return OrchestratedAiResult(
                        text = "A IA \"${direct.provider.displayName}\" está cadastrada, mas desativada. Ative-a em Central Eliza → IAs & APIs.",
                        providerLabel = "Orquestrador"
                    )
                }
                return callExternalWithFallback(
                    primaryProvider = direct.provider,
                    promptMessage = direct.cleanPrompt,
                    recentTurns = recentTurns,
                    attachedFile = attachedFile,
                    learnedContext = learnedContext,
                    memoryContext = memoryContext,
                    internetContext = internetContext,
                    useGoogleSearch = useGoogleSearch,
                    onPartialText = onPartialText
                )
            }

            is DirectProviderIntent.MatchedTeam -> {
                val activeTeam = direct.providers.filter { it.enabled }
                if (activeTeam.isEmpty()) {
                    return OrchestratedAiResult(
                        text = "As IAs solicitadas estão desativadas. Ative-as em Central Eliza → IAs & APIs.",
                        providerLabel = "Orquestrador"
                    )
                }
                return runCollaborativeOrchestration(
                    userMessage = direct.cleanPrompt,
                    recentTurns = recentTurns,
                    attachedFile = attachedFile,
                    learnedContext = learnedContext,
                    memoryContext = memoryContext,
                    internetContext = internetContext,
                    useGoogleSearch = useGoogleSearch,
                    providers = activeTeam,
                    onPartialText = onPartialText
                )
            }

            is DirectProviderIntent.AllEnabledTeam -> {
                if (enabledProviders.isEmpty()) {
                    return OrchestratedAiResult(
                        text = "Você ainda não tem outras IAs ativas conectadas. Abra Central Eliza → IAs & APIs para adicionar OpenCode, Freebuff, OpenRouter ou outra API.",
                        providerLabel = "Orquestrador"
                    )
                }
                return runCollaborativeOrchestration(
                    userMessage = direct.cleanPrompt,
                    recentTurns = recentTurns,
                    attachedFile = attachedFile,
                    learnedContext = learnedContext,
                    memoryContext = memoryContext,
                    internetContext = internetContext,
                    useGoogleSearch = useGoogleSearch,
                    providers = enabledProviders.take(4),
                    onPartialText = onPartialText
                )
            }

            is DirectProviderIntent.Unconfigured -> {
                return OrchestratedAiResult(
                    text = "Você ainda não cadastrou uma chave de API para ${direct.requestedName}. Abra Central Eliza → IAs & APIs para adicionar a API e eu orquestrarei com ela.",
                    providerLabel = "Orquestrador"
                )
            }

            DirectProviderIntent.None -> Unit
        }

        // Video or binary PDF attachments always stay on built-in multimodal Gemini unless user explicitly targeted another AI
        val requiresNativeMultimodal = attachedFile?.payload is FilePayload.VideoDocument ||
            attachedFile?.payload is FilePayload.BinaryDocument

        if (requiresNativeMultimodal || orchestrationMode == AiOrchestrationModes.ELIZA_ONLY || enabledProviders.isEmpty()) {
            return callBuiltInWithExternalFallback(
                userMessage = userMessage,
                recentTurns = recentTurns,
                attachedFile = attachedFile,
                learnedContext = learnedContext,
                memoryContext = memoryContext,
                internetContext = internetContext,
                useGoogleSearch = useGoogleSearch,
                fallbackProviders = if (orchestrationMode == AiOrchestrationModes.ELIZA_ONLY || requiresNativeMultimodal) {
                    emptyList()
                } else {
                    enabledProviders
                },
                onPartialText = onPartialText
            )
        }

        return when (orchestrationMode) {
            AiOrchestrationModes.COLLABORATIVE -> {
                runCollaborativeOrchestration(
                    userMessage = userMessage,
                    recentTurns = recentTurns,
                    attachedFile = attachedFile,
                    learnedContext = learnedContext,
                    memoryContext = memoryContext,
                    internetContext = internetContext,
                    useGoogleSearch = useGoogleSearch,
                    providers = enabledProviders.take(4),
                    onPartialText = onPartialText
                )
            }

            AiOrchestrationModes.EXTERNAL_PRIMARY -> {
                val primary = enabledProviders.firstOrNull { it.isDefault } ?: enabledProviders.first()
                callExternalWithFallback(
                    primaryProvider = primary,
                    promptMessage = userMessage,
                    recentTurns = recentTurns,
                    attachedFile = attachedFile,
                    learnedContext = learnedContext,
                    memoryContext = memoryContext,
                    internetContext = internetContext,
                    useGoogleSearch = useGoogleSearch,
                    onPartialText = onPartialText
                )
            }

            AiOrchestrationModes.CONSENSUS -> {
                runConsensusOrchestration(
                    userMessage = userMessage,
                    recentTurns = recentTurns,
                    attachedFile = attachedFile,
                    learnedContext = learnedContext,
                    memoryContext = memoryContext,
                    internetContext = internetContext,
                    useGoogleSearch = useGoogleSearch,
                    providers = enabledProviders.take(4),
                    onPartialText = onPartialText
                )
            }

            else -> {
                // ELIZA_AUTO: route to specialty provider if matched, otherwise built-in Eliza + fallback
                val specialtyProvider = if (attachedFile == null) {
                    OrchestrationRoutingParser.selectSpecialtyProvider(userMessage, enabledProviders)
                } else {
                    null
                }
                if (specialtyProvider != null) {
                    callExternalWithFallback(
                        primaryProvider = specialtyProvider,
                        promptMessage = userMessage,
                        recentTurns = recentTurns,
                        attachedFile = attachedFile,
                        learnedContext = learnedContext,
                        memoryContext = memoryContext,
                        internetContext = internetContext,
                        useGoogleSearch = useGoogleSearch,
                        onPartialText = onPartialText
                    )
                } else {
                    callBuiltInWithExternalFallback(
                        userMessage = userMessage,
                        recentTurns = recentTurns,
                        attachedFile = attachedFile,
                        learnedContext = learnedContext,
                        memoryContext = memoryContext,
                        internetContext = internetContext,
                        useGoogleSearch = useGoogleSearch,
                        fallbackProviders = enabledProviders,
                        onPartialText = onPartialText
                    )
                }
            }
        }
    }

    private suspend fun callExternalWithFallback(
        primaryProvider: AiProviderEntity,
        promptMessage: String,
        recentTurns: List<ChatTurn>,
        attachedFile: AttachedDeviceFile?,
        learnedContext: List<String>,
        memoryContext: List<String>,
        internetContext: InternetLookupContext?,
        useGoogleSearch: Boolean,
        onPartialText: (String) -> Unit
    ): OrchestratedAiResult {
        val enrichedPrompt = buildExternalPrompt(
            userMessage = promptMessage,
            learnedContext = learnedContext,
            memoryContext = memoryContext,
            internetContext = internetContext
        )
        return try {
            val reply = externalClient.streamOrComplete(
                provider = primaryProvider,
                systemInstruction = externalSystemInstruction,
                recentTurns = recentTurns,
                promptText = enrichedPrompt,
                attachedFile = attachedFile,
                onPartialText = onPartialText
            )
            aiProviderDao.markUsed(primaryProvider.id, System.currentTimeMillis())
            OrchestratedAiResult(text = reply, providerLabel = primaryProvider.displayName)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "External AI ${primaryProvider.displayName} failed; falling back to Eliza Gemini", e)
            val errDetail = e.message?.take(120) ?: "erro de conexão"
            val fallbackReply = builtInAi.streamReply(
                userMessage = promptMessage,
                recentTurns = recentTurns,
                attachedFile = attachedFile,
                learnedContext = learnedContext,
                memoryContext = memoryContext,
                internetContext = internetContext,
                useGoogleSearch = useGoogleSearch,
                onPartialText = onPartialText
            )
            OrchestratedAiResult(
                text = "$fallbackReply\n\n[Nota do Orquestrador: ${primaryProvider.displayName} falhou ($errDetail) — resposta gerada pelo fallback da Eliza.]",
                providerLabel = "Gemini (Fallback)"
            )
        }
    }

    private suspend fun callBuiltInWithExternalFallback(
        userMessage: String,
        recentTurns: List<ChatTurn>,
        attachedFile: AttachedDeviceFile?,
        learnedContext: List<String>,
        memoryContext: List<String>,
        internetContext: InternetLookupContext?,
        useGoogleSearch: Boolean,
        fallbackProviders: List<AiProviderEntity>,
        onPartialText: (String) -> Unit
    ): OrchestratedAiResult {
        return try {
            val reply = builtInAi.streamReply(
                userMessage = userMessage,
                recentTurns = recentTurns,
                attachedFile = attachedFile,
                learnedContext = learnedContext,
                memoryContext = memoryContext,
                internetContext = internetContext,
                useGoogleSearch = useGoogleSearch,
                onPartialText = onPartialText
            )
            OrchestratedAiResult(text = reply, providerLabel = "Eliza · Gemini")
        } catch (e: CancellationException) {
            throw e
        } catch (primaryErr: Exception) {
            if (fallbackProviders.isEmpty()) throw primaryErr
            Log.w(TAG, "Built-in Gemini failed; orchestrating fallback to external AI(s)", primaryErr)
            val enrichedPrompt = buildExternalPrompt(
                userMessage = userMessage,
                learnedContext = learnedContext,
                memoryContext = memoryContext,
                internetContext = internetContext
            )
            var lastErr: Exception = primaryErr
            for (provider in fallbackProviders) {
                try {
                    val reply = externalClient.streamOrComplete(
                        provider = provider,
                        systemInstruction = externalSystemInstruction,
                        recentTurns = recentTurns,
                        promptText = enrichedPrompt,
                        attachedFile = attachedFile,
                        onPartialText = onPartialText
                    )
                    aiProviderDao.markUsed(provider.id, System.currentTimeMillis())
                    return OrchestratedAiResult(
                        text = reply,
                        providerLabel = "${provider.displayName} (Fallback)"
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (extErr: Exception) {
                    lastErr = extErr
                }
            }
            throw lastErr
        }
    }

    private suspend fun runCollaborativeOrchestration(
        userMessage: String,
        recentTurns: List<ChatTurn>,
        attachedFile: AttachedDeviceFile?,
        learnedContext: List<String>,
        memoryContext: List<String>,
        internetContext: InternetLookupContext?,
        useGoogleSearch: Boolean,
        providers: List<AiProviderEntity>,
        onPartialText: (String) -> Unit
    ): OrchestratedAiResult = coroutineScope {
        val teamNames = listOf("Eliza") + providers.map { it.displayName }
        onPartialText("Orquestrando equipe (${teamNames.joinToString(" + ")})…")

        val enrichedPrompt = buildExternalPrompt(
            userMessage = userMessage,
            learnedContext = learnedContext,
            memoryContext = memoryContext,
            internetContext = internetContext
        )

        val elizaDeferred = async {
            runCatching {
                builtInAi.streamReply(
                    userMessage = userMessage,
                    recentTurns = recentTurns,
                    attachedFile = attachedFile,
                    learnedContext = learnedContext,
                    memoryContext = memoryContext,
                    internetContext = internetContext,
                    useGoogleSearch = useGoogleSearch,
                    onPartialText = {}
                )
            }
        }

        val specialistDeferreds = providers.map { provider ->
            val roleInstruction = buildSpecialtyCollaborationInstruction(provider)
            provider to async {
                runCatching {
                    val ans = externalClient.streamOrComplete(
                        provider = provider,
                        systemInstruction = "$externalSystemInstruction $roleInstruction",
                        recentTurns = recentTurns,
                        promptText = enrichedPrompt,
                        attachedFile = attachedFile,
                        onPartialText = {}
                    )
                    aiProviderDao.markUsed(provider.id, System.currentTimeMillis())
                    ans
                }
            }
        }

        val contributions = mutableListOf<Pair<String, String>>()
        val failedProviders = mutableListOf<String>()
        elizaDeferred.await().getOrNull()?.takeIf { it.isNotBlank() }?.let {
            contributions += "Eliza (Coordenadora)" to it
        }
        specialistDeferreds.forEach { (provider, deferred) ->
            val outcome = deferred.await()
            outcome.onSuccess { ans ->
                if (ans.isNotBlank()) {
                    contributions += "${provider.displayName} (${provider.specialty})" to ans
                }
            }.onFailure { err ->
                failedProviders += "${provider.displayName}: ${err.message?.take(90) ?: "sem resposta"}"
            }
        }

        if (contributions.isEmpty()) {
            val detail = failedProviders.takeIf { it.isNotEmpty() }?.joinToString(" | ")
                ?: "Nenhuma IA da equipe conseguiu responder no momento."
            throw IllegalStateException(detail)
        }
        val failureSuffix = if (failedProviders.isNotEmpty()) {
            "\n\n[Sem resposta de: ${failedProviders.joinToString("; ")}]"
        } else {
            ""
        }
        if (contributions.size == 1) {
            val only = contributions.first()
            val text = only.second + failureSuffix
            onPartialText(text)
            return@coroutineScope OrchestratedAiResult(text = text, providerLabel = only.first)
        }

        val synthesisPrompt = buildString {
            append("Você é a Eliza, Orquestradora Central de uma equipe de IAs trabalhando em conjunto.\n")
            append("Solicitação original do usuário: \"$userMessage\"\n\n")
            contributions.forEach { (agentLabel, answer) ->
                append("--- Contribuição de $agentLabel ---\n$answer\n\n")
            }
            append(
                "Integre as contribuições complementares em uma única resposta final coesa, bem verificada e " +
                    "direta em português do Brasil (sem markdown pesado). Aproveite detalhes técnicos/código " +
                    "dos especialistas e o contexto atual da coordenadora, mantendo fluidez natural."
            )
        }

        val synthesized = runCatching {
            builtInAi.streamReply(
                userMessage = synthesisPrompt,
                recentTurns = emptyList(),
                attachedFile = null,
                learnedContext = emptyList(),
                memoryContext = emptyList(),
                internetContext = null,
                useGoogleSearch = false,
                onPartialText = onPartialText
            )
        }.getOrElse {
            val fallbackMerged = contributions.joinToString("\n\n") { (name, answer) -> "$name:\n$answer" }
            onPartialText(fallbackMerged)
            fallbackMerged
        } + failureSuffix

        val activeLabel = buildString {
            append("Equipe: Eliza")
            val externals = contributions.drop(if (contributions.firstOrNull()?.first?.startsWith("Eliza") == true) 1 else 0)
            if (externals.isNotEmpty()) {
                append(" + ")
                append(externals.joinToString(" + ") { it.first.substringBefore(" (") })
            }
        }
        OrchestratedAiResult(text = synthesized, providerLabel = activeLabel)
    }

    private fun buildSpecialtyCollaborationInstruction(provider: AiProviderEntity): String {
        return when (OrchestrationRoutingParser.normalize(provider.specialty)) {
            "codigo" ->
                "Seu papel na equipe é Especialista em Código e Arquitetura (${provider.modelId}). " +
                    "Foque em soluções técnicas corretas, casos de borda e precisão lógica."
            "pesquisa" ->
                "Seu papel na equipe é Especialista em Pesquisa e Análise (${provider.modelId}). " +
                    "Foque em fatos, comparações claras e profundidade conceitual."
            "criativo" ->
                "Seu papel na equipe é Especialista Criativo (${provider.modelId}). " +
                    "Traga clareza expressiva, boas ideias e estrutura envolvente."
            "rapido" ->
                "Seu papel na equipe é Síntese Rápida (${provider.modelId}). " +
                    "Entregue os pontos essenciais com máxima objetividade."
            else ->
                "Seu papel na equipe é Consultor Geral (${provider.modelId}). " +
                    "Traga uma segunda opinião independente para enriquecer a resposta final."
        }
    }

    private suspend fun runConsensusOrchestration(
        userMessage: String,
        recentTurns: List<ChatTurn>,
        attachedFile: AttachedDeviceFile?,
        learnedContext: List<String>,
        memoryContext: List<String>,
        internetContext: InternetLookupContext?,
        useGoogleSearch: Boolean,
        providers: List<AiProviderEntity>,
        onPartialText: (String) -> Unit
    ): OrchestratedAiResult = coroutineScope {
        val participantNames = listOf("Eliza") + providers.map { it.displayName }
        onPartialText("Consultando em paralelo (${participantNames.joinToString(" + ")})…")

        val enrichedPrompt = buildExternalPrompt(
            userMessage = userMessage,
            learnedContext = learnedContext,
            memoryContext = memoryContext,
            internetContext = internetContext
        )

        val geminiDeferred = async {
            runCatching {
                builtInAi.streamReply(
                    userMessage = userMessage,
                    recentTurns = recentTurns,
                    attachedFile = attachedFile,
                    learnedContext = learnedContext,
                    memoryContext = memoryContext,
                    internetContext = internetContext,
                    useGoogleSearch = useGoogleSearch,
                    onPartialText = {}
                )
            }
        }

        val externalDeferreds = providers.map { provider ->
            provider to async {
                runCatching {
                    val ans = externalClient.streamOrComplete(
                        provider = provider,
                        systemInstruction = externalSystemInstruction,
                        recentTurns = recentTurns,
                        promptText = enrichedPrompt,
                        attachedFile = attachedFile,
                        onPartialText = {}
                    )
                    aiProviderDao.markUsed(provider.id, System.currentTimeMillis())
                    ans
                }
            }
        }

        val contributions = mutableListOf<Pair<String, String>>()
        val failedProviders = mutableListOf<String>()
        geminiDeferred.await().getOrNull()?.takeIf { it.isNotBlank() }?.let {
            contributions += "Eliza (Gemini)" to it
        }
        externalDeferreds.forEach { (provider, deferred) ->
            deferred.await().onSuccess { ans ->
                if (ans.isNotBlank()) {
                    contributions += provider.displayName to ans
                }
            }.onFailure { err ->
                failedProviders += "${provider.displayName}: ${err.message?.take(90) ?: "sem resposta"}"
            }
        }

        if (contributions.isEmpty()) {
            val detail = failedProviders.takeIf { it.isNotEmpty() }?.joinToString(" | ")
                ?: "Nenhuma das IAs configuradas conseguiu responder no modo Consenso."
            throw IllegalStateException(detail)
        }
        val failureSuffix = if (failedProviders.isNotEmpty()) {
            "\n\n[Sem resposta de: ${failedProviders.joinToString("; ")}]"
        } else {
            ""
        }
        if (contributions.size == 1) {
            val only = contributions.first()
            val text = only.second + failureSuffix
            onPartialText(text)
            return@coroutineScope OrchestratedAiResult(text = text, providerLabel = only.first)
        }

        // Synthesize a unified response using Eliza
        val synthesisPrompt = buildString {
            append("Você recebeu respostas independentes de múltiplas IAs para a pergunta do usuário: \"$userMessage\".\n\n")
            contributions.forEach { (name, answer) ->
                append("--- Resposta de $name ---\n$answer\n\n")
            }
            append(
                "Sintetize uma única resposta clara, precisa e natural em português do Brasil combinando " +
                    "os melhores pontos sem markdown pesado."
            )
        }

        val synthesized = runCatching {
            builtInAi.streamReply(
                userMessage = synthesisPrompt,
                recentTurns = emptyList(),
                attachedFile = null,
                learnedContext = emptyList(),
                memoryContext = emptyList(),
                internetContext = null,
                useGoogleSearch = false,
                onPartialText = onPartialText
            )
        }.getOrElse {
            val combined = contributions.joinToString("\n\n") { (name, answer) -> "$name:\n$answer" }
            onPartialText(combined)
            combined
        } + failureSuffix

        val label = "Consenso (${contributions.joinToString(" + ") { it.first }})"
        OrchestratedAiResult(text = synthesized, providerLabel = label)
    }

    private fun buildExternalPrompt(
        userMessage: String,
        learnedContext: List<String>,
        memoryContext: List<String>,
        internetContext: InternetLookupContext?
    ): String {
        val contextHeader = buildString {
            if (memoryContext.isNotEmpty()) {
                append("Preferências e memória do usuário:\n")
                append(memoryContext.take(12).joinToString("\n") { "- $it" })
                append("\n\n")
            }
            if (learnedContext.isNotEmpty()) {
                append("Comandos aprendidos:\n")
                append(learnedContext.take(10).joinToString("\n") { "- $it" })
                append("\n\n")
            }
            if (internetContext != null) {
                append("Data e hora atual: ${internetContext.currentDateTime}\n")
                if (internetContext.summaryText.isNotBlank()) {
                    append("Contexto da internet:\n${internetContext.summaryText}\n\n")
                }
            }
        }
        return if (contextHeader.isEmpty()) userMessage else "${contextHeader}Solicitação: $userMessage"
    }
}
