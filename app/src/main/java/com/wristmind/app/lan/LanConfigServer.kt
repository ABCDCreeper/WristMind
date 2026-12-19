package com.wristmind.app.lan

import com.wristmind.app.data.chat.ChatWireMessage
import com.wristmind.app.data.config.AppConfig
import com.wristmind.app.data.config.ConfigRepository
import com.wristmind.app.data.config.ModelConfig
import com.wristmind.app.data.config.ProviderConfig
import com.wristmind.app.data.config.ProxyConfig
import com.wristmind.app.data.config.ResolvedModel
import com.wristmind.app.network.OkHttpFactory
import com.wristmind.app.network.OpenAiProtocol
import com.wristmind.app.network.normalizeChatCompletionsUrl
import com.wristmind.app.network.normalizeModelsUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Buffer
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ExecutorService
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

@Serializable
data class TestModelResult(
    val ok: Boolean,
    val latencyMs: Long,
    val message: String
)

@Serializable
data class FetchModelsResult(
    val ok: Boolean,
    val models: List<String> = emptyList(),
    val latencyMs: Long = 0L,
    val message: String = ""
)

data class LanServerSession(
    val hostIp: String,
    val port: Int,
    val urlWithToken: String,
    val plainUrl: String,
    val pin: String
)

@Serializable
private data class AuthRequest(
    val pin: String = ""
)

@Serializable
private data class AuthResponse(
    val ok: Boolean,
    val token: String? = null,
    val message: String? = null
)

@Serializable
private data class ErrorResponse(
    val ok: Boolean = false,
    val error: String,
    val message: String = error
)

@Serializable
private data class TestModelRequest(
    val providerId: String? = null,
    val modelId: String? = null,
    val provider: ProviderConfig? = null,
    val model: ModelConfig? = null,
    val baseUrl: String? = null,
    val apiKey: String? = null,
    val modelName: String? = null,
    val proxyConfig: ProxyConfig? = null
)

@Serializable
private data class FetchModelsRequest(
    val providerId: String? = null,
    val provider: ProviderConfig? = null,
    val baseUrl: String? = null,
    val apiKey: String? = null,
    val proxyConfig: ProxyConfig? = null
)

object OpenAiModelFetcher {
    private const val MAX_RESPONSE_BYTES = 1_048_576L

