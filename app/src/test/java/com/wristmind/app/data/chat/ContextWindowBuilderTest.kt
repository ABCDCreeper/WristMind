package com.wristmind.app.data.chat

import com.wristmind.app.data.config.ModelConfig
import com.wristmind.app.data.config.ProviderConfig
import com.wristmind.app.data.config.ResolvedModel
import com.wristmind.app.data.db.MessageEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextWindowBuilderTest {

    private fun messageEntity(
        id: String,
        role: String,
        content: String,
        toolCallsJson: String? = null,
        toolCallId: String? = null,
        toolName: String? = null,
        createdAt: Long
    ): MessageEntity = MessageEntity(
        id = id,
        conversationId = "conv-1",
        role = role,
        content = content,
        reasoning = "",
        toolCallsJson = toolCallsJson,
        toolCallId = toolCallId,
        toolName = toolName,
        isPartial = false,
        createdAt = createdAt
    )

    @Test
    fun stripsPriorTurnToolCallsAndToolOutputs() {
        val persisted = listOf(
            messageEntity(
                id = "m1",
                role = "user",
                content = "What is the weather in Beijing?",
                createdAt = 100L
            ),
            messageEntity(
                id = "m2",
                role = "assistant",
                content = "Let me check.",
                toolCallsJson = """[{"id":"call_1","type":"function","function":{"name":"web_search","arguments":"{\"query\":\"Beijing weather\"}"}}]""",
                createdAt = 200L
            ),
            messageEntity(
                id = "m3",
                role = "tool",
                content = "X".repeat(3000),
                toolCallId = "call_1",
                toolName = "web_search",
                createdAt = 300L
            ),
            messageEntity(
                id = "m4",
                role = "assistant",
                content = "Beijing is sunny, 22°C.",
                createdAt = 400L
            ),
            messageEntity(
                id = "m5",
                role = "user",
                content = "And Shanghai?",
                createdAt = 500L
            ),
            messageEntity(
                id = "m6",
                role = "assistant",
                content = "Shanghai is cloudy, 20°C.",
                createdAt = 600L
            )
        )

        val result = ContextWindowBuilder.buildHistoryMessages(
            systemPrompt = "You are a concise watch assistant.",
            persisted = persisted,
            activeTurnMessages = emptyList(),
            maxHistoryMessages = 12,
            maxHistoryChars = 16000
        )

        assertEquals(5, result.size)
        assertEquals(
            listOf(
                ChatWireMessage(role = "system", content = "You are a concise watch assistant."),
                ChatWireMessage(role = "user", content = "What is the weather in Beijing?"),
                ChatWireMessage(role = "assistant", content = "Beijing is sunny, 22°C."),
                ChatWireMessage(role = "user", content = "And Shanghai?"),
                ChatWireMessage(role = "assistant", content = "Shanghai is cloudy, 20°C.")
            ),
            result
        )
        assertFalse(result.any { it.role == "tool" })
        assertFalse(result.any { it.toolCallsJson != null })
    }

    @Test
    fun preservesFullActiveTurnToolTrace() {
        val persisted = listOf(
            messageEntity(id = "m1", role = "user", content = "Hi", createdAt = 100L),
            messageEntity(id = "m2", role = "assistant", content = "Hello!", createdAt = 200L)
        )
        val activeToolCallJson = """[{"id":"call_42","type":"function","function":{"name":"calculate","arguments":"{\"expression\":\"6*7\"}"}}]"""
        val activeTurnMessages = listOf(
            ChatWireMessage(role = "user", content = "Calculate 6 * 7"),
            ChatWireMessage(role = "assistant", content = null, toolCallsJson = activeToolCallJson),
            ChatWireMessage(
                role = "tool",
                content = """{"result":42}""",
                toolCallId = "call_42",
                name = "calculate"
            )
        )

        val result = ContextWindowBuilder.buildHistoryMessages(
            systemPrompt = "System prompt",
            persisted = persisted,
            activeTurnMessages = activeTurnMessages,
            maxHistoryMessages = 12,
            maxHistoryChars = 16000
        )

        assertEquals(6, result.size)
        assertEquals("system", result[0].role)
        assertEquals("Hi", result[1].content)
        assertEquals("Hello!", result[2].content)
        assertEquals(activeTurnMessages, result.subList(3, 6))
    }

    @Test
    fun enforcesMaxMessagesAndCharBudget() {
        // 20 short messages -> capped by maxHistoryMessages = 12 (keeps indices 8..19)
        val shortPersisted = (0 until 20).map { index ->
            messageEntity(
                id = "short-$index",
                role = if (index % 2 == 0) "user" else "assistant",
                content = "msg-$index",
                createdAt = index.toLong()
            )
        }
        val activeShort = listOf(ChatWireMessage(role = "user", content = "Active question"))

        val countCapped = ContextWindowBuilder.buildHistoryMessages(
            systemPrompt = "Watch system",
            persisted = shortPersisted,
            activeTurnMessages = activeShort,
            maxHistoryMessages = 12,
            maxHistoryChars = 16000
        )

        assertEquals(14, countCapped.size) // 1 system + 12 history + 1 active
        assertEquals("system", countCapped.first().role)
        assertEquals("msg-8", countCapped[1].content)
        assertEquals("msg-19", countCapped[12].content)
        assertEquals("Active question", countCapped.last().content)

        // 20 messages of 1,500 chars each (30,000 chars total) with 16,000-char budget -> keeps newest 10 (15,000 chars)
        val largePersisted = (0 until 20).map { index ->
            val prefix = "M%02d:".format(index)
            messageEntity(
                id = "large-$index",
                role = if (index % 2 == 0) "user" else "assistant",
                content = prefix + "A".repeat(1500 - prefix.length),
                createdAt = index.toLong()
            )
        }
        val activeLarge = listOf(
            ChatWireMessage(role = "user", content = "Current user prompt"),
            ChatWireMessage(role = "assistant", content = null, toolCallsJson = "[]"),
            ChatWireMessage(role = "tool", content = "tool-out", toolCallId = "c1", name = "get_current_time")
        )

        val charCapped = ContextWindowBuilder.buildHistoryMessages(
            systemPrompt = "Watch system",
            persisted = largePersisted,
            activeTurnMessages = activeLarge,
            maxHistoryMessages = 12,
            maxHistoryChars = 16000
        )

        // 1 system + 10 history + 3 active = 14
        assertEquals(14, charCapped.size)
        assertEquals("Watch system", charCapped.first().content)
        assertTrue(charCapped[1].content!!.startsWith("M10:"))
        assertTrue(charCapped[10].content!!.startsWith("M19:"))
        val historyCharTotal = charCapped.subList(1, 11).sumOf { it.content!!.length }
        assertTrue("History chars ($historyCharTotal) must stay within 16000", historyCharTotal <= 16000)
        assertEquals(activeLarge, charCapped.subList(11, 14))
    }

    @Test
    fun midChatModelSwitchAppliesNewSystemPrompt() {
        val persisted = listOf(
            messageEntity(id = "m1", role = "user", content = "Explain quantum computing", createdAt = 100L),
            messageEntity(id = "m2", role = "assistant", content = "Qubits can exist in superposition.", createdAt = 200L)
        )
        val switchedModel = ResolvedModel(
            provider = ProviderConfig(
                id = "p1",
                name = "DeepSeek",
                baseUrl = "https://api.deepseek.com/v1",
                apiKey = "sk-test",
                models = listOf(
                    ModelConfig(
                        id = "m-reasoner",
                        displayName = "DeepSeek R1",
                        modelId = "deepseek-reasoner",
                        systemPromptOverride = "Answer in strict bullet points under 30 words."
                    )
                )
            ),
            model = ModelConfig(
                id = "m-reasoner",
                displayName = "DeepSeek R1",
                modelId = "deepseek-reasoner",
                systemPromptOverride = "Answer in strict bullet points under 30 words."
            ),
            effectiveSystemPrompt = "Answer in strict bullet points under 30 words."
        )

        val result = ContextWindowBuilder.buildHistoryMessages(
            resolvedModel = switchedModel,
            persisted = persisted,
            activeTurnMessages = listOf(ChatWireMessage(role = "user", content = "Give 2 examples.")),
            maxHistoryMessages = 12,
            maxHistoryChars = 16000
        )

        assertEquals(4, result.size)
        assertEquals("system", result[0].role)
        assertEquals("Answer in strict bullet points under 30 words.", result[0].content)
        assertEquals("Explain quantum computing", result[1].content)
        assertEquals("Qubits can exist in superposition.", result[2].content)
        assertEquals("Give 2 examples.", result[3].content)
    }
}
