package com.labteto.dshmobile.local.session

import com.labteto.dshmobile.local.tools.LocalWorkspaceFile
import com.labteto.dshmobile.local.tools.LocalWorkspaceFilePreview

internal class LocalConversationFilesCoordinator(
    private val workspaceFilesProvider: () -> List<LocalWorkspaceFile>,
    private val workspaceFileAt: (String) -> LocalWorkspaceFile?,
    private val previewWorkspaceFile: (String) -> LocalWorkspaceFilePreview,
    private val eventLogFor: (String) -> LocalSessionEventLog,
    private val maxCacheEntries: Int = 12,
) {
    private data class CacheEntry(
        val identity: String,
        val generation: Long,
        val eventStamp: Long,
        val index: LocalConversationFileIndex,
    )

    private val lock = Any()
    private val cache = LinkedHashMap<String, CacheEntry>(16, 0.75f, true)

    fun workspaceFiles(): List<LocalWorkspaceFile> = workspaceFilesProvider()

    fun preview(path: String): LocalWorkspaceFilePreview = previewWorkspaceFile(path)

    fun invalidate(sessionIds: Collection<String>) {
        if (sessionIds.isEmpty()) return
        synchronized(lock) {
            sessionIds.forEach(cache::remove)
        }
    }

    fun conversationFiles(sessionId: String): LocalConversationFiles {
        // Never sample the foreground twice: the requested session owns the entire read.
        repeat(3) {
            val log = eventLogFor(sessionId)
            val generation = log.resetGeneration
            val identity = log.historyInstanceIdentity
            if (log.isClosed) return@repeat
            val changes = log.changes.value
            val eventStamp = log.latestOf(CONVERSATION_FILE_EVENT_TYPES)?.sequence ?: -1L
            val previous = synchronized(lock) { cache[sessionId] }
            val cached = previous?.takeIf {
                it.identity == identity && it.generation == generation && it.eventStamp <= eventStamp
            }
            val index = if (cached?.eventStamp == eventStamp) cached.index else {
                val next = cached?.index?.copy() ?: LocalConversationFileIndex()
                log.forEachOfTypesAfter(cached?.eventStamp ?: -1L, CONVERSATION_FILE_EVENT_TYPES) { event ->
                    if (event.sequence <= eventStamp) next.apply(event)
                }
                next
            }
            // Existence is not cached. A reset/rewrite can happen even during workspace resolution.
            val rows = index.snapshot(workspaceFileAt)
            if (log.isClosed || generation != log.resetGeneration) return@repeat
            if (changes != log.changes.value &&
                (log.latestOf(CONVERSATION_FILE_EVENT_TYPES)?.sequence ?: -1L) != eventStamp
            ) return@repeat
            synchronized(lock) {
                // A parallel reader, explicit invalidation or log replacement wins over this copy.
                if (cache[sessionId] === previous && cached?.index !== index &&
                    !log.isClosed && generation == log.resetGeneration
                ) {
                    cache[sessionId] = CacheEntry(identity, generation, eventStamp, index)
                    while (cache.size > maxCacheEntries) cache.remove(cache.keys.first())
                }
            }
            if (!log.isClosed && generation == log.resetGeneration) return rows
        }
        error("会话文件历史已更新，请重试")
    }

    private companion object {
        val CONVERSATION_FILE_EVENT_TYPES = setOf(
            "user/message",
            "tool/call",
            "tool/result",
            "subagent/tool-result",
            "chat/active-transcript",
            "work/active-transcript",
            "assistant/message",
            "session/transcript-projection-baseline",
            LOCAL_TRANSCRIPT_MIGRATION_BASELINE_EVENT,
            LOCAL_TRANSCRIPT_MIGRATION_CHUNK_EVENT,
            LOCAL_AGENT_INBOX_EVENT_TYPE,
        )
    }
}