    suspend fun fetch(
        provider: ProviderConfig,
        proxyConfig: ProxyConfig = ProxyConfig()
    ): FetchModelsResult = withContext(Dispatchers.IO) {
        val endpointUrl = normalizeModelsUrl(provider.baseUrl)
        if (endpointUrl.isEmpty()) {
            return@withContext FetchModelsResult(
                ok = false,
                message = "Base URL 不能为空"
            )
        }
        val hasHttpScheme = endpointUrl.startsWith("http://", ignoreCase = true) ||
            endpointUrl.startsWith("https://", ignoreCase = true)
        val parsedHttpUrl = endpointUrl
            .takeIf { hasHttpScheme && it.none(Char::isWhitespace) }
            ?.toHttpUrlOrNull()
            ?: return@withContext FetchModelsResult(
                ok = false,
                message = "API Base URL 格式无效"
            )

        val client = try {
            OkHttpFactory.pingClientFor(proxyConfig = proxyConfig)
        } catch (e: IllegalArgumentException) {
            return@withContext FetchModelsResult(
                ok = false,
                message = e.message ?: "HTTP 代理配置无效"
            )
        }

        val startNs = System.nanoTime()
        var activeCall: okhttp3.Call? = null
        var cancelHandle: kotlinx.coroutines.DisposableHandle? = null

        try {
            val requestBuilder = Request.Builder()
                .url(parsedHttpUrl)
                .header("Accept", "application/json")
                .get()

            val trimmedKey = provider.apiKey.trim()
            if (trimmedKey.isNotEmpty()) {
                requestBuilder.header("Authorization", "Bearer $trimmedKey")
            }

            val call = client.newCall(requestBuilder.build())
            activeCall = call
            cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { call.cancel() }

            call.execute().use { response ->
                val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs).coerceAtLeast(0L)
                val bodyText = response.body?.let { body ->
                    val source = body.source()
                    val buffer = Buffer()
                    var total = 0L
                    while (total < MAX_RESPONSE_BYTES) {
                        val read = source.read(buffer, minOf(8_192L, MAX_RESPONSE_BYTES - total))
                        if (read == -1L) break
                        total += read
                    }
                    buffer.readUtf8()
                }.orEmpty()

                if (!response.isSuccessful) {
                    return@withContext FetchModelsResult(
                        ok = false,
                        latencyMs = elapsedMs,
                        message = OpenAiProtocol.extractErrorMessage(response.code, bodyText)
                    )
                }

                val root = runCatching {
                    OpenAiProtocol.json.parseToJsonElement(bodyText)
                }.getOrElse {
                    return@withContext FetchModelsResult(
                        ok = false,
                        latencyMs = elapsedMs,
                        message = "模型列表响应不是有效 JSON"
                    )
                }

                if (root is JsonObject) {
                    val parsedError = when (val errElem = root["error"]) {
                        is JsonObject -> errElem["message"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                        is JsonPrimitive -> errElem.contentOrNull?.takeIf { it.isNotBlank() }
                        else -> null
                    }
                    if (parsedError != null) {
                        return@withContext FetchModelsResult(
                            ok = false,
                            latencyMs = elapsedMs,
                            message = "API 错误: $parsedError"
                        )
                    }
                }

                val itemsArray = when (root) {
                    is JsonObject -> (root["data"] as? JsonArray) ?: (root["models"] as? JsonArray)
                    is JsonArray -> root
                    else -> null
                } ?: return@withContext FetchModelsResult(
                    ok = false,
                    latencyMs = elapsedMs,
                    message = "未在响应中找到模型列表 (data/models)"
                )

                val ids = itemsArray.mapNotNull { element ->
                    when (element) {
                        is JsonObject -> {
                            listOf("id", "name", "model").firstNotNullOfOrNull { key ->
                                (element[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                            }
                        }
                        is JsonPrimitive -> element.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                        else -> null
                    }
                }.distinct().sorted()

                FetchModelsResult(
                    ok = true,
                    models = ids,
                    latencyMs = elapsedMs,
                    message = if (ids.isEmpty()) "接口成功但未返回模型" else "已获取 ${ids.size} 个模型"
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs).coerceAtLeast(0L)
            FetchModelsResult(
                ok = false,
                latencyMs = elapsedMs,
                message = e.message?.takeIf { it.isNotBlank() } ?: "获取模型列表失败"
            )
        } finally {
            cancelHandle?.dispose()
            if (currentCoroutineContext()[Job]?.isCancelled == true) {
                activeCall?.cancel()
            }
        }
    }
}

object OpenAiModelTester {
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private const val MAX_RESPONSE_BYTES = 65_536L

    suspend fun test(
        provider: ProviderConfig,
        model: ModelConfig,
        proxyConfig: ProxyConfig = ProxyConfig()
    ): TestModelResult = withContext(Dispatchers.IO) {
        val endpointUrl = normalizeChatCompletionsUrl(provider.baseUrl)
        if (endpointUrl.isEmpty()) {
            return@withContext TestModelResult(
                ok = false,
                latencyMs = 0L,
                message = "Base URL 不能为空"
            )
        }
        val hasHttpScheme = endpointUrl.startsWith("http://", ignoreCase = true) ||
            endpointUrl.startsWith("https://", ignoreCase = true)
        val parsedHttpUrl = endpointUrl
            .takeIf { hasHttpScheme && it.none(Char::isWhitespace) }
            ?.toHttpUrlOrNull()
            ?: return@withContext TestModelResult(
                ok = false,
                latencyMs = 0L,
                message = "API Base URL 格式无效"
            )
        if (model.modelId.isBlank()) {
            return@withContext TestModelResult(
                ok = false,
                latencyMs = 0L,
                message = "模型 ID 不能为空"
            )
        }

        val client = try {
            OkHttpFactory.pingClientFor(proxyConfig = proxyConfig)
        } catch (e: IllegalArgumentException) {
            return@withContext TestModelResult(
                ok = false,
                latencyMs = 0L,
                message = e.message ?: "HTTP 代理配置无效"
            )
        }

        val resolvedModel = ResolvedModel(
            provider = provider,
            model = model,
            effectiveSystemPrompt = ""
        )
        val payloadJson = OpenAiProtocol.buildChatCompletionsPayload(
            model = resolvedModel,
            messages = listOf(ChatWireMessage(role = "user", content = "Hi")),
            tools = null,
            stream = false,
            maxTokensOverride = 5
        ).toString()

        val startNs = System.nanoTime()
        var activeCall: okhttp3.Call? = null
        var cancelHandle: kotlinx.coroutines.DisposableHandle? = null

        try {
            val requestBuilder = Request.Builder()
                .url(parsedHttpUrl)
                .header("Accept", "application/json")
                .post(payloadJson.toRequestBody(JSON_MEDIA_TYPE))

            val trimmedKey = provider.apiKey.trim()
            if (trimmedKey.isNotEmpty()) {
                requestBuilder.header("Authorization", "Bearer $trimmedKey")
            }

            val call = client.newCall(requestBuilder.build())
            activeCall = call
            cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { call.cancel() }

            call.execute().use { response ->
                val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs).coerceAtLeast(0L)
                val bodyText = response.body?.let { body ->
                    val source = body.source()
                    val buffer = Buffer()
                    var total = 0L
                    while (total < MAX_RESPONSE_BYTES) {
                        val read = source.read(buffer, minOf(8_192L, MAX_RESPONSE_BYTES - total))
                        if (read == -1L) break
                        total += read
                    }
                    buffer.readUtf8()
                }.orEmpty()

                if (!response.isSuccessful) {
                    return@withContext TestModelResult(
                        ok = false,
                        latencyMs = elapsedMs,
                        message = OpenAiProtocol.extractErrorMessage(response.code, bodyText)
                    )
                }

                val parsedError = runCatching {
                    val obj = OpenAiProtocol.json.parseToJsonElement(bodyText) as? JsonObject
                        ?: return@runCatching null
                    when (val errElem = obj["error"]) {
                        is JsonObject -> errElem["message"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                        is JsonPrimitive -> errElem.contentOrNull?.takeIf { it.isNotBlank() }
                        else -> null
                    }
                }.getOrNull()

                if (parsedError != null) {
                    return@withContext TestModelResult(
                        ok = false,
                        latencyMs = elapsedMs,
                        message = "API 错误: $parsedError"
                    )
                }

                TestModelResult(
                    ok = true,
                    latencyMs = elapsedMs,
                    message = "连接成功 (${response.code})"
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs).coerceAtLeast(0L)
            TestModelResult(
                ok = false,
                latencyMs = elapsedMs,
                message = e.message?.takeIf { it.isNotBlank() } ?: "连接失败"
            )
        } finally {
            cancelHandle?.dispose()
            if (currentCoroutineContext()[Job]?.isCancelled == true) {
                activeCall?.cancel()
            }
        }
    }
}

class LanConfigServer(
    private val configRepository: ConfigRepository,
    private val modelTester: suspend (ProviderConfig, ModelConfig, ProxyConfig) -> TestModelResult = OpenAiModelTester::test,
    private val modelFetcher: suspend (ProviderConfig, ProxyConfig) -> FetchModelsResult = OpenAiModelFetcher::fetch,
    private val idleTimeoutMs: Long = 10 * 60_000L,
    private val onConfigSynced: () -> Unit = {},
    private val onStopped: () -> Unit = {}
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val secureRandom = SecureRandom()
    private val stateLock = Any()

    @Volatile
    private var activeState: ActiveServerState? = null

    fun isRunning(): Boolean = activeState != null

    fun start(
        bindAddress: String = "0.0.0.0",
        preferredPort: Int = 8765,
        displayIp: String = "127.0.0.1"
    ): LanServerSession {
        synchronized(stateLock) {
            stopLocked()

            val serverSocket = bindServerSocket(bindAddress, preferredPort)
            val boundPort = serverSocket.localPort
            val token = generateToken(TOKEN_LENGTH)
            val pin = generatePin()

            val formattedHost = formatHostForUrl(displayIp)
            val plainUrl = "http://$formattedHost:$boundPort"
            val urlWithToken = "$plainUrl/?token=$token"
            val session = LanServerSession(
                hostIp = displayIp,
                port = boundPort,
                urlWithToken = urlWithToken,
                plainUrl = plainUrl,
                pin = pin
            )

            val workerSeq = AtomicInteger(1)
            val workerFactory = ThreadFactory { runnable ->
                Thread(runnable, "wristmind-lan-worker-${workerSeq.getAndIncrement()}").apply {
                    isDaemon = true
                }
            }
            val executor = ThreadPoolExecutor(
                CORE_WORKERS,
                MAX_WORKERS,
                30L,
                TimeUnit.SECONDS,
                ArrayBlockingQueue(MAX_PENDING_CONNECTIONS),
                workerFactory
            ).apply {
                allowCoreThreadTimeOut(true)
            }

            val dispatcher = executor.asCoroutineDispatcher()
            val scope = CoroutineScope(SupervisorJob() + dispatcher)
            val clientSockets = Collections.synchronizedSet(mutableSetOf<Socket>())
            val lastActivityMs = AtomicLong(System.currentTimeMillis())

            lateinit var state: ActiveServerState
            val acceptThread = Thread({
                acceptLoop(state)
            }, "wristmind-lan-accept-$boundPort").apply {
                isDaemon = true
            }

            state = ActiveServerState(
                session = session,
                token = token,
                pin = pin,
                serverSocket = serverSocket,
                executor = executor,
                scope = scope,
                acceptThread = acceptThread,
                clientSockets = clientSockets,
                lastActivityMs = lastActivityMs
            )
            activeState = state

            if (idleTimeoutMs > 0L) {
                scope.launch {
                    monitorIdleTimeout(state)
                }
            }

            acceptThread.start()
            return session
        }
    }

    fun stop() {
        val stopped = synchronized(stateLock) {
            stopLocked()
        }
        if (stopped) {
            onStopped()
        }
    }

    private fun stopLocked(): Boolean {
        val current = activeState ?: return false
        activeState = null
        runCatching { current.serverSocket.close() }
        val socketsSnapshot = synchronized(current.clientSockets) {
            current.clientSockets.toList()
        }
        socketsSnapshot.forEach { sock ->
            runCatching { sock.close() }
        }
        current.scope.cancel()
        current.executor.shutdownNow()
        return true
    }

    private fun bindServerSocket(bindAddress: String, preferredPort: Int): ServerSocket {
        val addr = InetAddress.getByName(bindAddress)
        if (preferredPort > 0) {
            val preferred = ServerSocket()
            try {
                preferred.reuseAddress = true
                preferred.bind(InetSocketAddress(addr, preferredPort))
                return preferred
            } catch (_: IOException) {
                runCatching { preferred.close() }
            }
        }
        return ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress(addr, 0))
        }
    }

    private suspend fun monitorIdleTimeout(state: ActiveServerState) {
        while (currentCoroutineContext().isActive && activeState === state) {
            val elapsed = System.currentTimeMillis() - state.lastActivityMs.get()
            val remaining = idleTimeoutMs - elapsed
            if (remaining <= 0L) {
                val timedOut = synchronized(stateLock) {
                    if (activeState === state) {
                        stopLocked()
                    } else {
                        false
                    }
                }
                if (timedOut) {
                    onStopped()
                }
                break
            }
            delay(remaining.coerceIn(20L, 5_000L))
        }
    }

    private fun acceptLoop(state: ActiveServerState) {
        while (activeState === state && !state.serverSocket.isClosed) {
            val clientSocket = try {
                state.serverSocket.accept()
            } catch (_: IOException) {
                break
            }

            val configured = try {
                clientSocket.soTimeout = SOCKET_READ_TIMEOUT_MS
                true
            } catch (_: IOException) {
                runCatching { clientSocket.close() }
                false
            }
            if (!configured) continue

            val accepted = synchronized(stateLock) {
                if (activeState !== state || !state.scope.isActive) {
                    runCatching { clientSocket.close() }
                    false
                } else {
                    state.clientSockets.add(clientSocket)
                    val job = state.scope.launch {
                        try {
                            handleConnection(state, clientSocket)
                        } finally {
                            state.clientSockets.remove(clientSocket)
                            runCatching { clientSocket.close() }
                        }
                    }
                    job.invokeOnCompletion { cause ->
                        if (cause != null) {
                            state.clientSockets.remove(clientSocket)
                            runCatching { clientSocket.close() }
                        }
                    }
                    true
                }
            }
            if (!accepted) {
                break
            }
        }
    }

    private suspend fun handleConnection(state: ActiveServerState, socket: Socket) {
        val input = BufferedInputStream(socket.getInputStream(), 8192)
        val output = socket.getOutputStream()

        try {
            val headerData = readHttpHeaders(input) ?: return
            state.lastActivityMs.set(System.currentTimeMillis())

            val path = headerData.path
            val method = headerData.method

            // Pre-flight body size checks before reading any body payload
            if (!headerData.isChunked && headerData.contentLength > MAX_BODY_BYTES) {
                writeJsonError(output, 413, "Payload Too Large", "请求体超过 1 MB 限制")
                return
            }

            // Auth gate for all /api/* routes except POST /api/auth
            val isApiRoute = path.startsWith("/api/")
            val isAuthEndpoint = path == "/api/auth" && method == "POST"
            if (isApiRoute && !isAuthEndpoint) {
                if (!isRequestAuthorized(headerData, state.token)) {
                    writeJsonError(output, 401, "Unauthorized", "未授权访问，请先验证 PIN 或使用有效令牌")
                    return
                }
            }

            if (headerData.expectsContinue) {
                output.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.US_ASCII))
                output.flush()
            }

            val bodyBytes = readHttpBody(input, headerData)
            val bodyText = String(bodyBytes, Charsets.UTF_8)

            routeRequest(state, method, path, headerData.queryParams, bodyText, output)
        } catch (e: HttpRejectException) {
            runCatching {
                writeJsonError(output, e.statusCode, e.reasonPhrase, e.message ?: e.reasonPhrase)
            }
        } catch (_: CancellationException) {
            throw CancellationException("Server stopped")
        } catch (_: IOException) {
            // Client disconnected or timed out
        } catch (_: Throwable) {
            runCatching {
                writeJsonError(output, 500, "Internal Server Error", "服务器内部错误")
            }
        }
    }

