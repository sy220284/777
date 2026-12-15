package com.labteto.dshmobile.harness.agent

import kotlinx.serialization.json.JsonObject

/** Execution origin is part of the durable queue contract, not encoded in ID prefixes. */
enum class QueuedAgentInputKind { USER, WORK_CONTINUATION, AGENT_MESSAGE }

/** Stable resume coordinates are persisted with the queue, not inferred from display IDs. */
data class AgentContinuationRef(
    val sourceRunId: String,
    val checkpointSequence: Long,
    val failureCode: String,
    val index: Int,
    val sourceMessageId: String?,
    /** Present only for Goal progress continuation: binds a resume to one immutable goal contract. */
    val goalId: String? = null,
    val goalFingerprint: String? = null,
    /** Current Goal rounds use a durable revision; fingerprint is retained for old queue records. */
    val goalRevision: Long? = null,
) {
    init {
        require(sourceRunId.isNotBlank() && checkpointSequence >= 0 && index > 0)
    }
}

data class QueuedAgentInput(
    val content: String,
    val memoryInput: String = content,
    val modelMessage: JsonObject? = null,
    val id: String = "",
    val kind: QueuedAgentInputKind = QueuedAgentInputKind.USER,
    val continuation: AgentContinuationRef? = null,
    val agentSource: JsonObject? = null,
) {
    // One in-memory edit lease per immutable user item. A copy (even A -> B -> A) or
    // decoding after restart creates a new lease. Reordering keeps the same instance.
    // Not part of equality, the durable payload, or any model-facing message.
    val editRevision: String = if (kind == QueuedAgentInputKind.USER) java.util.UUID.randomUUID().toString() else ""
}

