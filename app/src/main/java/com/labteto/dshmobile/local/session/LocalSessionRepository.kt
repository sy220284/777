package com.labteto.dshmobile.local.session

import com.labteto.dshmobile.harness.session.FutureSessionVersionException
import com.labteto.dshmobile.observability.AppLog
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal data class LocalSessionRead(
    val session: LocalHarnessSession,
    val legacySafeAutoApproval: Boolean,
)

internal fun legacySafeAutoApproval(payload: JsonObject): Boolean =
    payload["autoApproveMutations"]?.jsonPrimitive?.booleanOrNull == true

/** Owns durable session encoding and coalesces queued snapshots per session. */
internal class LocalSessionRepository(
    root: File,
    private val json: Json,
    scope: CoroutineScope,
    private val onWritten: () -> Unit,
    private val onError: (Throwable) -> Unit,
    private val domainCodecs: List<LocalSessionDomainCodec> = emptyList(),
    private val snapshotStore: LocalSessionSnapshotStore = FileSessionSnapshotStore(root, json),
) {
    private val sessionsRoot = root
    private val sessionLocks = Array(SESSION_LOCK_STRIPES) { Any() }
    private val summaryIndex = LocalSessionSummaryIndex(root, json)
    private val lock = Any()
    private val deletedIds = mutableSetOf<String>()
    // Separate admission identity from the value: writeNow can receive the exact
    // same snapshot object that the coalescing writer has already dequeued.
    private class Save(val snapshot: LocalHarnessSession)

    // Retain the last queued save until a commit supersedes it. A failed explicit
    // save may resume this queue entry, never another failed explicit save.
    private val pending = linkedMapOf<String, Save>()
    /**
     * Newest accepted snapshot that is not yet known to be durable.
     *
     * Reads prefer this snapshot so switching away and immediately reopening a session cannot
     * observe an older disk image while the coalescing writer is still catching up.
     */
    private val latestSnapshots = mutableMapOf<String, Save>()
    private val summaryCache = linkedMapOf<String, LocalSessionSummary>()
    private var summariesLoaded = false
    // A cold read can outlive a deletion barrier. Invalidate that read, not subsequent saves.
    private var catalogGeneration = 0L
    private val wakeups = Channel<Unit>(Channel.CONFLATED)

    init {
        scope.launch {
            var consecutiveFailures = 0
            for (ignored in wakeups) {
                while (true) {
                    val save = synchronized(lock) {
                        pending.values.firstOrNull { latestSnapshots[it.snapshot.id] === it }
                    } ?: break
                    try {
                        if (commitIfCurrent(save)) onWritten()
                        consecutiveFailures = 0
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        // Move a failed entry to the tail so other sessions can still commit.
                        val id = save.snapshot.id
                        synchronized(lock) {
                            if (pending[id] === save) {
                                pending.remove(id)
                                pending[id] = save
                            }
                        }
                        onError(error)
                        consecutiveFailures = (consecutiveFailures + 1).coerceAtMost(5)
                        delay((1_000L shl (consecutiveFailures - 1)).coerceAtMost(30_000L))
                    }
                }
            }
        }
    }

    fun enqueue(snapshot: LocalHarnessSession) {
        synchronized(lock) {
            if (snapshot.id in deletedIds) return
            val save = Save(snapshot)
            latestSnapshots[snapshot.id] = save
            pending[snapshot.id] = save
        }
        wakeups.trySend(Unit)
    }

    /**
     * Keep the durable write and its summary publication in the same per-session order.
     * updatedAt is a display timestamp, not a revision: the device clock can move backwards.
     * Never hold the queue lock during disk I/O or call observers under the session lock.
     */
    private fun commitIfCurrent(save: Save): Boolean = synchronized(sessionLock(save.snapshot.id)) {
        val snapshot = save.snapshot
        val id = snapshot.id
        val queuedBeforeCommit = synchronized(lock) {
            if (id in deletedIds || latestSnapshots[id] !== save) return false
            pending[id]
        }
        val summary = projectSummary(snapshot)
        val store = storeFor(id)
        store.write(
            id,
            json.encodeToJsonElement(LocalHarnessSession.serializer(), snapshot).jsonObject,
            updatedAt = snapshot.updatedAt,
        )
        if (!store.nativeSummaries) {
            val generation = requireNotNull(store.lastModified(id)) { "会话写入后无法读取文件代际：$id" }
            persistSummaryIndex(summary, generation)
        }
        synchronized(lock) {
            summaryCache[id] = summary
            if (latestSnapshots[id] === save) latestSnapshots.remove(id)
            if (pending[id] === queuedBeforeCommit) pending.remove(id)
        }
        true
    }

    /** Reserve before dispatch so a later queue entry or deletion cannot be overtaken. */
    suspend fun writeNow(snapshot: LocalHarnessSession) {
        val id = snapshot.id
        val save = Save(snapshot)
        synchronized(lock) {
            check(id !in deletedIds) { "会话已删除，无法保存" }
            latestSnapshots[id] = save
        }
        try {
            withContext(Dispatchers.IO) {
                check(commitIfCurrent(save)) { "会话已删除或有更新的保存请求，旧快照未写入" }
                onWritten()
            }
        } catch (error: Exception) {
            synchronized(lock) {
                if (latestSnapshots[id] === save) {
                    latestSnapshots.remove(id)
                    pending[id]?.let {
                        latestSnapshots[id] = it
                        wakeups.trySend(Unit)
                    }
                }
            }
            if (error !is CancellationException) onError(error)
            throw error
        }
    }

    /** Block a queued or in-flight snapshot from recreating a deleted session. */
    fun delete(id: String): Boolean = synchronized(sessionLock(id)) {
        // Fence all previous writers BEFORE the durable deletion. If it fails while
        // recoverable bytes remain, the fence must not hide those bytes indefinitely.
        // Keep pending saves in place until the deletion commits. This lock prevents a
        // writer from claiming them while the store decides whether the row survives.
        val (newBarrier, cachedSummary) = synchronized(lock) {
            deletedIds.add(id) to summaryCache.remove(id)
        }
        fun discardSaves() = synchronized(lock) {
            pending.remove(id)
            latestSnapshots.remove(id)
        }
        val store = storeFor(id)
        try {
            val removed = store.delete(id)
            check(store.read(id) == null) { "会话文件删除失败：$id" }
            summaryIndex.delete(id)
            discardSaves()
            removed
        } catch (failure: Exception) {
            val recoverable = try {
                store.hasRecoverableSnapshot(id)
            } catch (probeFailure: Exception) {
                failure.addSuppressed(probeFailure)
                false
            }
            if (recoverable) {
                synchronized(lock) {
                    if (newBarrier) {
                        deletedIds.remove(id)
                        if (id in pending) wakeups.trySend(Unit)
                        cachedSummary?.let { summaryCache[id] = it }
                    }
                    // Even if this session wasn't in cache, the next list must rescan
                    // authoritative durable data, not expose an incomplete deletion.
                    summariesLoaded = false
                    catalogGeneration++
                }
            } else {
                // No readable primary/backup: retain tombstone against stale writers.
                discardSaves()
            }
            throw failure
        }
    }

    /**
     * Session lifecycle calls this only after active runs/jobs have been cancelled and durable
     * deletion has crossed the storage lock. At that point no old writer remains authoritative,
     * so deletion tombstones no longer need to live for the process lifetime.
     */
    fun releaseDeletionBarrier(ids: Set<String>) {
        synchronized(lock) {
            ids.forEach { id ->
                if (id !in pending && id !in latestSnapshots) {
                    if (deletedIds.remove(id)) catalogGeneration++
                    snapshotStore.evict(id)
                }
            }
        }
    }

    /**
     * Navigation admission is a primary-key probe, not a full summaries scan.
     * The per-session lock fences concurrent destructive transitions.
     */
    fun containsForNavigation(id: String): Boolean = synchronized(sessionLock(id)) {
        val (deleted, accepted) = synchronized(lock) {
            (id in deletedIds) to (id in latestSnapshots || id in pending)
        }
        !deleted && (accepted || snapshotStore.containsSnapshotId(id))
    }

    // Query durable authority, never pending UI state or a legacy filename.
    // A corrupt persisted row throws and blocks deletion rather than clearing its events.
    fun hasDurableSnapshot(id: String): Boolean = synchronized(sessionLock(id)) {
        snapshotStore.hasRecoverableSnapshot(id)
    }

    fun read(id: String): LocalHarnessSession? = readWithLegacyApproval(id)?.session

    fun preview(id: String, limit: Int = 12): List<LocalHarnessMessage> {
        require(limit in 1..12)
        // Lock-order matches read/delete; a removed session must never leak a stale preview.
        return synchronized(sessionLock(id)) {
            if (synchronized(lock) { id in deletedIds }) emptyList()
            else {
                val latest = synchronized(lock) { latestSnapshots[id]?.snapshot }
                if (latest != null) latest.transcriptWindow.ifEmpty { latest.messages }
                    .asReversed().asSequence()
                    .filter { it.role == "user" || it.role == "assistant" }
                    .take(limit).toList().asReversed()
                else snapshotStore.recentMessages(id, limit)
            }
        }
    }

    fun readWithLegacyApproval(id: String): LocalSessionRead? = synchronized(sessionLock(id)) {
        val (deleted, latest) = synchronized(lock) {
            (id in deletedIds) to latestSnapshots[id]?.snapshot
        }
        if (deleted) return@synchronized null
        // A new SQLite snapshot has no legacy auto-approval bit. When a newer
        // accepted snapshot is already in memory, re-reading disk here can block
        // navigation on a queued write with no semantic benefit.
        val persistedPayload = if (latest != null && snapshotStore.nativeSummaries) {
            null
        } else {
            storeFor(id).read(id)?.document?.payload
        }
        if (latest != null) {
            LocalSessionRead(
                session = latest,
                legacySafeAutoApproval = persistedPayload?.let(::legacySafeAutoApproval) == true,
            )
        } else {
            persistedPayload?.let { payload ->
                LocalSessionRead(
                    session = json.decodeFromJsonElement(LocalHarnessSession.serializer(), payload)
                        .copy(id = id),
                    legacySafeAutoApproval = legacySafeAutoApproval(payload),
                )
            }
        }
    }

    fun summaries(): List<LocalSessionSummary> {
        while (true) {
            val generation = synchronized(lock) {
                if (summariesLoaded) return summaryCache.values.sortedByDescending(LocalSessionSummary::updatedAt)
                catalogGeneration
            }
            val loaded = loadSummaries()
            synchronized(lock) {
                if (!summariesLoaded && generation == catalogGeneration) {
                    // A concurrent commit already owns its cache entry, regardless of wall time.
                    loaded.forEach { summary ->
                        if (summary.id !in deletedIds) summaryCache.putIfAbsent(summary.id, summary)
                    }
                    summariesLoaded = true
                }
            }
        }
    }

    private fun loadSummaries(): List<LocalSessionSummary> {
        if (snapshotStore.nativeSummaries) return snapshotStore.readSummaries()
        val ids = snapshotStore.ids()
        val validIds = ids.toSet()
        summaryIndex.prune(validIds)
        return ids.mapNotNull { id ->
            val sourceModifiedAt = try {
                storeFor(id).lastModified(id)
            } catch (future: FutureSessionVersionException) {
                throw future
            } catch (error: Exception) {
                // A failed backup-only recovery belongs to this session, never the entire list.
                AppLog.warn("LocalSessionRepository", "session/corrupt-skipped id=$id stage=metadata", error)
                onError(IllegalStateException("会话 $id 无法恢复，已从列表跳过；原文件保留", error))
                null
            } ?: return@mapNotNull null
            summaryIndex.read(id, sourceModifiedAt)?.let { return@mapNotNull it }

            val loaded = try {
                storeFor(id).read(id)
            } catch (future: FutureSessionVersionException) {
                throw future
            } catch (error: Exception) {
                AppLog.warn(
                    "LocalSessionRepository",
                    "session/corrupt-skipped id=$id stage=read",
                    error,
                )
                onError(IllegalStateException("会话 $id 已损坏，已从列表跳过；诊断信息已记录", error))
                null
            } ?: return@mapNotNull null

            runCatching {
                val summary = summaryFromPayload(loaded.document.payload, loaded.document.id, loaded.document.updatedAt)
                storeFor(id).lastModified(id)?.let { currentGeneration ->
                    runCatching { summaryIndex.write(summary, currentGeneration) }
                        .onFailure { error ->
                            AppLog.warn("LocalSessionRepository", "session/summary-index-rebuild-failed id=$id", error)
                        }
                }
                summary
            }.getOrElse { error ->
                AppLog.warn(
                    "LocalSessionRepository",
                    "session/corrupt-skipped id=$id stage=summary",
                    error,
                )
                onError(IllegalStateException("会话 $id 摘要损坏，已从列表跳过；诊断信息已记录", error))
                null
            }
        }
    }

    private fun summaryFromPayload(
        payload: JsonObject,
        fallbackId: String,
        fallbackUpdatedAt: Long,
    ): LocalSessionSummary {
        val decoded = json.decodeFromJsonElement(LocalHarnessSession.serializer(), payload)
        return projectSummary(
            decoded.copy(
                id = decoded.id.takeIf(String::isNotBlank) ?: fallbackId,
                updatedAt = decoded.updatedAt.takeIf { it > 0L } ?: fallbackUpdatedAt,
            ),
        )
    }

    private fun persistSummaryIndex(summary: LocalSessionSummary, sourceModifiedAt: Long) {
        if (snapshotStore.nativeSummaries) return
        runCatching { summaryIndex.write(summary, sourceModifiedAt) }
            .onFailure { error ->
                // The sidecar is derivative. A failed index write must not roll back a durable Session.
                AppLog.warn(
                    "LocalSessionRepository",
                    "session/summary-index-write-failed id=${summary.id}",
                    error,
                )
            }
    }

    private fun sessionLock(id: String): Any {
        val index = (id.hashCode() and Int.MAX_VALUE) % sessionLocks.size
        return sessionLocks[index]
    }

    private fun storeFor(id: String): LocalSessionSnapshotStore = snapshotStore

    private fun projectSummary(snapshot: LocalHarnessSession): LocalSessionSummary =
        com.labteto.dshmobile.local.session.projectLocalSessionSummary(snapshot, domainCodecs)

    private companion object {
        const val SESSION_LOCK_STRIPES = 64
    }
}