    private suspend fun routeRequest(
        state: ActiveServerState,
        method: String,
        path: String,
        queryParams: Map<String, String>,
        bodyText: String,
        output: OutputStream
    ) {
        when {
            (path == "/" || path == "/index.html") && method == "GET" -> {
                val queryToken = queryParams["token"]
                val extraHeaders = if (queryToken != null && constantTimeEquals(queryToken, state.token)) {
                    listOf("Set-Cookie: $COOKIE_NAME=${state.token}; HttpOnly; SameSite=Strict; Path=/")
                } else {
                    emptyList()
                }
                writeResponse(
                    output = output,
                    statusCode = 200,
                    reasonPhrase = "OK",
                    contentType = "text/html; charset=utf-8",
                    body = LanWebUiHtml.HTML.toByteArray(Charsets.UTF_8),
                    extraHeaders = extraHeaders
                )
            }

            path == "/favicon.ico" && method == "GET" -> {
                writeResponse(
                    output = output,
                    statusCode = 204,
                    reasonPhrase = "No Content",
                    contentType = "text/plain; charset=utf-8",
                    body = ByteArray(0)
                )
            }

            path == "/api/auth" && method == "POST" -> {
                handleAuth(state, bodyText, output)
            }

            path == "/api/config" && method == "GET" -> {
                val masked = configRepository.toMaskedView()
                val payload = json.encodeToString(AppConfig.serializer(), masked)
                writeJsonResponse(output, 200, "OK", payload)
            }

            path == "/api/config" && method == "POST" -> {
                val incoming = runCatching {
                    json.decodeFromString(AppConfig.serializer(), bodyText)
                }.getOrElse {
                    writeJsonError(output, 400, "Bad Request", "配置 JSON 格式无效")
                    return
                }
                val saved = configRepository.mergeAndSaveFromClient(incoming)
                onConfigSynced()
                val masked = configRepository.toMaskedView(saved)
                writeJsonResponse(output, 200, "OK", json.encodeToString(AppConfig.serializer(), masked))
            }

            path == "/api/test-model" && method == "POST" -> {
                handleTestModel(bodyText, output)
            }

            path == "/api/fetch-models" && method == "POST" -> {
                handleFetchModels(bodyText, output)
            }

            path == "/api/export" && method == "GET" -> {
                val includeSecrets = queryParams["includeSecrets"]?.equals("true", ignoreCase = true) == true
                val exported = configRepository.exportJson(includeSecrets)
                writeJsonResponse(output, 200, "OK", exported)
            }

            path == "/api/import" && method == "POST" -> {
                val result = configRepository.importJson(bodyText)
                result.fold(
                    onSuccess = { imported ->
                        onConfigSynced()
                        val masked = configRepository.toMaskedView(imported)
                        writeJsonResponse(output, 200, "OK", json.encodeToString(AppConfig.serializer(), masked))
                    },
                    onFailure = {
                        writeJsonError(output, 400, "Bad Request", "导入失败：JSON 格式或配置字段无效")
                    }
                )
            }

            path.startsWith("/api/") -> {
                writeJsonError(output, 404, "Not Found", "未知接口")
            }

            else -> {
                writeJsonError(output, 404, "Not Found", "页面不存在")
            }
        }
    }

