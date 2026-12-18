package com.wristmind.app.network

enum class ThinkParserState {
    OUTSIDE,
    MAYBE_OPEN,
    INSIDE_THINK,
    MAYBE_CLOSE
}

data class SseParseResult(
    val content: String,
    val reasoning: String,
    val toolCalls: List<OpenAiToolCall>,
    val finishReason: String? = null,
    val errorMessage: String? = null,
    val isDone: Boolean = false
)

/**
 * Stateful OpenAI SSE stream parser with an explicit `<think>` / `</think>` cross-chunk state
 * machine and index-based `tool_calls` delta accumulation.
 */
class SseStreamParser {

    private class MutableToolCall(
        var id: String = "",
        var type: String = "function",
        var name: String = "",
        val arguments: StringBuilder = StringBuilder()
    )

    private val contentBuilder = StringBuilder()
    private val reasoningBuilder = StringBuilder()
    private val tagBuffer = StringBuilder()
    private var tagState = ThinkParserState.OUTSIDE

    private val toolCallsByIndex = sortedMapOf<Int, MutableToolCall>()
    private var finishReason: String? = null
    private var errorMessage: String? = null
    private var done = false
    private var finished = false
    private var sawAnyDataLine = false

    val isDone: Boolean
        get() = done

    val hasError: Boolean
        get() = errorMessage != null

    /**
     * Consumes one SSE line (without line terminator) and returns true if visible [content] or
     * [reasoning] changed as a result.
     */
    fun feedLine(line: String): Boolean {
        if (done || finished) return false
        if (line.isEmpty() || line.startsWith(":")) return false

        val prevContentLen = contentBuilder.length
        val prevReasoningLen = reasoningBuilder.length

        if (line.startsWith(DATA_PREFIX)) {
            sawAnyDataLine = true
            val afterPrefix = line.substring(DATA_PREFIX.length)
            val payload = (if (afterPrefix.startsWith(' ')) afterPrefix.substring(1) else afterPrefix).trim()
            if (payload.isEmpty()) return false
            if (payload == DONE_SENTINEL) {
                done = true
                return false
            }
            parseJsonPayload(payload)
        } else if (!sawAnyDataLine && line.trimStart().startsWith('{')) {
            parseJsonPayload(line.trim())
        }

        return contentBuilder.length != prevContentLen || reasoningBuilder.length != prevReasoningLen
    }

    /**
     * Parses a complete non-streaming JSON response (when an endpoint ignores `stream: true`).
     */
    fun feedNonStreamingJson(rawJson: String) {
        if (done || finished) return
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return
        parseJsonPayload(trimmed)
        done = true
    }

    /**
     * Feeds a raw content text chunk directly through the `<think>` state machine.
     */
    fun feedContentChunk(chunk: String) {
        for (ch in chunk) {
            processContentChar(ch)
        }
    }

    /**
     * Flushes any buffered partial tag prefix at stream completion and returns the final result.
     */
    fun finish(): SseParseResult {
        if (!finished) {
            finished = true
            when (tagState) {
                ThinkParserState.MAYBE_OPEN -> {
                    contentBuilder.append(tagBuffer)
                    tagBuffer.setLength(0)
                    tagState = ThinkParserState.OUTSIDE
                }
                ThinkParserState.MAYBE_CLOSE -> {
                    reasoningBuilder.append(tagBuffer)
                    tagBuffer.setLength(0)
                    tagState = ThinkParserState.INSIDE_THINK
                }
                ThinkParserState.OUTSIDE, ThinkParserState.INSIDE_THINK -> Unit
            }
            done = true
        }
        return snapshot()
    }

    fun snapshot(): SseParseResult {
        val calls = toolCallsByIndex.entries.map { (idx, acc) ->
            OpenAiToolCall(
                id = acc.id.ifBlank { "call_$idx" },
                type = acc.type.ifBlank { "function" },
                function = OpenAiToolFunction(
                    name = acc.name,
                    arguments = acc.arguments.toString()
                )
            )
        }
        return SseParseResult(
            content = contentBuilder.toString(),
            reasoning = reasoningBuilder.toString(),
            toolCalls = calls,
            finishReason = finishReason,
            errorMessage = errorMessage,
            isDone = done
        )
    }

