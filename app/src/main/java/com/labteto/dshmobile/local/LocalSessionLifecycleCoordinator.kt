package com.labteto.dshmobile.local

import com.labteto.dshmobile.local.session.isArchivedRecord

import com.labteto.dshmobile.harness.resource.HarnessResourceScheduler
import com.labteto.dshmobile.harness.session.ConversationHandoffBuilder
import com.labteto.dshmobile.harness.session.HandoffMessage
import com.labteto.dshmobile.local.interaction.LocalApprovalPreferences
import com.labteto.dshmobile.local.jobs.LocalJobManager
import com.labteto.dshmobile.local.runtime.LocalKernelState
import com.labteto.dshmobile.local.runtime.LocalSessionRuntimeKind
import com.labteto.dshmobile.local.runtime.LocalSessionRuntimeLease
import com.labteto.dshmobile.local.runtime.LocalSessionRuntimeRegistry
import com.labteto.dshmobile.local.runtime.toLocalHarnessResourceState
import com.labteto.dshmobile.local.session.LocalConversationMode
import com.labteto.dshmobile.local.session.LocalSessionCoordinator
import com.labteto.dshmobile.local.session.LocalSessionDeletionCleanup
import com.labteto.dshmobile.local.session.LocalSessionSummary
import com.labteto.dshmobile.local.session.LocalPendingDraft
import com.labteto.dshmobile.local.session.LocalPendingSessionRegistry
import com.labteto.dshmobile.local.work.LocalWorkSessionLifecyclePlanner
import com.labteto.dshmobile.local.session.LocalTranscriptRuntimeIndex
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Session navigation only waits for the visible runtime or another session transition.
 *
 * Session-owned Work runs are deliberately excluded so they can keep running after the user moves
 * to another conversation.
 */
internal fun localSessionNavigationBusy(
    sessionTransitioning: Boolean,
    visibleRunActive: Boolean,
): Boolean = sessionTransitioning || visibleRunActive

/** A background deletion leaves the visible session untouched. */
internal fun localDeletedCurrentSessionMode(
    currentSessionId: String,
    deletedIds: Set<String>,
): LocalUsageMode? = LocalUsageMode.WORK.takeIf { currentSessionId in deletedIds }

/** Delete background identities first: a partial failure must not delete the visible session. */
internal fun localSessionDeletionOrder(ids: Set<String>, currentSessionId: String): List<String> =
    ids.sortedBy { it == currentSessionId }

/** The log cleanup callback must never fire for an identity whose disk deletion failed. */
internal fun commitOrderedSessionDeletions(
    ids: Set<String>,
    currentSessionId: String,
    deleteDurably: (String) -> Unit,
    cleanupCommitted: (Set<String>) -> Unit,
) {
    val confirmed = linkedSetOf<String>()
    try {
        localSessionDeletionOrder(ids, currentSessionId).forEach { id ->
            deleteDurably(id)
            confirmed += id
        }
    } catch (failure: Exception) {
        try {
            if (confirmed.isNotEmpty()) cleanupCommitted(confirmed.toSet())
        } catch (cleanup: Exception) {
            if (failure !== cleanup) failure.addSuppressed(cleanup)
        }
        throw failure
    }
    if (confirmed.isNotEmpty()) cleanupCommitted(confirmed.toSet())
}