    private suspend fun handleAuth(
        state: ActiveServerState,
        bodyText: String,
        output: OutputStream
    ) {
        val req = runCatching {
            json.decodeFromString(AuthRequest.serializer(), bodyText)
        }.getOrElse {
            writeJsonError(output, 400, "Bad Request", "认证请求格式无效")
            return
        }

        val candidatePin = req.pin.trim()
        if (candidatePin.isEmpty() || !constantTimeEquals(candidatePin, state.pin)) {
            val attempts = state.failedPinAttempts.incrementAndGet()
            if (attempts > PIN_BACKOFF_THRESHOLD) {
                delay(PIN_BACKOFF_DELAY_MS)
            }
            val payload = json.encodeToString(
                AuthResponse.serializer(),
                AuthResponse(ok = false, message = "PIN 码错误，请核对手表屏幕")
            )
            writeJsonResponse(output, 401, "Unauthorized", payload)
            return
        }

        state.failedPinAttempts.set(0)
        val payload = json.encodeToString(
            AuthResponse.serializer(),
            AuthResponse(ok = true, token = state.token)
        )
        writeJsonResponse(
            output = output,
            statusCode = 200,
            reasonPhrase = "OK",
            jsonBody = payload,
            extraHeaders = listOf("Set-Cookie: $COOKIE_NAME=${state.token}; HttpOnly; SameSite=Strict; Path=/")
        )
    }

