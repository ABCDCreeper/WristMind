package com.wristmind.app.agent

import com.wristmind.app.agent.tools.ToolRegistry
import com.wristmind.app.data.chat.ChatWireMessage
import com.wristmind.app.data.chat.ContextWindowBuilder
import com.wristmind.app.data.config.ProxyConfig
import com.wristmind.app.data.config.ResolvedModel
import com.wristmind.app.data.config.ToolToggles
import com.wristmind.app.data.db.MessageEntity
import com.wristmind.app.network.OpenAiProtocol
import com.wristmind.app.network.OpenAiToolCall
import com.wristmind.app.network.SseParseResult
import com.wristmind.app.network.SseStreamParser
import com.wristmind.app.network.normalizeChatCompletionsUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import okio.Buffer
import java.io.IOException
import java.util.concurrent.TimeUnit

enum class ToolCallStatus {
    RUNNING,
    DONE,
    ERROR
}

data class ToolCallTrace(
    val id: String,
    val name: String,
    val arguments: String,
    val status: ToolCallStatus,
    val resultPreview: String? = null
)

data class TurnSnapshot(
    val content: String,
    val reasoning: String,
    val toolCalls: List<ToolCallTrace>,
    val isStreaming: Boolean,
    val notice: String? = null,
    val error: String? = null
)

/**
 * Executes a ReAct conversational turn against an OpenAI-compatible `/chat/completions`
 * endpoint with 45ms UI snapshot coalescing, concurrent tool execution, HTTP 400 tool fallback,
 * and immediate OkHttp call cancellation.
 */
