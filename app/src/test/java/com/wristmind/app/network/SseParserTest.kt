package com.wristmind.app.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SseParserTest {

    @Test
    fun normalizesBaseUrlsCorrectly() {
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            normalizeChatCompletionsUrl("https://api.openai.com/v1")
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            normalizeChatCompletionsUrl("https://api.openai.com/v1/")
        )
        assertEquals(
            "https://proxy.example.com/custom/chat/completions",
            normalizeChatCompletionsUrl("https://proxy.example.com/custom/chat/completions")
        )
        assertEquals(
            "https://proxy.example.com/custom/chat/completions",
            normalizeChatCompletionsUrl("  https://proxy.example.com/custom/chat/completions/  ")
        )
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            normalizeChatCompletionsUrl("https://api.deepseek.com")
        )
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            normalizeChatCompletionsUrl("https://api.deepseek.com/")
        )
        assertEquals(
            "https://example.com/openai/chat/completions",
            normalizeChatCompletionsUrl("https://example.com/openai")
        )
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            normalizeChatCompletionsUrl("api.deepseek.com")
        )
        assertEquals(
            "http://localhost:11434/v1/chat/completions",
            normalizeChatCompletionsUrl("localhost:11434")
        )
        assertEquals(
            "http://127.0.0.1:8080/v1/chat/completions",
            normalizeChatCompletionsUrl("127.0.0.1:8080/v1/")
        )
    }

    @Test
    fun splitsCrossChunkThinkTagsCleanly() {
        val parser = SseStreamParser()
        val chunks = listOf("<thi", "nk>先算", "一步</th", "ink>最终", "答案")

        for (chunk in chunks) {
            parser.feedLine("""data: {"choices":[{"index":0,"delta":{"content":"$chunk"}}]}""")
            val snap = parser.snapshot()
            assertFalse("Partial <think> tag must never leak into content: ${snap.content}", snap.content.contains("<thi"))
            assertFalse("Partial </think> tag must never leak into reasoning: ${snap.reasoning}", snap.reasoning.contains("</th"))
        }
        parser.feedLine("data: [DONE]")
        val result = parser.finish()

        assertEquals("先算一步", result.reasoning)
        assertEquals("最终答案", result.content)
        assertNull(result.errorMessage)

        // False-alarm '<' and '<thx>' prefixes must flush intact without dropping characters
        val falseAlarmParser = SseStreamParser()
        val mixedChunks = listOf("a < b ", "<thx> ", "<thi", "<think>inner</thi", "nk>tail")
        for (chunk in mixedChunks) {
            falseAlarmParser.feedLine("""data: {"choices":[{"index":0,"delta":{"content":"$chunk"}}]}""")
        }
        val mixedResult = falseAlarmParser.finish()
        assertEquals("inner", mixedResult.reasoning)
        assertEquals("a < b <thx> <thitail", mixedResult.content)
    }

    @Test
    fun handlesReasoningContentAndToolCallDeltasByIndex() {
        val parser = SseStreamParser()
        val sseLines = listOf(
            ": OPENROUTER PROCESSING",
            "",
            "data: {\"choices\":[{\"index\":0,\"delta\":{\"reasoning_content\":\"思考1\"}}]}",
            "data: {\"choices\":[{\"index\":0,\"delta\":{\"reasoning\":\"思考2\"}}]}",
            "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":null}}]}",
            "data: {\"choices\":[{\"index\":0,\"delta\":{}}]}",
            "data: {\"choices\":[]}",
            "data: {not-valid-json",
            "data: {\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"call_calc\",\"type\":\"function\",\"function\":{\"name\":\"calculate\",\"arguments\":\"{\\\"expr\"}}]}}]}",
            "data: {\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":1,\"id\":\"call_time\",\"type\":\"function\",\"function\":{\"name\":\"get_current_time\",\"arguments\":\"{\"}}]}}]}",
            "data: {\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":0,\"function\":{\"arguments\":\"ession\\\":\\\"1+2\\\"}\"}}]}}]}",
            "data: {\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":[{\"index\":1,\"function\":{\"arguments\":\"}\"}}]}}]}",
            "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"完成\"},\"finish_reason\":\"tool_calls\"}]}",
            "data: [DONE]"
        )

        sseLines.forEach { parser.feedLine(it) }
        val result = parser.finish()

        assertEquals("思考1思考2", result.reasoning)
        assertEquals("完成", result.content)
        assertEquals("tool_calls", result.finishReason)
        assertNull(result.errorMessage)
        assertEquals(2, result.toolCalls.size)

        assertEquals("call_calc", result.toolCalls[0].id)
        assertEquals("calculate", result.toolCalls[0].function.name)
        assertEquals("""{"expression":"1+2"}""", result.toolCalls[0].function.arguments)

        assertEquals("call_time", result.toolCalls[1].id)
        assertEquals("get_current_time", result.toolCalls[1].function.name)
        assertEquals("{}", result.toolCalls[1].function.arguments)
        assertTrue(result.isDone)
    }

    @Test
    fun parsesInBandSseErrorAndNonStreamingFallback() {
        val errorParser = SseStreamParser()
        errorParser.feedLine("""data: {"choices":[{"index":0,"delta":{"content":"前半"}}]}""")
        errorParser.feedLine("""data: {"error":{"message":"Rate limit exceeded","type":"rate_limit_error","code":429}}""")
        val errResult = errorParser.finish()
        assertEquals("前半", errResult.content)
        assertEquals("Rate limit exceeded", errResult.errorMessage)

        val nonStreamParser = SseStreamParser()
        nonStreamParser.feedNonStreamingJson(
            """{"choices":[{"index":0,"message":{"role":"assistant","content":"<think>内省</think>完成","reasoning_content":""},"finish_reason":"stop"}]}"""
        )
        val nonStreamResult = nonStreamParser.finish()
        assertEquals("内省", nonStreamResult.reasoning)
        assertEquals("完成", nonStreamResult.content)
        assertEquals("stop", nonStreamResult.finishReason)
        assertNull(nonStreamResult.errorMessage)
    }
}