    private suspend fun handleTestModel(bodyText: String, output: OutputStream) {
        val req = runCatching {
            json.decodeFromString(TestModelRequest.serializer(), bodyText)
        }.getOrElse {
            writeJsonError(output, 400, "Bad Request", "测试请求 JSON 格式无效")
            return
        }

        val storedConfig = configRepository.configFlow.value
        val targetProviderId = req.provider?.id ?: req.providerId
        val storedProvider = targetProviderId?.let { id ->
            storedConfig.providers.firstOrNull { it.id == id }
        }

        val baseProvider = req.provider ?: storedProvider ?: run {
            if (!req.baseUrl.isNullOrBlank()) {
                ProviderConfig(
                    id = targetProviderId ?: "test-provider",
                    name = "Test",
                    baseUrl = req.baseUrl,
                    apiKey = req.apiKey.orEmpty(),
                    models = emptyList()
                )
            } else {
                val res = TestModelResult(ok = false, latencyMs = 0L, message = "未找到对应的服务商配置")
                writeJsonResponse(output, 404, "Not Found", json.encodeToString(TestModelResult.serializer(), res))
                return
            }
        }

        val rawApiKey = req.apiKey ?: baseProvider.apiKey
        val resolvedApiKey = resolveSecretAgainstStored(rawApiKey, storedProvider?.apiKey)
        val resolvedProvider = baseProvider.copy(
            baseUrl = req.baseUrl ?: baseProvider.baseUrl,
            apiKey = resolvedApiKey
        )

        val candidateModel = req.model
            ?: resolvedProvider.models.firstOrNull { it.id == req.modelId }
            ?: storedProvider?.models?.firstOrNull { it.id == req.modelId }
            ?: resolvedProvider.models.firstOrNull { it.modelId == req.modelId }
            ?: storedProvider?.models?.firstOrNull { it.modelId == req.modelId }
            ?: run {
                val explicitModelId = req.modelName?.takeIf { it.isNotBlank() }
                    ?: req.modelId?.takeIf { it.isNotBlank() && (req.provider != null || req.baseUrl != null) }
                if (explicitModelId != null) {
                    ModelConfig(
                        id = req.modelId ?: explicitModelId,
                        displayName = explicitModelId,
                        modelId = explicitModelId
                    )
                } else {
                    val res = TestModelResult(ok = false, latencyMs = 0L, message = "未找到对应的模型配置")
                    writeJsonResponse(output, 404, "Not Found", json.encodeToString(TestModelResult.serializer(), res))
                    return
                }
            }

        val rawProxy = req.proxyConfig ?: storedConfig.proxyConfig
        val resolvedProxy = rawProxy.copy(
            password = resolveSecretAgainstStored(rawProxy.password, storedConfig.proxyConfig.password)
        )

        val result = modelTester(resolvedProvider, candidateModel, resolvedProxy)
        writeJsonResponse(output, 200, "OK", json.encodeToString(TestModelResult.serializer(), result))
    }

