package com.labteto.dshmobile.local.work

import com.labteto.dshmobile.harness.agent.AgentContinuationRef
import com.labteto.dshmobile.harness.agent.QueuedAgentInput
import com.labteto.dshmobile.harness.agent.QueuedAgentInputKind
import com.labteto.dshmobile.local.agent.LocalForegroundAction
import com.labteto.dshmobile.local.agent.foregroundAction
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.session.LOCAL_AGENT_INBOX_EVENT_TYPE
import com.labteto.dshmobile.local.agent.encodeLocalAgentInboxEvent
import com.labteto.dshmobile.local.interaction.LocalApproval
import com.labteto.dshmobile.local.interaction.LocalApprovalPreferences
import com.labteto.dshmobile.local.interaction.LocalInteractionCoordinator
import com.labteto.dshmobile.local.interaction.LocalInteractionStatePort
import com.labteto.dshmobile.local.interaction.LocalQuestion
import com.labteto.dshmobile.local.jobs.LocalJobInfo
import com.labteto.dshmobile.local.runtime.LOCAL_TRANSCRIPT_RUNTIME_WINDOW_MESSAGES
import com.labteto.dshmobile.local.runtime.LocalAgentRunHandle
import com.labteto.dshmobile.local.runtime.projectExecutionJobs
import com.labteto.dshmobile.local.session.LocalHarnessMessage
import com.labteto.dshmobile.local.session.LocalHarnessSession
import com.labteto.dshmobile.local.session.LocalSessionEventLog
import com.labteto.dshmobile.local.session.LocalTranscriptRuntime
import com.labteto.dshmobile.local.session.LocalTranscriptStatePort
import com.labteto.dshmobile.local.session.appendLocalTranscriptRuntimeIndex
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import com.labteto.dshmobile.local.interaction.redactedTarget
import com.labteto.dshmobile.uicontract.UiActiveWork
import com.labteto.dshmobile.uicontract.UiTaskApproval
import com.labteto.dshmobile.uicontract.UiTaskEffect
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * One Work turn's session-bound mutable runtime.
 *
 * Work owns its domain state and Work-specific policy; shared run facts live in LocalAgentRunHandle. The persisted Session envelope is an immutable base used
 * when materializing a durable snapshot; Chat and other product domains never become mutable Work
 * state just because the run continues while its conversation is off screen.
 */
