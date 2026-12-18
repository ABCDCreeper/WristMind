package com.wristmind.app.data.chat

import com.wristmind.app.data.config.ResolvedModel
import com.wristmind.app.data.db.MessageEntity

data class ChatWireMessage(
    val role: String,
    val content: String?,
    val toolCallsJson: String? = null,
    val toolCallId: String? = null,
    val name: String? = null
)

object ContextWindowBuilder {
    const val ROLE_SYSTEM = "system"
    const val ROLE_USER = "user"
    const val ROLE_ASSISTANT = "assistant"
    const val ROLE_TOOL = "tool"

    const val DEFAULT_MAX_HISTORY_MESSAGES = 12
    const val DEFAULT_MAX_HISTORY_CHARS = 16000

    /**
     * Assembles the multi-turn OpenAI wire message list from the current model's system prompt,
     * persisted turn-level conversation history (stripping prior-turn tool traces), and the
     * intact active-turn ReAct messages.
     */
    fun buildHistoryMessages(
        resolvedModel: ResolvedModel,
        persisted: List<MessageEntity>,
        activeTurnMessages: List<ChatWireMessage> = emptyList(),
        maxHistoryMessages: Int = DEFAULT_MAX_HISTORY_MESSAGES,
        maxHistoryChars: Int = DEFAULT_MAX_HISTORY_CHARS
    ): List<ChatWireMessage> = buildHistoryMessages(
        systemPrompt = resolvedModel.effectiveSystemPrompt,
        persisted = persisted,
        activeTurnMessages = activeTurnMessages,
        maxHistoryMessages = maxHistoryMessages,
        maxHistoryChars = maxHistoryChars
    )

    /**
     * Assembles the multi-turn OpenAI wire message list from [systemPrompt], [persisted] history,
     * and [activeTurnMessages].
     *
     * Prior turns keep only finalized `user` and `assistant` messages (no `toolCallsJson`,
     * non-blank content) taken from the tail within [maxHistoryMessages] and [maxHistoryChars].
     * A non-blank `system` message is always prepended and [activeTurnMessages] are always appended.
     */
    fun buildHistoryMessages(
        systemPrompt: String,
        persisted: List<MessageEntity>,
        activeTurnMessages: List<ChatWireMessage> = emptyList(),
        maxHistoryMessages: Int = DEFAULT_MAX_HISTORY_MESSAGES,
        maxHistoryChars: Int = DEFAULT_MAX_HISTORY_CHARS
    ): List<ChatWireMessage> {
        val eligibleHistory = persisted.filter { entity ->
            (entity.role == ROLE_USER || entity.role == ROLE_ASSISTANT) &&
                entity.toolCallsJson == null &&
                entity.content.isNotBlank()
        }

        val selectedFromTail = mutableListOf<ChatWireMessage>()
        if (maxHistoryMessages > 0 && maxHistoryChars > 0) {
            var remainingChars = maxHistoryChars
            for (index in eligibleHistory.lastIndex downTo 0) {
                if (selectedFromTail.size >= maxHistoryMessages) break
                val entity = eligibleHistory[index]
                val contentLength = entity.content.length
                if (contentLength > remainingChars) break
                remainingChars -= contentLength
                selectedFromTail.add(
                    ChatWireMessage(
                        role = entity.role,
                        content = entity.content
                    )
                )
            }
        }

        val result = ArrayList<ChatWireMessage>(1 + selectedFromTail.size + activeTurnMessages.size)
        if (systemPrompt.isNotBlank()) {
            result.add(ChatWireMessage(role = ROLE_SYSTEM, content = systemPrompt))
        }
        for (index in selectedFromTail.lastIndex downTo 0) {
            result.add(selectedFromTail[index])
        }
        result.addAll(activeTurnMessages)
        return result
    }
}
