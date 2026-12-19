package com.wristmind.app.lan

import com.wristmind.app.data.config.AppConfig
import com.wristmind.app.data.config.ConfigRepository
import com.wristmind.app.data.config.ModelConfig
import com.wristmind.app.data.config.ProviderConfig
import com.wristmind.app.data.config.ProxyConfig
import com.wristmind.app.data.config.SearchConfig
import com.wristmind.app.data.config.SearchProviderType
import com.wristmind.app.data.config.SecretCipher
import com.wristmind.app.network.normalizeModelsUrl
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class LanConfigServerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .writeTimeout(5, TimeUnit.SECONDS)
        .build()

    private var activeServer: LanConfigServer? = null

    @After
    fun tearDown() {
        activeServer?.stop()
        activeServer = null
    }

    private class TestCipher : SecretCipher {
        override fun encrypt(plain: String): String =
            if (plain.isEmpty()) "" else "enc:" + Base64.getEncoder().encodeToString(plain.toByteArray(Charsets.UTF_8))

        override fun decrypt(encoded: String): String =
            if (!encoded.startsWith("enc:")) encoded else String(Base64.getDecoder().decode(encoded.removePrefix("enc:")), Charsets.UTF_8)
    }

    private fun createRepo(initialConfig: AppConfig = sampleConfig()): ConfigRepository {
        val file = File(tempFolder.root, "config-${System.nanoTime()}.json")
        return ConfigRepository(file, TestCipher()).apply {
            save(initialConfig)
        }
    }

    private fun sampleConfig(
        providerKey: String = "sk-real-provider-secret-9876",
        searchKey: String = "tvly-real-search-secret-5432",
        proxyPassword: String = "proxy-real-pass-1234"
    ): AppConfig {
        val model = ModelConfig(
            id = "m1",
            displayName = "GPT-4o Mini",
            modelId = "gpt-4o-mini",
            supportsTools = true,
            temperature = 0.7f,
            maxTokens = 2048
        )
        val provider = ProviderConfig(
            id = "p1",
            name = "OpenAI",
            baseUrl = "https://api.openai.com/v1",
            apiKey = providerKey,
            models = listOf(model)
        )
        return AppConfig.default().copy(
            providers = listOf(provider),
            activeProviderId = "p1",
            activeModelId = "m1",
            searchConfig = SearchConfig(
                provider = SearchProviderType.TAVILY,
                apiKey = searchKey,
                searxngUrl = ""
            ),
            proxyConfig = ProxyConfig(
                enabled = false,
                host = "127.0.0.1",
                port = 7890,
                username = "watch",
                password = proxyPassword
            )
        )
    }

    private fun startServer(
        repo: ConfigRepository,
        idleTimeoutMs: Long = 10 * 60_000L,
        onConfigSynced: () -> Unit = {},
        modelTester: suspend (ProviderConfig, ModelConfig, ProxyConfig) -> TestModelResult = { _, _, _ ->
            TestModelResult(ok = true, latencyMs = 42L, message = "OK")
        }
    ): Pair<LanConfigServer, LanServerSession> {
        val server = LanConfigServer(
            configRepository = repo,
            modelTester = modelTester,
            idleTimeoutMs = idleTimeoutMs,
            onConfigSynced = onConfigSynced
        )
        activeServer = server
        val session = server.start(
            bindAddress = "127.0.0.1",
            preferredPort = 0,
            displayIp = "127.0.0.1"
        )
        return server to session
    }

    @Test
    fun rejectsUnauthorizedApiRequestsWith401() {
        val repo = createRepo()
        val (_, session) = startServer(repo)

        val request = Request.Builder()
            .url("${session.plainUrl}/api/config")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            assertEquals(401, response.code)
        }

        val wrongTokenReq = Request.Builder()
            .url("${session.plainUrl}/api/config")
            .header("X-Auth-Token", "wrong0")
            .get()
            .build()
        client.newCall(wrongTokenReq).execute().use { response ->
            assertEquals(401, response.code)
        }
    }

    @Test
    fun authenticatesViaPinAndServesMaskedConfig() {
        val repo = createRepo(
            sampleConfig(
                providerKey = "sk-1234567890abcdef",
                searchKey = "tvly-secret-9999",
                proxyPassword = "proxy-password-8888"
            )
        )
        val (_, session) = startServer(repo)
        assertEquals(4, session.pin.length)
        assertTrue(session.pin.all { it.isDigit() })

        // Wrong PIN rejected
        val badAuthReq = Request.Builder()
            .url("${session.plainUrl}/api/auth")
            .post("""{"pin":"0000"}""".let {
                if (session.pin == "0000") """{"pin":"9999"}""" else it
            }.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        client.newCall(badAuthReq).execute().use { response ->
            assertEquals(401, response.code)
        }

        // Valid PIN returns token
        val authReq = Request.Builder()
            .url("${session.plainUrl}/api/auth")
            .post("""{"pin":"${session.pin}"}""".toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val token = client.newCall(authReq).execute().use { response ->
            assertEquals(200, response.code)
            val body = response.body!!.string()
            val obj = json.parseToJsonElement(body).jsonObject
            assertTrue(obj["ok"]!!.jsonPrimitive.boolean)
            val t = obj["token"]!!.jsonPrimitive.content
            assertEquals(6, t.length)
            t
        }

        // GET /api/config with X-Auth-Token returns 200 with masked keys
        val configReq = Request.Builder()
            .url("${session.plainUrl}/api/config")
            .header("X-Auth-Token", token)
            .get()
            .build()
        client.newCall(configReq).execute().use { response ->
            assertEquals(200, response.code)
            val body = response.body!!.string()
            assertFalse(body.contains("sk-1234567890abcdef"))
            assertFalse(body.contains("tvly-secret-9999"))
            assertFalse(body.contains("proxy-password-8888"))

            val decoded = json.decodeFromString(AppConfig.serializer(), body)
            assertEquals("sk-****cdef", decoded.providers.single().apiKey)
            assertEquals("tvl****9999", decoded.searchConfig.apiKey)
            assertEquals("pro****8888", decoded.proxyConfig.password)
        }
    }

    @Test
    fun postConfigPreservesExistingSecretWhenMasked() {
        val repo = createRepo(
            sampleConfig(
                providerKey = "sk-real-secret-keep-me",
                searchKey = "tvly-real-search-keep-me",
                proxyPassword = "proxy-real-pass-keep-me"
            )
        )
        val syncCount = AtomicInteger(0)
        val (_, session) = startServer(repo, onConfigSynced = { syncCount.incrementAndGet() })
        val token = extractTokenFromUrl(session.urlWithToken)

        val masked = repo.toMaskedView()
        val updated = masked.copy(globalSystemPrompt = "只返回最关键的 3 条要点。")
        val payload = json.encodeToString(AppConfig.serializer(), updated)

        val postReq = Request.Builder()
            .url("${session.plainUrl}/api/config")
            .header("X-Auth-Token", token)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        client.newCall(postReq).execute().use { response ->
            assertEquals(200, response.code)
            val respBody = response.body!!.string()
            assertFalse("Response must stay masked", respBody.contains("sk-real-secret-keep-me"))
            val respConfig = json.decodeFromString(AppConfig.serializer(), respBody)
            assertEquals("只返回最关键的 3 条要点。", respConfig.globalSystemPrompt)
            assertTrue(respConfig.providers.single().apiKey.contains("****"))
        }

        val stored = repo.load()
        assertEquals("只返回最关键的 3 条要点。", stored.globalSystemPrompt)
        assertEquals("sk-real-secret-keep-me", stored.providers.single().apiKey)
        assertEquals("tvly-real-search-keep-me", stored.searchConfig.apiKey)
        assertEquals("proxy-real-pass-keep-me", stored.proxyConfig.password)
        assertEquals(1, syncCount.get())
    }

    @Test
    fun exportEndpointRedactsByDefaultAndAllowsPlaintextOptIn() {
        val repo = createRepo(
            sampleConfig(
                providerKey = "sk-export-plain-1111",
                searchKey = "tvly-export-plain-2222",
                proxyPassword = "proxy-export-plain-3333"
            )
        )
        val (_, session) = startServer(repo)
        val token = extractTokenFromUrl(session.urlWithToken)

        // Default export redacts all secrets
        val redactedReq = Request.Builder()
            .url("${session.plainUrl}/api/export")
            .header("X-Auth-Token", token)
            .get()
            .build()
        client.newCall(redactedReq).execute().use { response ->
            assertEquals(200, response.code)
            val body = response.body!!.string()
            assertFalse(body.contains("sk-export-plain-1111"))
            assertFalse(body.contains("tvly-export-plain-2222"))
            assertFalse(body.contains("proxy-export-plain-3333"))
            val parsed = json.decodeFromString(AppConfig.serializer(), body)
            assertEquals("", parsed.providers.single().apiKey)
            assertEquals("", parsed.searchConfig.apiKey)
            assertEquals("", parsed.proxyConfig.password)
        }

        // Plaintext opt-in export includes all secrets
        val plaintextReq = Request.Builder()
            .url("${session.plainUrl}/api/export?includeSecrets=true")
            .header("X-Auth-Token", token)
            .get()
            .build()
        client.newCall(plaintextReq).execute().use { response ->
            assertEquals(200, response.code)
            val body = response.body!!.string()
            assertTrue(body.contains("sk-export-plain-1111"))
            assertTrue(body.contains("tvly-export-plain-2222"))
            assertTrue(body.contains("proxy-export-plain-3333"))
            val parsed = json.decodeFromString(AppConfig.serializer(), body)
            assertEquals("sk-export-plain-1111", parsed.providers.single().apiKey)
        }
    }

    @Test
    fun testModelEndpointResolvesRealProviderSecret() {
        val repo = createRepo(
            sampleConfig(
                providerKey = "sk-unmasked-live-secret-5555",
                proxyPassword = "proxy-live-secret-6666"
            )
        )
        val capturedProvider = AtomicReference<ProviderConfig>()
        val capturedModel = AtomicReference<ModelConfig>()
        val capturedProxy = AtomicReference<ProxyConfig>()

        val (_, session) = startServer(repo) { provider, model, proxy ->
            capturedProvider.set(provider)
            capturedModel.set(model)
            capturedProxy.set(proxy)
            TestModelResult(ok = true, latencyMs = 123L, message = "连接成功 (200)")
        }
        val token = extractTokenFromUrl(session.urlWithToken)

        // Browser submits providerId + modelId with masked provider apiKey & masked proxy password
        val maskedProviderJson = json.encodeToString(
            ProviderConfig.serializer(),
            repo.toMaskedView().providers.single().copy(baseUrl = "https://custom.example.com/v1")
        )
        val maskedProxyJson = json.encodeToString(
            ProxyConfig.serializer(),
            repo.toMaskedView().proxyConfig
        )
        val reqBody = """
            {
              "providerId": "p1",
              "modelId": "m1",
              "provider": $maskedProviderJson,
              "proxyConfig": $maskedProxyJson
            }
        """.trimIndent()

        val request = Request.Builder()
            .url("${session.plainUrl}/api/test-model")
            .header("X-Auth-Token", token)
            .post(reqBody.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        client.newCall(request).execute().use { response ->
            assertEquals(200, response.code)
            val body = response.body!!.string()
            val obj = json.parseToJsonElement(body).jsonObject
            assertTrue(obj["ok"]!!.jsonPrimitive.boolean)
            assertEquals(123L, obj["latencyMs"]!!.jsonPrimitive.long)
            assertEquals("连接成功 (200)", obj["message"]!!.jsonPrimitive.content)
        }

        assertEquals("sk-unmasked-live-secret-5555", capturedProvider.get()?.apiKey)
        assertEquals("https://custom.example.com/v1", capturedProvider.get()?.baseUrl)
        assertEquals("gpt-4o-mini", capturedModel.get()?.modelId)
        assertEquals("proxy-live-secret-6666", capturedProxy.get()?.password)
    }

    @Test
    fun qrCodeMatrixEncodesUrl() {
        val matrix = QrCodeMatrix.encode("http://192.168.1.5:8765/?token=abc123")
        assertTrue("Expected QR matrix size >= 21, got ${matrix.size}", matrix.size >= 21)
        assertEquals(matrix.size * matrix.size, matrix.bits.size)
        assertTrue("QR matrix should contain dark modules", matrix.bits.any { it })
        assertTrue("QR matrix should contain light modules", matrix.bits.any { !it })
    }

    @Test
    fun servesZeroCdnHtmlAndSetsSessionCookieOnTokenUrl() {
        val repo = createRepo()
        val (_, session) = startServer(repo)

        val conn = (URL(session.urlWithToken).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = false
        }
        try {
            assertEquals(200, conn.responseCode)
            val contentType = conn.getHeaderField("Content-Type") ?: ""
            assertTrue(contentType.contains("text/html"))

            val setCookie = conn.getHeaderField("Set-Cookie") ?: ""
            val token = extractTokenFromUrl(session.urlWithToken)
            assertTrue("Expected wm_token cookie to be set, got: $setCookie", setCookie.contains("wm_token=$token"))
            assertTrue(setCookie.contains("HttpOnly"))
            assertTrue(setCookie.contains("SameSite=Strict"))

            val html = conn.inputStream.bufferedReader(Charsets.UTF_8).readText()
            assertFalse("HTML must not contain external script src", Regex("""<script[^>]+src\s*=""", RegexOption.IGNORE_CASE).containsMatchIn(html))
            assertFalse("HTML must not contain external stylesheet link", Regex("""<link[^>]+href\s*=\s*["']https?://""", RegexOption.IGNORE_CASE).containsMatchIn(html))
            assertTrue(html.contains("包含明文 API Key（用于双表迁移）"))
            assertTrue(html.contains("测试连接"))

            // Subsequent /api/config call using Cookie only should succeed
            val apiReq = Request.Builder()
                .url("${session.plainUrl}/api/config")
                .header("Cookie", "wm_token=$token")
                .get()
                .build()
            client.newCall(apiReq).execute().use { apiResp ->
                assertEquals(200, apiResp.code)
            }
        } finally {
            conn.disconnect()
        }
    }

    @Test
    fun rejectsOversizedRequestBodyWith413() {
        val repo = createRepo()
        val (_, session) = startServer(repo)
        val token = extractTokenFromUrl(session.urlWithToken)

        val oversized = ByteArray(1024 * 1024 + 64) { 'a'.code.toByte() }
        val req = Request.Builder()
            .url("${session.plainUrl}/api/config")
            .header("X-Auth-Token", token)
            .post(oversized.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        client.newCall(req).execute().use { response ->
            assertEquals(413, response.code)
        }
    }

    @Test
    fun importEndpointAppliesValidJsonAndRejectsMalformedJson() {
        val repo = createRepo(sampleConfig(providerKey = "sk-before-import"))
        val syncCount = AtomicInteger(0)
        val (_, session) = startServer(repo, onConfigSynced = { syncCount.incrementAndGet() })
        val token = extractTokenFromUrl(session.urlWithToken)

        val badReq = Request.Builder()
            .url("${session.plainUrl}/api/import")
            .header("X-Auth-Token", token)
            .post("{ bad json".toRequestBody(JSON_MEDIA_TYPE))
            .build()
        client.newCall(badReq).execute().use { response ->
            assertEquals(400, response.code)
        }
        assertEquals("sk-before-import", repo.load().providers.single().apiKey)

        val importedConfig = sampleConfig(providerKey = "sk-after-import")
            .copy(globalSystemPrompt = "Imported system prompt")
        val goodReq = Request.Builder()
            .url("${session.plainUrl}/api/import")
            .header("X-Auth-Token", token)
            .post(json.encodeToString(AppConfig.serializer(), importedConfig).toRequestBody(JSON_MEDIA_TYPE))
            .build()
        client.newCall(goodReq).execute().use { response ->
            assertEquals(200, response.code)
        }
        assertEquals("sk-after-import", repo.load().providers.single().apiKey)
        assertEquals("Imported system prompt", repo.load().globalSystemPrompt)
        assertEquals(1, syncCount.get())
    }

    @Test
    fun openAiModelTesterSendsNonStreamingPingAndParsesResponse() = runBlocking {
        val mockServer = MockWebServer()
        mockServer.start()
        try {
            mockServer.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "application/json")
                    .setBody("""{"id":"chatcmpl-1","choices":[{"message":{"role":"assistant","content":"Hi"}}]}""")
            )
            val provider = ProviderConfig(
                id = "p1",
                name = "Mock",
                baseUrl = mockServer.url("/v1").toString(),
                apiKey = "sk-ping-secret",
                models = emptyList()
            )
            val model = ModelConfig(
                id = "m1",
                displayName = "Test",
                modelId = "gpt-test",
                maxTokens = 4096
            )

            val result = OpenAiModelTester.test(provider, model, ProxyConfig())
            assertTrue(result.ok)
            assertTrue(result.latencyMs >= 0L)

            val recorded = mockServer.takeRequest(2, TimeUnit.SECONDS)
            assertNotNull(recorded)
            assertEquals("Bearer sk-ping-secret", recorded!!.getHeader("Authorization"))
            assertEquals("/v1/chat/completions", recorded.path)
            val reqJson = json.parseToJsonElement(recorded.body.readUtf8()).jsonObject
            assertEquals("gpt-test", reqJson["model"]!!.jsonPrimitive.content)
            assertFalse(reqJson["stream"]!!.jsonPrimitive.boolean)
            assertEquals(5, reqJson["max_tokens"]!!.jsonPrimitive.int)
            assertTrue(reqJson["messages"]!!.jsonArray.isNotEmpty())
        } finally {
            mockServer.shutdown()
        }
    }

    @Test
    fun normalizeModelsUrl_handlesCommonOpenAiBaseUrlVariants() {
        assertEquals("https://api.openai.com/v1/models", normalizeModelsUrl("https://api.openai.com"))
        assertEquals("https://api.openai.com/v1/models", normalizeModelsUrl("https://api.openai.com/v1"))
        assertEquals("https://api.openai.com/v1/models", normalizeModelsUrl("https://api.openai.com/v1/"))
        assertEquals("https://api.openai.com/v1/models", normalizeModelsUrl("https://api.openai.com/v1/models"))
        assertEquals("https://api.openai.com/v1/models", normalizeModelsUrl("https://api.openai.com/v1/chat/completions"))
        assertEquals("http://localhost:11434/v1/models", normalizeModelsUrl("localhost:11434"))
        assertEquals("", normalizeModelsUrl("   "))
    }

    @Test
    fun openAiModelFetcher_parsesStandardAndAlternateModelListsAndErrors() = runBlocking {
        val mockServer = MockWebServer()
        mockServer.start()
        try {
            val provider = ProviderConfig(
                id = "p1",
                name = "Mock",
                baseUrl = mockServer.url("/v1").toString(),
                apiKey = "sk-fetch-secret",
                models = emptyList()
            )

            // 1. Standard OpenAI {"data": [{"id": ...}]} with duplicates & unsorted entries
            mockServer.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "application/json")
                    .setBody("""{"object":"list","data":[{"id":"qwen-plus"},{"id":"deepseek-r1"},{"id":"qwen-plus"}]}""")
            )
            val standardRes = OpenAiModelFetcher.fetch(provider, ProxyConfig())
            assertTrue(standardRes.ok)
            assertEquals(listOf("deepseek-r1", "qwen-plus"), standardRes.models)
            val req1 = mockServer.takeRequest(2, TimeUnit.SECONDS)
            assertNotNull(req1)
            assertEquals("GET", req1!!.method)
            assertEquals("/v1/models", req1.path)
            assertEquals("Bearer sk-fetch-secret", req1.getHeader("Authorization"))

            // 2. Alternate {"models": [{"name": ...}, "bare-model"]}
            mockServer.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "application/json")
                    .setBody("""{"models":[{"name":"glm-4-flash"},"custom-model"]}""")
            )
            val altRes = OpenAiModelFetcher.fetch(provider, ProxyConfig())
            assertTrue(altRes.ok)
            assertEquals(listOf("custom-model", "glm-4-flash"), altRes.models)
            mockServer.takeRequest(2, TimeUnit.SECONDS)

            // 3. HTTP 401 error
            mockServer.enqueue(
                MockResponse()
                    .setResponseCode(401)
                    .addHeader("Content-Type", "application/json")
                    .setBody("""{"error":{"message":"Invalid API key"}}""")
            )
            val errRes = OpenAiModelFetcher.fetch(provider, ProxyConfig())
            assertFalse(errRes.ok)
            assertTrue(errRes.message.contains("Invalid API key"))
        } finally {
            mockServer.shutdown()
        }
    }

    @Test
    fun fetchModelsEndpoint_requiresAuthResolvesMaskedKeyAndReturnsModels() {
        val repo = createRepo()
        val storedProvider = ProviderConfig(
            id = "p1",
            name = "DeepSeek",
            baseUrl = "https://api.deepseek.com/v1",
            apiKey = "sk-real-secret-key-9999",
            models = emptyList()
        )
        repo.save(AppConfig.default().copy(providers = listOf(storedProvider)))

        var capturedApiKey = ""
        val server = LanConfigServer(
            configRepository = repo,
            modelFetcher = { provider, _ ->
                capturedApiKey = provider.apiKey
                FetchModelsResult(ok = true, models = listOf("deepseek-chat", "deepseek-reasoner"), latencyMs = 42L, message = "已获取 2 个模型")
            }
        )
        activeServer = server
        val session = server.start(bindAddress = "127.0.0.1", preferredPort = 0, displayIp = "127.0.0.1")
        val jsonMedia = "application/json; charset=utf-8".toMediaType()
        val reqBody = """{"providerId":"p1","apiKey":"sk-****9999","baseUrl":"https://api.deepseek.com/v1"}""".toRequestBody(jsonMedia)

        // Unauthorized without token
        val unauthReq = Request.Builder().url("${session.plainUrl}/api/fetch-models").post(reqBody).build()
        client.newCall(unauthReq).execute().use { resp ->
            assertEquals(401, resp.code)
        }

        // Authorized with PIN -> token
        val token = session.urlWithToken.substringAfter("token=")
        val authReq = Request.Builder()
            .url("${session.plainUrl}/api/fetch-models")
            .header("X-Auth-Token", token)
            .post(reqBody)
            .build()
        client.newCall(authReq).execute().use { resp ->
            assertEquals(200, resp.code)
            val body = json.parseToJsonElement(resp.body!!.string()).jsonObject
            assertTrue(body["ok"]!!.jsonPrimitive.boolean)
            assertEquals(
                listOf("deepseek-chat", "deepseek-reasoner"),
                body["models"]!!.jsonArray.map { it.jsonPrimitive.content }
            )
        }
        assertEquals("sk-real-secret-key-9999", capturedApiKey)
    }

    @Test
    fun idleTimeoutClosesServerAutomatically() {
        val repo = createRepo()
        val stoppedCount = java.util.concurrent.atomic.AtomicInteger(0)
        val server = LanConfigServer(
            configRepository = repo,
            idleTimeoutMs = 150L,
            onStopped = { stoppedCount.incrementAndGet() }
        )
        activeServer = server
        server.start(bindAddress = "127.0.0.1", preferredPort = 0, displayIp = "127.0.0.1")
        assertTrue(server.isRunning())
        val deadline = System.currentTimeMillis() + 3_000L
        while ((server.isRunning() || stoppedCount.get() == 0) && System.currentTimeMillis() < deadline) {
            Thread.sleep(30L)
        }
        assertFalse("Server should auto-shutdown after idle timeout", server.isRunning())
        assertEquals(1, stoppedCount.get())
    }

    @Test
    fun preferredPortBusyFallsBackToEphemeralPort() {
        val repo = createRepo()
        val occupier = java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))
        try {
            val busyPort = occupier.localPort
            val server = LanConfigServer(configRepository = repo)
            activeServer = server
            val session = server.start(
                bindAddress = "127.0.0.1",
                preferredPort = busyPort,
                displayIp = "127.0.0.1"
            )
            assertTrue(session.port > 0)
            assertTrue("Expected fallback port != $busyPort", session.port != busyPort)
        } finally {
            occupier.close()
        }
    }

    @Test
    fun authenticatesViaBearerHeaderAndQueryToken() {
        val repo = createRepo()
        val (_, session) = startServer(repo)
        val token = extractTokenFromUrl(session.urlWithToken)

        val bearerReq = Request.Builder()
            .url("${session.plainUrl}/api/config")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        client.newCall(bearerReq).execute().use { resp ->
            assertEquals(200, resp.code)
        }

        val queryReq = Request.Builder()
            .url("${session.plainUrl}/api/config?token=$token")
            .get()
            .build()
        client.newCall(queryReq).execute().use { resp ->
            assertEquals(200, resp.code)
        }
    }

    @Test
    fun testModelEndpointSupportsMinimalProviderAndModelIds() {
        val repo = createRepo(sampleConfig(providerKey = "sk-minimal-lookup-key"))
        val capturedKey = AtomicReference<String>()
        val (_, session) = startServer(repo) { provider, _, _ ->
            capturedKey.set(provider.apiKey)
            TestModelResult(ok = true, latencyMs = 15L, message = "连接成功 (200)")
        }
        val token = extractTokenFromUrl(session.urlWithToken)

        val req = Request.Builder()
            .url("${session.plainUrl}/api/test-model")
            .header("X-Auth-Token", token)
            .post("""{"providerId":"p1","modelId":"m1"}""".toRequestBody(JSON_MEDIA_TYPE))
            .build()

        client.newCall(req).execute().use { resp ->
            assertEquals(200, resp.code)
            val obj = json.parseToJsonElement(resp.body!!.string()).jsonObject
            assertTrue(obj["ok"]!!.jsonPrimitive.boolean)
        }
        assertEquals("sk-minimal-lookup-key", capturedKey.get())
    }

    @Test
    fun rejectsChunkedIntOverflowOnUnauthenticatedAuthEndpointWith413() {
        val repo = createRepo()
        val (_, session) = startServer(repo)

        java.net.Socket("127.0.0.1", session.port).use { socket ->
            socket.soTimeout = 3_000
            val out = socket.getOutputStream()
            val rawRequest = buildString {
                append("POST /api/auth HTTP/1.1\r\n")
                append("Host: 127.0.0.1:").append(session.port).append("\r\n")
                append("Content-Type: application/json\r\n")
                append("Transfer-Encoding: chunked\r\n")
                append("\r\n")
                append("1\r\n")
                append("{\r\n")
                append("7fffffff\r\n")
            }
            out.write(rawRequest.toByteArray(Charsets.ISO_8859_1))
            out.flush()

            val responseText = socket.getInputStream().bufferedReader(Charsets.UTF_8).readText()
            val statusLine = responseText.lineSequence().firstOrNull().orEmpty()
            assertTrue("Expected HTTP 413 response, got: $statusLine", statusLine.startsWith("HTTP/1.1 413"))
        }
    }

    @Test
    fun openAiModelTesterReturnsFailureForMalformedBaseUrl() = runBlocking {
        val model = ModelConfig(
            id = "m1",
            displayName = "Test",
            modelId = "gpt-test"
        )
        val malformedUrls = listOf(
            "https://",
            "ftp://example.com/v1",
            "http://[::1",
            "http://example.com:99999",
            "bad host name/v1"
        )
        for (badUrl in malformedUrls) {
            val provider = ProviderConfig(
                id = "p1",
                name = "Bad",
                baseUrl = badUrl,
                apiKey = "sk-test",
                models = listOf(model)
            )
            val result = OpenAiModelTester.test(provider, model, ProxyConfig())
            assertFalse("Expected failure for malformed URL '$badUrl'", result.ok)
            assertEquals(0L, result.latencyMs)
            assertTrue(result.message.isNotBlank())
        }

        // Verify /api/test-model using real OpenAiModelTester returns 200 with structured failure JSON (not HTTP 500)
        val repo = createRepo()
        val server = LanConfigServer(configRepository = repo)
        activeServer = server
        val session = server.start(bindAddress = "127.0.0.1", preferredPort = 0, displayIp = "127.0.0.1")
        val token = extractTokenFromUrl(session.urlWithToken)

        val req = Request.Builder()
            .url("${session.plainUrl}/api/test-model")
            .header("X-Auth-Token", token)
            .post(
                """{"providerId":"p1","modelId":"m1","baseUrl":"ftp://example.com/v1"}"""
                    .toRequestBody(JSON_MEDIA_TYPE)
            )
            .build()
        client.newCall(req).execute().use { resp ->
            assertEquals(200, resp.code)
            val obj = json.parseToJsonElement(resp.body!!.string()).jsonObject
            assertFalse(obj["ok"]!!.jsonPrimitive.boolean)
            assertTrue(obj["message"]!!.jsonPrimitive.content.isNotBlank())
        }
    }

    private fun extractTokenFromUrl(urlWithToken: String): String =
        urlWithToken.substringAfter("token=").substringBefore("&")

    private companion object {
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
