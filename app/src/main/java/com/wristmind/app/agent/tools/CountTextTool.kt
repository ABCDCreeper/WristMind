package com.wristmind.app.agent.tools

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.math.abs

data class TextMetrics(
    val mode: String,
    val primaryCount: Int,
    val cjkChars: Int,
    val nonWhitespaceChars: Int,
    val englishWords: Int,
    val paragraphs: Int,
    val paragraphCounts: List<Int>
)

class CountTextTool : AgentTool {

    override val name: String = TOOL_NAME

    override val description: String =
        "Count exact Chinese characters (for Chinese essays, including punctuation and excluding whitespace) " +
            "or English words (for English essays), plus paragraph breakdown and target-range comparison. " +
            "Always call this before finalizing essays or responses with a word/character count requirement."

    override val parametersSchema: JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("text") {
                put("type", "string")
                put("description", "Exact essay or text content to count, without extra commentary or markdown fences.")
            }
            putJsonObject("mode") {
                put("type", "string")
                putJsonArray("enum") {
                    add(JsonPrimitive(MODE_AUTO))
                    add(JsonPrimitive(MODE_CHINESE))
                    add(JsonPrimitive(MODE_ENGLISH))
                }
                put(
                    "description",
                    "Counting mode: 'auto' (default), 'chinese' (grid-paper character count), or 'english' (word count)."
                )
            }
            putJsonObject("target") {
                put("type", "integer")
                put("description", "Optional target word/character count (e.g. 850 for Chinese essay, 180 for English essay).")
            }
            putJsonObject("tolerance") {
                put("type", "integer")
                put("description", "Optional acceptable +/- deviation around target (default 30 for Chinese, 15 for English).")
            }
        }
        putJsonArray("required") {
            add(JsonPrimitive("text"))
        }
    }

    override suspend fun execute(argumentsJson: JsonObject): ToolExecutionResult {
        val rawText = (argumentsJson["text"]?.takeUnless { it is JsonNull } as? JsonPrimitive)?.contentOrNull
        if (rawText.isNullOrBlank()) {
            return ToolExecutionResult(
                output = "Missing required parameter 'text'",
                isError = true
            )
        }

        val rawMode = (argumentsJson["mode"]?.takeUnless { it is JsonNull } as? JsonPrimitive)
            ?.contentOrNull?.trim()?.lowercase()
        val requestedMode = if (rawMode.isNullOrEmpty()) MODE_AUTO else rawMode
        if (requestedMode !in ALLOWED_MODES) {
            return ToolExecutionResult(
                output = "Invalid mode '$requestedMode' (expected auto, chinese, or english)",
                isError = true
            )
        }

        val target = parseOptionalInt(argumentsJson, "target")
            .getOrElse { return ToolExecutionResult(output = it.message ?: "Invalid 'target'", isError = true) }
        if (target != null && target <= 0) {
            return ToolExecutionResult(output = "Parameter 'target' must be > 0", isError = true)
        }

        val explicitTolerance = parseOptionalInt(argumentsJson, "tolerance")
            .getOrElse { return ToolExecutionResult(output = it.message ?: "Invalid 'tolerance'", isError = true) }
        if (explicitTolerance != null && explicitTolerance < 0) {
            return ToolExecutionResult(output = "Parameter 'tolerance' must be >= 0", isError = true)
        }

        val metrics = analyzeText(rawText, requestedMode)
        val effectiveMode = metrics.mode
        val primaryCount = metrics.primaryCount
        val unitLabel = if (effectiveMode == MODE_CHINESE) "字（含标点，不含空白）" else "words"

        val payload = buildJsonObject {
            put("mode", effectiveMode)
            put("count", primaryCount)
            put("unit", unitLabel)
            put("cjk_chars", metrics.cjkChars)
            put("non_whitespace_chars", metrics.nonWhitespaceChars)
            put("english_words", metrics.englishWords)
            put("paragraphs", metrics.paragraphs)
            put(
                "paragraph_counts",
                buildJsonArray {
                    metrics.paragraphCounts.forEach { add(JsonPrimitive(it)) }
                }
            )
            if (target != null) {
                val tolerance = explicitTolerance ?: if (effectiveMode == MODE_CHINESE) {
                    DEFAULT_CHINESE_TOLERANCE
                } else {
                    DEFAULT_ENGLISH_TOLERANCE
                }
                val delta = primaryCount - target
                val minTarget = target - tolerance
                val maxTarget = target + tolerance
                val status = when {
                    primaryCount < minTarget -> STATUS_UNDER
                    primaryCount > maxTarget -> STATUS_OVER
                    else -> STATUS_ON_TARGET
                }
                val noun = if (effectiveMode == MODE_CHINESE) "字" else "词"
                val hint = when (status) {
                    STATUS_UNDER -> "当前仅 $primaryCount $noun，距离目标 $target $noun 还差 ${abs(delta)} $noun（允许范围 $minTarget~$maxTarget），请扩充论证与细节后再次调用 count_text 核验。"
                    STATUS_OVER -> "当前共 $primaryCount $noun，超出目标 $target $noun 约 ${abs(delta)} $noun（允许范围 $minTarget~$maxTarget），请精简压缩后再次调用 count_text 核验。"
                    else -> "字数符合目标范围（$minTarget~$maxTarget），可直接输出终稿。"
                }
                put("target", target)
                put("tolerance", tolerance)
                put("delta", delta)
                put("status", status)
                put("hint", hint)
            }
        }

        return ToolExecutionResult(output = payload.toString(), isError = false)
    }

    private fun parseOptionalInt(argumentsJson: JsonObject, key: String): Result<Int?> {
        val element = argumentsJson[key]?.takeUnless { it is JsonNull } ?: return Result.success(null)
        val prim = element as? JsonPrimitive
            ?: return Result.failure(IllegalArgumentException("Invalid integer parameter '$key'"))
        val value = prim.intOrNull ?: prim.contentOrNull?.trim()?.toIntOrNull()
            ?: return Result.failure(IllegalArgumentException("Invalid integer parameter '$key'"))
        return Result.success(value)
    }

    companion object {
        const val TOOL_NAME = "count_text"
        const val MODE_AUTO = "auto"
        const val MODE_CHINESE = "chinese"
        const val MODE_ENGLISH = "english"
        private val ALLOWED_MODES = setOf(MODE_AUTO, MODE_CHINESE, MODE_ENGLISH)

        private const val DEFAULT_CHINESE_TOLERANCE = 30
        private const val DEFAULT_ENGLISH_TOLERANCE = 15

        private const val STATUS_UNDER = "under"
        private const val STATUS_OVER = "over"
        private const val STATUS_ON_TARGET = "on_target"

        private val PARAGRAPH_SPLIT_REGEX = Regex("\\n+")
        private val ENGLISH_WORD_REGEX = Regex("[A-Za-z0-9]+(?:['’\\-][A-Za-z0-9]+)*")

        private fun isCjkChar(ch: Char): Boolean =
            ch in '\u4E00'..'\u9FFF' || ch in '\u3400'..'\u4DBF' || ch in '\uF900'..'\uFAFF'

        fun analyzeText(rawText: String, requestedMode: String = MODE_AUTO): TextMetrics {
            val normalized = rawText.replace("\r\n", "\n").replace('\r', '\n')
            val paragraphs = normalized
                .split(PARAGRAPH_SPLIT_REGEX)
                .map { it.trim() }
                .filter { it.isNotEmpty() }

            val cjkChars = normalized.count(::isCjkChar)
            val nonWhitespaceChars = normalized.count { !it.isWhitespace() }
            val englishWords = ENGLISH_WORD_REGEX.findAll(normalized).count()

            val effectiveMode = when (requestedMode) {
                MODE_CHINESE -> MODE_CHINESE
                MODE_ENGLISH -> MODE_ENGLISH
                else -> if (cjkChars > 0 && cjkChars >= englishWords) MODE_CHINESE else MODE_ENGLISH
            }

            val primaryCount = if (effectiveMode == MODE_CHINESE) nonWhitespaceChars else englishWords
            val paragraphCounts = paragraphs.map { paragraph ->
                if (effectiveMode == MODE_CHINESE) {
                    paragraph.count { !it.isWhitespace() }
                } else {
                    ENGLISH_WORD_REGEX.findAll(paragraph).count()
                }
            }

            return TextMetrics(
                mode = effectiveMode,
                primaryCount = primaryCount,
                cjkChars = cjkChars,
                nonWhitespaceChars = nonWhitespaceChars,
                englishWords = englishWords,
                paragraphs = paragraphs.size,
                paragraphCounts = paragraphCounts
            )
        }
    }
}
