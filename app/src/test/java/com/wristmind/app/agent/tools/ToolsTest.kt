package com.wristmind.app.agent.tools

import com.wristmind.app.data.config.SearchConfig
import com.wristmind.app.data.config.SearchProviderType
import com.wristmind.app.data.config.ToolToggles
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import okio.BufferedSource
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.time.Clock
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.system.measureTimeMillis

class ToolsTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun ssrfGuard_blocksLocalhostPrivateAndLinkLocalAddresses() {
        val blockedUrls = listOf(
            "http://127.0.0.1:8765/",
            "http://localhost/",
            "http://sub.localhost/api",
            "http://10.0.0.1/",
            "http://172.16.5.1/",
            "http://192.168.1.1/",
            "http://169.254.169.254/",
            "http://[::1]/",
            "http://[fc00::1]/",
            "http://[fd12:3456:789a::1]/",
            "http://[fe80::1]/",
            "http://0.0.0.0/",
            "http://224.0.0.1/",
            "http://[::ffff:127.0.0.1]/",
            "http://[2002:7f00:0001::1]/",
            "http://[2001:0000:4136:e378:8000:63bf:80ff:fffe]/",
            "http://2130706433/",
            "http://0x7f000001/",
            "http://127.1/",
            "http://100.64.0.1/",
            "http://[::]/",
            "http://watch.local/",
            "http://user:pass@93.184.216.34/",
            "file:///etc/passwd",
            "ftp://93.184.216.34/file",
            ""
        )

        for (url in blockedUrls) {
            val result = SsrfGuard.validateUrl(url)
            assertTrue("Expected SsrfGuard to reject: $url", result.isFailure)
        }

        // Domain whose DNS resolves to a private RFC1918 IP must also be rejected
        val dnsPrivateResult = SsrfGuard.validateUrl("https://evil-rebind.example.com/secret") {
            listOf(InetAddress.getByAddress("evil-rebind.example.com", byteArrayOf(10, 0, 0, 5)))
        }
        assertTrue("Expected private DNS resolution to be blocked", dnsPrivateResult.isFailure)

        // Raw IPv4-mapped IPv6 Inet6Address bytes (::ffff:192.168.1.1) must be blocked
        val mappedIpv6Bytes = byteArrayOf(
            0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
            0xFF.toByte(), 0xFF.toByte(),
            192.toByte(), 168.toByte(), 1, 1
        )
        val mappedIpv6Result = SsrfGuard.validateUrl("https://mapped.example.com/") {
            listOf(InetAddress.getByAddress("mapped.example.com", mappedIpv6Bytes))
        }
        assertTrue("Expected IPv4-mapped IPv6 private address to be blocked", mappedIpv6Result.isFailure)

        // Public IPv4 literal is allowed
        val allowedIpResult = SsrfGuard.validateUrl("https://93.184.216.34/index.html")
        assertTrue("Expected public IP 93.184.216.34 to be allowed", allowedIpResult.isSuccess)
        assertEquals("93.184.216.34", allowedIpResult.getOrThrow().host)

