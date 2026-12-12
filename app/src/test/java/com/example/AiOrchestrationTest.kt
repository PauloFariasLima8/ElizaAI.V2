package com.example

import com.example.ai.AiProviderCatalog
import com.example.ai.AiProviderTypes
import com.example.ai.DirectProviderIntent
import com.example.ai.ExternalAiUrlValidator
import com.example.ai.OrchestrationRoutingParser
import com.example.data.local.AiProviderEntity
import com.example.domain.ElizaAction
import com.example.domain.ElizaCommandEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiOrchestrationTest {

    private val sampleProviders = listOf(
        AiProviderEntity(
            id = 1L,
            displayName = "ChatGPT",
            normalizedName = "chatgpt",
            providerType = AiProviderTypes.OPENAI_COMPAT,
            baseUrl = "https://api.openai.com/v1/chat/completions",
            modelId = "gpt-4o-mini",
            encryptedApiKey = "enc_v1:dummy",
            specialty = "geral",
            enabled = true,
            isDefault = true
        ),
        AiProviderEntity(
            id = 2L,
            displayName = "Claude",
            normalizedName = "claude",
            providerType = AiProviderTypes.ANTHROPIC,
            baseUrl = "https://api.anthropic.com/v1/messages",
            modelId = "claude-3-5-sonnet-latest",
            encryptedApiKey = "enc_v1:dummy",
            specialty = "codigo",
            enabled = true,
            isDefault = false
        ),
        AiProviderEntity(
            id = 3L,
            displayName = "Mistral",
            normalizedName = "mistral",
            providerType = AiProviderTypes.OPENAI_COMPAT,
            baseUrl = "https://api.mistral.ai/v1/chat/completions",
            modelId = "mistral-large-latest",
            encryptedApiKey = "enc_v1:dummy",
            specialty = "criativo",
            enabled = false
        ),
        AiProviderEntity(
            id = 4L,
            displayName = "OpenCode",
            normalizedName = "opencode",
            providerType = AiProviderTypes.OPENAI_COMPAT,
            baseUrl = "https://opencode.ai/zen/v1/chat/completions",
            modelId = "big-pickle",
            encryptedApiKey = "enc_v1:dummy",
            specialty = "codigo",
            enabled = true,
            isDefault = false
        ),
        AiProviderEntity(
            id = 5L,
            displayName = "OpenRouter",
            normalizedName = "openrouter",
            providerType = AiProviderTypes.OPENAI_COMPAT,
            baseUrl = "https://openrouter.ai/api/v1/chat/completions",
            modelId = "openrouter/free",
            encryptedApiKey = "enc_v1:dummy",
            specialty = "pesquisa",
            enabled = true,
            isDefault = false
        ),
        AiProviderEntity(
            id = 6L,
            displayName = "Freebuff",
            normalizedName = "freebuff",
            providerType = AiProviderTypes.OPENAI_COMPAT,
            baseUrl = "https://freebuff-gateway.example.com/v1/chat/completions",
            modelId = "deepseek-chat",
            encryptedApiKey = "enc_v1:dummy",
            specialty = "codigo",
            enabled = true,
            isDefault = false
        )
    )

    @Test
    fun `catalog includes opencode openrouter and freebuff presets`() {
        val ids = AiProviderCatalog.presets.map { it.id }.toSet()
        assertTrue(ids.contains("opencode"))
        assertTrue(ids.contains("openrouter"))
        assertTrue(ids.contains("freebuff"))
    }

    @Test
    fun `validates https endpoints and normalizes base urls`() {
        assertTrue(ExternalAiUrlValidator.validateHttpsEndpoint("https://api.openai.com/v1/chat/completions").isSuccess)
        assertTrue(ExternalAiUrlValidator.validateHttpsEndpoint("https://opencode.ai/zen/v1/chat/completions").isSuccess)
        assertTrue(ExternalAiUrlValidator.validateHttpsEndpoint("https://openrouter.ai/api/v1/chat/completions").isSuccess)

        assertEquals(
            "https://opencode.ai/zen/v1/chat/completions",
            ExternalAiUrlValidator.resolveOpenAiChatCompletionsUrl("https://opencode.ai/zen/v1")
        )
        assertEquals(
            "https://openrouter.ai/api/v1/chat/completions",
            ExternalAiUrlValidator.resolveOpenAiChatCompletionsUrl("https://openrouter.ai/api/v1/")
        )
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            ExternalAiUrlValidator.resolveAnthropicMessagesUrl("https://api.anthropic.com/v1")
        )

        assertTrue(ExternalAiUrlValidator.validateHttpsEndpoint("http://api.openai.com/v1/chat/completions").isFailure)
        assertTrue(ExternalAiUrlValidator.validateHttpsEndpoint("https://localhost:8080/v1/chat").isFailure)
        assertTrue(ExternalAiUrlValidator.validateHttpsEndpoint("https://127.0.0.1/v1/chat").isFailure)
        assertTrue(ExternalAiUrlValidator.validateHttpsEndpoint("https://169.254.169.254/latest/meta-data").isFailure)
        assertTrue(ExternalAiUrlValidator.validateHttpsEndpoint("https://192.168.1.50/v1/chat").isFailure)
        assertTrue(ExternalAiUrlValidator.validateHttpsEndpoint("").isFailure)
    }

    @Test
    fun `extracts single and multi ai targets including opencode freebuff and openrouter`() {
        val opencodeResult = OrchestrationRoutingParser.extractDirectTarget(
            "Pergunte ao OpenCode como otimizar esse algoritmo",
            sampleProviders
        )
        assertTrue(opencodeResult is DirectProviderIntent.Matched)
        assertEquals("OpenCode", (opencodeResult as DirectProviderIntent.Matched).provider.displayName)

        val openRouterResult = OrchestrationRoutingParser.extractDirectTarget(
            "Via OpenRouter: explique redes neurais",
            sampleProviders
        )
        assertTrue(openRouterResult is DirectProviderIntent.Matched)
        assertEquals("OpenRouter", (openRouterResult as DirectProviderIntent.Matched).provider.displayName)

        val freebuffResult = OrchestrationRoutingParser.extractDirectTarget(
            "Pergunte ao Freebuff sobre testes unitários",
            sampleProviders
        )
        assertTrue(freebuffResult is DirectProviderIntent.Matched)
        assertEquals("Freebuff", (freebuffResult as DirectProviderIntent.Matched).provider.displayName)

        val teamResult = OrchestrationRoutingParser.extractDirectTarget(
            "Pergunte ao OpenCode e ao OpenRouter sobre arquitetura Android",
            sampleProviders
        )
        assertTrue(teamResult is DirectProviderIntent.MatchedTeam)
        val team = teamResult as DirectProviderIntent.MatchedTeam
        assertEquals(listOf("OpenCode", "OpenRouter"), team.providers.map { it.displayName })
        assertEquals("arquitetura Android", team.cleanPrompt)

        val allTeamResult = OrchestrationRoutingParser.extractDirectTarget(
            "Em equipe: crie um plano de estudos para Kotlin",
            sampleProviders
        )
        assertTrue(allTeamResult is DirectProviderIntent.AllEnabledTeam)
        assertEquals("crie um plano de estudos para Kotlin", (allTeamResult as DirectProviderIntent.AllEnabledTeam).cleanPrompt)

        val unconfigured = OrchestrationRoutingParser.extractDirectTarget(
            "Pergunte ao DeepSeek como funciona",
            sampleProviders
        )
        assertTrue(unconfigured is DirectProviderIntent.Unconfigured)
    }

    @Test
    fun `selects enabled specialty provider and skips disabled ones`() {
        val codeProvider = OrchestrationRoutingParser.selectSpecialtyProvider(
            "Escreva um código em Kotlin para ordenar uma lista",
            sampleProviders
        )
        assertEquals("Claude", codeProvider?.displayName)

        // Mistral has specialty "criativo" but is disabled
        val creativeProvider = OrchestrationRoutingParser.selectSpecialtyProvider(
            "Escreva um poema criativo sobre estrelas",
            sampleProviders
        )
        assertNull(creativeProvider)
    }

    @Test
    fun `recognizes voice commands for orchestrator modes and status`() {
        val teamCmd = ElizaCommandEngine.tryHandleCommand(
            rawMessage = "Ativar modo equipe",
            aiEnabled = true,
            isOnline = true
        )
        assertEquals(ElizaAction.SetOrchestrationMode("COLLABORATIVE"), teamCmd?.action)

        val statusCmd = ElizaCommandEngine.tryHandleCommand(
            rawMessage = "Quais IAs estão conectadas?",
            aiEnabled = true,
            isOnline = true
        )
        assertEquals(ElizaAction.OrchestratorStatus, statusCmd?.action)

        val openCmd = ElizaCommandEngine.tryHandleCommand(
            rawMessage = "Configurar OpenCode",
            aiEnabled = true,
            isOnline = true
        )
        assertEquals(ElizaAction.OpenControlCenter, openCmd?.action)
    }
}
