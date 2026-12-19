package com.wristmind.app.data.chat

import com.wristmind.app.data.db.MessageEntity

data class BranchInfo(
    val branchNodeId: String,
    val index: Int,
    val count: Int
)

data class ActiveConversationPath(
    val messages: List<MessageEntity>,
    val branchInfoByMessageId: Map<String, BranchInfo>,
    val activeLeafId: String?
)

/**
 * Pure tree resolver for in-conversation branching (`parentId` chains with `activeLeafId` cursor).
 * Guarantees cycle safety, deterministic sibling ordering, and tool+assistant turn pairing so
 * `< 1/2 >` branch switchers attach cleanly to assistant replies instead of collapsed tool cards.
 */
object ConversationTree {

    private val nodeOrderComparator = compareBy<MessageEntity> { it.createdAt }.thenBy { it.id }

    fun resolveActivePath(
        allMessages: List<MessageEntity>,
        activeLeafId: String?
    ): ActiveConversationPath {
        if (allMessages.isEmpty()) {
            return ActiveConversationPath(
                messages = emptyList(),
                branchInfoByMessageId = emptyMap(),
                activeLeafId = null
            )
        }

        val byId = allMessages.associateBy { it.id }
        val childrenByParent = allMessages
            .groupBy { it.parentId }
            .mapValues { (_, list) -> list.sortedWith(nodeOrderComparator) }

        val leaf = activeLeafId?.let { byId[it] }
            ?: allMessages.maxWithOrNull(nodeOrderComparator)
            ?: return ActiveConversationPath(emptyList(), emptyMap(), null)

        val reversedPath = ArrayList<MessageEntity>()
        val visited = HashSet<String>()
        var cursor: MessageEntity? = leaf
        while (cursor != null && visited.add(cursor.id)) {
            reversedPath += cursor
            val nextParentId = cursor.parentId
            cursor = if (nextParentId != null) byId[nextParentId] else null
        }
        reversedPath.reverse()

        val branchMap = HashMap<String, BranchInfo>()
        for (node in reversedPath) {
            val siblings = childrenByParent[node.parentId].orEmpty()
            if (siblings.size > 1) {
                val idx = siblings.indexOfFirst { it.id == node.id }
                if (idx >= 0) {
                    branchMap[node.id] = BranchInfo(
                        branchNodeId = node.id,
                        index = idx,
                        count = siblings.size
                    )
                }
            }
        }

        // Pair tool trace records with the immediately following assistant reply so the
        // user always sees `< 1/2 >` on the assistant action bar rather than above a tool card.
        for (i in 0 until reversedPath.lastIndex) {
            val current = reversedPath[i]
            val next = reversedPath[i + 1]
            if (current.role == ContextWindowBuilder.ROLE_TOOL &&
                next.role == ContextWindowBuilder.ROLE_ASSISTANT &&
                next.parentId == current.id &&
                current.id in branchMap &&
                next.id !in branchMap
            ) {
                branchMap[next.id] = branchMap.remove(current.id)!!
            }
        }

        return ActiveConversationPath(
            messages = reversedPath,
            branchInfoByMessageId = branchMap,
            activeLeafId = leaf.id
        )
    }

    fun resolveSiblingTargetLeaf(
        allMessages: List<MessageEntity>,
        branchNodeId: String,
        delta: Int
    ): String? {
        val node = allMessages.firstOrNull { it.id == branchNodeId } ?: return null
        val siblings = allMessages
            .filter { it.parentId == node.parentId }
            .sortedWith(nodeOrderComparator)
        if (siblings.size <= 1) return null

        val currentIdx = siblings.indexOfFirst { it.id == branchNodeId }
        if (currentIdx < 0) return null

        val targetIdx = ((currentIdx + delta) % siblings.size + siblings.size) % siblings.size
        val target = siblings[targetIdx]

        val childrenByParent = allMessages
            .groupBy { it.parentId }
            .mapValues { (_, list) -> list.sortedWith(nodeOrderComparator) }

        val maxTimeMemo = HashMap<String, Long>()
        fun subtreeMaxCreatedAt(nodeId: String, stack: HashSet<String>): Long {
            maxTimeMemo[nodeId]?.let { return it }
            val self = allMessages.firstOrNull { it.id == nodeId } ?: return Long.MIN_VALUE
            if (!stack.add(nodeId)) return self.createdAt
            var best = self.createdAt
            for (child in childrenByParent[nodeId].orEmpty()) {
                val childBest = subtreeMaxCreatedAt(child.id, stack)
                if (childBest > best) best = childBest
            }
            stack.remove(nodeId)
            maxTimeMemo[nodeId] = best
            return best
        }

        var cursor = target
        val visited = HashSet<String>()
        visited.add(cursor.id)
        while (true) {
            val children = childrenByParent[cursor.id].orEmpty().filter { it.id !in visited }
            if (children.isEmpty()) break
            val next = children.maxWithOrNull(
                compareBy<MessageEntity> { subtreeMaxCreatedAt(it.id, HashSet()) }
                    .thenBy { it.createdAt }
                    .thenBy { it.id }
            ) ?: break
            visited.add(next.id)
            cursor = next
        }

        return cursor.id
    }

    fun findNearestUserAncestor(
        path: List<MessageEntity>,
        messageId: String
    ): MessageEntity? {
        val idx = path.indexOfFirst { it.id == messageId }
        if (idx < 0) return null
        for (i in idx downTo 0) {
            val candidate = path[i]
            if (candidate.role == ContextWindowBuilder.ROLE_USER) {
                return candidate
            }
        }
        return null
    }
}