class AgentEngine(
    private val clientProvider: (ProxyConfig) -> OkHttpClient,
    private val toolRegistry: ToolRegistry,
    private val coalesceIntervalMs: Long = 45L
) {
    private sealed interface RoundOutcome {
        data class Completed(val result: SseParseResult) : RoundOutcome
        data class UnsupportedTools400(val errorMessage: String) : RoundOutcome
        data class HttpError(val errorMessage: String) : RoundOutcome
    }

    fun runTurn(
        model: ResolvedModel,
        history: List<MessageEntity>,
        userMessage: String,
        agentEnabled: Boolean,
        toolToggles: ToolToggles,
        proxyConfig: ProxyConfig,
        maxHistoryMessages: Int,
        maxHistoryChars: Int,
        maxRounds: Int
    ): Flow<TurnSnapshot> = channelFlow {
        val emitMutex = Mutex()
        val parserLock = Any()

        val completedContent = StringBuilder()
        val completedReasoning = StringBuilder()
        val turnToolCalls = mutableListOf<ToolCallTrace>()
        var currentNotice: String? = null
        var lastSentSnapshot: TurnSnapshot? = null
        var pendingParser: SseStreamParser? = null
        var flushJob: Job? = null
        var isRoundReadingActive = false
        var lastDeltaEmitNs = 0L

        val coalesceIntervalNs = TimeUnit.MILLISECONDS.toNanos(coalesceIntervalMs.coerceAtLeast(0L))

        fun buildSnapshotLocked(isStreaming: Boolean, error: String? = null): TurnSnapshot {
            val (liveContent, liveReasoning) = synchronized(parserLock) {
                val snap = pendingParser?.snapshot()
                (snap?.content ?: "") to (snap?.reasoning ?: "")
            }
            return TurnSnapshot(
                content = joinSegments(completedContent, liveContent),
                reasoning = joinSegments(completedReasoning, liveReasoning),
                toolCalls = turnToolCalls.toList(),
                isStreaming = isStreaming,
                notice = currentNotice,
                error = error
            )
        }

        suspend fun sendIfChangedLocked(snapshot: TurnSnapshot): Boolean {
            if (snapshot == lastSentSnapshot) return false
            lastSentSnapshot = snapshot
            send(snapshot)
            return true
        }

        suspend fun flushImmediate(isStreaming: Boolean, error: String? = null) {
            emitMutex.withLock {
                flushJob?.cancel()
                flushJob = null
                sendIfChangedLocked(buildSnapshotLocked(isStreaming = isStreaming, error = error))
            }
        }

        suspend fun scheduleCoalescedEmit(scope: CoroutineScope) {
            emitMutex.withLock {
                if (!isRoundReadingActive) return@withLock
                val nowNs = System.nanoTime()
                val elapsedNs = nowNs - lastDeltaEmitNs
                if (lastDeltaEmitNs == 0L || elapsedNs >= coalesceIntervalNs) {
                    flushJob?.cancel()
                    flushJob = null
                    sendIfChangedLocked(buildSnapshotLocked(isStreaming = true))
                    lastDeltaEmitNs = nowNs
                } else if (flushJob == null || !flushJob!!.isActive) {
                    val remainingMs = TimeUnit.NANOSECONDS.toMillis(coalesceIntervalNs - elapsedNs)
                        .coerceAtLeast(1L)
                    flushJob = scope.launch {
                        delay(remainingMs)
                        emitMutex.withLock {
                            flushJob = null
                            if (!isRoundReadingActive) return@withLock
                            if (sendIfChangedLocked(buildSnapshotLocked(isStreaming = true))) {
                                lastDeltaEmitNs = System.nanoTime()
                            }
                        }
                    }
                }
            }
        }

        try {
            val endpointUrl = normalizeChatCompletionsUrl(model.provider.baseUrl)
            if (endpointUrl.isBlank()) {
                flushImmediate(isStreaming = false, error = "请先配置有效的模型接口地址")
                return@channelFlow
            }
            if (model.model.modelId.isBlank()) {
                flushImmediate(isStreaming = false, error = "请先选择或配置有效的模型 ID")
                return@channelFlow
            }

            val client = clientProvider(proxyConfig)
            val enabledToolsJson = if (agentEnabled && model.model.supportsTools) {
                toolRegistry.openAiToolsJson(toolToggles)
            } else {
                JsonArray(emptyList())
            }
            var toolsEnabledForTurn = agentEnabled && model.model.supportsTools && enabledToolsJson.isNotEmpty()
            var retriedWithoutTools = false

            val activeTurnMessages = mutableListOf(
                ChatWireMessage(
                    role = ContextWindowBuilder.ROLE_USER,
                    content = userMessage
                )
            )

            flushImmediate(isStreaming = true)

            val effectiveMaxRounds = maxRounds.coerceAtLeast(1)
            for (round in 1..effectiveMaxRounds) {
                currentCoroutineContext().ensureActive()

                val wireMessages = ContextWindowBuilder.buildHistoryMessages(
                    resolvedModel = model,
                    persisted = history,
                    activeTurnMessages = activeTurnMessages,
                    maxHistoryMessages = maxHistoryMessages,
                    maxHistoryChars = maxHistoryChars
                )

                var roundOutcome: RoundOutcome
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val toolsForRequest = if (toolsEnabledForTurn) enabledToolsJson else null
                    val parser = SseStreamParser()

                    emitMutex.withLock {
                        synchronized(parserLock) {
                            pendingParser = parser
                        }
                        lastDeltaEmitNs = 0L
                        isRoundReadingActive = true
                    }

                    roundOutcome = try {
                        executeStreamingRound(
                            client = client,
                            endpointUrl = endpointUrl,
                            apiKey = model.provider.apiKey,
                            model = model,
                            messages = wireMessages,
                            tools = toolsForRequest,
                            parser = parser,
                            parserLock = parserLock,
                            onVisibleDelta = { scheduleCoalescedEmit(this) }
                        )
                    } finally {
                        emitMutex.withLock {
                            isRoundReadingActive = false
                            flushJob?.cancel()
                            flushJob = null
                        }
                    }

                    if (roundOutcome is RoundOutcome.UnsupportedTools400 &&
                        toolsEnabledForTurn &&
                        !retriedWithoutTools
                    ) {
                        toolsEnabledForTurn = false
                        retriedWithoutTools = true
                        emitMutex.withLock {
                            synchronized(parserLock) {
                                pendingParser = null
                            }
                            currentNotice = NOTICE_TOOLS_UNSUPPORTED
                            sendIfChangedLocked(buildSnapshotLocked(isStreaming = true))
                        }
                        continue
                    }
                    break
                }

                when (roundOutcome) {
                    is RoundOutcome.UnsupportedTools400 -> {
                        emitMutex.withLock {
                            synchronized(parserLock) { pendingParser = null }
                            sendIfChangedLocked(
                                buildSnapshotLocked(
                                    isStreaming = false,
                                    error = roundOutcome.errorMessage
                                )
                            )
                        }
                        return@channelFlow
                    }

                    is RoundOutcome.HttpError -> {
                        emitMutex.withLock {
                            synchronized(parserLock) { pendingParser = null }
                            sendIfChangedLocked(
                                buildSnapshotLocked(
                                    isStreaming = false,
                                    error = roundOutcome.errorMessage
                                )
                            )
                        }
                        return@channelFlow
                    }

                    is RoundOutcome.Completed -> {
                        val roundResult = roundOutcome.result
                        emitMutex.withLock {
                            appendSegment(completedContent, roundResult.content)
                            appendSegment(completedReasoning, roundResult.reasoning)
                            synchronized(parserLock) {
                                pendingParser = null
                            }
                        }

                        if (!roundResult.errorMessage.isNullOrBlank()) {
                            flushImmediate(isStreaming = false, error = roundResult.errorMessage)
                            return@channelFlow
                        }

                        val roundToolCalls = roundResult.toolCalls
                        if (roundToolCalls.isEmpty() || !toolsEnabledForTurn) {
                            flushImmediate(isStreaming = false)
                            return@channelFlow
                        }

                        val serializedCalls = OpenAiProtocol.json.encodeToString(
                            ListSerializer(OpenAiToolCall.serializer()),
                            roundToolCalls
                        )
                        activeTurnMessages.add(
                            ChatWireMessage(
                                role = ContextWindowBuilder.ROLE_ASSISTANT,
                                content = roundResult.content.takeIf { it.isNotEmpty() },
                                toolCallsJson = serializedCalls
                            )
                        )

                        val traceStartIndex: Int
                        emitMutex.withLock {
                            traceStartIndex = turnToolCalls.size
                            for (call in roundToolCalls) {
                                turnToolCalls.add(
                                    ToolCallTrace(
                                        id = call.id,
                                        name = call.function.name,
                                        arguments = call.function.arguments,
                                        status = ToolCallStatus.RUNNING
                                    )
                                )
                            }
                            sendIfChangedLocked(buildSnapshotLocked(isStreaming = true))
                        }

                        val toolResults = coroutineScope {
                            roundToolCalls.mapIndexed { offset, call ->
                                async {
                                    val result = toolRegistry.execute(
                                        name = call.function.name,
                                        rawArguments = call.function.arguments
                                    )
                                    emitMutex.withLock {
                                        val traceIdx = traceStartIndex + offset
                                        val existing = turnToolCalls[traceIdx]
                                        turnToolCalls[traceIdx] = existing.copy(
                                            status = if (result.isError) ToolCallStatus.ERROR else ToolCallStatus.DONE,
                                            resultPreview = buildResultPreview(result.output)
                                        )
                                        sendIfChangedLocked(buildSnapshotLocked(isStreaming = true))
                                    }
                                    call to result
                                }
                            }.awaitAll()
                        }

                        for ((call, result) in toolResults) {
                            activeTurnMessages.add(
                                ChatWireMessage(
                                    role = ContextWindowBuilder.ROLE_TOOL,
                                    content = result.output,
                                    toolCallId = call.id,
                                    name = call.function.name
                                )
                            )
                        }

                        if (round >= effectiveMaxRounds) {
                            emitMutex.withLock {
                                currentNotice = "已达到最大工具调用轮数上限 ($effectiveMaxRounds 轮)"
                                sendIfChangedLocked(buildSnapshotLocked(isStreaming = false))
                            }
                            return@channelFlow
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            flushImmediate(
                isStreaming = false,
                error = e.message?.takeIf { it.isNotBlank() } ?: (e::class.simpleName ?: "请求失败")
            )
        } finally {
            flushJob?.cancel()
            isRoundReadingActive = false
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun executeStreamingRound(
        client: OkHttpClient,
        endpointUrl: String,
        apiKey: String,
        model: ResolvedModel,
        messages: List<ChatWireMessage>,
        tools: JsonArray?,
        parser: SseStreamParser,
        parserLock: Any,
        onVisibleDelta: suspend () -> Unit
    ): RoundOutcome {
        currentCoroutineContext().ensureActive()

        val payloadJson = OpenAiProtocol.buildChatCompletionsPayload(
            model = model,
            messages = messages,
            tools = tools,
            stream = true
        ).toString()

        val requestBuilder = Request.Builder()
            .url(endpointUrl)
            .header("Accept", "text/event-stream")
            .post(payloadJson.toRequestBody(JSON_MEDIA_TYPE))

        val trimmedKey = apiKey.trim()
        if (trimmedKey.isNotEmpty()) {
            requestBuilder.header("Authorization", "Bearer $trimmedKey")
        }

        val call = client.newCall(requestBuilder.build())
        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { call.cancel() }

        return try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    val errorBody = response.body?.readBoundedUtf8(MAX_ERROR_BODY_BYTES) ?: ""
                    val formatted = OpenAiProtocol.extractErrorMessage(response.code, errorBody)
                    return if (tools != null && isUnsupportedToolsError(response.code, errorBody)) {
                        RoundOutcome.UnsupportedTools400(formatted)
                    } else {
                        RoundOutcome.HttpError(formatted)
                    }
                }

                val body = response.body
                    ?: return RoundOutcome.HttpError("模型返回空响应体")

                val contentType = response.header("Content-Type")?.lowercase().orEmpty()
                val isNonStreamingJson = contentType.contains("application/json") &&
                    !contentType.contains("text/event-stream")

                if (isNonStreamingJson) {
                    val rawJson = body.readBoundedUtf8(MAX_NON_STREAM_BODY_BYTES)
                    val finalResult = synchronized(parserLock) {
                        parser.feedNonStreamingJson(rawJson)
                        parser.finish()
                    }
                    return RoundOutcome.Completed(finalResult)
                }

                val source = body.source()
                while (!parser.isDone && !parser.hasError) {
                    currentCoroutineContext().ensureActive()
                    val line = source.readUtf8Line() ?: break
                    val changed = synchronized(parserLock) {
                        parser.feedLine(line)
                    }
                    if (changed) {
                        onVisibleDelta()
                    }
                }

                val finalResult = synchronized(parserLock) {
                    parser.finish()
                }
                RoundOutcome.Completed(finalResult)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            RoundOutcome.HttpError(e.message?.takeIf { it.isNotBlank() } ?: "网络请求失败")
        } finally {
            cancelHandle?.dispose()
            if (currentCoroutineContext()[Job]?.isCancelled == true) {
                call.cancel()
            }
        }
    }

    private fun isUnsupportedToolsError(statusCode: Int, rawBody: String): Boolean {
        if (statusCode != 400) return false
        val lower = rawBody.lowercase()
        val mentionsTools = lower.contains("tool") || lower.contains("function")
        val mentionsUnsupported = lower.contains("support") ||
            lower.contains("unknown") ||
            lower.contains("unrecognized") ||
            lower.contains("invalid") ||
            lower.contains("unexpected") ||
            lower.contains("not allowed") ||
            lower.contains("disabled") ||
            lower.contains("extra")
        return mentionsTools && mentionsUnsupported
    }

    private fun ResponseBody.readBoundedUtf8(maxBytes: Long): String {
        val source = source()
        val buffer = Buffer()
        var total = 0L
        while (total < maxBytes) {
            val toRead = minOf(8_192L, maxBytes - total)
            val read = source.read(buffer, toRead)
            if (read == -1L) break
            total += read
        }
        return buffer.readUtf8()
    }

    private fun joinSegments(completed: StringBuilder, live: String): String {
        if (live.isEmpty()) return completed.toString()
        if (completed.isEmpty()) return live
        return completed.toString() + separatorBetween(completed, live) + live
    }

    private fun appendSegment(target: StringBuilder, segment: String) {
        if (segment.isEmpty()) return
        if (target.isNotEmpty()) {
            target.append(separatorBetween(target, segment))
        }
        target.append(segment)
    }

    private fun separatorBetween(prefix: CharSequence, suffix: String): String = when {
        prefix.endsWith("\n\n") || suffix.startsWith("\n\n") -> ""
        prefix.endsWith('\n') || suffix.startsWith('\n') -> "\n"
        else -> "\n\n"
    }

    private fun buildResultPreview(output: String): String {
        val trimmed = output.trim()
        return if (trimmed.length <= MAX_TOOL_PREVIEW_CHARS) {
            trimmed
        } else {
            trimmed.take(MAX_TOOL_PREVIEW_CHARS) + "…"
        }
    }

    private companion object {
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        const val MAX_ERROR_BODY_BYTES = 32_768L
        const val MAX_NON_STREAM_BODY_BYTES = 262_144L
        const val MAX_TOOL_PREVIEW_CHARS = 1_500
        const val NOTICE_TOOLS_UNSUPPORTED = "当前模型不支持工具调用，已自动切换为纯对话模式"
    }
}