internal class LocalWorkRunBinding(
    val sessionId: String,
    initialState: LocalWorkRunState,
    private val sessionBase: LocalHarnessSession,
    val runHandle: LocalAgentRunHandle,
    val eventLog: LocalSessionEventLog,
    // Frozen display association. Never replace the execution context's actual project scope.
    private val runProject: String? = initialState.projectId,
) {
    init {
        require(initialState.sessionId == sessionId) { "Work run 状态与会话编号不一致" }
        require(sessionBase.id == sessionId) { "Work run 持久化基线与会话编号不一致" }
        require(runHandle.sessionId == sessionId) { "Work run 运行句柄与会话编号不一致" }
    }

    /** Set only when the registry assigns the next turn. The running executor captures its own value. */
    private val action = MutableStateFlow(LocalForegroundAction.REPLY)
    internal var activeAction: LocalForegroundAction
        get() = action.value
        set(value) { action.value = value }

    /** Explicit user selection belongs to this Work run and never grants tool permission. */
    @Volatile internal var explicitlySelectedSkill: String? = null

    val state = MutableStateFlow(initialState)

    private val activation = runHandle.activationId
    val taskUpdates = combine(state, action, ::taskSnapshot).distinctUntilChanged()

    fun currentTask() = taskSnapshot(state.value, activeAction)

    private fun taskSnapshot(frame: LocalWorkRunState, operation: LocalForegroundAction): UiActiveWork? {
        if (!frame.kernel.running || frame.sessionId != sessionId || runHandle.activationId != activation) return null
        val pending = frame.work.pendingApproval
        val approvalId = pending?.requestId?.takeIf(String::isNotBlank)
        val questionId = frame.work.pendingQuestion?.requestId?.takeIf(String::isNotBlank)
        if (operation == LocalForegroundAction.REPLY && approvalId == null && questionId == null) return null
        val title = when {
            approvalId != null -> "等待操作确认"
            questionId != null -> "等待你的答复"
            else -> frame.work.workflowProgress?.takeIf { it.sessionId == sessionId }?.task
                ?: frame.work.goal?.takeIf { it.status == "active" }?.description
                ?: frame.transcriptIndex.firstUserTitle.orEmpty()
        }
        val summary = pending?.takeIf { approvalId != null }?.let { approval ->
            UiTaskEffect.fromAccess(approval.access)?.let { effect -> UiTaskApproval(approval.redactedTarget(), effect) }
        }
        return UiActiveWork(sessionId, activation, runProject, title.take(120), approvalId, questionId, summary)
    }

    /** Exact live tool bodies, including question waits; settled by the shared execution boundary. */
    val executingToolCallIds = MutableStateFlow<Set<String>>(emptySet())
    val workState: LocalWorkStatePort = localWorkRunStatePort(state)
    /** Per-run MCP registrations discovered after a model step, not a global permission grant. */
    internal val mcpDiscovery = LocalWorkRunMcpDiscovery()
    internal val workflowAdmission = kotlinx.coroutines.sync.Mutex()
    /** Not an extra queue: monotonic signal for committed, explicitly steered Work inputs. */
    val steeringRevision = MutableStateFlow(0L)
    /** Main Agent and every child spawned by this Work run share one admission budget and breaker. */
    val executionControl = LocalWorkExecutionControl()

    private val interactionStatePort = object : LocalInteractionStatePort {
        override fun pendingQuestion() = state.value.work.pendingQuestion
        override fun pendingApproval(): LocalApproval? = state.value.work.pendingApproval

        override fun setPendingApproval(approval: LocalApproval?) {
            state.update { current ->
                current.copy(work = current.work.copy(pendingApproval = approval))
            }
        }

        override fun clearPendingApproval(requestId: String) {
            state.update { current ->
                if (current.work.pendingApproval?.requestId == requestId) {
                    current.copy(work = current.work.copy(pendingApproval = null))
                } else current
            }
        }

        override fun setPendingQuestion(question: LocalQuestion?) {
            state.update { current ->
                current.copy(work = current.work.copy(pendingQuestion = question))
            }
        }

        override fun clearPendingQuestion(requestId: String) {
            state.update { current ->
                if (current.work.pendingQuestion?.requestId == requestId) {
                    current.copy(work = current.work.copy(pendingQuestion = null))
                } else current
            }
        }

        override fun clearPendingInteractions() {
            state.update { current ->
                current.copy(
                    work = current.work.copy(
                        pendingApproval = null,
                        pendingQuestion = null,
                    ),
                )
            }
        }

        override fun deviceApprovalLeaseEnabled(): Boolean = state.value.work.deviceApprovalLease

        override fun setDeviceApprovalLease(enabled: Boolean) {
            state.update { current ->
                current.copy(work = current.work.copy(deviceApprovalLease = enabled))
            }
        }
    }

    val interactions = LocalInteractionCoordinator(interactionStatePort)

    private val transcriptStatePort = object : LocalTranscriptStatePort {
        override fun appendMessages(messages: List<LocalHarnessMessage>, runtimeWindowMessages: Int) {
            state.update { current ->
                current.copy(
                    messages = (current.messages + messages).takeLast(runtimeWindowMessages),
                    transcriptIndex = appendLocalTranscriptRuntimeIndex(current.transcriptIndex, messages),
                )
            }
        }
    }

    private var approvalProjection: Job? = null

    internal fun observeApprovalMode(preferences: LocalApprovalPreferences) {
        approvalProjection?.cancel()
        approvalProjection = preferences.observeMode { enabled ->
            state.update { it.copy(safeAutoApprovalEnabled = enabled) }
        }
    }

    internal fun stopApprovalProjection() {
        approvalProjection?.cancel()
        approvalProjection = null
    }

    /** Automatic continuation is bounded by the shared Work continuation policy. */
    @Volatile
    var automaticContinuationCount: Int = 0

    @Volatile
    internal var activeContinuation: AgentContinuationRef? = null
        private set

    /** Cold and live successors carry the same immutable provenance into the lazy executor. */
    internal fun bindQueuedTurn(input: QueuedAgentInput) {
        val resume = if (input.kind == QueuedAgentInputKind.WORK_CONTINUATION) {
            requireNotNull(input.continuation) { "已持久化的 Work 续接命令缺少原任务与检查点坐标" }
        } else null
        activeContinuation = resume
        activeAction = input.foregroundAction()
        // The persisted index is prior count + 1. Output limits do not spend a failure retry.
        if (resume != null) {
            automaticContinuationCount =
                if (resume.failureCode == WORK_OUTPUT_LIMIT_CONTINUATION) resume.index - 1 else resume.index
        } else if (input.kind == QueuedAgentInputKind.USER) {
            automaticContinuationCount = 0
        }
    }

    internal fun offerContinuation(input: QueuedAgentInput, commit: () -> Unit): Boolean =
        runHandle.pendingInputs.offerIfEmpty(input, canAdmit = { !runHandle.cancellationRequested }, commit = commit)

    val transcriptRuntime = LocalTranscriptRuntime(
        state = transcriptStatePort,
        // Work tool results are bounded by LocalWorkToolResultRuntime before transcript projection.
        pruneToolResult = { it },
        runtimeWindowMessages = LOCAL_TRANSCRIPT_RUNTIME_WINDOW_MESSAGES,
        onProjected = { sequence ->
            runHandle.transcriptProjectionCursor = maxOf(runHandle.transcriptProjectionCursor ?: -1L, sequence)
        },
    )

    internal fun aggregateSnapshot() = state.value.toAggregateSnapshot()

    /**
     * Materialize a durable Session snapshot without making Session infrastructure depend on Work.
     * The immutable base preserves non-Work domain data while Work contributes only its own mutable
     * fields plus the transcript projection it owns during the run.
     */
    internal fun persistenceSnapshot(): LocalHarnessSession {
        val current = state.value
        return sessionBase.copy(
            title = current.transcriptIndex.firstUserTitle ?: sessionBase.title,
            updatedAt = current.transcriptIndex.latestCreatedAt.takeIf { it > 0L }
                ?: System.currentTimeMillis(),
            usageMode = LocalUsageMode.WORK,
            transcriptWindow = current.messages.takeLast(LOCAL_TRANSCRIPT_RUNTIME_WINDOW_MESSAGES),
            transcriptIndex = current.transcriptIndex,
            plan = current.work.plan,
            planMode = current.work.planMode,
            controlProjectedThroughSequence = eventLog.latestSequence(),
            transcriptProjectedThroughSequence = runHandle.transcriptProjectionCursor,
        ).withWorkSessionDomain(
            todos = current.work.todos,
            goal = current.work.goal,
        )
    }

    /**
     * Request cancellation of this session-owned Work run without waiting for teardown.
     *
     * The run remains visibly running until its coroutine crosses the real cancellation boundary;
     * publishing idle before the Session owner releases would admit conflicting user actions.
     */
    internal fun requestCancel(): Boolean {
        val activeJob = runHandle.job?.takeIf { it.isCompleted == false } ?: return false
        try {
            clearPendingForCancellation()
        } finally {
            activeJob.cancel()
        }
        return true
    }

    /** Tear down only this session-owned runtime; other Work conversations keep running. */
    suspend fun cancelAndJoin() {
        val activeJob = runHandle.job
        val activeMirror = runHandle.projectionJob
        try {
            clearPendingForCancellation()
        } finally {
            // Cleanup must complete even when inbox persistence fails or the caller is cancelled.
            withContext(NonCancellable) {
                activeJob?.cancel()
                activeMirror?.cancel()
                activeJob?.join()
                activeMirror?.join()
                stopApprovalProjection()
                if (runHandle.job === activeJob) runHandle.job = null
                if (runHandle.projectionJob === activeMirror) runHandle.projectionJob = null
                state.update { current ->
                    current.copy(kernel = current.kernel.copy(running = false))
                }
            }
        }
    }

    private fun clearPendingForCancellation() {
        interactions.cancelAll()
        runHandle.cancellationRequested = true
        try {
            runHandle.pendingInputs.drainCommitted { discarded ->
                eventLog.append(
                    LOCAL_AGENT_INBOX_EVENT_TYPE,
                    encodeLocalAgentInboxEvent(
                        action = "cancelled",
                        pending = emptyList(),
                        affected = discarded,
                    ),
                )
            }
        } finally {
            state.update { current ->
                current.copy(
                    work = current.work.copy(
                        pendingApproval = null,
                        pendingQuestion = null,
                        deviceApprovalLease = false,
                    ),
                    kernel = current.kernel.copy(queuedInputCount = runHandle.pendingInputs.size()),
                )
            }
        }
    }
}

internal fun projectJobSnapshotToRunStates(
    jobs: List<LocalJobInfo>,
    activeRuns: LocalWorkRunRegistry,
) {
    activeRuns.forEachEntry { sessionId, binding ->
        binding.state.update { current ->
            current.copy(
                work = current.work.copy(
                    jobs = projectExecutionJobs(LocalUsageMode.WORK, sessionId, jobs),
                ),
            )
        }
    }
}


/** Capture the route once, even when this binding is reused for the next queued input. */
internal class LocalBoundWorkTurn(private val binding: LocalWorkRunBinding) {
    private val route = binding.state.value.modelState
    val value: com.labteto.dshmobile.local.LocalHarnessState
        get() {
            val live = binding.aggregateSnapshot()
            return if (live.modelState === route) live else live.copy(modelState = route)
        }
}
