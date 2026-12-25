package com.example

import com.example.domain.ElizaAction
import com.example.domain.ElizaCommandEngine
import com.example.domain.OfflineMathEvaluator
import com.example.system.VolumeAction
import com.example.system.VolumeStream
import com.example.voice.MediaControlAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

class ElizaCommandEngineTest {

    @Test
    fun `greeting returns friendly response offline and online`() {
        val online = ElizaCommandEngine.tryHandleCommand("Olá Jarvis", aiEnabled = true, isOnline = true)
        assertNotNull(online)
        assertTrue(online!!.responseText.contains("online"))

        val offline = ElizaCommandEngine.tryHandleCommand("Oi Eliza", aiEnabled = true, isOnline = false)
        assertNotNull(offline)
        assertTrue(offline!!.responseText.contains("offline"))
    }

    @Test
    fun `wikipedia and internet search properly URL encode queries`() {
        val wiki = ElizaCommandEngine.tryHandleCommand("wikipedia inteligência & IA", aiEnabled = true)
        val wikiAction = wiki?.action as? ElizaAction.OpenUrl
        assertNotNull(wikiAction)
        assertTrue(wikiAction!!.url.startsWith("https://pt.wikipedia.org/wiki/Special:Search?search="))
        assertTrue(wikiAction.url.contains("%26"))

        val google = ElizaCommandEngine.tryHandleCommand("pesquisar na internet carros elétricos", aiEnabled = true)
        val googleAction = google?.action as? ElizaAction.OpenUrl
        assertNotNull(googleAction)
        assertTrue(googleAction!!.url.startsWith("https://www.google.com/search?q="))

        val yt = ElizaCommandEngine.tryHandleCommand("buscar no youtube lo-fi", aiEnabled = true)
        val ytAction = yt?.action as? ElizaAction.OpenUrl
        assertNotNull(ytAction)
        assertTrue(ytAction!!.url.startsWith("https://www.youtube.com/results?search_query="))
    }

    @Test
    fun `launch any app commands return LaunchApp action`() {
        val whatsapp = ElizaCommandEngine.tryHandleCommand("abrir WhatsApp", aiEnabled = true, isOnline = false)
        assertEquals(ElizaAction.LaunchApp("WhatsApp"), whatsapp?.action)

        val spotify = ElizaCommandEngine.tryHandleCommand("iniciar o Spotify", aiEnabled = true, isOnline = false)
        assertEquals(ElizaAction.LaunchApp("Spotify"), spotify?.action)

        val spotifyApp = ElizaCommandEngine.tryHandleCommand("abrir o aplicativo Spotify", aiEnabled = true, isOnline = false)
        assertEquals(ElizaAction.LaunchApp("Spotify"), spotifyApp?.action)

        val camera = ElizaCommandEngine.tryHandleCommand("abrir Câmera", aiEnabled = true, isOnline = false)
        assertEquals(ElizaAction.LaunchApp("Câmera"), camera?.action)
    }

    @Test
    fun `diagnostics command returns SystemDiagnostics`() {
        val diag = ElizaCommandEngine.tryHandleCommand("status do sistema", aiEnabled = true, isOnline = false)
        assertEquals(ElizaAction.SystemDiagnostics, diag?.action)
    }

    @Test
    fun `offline math evaluates expressions locally`() {
        assertEquals("500", OfflineMathEvaluator.tryEvaluate("quanto é 125 * 4?"))
        assertEquals("70", OfflineMathEvaluator.tryEvaluate("20% de 350"))
        assertEquals("12", OfflineMathEvaluator.tryEvaluate("raiz quadrada de 144"))

        val cmd = ElizaCommandEngine.tryHandleCommand("150 + 25", aiEnabled = true, isOnline = false)
        assertEquals("O resultado é 175.", cmd?.responseText)
    }

    @Test
    fun `open ended question routes to AI when online and offline fallback when offline`() {
        val onlineAi = ElizaCommandEngine.tryHandleCommand(
            "O que é computação quântica?",
            aiEnabled = true,
            isOnline = true
        )
        assertNull(onlineAi)

        val offlineFallback = ElizaCommandEngine.tryHandleCommand(
            "O que é computação quântica?",
            aiEnabled = true,
            isOnline = false
        )
        assertNotNull(offlineFallback)
        assertTrue(offlineFallback!!.responseText.contains("offline"))
    }

