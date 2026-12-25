package com.example.system

import android.util.Log
import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TAG = "InternetLookupService"
private const val NET_TIMEOUT_MS = 8_000
private const val MAX_WEB_PAGE_CHARS = 3_200

data class InternetLookupContext(
    val currentDateTime: String,
    val summaryText: String
)

object InternetLookupService {

    private val ptBrLocale = Locale.forLanguageTag("pt-BR")
    private val urlRegex = Regex("https?://[^\\s\\])>\"']+", RegexOption.IGNORE_CASE)
    private val domainRegex = Regex(
        "\\b(?:[a-zA-Z0-9-]+\\.)+(?:com(?:\\.br)?|org(?:\\.br)?|net|gov(?:\\.br)?|edu(?:\\.br)?|io|dev|ai|app|br)\\b(?:/[^\\s\\])>\"']*)?",
        RegexOption.IGNORE_CASE
    )

    private val liveTriggerTerms = listOf(
        "noticia", "noticias", "manchete", "acontecendo", "ultimas",
        "hoje", "agora", "atualmente", "neste momento", "recente",
        "2025", "2026", "2027",
        "dolar", "euro", "bitcoin", "btc", "cotacao", "cambio", "ibovespa", "acao", "acoes",
        "placar", "jogo", "partida", "campeonato", "brasileirao", "tabela", "ganhou", "campeao",
        "preco", "quanto custa", "valor do", "valor da",
        "pesquise", "pesquisar", "busque", "buscar", "procure", "procurar",
        "na internet", "no google", "na web", "navegador",
        "site", "link", "pagina", "portal", "resuma esse link", "leia esse site",
        "portfolio", "criador", "paulo farias",
        "quem e ", "o que e ", "onde fica ", "qual e o ", "quais sao "
    )

    fun extractTargetUrl(query: String): String? {
        urlRegex.find(query)?.value?.let { return it }
        val domain = domainRegex.find(query)?.value
        if (domain != null) return "https://$domain"
        val norm = stripAccents(query.lowercase(ptBrLocale))
        if (norm.contains("portfolio") || norm.contains("paulo farias")) {
            return com.example.domain.ElizaIdentityAndCapabilities.CREATOR_PORTFOLIO_URL
        }
        return null
    }

    fun needsLiveInternetLookup(query: String): Boolean {
        if (extractTargetUrl(query) != null) return true
        val norm = stripAccents(query.lowercase(ptBrLocale))
        return liveTriggerTerms.any { norm.contains(it) }
    }

    suspend fun gatherContextIfNeeded(query: String): InternetLookupContext? =
        withContext(Dispatchers.IO) {
            val nowText = SimpleDateFormat("EEEE, dd/MM/yyyy 'às' HH:mm", ptBrLocale).format(Date())
            val directUrl = extractTargetUrl(query)
            val shouldFetch = needsLiveInternetLookup(query)
            if (!shouldFetch && directUrl == null) {
                return@withContext null
            }

            val sections = mutableListOf<String>()

            if (directUrl != null) {
                fetchReadableWebPage(directUrl)?.let { pageText ->
                    sections.add("Conteúdo obtido da página ($directUrl):\n$pageText")
                }
            }

            val norm = stripAccents(query.lowercase(ptBrLocale))
            if (norm.contains("dolar") || norm.contains("euro") || norm.contains("bitcoin") ||
                norm.contains("btc") || norm.contains("cotacao") || norm.contains("cambio")
            ) {
                fetchCurrencyRates()?.let { rates ->
                    sections.add("Cotações financeiras em tempo real:\n$rates")
                }
            }

            val searchTerms = cleanSearchQuery(query, directUrl)
            if (searchTerms.isNotBlank()) {
                fetchDuckDuckGoResults(searchTerms)?.let { webResults ->
                    sections.add("Resultados gerais da internet (DuckDuckGo):\n$webResults")
                }
                fetchGoogleNewsRss(searchTerms)?.let { news ->
                    sections.add("Notícias recentes (Google News):\n$news")
                }
                fetchWikipediaExtract(searchTerms)?.let { wiki ->
                    sections.add("Resumo enciclopédico (Wikipédia):\n$wiki")
                }
            }

            if (sections.isEmpty()) {
                return@withContext InternetLookupContext(
                    currentDateTime = nowText,
                    summaryText = ""
                )
            }

            InternetLookupContext(
                currentDateTime = nowText,
                summaryText = sections.joinToString("\n\n")
            )
        }

