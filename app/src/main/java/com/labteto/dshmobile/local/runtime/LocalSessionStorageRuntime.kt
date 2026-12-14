package com.labteto.dshmobile.local.runtime

import android.content.Context
import com.labteto.dshmobile.harness.session.SessionProjectionRegistry
import com.labteto.dshmobile.local.session.LocalSessionCoordinator
import com.labteto.dshmobile.local.model.LocalMediaStore
import com.labteto.dshmobile.local.session.SqliteSessionSnapshotStore
import com.labteto.dshmobile.local.session.SqliteSessionEventDatabase
import com.labteto.dshmobile.local.session.SqliteSessionConsistencyGate
import com.labteto.dshmobile.local.session.LocalLegacySqliteMigration
import com.labteto.dshmobile.local.session.LocalSessionRepository
import com.labteto.dshmobile.local.session.LocalSessionDomainCodec
import com.labteto.dshmobile.local.session.LocalSessionEventLogRegistry
import com.labteto.dshmobile.local.session.LocalCurrentSessionSnapshotProvider
import com.labteto.dshmobile.local.session.LocalHarnessSession
import com.labteto.dshmobile.local.session.LocalPendingSessionRegistry
import com.labteto.dshmobile.local.session.localSessionSnapshotBoundary
import com.labteto.dshmobile.local.session.LocalSessionFilesRuntime
import com.labteto.dshmobile.local.session.SqliteSessionStorageManager
import com.labteto.dshmobile.local.session.LocalSessionStorageStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/**
 * Process startup boundary shared by Session, Files and Studio, including worker-first starts.
 * The helpers are lazy: construction does not open SQLite. No event adapter or Studio owner
 * can obtain this singleton until the staged pair is installed and legacy adoption completes.
 * In particular this dependency must not take a Registry, FilesRuntime or foreground runtime.
 */
@Singleton
internal class LocalSessionStorageStartup @Inject constructor(
    @ApplicationContext context: Context,
    val json: Json,
    domainCodecs: Set<@JvmSuppressWildcards LocalSessionDomainCodec>,
    private val studioProvider: javax.inject.Provider<LocalMediaStore>,
) {
    val sessionsRoot = File(context.filesDir, "local-harness/sessions").apply {
        check(isDirectory || mkdirs()) { "无法创建会话目录" }
    }
    val orderedCodecs = domainCodecs.sortedBy(LocalSessionDomainCodec::id)
    val snapshots = SqliteSessionSnapshotStore(context, json, domainCodecs = orderedCodecs)
    val events = SqliteSessionEventDatabase(context, json)
    val manager = SqliteSessionStorageManager(
        context, snapshots, events, legacyDomainCodecs = orderedCodecs, studioJson = json,
        stageStudioSnapshot = { target -> studioStore().stageMediaStudioBackup(target) },
    )

    init {
        try {
            SqliteSessionConsistencyGate.initializeStorage(
                restore = manager::resolvePendingRestoreAtStartup,
                migrate = {
                    LocalLegacySqliteMigration(
                        root = File(context.filesDir, "local-harness"),
                        sessionsRoot = sessionsRoot, json = json, snapshots = snapshots, events = events,
                    ).migrate()
                },
            )
        } catch (failure: Exception) {
            // Hilt may retry a failed construction. Never keep a helper on an old DB inode.
            runCatching { events.close() }.onFailure(failure::addSuppressed)
            runCatching { snapshots.close() }.onFailure(failure::addSuppressed)
            throw IllegalStateException("会话恢复或迁移未完成，原记录已保留，无法启动不一致的会话库", failure)
        }
    }

    fun studioStore(): LocalMediaStore = studioProvider.get()
}

/**
 * Shared owner of durable Session snapshot storage.
 *
 * EventLog remains the durable fact stream through [LocalSessionEventLogRegistry]. This runtime owns
 * only the snapshot repository/coordinator and publishes derived session summaries into the shared
 * runtime state. Features can persist their own state without routing through the Runtime Kernel.
 */
