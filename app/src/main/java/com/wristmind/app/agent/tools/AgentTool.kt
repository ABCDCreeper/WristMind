package com.wristmind.app.agent.tools

import com.wristmind.app.data.config.SearchConfig
import com.wristmind.app.data.config.ToolToggles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer

data class ToolExecutionResult(
    val output: String,
    val isError: Boolean = false
)

interface AgentTool {
    val name: String
    val description: String
    val parametersSchema: JsonObject

    suspend fun execute(argumentsJson: JsonObject): ToolExecutionResult
}

class ToolRegistry(
    private val tools: Map<String, AgentTool>
) {
    constructor(tools: List<AgentTool>) : this(tools.associateBy { it.name })

    private val json = Json { ignoreUnknownKeys = true }

    fun openAiToolsJson(toggles: ToolToggles): JsonArray = buildJsonArray {
        tools.values
            .filter { isToolEnabled(it.name, toggles) }
            .forEach { tool ->
                add(
                    buildJsonObject {
                        put("type", "function")
                        put(
                            "function",
                            buildJsonObject {
                                put("name", tool.name)
                                put("description", tool.description)
                                put("parameters", tool.parametersSchema)
                            }
                        )
                    }
                )
            }
    }

    suspend fun execute(name: String, rawArguments: String): ToolExecutionResult {
        val tool = tools[name]
            ?: return ToolExecutionResult(output = "Unknown tool: $name", isError = true)

        val argumentsJson = parseArguments(name, rawArguments)
            .getOrElse { err ->
                return ToolExecutionResult(
                    output = err.message ?: "Invalid arguments for tool '$name'",
                    isError = true
                )
            }

        return try {
            tool.execute(argumentsJson)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ToolExecutionResult(
                output = "Tool '$name' failed: ${e.message ?: e::class.simpleName}",
                isError = true
            )
        }
    }

    private fun parseArguments(name: String, rawArguments: String): Result<JsonObject> = runCatching {
        val trimmed = rawArguments.trim()
        if (trimmed.isEmpty()) {
            return@runCatching JsonObject(emptyMap())
        }
        val element = json.parseToJsonElement(trimmed)
        when (element) {
            is JsonObject -> element
            is JsonNull -> JsonObject(emptyMap())
            else -> throw IllegalArgumentException(
                "Arguments for '$name' must be a JSON object"
            )
        }
    }

    private fun isToolEnabled(name: String, toggles: ToolToggles): Boolean = when (name) {
        WebSearchTool.TOOL_NAME -> toggles.webSearch
        CalculateTool.TOOL_NAME -> toggles.calculate
        CountTextTool.TOOL_NAME -> toggles.countText
        FetchWebpageTool.TOOL_NAME -> toggles.fetchWebpage
        TimeTool.TOOL_NAME -> toggles.getCurrentTime
        else -> true
    }

    companion object {
        fun createDefault(
            clientProvider: () -> OkHttpClient,
            searchConfigProvider: () -> SearchConfig
        ): ToolRegistry = ToolRegistry(
            listOf(
                WebSearchTool(
                    clientProvider = clientProvider,
                    searchConfigProvider = searchConfigProvider
                ),
                CalculateTool(),
                CountTextTool(),
                FetchWebpageTool(clientProvider = clientProvider),
                TimeTool()
            )
        )
    }
}

/**
 * Executes an OkHttp [Request] while ensuring coroutine cancellation immediately cancels the
 * underlying network call even during response body streaming.
 */
internal suspend inline fun <T> OkHttpClient.executeCancellable(
    request: Request,
    crossinline block: (Response) -> T
): T {
    currentCoroutineContext().ensureActive()
    val call = newCall(request)
    val handle = currentCoroutineContext()[Job]?.invokeOnCompletion { call.cancel() }
    return try {
        call.execute().use { response ->
            block(response)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        currentCoroutineContext().ensureActive()
        throw e
    } finally {
        handle?.dispose()
    }
}

private const val BOUNDED_READ_CHUNK_BYTES = 8_192L

/**
 * Reads at most [maxBytes] from this [ResponseBody] without probing beyond [maxBytes].
 */
internal fun ResponseBody.readBoundedBytes(maxBytes: Long): ByteArray {
    if (maxBytes <= 0L) return ByteArray(0)
    val source = source()
    val buffer = Buffer()
    var totalRead = 0L
    while (totalRead < maxBytes) {
        val toRead = minOf(BOUNDED_READ_CHUNK_BYTES, maxBytes - totalRead)
        val read = source.read(buffer, toRead)
        if (read == -1L) break
        totalRead += read
    }
    return buffer.readByteArray()
}
