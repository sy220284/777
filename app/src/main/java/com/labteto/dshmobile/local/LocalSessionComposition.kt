package com.labteto.dshmobile.local

import com.labteto.dshmobile.local.persistence.LocalHarnessPreferences
import android.content.Context
import com.labteto.dshmobile.harness.session.ConversationHandoffBuilder
import com.labteto.dshmobile.local.interaction.LocalApprovalPreferences
import com.labteto.dshmobile.local.model.hasOnlyModelSelections
import com.labteto.dshmobile.local.model.recordLocalModelSelection
import com.labteto.dshmobile.local.runtime.MAX_HANDOFF_CHARS
import com.labteto.dshmobile.local.runtime.LocalRuntimeStateStore
import com.labteto.dshmobile.local.runtime.LocalSessionStorageRuntime
import com.labteto.dshmobile.local.session.LocalConversationMode
import com.labteto.dshmobile.local.session.LocalSessionLifecyclePort
import com.labteto.dshmobile.local.session.LocalPendingDraft
import com.labteto.dshmobile.local.session.LocalPendingSessionRegistry
import com.labteto.dshmobile.local.work.LocalWorkComposition
import com.labteto.dshmobile.local.work.LocalWorkRunRegistry
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex

/** App composition owner for Session lifecycle transactions across Feature boundaries. */
@Singleton
internal class LocalSessionComposition @Inject constructor(
    @ApplicationContext context: Context,
    private val runtimeStateStore: LocalRuntimeStateStore,
    sessionStorage: LocalSessionStorageRuntime,
    approvalPreferences: LocalApprovalPreferences,
    private val workRuns: LocalWorkRunRegistry,
    private val workComposition: LocalWorkComposition,
    deletions: LocalSessionDeletionComposition,
    loader: LocalForegroundSessionLoader,
    wake: LocalForegroundTurnWakeCoordinator,
    pendingSessions: LocalPendingSessionRegistry,
) : LocalSessionLifecyclePort {
    private val preferences = LocalHarnessPreferences.from(context)
    private val transitionMutex = Mutex()
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, error ->
            runtimeStateStore.projection.publishError(
                error.message?.takeIf(String::isNotBlank)
                    ?: "会话生命周期后台任务失败：${error::class.java.simpleName}",
            )
        },
    )
    private val coordinator = LocalSessionLifecycleCoordinator(
        scope = scope,
        state = runtimeStateStore.projection,
        transitionMutex = transitionMutex,
        navigationInbox = LocalSessionNavigationInbox(runtimeStateStore.foregroundRunHandle.lock),
        jobs = runtimeStateStore.jobManager,
        sessionCoordinator = sessionStorage.coordinator,
        pendingSessions = pendingSessions,
        approvalPreferences = approvalPreferences,
        resourceScheduler = runtimeStateStore.resourceScheduler,
        handoffBuilder = ConversationHandoffBuilder(MAX_HANDOFF_CHARS),
        deletionCleanup = deletions.cleanup,
        currentSessionId = runtimeStateStore::currentSessionId,
        activateSession = { id, transcriptCursor ->
            runtimeStateStore.activateSession(id)
            preferences.edit()
                .putString(LocalSessionLifecycleCoordinator.SESSION_ID_PREFERENCE, id)
                .apply()
            runtimeStateStore.foregroundRunHandle.transcriptProjectionCursor = transcriptCursor
        },
        beginTransition = runtimeStateStore::beginSessionTransition,
        endTransition = runtimeStateStore::endSessionTransition,
        navigationBusy = {
            val handle = runtimeStateStore.foregroundRunHandle
            synchronized(handle.lock) {
                localSessionNavigationBusy(
                    sessionTransitioning = runtimeStateStore.sessionTransitioning,
                    visibleRunActive = handle.job?.isCompleted == false,
                )
            }
        },
        cancelActiveRunAndJoin = {
            val log = sessionStorage.eventLogs.get(runtimeStateStore.currentSessionId)
            runtimeStateStore.cancelForegroundRunAndJoin(log)
        },
        cancelWorkRunsAndJoin = { sessionIds -> cancelWorkRunsAndJoin(sessionIds) },
        resetModelHistory = { runtimeStateStore.foregroundRunHandle.modelHistory.reset() },
        persist = { loader.persistCurrent() },
        hasNoEditorWork = { id -> sessionStorage.eventLogs.get(id).hasOnlyModelSelections() },
        loadSession = { id, current -> loader.loadSession(id, canPublish = current) },
        restartInterruptedSafeJobs = workComposition::schedulePersistentRecovery,
        startNextQueuedTurnIfIdle = wake::startNextIfIdle,
        sessionSummaries = loader::summaries,
        recordInitialModelSelection = { sessionId, profileId ->
            sessionStorage.eventLogs.get(sessionId).recordLocalModelSelection(profileId)
        },
    )

    override fun createSession(
        mode: LocalConversationMode,
        handoffSummaryOverride: String?,
    ): Boolean = coordinator.createSession(mode, handoffSummaryOverride)

    override fun currentHandoffSummary(): String = coordinator.currentHandoffSummary()

    override fun switchSession(sessionId: String, settled: CompletableDeferred<Unit>?): Boolean =
        coordinator.switchSession(sessionId, settled)

    override suspend fun pendingDrafts() = coordinator.pendingDrafts()
    override suspend fun discardDraft(draft: LocalPendingDraft) = coordinator.discardDraft(draft)
    override suspend fun deleteSessionIds(ids: Set<String>): Set<String> = coordinator.deleteSessionIds(ids)

    private suspend fun cancelWorkRunsAndJoin(sessionIds: Set<String>) {
        val cancelled = synchronized(runtimeStateStore.foregroundRunHandle.lock) {
            workRuns.detachAll(sessionIds)
        }
        withContext(NonCancellable) {
            var failure: Throwable? = null
            cancelled.forEach { binding ->
                try {
                    binding.cancelAndJoin()
                } catch (error: Throwable) {
                    if (failure == null) failure = error
                    else if (failure !== error) failure?.addSuppressed(error)
                }
            }
            failure?.let { throw it }
        }
    }
}
