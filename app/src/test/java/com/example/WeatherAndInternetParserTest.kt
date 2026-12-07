package com.example

import com.example.domain.ElizaAction
import com.example.domain.ElizaCommandEngine
import com.example.domain.WeatherQuery
import com.example.domain.WeatherQueryParser
import com.example.system.InternetLookupService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherAndInternetParserTest {

    @Test
    fun `parses local and city weather queries in Portuguese`() {
        assertEquals(
            WeatherQuery(city = null, includeForecast = false),
            WeatherQueryParser.parse("Como está o clima hoje?")
        )
        assertEquals(
            WeatherQuery(city = "São Paulo", includeForecast = false),
            WeatherQueryParser.parse("Qual a temperatura em São Paulo agora?")
        )
        assertEquals(
            WeatherQuery(city = "Rio de Janeiro", includeForecast = true),
            WeatherQueryParser.parse("Vai chover amanhã no Rio de Janeiro?")
        )
        assertEquals(
            WeatherQuery(city = "Curitiba", includeForecast = true),
            WeatherQueryParser.parse("Previsão do tempo para Curitiba")
        )
        assertEquals(
            WeatherQuery(city = "Florianópolis", includeForecast = false),
            WeatherQueryParser.parse("Clima de Florianópolis")
        )
        assertEquals(
            WeatherQuery(city = null, includeForecast = true),
            WeatherQueryParser.parse("Como vai ficar o tempo amanhã?")
        )
    }

    @Test
    fun `ignores unrelated time or hardware temperature phrases`() {
        assertNull(WeatherQueryParser.parse("Quanto tempo falta para acabar?"))
        assertNull(WeatherQueryParser.parse("Qual a temperatura da bateria?"))
        assertNull(WeatherQueryParser.parse("Abrir WhatsApp"))
    }

    @Test
    fun `command engine routes online weather to CheckWeather and offline gracefully`() {
        val online = ElizaCommandEngine.tryHandleCommand(
            rawMessage = "Como está o clima em Belo Horizonte?",
            aiEnabled = true,
            isOnline = true
        )
        assertEquals(
            ElizaAction.CheckWeather(city = "Belo Horizonte", includeForecast = false),
            online?.action
        )

        val offline = ElizaCommandEngine.tryHandleCommand(
            rawMessage = "Como está o clima hoje?",
            aiEnabled = true,
            isOnline = false
        )
        assertNotNull(offline)
        assertTrue(offline!!.action is ElizaAction.OpenUrl)
        assertTrue(offline.responseText.contains("offline"))
    }

    @Test
    fun `command engine routes research-and-answer prompts to AI when online`() {
        val aiResearch = ElizaCommandEngine.tryHandleCommand(
            rawMessage = "Pesquise na internet e me diga quem ganhou o jogo ontem",
            aiEnabled = true,
            isOnline = true
        )
        assertNull(aiResearch)

        assertTrue(InternetLookupService.needsLiveInternetLookup("Qual a cotação do dólar hoje?"))
        assertTrue(InternetLookupService.needsLiveInternetLookup("Leia esse site https://example.com"))
        assertTrue(InternetLookupService.needsLiveInternetLookup("Últimas notícias de tecnologia"))
        assertFalse(InternetLookupService.needsLiveInternetLookup("Me conte uma piada"))
    }
}
