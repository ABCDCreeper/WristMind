package com.wristmind.app.agent

import com.wristmind.app.agent.tools.AgentTool
import com.wristmind.app.agent.tools.CalculateTool
import com.wristmind.app.agent.tools.TimeTool
import com.wristmind.app.agent.tools.ToolExecutionResult
import com.wristmind.app.agent.tools.ToolRegistry
import com.wristmind.app.data.config.ModelConfig
import com.wristmind.app.data.config.ProviderConfig
import com.wristmind.app.data.config.ProxyConfig
import com.wristmind.app.data.config.ResolvedModel
import com.wristmind.app.data.config.ToolToggles
import com.wristmind.app.data.db.MessageEntity
import com.wristmind.app.network.OkHttpFactory
import okhttp3.Request
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.measureTimeMillis

class AgentLoopTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun testResolvedModel(baseUrl: String, supportsTools: Boolean = true): ResolvedModel {
        val model = ModelConfig(
            id = "m1",
            displayName = "Test Model",
            modelId = "gpt-test",
            supportsTools = supportsTools,
            temperature = 0.2f,
            maxTokens = 512
        )
        val provider = ProviderConfig(
            id = "p1",
            name = "Test Provider",
            baseUrl = baseUrl,
            apiKey = "sk-test-key",
            models = listOf(model)
        )
        return ResolvedModel(
            provider = provider,
            model = model,
            effectiveSystemPrompt = "You are a helpful watch assistant."
        )
    }

    private fun sseResponse(vararg dataPayloads: String): MockResponse {
        val body = buildString {
            for (payload in dataPayloads) {
                append("data: ").append(payload).append("\n\n")
            }
            append("data: [DONE]\n\n")
        }
        return MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/event-stream")
            .setBody(body)
    }

    @Test
    fun executesMultiRoundReactLoopWithParallelTools() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val activeConcurrent = AtomicInteger(0)
            val maxConcurrent = AtomicInteger(0)

            val slowCalcDelegate = CalculateTool()
            val slowCalcTool = object : AgentTool by slowCalcDelegate {
                override suspend fun execute(argumentsJson: JsonObject): ToolExecutionResult {
                    val now = activeConcurrent.incrementAndGet()
                    maxConcurrent.updateAndGet { prev -> maxOf(prev, now) }
                    try {
                        kotlinx.coroutines.delay(80L)
                        return slowCalcDelegate.execute(argumentsJson)
                    } finally {
                        activeConcurrent.decrementAndGet()
                    }
                }
            }

            val fixedClock = Clock.fixed(Instant.parse("2026-12-18T14:30:00Z"), ZoneId.of("UTC"))
            val slowTimeDelegate = TimeTool(fixedClock)
            val slowTimeTool = object : AgentTool by slowTimeDelegate {
                override suspend fun execute(argumentsJson: JsonObject): ToolExecutionResult {
                    val now = activeConcurrent.incrementAndGet()
                    maxConcurrent.updateAndGet { prev -> maxOf(prev, now) }
                    try {
                        kotlinx.coroutines.delay(80L)
                        return slowTimeDelegate.execute(argumentsJson)
                    } finally {
                        activeConcurrent.decrementAndGet()
                    }
                }
            }

            val registry = ToolRegistry(listOf(slowCalcTool, slowTimeTool))

            // Round 1: two parallel tool calls
            server.enqueue(
                sseResponse(
                    """{"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"id":"call_1","type":"function","function":{"name":"calculate","arguments":"{\"expression\":\"6*7\"}"}}]}}]}""",
                    """{"choices":[{"index":0,"delta":{"tool_calls":[{"index":1,"id":"call_2","type":"function","function":{"name":"get_current_time","arguments":"{}"}}]},"finish_reason":"tool_calls"}]}"""
                )
            )
            // Round 2: final streamed answer
            server.enqueue(
                sseResponse(
                    """{"choices":[{"index":0,"delta":{"content":"结果是 42，"}}]}""",
                    """{"choices":[{"index":0,"delta":{"content":"时间是 UTC 14:30。"},"finish_reason":"stop"}]}"""
                )
            )

            val engine = AgentEngine(
                clientProvider = { proxy -> OkHttpFactory.clientFor(proxy) },
                toolRegistry = registry,
                coalesceIntervalMs = 20L
            )

            val snapshots = engine.runTurn(
                model = testResolvedModel(server.url("/v1").toString()),
                history = emptyList(),
                userMessage = "计算 6*7 并告诉我现在时间",
                agentEnabled = true,
                toolToggles = ToolToggles(),
                proxyConfig = ProxyConfig(),
                maxHistoryMessages = 12,
                maxHistoryChars = 16000,
                maxRounds = 5
            ).toList()

            assertEquals(2, server.requestCount)
            assertTrue("Expected both tools to execute concurrently (maxConcurrent=${maxConcurrent.get()})", maxConcurrent.get() >= 2)

            val req1Body = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
            assertTrue("Round 1 must include tools", req1Body.containsKey("tools"))

            val req2Body = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
            val req2Messages = req2Body["messages"]!!.jsonArray
            val toolOutputs = req2Messages.filter { it.jsonObject["role"]?.jsonPrimitive?.content == "tool" }
            assertEquals(2, toolOutputs.size)
            assertEquals("42", toolOutputs[0].jsonObject["content"]!!.jsonPrimitive.content)
            assertTrue(toolOutputs[1].jsonObject["content"]!!.jsonPrimitive.content.contains("2026-12-18T14:30"))

            val finalSnapshot = snapshots.last()
            assertFalse(finalSnapshot.isStreaming)
            assertNull(finalSnapshot.error)
            assertEquals("结果是 42，时间是 UTC 14:30。", finalSnapshot.content)
            assertEquals(2, finalSnapshot.toolCalls.size)
            assertTrue(finalSnapshot.toolCalls.all { it.status == ToolCallStatus.DONE })
            assertEquals("calculate", finalSnapshot.toolCalls[0].name)
            assertEquals("get_current_time", finalSnapshot.toolCalls[1].name)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun retriesWithoutToolsOnHttp400UnsupportedTools() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(400)
                    .addHeader("Content-Type", "application/json")
                    .setBody("""{"error":{"message":"tools are not supported by this model"}}""")
            )
            server.enqueue(
                sseResponse(
                    """{"choices":[{"index":0,"delta":{"content":"纯文本回答。"},"finish_reason":"stop"}]}"""
                )
            )

            val engine = AgentEngine(
                clientProvider = { proxy -> OkHttpFactory.clientFor(proxy) },
                toolRegistry = ToolRegistry(listOf(CalculateTool())),
                coalesceIntervalMs = 20L
            )

            val snapshots = engine.runTurn(
                model = testResolvedModel(server.url("/v1").toString()),
                history = emptyList(),
                userMessage = "你好",
                agentEnabled = true,
                toolToggles = ToolToggles(),
                proxyConfig = ProxyConfig(),
                maxHistoryMessages = 12,
                maxHistoryChars = 16000,
                maxRounds = 5
            ).toList()

            assertEquals(2, server.requestCount)
            val firstReq = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
            val secondReq = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
            assertTrue("First request should include tools", firstReq.containsKey("tools"))
            assertFalse("Retry request must strip tools", secondReq.containsKey("tools"))

            val finalSnapshot = snapshots.last()
            assertFalse(finalSnapshot.isStreaming)
            assertNull(finalSnapshot.error)
            assertNotNull("Expected non-blocking notice on tool fallback", finalSnapshot.notice)
            assertTrue(finalSnapshot.notice!!.isNotBlank())
            assertEquals("纯文本回答。", finalSnapshot.content)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun stopsAtMaxRoundsCap() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            repeat(10) { idx ->
                server.enqueue(
                    sseResponse(
                        """{"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"id":"call_$idx","type":"function","function":{"name":"calculate","arguments":"{\"expression\":\"1+1\"}"}}]},"finish_reason":"tool_calls"}]}"""
                    )
                )
            }

            val engine = AgentEngine(
                clientProvider = { proxy -> OkHttpFactory.clientFor(proxy) },
                toolRegistry = ToolRegistry(listOf(CalculateTool())),
                coalesceIntervalMs = 20L
            )

            val snapshots = engine.runTurn(
                model = testResolvedModel(server.url("/v1").toString()),
                history = emptyList(),
                userMessage = "无限循环测试",
                agentEnabled = true,
                toolToggles = ToolToggles(),
                proxyConfig = ProxyConfig(),
                maxHistoryMessages = 12,
                maxHistoryChars = 16000,
                maxRounds = 5
            ).toList()

            assertEquals(5, server.requestCount)
            val finalSnapshot = snapshots.last()
            assertFalse(finalSnapshot.isStreaming)
            assertNotNull("Expected cap notice when maxRounds is reached", finalSnapshot.notice)
            assertTrue(finalSnapshot.toolCalls.none { it.status == ToolCallStatus.RUNNING })
            assertEquals(5, finalSnapshot.toolCalls.size)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun cancellationPreservesPartialContent() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val firstChunk = """data: {"choices":[{"index":0,"delta":{"content":"部分流式内容"}}]}""" + "\n\n"
            val slowTail = buildString {
                repeat(200) { idx ->
                    append("""data: {"choices":[{"index":0,"delta":{"content":"-$idx"}}]}""").append("\n\n")
                }
                append("data: [DONE]\n\n")
            }
            val fullBody = firstChunk + slowTail
            val firstChunkBytes = firstChunk.toByteArray(Charsets.UTF_8).size.toLong()

            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "text/event-stream")
                    .setBody(fullBody)
                    .throttleBody(firstChunkBytes, 50, TimeUnit.MILLISECONDS)
            )

            val client = OkHttpFactory.clientFor(ProxyConfig())
            val engine = AgentEngine(
                clientProvider = { client },
                toolRegistry = ToolRegistry(listOf(CalculateTool())),
                coalesceIntervalMs = 20L
            )

            val collected = mutableListOf<TurnSnapshot>()
            val firstPartialReady = kotlinx.coroutines.CompletableDeferred<Unit>()

            val elapsedMs = measureTimeMillis {
                val job = launch {
                    engine.runTurn(
                        model = testResolvedModel(server.url("/v1").toString()),
                        history = emptyList(),
                        userMessage = "流式中断测试",
                        agentEnabled = false,
                        toolToggles = ToolToggles(),
                        proxyConfig = ProxyConfig(),
                        maxHistoryMessages = 12,
                        maxHistoryChars = 16000,
                        maxRounds = 5
                    ).collect { snapshot ->
                        collected.add(snapshot)
                        if (snapshot.content.contains("部分流式内容") && !firstPartialReady.isCompleted) {
                            firstPartialReady.complete(Unit)
                        }
                    }
                }

                firstPartialReady.await()
                job.cancelAndJoin()
            }

            assertTrue("Cancellation must stop OkHttp call promptly, took ${elapsedMs}ms", elapsedMs < 2_000L)
            val lastSnapshot = collected.lastOrNull()
            assertNotNull(lastSnapshot)
            assertTrue(
                "Last emitted snapshot should retain partial streamed text, got: ${lastSnapshot?.content}",
                lastSnapshot!!.content.contains("部分流式内容")
            )
            assertEquals(0, client.dispatcher.runningCallsCount())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun coalescesRapidSseDeltasWithinInterval() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val payload = buildString {
                repeat(40) { idx ->
                    append("""data: {"choices":[{"index":0,"delta":{"content":"t$idx "}}]}""").append("\n\n")
                }
                append("data: [DONE]\n\n")
            }
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "text/event-stream")
                    .setBody(payload)
            )

            val engine = AgentEngine(
                clientProvider = { proxy -> OkHttpFactory.clientFor(proxy) },
                toolRegistry = ToolRegistry(emptyList()),
                coalesceIntervalMs = 45L
            )

            val snapshots = engine.runTurn(
                model = testResolvedModel(server.url("/v1").toString(), supportsTools = false),
                history = emptyList(),
                userMessage = "节流测试",
                agentEnabled = false,
                toolToggles = ToolToggles(),
                proxyConfig = ProxyConfig(),
                maxHistoryMessages = 12,
                maxHistoryChars = 16000,
                maxRounds = 5
            ).toList()

            val expectedContent = (0 until 40).joinToString("") { "t$it " }
            assertEquals(expectedContent, snapshots.last().content)
            assertFalse(snapshots.last().isStreaming)
            assertTrue(
                "Expected coalescing to emit far fewer snapshots than 40 chunks, got ${snapshots.size}",
                snapshots.size < 10
            )
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun doesNotRetryNonToolsHttp400AndStripsPriorHistoryTools() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(400)
                    .addHeader("Content-Type", "application/json")
                    .setBody("""{"error":{"message":"Invalid model id"}}""")
            )

            val priorHistory = listOf(
                MessageEntity(
                    id = "1",
                    conversationId = "c1",
                    role = "user",
                    content = "旧问题",
                    createdAt = 1L
                ),
                MessageEntity(
                    id = "2",
                    conversationId = "c1",
                    role = "assistant",
                    content = "",
                    toolCallsJson = """[{"id":"old","type":"function","function":{"name":"calculate","arguments":"{}"}}]""",
                    createdAt = 2L
                ),
                MessageEntity(
                    id = "3",
                    conversationId = "c1",
                    role = "tool",
                    content = "huge old tool payload",
                    toolCallId = "old",
                    toolName = "calculate",
                    createdAt = 3L
                ),
                MessageEntity(
                    id = "4",
                    conversationId = "c1",
                    role = "assistant",
                    content = "旧回答",
                    createdAt = 4L
                )
            )

            val engine = AgentEngine(
                clientProvider = { proxy -> OkHttpFactory.clientFor(proxy) },
                toolRegistry = ToolRegistry(listOf(CalculateTool())),
                coalesceIntervalMs = 20L
            )

            val snapshots = engine.runTurn(
                model = testResolvedModel(server.url("/v1").toString()),
                history = priorHistory,
                userMessage = "新问题",
                agentEnabled = true,
                toolToggles = ToolToggles(),
                proxyConfig = ProxyConfig(),
                maxHistoryMessages = 12,
                maxHistoryChars = 16000,
                maxRounds = 5
            ).toList()

            assertEquals(1, server.requestCount)
            val sentBody = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
            val sentMessages = sentBody["messages"]!!.jsonArray
            assertEquals(4, sentMessages.size) // system + old user + old final assistant + new user
            assertFalse(sentMessages.any { it.jsonObject["role"]?.jsonPrimitive?.content == "tool" })

            val finalSnapshot = snapshots.last()
            assertFalse(finalSnapshot.isStreaming)
            assertNull(finalSnapshot.notice)
            assertTrue(finalSnapshot.error!!.contains("Invalid model id"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun okHttpFactoryRoutesThroughAuthenticatedHttpProxy() {
        val proxyServer = MockWebServer()
        proxyServer.start()
        try {
            proxyServer.enqueue(
                MockResponse()
                    .setResponseCode(407)
                    .addHeader("Proxy-Authenticate", "Basic realm=\"WatchProxy\"")
            )
            proxyServer.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("proxied-ok")
            )

            val proxyConfig = ProxyConfig(
                enabled = true,
                host = proxyServer.hostName,
                port = proxyServer.port,
                username = "watch-user",
                password = "watch-pass"
            )
            val client = OkHttpFactory.pingClientFor(proxyConfig, timeoutSeconds = 5L)
            val request = Request.Builder()
                .url("http://example.invalid/ping")
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                assertEquals(200, response.code)
                assertEquals("proxied-ok", response.body?.string())
            }

            assertEquals(2, proxyServer.requestCount)
            proxyServer.takeRequest() // initial 407 challenge
            val authedReq = proxyServer.takeRequest()
            val authHeader = authedReq.getHeader("Proxy-Authorization")
            assertNotNull("Expected Proxy-Authorization header", authHeader)
            assertTrue(authHeader!!.startsWith("Basic "))
        } finally {
            proxyServer.shutdown()
        }
    }

    @Test
    fun midStreamIoExceptionPreservesPartialContentAndReasoning() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val partialSse = buildString {
                append("""data: {"choices":[{"index":0,"delta":{"reasoning_content":"先思考一步"}}]}""").append("\n\n")
                append("""data: {"choices":[{"index":0,"delta":{"content":"前半段内容"}}]}""").append("\n\n")
            }
            // Declare a larger Content-Length and disconnect at end so OkHttp throws IOException mid-stream
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .addHeader("Content-Type", "text/event-stream")
                    .setBody(partialSse)
                    .setHeader("Content-Length", "10000")
                    .setSocketPolicy(SocketPolicy.DISCONNECT_AT_END)
            )

            val engine = AgentEngine(
                clientProvider = { proxy -> OkHttpFactory.clientFor(proxy) },
                toolRegistry = ToolRegistry(emptyList()),
                coalesceIntervalMs = 45L
            )

            val snapshots = engine.runTurn(
                model = testResolvedModel(server.url("/v1").toString(), supportsTools = false),
                history = emptyList(),
                userMessage = "断流恢复测试",
                agentEnabled = false,
                toolToggles = ToolToggles(),
                proxyConfig = ProxyConfig(),
                maxHistoryMessages = 12,
                maxHistoryChars = 16000,
                maxRounds = 5
            ).toList()

            val finalSnapshot = snapshots.last()
            assertFalse(finalSnapshot.isStreaming)
            assertNotNull("Expected terminal error on mid-stream IOException", finalSnapshot.error)
            assertEquals("前半段内容", finalSnapshot.content)
            assertEquals("先思考一步", finalSnapshot.reasoning)
        } finally {
            server.shutdown()
        }
    }
}
