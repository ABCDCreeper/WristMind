package com.wristmind.app.agent.tools

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

class CalculateTool(
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default
) : AgentTool {

    override val name: String = TOOL_NAME

    override val description: String =
        "Evaluate an exact mathematical expression or unit conversion. " +
            "Supports +, -, *, /, %, ^, scientific functions (sin, cos, tan, asin, acos, atan, " +
            "sqrt, cbrt, abs, ln, log10, log2, log, exp, floor, ceil, round, deg, rad), " +
            "constants (pi, e, tau, phi), combinatorics (fact, nCr, nPr, gcd, lcm), " +
            "base conversions (toHex, toBin, toOct), and convert(value, fromUnit, toUnit)."

    override val parametersSchema: JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("expression") {
                put("type", "string")
                put("description", "Mathematical expression or convert(value, from, to) call to evaluate.")
            }
            putJsonObject("precision") {
                put("type", "integer")
                put("description", "Significant digits for non-exact results (1-34, default 12).")
            }
        }
        putJsonArray("required") {
            add(JsonPrimitive("expression"))
        }
    }

    override suspend fun execute(argumentsJson: JsonObject): ToolExecutionResult {
        val expressionElement = argumentsJson["expression"]?.takeUnless { it is JsonNull }
        val expression = (expressionElement as? JsonPrimitive)?.contentOrNull?.trim()
        if (expression.isNullOrEmpty()) {
            return ToolExecutionResult(
                output = "Missing required parameter 'expression'",
                isError = true
            )
        }

        val precisionElement = argumentsJson["precision"]?.takeUnless { it is JsonNull }
        val precision = if (precisionElement == null) {
            DEFAULT_PRECISION
        } else {
            val prim = precisionElement as? JsonPrimitive
                ?: return ToolExecutionResult(
                    output = "Invalid integer parameter 'precision'",
                    isError = true
                )
            prim.intOrNull ?: prim.contentOrNull?.toIntOrNull()
                ?: return ToolExecutionResult(
                    output = "Invalid integer parameter 'precision'",
                    isError = true
                )
        }

        val evaluated = withTimeoutOrNull(timeoutMs) {
            withContext(dispatcher) {
                MathEngine.evaluate(expression, precision)
            }
        } ?: return ToolExecutionResult(
            output = "Calculation timed out after ${timeoutMs}ms",
            isError = true
        )

        return evaluated.fold(
            onSuccess = { value -> ToolExecutionResult(output = value, isError = false) },
            onFailure = { err ->
                ToolExecutionResult(
                    output = "Calculation error: ${err.message ?: "Invalid expression"}",
                    isError = true
                )
            }
        )
    }

    companion object {
        const val TOOL_NAME = "calculate"
        const val DEFAULT_TIMEOUT_MS = 1_000L
        const val DEFAULT_PRECISION = 12
    }
}
