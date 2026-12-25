package com.example.projects

import android.graphics.Bitmap
import java.text.Normalizer
import java.util.Locale

data class HardwareComponentDetail(
    val name: String,
    val locationOnImage: String,
    val function: String,
    val specs: String,
    val projectTip: String
)

data class WiringConnectionItem(
    val pinOrPort: String,
    val signalOrRole: String,
    val voltageOrProtocol: String,
    val connectTo: String
)

data class HardwareVisionReport(
    val id: String = "hw_${System.nanoTime()}",
    val title: String,
    val category: String,
    val confidenceNote: String,
    val summary: String,
    val components: List<HardwareComponentDetail>,
    val schematicDiagram: String,
    val wiringConnections: List<WiringConnectionItem>,
    val safetyNotes: List<String>,
    val projectIdeas: List<String>,
    val nextSteps: List<String>,
    val previewThumbnail: Bitmap? = null,
    val rawUserPrompt: String? = null
)

object HardwareVisionHelper {

    private val ptBrLocale = Locale.forLanguageTag("pt-BR")

    private val hardwareKeywords = listOf(
        "raspberry", "raspiberry", "raspi", "rpi", "pico",
        "arduino", "esp32", "esp8266", "nodemcu", "stm32", "teensy", "jetson", "orange pi",
        "placa", "pcb", "circuito", "protoboard", "breadboard",
        "componente", "componentes", "esquematico", "esquema", "diagrama",
        "pinagem", "pinout", "gpio", "barramento", "solda", "trilha",
        "capacitor", "resistor", "transistor", "mosfet", "diodo", "led",
        "relé", "rele", "sensor", "modulo", "módulo", "atuador",
        "servo", "motor", "driver", "ponte h", "microcontrolador", "chip",
        "ci ", "ic ", "processador", "soc", "conector", "usb-c", "hdmi",
        "uart", "i2c", "spi", "pwm", "fonte", "regulador", "bateria",
        "multimetro", "osciloscopio", "hardware", "eletronica", "eletrônica",
        "robotica", "robótica", "iot", "automacao", "automação", "peca", "peça",
        "engrenagem", "mecanismo", "ligacao", "ligação", "ligacoes", "ligações",
        "fiação", "fiacao", "como funciona cada", "raio-x", "raio x"
    )

    fun isHardwareOrProjectAnalysisQuery(rawText: String): Boolean {
        val norm = normalize(rawText)
        if (norm.isBlank()) return false
        return hardwareKeywords.any { kw ->
            norm.contains(normalize(kw))
        }
    }

    fun buildAnalysisPrompt(customFocus: String?): String {
        val focusPart = customFocus?.trim()?.takeIf { it.isNotBlank() }
        return buildString {
            append(
                "Analise esta imagem com olhar de engenheiro eletrônico, de hardware e de projetos em português do Brasil. "
            )
            append(
                "Identifique exatamente o objeto, placa, circuito ou conjunto mecânico mostrado " +
                    "(por exemplo: Raspberry Pi modelo exato, Arduino, ESP32, PCB, sensor, protoboard ou equipamento). "
            )
            append(
                "Se for uma placa ou equipamento, liste TODOS os principais componentes visíveis (processador/SoC, memória, " +
                    "conectores, GPIO, reguladores, resistores/capacitores, portas USB/rede/vídeo/câmera/display, botões, LEDs, " +
                    "sensores, motores, etc.), informando a posição aproximada na foto, como cada um funciona na prática, " +
                    "especificações técnicas (tensão, corrente, protocolos como I2C/SPI/UART/PWM quando aplicável) e dica de uso em projeto. "
            )
            append(
                "Gere um diagrama esquemático / diagrama de blocos e pinagem claro em texto monoespaçado (ASCII/Unicode simples, " +
                    "usando +, -, |, ->, [ ], sem passar de 72 caracteres por linha) mostrando como os blocos e pinos se conectam. "
            )
            append(
                "Liste também as conexões/pinagem essenciais, avisos críticos de segurança elétrica " +
                    "(ex.: lógica 3.3V vs 5V, polaridade, dissipação), ideias práticas de projetos e próximos passos de teste/montagem. "
            )
            append(
                "Seja honesto no campo confidenceNote se algum texto, chip ou trilha não estiver legível na imagem; " +
                    "não invente números de série que não consegue confirmar."
            )
            if (focusPart != null) {
                append("\n\nFoco adicional pedido pelo usuário: $focusPart")
            }
        }
    }

