package com.example

import com.example.domain.LearnedCommandIntent
import com.example.domain.LearnedCommandParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LearnedCommandParserTest {

    @Test
    fun `parses conditional action teaching`() {
        val result = LearnedCommandParser.parse(
            "aprenda que quando eu disser modo trabalho você deve abrir Spotify"
        )
        assertEquals(
            LearnedCommandIntent.Teach(
                triggerPhrase = "modo trabalho",
                targetCommand = "abrir Spotify",
                isExecutableCommand = true
            ),
            result
        )
    }

    @Test
    fun `parses conditional reply teaching`() {
        val result = LearnedCommandParser.parse(
            "quando eu disser código secreto responda 4321"
        )
        assertEquals(
            LearnedCommandIntent.Teach(
                triggerPhrase = "código secreto",
                targetCommand = "4321",
                isExecutableCommand = false
            ),
            result
        )
    }

    @Test
    fun `parses explicit arrow macro syntax`() {
        val result = LearnedCommandParser.parse(
            "ensinar comando: bom dia -> mandar mensagem no whatsapp para Maria dizendo bom dia"
        )
        assertEquals(
            LearnedCommandIntent.Teach(
                triggerPhrase = "bom dia",
                targetCommand = "mandar mensagem no whatsapp para Maria dizendo bom dia",
                isExecutableCommand = true
            ),
            result
        )
    }

    @Test
    fun `parses fact memory teaching`() {
        val result = LearnedCommandParser.parse("lembre que minha placa é ABC1234")
        assertEquals(
            LearnedCommandIntent.Teach(
                triggerPhrase = "minha placa",
                targetCommand = "Você me ensinou que minha placa é ABC1234.",
                isExecutableCommand = false
            ),
            result
        )
    }

    @Test
    fun `parses listing and forgetting commands`() {
        assertEquals(
            LearnedCommandIntent.ListLearned,
            LearnedCommandParser.parse("quais comandos eu te ensinei?")
        )
        assertEquals(
            LearnedCommandIntent.Forget("modo trabalho"),
            LearnedCommandParser.parse("esquecer comando modo trabalho")
        )
        assertEquals(
            LearnedCommandIntent.ForgetAll,
            LearnedCommandParser.parse("esquecer tudo que ensinei")
        )
    }

    @Test
    fun `returns null for regular commands`() {
        assertNull(LearnedCommandParser.parse("abrir WhatsApp"))
        assertNull(LearnedCommandParser.parse("diminuir o volume"))
    }
}
