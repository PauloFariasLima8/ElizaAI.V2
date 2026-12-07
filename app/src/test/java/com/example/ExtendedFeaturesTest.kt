package com.example

import com.example.domain.ElizaAction
import com.example.domain.ElizaCommandEngine
import com.example.domain.LongTermMemoryParser
import com.example.domain.isSensitiveAction
import com.example.security.ElizaCryptoManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtendedFeaturesTest {

    @Test
    fun extractsLongTermPreferencesAndProfile() {
        val namePref = LongTermMemoryParser.extractPreferenceOrProfile("Meu nome é Lucas")
        assertNotNull(namePref)
        assertEquals("Perfil", namePref?.category)
        assertEquals("Nome do usuário", namePref?.key)
        assertEquals("Lucas", namePref?.value)

        val cityPref = LongTermMemoryParser.extractPreferenceOrProfile("Eu moro em Curitiba")
        assertNotNull(cityPref)
        assertEquals("Localização", cityPref?.category)
        assertEquals("Cidade", cityPref?.key)
        assertEquals("Curitiba", cityPref?.value)

        val stylePref = LongTermMemoryParser.extractPreferenceOrProfile("Eu prefiro respostas objetivas e diretas")
        assertNotNull(stylePref)
        assertEquals("Preferência", stylePref?.category)

        // Teaching commands or questions must not pollute passive long-term memory
        assertNull(LongTermMemoryParser.extractPreferenceOrProfile("Quando eu disser modo estudo, abrir Spotify"))
        assertNull(LongTermMemoryParser.extractPreferenceOrProfile("Moro em São Paulo?"))
    }

    @Test
    fun parsesHardwareIoTMultimodalAndControlCenterCommands() {
        val videoCmd = ElizaCommandEngine.tryHandleCommand("analisar vídeo", aiEnabled = true, isOnline = true)
        assertTrue(videoCmd?.action is ElizaAction.PickVideo)

        val screenCmd = ElizaCommandEngine.tryHandleCommand("analisar captura de tela", aiEnabled = true, isOnline = true)
        assertTrue(screenCmd?.action is ElizaAction.PickImage)

        val torchOn = ElizaCommandEngine.tryHandleCommand("ligar lanterna", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.ToggleFlashlight(true), torchOn?.action)

        val torchOff = ElizaCommandEngine.tryHandleCommand("desligar a lanterna", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.ToggleFlashlight(false), torchOff?.action)

        val alarm = ElizaCommandEngine.tryHandleCommand("definir alarme para as 07:30", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.SetAlarm(7, 30), alarm?.action)

        val timer = ElizaCommandEngine.tryHandleCommand("timer de 5 minutos", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.StartTimer(300), timer?.action)

        val dial = ElizaCommandEngine.tryHandleCommand("ligar para 11999990000", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.DialPhone("11999990000"), dial?.action)

        val iot = ElizaCommandEngine.tryHandleCommand("ligar luz da sala", aiEnabled = true, isOnline = true)
        assertEquals(ElizaAction.ControlSmartDevice("luz da sala", true), iot?.action)

        val center = ElizaCommandEngine.tryHandleCommand("abrir central de privacidade", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.OpenControlCenter, center?.action)
    }

    @Test
    fun parsesProductivityNavigationMusicAndHealthCommands() {
        val taskCmd = ElizaCommandEngine.tryHandleCommand("adicionar tarefa comprar café", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.AddTask("comprar café"), taskCmd?.action)

        val navCmd = ElizaCommandEngine.tryHandleCommand("navegar para Av Paulista", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.NavigateGps("Av Paulista"), navCmd?.action)

        val musicCmd = ElizaCommandEngine.tryHandleCommand("tocar jazz no spotify", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.PlayMusic("jazz no spotify"), musicCmd?.action)

        val transCmd = ElizaCommandEngine.tryHandleCommand("traduzir bom dia para inglês", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.TranslateQuery("bom dia", "inglês"), transCmd?.action)

        val healthCmd = ElizaCommandEngine.tryHandleCommand("registrar agua 500ml", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.LogHealth("Saúde", "500ml", 1f), healthCmd?.action)

        val focusCmd = ElizaCommandEngine.tryHandleCommand("ativar modo foco", aiEnabled = false, isOnline = false)
        assertEquals(ElizaAction.ToggleFocusMode(true, 30), focusCmd?.action)
    }

    @Test
    fun identifiesSensitiveActionsAccurately() {
        assertTrue(ElizaAction.SendWhatsApp("João", "oi").isSensitiveAction())
        assertTrue(ElizaAction.CreateFile("a.txt", "b", null).isSensitiveAction())
        assertTrue(ElizaAction.ClearHistory.isSensitiveAction())
        assertTrue(ElizaAction.DialPhone("1234").isSensitiveAction())
        assertTrue(ElizaAction.ControlSmartDevice("portão", true).isSensitiveAction())

        assertFalse(ElizaAction.ToggleFlashlight(true).isSensitiveAction())
        assertFalse(ElizaAction.SystemDiagnostics.isSensitiveAction())
        assertFalse(ElizaAction.CheckWeather("Curitiba", false).isSensitiveAction())
        assertFalse((null as ElizaAction?).isSensitiveAction())
    }

    @Test
    fun enforcesLocalPrivacyOfflineBehavior() {
        val weatherBlocked = ElizaCommandEngine.tryHandleCommand(
            rawMessage = "como está o clima hoje",
            aiEnabled = false,
            isOnline = false
        )
        assertTrue(weatherBlocked?.action is ElizaAction.OpenUrl)
        assertTrue(weatherBlocked?.autoLaunchWhenOnlineOnly == true)

        val localMathWorks = ElizaCommandEngine.tryHandleCommand(
            rawMessage = "25% de 400",
            aiEnabled = false,
            isOnline = false
        )
        assertNotNull(localMathWorks)
        assertTrue(localMathWorks?.responseText?.contains("100") == true)
    }

    @Test
    fun verifiesDefaultVoicePassphraseAndNormalization() {
        assertEquals("confirmar acao", ElizaCryptoManager.normalizePassphrase("  Confirmar Ação  "))
        assertTrue(ElizaCryptoManager.verifyVoicePassphrase("Confirmar", "", ""))
        assertTrue(ElizaCryptoManager.verifyVoicePassphrase("sim confirmar", "", ""))
        assertFalse(ElizaCryptoManager.verifyVoicePassphrase("abrir spotify", "", ""))
    }
}