class AgentInputQueue(
    private val capacity: Int = DEFAULT_CAPACITY,
) {
    init {
        require(capacity in 1..128) { "输入队列容量必须在 1..128 之间" }
    }

    private val lock = Any()
    private val items = ArrayDeque<QueuedAgentInput>()

    /** Keep a newly queued input invisible to consumers until its durable admission commits. */
    fun offer(input: QueuedAgentInput, commit: () -> Unit = {}): Boolean = synchronized(lock) {
        if (items.size >= capacity) return@synchronized false
        if (input.id.isNotBlank() && items.any { it.id == input.id }) {
            error("输入队列存在重复编号：${input.id}")
        }
        if (input.kind == QueuedAgentInputKind.USER && items.any { it.kind == QueuedAgentInputKind.AGENT_MESSAGE }) {
            val insertion = items.indexOfFirst { it.kind == QueuedAgentInputKind.AGENT_MESSAGE }
            items.add(insertion, input)
        } else items.addLast(input)
        try {
            commit()
            true
        } catch (error: Throwable) {
            items.remove(input)
            throw error
        }
    }

    /**
     * Internal autonomous follow-ups are opportunistic. A user input or any other
     * already-admitted command always wins: never append a background continuation
     * behind a newer request. Admission and durability share the same queue lock.
     */
    fun offerIfEmpty(input: QueuedAgentInput, commit: () -> Unit = {}): Boolean =
        offerIfEmpty(input, canAdmit = { true }, commit = commit)

    /** Check the owner's current eligibility under the same lock as cancellation's drain. */
    fun offerIfEmpty(input: QueuedAgentInput, canAdmit: () -> Boolean, commit: () -> Unit): Boolean =
        synchronized(lock) {
            if (items.isNotEmpty() || !canAdmit()) false else offer(input, commit)
        }

    fun drain(): List<QueuedAgentInput> = synchronized(lock) {
        if (items.isEmpty()) return@synchronized emptyList()
        buildList(items.size) {
            while (items.isNotEmpty()) add(items.removeFirst())
        }
    }

    /** Batch consumption commits atomically; a failed authority write keeps the original queue. */
    fun drainCommitted(commit: (List<QueuedAgentInput>) -> Unit): List<QueuedAgentInput> =
        synchronized(lock) {
            val drained = items.toList()
            if (drained.isEmpty()) return@synchronized emptyList()
            commit(drained)
            items.clear()
            drained
        }

    /** Move the existing inbox to a newly created, unpublished run owner. */
    fun transferTo(target: AgentInputQueue) {
        require(target !== this) { "输入队列不能移交给自身" }
        drainCommitted { pending ->
            check(target.size() == 0) { "输入队列只能移交给空的运行句柄" }
            target.restore(pending)
        }
    }

    fun poll(): QueuedAgentInput? = synchronized(lock) {
        if (items.isEmpty()) null else items.removeFirst()
    }

    /** Commit consumption while the queue is locked; failed writes preserve the original order. */
    fun pollCommitted(commit: (QueuedAgentInput, List<QueuedAgentInput>) -> Unit): QueuedAgentInput? =
        synchronized(lock) {
            if (items.isEmpty()) return@synchronized null
            val input = items.removeFirst()
            try {
                commit(input, items.toList())
                input
            } catch (error: Throwable) {
                items.addFirst(input)
                throw error
            }
        }

    /**
     * Edit only an unconsumed plain-text user input. Rich model payloads may contain attachments,
     * so they must be rebuilt by the owning Feature rather than silently losing their provenance.
     * The persistence callback runs under the queue lock and sees the proposed complete queue.
     */
    fun editUserCommitted(
        id: String,
        newText: String,
        commit: (List<QueuedAgentInput>) -> Unit,
    ): Boolean = synchronized(lock) {
        require(id.isNotBlank() && newText.isNotBlank()) { "队列编号和新内容不能为空" }
        val index = items.indexOfFirst { it.id == id && it.kind == QueuedAgentInputKind.USER }
        if (index < 0) return@synchronized false
        val before = items[index]
        require(before.modelMessage == null) { "含附件的输入需由会话发送层重新生成消息" }
        val changed = before.copy(content = newText, memoryInput = newText)
        items[index] = changed
        try {
            commit(items.toList())
            true
        } catch (failure: Throwable) {
            items[index] = before
            throw failure
        }
    }

    /**
     * Compare-and-swap a complete user message, including the model-visible envelope.
     * Pass the exact item from snapshot(), not an equal copy. Rebuild image/file blocks first; the
     * original ID keeps the admission receipt and user-visible message identity consistent.
     */
    fun replaceUserCommitted(
        expected: QueuedAgentInput,
        replacement: QueuedAgentInput,
        commit: (List<QueuedAgentInput>) -> Unit,
    ): Boolean = synchronized(lock) {
        require(expected.kind == QueuedAgentInputKind.USER && expected.id.isNotBlank())
        require(replacement.kind == QueuedAgentInputKind.USER && replacement.id == expected.id)
        require(replacement.content.isNotBlank() && replacement.continuation == null &&
            replacement.agentSource == null) { "只能替换完整的用户队列消息" }
        require(replacement.modelMessage == null ||
            (replacement.modelMessage["role"] as? kotlinx.serialization.json.JsonPrimitive)?.content ==
                "user") { "模型消息必须维持用户身份" }
        val index = items.indexOfFirst { it.id == expected.id && it.kind == QueuedAgentInputKind.USER }
        if (index < 0 || items[index] !== expected) return@synchronized false
        items[index] = replacement
        try {
            commit(items.toList())
            true
        } catch (failure: Throwable) {
            items[index] = expected
            throw failure
        }
    }

    /** Cancel a queued user input, never a system continuation or another agent's message. */
    fun removeUserCommitted(
        id: String,
        commit: (List<QueuedAgentInput>) -> Unit,
    ): Boolean = synchronized(lock) {
        require(id.isNotBlank()) { "队列编号不能为空" }
        val index = items.indexOfFirst { it.id == id && it.kind == QueuedAgentInputKind.USER }
        if (index < 0) return@synchronized false
        val removed = items.removeAt(index)
        try {
            commit(items.toList())
            true
        } catch (failure: Throwable) {
            items.add(index, removed)
            throw failure
        }
    }

    /**
     * Reorder every queued USER item as one transaction. Internal Agent messages and autonomous
     * continuations retain their exact slots and cannot be manipulated by user queue operations.
     */
    fun reorderUsersCommitted(
        orderedUserIds: List<String>,
        commit: (List<QueuedAgentInput>) -> Unit,
    ): Boolean = synchronized(lock) {
        val previous = items.toList()
        val users = previous.filter { it.kind == QueuedAgentInputKind.USER }
        if (orderedUserIds.size != users.size ||
            orderedUserIds.any(String::isBlank) ||
            orderedUserIds.toSet().size != orderedUserIds.size ||
            orderedUserIds.toSet() != users.map { it.id }.toSet()
        ) return@synchronized false
        val ordered = orderedUserIds.map { id -> users.first { it.id == id } }.iterator()
        val proposed = previous.map { if (it.kind == QueuedAgentInputKind.USER) ordered.next() else it }
        items.clear()
        items.addAll(proposed)
        try {
            commit(items.toList())
            true
        } catch (failure: Throwable) {
            items.clear()
            items.addAll(previous)
            throw failure
        }
    }

    fun clear(): Int = synchronized(lock) {
        val count = items.size
        items.clear()
        count
    }

    fun snapshot(): List<QueuedAgentInput> = synchronized(lock) { items.toList() }

    fun restore(restored: List<QueuedAgentInput>) = synchronized(lock) {
        require(restored.size <= capacity) {
            "恢复的输入队列超过容量：${restored.size}/$capacity"
        }
        val ids = restored.map(QueuedAgentInput::id).filter(String::isNotBlank)
        require(ids.distinct().size == ids.size) { "恢复的输入队列包含重复编号" }
        items.clear()
        items.addAll(restored)
    }

    fun size(): Int = synchronized(lock) { items.size }

    companion object {
        const val DEFAULT_CAPACITY = 16
    }
}