        // Domain resolving to public IP is allowed
        val allowedDomainResult = SsrfGuard.validateUrl("https://example.com/article") {
            listOf(InetAddress.getByAddress("example.com", byteArrayOf(93, 184.toByte(), 216.toByte(), 34)))
        }
        assertTrue("Expected public domain resolution to be allowed", allowedDomainResult.isSuccess)
    }

    @Test
    fun fetchWebpage_blocksRedirectToPrivateIp() = runBlocking {
        val publicEdgeServer = MockWebServer()
        val internalConfigServer = MockWebServer()
        publicEdgeServer.start()
        internalConfigServer.start()
        try {
            val initialUrl = publicEdgeServer.url("/start").toString()
            val internalTargetUrl = internalConfigServer.url("/api/config").toString()

            // Hop 1: redirects to hardcoded localhost:8765/api/config
            publicEdgeServer.enqueue(
                MockResponse()
                    .setResponseCode(302)
                    .addHeader("Location", "http://127.0.0.1:8765/api/config")
            )
            // Hop 2: redirects to live second local server representing watch config server
            publicEdgeServer.enqueue(
                MockResponse()
                    .setResponseCode(302)
                    .addHeader("Location", internalTargetUrl)
            )
            internalConfigServer.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"secret":"must-never-leak"}""")
            )

            // Permit only the initial MockWebServer URL; delegate all redirect hops to real SsrfGuard
            val tool = FetchWebpageTool(
                clientProvider = { OkHttpClient() },
                urlValidator = { url ->
                    if (url == initialUrl) {
                        Result.success(url.toHttpUrl())
                    } else {
                        SsrfGuard.validateUrl(url)
                    }
                }
            )

            val res1 = tool.execute(buildJsonObject { put("url", initialUrl) })
            assertTrue("Expected redirect to 127.0.0.1:8765 to fail", res1.isError)
            assertEquals(1, publicEdgeServer.requestCount)

            val res2 = tool.execute(buildJsonObject { put("url", initialUrl) })
            assertTrue("Expected redirect to live internal server to fail", res2.isError)
            assertEquals(2, publicEdgeServer.requestCount)
            assertEquals(0, internalConfigServer.requestCount)
        } finally {
            publicEdgeServer.shutdown()
            internalConfigServer.shutdown()
        }
    }

    @Test
    fun fetchWebpage_stripsHtmlAndCapsAt3000CharsAnd256KB() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val bodyParagraph = "Readable paragraph content with numbers 12345. ".repeat(120) // > 5000 chars
            val html = """
                <!DOCTYPE html>
                <html>
                <head>
                    <title>WristMind Test Article</title>
                    <style>.hidden { display: none; color: red; }</style>
                    <script>var secret = "alert('xss')"; console.log(secret);</script>
                </head>
                <body>
                    <nav><a href="/home">Home</a> | <a href="/about">About</a></nav>
                    <main>
                        <h1>Hello &amp; Welcome&nbsp;Watch!</h1>
                        <p>Price is &lt; ${'$'}100 &amp; &#39;verified&#39;.</p>
                        <p>$bodyParagraph</p>
                    </main>
                    <footer>Copyright 2026 WristMind Footer</footer>
                    <script>document.write("evil");</script>
                </body>
                </html>
            """.trimIndent()

            val targetUrl = server.url("/article").toString()
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "text/html; charset=utf-8")
                    .setBody(html)
            )

            // Second response exceeds 256 KB
            val hugeTailMarker = "SHOULD_NOT_BE_READ_BEYOND_256KB"
            val hugeBodyPadding = "A".repeat(270 * 1024)
            val hugeHtml = "<html><body><p>Start content</p><p>$hugeBodyPadding</p><p>$hugeTailMarker</p></body></html>"
            val hugeUrl = server.url("/huge").toString()
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "text/html; charset=utf-8")
                    .setBody(hugeHtml)
            )

            val tool = FetchWebpageTool(
                clientProvider = { OkHttpClient() },
                urlValidator = { url -> Result.success(url.toHttpUrl()) }
            )

            val result = tool.execute(buildJsonObject { put("url", targetUrl) })
            assertFalse("Expected successful HTML fetch, got error: ${result.output}", result.isError)
            assertTrue("Output length ${result.output.length} must be <= 3000", result.output.length <= 3000)
            assertTrue("Output should contain decoded text", result.output.contains("Hello & Welcome Watch!"))
            assertTrue("Output should contain decoded numeric entity", result.output.contains("< \$100 & 'verified'."))
            assertFalse("Script content must be stripped", result.output.contains("alert('xss')"))
            assertFalse("Script tag must be stripped", result.output.contains("document.write"))
            assertFalse("Style content must be stripped", result.output.contains("display: none"))
            assertFalse("Nav content must be stripped", result.output.contains("About"))
            assertFalse("Footer content must be stripped", result.output.contains("WristMind Footer"))

            val hugeResult = tool.execute(buildJsonObject { put("url", hugeUrl) })
            assertFalse("Expected huge HTML fetch to succeed with truncation", hugeResult.isError)
            assertTrue("Huge output length ${hugeResult.output.length} must be <= 3000", hugeResult.output.length <= 3000)
            assertTrue("Huge output should retain prefix", hugeResult.output.contains("Start content"))
            assertFalse("Bytes beyond 256KB must not be processed", hugeResult.output.contains(hugeTailMarker))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun webSearch_parsesBochaTavilyAndSearxngResponses() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val client = OkHttpClient()
            val endpoints = SearchEndpoints(
                bochaUrl = server.url("/bocha/v1/web-search").toString(),
                tavilyUrl = server.url("/tavily/search").toString(),
                serperUrl = server.url("/serper/search").toString(),
                braveUrl = server.url("/brave/search").toString(),
                so360Url = server.url("/so360/s").toString(),
                bingCnRssUrl = server.url("/bing/search").toString(),
                duckDuckGoLiteUrl = server.url("/ddg/lite/").toString(),
                wikipediaEnApiUrl = server.url("/wiki/en/api.php").toString(),
                wikipediaZhApiUrl = server.url("/wiki/zh/api.php").toString()
            )
            var currentConfig = SearchConfig(
                provider = SearchProviderType.BOCHA,
                apiKey = "bocha-test-key",
                searxngUrl = server.url("/searxng").toString()
            )

            val tool = WebSearchTool(
                clientProvider = { client },
                searchConfigProvider = { currentConfig },
                endpoints = endpoints
            )

            // 1. Bocha response with 3 results, capped to max_results = 2
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """
                        {
                          "code": 200,
                          "data": {
                            "webPages": {
                              "value": [
                                {"name": "Bocha One", "url": "https://bocha.example/1", "summary": "Summary 1", "snippet": "Snippet 1"},
                                {"name": "Bocha Two", "url": "https://bocha.example/2", "snippet": "Snippet 2"},
                                {"name": "Bocha Three", "url": "https://bocha.example/3", "summary": "Summary 3"}
                              ]
                            }
                          }
                        }
                        """.trimIndent()
                    )
            )
            val bochaResult = tool.execute(buildJsonObject {
                put("query", "wristmind watch")
                put("max_results", 2)
            })
            assertFalse("Bocha should succeed: ${bochaResult.output}", bochaResult.isError)
            val bochaReq = server.takeRequest()
            assertEquals("Bearer bocha-test-key", bochaReq.getHeader("Authorization"))
            val bochaJson = json.parseToJsonElement(bochaResult.output).jsonObject
            val bochaItems = bochaJson["results"]!!.jsonArray
            assertEquals(2, bochaItems.size)
            assertEquals("Bocha One", bochaItems[0].jsonObject["title"]!!.jsonPrimitive.content)
            assertEquals("https://bocha.example/1", bochaItems[0].jsonObject["url"]!!.jsonPrimitive.content)
            assertEquals("Summary 1", bochaItems[0].jsonObject["snippet"]!!.jsonPrimitive.content)
            assertEquals("Snippet 2", bochaItems[1].jsonObject["snippet"]!!.jsonPrimitive.content)

            // 2. Dynamic switch to Tavily without recreating WebSearchTool
            currentConfig = currentConfig.copy(
                provider = SearchProviderType.TAVILY,
                apiKey = "tvly-test-key"
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """
                        {
                          "query": "wear os kotlin",
                          "results": [
                            {"title": "Tavily One", "url": "https://tavily.example/1", "content": "Content 1"},
                            {"title": "Tavily Two", "url": "https://tavily.example/2", "content": "Content 2"},
                            {"title": "Tavily Three", "url": "https://tavily.example/3", "content": "Content 3"}
                          ]
                        }
                        """.trimIndent()
                    )
            )
            val tavilyResult = tool.execute(buildJsonObject {
                put("query", "wear os kotlin")
                put("max_results", 2)
            })
            assertFalse("Tavily should succeed: ${tavilyResult.output}", tavilyResult.isError)
            val tavilyReq = server.takeRequest()
            assertTrue(tavilyReq.body.readUtf8().contains("tvly-test-key"))
            val tavilyItems = json.parseToJsonElement(tavilyResult.output).jsonObject["results"]!!.jsonArray
            assertEquals(2, tavilyItems.size)
            assertEquals("Tavily One", tavilyItems[0].jsonObject["title"]!!.jsonPrimitive.content)
            assertEquals("Content 1", tavilyItems[0].jsonObject["snippet"]!!.jsonPrimitive.content)

            // 3. Dynamic switch to SearXNG
            currentConfig = currentConfig.copy(
                provider = SearchProviderType.SEARXNG,
                apiKey = ""
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """
                        {
                          "query": "searx test",
                          "results": [
                            {"title": "Searx 1", "url": "https://searx.example/1", "content": "Searx snippet 1"},
                            {"title": "Searx 2", "url": "https://searx.example/2", "content": "Searx snippet 2"}
                          ]
                        }
                        """.trimIndent()
                    )
            )
            val searxResult = tool.execute(buildJsonObject {
                put("query", "searx test")
                put("max_results", 1)
            })
            assertFalse("SearXNG should succeed: ${searxResult.output}", searxResult.isError)
            val searxReq = server.takeRequest()
            assertEquals("/searxng/search", searxReq.requestUrl?.encodedPath)
            assertEquals("json", searxReq.requestUrl?.queryParameter("format"))
            assertEquals("searx test", searxReq.requestUrl?.queryParameter("q"))
            val searxItems = json.parseToJsonElement(searxResult.output).jsonObject["results"]!!.jsonArray
            assertEquals(1, searxItems.size)
            assertEquals("Searx 1", searxItems[0].jsonObject["title"]!!.jsonPrimitive.content)
            assertEquals("Searx snippet 1", searxItems[0].jsonObject["snippet"]!!.jsonPrimitive.content)

            // 4. Serper
            currentConfig = currentConfig.copy(provider = SearchProviderType.SERPER, apiKey = "serper-key")
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"organic":[{"title":"Serper 1","link":"https://serper.example/1","snippet":"Price x < 100 and y > 50"}]}""")
            )
            val serperResult = tool.execute(buildJsonObject { put("query", "serper") })
            assertFalse(serperResult.isError)
            val serperReq = server.takeRequest()
            assertEquals("serper-key", serperReq.getHeader("X-API-KEY"))
            val serperItems = json.parseToJsonElement(serperResult.output).jsonObject["results"]!!.jsonArray
            assertEquals("Serper 1", serperItems[0].jsonObject["title"]!!.jsonPrimitive.content)
            assertEquals("https://serper.example/1", serperItems[0].jsonObject["url"]!!.jsonPrimitive.content)
            assertEquals("Price x < 100 and y > 50", serperItems[0].jsonObject["snippet"]!!.jsonPrimitive.content)

            // 5. Brave
            currentConfig = currentConfig.copy(provider = SearchProviderType.BRAVE, apiKey = "brave-key")
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"web":{"results":[{"title":"Brave 1","url":"https://brave.example/1","description":"Brave desc"}]}}""")
            )
            val braveResult = tool.execute(buildJsonObject { put("query", "brave") })
            assertFalse(braveResult.isError)
            val braveReq = server.takeRequest()
            assertEquals("brave-key", braveReq.getHeader("X-Subscription-Token"))
            val braveItems = json.parseToJsonElement(braveResult.output).jsonObject["results"]!!.jsonArray
            assertEquals("Brave desc", braveItems[0].jsonObject["snippet"]!!.jsonPrimitive.content)

            // 6. FREE_FALLBACK: 360 Search -> Bing CN RSS -> DDG Lite -> Wikipedia
            currentConfig = currentConfig.copy(provider = SearchProviderType.FREE_FALLBACK, apiKey = "")
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """
                        <html><body><ul>
                        <li class="res-list"><h3><a href="https://image.so.com/i?q=test">图片卡片</a></h3><p class="res-desc">应跳过垂直图片卡</p></li>
                        <li class="res-list"><h3 class="res-title"><a href="https://www.so.com/link?m=abc" data-mdurl="https://so360.example/article">360 <b>议论文</b>指南</a></h3><p class="res-desc">结构清晰，论点明确 &amp; 850 字。</p></li>
                        </ul></body></html>
                        """.trimIndent()
                    )
            )
            val so360Result = tool.execute(buildJsonObject { put("query", "议论文") })
            assertFalse("360 Search fallback should succeed: ${so360Result.output}", so360Result.isError)
            server.takeRequest()
            val so360Json = json.parseToJsonElement(so360Result.output).jsonObject
            assertEquals("SO360", so360Json["provider"]!!.jsonPrimitive.content)
            val so360Items = so360Json["results"]!!.jsonArray
            assertEquals(1, so360Items.size)
            assertEquals("360 议论文指南", so360Items[0].jsonObject["title"]!!.jsonPrimitive.content)
            assertEquals("https://so360.example/article", so360Items[0].jsonObject["url"]!!.jsonPrimitive.content)
            assertEquals("结构清晰，论点明确 & 850 字。", so360Items[0].jsonObject["snippet"]!!.jsonPrimitive.content)

            // 360 fails -> falls back to Bing CN RSS
            server.enqueue(MockResponse().setResponseCode(503))
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "application/rss+xml; charset=utf-8")
                    .setBody(
                        """
                        <?xml version="1.0" encoding="utf-8" ?>
                        <rss version="2.0"><channel>
                        <item>
                          <title><![CDATA[必应 <b>中文</b>作文]]></title>
                          <link>https://bingcn.example/essay?a=1&amp;b=2</link>
                          <description><![CDATA[论据充分，分段合理 &amp; 范文解析]]></description>
                        </item>
                        </channel></rss>
                        """.trimIndent()
                    )
            )
            val bingResult = tool.execute(buildJsonObject { put("query", "作文") })
            assertFalse("Bing CN RSS fallback should succeed: ${bingResult.output}", bingResult.isError)
            server.takeRequest() // 360
            server.takeRequest() // Bing CN RSS
            val bingJson = json.parseToJsonElement(bingResult.output).jsonObject
            assertEquals("BING_CN_RSS", bingJson["provider"]!!.jsonPrimitive.content)
            val bingItems = bingJson["results"]!!.jsonArray
            assertEquals(1, bingItems.size)
            assertEquals("必应 中文作文", bingItems[0].jsonObject["title"]!!.jsonPrimitive.content)
            assertEquals("https://bingcn.example/essay?a=1&b=2", bingItems[0].jsonObject["url"]!!.jsonPrimitive.content)
            assertEquals("论据充分，分段合理 & 范文解析", bingItems[0].jsonObject["snippet"]!!.jsonPrimitive.content)

            // 360 + Bing fail -> falls back to DDG Lite
            server.enqueue(MockResponse().setResponseCode(503))
            server.enqueue(MockResponse().setResponseCode(502))
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """
                        <html><body><table>
                        <tr><td><a rel="nofollow" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fddg.example%2Fpage" class='result-link'>DDG <b>Title</b></a></td></tr>
                        <tr><td class='result-snippet'>DDG snippet &amp; details</td></tr>
                        </table></body></html>
                        """.trimIndent()
                    )
            )
            val ddgResult = tool.execute(buildJsonObject { put("query", "ddg test") })
            assertFalse("DDG fallback should succeed: ${ddgResult.output}", ddgResult.isError)
            server.takeRequest() // 360
            server.takeRequest() // Bing
            server.takeRequest() // DDG
            val ddgItems = json.parseToJsonElement(ddgResult.output).jsonObject["results"]!!.jsonArray
            assertEquals(1, ddgItems.size)
            assertEquals("DDG Title", ddgItems[0].jsonObject["title"]!!.jsonPrimitive.content)
            assertEquals("https://ddg.example/page", ddgItems[0].jsonObject["url"]!!.jsonPrimitive.content)
            assertEquals("DDG snippet & details", ddgItems[0].jsonObject["snippet"]!!.jsonPrimitive.content)

            // 360 + Bing + DDG fail -> falls back to Wikipedia OpenSearch
            server.enqueue(MockResponse().setResponseCode(503))
            server.enqueue(MockResponse().setResponseCode(502))
            server.enqueue(MockResponse().setResponseCode(403))
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""["kotlin",["Kotlin (programming language)"],["Cross-platform programming language"],["https://en.wikipedia.org/wiki/Kotlin_(programming_language)"]]""")
            )
            val wikiResult = tool.execute(buildJsonObject { put("query", "kotlin") })
            assertFalse("Wikipedia fallback should succeed: ${wikiResult.output}", wikiResult.isError)
            server.takeRequest() // 360
            server.takeRequest() // Bing
            server.takeRequest() // DDG
            server.takeRequest() // Wikipedia
            val wikiItems = json.parseToJsonElement(wikiResult.output).jsonObject["results"]!!.jsonArray
            assertEquals(1, wikiItems.size)
            assertEquals("Kotlin (programming language)", wikiItems[0].jsonObject["title"]!!.jsonPrimitive.content)
            assertEquals("https://en.wikipedia.org/wiki/Kotlin_(programming_language)", wikiItems[0].jsonObject["url"]!!.jsonPrimitive.content)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun timeTool_returnsIso8601WithWeekdayAndZone() = runBlocking {
        val fixedClock = Clock.fixed(
            Instant.parse("2026-12-18T14:30:00Z"),
            ZoneId.of("Asia/Shanghai")
        )
        val tool = TimeTool(fixedClock)
        val result = tool.execute(JsonObject(emptyMap()))
        assertFalse(result.isError)

        val payload = json.parseToJsonElement(result.output).jsonObject
        val iso = payload["iso8601"]!!.jsonPrimitive.content
        val weekday = payload["weekday"]!!.jsonPrimitive.content
        val timezone = payload["timezone"]!!.jsonPrimitive.content

        val parsed = OffsetDateTime.parse(iso)
        assertEquals("2026-12-18T22:30+08:00", parsed.toString())
        assertEquals("Friday", weekday)
        assertEquals("Asia/Shanghai", timezone)
    }

    @Test
    fun toolRegistry_respectsToolToggles() = runBlocking {
        val client = OkHttpClient()
        val registry = ToolRegistry.createDefault(
            clientProvider = { client },
            searchConfigProvider = { SearchConfig() }
        )

        val allEnabled = registry.openAiToolsJson(ToolToggles())
        assertEquals(5, allEnabled.size)

        val withoutWebSearch = registry.openAiToolsJson(ToolToggles(webSearch = false))
        val enabledNames = withoutWebSearch.map {
            it.jsonObject["function"]!!.jsonObject["name"]!!.jsonPrimitive.content
        }
        assertEquals(listOf("calculate", "count_text", "fetch_webpage", "get_current_time"), enabledNames)
        assertFalse(enabledNames.contains("web_search"))

        val allDisabled = registry.openAiToolsJson(
            ToolToggles(
                webSearch = false,
                calculate = false,
                countText = false,
                fetchWebpage = false,
                getCurrentTime = false
            )
        )
        assertEquals(0, allDisabled.size)

        // Dispatch calculation, text count, and time through ToolRegistry
        val calcRes = registry.execute("calculate", """{"expression":"0.1 + 0.2"}""")
        assertFalse(calcRes.isError)
        assertEquals("0.3", calcRes.output)

        val countRes = registry.execute("count_text", """{"text":"一二三，四五！","mode":"chinese"}""")
        assertFalse(countRes.isError)
        val countJson = json.parseToJsonElement(countRes.output).jsonObject
        assertEquals(7, countJson["count"]!!.jsonPrimitive.content.toInt())

        val badJsonRes = registry.execute("calculate", """{not json""")
        assertTrue(badJsonRes.isError)

        val unknownRes = registry.execute("nonexistent_tool", "{}")
        assertTrue(unknownRes.isError)

        val timeRes = registry.execute("get_current_time", "")
        assertFalse(timeRes.isError)
        assertTrue(timeRes.output.contains("iso8601"))

        val calcErrorRes = registry.execute("calculate", """{"expression":"1 / 0"}""")
        assertTrue(calcErrorRes.isError)
    }

    @Test
    fun fetchWebpage_enforcesRedirectLimitAndRejectsBinaryContent() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val baseUrl = server.url("/hop").toString()
            repeat(6) { idx ->
                server.enqueue(
                    MockResponse()
                        .setResponseCode(302)
                        .addHeader("Location", "/hop-${idx + 1}")
                )
            }

            val tool = FetchWebpageTool(
                clientProvider = { OkHttpClient() },
                urlValidator = { url -> Result.success(url.toHttpUrl()) }
            )
            val tooManyRedirects = tool.execute(buildJsonObject { put("url", baseUrl) })
            assertTrue("Expected redirect limit > 5 to fail", tooManyRedirects.isError)
            assertEquals(6, server.requestCount)

            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "application/pdf")
                    .setBody("%PDF-1.7 binary")
            )
            val binaryResult = tool.execute(buildJsonObject { put("url", server.url("/doc.pdf").toString()) })
            assertTrue("Expected binary PDF response to fail", binaryResult.isError)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun webSearch_validatesConfigAndHandlesDualFallbackFailure() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val endpoints = SearchEndpoints(
                so360Url = server.url("/so360/s").toString(),
                bingCnRssUrl = server.url("/bing/search").toString(),
                duckDuckGoLiteUrl = server.url("/ddg/lite/").toString(),
                wikipediaEnApiUrl = server.url("/wiki/en/api.php").toString()
            )
            var config = SearchConfig(provider = SearchProviderType.TAVILY, apiKey = "")
            val tool = WebSearchTool(
                clientProvider = { OkHttpClient() },
                searchConfigProvider = { config },
                endpoints = endpoints
            )

            val missingKey = tool.execute(buildJsonObject { put("query", "watch") })
            assertTrue("Missing Tavily key should fail", missingKey.isError)

            config = SearchConfig(provider = SearchProviderType.SEARXNG, searxngUrl = "")
            val missingSearxngUrl = tool.execute(buildJsonObject { put("query", "watch") })
            assertTrue("Missing SearXNG URL should fail", missingSearxngUrl.isError)

            config = SearchConfig(provider = SearchProviderType.FREE_FALLBACK)
            server.enqueue(MockResponse().setResponseCode(503))
            server.enqueue(MockResponse().setResponseCode(502))
            server.enqueue(MockResponse().setResponseCode(503))
            server.enqueue(MockResponse().setResponseCode(500))
            val allFailed = tool.execute(buildJsonObject { put("query", "watch") })
            assertTrue("When all 4 fallback tiers fail, should return error", allFailed.isError)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun calculateTool_timesOutPromptlyOnSlowBlockingEvaluation() = runBlocking {
        val releaseLatch = CountDownLatch(1)
        val slowTool = CalculateTool(
            timeoutMs = 50L,
            evaluator = { _, _ ->
                // Uninterruptible wait loop ignoring Thread.interrupt() up to 2s or latch release
                val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(2_000L)
                while (releaseLatch.count > 0 && System.nanoTime() < deadline) {
                    try {
                        releaseLatch.await(20, TimeUnit.MILLISECONDS)
                    } catch (_: InterruptedException) {
                        // Intentionally ignore interrupt to simulate pure CPU loop without checkpoints
                    }
                }
                Result.success("42")
            }
        )

        val result: ToolExecutionResult
        val elapsedMs = measureTimeMillis {
            result = slowTool.execute(buildJsonObject { put("expression", "1 + 1") })
        }
        releaseLatch.countDown()

        assertTrue("Expected timeout error result", result.isError)
        assertTrue("Expected timeout message, got: ${result.output}", result.output.contains("timed out", ignoreCase = true))
        assertTrue("Expected prompt return (< 300ms) on 50ms timeout, took ${elapsedMs}ms", elapsedMs < 300L)

        // Normal evaluation continues working after a timeout
        val fastTool = CalculateTool(timeoutMs = 500L)
        val okResult = fastTool.execute(buildJsonObject { put("expression", "6 * 7") })
        assertFalse(okResult.isError)
        assertEquals("42", okResult.output)
    }

    @Test
    fun webSearch_capsOversizedResponsesAt512KB() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val endpoints = SearchEndpoints(
                so360Url = server.url("/so360/s").toString(),
                bingCnRssUrl = server.url("/bing/search").toString(),
                duckDuckGoLiteUrl = server.url("/ddg/lite/").toString(),
                wikipediaEnApiUrl = server.url("/wiki/en/api.php").toString()
            )
            var config = SearchConfig(
                provider = SearchProviderType.FREE_FALLBACK,
                searxngUrl = server.url("/searxng").toString()
            )
            val tool = WebSearchTool(
                clientProvider = { OkHttpClient() },
                searchConfigProvider = { config },
                endpoints = endpoints
            )

            // 1. Oversized 360 Search HTML (> 512 KB): keeps early hit, discards hits past 512 KB
            val padding = "x".repeat(520 * 1024)
            val hugeSo360Html = """
                <html><body><ul>
                <li class="res-list"><h3><a href="https://early.example/1">Early Hit</a></h3><p class="res-desc">Early snippet</p></li>
                <li class="res-list"><p>$padding</p></li>
                <li class="res-list"><h3><a href="https://late.example/2">LATE_RESULT_BEYOND_512KB</a></h3><p class="res-desc">Late snippet</p></li>
                </ul></body></html>
            """.trimIndent()
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "text/html; charset=utf-8")
                    .setBody(hugeSo360Html)
            )

            val so360Result = tool.execute(buildJsonObject {
                put("query", "oversized so360")
                put("max_results", 4)
            })
            assertFalse("Expected 360 capped read to succeed: ${so360Result.output}", so360Result.isError)
            assertTrue(so360Result.output.contains("Early Hit"))
            assertFalse("Results past 512 KB must not be read", so360Result.output.contains("LATE_RESULT_BEYOND_512KB"))

            // 2. Oversized SearXNG JSON (> 512 KB): bounded read truncates safely without OOM
            config = config.copy(provider = SearchProviderType.SEARXNG)
            val oversizedJson = """{"results":[{"title":"Huge","url":"https://huge.example","content":"$padding"}]}"""
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "application/json; charset=utf-8")
                    .setBody(oversizedJson)
            )

            val searxResult = tool.execute(buildJsonObject { put("query", "oversized json") })
            assertTrue("Truncated oversized JSON should fail gracefully", searxResult.isError)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun readBoundedBytes_stopsAtMaxBytesWithoutProbingBeyondCap() {
        val cap = FetchWebpageTool.MAX_BODY_BYTES.toLong()
        var totalBytesServed = 0L
        var probedPastCap = false

        val countingSource = object : Source {
            override fun read(sink: Buffer, byteCount: Long): Long {
                if (totalBytesServed >= cap) {
                    probedPastCap = true
                    throw AssertionError("readBoundedBytes probed past $cap bytes")
                }
                val chunk = minOf(byteCount, cap - totalBytesServed)
                sink.write(ByteArray(chunk.toInt()) { 'a'.code.toByte() })
                totalBytesServed += chunk
                return chunk
            }

            override fun timeout(): Timeout = Timeout.NONE
            override fun close() = Unit
        }

        val body = object : ResponseBody() {
            override fun contentType(): MediaType? = null
            override fun contentLength(): Long = -1L
            override fun source(): BufferedSource = countingSource.buffer()
        }

        val bytes = body.readBoundedBytes(cap)
        assertEquals(FetchWebpageTool.MAX_BODY_BYTES, bytes.size)
        assertFalse("Must not read beyond $cap bytes", probedPastCap)
    }

    @Test
    fun countTextTool_countsChineseEssayCharsParagraphsAndTargetStatus() = runBlocking {
        val tool = CountTextTool()
        val p1 = "知行合一，方能致远。"
        val p2 = "青年当以笃行回应时代。\n\n唯有实干，可破万难。"
        val draft = "$p1\n$p2"

        val underRes = tool.execute(buildJsonObject {
            put("text", draft)
            put("mode", "chinese")
            put("target", 850)
        })
        assertFalse(underRes.isError)
        val underJson = json.parseToJsonElement(underRes.output).jsonObject
        assertEquals("chinese", underJson["mode"]!!.jsonPrimitive.content)
        assertEquals(31, underJson["count"]!!.jsonPrimitive.content.toInt())
        assertEquals(31, underJson["non_whitespace_chars"]!!.jsonPrimitive.content.toInt())
        assertEquals(26, underJson["cjk_chars"]!!.jsonPrimitive.content.toInt())
        assertEquals(3, underJson["paragraphs"]!!.jsonPrimitive.content.toInt())
        assertEquals(listOf(10, 11, 10), underJson["paragraph_counts"]!!.jsonArray.map { it.jsonPrimitive.content.toInt() })
        assertEquals("under", underJson["status"]!!.jsonPrimitive.content)
        assertEquals(850, underJson["target"]!!.jsonPrimitive.content.toInt())
        assertEquals(30, underJson["tolerance"]!!.jsonPrimitive.content.toInt())

        val exactEssay = "论。".repeat(425) // 850 chars
        val onTargetRes = tool.execute(buildJsonObject {
            put("text", exactEssay)
            put("mode", "chinese")
            put("target", 850)
        })
        val onTargetJson = json.parseToJsonElement(onTargetRes.output).jsonObject
        assertEquals("on_target", onTargetJson["status"]!!.jsonPrimitive.content)
        assertEquals(0, onTargetJson["delta"]!!.jsonPrimitive.content.toInt())

        val longEssay = "文。".repeat(450) // 900 chars > 850 + 30
        val overRes = tool.execute(buildJsonObject {
            put("text", longEssay)
            put("mode", "chinese")
            put("target", 850)
        })
        val overJson = json.parseToJsonElement(overRes.output).jsonObject
        assertEquals("over", overJson["status"]!!.jsonPrimitive.content)
        assertEquals(50, overJson["delta"]!!.jsonPrimitive.content.toInt())
    }

    @Test
    fun countTextTool_countsEnglishEssayWordsWithContractionsAndAutoMode() = runBlocking {
        val tool = CountTextTool()
        val p1 = "We don't give up easily in a well-known crisis."
        val p2 = "In 2026, students should build clear structure across three paragraphs."
        val essay = "$p1\n\n$p2"

        val result = tool.execute(buildJsonObject {
            put("text", essay)
            put("target", "180")
        })
        assertFalse(result.isError)
        val obj = json.parseToJsonElement(result.output).jsonObject
        assertEquals("english", obj["mode"]!!.jsonPrimitive.content)
        assertEquals(19, obj["count"]!!.jsonPrimitive.content.toInt())
        assertEquals(19, obj["english_words"]!!.jsonPrimitive.content.toInt())
        assertEquals(2, obj["paragraphs"]!!.jsonPrimitive.content.toInt())
        assertEquals(listOf(9, 10), obj["paragraph_counts"]!!.jsonArray.map { it.jsonPrimitive.content.toInt() })
        assertEquals("under", obj["status"]!!.jsonPrimitive.content)
        assertEquals(15, obj["tolerance"]!!.jsonPrimitive.content.toInt())

        val blankRes = tool.execute(buildJsonObject { put("text", "   ") })
        assertTrue(blankRes.isError)
    }
}