    @Test
    fun `file image and folder commands return expected actions`() {
        assertEquals(
            ElizaAction.PickDocument,
            ElizaCommandEngine.tryHandleCommand("abrir arquivo", aiEnabled = true)?.action
        )
        assertEquals(
            ElizaAction.PickImage,
            ElizaCommandEngine.tryHandleCommand("analisar foto", aiEnabled = true)?.action
        )
        assertEquals(
            ElizaAction.PickFolder,
            ElizaCommandEngine.tryHandleCommand("abrir pasta", aiEnabled = true)?.action
        )
        assertNull(
            ElizaCommandEngine.tryHandleCommand(
                "abrir arquivo",
                aiEnabled = true,
                hasAttachedFile = true
            )
        )
    }

    @Test
    fun `volume commands parse stream and target action offline`() {
        val down = ElizaCommandEngine.tryHandleCommand("diminuir o volume", aiEnabled = true, isOnline = false)
        assertEquals(ElizaAction.AdjustVolume(VolumeStream.MEDIA, VolumeAction.Down), down?.action)

        val upAlarm = ElizaCommandEngine.tryHandleCommand("aumentar volume do alarme", aiEnabled = true, isOnline = false)
        assertEquals(ElizaAction.AdjustVolume(VolumeStream.ALARM, VolumeAction.Up), upAlarm?.action)

        val percent = ElizaCommandEngine.tryHandleCommand("colocar o volume em 40%", aiEnabled = true, isOnline = false)
        assertEquals(ElizaAction.AdjustVolume(VolumeStream.MEDIA, VolumeAction.SetPercent(40)), percent?.action)

        val mute = ElizaCommandEngine.tryHandleCommand("silenciar volume", aiEnabled = true, isOnline = false)
        assertEquals(ElizaAction.AdjustVolume(VolumeStream.MEDIA, VolumeAction.Mute), mute?.action)
    }

    @Test
    fun `whatsapp commands extract recipient and message or fallback gracefully`() {
        val full = ElizaCommandEngine.tryHandleCommand(
            "mandar mensagem no whatsapp para João dizendo oi tudo bem",
            aiEnabled = true,
            isOnline = true
        )
        assertEquals(ElizaAction.SendWhatsApp("João", "oi tudo bem"), full?.action)

        val someone = ElizaCommandEngine.tryHandleCommand(
            "mandar uma mensagem no whatsapp para alguém",
            aiEnabled = true,
            isOnline = true
        )
        assertEquals(ElizaAction.SendWhatsApp(null, null), someone?.action)

        val colon = ElizaCommandEngine.tryHandleCommand(
            "enviar zap pra Maria: estou chegando",
            aiEnabled = true,
            isOnline = true
        )
        assertEquals(ElizaAction.SendWhatsApp("Maria", "estou chegando"), colon?.action)
    }

    @Test
    fun `close app and minimize commands map to expected actions`() {
        val closeWhatsapp = ElizaCommandEngine.tryHandleCommand("fechar WhatsApp", aiEnabled = true, isOnline = false)
        assertEquals(ElizaAction.CloseApp("WhatsApp"), closeWhatsapp?.action)

        val closeSpotify = ElizaCommandEngine.tryHandleCommand("encerrar Spotify", aiEnabled = true, isOnline = false)
        assertEquals(ElizaAction.CloseApp("Spotify"), closeSpotify?.action)

        val closeSelf = ElizaCommandEngine.tryHandleCommand("fechar Eliza", aiEnabled = true, isOnline = false)
        assertEquals(ElizaAction.MinimizeSelf, closeSelf?.action)

        val closeAll = ElizaCommandEngine.tryHandleCommand("fechar apps", aiEnabled = true, isOnline = false)
        assertEquals(ElizaAction.CloseAllApps, closeAll?.action)

        val closeAllExplicit = ElizaCommandEngine.tryHandleCommand("fechar todos os apps", aiEnabled = true, isOnline = false)
        assertEquals(ElizaAction.CloseAllApps, closeAllExplicit?.action)

        val closeCurrent = ElizaCommandEngine.tryHandleCommand("fechar app atual", aiEnabled = true, isOnline = false)
        assertEquals(ElizaAction.CloseCurrentApp, closeCurrent?.action)

        val enableAccessibility = ElizaCommandEngine.tryHandleCommand("ativar fechamento de apps", aiEnabled = true, isOnline = false)
        assertEquals(ElizaAction.OpenAccessibilitySettings, enableAccessibility?.action)
    }