internal class LocalSessionLifecycleCoordinator(
    private val scope: CoroutineScope,
    private val state: com.labteto.dshmobile.local.runtime.LocalAggregateProjectionPort,
    private val transitionMutex: Mutex,
    private val navigationInbox: LocalSessionNavigationInbox,
    private val jobs: LocalJobManager,
    private val sessionCoordinator: LocalSessionCoordinator,
    private val pendingSessions: LocalPendingSessionRegistry,
    private val approvalPreferences: LocalApprovalPreferences,
    private val resourceScheduler: HarnessResourceScheduler,
    private val handoffBuilder: ConversationHandoffBuilder,
    private val deletionCleanup: LocalSessionDeletionCleanup,
    private val currentSessionId: () -> String,
    private val activateSession: (String, Long?) -> Unit,
    private val beginTransition: () -> Boolean,
    private val endTransition: () -> Unit,
    private val navigationBusy: () -> Boolean,
    private val cancelActiveRunAndJoin: suspend () -> Unit,
    private val cancelWorkRunsAndJoin: suspend (Set<String>) -> Unit,
    private val resetModelHistory: () -> Unit,
    private val persist: () -> Boolean,
    private val hasNoEditorWork: (String) -> Boolean,
    private val loadSession: suspend (String, () -> Boolean) -> Boolean,
    private val restartInterruptedSafeJobs: () -> Unit,
    private val startNextQueuedTurnIfIdle: suspend (() -> Boolean) -> Job?,
    private val sessionSummaries: () -> List<LocalSessionSummary>,
    private val recordInitialModelSelection: (String, String) -> Unit = { _, _ -> },
) {
    // Session navigation serializes restore and retains only the latest requested destination.
    private val navigationLock = Any()

    private fun continueQueuedNavigation() {
        synchronized(navigationLock) {
            if (state.value.loading) return
            val request = navigationInbox.take() ?: return
            val started = try {
                startSessionSwitch(request.id, request)
            } catch (failure: Exception) {
                request.settlePreview()
                throw failure
            }
            if (!started) {
                if (state.value.loading || navigationBusy()) {
                    navigationInbox.offerIfEmpty(request)
                } else {
                    request.settlePreview()
                    state.update { it.copy(error = "切换失败，请重试") }
                }
            }
        }
    }

    fun createSession(
        mode: LocalConversationMode,
        handoffSummaryOverride: String? = null,
    ): Boolean {
        if (mode == LocalConversationMode.PROJECT || state.value.usageMode != LocalUsageMode.WORK) return false
        val usageMode = LocalUsageMode.WORK
        if (!beginTransition()) return false
        val sourceId = currentSessionId()
        val sourceState = state.value
        state.update {
            it.copy(
                loading = true,
                work = it.work.copy(
                    pendingApproval = null,
                    pendingQuestion = null,
                ),
                kernel = it.kernel.copy(running = false),
            )
        }
        scope.launch {
            try {
                transitionMutex.withLock {
                    try {
                    // Session-owned runs retain their original owner in the background.
                    if (!sourceState.kernel.running) {
                        cancelActiveRunAndJoin()
                        jobs.stopOwnedNonPersistentAndJoin(setOf(sourceId))
                    }
                    val persistedSource = persist()

                    val nextSessionId = UUID.randomUUID().toString()
                    val lineageId = when (mode) {
                        LocalConversationMode.CONTINUATION ->
                            sourceState.lineageId.ifBlank { sourceId }
                        LocalConversationMode.INDEPENDENT,
                        LocalConversationMode.PROJECT -> UUID.randomUUID().toString()
                    }
                    val projectId = when (mode) {
                        LocalConversationMode.INDEPENDENT -> null
                        LocalConversationMode.PROJECT -> null // 兼容历史模式，不再创建项目归属。
                        LocalConversationMode.CONTINUATION -> sourceState.projectId
                    }
                    val handoff = if (mode == LocalConversationMode.CONTINUATION && handoffSummaryOverride != null) {
                        handoffSummaryOverride.trim().takeIf(String::isNotBlank)
                    } else if (mode == LocalConversationMode.CONTINUATION) {
                        buildHandoffSummary(sourceState)
                    } else null
                    sourceState.modelState.modelSelection.activeProfileId?.let { id ->
                        recordInitialModelSelection(nextSessionId, id)
                    }
                    pendingSessions.remember(nextSessionId, usageMode)
                    activateSession(nextSessionId, -1L)
                    resetModelHistory()
                    state.update {
                        it.copy(
                            loading = false,
                            sessionId = nextSessionId,
                            usageMode = usageMode,
                            conversationMode = mode,
                            parentSessionId = sourceId.takeIf {
                                mode == LocalConversationMode.CONTINUATION
                            },
                            lineageId = lineageId,
                            projectId = projectId,
                            handoffSummary = handoff,
                            messages = emptyList(),
                            transcriptIndex = LocalTranscriptRuntimeIndex(),
                            work = LocalWorkSessionLifecyclePlanner.initialState(
                                usageMode = usageMode,
                                sessionId = nextSessionId,
                                jobs = jobs.snapshotInfos(),
                            ),
                            safeAutoApprovalEnabled = approvalPreferences.isSafeAutoApprovalEnabled(),
                            kernel = LocalKernelState(
                                resources = resourceScheduler.snapshot().toLocalHarnessResourceState(usageMode),
                            ),
                            error = null,
                        )
                    }
                    persist()
                    if (persistedSource) releaseEmptyEditor(sourceId)
                    restartInterruptedSafeJobs()
                    } finally {
                        endTransition()
                        state.update { it.copy(loading = false) }
                    }
                }
            } finally {
                // Keep the last user-selected target even if session creation fails.
                continueQueuedNavigation()
            }
        }
        return true
    }

    private fun isKnownSession(sessionId: String): Boolean =
        pendingSessions.modeFor(sessionId) != null ||
            state.value.sessions.any { it.id == sessionId } ||
            sessionCoordinator.containsForNavigation(sessionId)

    fun switchSession(sessionId: String, settled: CompletableDeferred<Unit>? = null): Boolean {
        if (!sessionId.matches(Regex("[A-Za-z0-9._-]{1,128}"))) return false
        // This synchronous UI/SessionUiPort entrypoint only queues the desired identity.
        // Validating a cold deep link may scan session JSON and must run on the Session IO
        // owner with the rest of navigation, never while the UI command lock is held.
        // A queued receipt means "will be resolved", not that the session exists.
        navigationInbox.offer(LocalSessionNavigationRequest(sessionId, settled))
        scope.launch { continueQueuedNavigation() }
        return true
    }

    private fun startSessionSwitch(
        sessionId: String,
        request: LocalSessionNavigationRequest,
    ): Boolean {
        if (state.value.loading) return false
        if (sessionId == currentSessionId()) {
            request.settlePreview()
            return true
        }
        if (state.value.sessions.any { it.id == sessionId && it.isArchivedRecord() } ||
            pendingSessions.modeFor(sessionId) == LocalUsageMode.CHAT
        ) {
            request.settlePreview()
            state.update { it.copy(error = "请从历史记录查看已归档的会话") }
            return true
        }
        if (!isKnownSession(sessionId)) {
            state.update { it.copy(error = "目标会话已不存在，请从历史记录重新选择") }
            request.settlePreview()
            return true
        }
        if (!beginTransition()) return false
        state.update { it.copy(loading = true) }
        scope.launch {
            try {
                transitionMutex.withLock {
                    try {
                        if (pendingSessions.modeFor(sessionId) == null &&
                            !sessionCoordinator.containsForNavigation(sessionId)) {
                            state.update { it.copy(error = "目标会话已不存在，请从历史记录重新选择") }
                            return@launch
                        }
                        // A superseding tap may arrive while waiting for the
                        // transition mutex or catalog check. Do not start an
                        // expensive restore the user will never see.
                        if (!navigationInbox.isCurrent(request)) return@launch
                        val sourceId = currentSessionId()
                        val persistedSource = persist()
                        // Persisting the outgoing session may perform IO. Prefer the
                        // last requested destination before changing runtime identity.
                        if (!navigationInbox.isCurrent(request)) return@launch
                        // The loader publishes the new identity only after every restore check passes.
                        if (!loadSession(sessionId) { navigationInbox.isCurrent(request) }) return@launch
                        if (persistedSource) releaseEmptyEditor(sourceId)
                        if (navigationInbox.isCurrent(request)) restartInterruptedSafeJobs()
                    } finally {
                        endTransition()
                        state.update { it.copy(loading = false) }
                    }
                }
                // Do not admit work for a now-unwanted foreground session when
                // a newer navigation is already queued.
                startNextQueuedTurnIfIdle {
                    navigationInbox.isCurrent(request) && currentSessionId() == sessionId
                }?.start()
            } finally {
                // Failures leave the old session live. Release the exact preview even
                // when the target remains listed and loading was conflated by StateFlow.
                request.settlePreview()
                continueQueuedNavigation()
            }
        }
        return true
    }

    private fun releaseEmptyEditor(sourceId: String) {
        // A failed probe is not proof of emptiness. A successful switch must stay successful.
        try {
            pendingSessions.releaseEmpty(sourceId, currentSessionId()) { id ->
                !sessionCoordinator.containsForNavigation(id) && hasNoEditorWork(id)
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            com.labteto.dshmobile.observability.AppLog.warn("Session", "pending_editor_retained=true")
        }
    }

    suspend fun pendingDrafts() = withContext(Dispatchers.IO) {
        transitionMutex.withLock {
            pendingSessions.drafts(currentSessionId(), sessionCoordinator::containsForNavigation)
        }
    }

    suspend fun discardDraft(draft: LocalPendingDraft) = withContext(Dispatchers.IO) {
        transitionMutex.withLock {
            pendingSessions.discard(draft, currentSessionId(), sessionCoordinator::containsForNavigation)
        }
    }

    suspend fun deleteSessionIds(requestedIds: Set<String>): Set<String> {
        if (requestedIds.isEmpty() || !beginTransition()) return emptySet()
        state.update { it.copy(loading = true) }
        return try {
            transitionMutex.withLock {
                persist()
                val available = sessionCoordinator.summaries()
                val ids = available.map { it.id }.filterTo(linkedSetOf()) { it in requestedIds }
                if (ids.isEmpty()) return@withLock emptySet<String>()
                if (currentSessionId() in ids) {
                    cancelActiveRunAndJoin()
                }
                cancelWorkRunsAndJoin(ids)
                // First stop execution, but retain its receipts until a session is durably deleted.
                // A failed unlink must not irreversibly erase the surviving session's job history.
                jobs.stopOwnedAndJoin(ids)
                // Hold the same per-session ownership used by foreground and Automation runs.
                // This waits for an in-flight Automation owner and prevents a queued one from
                // entering until durable deletion and the repository tombstone handoff finish.
                val deletionLeases = LocalSessionRuntimeRegistry.acquireAll(
                    ids,
                    LocalSessionRuntimeKind.SESSION_DELETE,
                )
                try {
                    val previous = state.value
                    val sourceId = currentSessionId()
                    val freshUsageMode = localDeletedCurrentSessionMode(
                        sourceId, ids,
                    )
                    // A replacement may be prepared, but must not become visible
                    // before the durable deletion of its predecessor has completed.
                    val preparedReplacement = freshUsageMode?.let { UUID.randomUUID().toString() }
                    fun activateReplacementIfNeeded() {
                        val nextSessionId = preparedReplacement ?: return
                        if (currentSessionId() != sourceId) return
                        val mode = requireNotNull(freshUsageMode)
                        pendingSessions.remember(nextSessionId, mode)
                        previous.modelState.modelSelection.activeProfileId?.let { id ->
                            recordInitialModelSelection(nextSessionId, id)
                        }
                        activateSession(nextSessionId, -1L)
                        resetModelHistory()
                        state.update {
                            it.copy(
                                sessionId = nextSessionId,
                                usageMode = mode,
                                conversationMode = LocalConversationMode.INDEPENDENT,
                                parentSessionId = null,
                                lineageId = UUID.randomUUID().toString(),
                                projectId = null,
                                handoffSummary = null,
                                messages = emptyList(),
                                transcriptIndex = LocalTranscriptRuntimeIndex(),
                                work = LocalWorkSessionLifecyclePlanner.initialState(
                                    usageMode = mode,
                                    sessionId = nextSessionId,
                                    jobs = jobs.snapshotInfos(),
                                ),
                                safeAutoApprovalEnabled = approvalPreferences.isSafeAutoApprovalEnabled(),
                                kernel = LocalKernelState(
                                    resources = resourceScheduler.snapshot()
                                        .toLocalHarnessResourceState(mode),
                                ),
                                error = null,
                            )
                        }
                    }
                    val durableDeletedIds = linkedSetOf<String>()
                    try {
                        withContext(Dispatchers.IO) {
                            // Delete background sessions first; current session last.
                            // On a partial deletion failure the visible conversation remains intact.
                            commitOrderedSessionDeletions(
                                ids = ids,
                                currentSessionId = sourceId,
                                deleteDurably = { id ->
                                    deletionCleanup.markIntent(id)
                                    sessionCoordinator.delete(id)
                                    durableDeletedIds += id
                                },
                                cleanupCommitted = deletionCleanup::cleanupCommittedBatch,
                            )
                        }
                        activateReplacementIfNeeded()
                        state.update { it.copy(sessions = sessionSummaries()) }
                        persist()
                        durableDeletedIds.toSet()
                    } catch (failure: Exception) {
                        // The ledger receives the committed subset once, including on partial failure.
                        if (sourceId in durableDeletedIds) activateReplacementIfNeeded()
                        state.update {
                            it.copy(
                                sessions = sessionSummaries(),
                                error = "会话删除未完成；部分后台任务可能已停止，请核实后重试",
                            )
                        }
                        throw failure
                    } finally {
                        // Release fences only for identities whose disk deletion succeeded.
                        sessionCoordinator.releaseDeletionBarrier(durableDeletedIds)
                    }
                } finally {
                    deletionLeases.asReversed().forEach(LocalSessionRuntimeLease::close)
                }
            }
        } finally {
            // Do not reactivate a destination invalidated while the deletion held the transition.
            navigationInbox.clear()
            endTransition()
            state.update { it.copy(loading = false) }
        }
    }

    fun currentHandoffSummary(): String = buildHandoffSummary(state.value)

    private fun buildHandoffSummary(snapshot: LocalHarnessState): String =
        handoffBuilder.build(
            LocalWorkSessionLifecyclePlanner.handoffState(
                work = snapshot.work,
                messages = snapshot.messages.map { HandoffMessage(it.role, it.content) },
            ),
        )

    companion object {
        const val SESSION_ID_PREFERENCE = "session_id"
    }
}
