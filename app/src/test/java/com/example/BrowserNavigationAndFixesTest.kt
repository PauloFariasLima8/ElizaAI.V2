package com.example

import com.example.ai.ExternalAiUrlValidator
import com.example.domain.ElizaAction
import com.example.domain.ElizaCommandEngine
import com.example.domain.ElizaIdentityAndCapabilities
import com.example.system.DeviceNavigationEngine
import com.example.system.InternetLookupService
import com.example.ui.screens.ElizaBrowserUrlHelper
import com.example.voice.EnrolledVoiceCandidate
import com.example.voice.SpeakerMatchResult
import com.example.voice.SpeakerRecognitionEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class BrowserNavigationAndFixesTest {

    @Test
    fun `browser url helper sanitizes unsafe schemes upgrades bare domains and searches queries`() {
        assertEquals("https://duckduckgo.com", ElizaBrowserUrlHelper.normalizeBrowserInput(""))
        assertEquals("https://duckduckgo.com", ElizaBrowserUrlHelper.normalizeBrowserInput("javascript:alert(1)"))
        assertEquals("https://duckduckgo.com", ElizaBrowserUrlHelper.normalizeBrowserInput("file:///etc/passwd"))
        assertEquals("https://duckduckgo.com", ElizaBrowserUrlHelper.normalizeBrowserInput("content://secret/item"))
        assertEquals("https://duckduckgo.com", ElizaBrowserUrlHelper.normalizeBrowserInput("data:text/html,hi"))

        assertEquals("https://g1.globo.com", ElizaBrowserUrlHelper.normalizeBrowserInput("g1.globo.com"))
        assertEquals("https://kotlinlang.org/docs", ElizaBrowserUrlHelper.normalizeBrowserInput("https://kotlinlang.org/docs"))

        val searchUrl = ElizaBrowserUrlHelper.normalizeBrowserInput("como fazer café coado")
        assertTrue(searchUrl.startsWith("https://duckduckgo.com/?q="))
        assertTrue(ElizaBrowserUrlHelper.isSafeWebUrl(searchUrl))
        assertFalse(ElizaBrowserUrlHelper.isSafeWebUrl("javascript:void(0)"))
    }

    @Test
    fun `command engine parses integrated browser commands without breaking legacy OpenUrl`() {
        val openBrowser = ElizaCommandEngine.tryHandleCommand("abrir navegador", aiEnabled = true, isOnline = true)
        assertTrue(openBrowser?.action is ElizaAction.OpenInBrowser)
        assertEquals("https://duckduckgo.com", (openBrowser?.action as ElizaAction.OpenInBrowser).url)

        val openSite = ElizaCommandEngine.tryHandleCommand("abrir site g1.globo.com", aiEnabled = true, isOnline = true)
        assertTrue(openSite?.action is ElizaAction.OpenInBrowser)
        val openSiteAction = openSite?.action as ElizaAction.OpenInBrowser
        assertEquals("https://g1.globo.com", openSiteAction.url)
        assertFalse(openSiteAction.autoReadAfterLoad)

        val readSite = ElizaCommandEngine.tryHandleCommand(
            "abrir e ler site wikipedia.org",
            aiEnabled = true,
            isOnline = true
        )
        assertTrue(readSite?.action is ElizaAction.OpenInBrowser)
        val readAction = readSite?.action as ElizaAction.OpenInBrowser
        assertEquals("https://wikipedia.org", readAction.url)
        assertTrue(readAction.autoReadAfterLoad)

        val searchInBrowser = ElizaCommandEngine.tryHandleCommand(
            "pesquisar no navegador compose webview",
            aiEnabled = true,
            isOnline = true
        )
        assertTrue(searchInBrowser?.action is ElizaAction.OpenInBrowser)
        assertTrue((searchInBrowser?.action as ElizaAction.OpenInBrowser).url.contains("duckduckgo.com/?q="))

        // Preserve legacy behavior expected by ElizaCommandEngineTest
        val legacyGoogle = ElizaCommandEngine.tryHandleCommand(
            "pesquisar na internet carros elétricos",
            aiEnabled = true,
            isOnline = true
        )
        assertTrue(legacyGoogle?.action is ElizaAction.OpenUrl)
    }

    @Test
    fun `command engine parses step by step GPS and travel mode commands`() {
        val driving = ElizaCommandEngine.tryHandleCommand("me guie até a Avenida Paulista", aiEnabled = true, isOnline = true)
        assertEquals(ElizaAction.NavigateGps("Avenida Paulista", "driving"), driving?.action)

        val walking = ElizaCommandEngine.tryHandleCommand("como chegar a pé na Praça da Sé", aiEnabled = true, isOnline = true)
        assertEquals(ElizaAction.NavigateGps("Praça da Sé", "foot"), walking?.action)

        val nextStep = ElizaCommandEngine.tryHandleCommand("próximo passo", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.NextNavigationStep, nextStep?.action)

        val prevStep = ElizaCommandEngine.tryHandleCommand("passo anterior", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.PreviousNavigationStep, prevStep?.action)

        val repeatStep = ElizaCommandEngine.tryHandleCommand("repetir passo", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.RepeatNavigationStep, repeatStep?.action)
    }

    @Test
    fun `internet lookup extracts bare domains and parses duckduckgo html results`() {
        assertEquals("https://uol.com.br", InternetLookupService.extractTargetUrl("leia uol.com.br hoje"))
        assertTrue(InternetLookupService.needsLiveInternetLookup("resuma github.com/google"))

        val sampleHtml = """
            <div class="result">
              <a class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fkotlinlang.org%2F&amp;rut=1">Kotlin <b>Language</b></a>
              <a class="result__snippet">Official Kotlin &amp; Compose docs.</a>
            </div>
        """.trimIndent()
        val parsed = InternetLookupService.parseDuckDuckGoHtml(sampleHtml)
        assertNotNull(parsed)
        assertTrue(parsed!!.contains("Kotlin Language"))
        assertTrue(parsed.contains("https://kotlinlang.org/"))
        assertTrue(parsed.contains("Official Kotlin & Compose docs."))
    }

    @Test
    fun `device navigation engine formats Portuguese maneuvers distances and durations`() {
        val depart = DeviceNavigationEngine.formatManeuverPt(
            type = "depart",
            modifier = "straight",
            streetName = "Rua Augusta",
            distanceMeters = 250.0
        )
        assertEquals("Siga pela Rua Augusta (250 m)", depart)

        val turnLeft = DeviceNavigationEngine.formatManeuverPt(
            type = "turn",
            modifier = "left",
            streetName = "Avenida Paulista",
            distanceMeters = 1450.0
        )
        assertEquals("Vire à esquerda na Avenida Paulista (1,5 km)", turnLeft)

        val roundabout = DeviceNavigationEngine.formatManeuverPt(
            type = "roundabout",
            modifier = "",
            streetName = "Rua Vergueiro",
            distanceMeters = 300.0,
            exitNumber = 2
        )
        assertEquals("Na rotatória, entre pela 2ª saída na Rua Vergueiro (300 m)", roundabout)

        val arrive = DeviceNavigationEngine.formatManeuverPt(
            type = "arrive",
            modifier = "",
            streetName = "Avenida Paulista",
            distanceMeters = 0.0
        )
        assertEquals("Você chegou ao seu destino", arrive)

        assertEquals("5 min", DeviceNavigationEngine.formatDurationPt(300.0))
        assertEquals("1h 15min", DeviceNavigationEngine.formatDurationPt(4500.0))
        assertEquals("2h", DeviceNavigationEngine.formatDurationPt(7200.0))
    }

    @Test
    fun `speaker recognition tolerates dc offset and lower volume probe matching`() {
        fun synthVoice(
            f0Hz: Double,
            formantHz: Double,
            amplitude: Double,
            dcBias: Int,
            durationMs: Int = 1500
        ): ShortArray {
            val total = (SpeakerRecognitionEngine.SAMPLE_RATE * durationMs) / 1000
            return ShortArray(total) { i ->
                val t = i.toDouble() / SpeakerRecognitionEngine.SAMPLE_RATE
                val s = 0.45 * sin(2.0 * PI * f0Hz * t) +
                    0.25 * sin(2.0 * PI * (f0Hz * 2.0) * t) +
                    0.20 * sin(2.0 * PI * formantHz * t) +
                    0.10 * sin(2.0 * PI * (formantHz * 1.4) * t)
                ((s * amplitude) + dcBias).toInt().coerceIn(-32767, 32767).toShort()
            }
        }

        val enrollPcm = synthVoice(f0Hz = 125.0, formantHz = 600.0, amplitude = 9500.0, dcBias = 250)
        val quietProbe = synthVoice(f0Hz = 127.0, formantHz = 610.0, amplitude = 2400.0, dcBias = -180, durationMs = 1100)
        val imposterPcm = synthVoice(f0Hz = 245.0, formantHz = 1750.0, amplitude = 9500.0, dcBias = 0)

        val ownerPrint = SpeakerRecognitionEngine.extractVoiceprint(enrollPcm)
        val imposterPrint = SpeakerRecognitionEngine.extractVoiceprint(imposterPcm)
        assertNotNull(ownerPrint)
        assertNotNull(imposterPrint)
        assertTrue(ownerPrint!!.quality.isSufficientForEnrollment)

        val candidates = listOf(
            EnrolledVoiceCandidate(1L, "Paulo", isOwner = true, isAllowed = true, embedding = ownerPrint.embedding),
            EnrolledVoiceCandidate(2L, "Visitante", isOwner = false, isAllowed = false, embedding = imposterPrint!!.embedding)
        )

        val match = SpeakerRecognitionEngine.identifySpeaker(quietProbe, candidates)
        assertTrue(match is SpeakerMatchResult.Matched)
        assertEquals("Paulo", (match as SpeakerMatchResult.Matched).candidate.profileName)

        // Low-gain hardware mic sample (~0.0086 RMS) should still enroll cleanly
        val softMicEnroll = synthVoice(f0Hz = 125.0, formantHz = 600.0, amplitude = 720.0, dcBias = 90, durationMs = 1200)
        val softPrint = SpeakerRecognitionEngine.extractVoiceprint(softMicEnroll)
        assertNotNull(softPrint)
        assertTrue(softPrint!!.quality.isSufficientForEnrollment)
    }

    @Test
    fun `external ai url validator normalizes gateway base urls cleanly`() {
        assertEquals(
            "https://gateway.example.com/v1/chat/completions",
            ExternalAiUrlValidator.resolveOpenAiChatCompletionsUrl("https://gateway.example.com")
        )
        assertEquals(
            "https://openrouter.ai/api/v1/chat/completions",
            ExternalAiUrlValidator.resolveOpenAiChatCompletionsUrl("https://openrouter.ai/api/v1")
        )
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            ExternalAiUrlValidator.resolveAnthropicMessagesUrl("https://api.anthropic.com")
        )
        assertTrue(ExternalAiUrlValidator.validateHttpsEndpoint("https://opencode.ai/zen/v1").isSuccess)
        assertTrue(ExternalAiUrlValidator.validateHttpsEndpoint("http://insecure.example.com/v1").isFailure)
    }

    @Test
    fun `eliza identifies creator Paulo Farias Lima portfolio and explains each function and improvements`() {
        val about = ElizaCommandEngine.tryHandleCommand(
            "fale sobre você e quais suas funções",
            aiEnabled = false,
            isOnline = true
        )
        assertNotNull(about)
        assertTrue(about!!.responseText.contains("Paulo Farias Lima"))
        assertTrue(about.responseText.contains("paulofariaslima8.github.io/Portfolio"))

        val creator = ElizaCommandEngine.tryHandleCommand(
            "quem te criou?",
            aiEnabled = true,
            isOnline = true
        )
        assertNotNull(creator)
        assertTrue(creator!!.responseText.contains("Paulo Farias Lima"))

        val openPortfolio = ElizaCommandEngine.tryHandleCommand(
            "abrir portfólio",
            aiEnabled = true,
            isOnline = true
        )
        assertTrue(openPortfolio?.action is ElizaAction.OpenInBrowser)
        assertEquals(
            ElizaIdentityAndCapabilities.CREATOR_PORTFOLIO_URL,
            (openPortfolio?.action as ElizaAction.OpenInBrowser).url
        )
        assertEquals(
            ElizaIdentityAndCapabilities.CREATOR_PORTFOLIO_URL,
            InternetLookupService.extractTargetUrl("resuma o portfólio do meu criador")
        )

        val improvements = ElizaCommandEngine.tryHandleCommand(
            "mostrar melhorias",
            aiEnabled = true,
            isOnline = true
        )
        assertEquals(ElizaAction.OpenCapabilitiesCenter(initialTab = 1), improvements?.action)

        val allFunctions = ElizaCommandEngine.tryHandleCommand(
            "fale sobre cada função que você executa",
            aiEnabled = true,
            isOnline = true
        )
        assertEquals(ElizaAction.OpenCapabilitiesCenter(initialTab = 0), allFunctions?.action)
        assertTrue(allFunctions!!.responseText.contains("Paulo Farias Lima"))

        val cameraExplain = ElizaCommandEngine.tryHandleCommand(
            "como você executa a função de câmera para identificar objetos?",
            aiEnabled = false,
            isOnline = false
        )
        assertNotNull(cameraExplain)
        assertTrue(cameraExplain!!.responseText.contains("CameraX"))

        val closeAppExplain = ElizaCommandEngine.tryHandleCommand(
            "como você faz para fechar apps?",
            aiEnabled = false,
            isOnline = false
        )
        assertNotNull(closeAppExplain)
        assertTrue(closeAppExplain!!.responseText.contains("acessibilidade", ignoreCase = true))

        assertTrue(ElizaIdentityAndCapabilities.capabilities.size >= 10)
        assertTrue(ElizaIdentityAndCapabilities.improvements.isNotEmpty())
        assertTrue(ElizaIdentityAndCapabilities.capabilities.all { it.howItExecutes.isNotBlank() })
    }
}