    private fun parseJsonPayload(payload: String) {
        val chunk = runCatching {
            OpenAiProtocol.json.decodeFromString(OpenAiStreamChunk.serializer(), payload)
        }.getOrNull() ?: return

        val err = chunk.error
        if (err != null) {
            errorMessage = err.message?.takeIf { it.isNotBlank() }
                ?: err.type?.takeIf { it.isNotBlank() }
                ?: "模型接口返回错误"
            return
        }

        val choice = chunk.choices?.firstOrNull() ?: return
        if (choice.finishReason != null) {
            finishReason = choice.finishReason
        }
        val delta = choice.delta ?: choice.message ?: return

        val reasoningDelta = delta.reasoningContent?.takeIf { it.isNotEmpty() } ?: delta.reasoning
        if (!reasoningDelta.isNullOrEmpty()) {
            reasoningBuilder.append(reasoningDelta)
        }
        val contentDelta = delta.content
        if (!contentDelta.isNullOrEmpty()) {
            feedContentChunk(contentDelta)
        }
        delta.toolCalls?.forEachIndexed { positionalIdx, tcDelta ->
            mergeToolCallDelta(tcDelta, positionalIdx)
        }
    }

    private fun mergeToolCallDelta(tcDelta: OpenAiToolCallDelta, positionalIdx: Int) {
        var index = tcDelta.index ?: positionalIdx
        if (tcDelta.index == null) {
            val incomingId = tcDelta.id
            if (!incomingId.isNullOrEmpty()) {
                val existing = toolCallsByIndex[index]
                if (existing != null && existing.id.isNotEmpty() && existing.id != incomingId) {
                    index = (toolCallsByIndex.keys.maxOrNull() ?: 0) + 1
                }
            } else if (toolCallsByIndex.isNotEmpty()) {
                index = toolCallsByIndex.keys.last()
            }
        }

        val acc = toolCallsByIndex.getOrPut(index) { MutableToolCall() }
        val incomingId = tcDelta.id
        if (!incomingId.isNullOrEmpty() && acc.id.isEmpty()) {
            acc.id = incomingId
        }
        val incomingType = tcDelta.type
        if (!incomingType.isNullOrEmpty()) {
            acc.type = incomingType
        }
        val incomingName = tcDelta.function?.name
        if (!incomingName.isNullOrEmpty()) {
            if (acc.name.isEmpty()) {
                acc.name = incomingName
            } else if (incomingName != acc.name) {
                acc.name += incomingName
            }
        }
        val incomingArgs = tcDelta.function?.arguments
        if (!incomingArgs.isNullOrEmpty()) {
            acc.arguments.append(incomingArgs)
        }
    }

    private fun processContentChar(ch: Char) {
        when (tagState) {
            ThinkParserState.OUTSIDE -> {
                if (ch == '<') {
                    tagBuffer.setLength(0)
                    tagBuffer.append(ch)
                    tagState = ThinkParserState.MAYBE_OPEN
                } else {
                    contentBuilder.append(ch)
                }
            }

            ThinkParserState.MAYBE_OPEN -> {
                val nextLen = tagBuffer.length + 1
                if (nextLen <= OPEN_TAG.length && OPEN_TAG[tagBuffer.length] == ch) {
                    tagBuffer.append(ch)
                    if (tagBuffer.length == OPEN_TAG.length) {
                        tagBuffer.setLength(0)
                        tagState = ThinkParserState.INSIDE_THINK
                    }
                } else {
                    contentBuilder.append(tagBuffer)
                    tagBuffer.setLength(0)
                    tagState = ThinkParserState.OUTSIDE
                    processContentChar(ch)
                }
            }

            ThinkParserState.INSIDE_THINK -> {
                if (ch == '<') {
                    tagBuffer.setLength(0)
                    tagBuffer.append(ch)
                    tagState = ThinkParserState.MAYBE_CLOSE
                } else {
                    reasoningBuilder.append(ch)
                }
            }

            ThinkParserState.MAYBE_CLOSE -> {
                val nextLen = tagBuffer.length + 1
                if (nextLen <= CLOSE_TAG.length && CLOSE_TAG[tagBuffer.length] == ch) {
                    tagBuffer.append(ch)
                    if (tagBuffer.length == CLOSE_TAG.length) {
                        tagBuffer.setLength(0)
                        tagState = ThinkParserState.OUTSIDE
                    }
                } else {
                    reasoningBuilder.append(tagBuffer)
                    tagBuffer.setLength(0)
                    tagState = ThinkParserState.INSIDE_THINK
                    processContentChar(ch)
                }
            }
        }
    }

    private companion object {
        const val DATA_PREFIX = "data:"
        const val DONE_SENTINEL = "[DONE]"
        const val OPEN_TAG = "<think>"
        const val CLOSE_TAG = "</think>"
    }
}
