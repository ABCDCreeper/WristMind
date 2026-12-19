package com.wristmind.app.agent.tools

import com.wristmind.app.data.config.SearchConfig
import com.wristmind.app.data.config.SearchProviderType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

data class SearchEndpoints(
    val bochaUrl: String = "https://api.bochaai.com/v1/web-search",
    val tavilyUrl: String = "https://api.tavily.com/search",
    val serperUrl: String = "https://google.serper.dev/search",
    val braveUrl: String = "https://api.search.brave.com/res/v1/web/search",
    val so360Url: String = "https://www.so.com/s",
    val bingCnRssUrl: String = "https://cn.bing.com/search",
    val duckDuckGoLiteUrl: String = "https://lite.duckduckgo.com/lite/",
    val wikipediaEnApiUrl: String = "https://en.wikipedia.org/w/api.php",
    val wikipediaZhApiUrl: String = "https://zh.wikipedia.org/w/api.php"
)

private data class SearchResultItem(
    val title: String,
    val url: String,
    val snippet: String
)

class WebSearchTool(
    private val clientProvider: () -> OkHttpClient,
    private val searchConfigProvider: () -> SearchConfig,
    private val endpoints: SearchEndpoints = SearchEndpoints()
) : AgentTool {

    constructor(
        client: OkHttpClient,
        searchConfig: SearchConfig,
        endpoints: SearchEndpoints = SearchEndpoints()
    ) : this({ client }, { searchConfig }, endpoints)

    private val json = Json { ignoreUnknownKeys = true }

    override val name: String = TOOL_NAME

    override val description: String =
        "Search the web for current information and return concise results (title, url, snippet)."

    override val parametersSchema: JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("query") {
                put("type", "string")
                put("description", "Search query keywords.")
            }
            putJsonObject("max_results") {
                put("type", "integer")
                put("description", "Maximum number of results to return (1-8, default 4).")
            }
        }
        putJsonArray("required") {
            add(JsonPrimitive("query"))
        }
    }

    override suspend fun execute(argumentsJson: JsonObject): ToolExecutionResult {
        val queryElement = argumentsJson["query"]?.takeUnless { it is JsonNull }
        val query = (queryElement as? JsonPrimitive)?.contentOrNull?.trim()
        if (query.isNullOrEmpty()) {
            return ToolExecutionResult(
                output = "Missing required parameter 'query'",
                isError = true
            )
        }

        val maxResultsElement = argumentsJson["max_results"]?.takeUnless { it is JsonNull }
        val maxResults = if (maxResultsElement == null) {
            DEFAULT_MAX_RESULTS
        } else {
            val prim = maxResultsElement as? JsonPrimitive
                ?: return ToolExecutionResult(
                    output = "Invalid integer parameter 'max_results'",
                    isError = true
                )
            (prim.intOrNull ?: prim.contentOrNull?.toIntOrNull()
                ?: return ToolExecutionResult(
                    output = "Invalid integer parameter 'max_results'",
                    isError = true
                )).coerceIn(1, MAX_ALLOWED_RESULTS)
        }

        val config = searchConfigProvider()
        val client = clientProvider().newBuilder()
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()

        return withContext(Dispatchers.IO) {
            try {
                val (providerLabel, results) = when (config.provider) {
                    SearchProviderType.BOCHA -> "BOCHA" to searchBocha(client, config, query, maxResults)
                    SearchProviderType.TAVILY -> "TAVILY" to searchTavily(client, config, query, maxResults)
                    SearchProviderType.SERPER -> "SERPER" to searchSerper(client, config, query, maxResults)
                    SearchProviderType.BRAVE -> "BRAVE" to searchBrave(client, config, query, maxResults)
                    SearchProviderType.SEARXNG -> "SEARXNG" to searchSearxng(client, config, query, maxResults)
                    SearchProviderType.FREE_FALLBACK -> searchFreeFallback(client, query, maxResults)
                }
                ToolExecutionResult(
                    output = formatResultsJson(query, providerLabel, results.take(maxResults)),
                    isError = false
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                ToolExecutionResult(
                    output = "Search failed (${config.provider.name}): ${e.message ?: e::class.simpleName}",
                    isError = true
                )
            }
        }
    }

    private suspend fun searchBocha(
        client: OkHttpClient,
        config: SearchConfig,
        query: String,
        maxResults: Int
    ): List<SearchResultItem> {
        require(config.apiKey.isNotBlank()) { "Bocha search requires an API key" }
        val bodyJson = buildJsonObject {
            put("query", query)
            put("summary", true)
            put("count", maxResults)
        }.toString()
        val request = Request.Builder()
            .url(endpoints.bochaUrl)
            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
            .header("Authorization", "Bearer ${config.apiKey.trim()}")
            .header("Accept", "application/json")
            .build()

        val root = executeJsonRequest(client, request, "Bocha")
        val webPages = root["data"]?.asObjectOrNull()?.get("webPages")?.asObjectOrNull()
            ?: root["webPages"]?.asObjectOrNull()
        val itemsArray = webPages?.get("value") as? JsonArray ?: return emptyList()
        return parseJsonResultsArray(
            array = itemsArray,
            maxResults = maxResults,
            titleKeys = listOf("name", "title"),
            urlKeys = listOf("url", "link"),
            snippetKeys = listOf("summary", "snippet", "description")
        )
    }

    private suspend fun searchTavily(
        client: OkHttpClient,
        config: SearchConfig,
        query: String,
        maxResults: Int
    ): List<SearchResultItem> {
        require(config.apiKey.isNotBlank()) { "Tavily search requires an API key" }
        val bodyJson = buildJsonObject {
            put("api_key", config.apiKey.trim())
            put("query", query)
            put("max_results", maxResults)
            put("search_depth", "basic")
        }.toString()
        val request = Request.Builder()
            .url(endpoints.tavilyUrl)
            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
            .header("Authorization", "Bearer ${config.apiKey.trim()}")
            .header("Accept", "application/json")
            .build()

        val root = executeJsonRequest(client, request, "Tavily")
        val itemsArray = root["results"] as? JsonArray ?: return emptyList()
        return parseJsonResultsArray(
            array = itemsArray,
            maxResults = maxResults,
            titleKeys = listOf("title", "name"),
            urlKeys = listOf("url", "link"),
            snippetKeys = listOf("content", "snippet", "description")
        )
    }

    private suspend fun searchSerper(
        client: OkHttpClient,
        config: SearchConfig,
        query: String,
        maxResults: Int
    ): List<SearchResultItem> {
        require(config.apiKey.isNotBlank()) { "Serper search requires an API key" }
        val bodyJson = buildJsonObject {
            put("q", query)
            put("num", maxResults)
        }.toString()
        val request = Request.Builder()
            .url(endpoints.serperUrl)
            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
            .header("X-API-KEY", config.apiKey.trim())
            .header("Accept", "application/json")
            .build()

        val root = executeJsonRequest(client, request, "Serper")
        val itemsArray = root["organic"] as? JsonArray ?: return emptyList()
        return parseJsonResultsArray(
            array = itemsArray,
            maxResults = maxResults,
            titleKeys = listOf("title", "name"),
            urlKeys = listOf("link", "url"),
            snippetKeys = listOf("snippet", "description")
        )
    }

    private suspend fun searchBrave(
        client: OkHttpClient,
        config: SearchConfig,
        query: String,
        maxResults: Int
    ): List<SearchResultItem> {
        require(config.apiKey.isNotBlank()) { "Brave search requires an API key" }
        val baseUrl = endpoints.braveUrl.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Invalid Brave endpoint URL")
        val url = baseUrl.newBuilder()
            .setQueryParameter("q", query)
            .setQueryParameter("count", maxResults.toString())
            .build()
        val request = Request.Builder()
            .url(url)
            .get()
            .header("X-Subscription-Token", config.apiKey.trim())
            .header("Accept", "application/json")
            .build()

        val root = executeJsonRequest(client, request, "Brave")
        val itemsArray = root["web"]?.asObjectOrNull()?.get("results") as? JsonArray ?: return emptyList()
        return parseJsonResultsArray(
            array = itemsArray,
            maxResults = maxResults,
            titleKeys = listOf("title", "name"),
            urlKeys = listOf("url", "link"),
            snippetKeys = listOf("description", "snippet")
        )
    }

    private suspend fun searchSearxng(
        client: OkHttpClient,
        config: SearchConfig,
        query: String,
        maxResults: Int
    ): List<SearchResultItem> {
        val rawBase = config.searxngUrl.trim().trimEnd('/')
        require(rawBase.isNotEmpty()) { "SearXNG URL is not configured" }
        val searchEndpoint = if (rawBase.endsWith("/search", ignoreCase = true)) {
            rawBase
        } else {
            "$rawBase/search"
        }
        val baseUrl = searchEndpoint.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Invalid SearXNG URL: ${config.searxngUrl}")
        val url = baseUrl.newBuilder()
            .setQueryParameter("format", "json")
            .setQueryParameter("q", query)
            .build()

        val reqBuilder = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "application/json")
        if (config.apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer ${config.apiKey.trim()}")
        }

        val root = executeJsonRequest(client, reqBuilder.build(), "SearXNG")
        val itemsArray = root["results"] as? JsonArray ?: return emptyList()
        return parseJsonResultsArray(
            array = itemsArray,
            maxResults = maxResults,
            titleKeys = listOf("title", "name"),
            urlKeys = listOf("url", "link"),
            snippetKeys = listOf("content", "snippet", "description")
        )
    }

    private suspend fun searchFreeFallback(
        client: OkHttpClient,
        query: String,
        maxResults: Int
    ): Pair<String, List<SearchResultItem>> {
        val fallbackClient = client.newBuilder()
            .connectTimeout(FREE_FALLBACK_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(FREE_FALLBACK_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(FREE_FALLBACK_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()

        val tiers: List<Pair<String, suspend () -> List<SearchResultItem>>> = listOf(
            "SO360" to { searchSo360(fallbackClient, query, maxResults) },
            "BING_CN_RSS" to { searchBingCnRss(fallbackClient, query, maxResults) },
            "DUCKDUCKGO_LITE" to { searchDuckDuckGoLite(fallbackClient, query, maxResults) },
            "WIKIPEDIA" to { searchWikipediaOpenSearch(fallbackClient, query, maxResults) }
        )

        val errors = mutableListOf<String>()
        var lastEmptyProvider: String? = null

        for ((label, runner) in tiers) {
            val items = try {
                runner()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                errors.add("$label (${e.message ?: e::class.simpleName})")
                null
            }
            if (items != null) {
                if (items.isNotEmpty()) {
                    return label to items
                }
                lastEmptyProvider = label
            }
        }

        if (lastEmptyProvider != null) {
            return (if (errors.isEmpty()) "FREE_FALLBACK" else lastEmptyProvider) to emptyList()
        }
        throw IllegalStateException("All free search fallbacks failed: ${errors.joinToString("; ")}")
    }

    private suspend fun searchSo360(
        client: OkHttpClient,
        query: String,
        maxResults: Int
    ): List<SearchResultItem> {
        val baseUrl = endpoints.so360Url.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Invalid 360 Search URL")
        val url = baseUrl.newBuilder()
            .setQueryParameter("q", query)
            .build()
        val request = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", DESKTOP_BROWSER_USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .build()

        val html = executeTextRequest(client, request, "360 Search")
        return parseSo360Html(html, maxResults)
    }

    private suspend fun searchBingCnRss(
        client: OkHttpClient,
        query: String,
        maxResults: Int
    ): List<SearchResultItem> {
        val baseUrl = endpoints.bingCnRssUrl.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Invalid Bing CN Search URL")
        val url = baseUrl.newBuilder()
            .setQueryParameter("q", query)
            .setQueryParameter("format", "rss")
            .build()
        val request = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", DESKTOP_BROWSER_USER_AGENT)
            .header("Accept", "application/rss+xml, application/xml, text/xml;q=0.9, */*;q=0.8")
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .build()

        val xml = executeTextRequest(client, request, "Bing CN RSS")
        return parseBingCnRssXml(xml, maxResults)
    }

    private suspend fun searchDuckDuckGoLite(
        client: OkHttpClient,
        query: String,
        maxResults: Int
    ): List<SearchResultItem> {
        val formBody = FormBody.Builder()
            .add("q", query)
            .build()
        val request = Request.Builder()
            .url(endpoints.duckDuckGoLiteUrl)
            .post(formBody)
            .header("User-Agent", BROWSER_USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml;q=0.9,*/*;q=0.8")
            .build()

        val html = executeTextRequest(client, request, "DuckDuckGo Lite")
        return parseDuckDuckGoLiteHtml(html, maxResults)
    }

    private suspend fun searchWikipediaOpenSearch(
        client: OkHttpClient,
        query: String,
        maxResults: Int
    ): List<SearchResultItem> {
        val baseEndpoint = if (containsCjk(query)) {
            endpoints.wikipediaZhApiUrl
        } else {
            endpoints.wikipediaEnApiUrl
        }
        val baseUrl = baseEndpoint.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Invalid Wikipedia API URL")
        val url = baseUrl.newBuilder()
            .setQueryParameter("action", "opensearch")
            .setQueryParameter("search", query)
            .setQueryParameter("limit", maxResults.toString())
            .setQueryParameter("namespace", "0")
            .setQueryParameter("format", "json")
            .build()

        val request = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", WIKI_USER_AGENT)
            .header("Accept", "application/json")
            .build()

        val bodyText = executeTextRequest(client, request, "Wikipedia")
        val rootArray = json.parseToJsonElement(bodyText).jsonArray
        if (rootArray.size < 4) return emptyList()

        val titles = rootArray[1].jsonArray
        val descriptions = rootArray[2].jsonArray
        val urls = rootArray[3].jsonArray

        val count = minOf(maxResults, titles.size, urls.size)
        val results = ArrayList<SearchResultItem>(count)
        for (i in 0 until count) {
            val title = titles[i].jsonPrimitive.contentOrNull?.trim().orEmpty()
            val itemUrl = urls[i].jsonPrimitive.contentOrNull?.trim().orEmpty()
            val snippet = descriptions.getOrNull(i)?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (title.isNotEmpty() && itemUrl.isNotEmpty()) {
                results.add(SearchResultItem(title = title, url = itemUrl, snippet = snippet))
            }
        }
        return results
    }

    private suspend fun executeJsonRequest(
        client: OkHttpClient,
        request: Request,
        providerName: String
    ): JsonObject {
        val text = executeTextRequest(client, request, providerName)
        return json.parseToJsonElement(text).jsonObject
    }

    private suspend fun executeTextRequest(
        client: OkHttpClient,
        request: Request,
        providerName: String
    ): String {
        return client.executeCancellable(request) { response ->
            val body = response.body
            val charset = body?.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
            if (!response.isSuccessful) {
                val errorBytes = body?.readBoundedBytes(ERROR_PREVIEW_MAX_BYTES) ?: ByteArray(0)
                val preview = String(errorBytes, charset).take(200).trim()
                val detail = if (preview.isNotEmpty()) ": $preview" else ""
                throw IllegalStateException("$providerName returned HTTP ${response.code}$detail")
            }
            if (body == null) return@executeCancellable ""
            val rawBytes = body.readBoundedBytes(MAX_RESPONSE_BYTES.toLong())
            String(rawBytes, charset)
        }
    }

    private fun parseJsonResultsArray(
        array: JsonArray,
        maxResults: Int,
        titleKeys: List<String>,
        urlKeys: List<String>,
        snippetKeys: List<String>
    ): List<SearchResultItem> {
        val items = ArrayList<SearchResultItem>(minOf(array.size, maxResults))
        for (element in array) {
            if (items.size >= maxResults) break
            val obj = element.asObjectOrNull() ?: continue
            val url = obj.firstNonEmptyString(urlKeys)
            val title = obj.firstNonEmptyString(titleKeys)
            val snippet = obj.firstNonEmptyString(snippetKeys)
            if (url.isNotEmpty() || title.isNotEmpty()) {
                items.add(
                    SearchResultItem(
                        title = HtmlTextExtractor.decodeEntities(title),
                        url = url,
                        snippet = HtmlTextExtractor.extractPlainText(snippet, stripLayoutTags = false)
                    )
                )
            }
        }
        return items
    }

    private fun parseSo360Html(html: String, maxResults: Int): List<SearchResultItem> {
        val items = ArrayList<SearchResultItem>(maxResults)
        val seenUrls = HashSet<String>()
        val listMatches = SO360_LI_REGEX.findAll(html).toList()

        for (idx in listMatches.indices) {
            if (items.size >= maxResults) break
            val liMatch = listMatches[idx]
            val start = liMatch.range.first
            val nextLiStart = listMatches.getOrNull(idx + 1)?.range?.first ?: html.length
            val h3Match = SO360_H3_REGEX.find(html, liMatch.range.last + 1) ?: continue
            if (h3Match.range.first >= nextLiStart) continue

            val closingLi = html.indexOf("</li>", h3Match.range.last + 1)
            val end = if (closingLi in (h3Match.range.last + 1) until nextLiStart) {
                closingLi
            } else {
                nextLiStart
            }
            val chunk = html.substring(start, end)
            val h3Html = h3Match.groupValues[1]

            val anchorMatch = SO360_ANCHOR_REGEX.find(h3Html) ?: continue
            val rawHref = HtmlTextExtractor.decodeEntities(
                anchorMatch.groupValues.drop(1).take(3).firstOrNull { it.isNotEmpty() }.orEmpty()
            ).trim()
            val rawMdUrl = SO360_MDURL_REGEX.find(chunk)?.groupValues?.getOrNull(1)?.let {
                HtmlTextExtractor.decodeEntities(it).trim()
            }

            val candidateUrl = listOfNotNull(rawMdUrl, rawHref)
                .firstOrNull { url ->
                    val parsed = url.toHttpUrlOrNull()
                    parsed != null && (parsed.scheme == "http" || parsed.scheme == "https")
                } ?: continue
            val parsedHost = candidateUrl.toHttpUrlOrNull()?.host?.lowercase().orEmpty()
            if (parsedHost in BLOCKED_SO360_HOSTS ||
                parsedHost.endsWith(".image.so.com") ||
                parsedHost.endsWith(".video.so.com")
            ) {
                continue
            }

            val title = HtmlTextExtractor.extractPlainText(anchorMatch.groupValues[4], stripLayoutTags = false)
            if (title.isEmpty()) continue
            if (!seenUrls.add(candidateUrl)) continue

            val afterH3 = if (h3Match.range.last + 1 < end) {
                html.substring(h3Match.range.last + 1, end)
            } else {
                ""
            }
            val cleanedAfterH3 = SO360_NOISE_TAG_REGEX.replace(afterH3, " ")
            val snippetRaw = SO360_SNIPPET_REGEX.find(cleanedAfterH3)?.groupValues?.getOrNull(2)
                ?: cleanedAfterH3
            val snippet = HtmlTextExtractor.extractPlainText(snippetRaw, stripLayoutTags = false)
                .let { if (it.length > 240) it.take(240) else it }

            items.add(SearchResultItem(title = title, url = candidateUrl, snippet = snippet))
        }
        return items
    }

    private fun parseBingCnRssXml(xml: String, maxResults: Int): List<SearchResultItem> {
        val items = ArrayList<SearchResultItem>(maxResults)
        for (itemMatch in RSS_ITEM_REGEX.findAll(xml)) {
            if (items.size >= maxResults) break
            val block = itemMatch.groupValues[1]
            val title = extractXmlTagText(block, "title", decodeHtmlMarkup = true)
            val link = extractXmlTagText(block, "link", decodeHtmlMarkup = false)
            val snippet = extractXmlTagText(block, "description", decodeHtmlMarkup = true)
                .let { if (it.length > 240) it.take(240) else it }

            val parsed = link.toHttpUrlOrNull() ?: continue
            if ((parsed.scheme == "http" || parsed.scheme == "https") && title.isNotEmpty()) {
                items.add(SearchResultItem(title = title, url = link, snippet = snippet))
            }
        }
        return items
    }

    private fun extractXmlTagText(block: String, tagName: String, decodeHtmlMarkup: Boolean): String {
        val regex = when (tagName) {
            "title" -> RSS_TITLE_REGEX
            "link" -> RSS_LINK_REGEX
            else -> RSS_DESCRIPTION_REGEX
        }
        val raw = regex.find(block)?.groupValues?.getOrNull(1)?.trim() ?: return ""
        val unwrapped = CDATA_REGEX.matchEntire(raw)?.groupValues?.getOrNull(1) ?: raw
        return if (decodeHtmlMarkup) {
            HtmlTextExtractor.extractPlainText(unwrapped, stripLayoutTags = false)
        } else {
            HtmlTextExtractor.decodeEntities(unwrapped).trim()
        }
    }

    private fun parseDuckDuckGoLiteHtml(html: String, maxResults: Int): List<SearchResultItem> {
        val items = ArrayList<SearchResultItem>(maxResults)
        val anchorMatches = DDG_ANCHOR_REGEX.findAll(html).toList()

        for (idx in anchorMatches.indices) {
            if (items.size >= maxResults) break
            val match = anchorMatches[idx]
            val attrs = match.groupValues[1]
            if (!attrs.contains("result-link", ignoreCase = true) &&
                !attrs.contains("result__a", ignoreCase = true)
            ) {
                continue
            }

            val rawHref = HREF_ATTR_REGEX.find(attrs)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }
                ?: continue
            val resolvedUrl = resolveDuckDuckGoHref(HtmlTextExtractor.decodeEntities(rawHref))
                ?: continue
            val title = HtmlTextExtractor.extractPlainText(match.groupValues[2], stripLayoutTags = false)
            if (title.isEmpty()) continue

            val searchStart = match.range.last + 1
            val searchEnd = anchorMatches.getOrNull(idx + 1)?.range?.first ?: html.length
            val slice = if (searchStart < searchEnd) html.substring(searchStart, searchEnd) else ""
            val snippetMatch = DDG_SNIPPET_REGEX.find(slice)
            val snippet = snippetMatch?.let {
                HtmlTextExtractor.extractPlainText(it.groupValues[2], stripLayoutTags = false)
            }.orEmpty()

            items.add(SearchResultItem(title = title, url = resolvedUrl, snippet = snippet))
        }
        return items
    }

    private fun resolveDuckDuckGoHref(rawHref: String): String? {
        val trimmed = rawHref.trim()
        if (trimmed.isEmpty()) return null
        val normalized = when {
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("/") -> "https://duckduckgo.com$trimmed"
            else -> trimmed
        }
        val parsed = normalized.toHttpUrlOrNull() ?: return null
        if (parsed.host.endsWith("duckduckgo.com", ignoreCase = true)) {
            if (parsed.encodedPath.startsWith("/y.js")) return null
            val target = parsed.queryParameter("uddg")?.trim()
            if (!target.isNullOrEmpty()) return target
        }
        return parsed.toString()
    }

    private fun formatResultsJson(
        query: String,
        provider: String,
        results: List<SearchResultItem>
    ): String = buildJsonObject {
        put("query", query)
        put("provider", provider)
        put(
            "results",
            buildJsonArray {
                results.forEach { item ->
                    add(
                        buildJsonObject {
                            put("title", item.title)
                            put("url", item.url)
                            put("snippet", item.snippet)
                        }
                    )
                }
            }
        )
    }.toString()

    private fun JsonObject.firstNonEmptyString(keys: List<String>): String {
        for (key in keys) {
            val value = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()
            if (!value.isNullOrEmpty()) return value
        }
        return ""
    }

    private fun kotlinx.serialization.json.JsonElement.asObjectOrNull(): JsonObject? =
        this as? JsonObject

    private fun containsCjk(text: String): Boolean = text.any { ch ->
        Character.UnicodeBlock.of(ch) == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS
    }

    companion object {
        const val TOOL_NAME = "web_search"
        const val DEFAULT_MAX_RESULTS = 4
        const val MAX_ALLOWED_RESULTS = 8
        const val TIMEOUT_SECONDS = 12L
        const val FREE_FALLBACK_TIMEOUT_SECONDS = 8L
        const val MAX_RESPONSE_BYTES = 512 * 1024
        private const val ERROR_PREVIEW_MAX_BYTES = 4_096L

        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13; WearOS) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
        private const val DESKTOP_BROWSER_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
        private const val WIKI_USER_AGENT = "WristMind/1.0 (Smartwatch AI Assistant)"

        private val BLOCKED_SO360_HOSTS = setOf(
            "image.so.com",
            "video.so.com",
            "tv.360kan.com",
            "ai.so.com"
        )
        private val SO360_LI_REGEX = Regex(
            """<li\b[^>]*class\s*=\s*["'][^"']*res-list[^"']*["'][^>]*>""",
            RegexOption.IGNORE_CASE
        )
        private val SO360_H3_REGEX = Regex(
            """<h3\b[^>]*>([\s\S]*?)</h3>""",
            RegexOption.IGNORE_CASE
        )
        private val SO360_ANCHOR_REGEX = Regex(
            """<a\b[^>]*href\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))[^>]*>([\s\S]*?)</a>""",
            RegexOption.IGNORE_CASE
        )
        private val SO360_MDURL_REGEX = Regex(
            """\bdata-mdurl\s*=\s*(?:"([^"]*)"|'([^']*)')""",
            RegexOption.IGNORE_CASE
        )
        private val SO360_NOISE_TAG_REGEX = Regex(
            """<(script|style)\b[\s\S]*?</\1>""",
            RegexOption.IGNORE_CASE
        )
        private val SO360_SNIPPET_REGEX = Regex(
            """<(p|div|span)\b[^>]*class\s*=\s*["'][^"']*(?:res-desc|res-list-summary|g-ellipsis|summary)[^"']*["'][^>]*>([\s\S]*?)</\1>""",
            RegexOption.IGNORE_CASE
        )

        private val RSS_ITEM_REGEX = Regex("""<item\b[^>]*>([\s\S]*?)</item>""", RegexOption.IGNORE_CASE)
        private val RSS_TITLE_REGEX = Regex("""<title\b[^>]*>([\s\S]*?)</title>""", RegexOption.IGNORE_CASE)
        private val RSS_LINK_REGEX = Regex("""<link\b[^>]*>([\s\S]*?)</link>""", RegexOption.IGNORE_CASE)
        private val RSS_DESCRIPTION_REGEX = Regex("""<description\b[^>]*>([\s\S]*?)</description>""", RegexOption.IGNORE_CASE)
        private val CDATA_REGEX = Regex("""^<!\[CDATA\[([\s\S]*?)\]\]>$""")

        private val DDG_ANCHOR_REGEX = Regex(
            """<a\b([^>]*)>([\s\S]*?)</a>""",
            RegexOption.IGNORE_CASE
        )
        private val DDG_SNIPPET_REGEX = Regex(
            """<(td|a|div)\b[^>]*class\s*=\s*["'][^"']*(?:result-snippet|result__snippet)[^"']*["'][^>]*>([\s\S]*?)</\1>""",
            RegexOption.IGNORE_CASE
        )
        private val HREF_ATTR_REGEX = Regex(
            """\bhref\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""",
            RegexOption.IGNORE_CASE
        )
    }
}
