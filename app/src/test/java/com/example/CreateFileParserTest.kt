package com.example

import com.example.domain.CreateFileParser
import com.example.domain.CreateFileRequest
import com.example.domain.ElizaAction
import com.example.domain.ElizaCommandEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Date

class CreateFileParserTest {

    @Test
    fun `parses file creation with explicit filename and literal content`() {
        val req = CreateFileParser.parse(
            "crie um arquivo de texto chamado compras.txt com o conteúdo arroz, feijão e café"
        )
        assertEquals(
            CreateFileRequest(
                fileName = "compras.txt",
                explicitContent = "arroz, feijão e café",
                generationTopic = null
            ),
            req
        )
    }

    @Test
    fun `parses AI-generated file topic without explicit filename`() {
        val req = CreateFileParser.parse(
            "crie um arquivo de texto sobre energia solar"
        )
        assertEquals(
            CreateFileRequest(
                fileName = "energia_solar.txt",
                explicitContent = null,
                generationTopic = "energia solar"
            ),
            req
        )
    }

    @Test
    fun `parses generative list request with explicit markdown name`() {
        val req = CreateFileParser.parse(
            "gere um arquivo chamado ideias.md com uma lista de 5 projetos de programação"
        )
        assertEquals(
            CreateFileRequest(
                fileName = "ideias.md",
                explicitContent = null,
                generationTopic = "uma lista de 5 projetos de programação"
            ),
            req
        )
    }

    @Test
    fun `parses bare create file trigger for dialog prompt`() {
        val fixedDate = Date(1700000000000L)
        val cmd = ElizaCommandEngine.tryHandleCommand(
            rawMessage = "criar arquivo de texto",
            aiEnabled = true,
            isOnline = false,
            now = fixedDate
        )
        val action = cmd?.action as? ElizaAction.CreateFile
        assertEquals(null, action?.explicitContent)
        assertEquals(null, action?.generationTopic)
        assertEquals(true, action?.fileName?.endsWith(".txt"))
    }

    @Test
    fun `ignores file reading requests`() {
        assertNull(CreateFileParser.parse("abrir arquivo de texto"))
        assertNull(CreateFileParser.parse("ler arquivo notas.txt"))
    }
}
