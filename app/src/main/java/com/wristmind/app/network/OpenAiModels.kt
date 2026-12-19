package com.wristmind.app.network

import com.wristmind.app.data.chat.ChatWireMessage
import com.wristmind.app.data.config.ResolvedModel
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Normalizes a user-configured OpenAI-compatible base URL into a `/chat/completions` endpoint URL.
 */
fun normalizeChatCompletionsUrl(baseUrl: String): String {
    val raw = baseUrl.trim()
    if (raw.isEmpty()) return ""

    val withScheme = if (raw.contains("://")) {
        raw
    } else {
        val hostPart = extractAuthorityHost(raw).lowercase()
        val isLocalhost = hostPart == "localhost" ||
            hostPart == "127.0.0.1" ||
            hostPart == "::1" ||
            hostPart.endsWith(".localhost")
        val scheme = if (isLocalhost) "http://" else "https://"
        scheme + raw
    }

    val parsed = withScheme.toHttpUrlOrNull()
    if (parsed != null) {
        val normalizedPath = parsed.encodedPath.trimEnd('/')
        val targetPath = when {
            normalizedPath.endsWith("/chat/completions") -> normalizedPath
            normalizedPath.isEmpty() -> "/v1/chat/completions"
            else -> "$normalizedPath/chat/completions"
        }
        return if (targetPath == parsed.encodedPath) {
            parsed.toString()
        } else {
            parsed.newBuilder()
                .encodedPath(targetPath)
                .build()
                .toString()
        }
    }

    val trimmed = withScheme.trimEnd('/')
    return when {
        trimmed.endsWith("/chat/completions") -> trimmed
        !trimmed.substringAfter("://", "").contains('/') -> "$trimmed/v1/chat/completions"
        else -> "$trimmed/chat/completions"
    }
}

/**
 * Normalizes a user-configured OpenAI-compatible base URL into a `/models` endpoint URL.
 */
fun normalizeModelsUrl(baseUrl: String): String {
    val raw = baseUrl.trim()
    if (raw.isEmpty()) return ""

    val withScheme = if (raw.contains("://")) {
        raw
    } else {
        val hostPart = extractAuthorityHost(raw).lowercase()
        val isLocalhost = hostPart == "localhost" ||
            hostPart == "127.0.0.1" ||
            hostPart == "::1" ||
            hostPart.endsWith(".localhost")
        val scheme = if (isLocalhost) "http://" else "https://"
        scheme + raw
    }

    val parsed = withScheme.toHttpUrlOrNull()
    if (parsed != null) {
        val normalizedPath = parsed.encodedPath.trimEnd('/')
        val targetPath = when {
            normalizedPath.endsWith("/chat/completions") ->
                normalizedPath.removeSuffix("/chat/completions") + "/models"
            normalizedPath.endsWith("/models") -> normalizedPath
            normalizedPath.isEmpty() -> "/v1/models"
            else -> "$normalizedPath/models"
        }
        return if (targetPath == parsed.encodedPath) {
            parsed.toString()
        } else {
            parsed.newBuilder()
                .encodedPath(targetPath)
                .build()
                .toString()
        }
    }

    val trimmed = withScheme.trimEnd('/')
    return when {
        trimmed.endsWith("/chat/completions") -> trimmed.removeSuffix("/chat/completions") + "/models"
        trimmed.endsWith("/models") -> trimmed
        !trimmed.substringAfter("://", "").contains('/') -> "$trimmed/v1/models"
        else -> "$trimmed/models"
    }
}

private fun extractAuthorityHost(raw: String): String {
    val authority = raw.substringBefore('/').substringBefore('?').substringBefore('#')
    val withoutUserInfo = authority.substringAfterLast('@')
    return if (withoutUserInfo.startsWith("[")) {
        withoutUserInfo.substringAfter('[').substringBefore(']')
    } else {
        withoutUserInfo.substringBefore(':')
    }
}

@Serializable
data class OpenAiToolFunction(
    val name: String,
    val arguments: String
)

@Serializable
data class OpenAiToolCall(
    val id: String,
    val type: String = "function",
    val function: OpenAiToolFunction
)

@Serializable
internal data class OpenAiStreamChunk(
    val choices: List<OpenAiStreamChoice>? = null,
    val error: OpenAiErrorPayload? = null
)

@Serializable
internal data class OpenAiStreamChoice(
    val index: Int = 0,
    val delta: OpenAiStreamDelta? = null,
    val message: OpenAiStreamDelta? = null,
    @SerialName("finish_reason")
    val finishReason: String? = null
)

@Serializable
internal data class OpenAiStreamDelta(
    val role: String? = null,
    val content: String? = null,
    @SerialName("reasoning_content")
    val reasoningContent: String? = null,
    val reasoning: String? = null,
    @SerialName("tool_calls")
    val toolCalls: List<OpenAiToolCallDelta>? = null
)

@Serializable
internal data class OpenAiToolCallDelta(
    val index: Int? = null,
    val id: String? = null,
    val type: String? = null,
    val function: OpenAiToolFunctionDelta? = null
)

@Serializable
internal data class OpenAiToolFunctionDelta(
    val name: String? = null,
    val arguments: String? = null
)

@Serializable
internal data class OpenAiErrorEnvelope(
    val error: OpenAiErrorPayload? = null,
    val message: String? = null
)

@Serializable
internal data class OpenAiErrorPayload(
    val message: String? = null,
    val type: String? = null,
    val code: JsonElement? = null
)

object OpenAiProtocol {
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun buildChatCompletionsPayload(
        model: ResolvedModel,
        messages: List<ChatWireMessage>,
        tools: JsonArray? = null,
        stream: Boolean = true,
        maxTokensOverride: Int? = null
    ): JsonObject = buildJsonObject {
        put("model", model.model.modelId)
        putJsonArray("messages") {
            for (msg in messages) {
                add(wireMessageToJson(msg))
            }
        }
        put("stream", stream)
        put("temperature", JsonPrimitive(model.model.temperature))
        val maxTokens = maxTokensOverride ?: model.model.maxTokens
        if (maxTokens > 0) {
            put("max_tokens", maxTokens)
        }
        if (tools != null && tools.isNotEmpty()) {
            put("tools", tools)
        }
    }

    private fun wireMessageToJson(msg: ChatWireMessage): JsonObject = buildJsonObject {
        put("role", msg.role)
        if (msg.content != null) {
            put("content", msg.content)
        } else if (msg.toolCallsJson == null) {
            put("content", "")
        }
        if (msg.toolCallsJson != null) {
            val parsedCalls = runCatching {
                json.parseToJsonElement(msg.toolCallsJson)
            }.getOrNull()
            if (parsedCalls != null) {
                put("tool_calls", parsedCalls)
            }
        }
        if (msg.toolCallId != null) {
            put("tool_call_id", msg.toolCallId)
        }
        if (msg.name != null) {
            put("name", msg.name)
        }
    }

    fun extractErrorMessage(statusCode: Int, rawBody: String): String {
        val trimmed = rawBody.trim()
        if (trimmed.isNotEmpty()) {
            val parsed = runCatching {
                json.decodeFromString(OpenAiErrorEnvelope.serializer(), trimmed)
            }.getOrNull()
            val msg = parsed?.error?.message?.takeIf { it.isNotBlank() }
                ?: parsed?.message?.takeIf { it.isNotBlank() }
            if (msg != null) {
                return "HTTP $statusCode: $msg"
            }
        }
        val snippet = trimmed.take(200)
        return if (snippet.isNotEmpty()) "HTTP $statusCode: $snippet" else "HTTP $statusCode"
    }
}
