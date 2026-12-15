package com.labteto.dshmobile.local.work

import com.labteto.dshmobile.local.agent.LocalForegroundAction
import com.labteto.dshmobile.local.agent.foregroundAction
import com.labteto.dshmobile.local.interaction.LocalApprovalPreferences
import android.content.Context
import com.labteto.dshmobile.harness.agent.QueuedAgentInput
import com.labteto.dshmobile.harness.agent.QueuedAgentInputKind
import com.labteto.dshmobile.harness.resource.HarnessResourceSnapshot
import com.labteto.dshmobile.harness.session.ModelHistoryCheckpointCodec
import com.labteto.dshmobile.local.LocalHarnessState
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.session.LOCAL_AGENT_INBOX_EVENT_TYPE
import com.labteto.dshmobile.local.agent.encodeLocalAgentInboxEvent
import com.labteto.dshmobile.local.jobs.LocalJobInfo
import com.labteto.dshmobile.local.jobs.syncForegroundJobs
import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.model.durableModelHistorySnapshot
import com.labteto.dshmobile.local.runtime.MAX_PENDING_INPUTS
import com.labteto.dshmobile.local.runtime.LocalRuntimeStateStore
import com.labteto.dshmobile.local.runtime.LocalSessionStorageRuntime
import com.labteto.dshmobile.local.runtime.toLocalHarnessResourceState
import com.labteto.dshmobile.local.send.LocalPreparedSend
import com.labteto.dshmobile.local.send.LocalSendFeedbackState
import com.labteto.dshmobile.local.send.LocalSendRejectReason
import com.labteto.dshmobile.local.send.LocalSendResult
import com.labteto.dshmobile.local.session.coordinateOwnedLocalSend
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import java.util.UUID
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import com.labteto.dshmobile.uicontract.UiActiveWork
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Work-owned registry for session-bound foreground runs.
 *
 * The registry is the single in-memory owner of active Work bindings. It observes shared Runtime
 * resource and background-job facts in the allowed Work -> Shared Capability direction; Runtime
 * never imports Work.
 */