    private suspend fun handleFetchModels(bodyText: String, output: OutputStream) {
        val req = runCatching {
            json.decodeFromString(FetchModelsRequest.serializer(), bodyText)
        }.getOrElse {
            writeJsonError(output, 400, "Bad Request", "获取模型请求 JSON 格式无效")
            return
        }

        val storedConfig = configRepository.configFlow.value
        val targetProviderId = req.provider?.id ?: req.providerId
        val storedProvider = targetProviderId?.let { id ->
            storedConfig.providers.firstOrNull { it.id == id }
        }

        val baseProvider = req.provider ?: storedProvider ?: run {
            if (!req.baseUrl.isNullOrBlank()) {
                ProviderConfig(
                    id = targetProviderId ?: "fetch-provider",
                    name = "Fetch",
                    baseUrl = req.baseUrl,
                    apiKey = req.apiKey.orEmpty(),
                    models = emptyList()
                )
            } else {
                val res = FetchModelsResult(ok = false, message = "未找到对应的服务商配置")
                writeJsonResponse(output, 404, "Not Found", json.encodeToString(FetchModelsResult.serializer(), res))
                return
            }
        }

        val rawApiKey = req.apiKey ?: baseProvider.apiKey
        val resolvedApiKey = resolveSecretAgainstStored(rawApiKey, storedProvider?.apiKey)
        val resolvedProvider = baseProvider.copy(
            baseUrl = req.baseUrl ?: baseProvider.baseUrl,
            apiKey = resolvedApiKey
        )

        val rawProxy = req.proxyConfig ?: storedConfig.proxyConfig
        val resolvedProxy = rawProxy.copy(
            password = resolveSecretAgainstStored(rawProxy.password, storedConfig.proxyConfig.password)
        )

        val result = modelFetcher(resolvedProvider, resolvedProxy)
        writeJsonResponse(output, 200, "OK", json.encodeToString(FetchModelsResult.serializer(), result))
    }

    private fun resolveSecretAgainstStored(incoming: String, stored: String?): String {
        if (incoming == ConfigRepository.CLEAR_SENTINEL) return ""
        if (stored.isNullOrBlank()) {
            return if (isMaskedSecret(incoming)) "" else incoming
        }
        if (incoming.isBlank() || isMaskedSecret(incoming)) {
            return stored
        }
        return incoming
    }

    private fun isMaskedSecret(value: String): Boolean {
        if (value == MASK_PLACEHOLDER) return true
        return MASKED_PATTERN.matches(value)
    }

    private fun isRequestAuthorized(headerData: ParsedHeaders, expectedToken: String): Boolean {
        val xAuthToken = headerData.firstHeader("x-auth-token")?.trim()
        if (!xAuthToken.isNullOrEmpty()) {
            return constantTimeEquals(xAuthToken, expectedToken)
        }

        val authHeader = headerData.firstHeader("authorization")?.trim()
        if (!authHeader.isNullOrEmpty() && authHeader.regionMatches(0, "Bearer ", 0, 7, ignoreCase = true)) {
            val bearerToken = authHeader.substring(7).trim()
            return constantTimeEquals(bearerToken, expectedToken)
        }

        val queryToken = headerData.queryParams["token"]?.trim()
        if (!queryToken.isNullOrEmpty()) {
            return constantTimeEquals(queryToken, expectedToken)
        }

        val cookieHeader = headerData.headers["cookie"]?.joinToString("; ")
        if (!cookieHeader.isNullOrEmpty()) {
            val cookieToken = extractCookieValue(cookieHeader, COOKIE_NAME)
            if (!cookieToken.isNullOrEmpty()) {
                return constantTimeEquals(cookieToken, expectedToken)
            }
        }

        return false
    }

    private fun extractCookieValue(cookieHeader: String, targetName: String): String? {
        val pairs = cookieHeader.split(';')
        for (pair in pairs) {
            val idx = pair.indexOf('=')
            if (idx <= 0) continue
            val name = pair.substring(0, idx).trim()
            if (name == targetName) {
                return pair.substring(idx + 1).trim().removeSurrounding("\"")
            }
        }
        return null
    }

