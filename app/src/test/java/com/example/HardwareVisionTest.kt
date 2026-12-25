package com.example

import com.example.domain.ElizaAction
import com.example.domain.ElizaCommandEngine
import com.example.projects.HardwareComponentDetail
import com.example.projects.HardwareVisionHelper
import com.example.projects.HardwareVisionReport
import com.example.projects.WiringConnectionItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HardwareVisionTest {

    @Test
    fun detectsHardwareAndSchematicKeywordsIncludingTypo() {
        assertTrue(HardwareVisionHelper.isHardwareOrProjectAnalysisQuery("Analise esta raspiberry e mostre o esquematico"))
        assertTrue(HardwareVisionHelper.isHardwareOrProjectAnalysisQuery("Foto de um Raspberry Pi 4 com pinagem GPIO"))
        assertTrue(HardwareVisionHelper.isHardwareOrProjectAnalysisQuery("Explicar cada componente do ESP32"))
        assertTrue(HardwareVisionHelper.isHardwareOrProjectAnalysisQuery("Como funciona esse Arduino Uno na protoboard?"))
        assertFalse(HardwareVisionHelper.isHardwareOrProjectAnalysisQuery("Qual a receita de bolo de chocolate?"))
        assertFalse(HardwareVisionHelper.isHardwareOrProjectAnalysisQuery("Que horas são agora?"))
    }

    @Test
    fun formatsMarkdownAndChatAndSpeechSummaries() {
        val report = HardwareVisionReport(
            id = "hw_test_1",
            title = "Raspberry Pi 4 Model B",
            category = "SBC / Computador de Placa Única",
            confidenceNote = "Alta confiança na identificação do barramento e portas",
            summary = "Placa SBC com SoC Broadcom BCM2711, barra GPIO de 40 pinos e Ethernet Gigabit.",
            components = listOf(
                HardwareComponentDetail(
                    name = "SoC BCM2711",
                    locationOnImage = "Centro",
                    function = "Processador principal quad-core ARM Cortex-A72",
                    specs = "1.5 GHz, lógica interna 3.3V",
                    projectTip = "Use dissipador ou cooler ativo sob carga contínua."
                )
            ),
            schematicDiagram = "+-----------+    +----------+\n| USB-C 5V  | -> | PMIC 3V3 |\n+-----------+    +----------+",
            wiringConnections = listOf(
                WiringConnectionItem(
                    pinOrPort = "Pino 1 (3V3)",
                    signalOrRole = "Alimentação lógica",
                    voltageOrProtocol = "3.3V DC",
                    connectTo = "VCC de sensores I2C"
                )
            ),
            safetyNotes = listOf("Nunca aplique 5V diretamente nos pinos GPIO (3.3V)."),
            projectIdeas = listOf("Estação meteorológica MQTT com sensor BME280."),
            nextSteps = listOf("Alimentar via fonte USB-C 5V/3A certificada.")
        )

        val md = HardwareVisionHelper.buildMarkdownExport(report)
        assertTrue(md.contains("# Raspberry Pi 4 Model B"))
        assertTrue(md.contains("SoC BCM2711"))
        assertTrue(md.contains("| Pino 1 (3V3) | Alimentação lógica | 3.3V DC | VCC de sensores I2C |"))
        assertTrue(md.contains("Nunca aplique 5V"))

        val fileName = HardwareVisionHelper.buildSafeMarkdownFileName("Raspberry Pi 4 / Esquemático!")
        assertTrue(fileName.startsWith("eliza_esquematico_"))
        assertTrue(fileName.endsWith(".md"))
        assertFalse(fileName.contains(" "))

        val chat = HardwareVisionHelper.buildCompactChatSummary(report)
        assertTrue(chat.contains("Raspberry Pi 4 Model B"))
        assertTrue(chat.contains("Ver componentes e esquemático"))

        val spoken = HardwareVisionHelper.buildSpokenSummary(report)
        assertTrue(spoken.contains("Raspberry Pi 4 Model B"))
        assertTrue(spoken.contains("1 componentes principais"))

        val compSpoken = HardwareVisionHelper.buildComponentSpokenExplanation(report.components.first())
        assertTrue(compSpoken.contains("SoC BCM2711"))
        assertTrue(compSpoken.contains("Centro"))
    }

    @Test
    fun commandEngineEnablesTechnicalModeForHardwareScans() {
        val techCmd = ElizaCommandEngine.tryHandleCommand("analisar placa raspberry pela câmera", aiEnabled = true, isOnline = true)
        assertNotNull(techCmd)
        val techAction = techCmd!!.action as ElizaAction.OpenObjectVisionCamera
        assertTrue(techAction.technicalSchematicMode)

        val genericBoardCmd = ElizaCommandEngine.tryHandleCommand("analisar placa", aiEnabled = true, isOnline = true)
        assertNotNull(genericBoardCmd)
        val genericBoardAction = genericBoardCmd!!.action as ElizaAction.OpenObjectVisionCamera
        assertTrue(genericBoardAction.technicalSchematicMode)

        val regularObjectCmd = ElizaCommandEngine.tryHandleCommand("identificar objeto pela câmera", aiEnabled = true, isOnline = true)
        assertNotNull(regularObjectCmd)
        val regularAction = regularObjectCmd!!.action as ElizaAction.OpenObjectVisionCamera
        assertFalse(regularAction.technicalSchematicMode)
    }

    @Test
    fun commandEngineDoesNotForceCameraForGeneralHardwareQuestions() {
        val result = ElizaCommandEngine.tryHandleCommand("como instalar linux no raspberry pi", aiEnabled = true, isOnline = true)
        assertEquals(null, result)
    }
}
