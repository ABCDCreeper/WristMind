package com.wristmind.app.agent.tools

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.time.Clock
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

class TimeTool(
    private val clock: Clock = Clock.systemDefaultZone()
) : AgentTool {

    override val name: String = TOOL_NAME

    override val description: String =
        "Get the current local date, time, weekday, and timezone from the watch."

    override val parametersSchema: JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {}
        putJsonArray("required") {}
    }

    override suspend fun execute(argumentsJson: JsonObject): ToolExecutionResult {
        val now = ZonedDateTime.now(clock)
        val payload = buildJsonObject {
            put("iso8601", now.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
            put("date", now.toLocalDate().toString())
            put("time", now.toLocalTime().withNano(0).toString())
            put("weekday", now.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH))
            put("timezone", now.zone.id)
            put("utcOffset", now.offset.id)
            put("epochMillis", now.toInstant().toEpochMilli())
        }
        return ToolExecutionResult(output = payload.toString(), isError = false)
    }

    companion object {
        const val TOOL_NAME = "get_current_time"
    }
}