@Singleton
class LocalWorkRunRegistry internal constructor(
    private val runtimeStateStore: LocalRuntimeStateStore,
    private val notifyJobs: (List<LocalJobInfo>, (String) -> Unit) -> Unit = { _, _ -> },
    private val persistBinding: (LocalWorkRunBinding) -> Unit = {},
) {
    @Inject
    internal constructor(
        runtimeStateStore: LocalRuntimeStateStore,
        @ApplicationContext context: Context,
        preferences: LocalApprovalPreferences,
        sessionStorage: LocalSessionStorageRuntime,
    ) : this(
        runtimeStateStore = runtimeStateStore,
        notifyJobs = { jobs, onFailure ->
            syncForegroundJobs(context.applicationContext, jobs, onFailure)
        },
        persistBinding = { binding ->
            sessionStorage.enqueueSnapshot(binding.persistenceSnapshot())
        },
    ) { bindApprovalPreferences(preferences) }

    private val bindings = java.util.concurrent.ConcurrentHashMap<String, LocalWorkRunBinding>()
    private val taskOwners = MutableStateFlow<List<LocalWorkRunBinding>>(emptyList())

    /** Only the task page collects live bindings. Registry membership is updated under the existing lock. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    internal val activeTasks = taskOwners.flatMapLatest { owners ->
        if (owners.isEmpty()) flowOf(emptyList())
        else combine(owners.map { it.taskUpdates }) { snapshots ->
            snapshots.filterNotNull().sortedBy(UiActiveWork::sessionId)
        }
    }.distinctUntilChanged()

    internal fun isCurrentTask(expected: UiActiveWork): Boolean {
        val owner = bindings[expected.sessionId] ?: return false
        val current = owner.currentTask() ?: return false
        return current.activationId == expected.activationId && current.projectId == expected.projectId &&
            current.approvalId == expected.approvalId && current.questionId == expected.questionId &&
            bindings[expected.sessionId] === owner
    }

    private val jobProjectionLock = Any()
    private val resourceProjectionLock = Any()
    private var approvalPreferences: LocalApprovalPreferences? = null
    private val approvalProjectionLock = Any()

    internal fun bindApprovalPreferences(preferences: LocalApprovalPreferences) =
        synchronized(approvalProjectionLock) {
            if (approvalPreferences === preferences) return@synchronized
            check(approvalPreferences == null) { "Approval authority cannot be replaced" }
            approvalPreferences = preferences
            bindings.values.forEach { it.observeApprovalMode(preferences) }
        }


    init {
        runtimeStateStore.observeResourceSnapshots(::projectResourceSnapshot)
        runtimeStateStore.observeJobSnapshots(::projectJobSnapshot)
    }

    internal operator fun get(sessionId: String): LocalWorkRunBinding? = bindings[sessionId]

    internal fun enqueueAgentMessage(
        sessionId: String,
        input: QueuedAgentInput,
        eventLog: com.labteto.dshmobile.local.session.LocalSessionEventLog,
    ): Boolean = synchronized(runtimeStateStore.foregroundRunHandle.lock) {
        require(input.kind == QueuedAgentInputKind.AGENT_MESSAGE && input.memoryInput.isEmpty())
        // Inbox admission survives the crash window before Team marks its mailbox delivered.
        if (eventLog.latestMatching(setOf(LOCAL_AGENT_INBOX_EVENT_TYPE)) { data ->
                (data["affected"] as? kotlinx.serialization.json.JsonArray).orEmpty().any { raw ->
                    val item = raw as? kotlinx.serialization.json.JsonObject
                    item?.get("id") == kotlinx.serialization.json.JsonPrimitive(input.id)
                }
            } != null) return@synchronized true
        val binding = bindings[sessionId] ?: return@synchronized false
        if (binding.runHandle.cancellationRequested) return@synchronized false
        val pending = binding.runHandle.pendingInputs
        if (pending.snapshot().any { it.id == input.id }) return@synchronized true
        pending.offer(input) {
            eventLog.append(LOCAL_AGENT_INBOX_EVENT_TYPE, encodeLocalAgentInboxEvent(
                action = "agent-message-queued", pending = pending.snapshot(), affected = listOf(input),
            ))
        }
    }

    internal fun state(sessionId: String): LocalHarnessState? = bindings[sessionId]?.aggregateSnapshot()

    internal fun live(sessionId: String): LocalWorkRunBinding? =
        bindings[sessionId]?.takeIf { it.runHandle.hasLiveJob() }

    /**
     * Queue an additional user input directly into an already-live Work binding.
     *
     * Returns null when no live Work binding exists so the caller can use the first-turn bridge.
     */
    internal fun enqueueIntoLiveRun(prepared: LocalPreparedSend): LocalSendResult? =
        synchronized(runtimeStateStore.foregroundRunHandle.lock) {
            val snapshot = runtimeStateStore.state.value
            if (snapshot.usageMode != LocalUsageMode.WORK) return@synchronized null
            val binding = live(snapshot.sessionId) ?: return@synchronized null
            if (binding.runHandle.cancellationRequested) {
                return@synchronized LocalSendResult.rejected(LocalSendRejectReason.SESSION_TRANSITION)
            }
            val pending = binding.runHandle.pendingInputs
            val queuedInput = QueuedAgentInput(
                prepared.content,
                prepared.memoryInput,
                prepared.modelMessage,
                UUID.randomUUID().toString(),
            )
            coordinateOwnedLocalSend(
                usageMode = LocalUsageMode.WORK,
                sessionId = snapshot.sessionId,
                workBindingActive = true,
                visibleJobActive = runtimeStateStore.foregroundRunHandle.hasLiveJob(),
                configured = snapshot.modelState.configured,
                loading = snapshot.loading,
                sessionTransitioning = runtimeStateStore.sessionTransitioning,
                pendingCount = pending.size(),
                pendingLimit = MAX_PENDING_INPUTS,
                onRejected = { rejected ->
                    runtimeStateStore.publishSendFeedback(
                        LocalSendFeedbackState(
                            sessionId = snapshot.sessionId,
                            rejectReason = rejected.rejectReason,
                            rejectLimit = rejected.rejectLimit,
                        ),
                    )
                },
                onAccepted = runtimeStateStore::clearSendFeedback,
                enqueue = {
                    pending.offer(queuedInput) {
                        val transcriptMessage = binding.transcriptRuntime
                            .newMessage(
                                role = "user",
                                content = prepared.visibleContent,
                                blocks = prepared.blocks,
                            )
                            .copy(id = queuedInput.id)

                        val event = binding.eventLog.append(
                            LOCAL_AGENT_INBOX_EVENT_TYPE,
                            encodeLocalAgentInboxEvent(
                                action = "queued",
                                pending = pending.snapshot(),
                                affected = listOf(queuedInput),
                                transcript = listOf(transcriptMessage),
                            ),
                        )
                        binding.transcriptRuntime.applyMessages(
                            listOf(transcriptMessage),
                            event.sequence,
                        )
                    }
                },
                onQueued = {
                    if (prepared.steerCurrentRun && binding.activeAction != LocalForegroundAction.REPLY &&
                        pending.snapshot().firstOrNull()?.foregroundAction() == LocalForegroundAction.STEER
                    ) {
                        binding.steeringRevision.update { it + 1L }
                    }
                    binding.state.update { current ->
                        current.copy(
                            kernel = current.kernel.copy(
                                queuedInputCount = pending.size(),
                            ),
                            error = null,
                        )
                    }
                    persistBinding(binding)
                },
                onStart = {
                    error("已有 Work binding 的追加输入不得重新启动首轮运行")
                },
            )
        }

    /**
     * Finalize one Work-owned turn and either detach the completed binding or claim its next input.
     *
     * The registry owns binding lifecycle, durable checkpointing, queue hand-off and visible
     * projection. The caller supplies only a lazy execution factory; the Agent loop remains
     * Work-owned with no process-level fallback.
     */
    internal suspend fun finishTurn(
        binding: LocalWorkRunBinding,
        completedJob: Job?,
        hasCredential: suspend (LocalModelProfile) -> Boolean = { false },
        onIdle: () -> Unit = {},
        startNext: (QueuedAgentInput, LocalWorkRunBinding) -> Job,
    ): Job? = try {
        LocalWorkResumeAdmission.check(hasCredential) { admission ->
            finishCheckedTurn(binding, completedJob, admission, onIdle, startNext)
        }
    } catch (cancelled: CancellationException) {
        // A cancelled availability check still owns the binding, not a consumed inbox head.
        completedJob?.let { releaseCompletedTurn(binding, it) }
        throw cancelled
    }

    private fun finishCheckedTurn(
        binding: LocalWorkRunBinding,
        completedJob: Job?,
        admission: LocalWorkResumeAdmission,
        onIdle: () -> Unit,
        startNext: (QueuedAgentInput, LocalWorkRunBinding) -> Job,
    ): Job? = synchronized(runtimeStateStore.foregroundRunHandle.lock) {
        // A previous binding may settle after a session was reopened with the same id.
        // Only the registry's current binding can write a checkpoint or claim inbox work.
        if (bindings[binding.sessionId] !== binding ||
            binding.runHandle.job !== completedJob) return@synchronized null

        var successor: Job? = null
        try {
            if (!admission.rechecking) {
                try {
                    checkpointModelHistory(binding, "work/background-turn-end")
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    reportPersistenceFailure(binding, "Work 回合检查点保存失败", error)
                    return@synchronized null
                }
                persistDerivedBinding(binding)
                if (binding.runHandle.cancellationRequested) return@synchronized null

                // Last admission opportunity belongs to this run owner. User inputs may arrive
                // while the model is running; the opportunistic follow-up must not jump over them.
                if (binding.runHandle.pendingInputs.size() == 0) onIdle()
            }
            if (binding.runHandle.cancellationRequested) return@synchronized null
            // A queued input accepted before the form was presented is not the user's
            // answer to that form. Preserve the durable inbox, but do not consume any
            // pending turn until a new real user send has crossed this decision point.
            if (hasOutstandingWorkReplyForm(binding.eventLog)) return@synchronized null

            val selected = binding.state.value
            val admitted = binding.runHandle.pendingInputs.claimNextWorkTurn(
                binding.sessionId, binding.eventLog, selected.work, selected.modelState, admission,
            ) ?: return@synchronized null
            val next = admitted.input
            val durableMessage = next.modelMessage ?: buildJsonObject {
                put("role", "user")
                put("content", next.content)
            }
            binding.state.update { current ->
                current.copy(
                    modelState = admitted.model,
                    kernel = current.kernel.copy(
                        queuedInputCount = binding.runHandle.pendingInputs.size(),
                    ),
                )
            }
            binding.runHandle.modelHistory.append(durableMessage)
            refreshBindingContextMetrics(binding)
            persistDerivedBinding(binding)
            binding.bindQueuedTurn(next)
            val nextJob = startNext(next, binding)
            successor = nextJob
            binding.runHandle.job = nextJob
            // A stopped lazy successor may never enter the executor's finally block.
            // The identity check also makes this harmless after a later handoff.
            nextJob.invokeOnCompletion { releaseCompletedTurn(binding, nextJob) }
            nextJob
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            reportPersistenceFailure(binding, "Work 续轮失败，已有输入保留在会话日志", error)
            null
        } finally {
            if (successor == null && !admission.waiting) releaseFinishedBinding(binding)
        }
    }

    /** Also covers cancellation before a lazy turn starts and failures during turn setup. */
    internal fun releaseCompletedTurn(binding: LocalWorkRunBinding, completedJob: Job) {
        synchronized(runtimeStateStore.foregroundRunHandle.lock) {
            if (bindings[binding.sessionId] === binding &&
                binding.runHandle.job === completedJob) releaseFinishedBinding(binding)
        }
    }

    private fun persistDerivedBinding(binding: LocalWorkRunBinding) {
        try {
            persistBinding(binding)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            reportPersistenceFailure(binding, "Work 已提交，快照保存失败", error)
        }
    }

    private fun reportPersistenceFailure(binding: LocalWorkRunBinding, message: String, error: Throwable) {
        binding.state.update { current -> current.copy(error = "$message：${error.message}") }
        mirrorVisible(binding)
    }

    private fun releaseFinishedBinding(binding: LocalWorkRunBinding) {
        binding.runHandle.job = null
        val wasCurrentOwner = detach(binding)
        binding.runHandle.projectionJob?.cancel()
        binding.runHandle.projectionJob = null
        binding.state.update { current ->
            current.copy(kernel = current.kernel.copy(
                running = false,
                queuedInputCount = binding.runHandle.pendingInputs.size(),
            ))
        }
        if (
            wasCurrentOwner &&
            runtimeStateStore.currentSessionId == binding.sessionId &&
            runtimeStateStore.state.value.sessionId == binding.sessionId
        ) {
            val foreground = runtimeStateStore.foregroundRunHandle
            foreground.modelHistory.reset(binding.runHandle.modelHistory.snapshot())
            foreground.transcriptProjectionCursor = binding.runHandle.transcriptProjectionCursor
            foreground.cancellationRequested = binding.runHandle.cancellationRequested
            binding.runHandle.pendingInputs.transferTo(foreground.pendingInputs)
            projectVisibleSnapshot(binding)
        }
    }

    private fun checkpointModelHistory(binding: LocalWorkRunBinding, reason: String) {
        val codec = ModelHistoryCheckpointCodec()
        binding.eventLog.append(
            ModelHistoryCheckpointCodec.EVENT_TYPE,
            codec.encode(
                messages = durableModelHistorySnapshot(binding.runHandle.modelHistory.snapshot()),
                reason = reason,
                asOfSequence = binding.eventLog.latestSequence(),
            ),
        )
        binding.runHandle.turnsSinceModelHistoryCheckpoint = 0
    }

    private fun refreshBindingContextMetrics(binding: LocalWorkRunBinding) {
        val resourceSnapshot = runtimeStateStore.resourceSnapshot()
        binding.state.update { current ->
            current.copy(
                kernel = current.kernel.copy(
                    contextChars = binding.runHandle.modelHistory.encodedChars,
                    contextBudgetChars = runtimeStateStore.contextBudgetCharsFor(
                        current.modelState,
                        resourceSnapshot,
                    ),
                ),
            )
        }
    }

    internal fun attach(binding: LocalWorkRunBinding): LocalWorkRunBinding? {
        val previous = synchronized(runtimeStateStore.foregroundRunHandle.lock) {
            synchronized(approvalProjectionLock) {
                bindings.put(binding.sessionId, binding).also { old ->
                    if (old !== binding) {
                        old?.stopApprovalProjection()
                        // Ownership handover closes the obsolete UI collector and run.
                        // The new binding is the only owner allowed to project or execute.
                        old?.runHandle?.projectionJob?.cancel()
                        old?.runHandle?.projectionJob = null
                        old?.runHandle?.cancellationRequested = true
                        old?.runHandle?.job?.cancel()
                    }
                    approvalPreferences?.let(binding::observeApprovalMode)
                    if (old !== binding) taskOwners.value = bindings.values.toList()
                }
            }
        }
        synchronized(resourceProjectionLock) {
            projectResourceSnapshot(binding, runtimeStateStore.resourceSnapshot())
        }
        refreshJobProjection(notify = false)
        return previous
    }

    internal fun detach(sessionId: String): LocalWorkRunBinding? =
        synchronized(runtimeStateStore.foregroundRunHandle.lock) {
            synchronized(approvalProjectionLock) {
                bindings.remove(sessionId)?.also {
                    it.stopApprovalProjection()
                    taskOwners.value = bindings.values.toList()
                }
            }
        }

    internal fun detach(binding: LocalWorkRunBinding): Boolean =
        synchronized(runtimeStateStore.foregroundRunHandle.lock) {
            synchronized(approvalProjectionLock) {
                bindings.remove(binding.sessionId, binding).also { removed ->
                    if (removed) {
                        binding.stopApprovalProjection()
                        taskOwners.value = bindings.values.toList()
                    }
                }
            }
        }

    internal fun requestCancel(sessionId: String): Boolean =
        synchronized(runtimeStateStore.foregroundRunHandle.lock) {
            bindings[sessionId]?.requestCancel() == true
        }

    internal fun detachAll(sessionIds: Set<String>): List<LocalWorkRunBinding> =
        sessionIds.mapNotNull(::detach)

    internal fun anyLive(): Boolean = bindings.values.any { it.runHandle.hasLiveJob() }

    internal fun mirrorVisible(binding: LocalWorkRunBinding) =
        synchronized(runtimeStateStore.foregroundRunHandle.lock) {
            // The session ID alone is insufficient: after a binding handover the
            // old flow collector may still deliver its last queued emission.
            if (bindings[binding.sessionId] === binding) projectVisibleSnapshot(binding)
        }

    /** Invoked while holding the foreground ownership lock, including final detach. */
    private fun projectVisibleSnapshot(binding: LocalWorkRunBinding) {
        if (runtimeStateStore.currentSessionId != binding.sessionId ||
            runtimeStateStore.state.value.sessionId != binding.sessionId) return
        runtimeStateStore.projection.projectVisibleWorkRun(
            sessionId = binding.sessionId,
            snapshot = binding.aggregateSnapshot(),
        )
    }

    internal fun forEachBinding(block: (LocalWorkRunBinding) -> Unit) {
        bindings.values.toList().forEach(block)
    }

    internal fun forEachEntry(block: (String, LocalWorkRunBinding) -> Unit) {
        bindings.entries.toList().forEach { (sessionId, binding) -> block(sessionId, binding) }
    }

    private fun projectJobSnapshot(@Suppress("UNUSED_PARAMETER") snapshot: List<LocalJobInfo>) {
        refreshJobProjection()
    }

    private fun refreshJobProjection(notify: Boolean = true) = synchronized(jobProjectionLock) {
        // Initial subscription replay and binding attach can race a job callback. Read the
        // authoritative snapshot inside the projection lock instead of replaying a captured list.
        val snapshot = runtimeStateStore.jobManager.snapshotInfos()
        runtimeStateStore.projection.projectJobs(snapshot)
        projectJobSnapshotToRunStates(snapshot, this)
        if (notify) {
            notifyJobs(snapshot, runtimeStateStore.projection::publishError)
        }
    }

    private fun projectResourceSnapshot(@Suppress("UNUSED_PARAMETER") snapshot: HarnessResourceSnapshot) {
        synchronized(resourceProjectionLock) {
            val latest = runtimeStateStore.resourceSnapshot()
            bindings.values.toList().forEach { binding ->
                projectResourceSnapshot(binding, latest)
            }
        }
    }

    private fun projectResourceSnapshot(
        binding: LocalWorkRunBinding,
        snapshot: HarnessResourceSnapshot,
    ) {
        binding.state.update { current ->
            current.copy(
                kernel = current.kernel.copy(
                    resources = snapshot.toLocalHarnessResourceState(LocalUsageMode.WORK),
                    contextBudgetChars = runtimeStateStore.contextBudgetCharsFor(current.modelState, snapshot),
                ),
            )
        }
    }
}