@Singleton
class LocalSessionStorageRuntime @Inject internal constructor(
    startup: LocalSessionStorageStartup,
    private val runtimeStateStore: LocalRuntimeStateStore,
    internal val eventLogs: LocalSessionEventLogRegistry,
    internal val files: LocalSessionFilesRuntime,
    private val currentSnapshotProvider: LocalCurrentSessionSnapshotProvider,
    private val pendingSessions: LocalPendingSessionRegistry,
) {
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO +
            CoroutineExceptionHandler { _, throwable ->
                runtimeStateStore.projection.publishError(
                    throwable.message?.takeIf(String::isNotBlank)
                        ?: "会话存储后台任务失败：${throwable::class.java.simpleName}",
                )
            },
    )

    private val orderedCodecs = startup.orderedCodecs
    private val repository: LocalSessionRepository
    private val storageManager = startup.manager
    internal val coordinator: LocalSessionCoordinator
    internal val projectionRegistry = SessionProjectionRegistry()
    internal val agentRunCoordinator = LocalAgentRunCoordinator(eventLogFor = eventLogs::get)

    init {
        check(eventLogs.sqliteDatabase === startup.events) { "事件日志未绑定本次启动的会话库" }
        repository = LocalSessionRepository(
            root = startup.sessionsRoot,
            json = startup.json,
            scope = scope,
            onWritten = ::publishSummaries,
            onError = { error ->
                runtimeStateStore.projection.publishError(error.message ?: "会话写入失败")
            },
            domainCodecs = orderedCodecs,
            snapshotStore = startup.snapshots,
        )
        coordinator = LocalSessionCoordinator(
            repository = repository,
            eventLogFor = eventLogs::get,
            runtimeWindowMessages = LOCAL_TRANSCRIPT_RUNTIME_WINDOW_MESSAGES,
            domainCodecs = orderedCodecs,
        )
        // Run exactly once after V5 -> V6 request compaction, outside SQLite's
        // upgrade transaction. The existing consistency gate serializes this
        // with live writers; a failure leaves the durable retry marker intact.
        scope.launch {
            if (startup.events.needsRequestVacuum()) {
                storageManager.compactAll()
            }
        }
    }

    internal fun previewMessages(sessionId: String, limit: Int = 12): List<com.labteto.dshmobile.local.session.LocalHarnessMessage> =
        repository.preview(sessionId, limit)

    internal fun enqueueSnapshot(snapshot: LocalHarnessSession) {
        coordinator.enqueue(snapshot)
    }

    internal fun currentSnapshot(expectedSessionId: String): LocalHarnessSession? {
        val boundary = localSessionSnapshotBoundary(
            eventLog = eventLogs.get(expectedSessionId),
            transcriptProjectionCursor = runtimeStateStore.foregroundRunHandle.transcriptProjectionCursor,
        )
        return currentSnapshotProvider.snapshot(
            expectedSessionId = expectedSessionId,
            boundary = boundary,
            runtimeWindowMessages = LOCAL_TRANSCRIPT_RUNTIME_WINDOW_MESSAGES,
        )
    }

    internal fun enqueueCurrentSnapshot(expectedSessionId: String): Boolean {
        val snapshot = currentSnapshot(expectedSessionId) ?: return false
        // A new editor needs a stable runtime identity for its encrypted draft, but not a
        // durable Session catalog entry. Existing historical sessions are never discarded here.
        if (com.labteto.dshmobile.local.session.isUnstartedSessionSnapshot(snapshot, orderedCodecs) &&
            coordinator.read(expectedSessionId) == null) return true
        coordinator.enqueue(snapshot)
        return true
    }

    internal fun storageDiagnosticSummary(): String = storageManager.diagnosticSummary()

    internal suspend fun storageStatus(): LocalSessionStorageStatus =
        withContext(Dispatchers.IO) { storageManager.status() }

    internal suspend fun compactStorage() =
        withContext(Dispatchers.IO) { storageManager.compactAll() }

    internal suspend fun stageLegacyRestoreStorage(archive: java.io.InputStream): Int =
        withContext(Dispatchers.IO) { storageManager.stageLegacyRestore(archive) }

    internal suspend fun cancelStagedRestore(): Boolean =
        withContext(Dispatchers.IO) { storageManager.cancelPendingRestore() }

    internal suspend fun stageRestoreStorage(archive: java.io.InputStream): Int =
        withContext(Dispatchers.IO) { storageManager.stageRestore(archive) }

    internal suspend fun exportStorage(output: OutputStream): Long =
        withContext(Dispatchers.IO) { storageManager.exportAll(output) }

    internal suspend fun exportCompleteStorage(output: OutputStream): Long =
        withContext(Dispatchers.IO) { storageManager.exportAll(output, includeMediaStudio = true) }

    internal suspend fun writeCurrentSnapshotNow(expectedSessionId: String): Boolean {
        val snapshot = currentSnapshot(expectedSessionId) ?: return false
        coordinator.writeNow(snapshot)
        return true
    }

    private fun publishSummaries() {
        runCatching { coordinator.summaries() }
            .onSuccess { summaries ->
                pendingSessions.forget(summaries.filterNot { it.blank }.map { it.id }.toSet())
                runtimeStateStore.projection.publishSessions(summaries)
            }
            .onFailure { error ->
                runtimeStateStore.projection.publishError(error.message ?: "会话摘要读取失败")
            }
    }
}