    private fun fetchDuckDuckGoResults(query: String, maxResults: Int = 5): String? {
        return try {
            val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
            val html = httpGet("https://html.duckduckgo.com/html/?q=$encoded&kl=br-pt", maxBytes = 200_000)
                ?: return null
            parseDuckDuckGoHtml(html, maxResults)
        } catch (e: Exception) {
            Log.w(TAG, "DuckDuckGo web search failed", e)
            null
        }
    }

    internal fun parseDuckDuckGoHtml(html: String, maxResults: Int = 5): String? {
        val anchorRegex = Regex(
            "(?is)<a[^>]*class=\"[^\"]*result__a[^\"]*\"[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>"
        )
        val snippetRegex = Regex(
            "(?is)<(?:a|div)[^>]*class=\"[^\"]*result__snippet[^\"]*\"[^>]*>(.*?)</(?:a|div)>"
        )
        val anchors = anchorRegex.findAll(html).toList()
        if (anchors.isEmpty()) return null

        val snippets = snippetRegex.findAll(html).map { cleanHtmlText(it.groupValues[1]) }.toList()
        val lines = mutableListOf<String>()
        for ((index, match) in anchors.withIndex()) {
            if (lines.size >= maxResults) break
            val rawHref = match.groupValues[1]
            val title = cleanHtmlText(match.groupValues[2])
            if (title.isBlank()) continue
            val resolvedUrl = resolveDuckDuckGoRedirectUrl(rawHref)
            val snippet = snippets.getOrNull(index).orEmpty()
            val entry = buildString {
                append("- ").append(title)
                if (resolvedUrl.isNotBlank()) append(" [").append(resolvedUrl).append("]")
                if (snippet.isNotBlank()) append(": ").append(snippet.take(220))
            }
            lines.add(entry)
        }
        return lines.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    private fun resolveDuckDuckGoRedirectUrl(rawHref: String): String {
        val decodedHref = rawHref.replace("&amp;", "&")
        val uddgMatch = Regex("[?&]uddg=([^&]+)").find(decodedHref)
        return if (uddgMatch != null) {
            runCatching {
                java.net.URLDecoder.decode(uddgMatch.groupValues[1], StandardCharsets.UTF_8.name())
            }.getOrDefault(decodedHref)
        } else if (decodedHref.startsWith("//")) {
            "https:$decodedHref"
        } else {
            decodedHref
        }
    }

    private fun cleanHtmlText(raw: String): String {
        return raw
            .replace(Regex("(?s)<[^>]+>"), " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun fetchCurrencyRates(): String? {
        return try {
            val raw = httpGet("https://economia.awesomeapi.com.br/json/last/USD-BRL,EUR-BRL,BTC-BRL")
                ?: return null
            val json = JSONObject(raw)
            val lines = mutableListOf<String>()
            listOf("USDBRL" to "Dólar (USD)", "EURBRL" to "Euro (EUR)", "BTCBRL" to "Bitcoin (BTC)")
                .forEach { (key, label) ->
                    json.optJSONObject(key)?.let { obj ->
                        val bid = obj.optString("bid")
                        val pct = obj.optString("pctChange")
                        val date = obj.optString("create_date")
                        if (bid.isNotBlank()) {
                            lines.add("- $label: R$ $bid (variação: $pct%, atualizado em $date)")
                        }
                    }
                }
            lines.takeIf { it.isNotEmpty() }?.joinToString("\n")
        } catch (e: Exception) {
            Log.w(TAG, "Currency fetch failed", e)
            null
        }
    }

    private fun fetchGoogleNewsRss(query: String): String? {
        return try {
            val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
            val rssUrl = "https://news.google.com/rss/search?q=$encoded&hl=pt-BR&gl=BR&ceid=BR:pt-419"
            val xml = httpGet(rssUrl) ?: return null
            parseNewsItems(xml, maxItems = 5)
        } catch (e: Exception) {
            Log.w(TAG, "Google News RSS fetch failed", e)
            null
        }
    }

    internal fun parseNewsItems(xml: String, maxItems: Int = 5): String? {
        return try {
            val parser = Xml.newPullParser()
            parser.setInput(StringReader(xml))
            var inItem = false
            var currentTag = ""
            var title = ""
            var pubDate = ""
            val items = mutableListOf<String>()

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT && items.size < maxItems) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        currentTag = parser.name.orEmpty()
                        if (currentTag == "item") {
                            inItem = true
                            title = ""
                            pubDate = ""
                        }
                    }

                    XmlPullParser.TEXT -> {
                        if (inItem) {
                            when (currentTag) {
                                "title" -> title += parser.text.orEmpty()
                                "pubDate" -> pubDate += parser.text.orEmpty()
                            }
                        }
                    }

                    XmlPullParser.END_TAG -> {
                        if (parser.name == "item" && inItem) {
                            val cleanTitle = title.trim()
                            if (cleanTitle.isNotEmpty()) {
                                val datePart = pubDate.trim().takeIf { it.isNotEmpty() }?.let { " ($it)" }.orEmpty()
                                items.add("- $cleanTitle$datePart")
                            }
                            inItem = false
                        }
                        currentTag = ""
                    }
                }
                eventType = parser.next()
            }
            items.takeIf { it.isNotEmpty() }?.joinToString("\n")
        } catch (e: Exception) {
            Log.w(TAG, "Unable to parse RSS XML", e)
            null
        }
    }

    private fun fetchWikipediaExtract(query: String): String? {
        return try {
            val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name())
            val searchUrl = "https://pt.wikipedia.org/w/api.php?action=query&list=search&srsearch=$encoded&srlimit=1&utf8=&format=json"
            val searchRaw = httpGet(searchUrl) ?: return null
            val searchJson = JSONObject(searchRaw)
            val hits = searchJson.optJSONObject("query")?.optJSONArray("search") ?: return null
            if (hits.length() == 0) return null
            val title = hits.getJSONObject(0).optString("title")
            if (title.isBlank()) return null

            val encodedTitle = URLEncoder.encode(title.replace(" ", "_"), StandardCharsets.UTF_8.name())
            val summaryRaw = httpGet("https://pt.wikipedia.org/api/rest_v1/page/summary/$encodedTitle")
                ?: return null
            val extract = JSONObject(summaryRaw).optString("extract").trim()
            if (extract.isNotBlank()) "$title: ${extract.take(900)}" else null
        } catch (e: Exception) {
            Log.w(TAG, "Wikipedia fetch failed", e)
            null
        }
    }

    private fun fetchReadableWebPage(urlString: String): String? {
        return try {
            val html = httpGet(urlString, maxBytes = 150_000) ?: return null
            val noScripts = html
                .replace(Regex("(?is)<script[^>]*>.*?</script>"), " ")
                .replace(Regex("(?is)<style[^>]*>.*?</style>"), " ")
                .replace(Regex("(?is)<noscript[^>]*>.*?</noscript>"), " ")
            val plain = cleanHtmlText(noScripts)
            plain.take(MAX_WEB_PAGE_CHARS).ifBlank { null }
        } catch (e: Exception) {
            Log.w(TAG, "Web page fetch failed for $urlString", e)
            null
        }
    }

    private fun cleanSearchQuery(query: String, directUrl: String?): String {
        var cleaned = query
        if (directUrl != null) {
            val withoutScheme = directUrl.removePrefix("https://").removePrefix("http://")
            cleaned = cleaned.replace(directUrl, " ").replace(withoutScheme, " ")
        }
        return cleaned
            .replace(Regex("(?i)^(?:eliza|elisa|jarvis)[,:]?\\s*"), "")
            .replace(Regex("(?i)^(?:por\\s+favor\\s+)?(?:pesquise|pesquisar|busque|buscar|procure|procurar|me\\s+diga|responda|veja|consulte)\\s+(?:na\\s+internet|na\\s+web|no\\s+google|no\\s+navegador)?\\s*(?:e\\s+me\\s+(?:diga|responda)\\s+)?(?:sobre|por)?\\s*"), "")
            .trim()
            .trim('?', '!', '.', ':', ' ')
            .take(120)
    }

    private fun httpGet(urlString: String, maxBytes: Int = 250_000): String? {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            connectTimeout = NET_TIMEOUT_MS
            readTimeout = NET_TIMEOUT_MS
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14; ElizaAI/1.0)")
        }
        return try {
            if (conn.responseCode in 200..299) {
                BufferedReader(InputStreamReader(conn.inputStream, StandardCharsets.UTF_8)).use { reader ->
                    val sb = StringBuilder()
                    val buffer = CharArray(4096)
                    var total = 0
                    while (true) {
                        val read = reader.read(buffer)
                        if (read <= 0) break
                        val allowed = minOf(read, maxBytes - total)
                        if (allowed > 0) {
                            sb.append(buffer, 0, allowed)
                            total += allowed
                        }
                        if (total >= maxBytes) break
                    }
                    sb.toString()
                }
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun stripAccents(input: String): String {
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    }
}
