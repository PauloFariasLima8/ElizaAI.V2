package com.example

import com.example.domain.WakeWordMatch
import com.example.domain.WakeWordParser
import org.junit.Assert.assertEquals
import org.junit.Test

class WakeWordParserTest {

    @Test
    fun `detects wake word only for eliza and jarvis and common pt-BR variants`() {
        assertEquals(WakeWordMatch.WakeOnly, WakeWordParser.parse("Eliza"))
        assertEquals(WakeWordMatch.WakeOnly, WakeWordParser.parse("Jarvis"))
        assertEquals(WakeWordMatch.WakeOnly, WakeWordParser.parse("Ei, Eliza!"))
        assertEquals(WakeWordMatch.WakeOnly, WakeWordParser.parse("Olá, Jarvis"))
        assertEquals(WakeWordMatch.WakeOnly, WakeWordParser.parse("Heliza"))
        assertEquals(WakeWordMatch.WakeOnly, WakeWordParser.parse("Bom dia Eliza"))
        assertEquals(WakeWordMatch.WakeOnly, WakeWordParser.parse("Ok Elisa, por favor"))
        assertEquals(WakeWordMatch.WakeOnly, WakeWordParser.parse("Ei liza"))
        assertEquals(WakeWordMatch.WakeOnly, WakeWordParser.parse("Liza"))
        assertEquals(WakeWordMatch.Command("abrir WhatsApp"), WakeWordParser.parse("lisa abrir WhatsApp"))
        assertEquals(WakeWordMatch.WakeOnly, WakeWordParser.parse("Elissa"))
        assertEquals(WakeWordMatch.WakeOnly, WakeWordParser.parse("Elyza"))
        assertEquals(WakeWordMatch.WakeOnly, WakeWordParser.parse("Iliza"))
        assertEquals(WakeWordMatch.Command("que horas são"), WakeWordParser.parse("e liza que horas são"))
        assertEquals(WakeWordMatch.WakeOnly, WakeWordParser.parse("e lisa"))
    }

    @Test
    fun `extracts inline command after or before wake word`() {
        assertEquals(
            WakeWordMatch.Command("abrir WhatsApp"),
            WakeWordParser.parse("Eliza abrir WhatsApp")
        )
        assertEquals(
            WakeWordMatch.Command("que horas são?"),
            WakeWordParser.parse("Ei Jarvis, que horas são?")
        )
        assertEquals(
            WakeWordMatch.Command("pesquisar no google clima hoje"),
            WakeWordParser.parse("Elisa: pesquisar no google clima hoje")
        )
        assertEquals(
            WakeWordMatch.Command("abrir câmera"),
            WakeWordParser.parse("E aí, Heliza, abrir câmera")
        )
        assertEquals(
            WakeWordMatch.Command("que horas são"),
            WakeWordParser.parse("que horas são, Eliza?")
        )
        assertEquals(
            WakeWordMatch.Command("abrir YouTube"),
            WakeWordParser.parse("abrir YouTube Jarvis")
        )
    }

    @Test
    fun `ignores unrelated speech without wake word`() {
        assertEquals(WakeWordMatch.None, WakeWordParser.parse("abrir WhatsApp"))
        assertEquals(WakeWordMatch.None, WakeWordParser.parse("qual é a previsão de amanhã"))
        assertEquals(WakeWordMatch.None, WakeWordParser.parse("   "))
    }
}
