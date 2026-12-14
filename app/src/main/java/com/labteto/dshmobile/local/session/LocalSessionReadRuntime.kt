package com.labteto.dshmobile.local.session

import com.labteto.dshmobile.local.runtime.LocalRuntimeStateStore
import com.labteto.dshmobile.local.runtime.LocalSessionStorageRuntime
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.ensureActive

/** Read-only Session capability for bounded, authorized transcript access. */
@Singleton
class LocalSessionReadRuntime @Inject internal constructor(
    private val sessionStorage: LocalSessionStorageRuntime,
    runtimeStateStore: LocalRuntimeStateStore,
    activeSessionScopes: LocalActiveSessionScopeProvider,
    eventLogs: LocalSessionEventLogRegistry,
) {
    private val access = LocalSessionAccessCoordinator(
        summaries = sessionStorage.coordinator::summaries,
        currentSessionId = { runtimeStateStore.currentSessionId },
        currentScope = {
            runtimeStateStore.state.value.let { current ->
                LocalSessionAccessScope(
                    projectId = current.projectId,
                    lineageId = current.lineageId.ifBlank { current.sessionId },
                )
            }
        },
        activeScope = activeSessionScopes::scope,
        eventLogFor = eventLogs::get,
    )

    internal data class ReadPage(val page: LocalTranscriptPage, val instance: String, val reset: Long)

    internal fun transcriptPage(sessionId: String, cursor: LocalTranscriptPageCursor? = null,
        limit: Int = 200): LocalTranscriptPage = transcriptReadPage(sessionId, cursor, limit).page

    internal fun transcriptReadPage(sessionId: String, cursor: LocalTranscriptPageCursor?, limit: Int): ReadPage {
        val log = access.authorizedLog(sessionId)
        val instance = log.historyInstanceIdentity
        val reset = log.resetGeneration
        val page = LocalSessionTranscriptPager(log).page(cursor, limit)
        check(!log.isClosed && log.resetGeneration == reset) { "历史已更新，请重新加载" }
        return ReadPage(page, instance, reset)
    }

    /** Explicitly selected history only. Do not restore a model, queue, turn or draft for this ID. */
    internal suspend fun archivedPage(
        sessionId: String,
        cursor: ArchivedPageCursor?,
        query: String,
        sourceMessageId: String? = null,
    ): ArchivedPage = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        access.authorizeNavigationPreview(sessionId)
        val record = requireNotNull(sessionStorage.coordinator.read(sessionId)) { "历史记录已不存在" }
        require(record.id == sessionId && record.isArchivedRecord()) { "此会话不是只读历史" }
        require(cursor == null || (cursor.sessionId == sessionId && cursor.query == query)) {
            "历史搜索条件已变化"
        }
        val log = sessionStorage.eventLogs.get(sessionId)
        val epoch = log.historyInstanceIdentity
        val reset = log.resetGeneration
        check(cursor == null || (cursor.epoch == epoch && cursor.reset == reset)) { "历史已更新，请重新加载" }
        val pager = LocalSessionTranscriptPager(log)
        val page = record.readArchiveRows(cursor, query, sourceMessageId, epoch, reset) {
            pager.page(it, limit = 64)
        }
        check(!log.isClosed && log.resetGeneration == reset && log.historyInstanceIdentity == epoch) {
            "历史已更新，请重新加载"
        }
        page
    }

    internal fun previewTail(sessionId: String, limit: Int): List<LocalHarnessMessage> {
        // Selecting a session in the drawer may cross project boundaries; normal
        // historical-message reads retain their stricter project/lineage authorization.
        access.authorizeNavigationPreview(sessionId)
        return sessionStorage.previewMessages(sessionId, limit)
    }

    internal fun transcriptTail(sessionId: String, limit: Int): List<LocalHarnessMessage> =
        LocalSessionTranscriptPager(
            eventLog = access.authorizedLog(sessionId),
        ).page(limit = limit).messages

    internal fun completeTranscript(sessionId: String): List<LocalHarnessMessage> =
        LocalSessionTranscriptPager(
            eventLog = access.authorizedLog(sessionId),
        ).all()
}

/** Same 64-row window for event-backed archives and pre-migration snapshots. An anchor is
 * a single row, not a text search or permission to display a substitute when it disappeared. */
internal suspend fun LocalHarnessSession.readArchiveRows(
    cursor: ArchivedPageCursor?,
    query: String,
    sourceMessageId: String?,
    epoch: String,
    reset: Long,
    readEvents: (LocalTranscriptPageCursor?) -> LocalTranscriptPage,
): ArchivedPage {
    require(isArchivedRecord())
    require(sourceMessageId == null || (sourceMessageId.isNotBlank() && query.isEmpty() && cursor == null))
    val raw = messages.ifEmpty { transcriptWindow }
    var next = cursor
    var result: List<LocalHarnessMessage>
    do {
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        val start = next
        val legacyEnd = start?.legacyEnd ?: if (start == null &&
            transcriptProjectedThroughSequence == null && messages.isNotEmpty()
        ) raw.size else null
        val events = if (legacyEnd == null) readEvents(start?.events) else null
        if (events == null || (start == null && events.messages.isEmpty() && events.nextCursor == null)) {
            // Old pre-migration sessions can contain a snapshot transcript without any events.
            val end = legacyEnd ?: raw.size
            val from = (end - 64).coerceAtLeast(0)
            result = raw.subList(from, end)
            next = if (from > 0) ArchivedPageCursor(id, query, epoch, reset, legacyEnd = from) else null
        } else {
            result = events.messages
            next = events.nextCursor?.let { ArchivedPageCursor(id, query, epoch, reset, events = it) }
        }
        val before = start?.events
        val after = next?.events
        if (before != null && after != null) {
            check(after.beforeSequenceExclusive < before.beforeSequenceExclusive ||
                (after.beforeSequenceExclusive == before.beforeSequenceExclusive &&
                    (after.resumeMessageIndex ?: -1) < (before.resumeMessageIndex ?: -1))) {
                "历史翻页未推进，请重新加载"
            }
        }
        if (sourceMessageId != null) {
            result = result.filter { it.id == sourceMessageId }
            check(result.size <= 1) { "来源消息标识不唯一" }
        } else if (query.isNotBlank()) result = result.filter {
            it.archivedText().contains(query, ignoreCase = true) || it.speakerName.orEmpty().contains(query, ignoreCase = true)
        }
    } while (result.isEmpty() && next != null)
    return ArchivedPage(result.toList(), next.takeIf { sourceMessageId == null })
}

/** Opaque continuation for explicit archive navigation; cannot be reused across sessions or queries. */
internal data class ArchivedPageCursor(
    val sessionId: String,
    val query: String,
    val epoch: String,
    val reset: Long,
    val events: LocalTranscriptPageCursor? = null,
    val legacyEnd: Int? = null,
)

internal data class ArchivedPage(val messages: List<LocalHarnessMessage>, val next: ArchivedPageCursor?)