    @Test
    fun `media control commands map to ControlMedia instead of CloseApp`() {
        val stopMusic = ElizaCommandEngine.tryHandleCommand("parar música", aiEnabled = true, isOnline = false)
        assertEquals(ElizaAction.ControlMedia(MediaControlAction.PAUSE), stopMusic?.action)

        val resumeMusic = ElizaCommandEngine.tryHandleCommand("continuar música", aiEnabled = true, isOnline = false)
        assertEquals(ElizaAction.ControlMedia(MediaControlAction.PLAY), resumeMusic?.action)

        val nextMusic = ElizaCommandEngine.tryHandleCommand("próxima música", aiEnabled = true, isOnline = false)
        assertEquals(ElizaAction.ControlMedia(MediaControlAction.NEXT), nextMusic?.action)
    }

    @Test
    fun `object vision camera commands map to OpenObjectVisionCamera without breaking LaunchApp`() {
        val identify = ElizaCommandEngine.tryHandleCommand("identificar objeto", aiEnabled = true, isOnline = true)
        assertEquals(ElizaAction.OpenObjectVisionCamera(prompt = null, useFrontCamera = false), identify?.action)

        val whatIsThis = ElizaCommandEngine.tryHandleCommand("o que é isso na minha frente", aiEnabled = true, isOnline = true)
        val whatAction = whatIsThis?.action as? ElizaAction.OpenObjectVisionCamera
        assertNotNull(whatAction)
        assertEquals(false, whatAction?.useFrontCamera)

        val frontVision = ElizaCommandEngine.tryHandleCommand(
            "abrir câmera frontal para analisar objeto",
            aiEnabled = true,
            isOnline = true
        )
        val frontAction = frontVision?.action as? ElizaAction.OpenObjectVisionCamera
        assertNotNull(frontAction)
        assertEquals(true, frontAction?.useFrontCamera)

        val launchSystemCam = ElizaCommandEngine.tryHandleCommand("abrir Câmera", aiEnabled = true, isOnline = false)
        assertEquals(ElizaAction.LaunchApp("Câmera"), launchSystemCam?.action)
    }

    @Test
    fun `voice profile recognition and permission commands map to expected actions`() {
        val enrollOwner = ElizaCommandEngine.tryHandleCommand("cadastrar minha voz", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.EnrollVoiceProfile(isOwner = true), enrollOwner?.action)

        val enrollGuest = ElizaCommandEngine.tryHandleCommand("cadastrar voz de outra pessoa", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.EnrollVoiceProfile(isOwner = false), enrollGuest?.action)

        val allowGuest = ElizaCommandEngine.tryHandleCommand("permitir voz da Rita", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.SetVoiceProfilePermission("Rita", allow = true), allowGuest?.action)

        val blockGuest = ElizaCommandEngine.tryHandleCommand("bloquear voz do Marcos", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.SetVoiceProfilePermission("Marcos", allow = false), blockGuest?.action)

        val lockOn = ElizaCommandEngine.tryHandleCommand("só aceitar minha voz", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.ToggleVoiceSpeakerLock(enable = true), lockOn?.action)

        val lockOff = ElizaCommandEngine.tryHandleCommand("aceitar qualquer voz", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.ToggleVoiceSpeakerLock(enable = false), lockOff?.action)

        val who = ElizaCommandEngine.tryHandleCommand("quem está falando", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.IdentifyCurrentSpeaker, who?.action)

        val manage = ElizaCommandEngine.tryHandleCommand("gerenciar vozes", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.OpenVoiceProfiles, manage?.action)
    }

    @Test
    fun `project studio review suggestion and provision commands route cleanly`() {
        val openStudio = ElizaCommandEngine.tryHandleCommand("abrir meus projetos", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.OpenProjectStudio, openStudio?.action)

        val linkFolder = ElizaCommandEngine.tryHandleCommand("conectar pasta do projeto", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.LinkProjectFolder, linkFolder?.action)

        val review = ElizaCommandEngine.tryHandleCommand("revisar código do projeto", aiEnabled = true, isOnline = true)
        assertTrue(review?.action is ElizaAction.ReviewProjectCode)

        val suggest = ElizaCommandEngine.tryHandleCommand("sugestões para o projeto", aiEnabled = true, isOnline = true)
        assertTrue(suggest?.action is ElizaAction.SuggestProjectImprovements)

        val provision = ElizaCommandEngine.tryHandleCommand("provisionar Dockerfile", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.ProvisionProjectArtifact("Dockerfile"), provision?.action)
    }
}