    fun buildSpokenSummary(report: HardwareVisionReport): String {
        val firstComponents = report.components.take(3).joinToString(", ") { it.name }
        val compSentence = if (report.components.isNotEmpty()) {
            "Identifiquei ${report.components.size} componentes principais, incluindo $firstComponents."
        } else {
            ""
        }
        return "Analisei ${report.title}. ${report.summary} $compSentence " +
            "Abri o relatório técnico completo com a explicação de cada componente, o esquemático em blocos e a pinagem recomendada."
    }

    fun buildComponentSpokenExplanation(component: HardwareComponentDetail): String {
        return buildString {
            append("${component.name}")
            if (component.locationOnImage.isNotBlank()) {
                append(", localizado em ${component.locationOnImage}")
            }
            append(". Como funciona: ${component.function}")
            if (component.specs.isNotBlank()) {
                append(" Especificações: ${component.specs}.")
            }
            if (component.projectTip.isNotBlank()) {
                append(" Dica para projeto: ${component.projectTip}")
            }
        }
    }

    fun buildCompactChatSummary(report: HardwareVisionReport): String {
        return buildString {
            append("Análise Técnica de Projeto: ${report.title}\n")
            append("Categoria: ${report.category}\n")
            if (report.confidenceNote.isNotBlank()) {
                append("Confiança: ${report.confidenceNote}\n")
            }
            append("\n${report.summary}\n")
            if (report.components.isNotEmpty()) {
                append("\nPrincipais componentes (${report.components.size}):\n")
                report.components.take(6).forEach { comp ->
                    append("• ${comp.name} (${comp.locationOnImage}): ${comp.function.take(120)}")
                    if (comp.function.length > 120) append("…")
                    append("\n")
                }
                if (report.components.size > 6) {
                    append("• +${report.components.size - 6} componentes no relatório completo.\n")
                }
            }
            if (report.safetyNotes.isNotEmpty()) {
                append("\nAtenção elétrica / segurança: ${report.safetyNotes.first()}\n")
            }
            append("\nToque em \"Ver componentes e esquemático\" para explorar o diagrama em blocos, pinagem e exportar em Markdown.")
        }.trim()
    }

    fun buildMarkdownExport(report: HardwareVisionReport): String {
        return buildString {
            append("# ${report.title}\n\n")
            append("**Categoria:** ${report.category}  \n")
            if (report.confidenceNote.isNotBlank()) {
                append("**Confiança / Observações:** ${report.confidenceNote}  \n")
            }
            append("\n## Resumo\n${report.summary}\n")

            if (report.components.isNotEmpty()) {
                append("\n## Componentes Identificados (${report.components.size})\n")
                report.components.forEachIndexed { idx, c ->
                    append("\n### ${idx + 1}. ${c.name}\n")
                    append("- **Localização na foto:** ${c.locationOnImage}\n")
                    append("- **Como funciona:** ${c.function}\n")
                    if (c.specs.isNotBlank()) append("- **Especificações:** ${c.specs}\n")
                    if (c.projectTip.isNotBlank()) append("- **Dica de projeto:** ${c.projectTip}\n")
                }
            }

            if (report.schematicDiagram.isNotBlank()) {
                append("\n## Esquemático / Diagrama em Blocos\n```\n")
                append(report.schematicDiagram.trim())
                append("\n```\n")
            }

            if (report.wiringConnections.isNotEmpty()) {
                append("\n## Pinagem e Conexões Principais\n")
                append("| Pino / Porta | Sinal / Função | Tensão / Protocolo | Conectar a |\n")
                append("| --- | --- | --- | --- |\n")
                report.wiringConnections.forEach { w ->
                    append("| ${w.pinOrPort} | ${w.signalOrRole} | ${w.voltageOrProtocol} | ${w.connectTo} |\n")
                }
            }

            if (report.safetyNotes.isNotEmpty()) {
                append("\n## Cuidados de Segurança e Energia\n")
                report.safetyNotes.forEach { note ->
                    append("- $note\n")
                }
            }

            if (report.projectIdeas.isNotEmpty()) {
                append("\n## Ideias de Projetos\n")
                report.projectIdeas.forEach { idea ->
                    append("- $idea\n")
                }
            }

            if (report.nextSteps.isNotEmpty()) {
                append("\n## Próximos Passos\n")
                report.nextSteps.forEachIndexed { idx, step ->
                    append("${idx + 1}. $step\n")
                }
            }
        }.trim()
    }

    fun buildSafeMarkdownFileName(title: String): String {
        val cleaned = normalize(title)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(36)
            .ifBlank { "analise_hardware" }
        return "eliza_esquematico_${cleaned}.md"
    }

    internal fun normalize(input: String): String {
        val decomposed = Normalizer.normalize(input.lowercase(ptBrLocale), Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "").trim()
    }
}
