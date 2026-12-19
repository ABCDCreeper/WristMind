package com.wristmind.app.data.chat

import com.wristmind.app.data.db.MessageEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConversationTreeTest {

    private fun msg(
        id: String,
        role: String,
        content: String,
        parentId: String?,
        createdAt: Long
    ) = MessageEntity(
        id = id,
        conversationId = "c1",
        role = role,
        content = content,
        parentId = parentId,
        createdAt = createdAt
    )

    @Test
    fun resolveActivePath_linearChainHasNoBranchInfo() {
        val all = listOf(
            msg("u1", ContextWindowBuilder.ROLE_USER, "Q1", null, 100L),
            msg("a1", ContextWindowBuilder.ROLE_ASSISTANT, "A1", "u1", 200L),
            msg("u2", ContextWindowBuilder.ROLE_USER, "Q2", "a1", 300L),
            msg("a2", ContextWindowBuilder.ROLE_ASSISTANT, "A2", "u2", 400L)
        )
        val resolved = ConversationTree.resolveActivePath(all, "a2")
        assertEquals(listOf("u1", "a1", "u2", "a2"), resolved.messages.map { it.id })
        assertEquals("a2", resolved.activeLeafId)
        assertTrue(resolved.branchInfoByMessageId.isEmpty())
    }

    @Test
    fun resolveActivePath_pairsToolBranchInfoOntoAssistantReply() {
        val all = listOf(
            msg("u1", ContextWindowBuilder.ROLE_USER, "Q1", null, 100L),
            msg("t1", ContextWindowBuilder.ROLE_TOOL, "", "u1", 200L),
            msg("a1", ContextWindowBuilder.ROLE_ASSISTANT, "A1", "t1", 201L),
            msg("a2", ContextWindowBuilder.ROLE_ASSISTANT, "A2", "u1", 300L)
        )

        val resolved1 = ConversationTree.resolveActivePath(all, "a1")
        assertEquals(listOf("u1", "t1", "a1"), resolved1.messages.map { it.id })
        assertNull(resolved1.branchInfoByMessageId["t1"])
        assertEquals(BranchInfo(branchNodeId = "t1", index = 0, count = 2), resolved1.branchInfoByMessageId["a1"])

        val leafForBranch2 = ConversationTree.resolveSiblingTargetLeaf(all, "t1", +1)
        assertEquals("a2", leafForBranch2)
    }

    @Test
    fun resolveSiblingTargetLeaf_navigatesToLatestDescendantLeafAndWraps() {
        val all = listOf(
            msg("u1", ContextWindowBuilder.ROLE_USER, "Q1", null, 100L),
            msg("a1", ContextWindowBuilder.ROLE_ASSISTANT, "A1", "u1", 200L),
            msg("u2", ContextWindowBuilder.ROLE_USER, "Follow 1", "a1", 300L),
            msg("a2", ContextWindowBuilder.ROLE_ASSISTANT, "Ans 1", "u2", 400L),
            msg("u1_edit", ContextWindowBuilder.ROLE_USER, "Q1 edited", null, 500L),
            msg("a1_edit", ContextWindowBuilder.ROLE_ASSISTANT, "A1 edited", "u1_edit", 600L)
        )

        val resolvedEdit = ConversationTree.resolveActivePath(all, "a1_edit")
        assertEquals(listOf("u1_edit", "a1_edit"), resolvedEdit.messages.map { it.id })
        assertEquals(BranchInfo("u1_edit", 1, 2), resolvedEdit.branchInfoByMessageId["u1_edit"])

        // Switching forward wraps back to original branch and lands on its deepest leaf `a2`
        val backToOriginal = ConversationTree.resolveSiblingTargetLeaf(all, "u1_edit", +1)
        assertEquals("a2", backToOriginal)

        val backToEdit = ConversationTree.resolveSiblingTargetLeaf(all, "u1", -1)
        assertEquals("a1_edit", backToEdit)
    }

    @Test
    fun resolveActivePath_guardsAgainstParentCyclesAndFindsNearestUser() {
        val all = listOf(
            msg("u1", ContextWindowBuilder.ROLE_USER, "Q1", "a1", 100L),
            msg("a1", ContextWindowBuilder.ROLE_ASSISTANT, "A1", "u1", 200L)
        )
        val resolved = ConversationTree.resolveActivePath(all, "a1")
        assertEquals(listOf("u1", "a1"), resolved.messages.map { it.id })
        assertEquals("u1", ConversationTree.findNearestUserAncestor(resolved.messages, "a1")?.id)
        assertEquals("u1", ConversationTree.findNearestUserAncestor(resolved.messages, "u1")?.id)
        assertNull(ConversationTree.findNearestUserAncestor(resolved.messages, "missing"))
    }

    private fun assertTrue(condition: Boolean) = org.junit.Assert.assertTrue(condition)
}