    private fun readHttpHeaders(input: InputStream): ParsedHeaders? {
        val buf = ByteArrayOutputStream(1024)
        var prev3 = -1
        var prev2 = -1
        var prev1 = -1

        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (buf.size() == 0) null else throw HttpRejectException(400, "Bad Request", "请求头不完整")
            }
            buf.write(b)
            if (buf.size() > MAX_HEADER_BYTES) {
                throw HttpRejectException(431, "Request Header Fields Too Large", "请求头过大")
            }
            if (prev3 == '\r'.code && prev2 == '\n'.code && prev1 == '\r'.code && b == '\n'.code) {
                break
            }
            if (prev1 == '\n'.code && b == '\n'.code) {
                break
            }
            prev3 = prev2
            prev2 = prev1
            prev1 = b
        }

        val rawHeaderText = buf.toString(Charsets.ISO_8859_1.name())
        val lines = rawHeaderText.split('\n').map { it.trimEnd('\r') }
        val requestLine = lines.firstOrNull { it.isNotBlank() }
            ?: throw HttpRejectException(400, "Bad Request", "缺少请求行")

        val parts = requestLine.trim().split(Regex("\\s+"))
        if (parts.size < 2) {
            throw HttpRejectException(400, "Bad Request", "请求行格式无效")
        }

        val method = parts[0].uppercase(Locale.US)
        val rawTarget = normalizeTarget(parts[1])
        val qIndex = rawTarget.indexOf('?')
        val path = if (qIndex >= 0) rawTarget.substring(0, qIndex) else rawTarget
        val rawQuery = if (qIndex >= 0) rawTarget.substring(qIndex + 1) else ""
        val queryParams = parseQueryParams(rawQuery)

        val headersMap = LinkedHashMap<String, MutableList<String>>()
        val requestLineIdx = lines.indexOf(requestLine)
        for (i in (requestLineIdx + 1) until lines.size) {
            val line = lines[i]
            if (line.isEmpty()) break
            val colonIdx = line.indexOf(':')
            if (colonIdx <= 0) continue
            val name = line.substring(0, colonIdx).trim().lowercase(Locale.US)
            val value = line.substring(colonIdx + 1).trim()
            headersMap.getOrPut(name) { mutableListOf() }.add(value)
        }

        val transferEncoding = headersMap["transfer-encoding"]?.joinToString(",")?.lowercase(Locale.US).orEmpty()
        val isChunked = transferEncoding.contains("chunked")
        val contentLength = if (!isChunked) {
            val rawLen = headersMap["content-length"]?.firstOrNull()?.trim()
            if (rawLen != null) {
                rawLen.toLongOrNull()?.takeIf { it >= 0L }
                    ?: throw HttpRejectException(400, "Bad Request", "Content-Length 无效")
            } else {
                0L
            }
        } else {
            0L
        }

        val expectsContinue = headersMap["expect"]?.any { it.equals("100-continue", ignoreCase = true) } == true

        return ParsedHeaders(
            method = method,
            path = path,
            queryParams = queryParams,
            headers = headersMap,
            contentLength = contentLength,
            isChunked = isChunked,
            expectsContinue = expectsContinue
        )
    }

    private fun normalizeTarget(rawTarget: String): String {
        if (rawTarget.startsWith("http://", ignoreCase = true) || rawTarget.startsWith("https://", ignoreCase = true)) {
            val schemeEnd = rawTarget.indexOf("://") + 3
            val pathStart = rawTarget.indexOf('/', schemeEnd)
            return if (pathStart >= 0) rawTarget.substring(pathStart) else "/"
        }
        return rawTarget
    }

    private fun parseQueryParams(rawQuery: String): Map<String, String> {
        if (rawQuery.isBlank()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        for (pair in rawQuery.split('&')) {
            if (pair.isEmpty()) continue
            val eqIdx = pair.indexOf('=')
            val key = decodeQueryComponent(if (eqIdx >= 0) pair.substring(0, eqIdx) else pair)
            val value = if (eqIdx >= 0) decodeQueryComponent(pair.substring(eqIdx + 1)) else ""
            result[key] = value
        }
        return result
    }

    private fun decodeQueryComponent(raw: String): String =
        runCatching { URLDecoder.decode(raw, Charsets.UTF_8.name()) }.getOrElse { raw }

    private fun readHttpBody(input: InputStream, headerData: ParsedHeaders): ByteArray {
        if (headerData.isChunked) {
            return readChunkedBody(input)
        }
        val length = headerData.contentLength
        if (length <= 0L) return ByteArray(0)
        if (length > MAX_BODY_BYTES) {
            throw HttpRejectException(413, "Payload Too Large", "请求体超过 1 MB 限制")
        }
        val targetSize = length.toInt()
        val result = ByteArray(targetSize)
        var offset = 0
        while (offset < targetSize) {
            val read = input.read(result, offset, targetSize - offset)
            if (read == -1) {
                throw EOFException("Unexpected EOF while reading HTTP body")
            }
            offset += read
        }
        return result
    }

    private fun readChunkedBody(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val scratch = ByteArray(8192)
        while (true) {
            val sizeLine = readLineCrLf(input) ?: throw EOFException("Unexpected EOF in chunked body")
            val hexPart = sizeLine.substringBefore(';').trim()
            val chunkSizeLong = hexPart.toLongOrNull(16)?.takeIf { it >= 0L }
                ?: throw HttpRejectException(400, "Bad Request", "分块大小格式无效")
            if (chunkSizeLong == 0L) {
                // Consume optional trailers until empty line
                while (true) {
                    val trailer = readLineCrLf(input) ?: break
                    if (trailer.isEmpty()) break
                }
                break
            }
            val remainingBudget = (MAX_BODY_BYTES - out.size()).toLong()
            if (chunkSizeLong > remainingBudget) {
                throw HttpRejectException(413, "Payload Too Large", "请求体超过 1 MB 限制")
            }
            var remaining = chunkSizeLong.toInt()
            while (remaining > 0) {
                val read = input.read(scratch, 0, minOf(remaining, scratch.size))
                if (read == -1) throw EOFException("Unexpected EOF inside chunk")
                out.write(scratch, 0, read)
                remaining -= read
            }
            // Consume trailing CRLF after chunk payload
            val crlf = readLineCrLf(input)
            if (crlf == null) break
        }
        return out.toByteArray()
    }

    private fun readLineCrLf(input: InputStream): String? {
        val buf = ByteArrayOutputStream(64)
        var seenAny = false
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (!seenAny) null else buf.toString(Charsets.ISO_8859_1.name())
            }
            seenAny = true
            if (b == '\n'.code) break
            if (b != '\r'.code) {
                buf.write(b)
            }
            if (buf.size() > MAX_HEADER_BYTES) {
                throw HttpRejectException(400, "Bad Request", "行长度超限")
            }
        }
        return buf.toString(Charsets.ISO_8859_1.name())
    }

    private fun writeJsonError(output: OutputStream, statusCode: Int, reasonPhrase: String, message: String) {
        val payload = json.encodeToString(ErrorResponse.serializer(), ErrorResponse(ok = false, error = message))
        writeJsonResponse(output, statusCode, reasonPhrase, payload)
    }

    private fun writeJsonResponse(
        output: OutputStream,
        statusCode: Int,
        reasonPhrase: String,
        jsonBody: String,
        extraHeaders: List<String> = emptyList()
    ) {
        writeResponse(
            output = output,
            statusCode = statusCode,
            reasonPhrase = reasonPhrase,
            contentType = "application/json; charset=utf-8",
            body = jsonBody.toByteArray(Charsets.UTF_8),
            extraHeaders = extraHeaders
        )
    }

    private fun writeResponse(
        output: OutputStream,
        statusCode: Int,
        reasonPhrase: String,
        contentType: String,
        body: ByteArray,
        extraHeaders: List<String> = emptyList()
    ) {
        val headerBuilder = StringBuilder()
        headerBuilder.append("HTTP/1.1 ").append(statusCode).append(' ').append(reasonPhrase).append("\r\n")
        headerBuilder.append("Content-Type: ").append(contentType).append("\r\n")
        headerBuilder.append("Content-Length: ").append(body.size).append("\r\n")
        headerBuilder.append("Connection: close\r\n")
        headerBuilder.append("Cache-Control: no-store\r\n")
        headerBuilder.append("X-Content-Type-Options: nosniff\r\n")
        for (extra in extraHeaders) {
            headerBuilder.append(extra).append("\r\n")
        }
        headerBuilder.append("\r\n")

        output.write(headerBuilder.toString().toByteArray(Charsets.ISO_8859_1))
        if (body.isNotEmpty()) {
            output.write(body)
        }
        output.flush()
    }

    private fun generateToken(length: Int): String = buildString(length) {
        repeat(length) {
            append(TOKEN_ALPHABET[secureRandom.nextInt(TOKEN_ALPHABET.length)])
        }
    }

    private fun generatePin(): String =
        String.format(Locale.US, "%04d", secureRandom.nextInt(10_000))

    private fun formatHostForUrl(host: String): String {
        val trimmed = host.trim()
        return if (trimmed.contains(':') && !trimmed.startsWith("[")) {
            "[$trimmed]"
        } else {
            trimmed
        }
    }

    private fun constantTimeEquals(a: String, b: String): Boolean =
        MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))

    private data class ParsedHeaders(
        val method: String,
        val path: String,
        val queryParams: Map<String, String>,
        val headers: Map<String, List<String>>,
        val contentLength: Long,
        val isChunked: Boolean,
        val expectsContinue: Boolean
    ) {
        fun firstHeader(lowerName: String): String? = headers[lowerName]?.firstOrNull()
    }

    private class HttpRejectException(
        val statusCode: Int,
        val reasonPhrase: String,
        message: String
    ) : RuntimeException(message)

    private class ActiveServerState(
        val session: LanServerSession,
        val token: String,
        val pin: String,
        val serverSocket: ServerSocket,
        val executor: ExecutorService,
        val scope: CoroutineScope,
        val acceptThread: Thread,
        val clientSockets: MutableSet<Socket>,
        val lastActivityMs: AtomicLong,
        val failedPinAttempts: AtomicInteger = AtomicInteger(0)
    )

    companion object {
        private const val TOKEN_LENGTH = 6
        private const val TOKEN_ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyz"
        private const val COOKIE_NAME = "wm_token"
        private const val MAX_HEADER_BYTES = 32 * 1024
        private const val MAX_BODY_BYTES = 1024 * 1024
        private const val CORE_WORKERS = 4
        private const val MAX_WORKERS = 8
        private const val MAX_PENDING_CONNECTIONS = 64
        private const val SOCKET_READ_TIMEOUT_MS = 15_000
        private const val PIN_BACKOFF_THRESHOLD = 5
        private const val PIN_BACKOFF_DELAY_MS = 1_500L
        private const val MASK_PLACEHOLDER = "****"
        private val MASKED_PATTERN = Regex("^.{0,6}\\*{4}.{0,6}$")
    }
}
