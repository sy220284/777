package com.labteto.dshmobile.local.runtime

import com.labteto.dshmobile.local.interaction.LocalApprovalPreferences
import android.app.ActivityManager
import android.content.Context
import com.labteto.dshmobile.harness.resource.HarnessResourceKind
import com.labteto.dshmobile.harness.resource.HarnessResourceScheduler
import com.labteto.dshmobile.harness.resource.HarnessResourceSnapshot
import com.labteto.dshmobile.local.LocalHarnessState
import com.labteto.dshmobile.local.LocalHistoryBudget
import com.labteto.dshmobile.local.session.LOCAL_AGENT_INBOX_EVENT_TYPE
import com.labteto.dshmobile.local.agent.encodeLocalAgentInboxEvent
import com.labteto.dshmobile.local.interaction.LocalApproval
import com.labteto.dshmobile.local.interaction.LocalInteractionCoordinator
import com.labteto.dshmobile.local.interaction.LocalInteractionStatePort
import com.labteto.dshmobile.local.interaction.LocalQuestion
import com.labteto.dshmobile.local.jobs.LocalJobInfo
import com.labteto.dshmobile.local.jobs.LocalJobManager
import com.labteto.dshmobile.local.localHistoryBudgetFor
import com.labteto.dshmobile.local.model.LocalImageCapabilityRegistry
import com.labteto.dshmobile.local.model.LocalModelState
import com.labteto.dshmobile.local.model.LocalRequestPressureStore
import com.labteto.dshmobile.local.model.LocalStreamingPreviewStore
import com.labteto.dshmobile.local.send.LocalSendFeedbackState
import com.labteto.dshmobile.local.session.LocalSessionEventLog
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.CopyOnWriteArrayList
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json

/**
 * Process-wide owner of shared local runtime state and scarce-resource scheduling.
 *
 * Feature capabilities may observe shared resource snapshots, but this Runtime owner never imports
 * Feature internals. Runtime bootstrap initializes the first visible snapshot exactly once.
 */
@Singleton
class LocalRuntimeStateStore internal constructor(
    internal val memoryClassMb: Int = 256,
    internal val deviceMemory: LocalDeviceMemorySnapshot = LocalDeviceMemorySnapshot(),
    private val capacityMonitor: LocalDeviceCapacityMonitor? = null,
    private val jobOwner: LocalRuntimeJobOwner = LocalRuntimeJobOwner.inMemory(
        maxConcurrentJobs = localResourceBudgetForMemoryClass(memoryClassMb, deviceMemory).maxAgents,
    ),
) {
    @Inject
    internal constructor(
        @ApplicationContext context: Context,
        json: Json,
        approvals: LocalApprovalPreferences,
    ) : this(context, json, approvals, readLocalRuntimeMemoryProfile(context))

    private constructor(
        context: Context,
        json: Json,
        approvals: LocalApprovalPreferences,
        memoryProfile: LocalRuntimeMemoryProfile,
    ) : this(
        memoryClassMb = memoryProfile.memoryClassMb,
        deviceMemory = memoryProfile.deviceMemory,
        capacityMonitor = LocalDeviceCapacityMonitor(
            context, memoryProfile.memoryClassMb, memoryProfile.deviceMemory,
        ),
        jobOwner = LocalRuntimeJobOwner.persistent(
            context,
            json,
            maxConcurrentJobs = localResourceBudgetForMemoryClass(
                memoryProfile.memoryClassMb,
                memoryProfile.deviceMemory,
            ).maxAgents,
        ),
    ) { bindApprovalPreferences(approvals) }
    private val mutable = MutableStateFlow(LocalHarnessState())
    internal val projection = LocalRuntimeProjection(mutable)
    private var approvalPreferences: LocalApprovalPreferences? = null
    private var approvalProjection: Job? = null

    @Synchronized
    internal fun bindApprovalPreferences(preferences: LocalApprovalPreferences) {
        if (approvalPreferences === preferences) return
        check(approvalPreferences == null) { "Approval authority cannot be replaced" }
        approvalPreferences = preferences
        approvalProjection = preferences.observeMode { enabled ->
            mutable.update { it.copy(safeAutoApprovalEnabled = enabled) }
        }
    }

    private val sendFeedbackMutable = MutableStateFlow(LocalSendFeedbackState())
    private val resourceProjectionLock = Any()
    private val resourceObservers = CopyOnWriteArrayList<(HarnessResourceSnapshot) -> Unit>()

    internal val imageCapabilities = LocalImageCapabilityRegistry()
    internal val resourceBudget = localResourceBudgetForMemoryClass(memoryClassMb, deviceMemory)
    internal val resourceScheduler = HarnessResourceScheduler(
        budget = resourceBudget,
        beforeAcquire = { capacityMonitor?.refresh() },
        onChanged = ::publishResourceSnapshot,
    )

    private val foregroundInteractionState = object : LocalInteractionStatePort {
        override fun pendingQuestion() = mutable.value.work.pendingQuestion
        override fun pendingApproval(): LocalApproval? = mutable.value.work.pendingApproval

        override fun setPendingApproval(approval: LocalApproval?) {
            mutable.update { current ->
                current.copy(work = current.work.copy(pendingApproval = approval))
            }
        }

        override fun clearPendingApproval(requestId: String) {
            mutable.update { current ->
                if (current.work.pendingApproval?.requestId == requestId) {
                    current.copy(work = current.work.copy(pendingApproval = null))
                } else current
            }
        }

        override fun setPendingQuestion(question: LocalQuestion?) {
            mutable.update { current ->
                current.copy(work = current.work.copy(pendingQuestion = question))
            }
        }

        override fun clearPendingQuestion(requestId: String) {
            mutable.update { current ->
                if (current.work.pendingQuestion?.requestId == requestId) {
                    current.copy(work = current.work.copy(pendingQuestion = null))
                } else current
            }
        }

        override fun clearPendingInteractions() {
            mutable.update { current ->
                current.copy(
                    work = current.work.copy(
                        pendingApproval = null,
                        pendingQuestion = null,
                    ),
                )
            }
        }

        override fun deviceApprovalLeaseEnabled(): Boolean = mutable.value.work.deviceApprovalLease

        override fun setDeviceApprovalLease(enabled: Boolean) {
            mutable.update { current ->
                current.copy(work = current.work.copy(deviceApprovalLease = enabled))
            }
        }
    }

    internal val foregroundInteractions = LocalInteractionCoordinator(foregroundInteractionState)
    internal val streamingPreviewStore = LocalStreamingPreviewStore()
    internal val requestPressureStore = LocalRequestPressureStore()
    internal val foregroundRunHandle = LocalAgentRunHandle(maxPendingInputs = MAX_PENDING_INPUTS)
    internal val jobManager: LocalJobManager
        get() = jobOwner.manager
    @Volatile private var initialized = false
    @Volatile private var foregroundSessionId: String? = null
    @Volatile private var sessionTransitionInProgress = false

    internal val state: StateFlow<LocalHarnessState> = mutable.asStateFlow()
    internal val sendFeedbackState: StateFlow<LocalSendFeedbackState> = sendFeedbackMutable.asStateFlow()
    internal val currentSessionId: String
        get() = foregroundSessionId ?: error("LocalRuntimeStateStore 尚未初始化")
    internal val sessionTransitioning: Boolean
        get() = sessionTransitionInProgress

    internal fun beginSessionTransition(): Boolean = synchronized(foregroundRunHandle.lock) {
        if (sessionTransitionInProgress) {
            false
        } else {
            sessionTransitionInProgress = true
            true
        }
    }

    internal fun endSessionTransition() {
        synchronized(foregroundRunHandle.lock) {
            sessionTransitionInProgress = false
        }
    }

    internal fun observeResourceSnapshots(observer: (HarnessResourceSnapshot) -> Unit) {
        synchronized(resourceProjectionLock) {
            resourceObservers += observer
            runCatching { observer(resourceScheduler.snapshot()) }
        }
    }

    internal fun observeJobSnapshots(observer: (List<LocalJobInfo>) -> Unit) {
        jobOwner.observe(observer)
    }

    internal fun resourceSnapshot(): HarnessResourceSnapshot = resourceScheduler.snapshot()

    internal fun historyBudgetFor(
        state: LocalHarnessState,
        snapshot: HarnessResourceSnapshot = resourceScheduler.snapshot(),
    ): LocalHistoryBudget = localHistoryBudgetFor(
        memoryClassMb = memoryClassMb,
        pressure = localEffectiveHistoryPressure(snapshot, resourceScheduler.startupBudget),
        model = state.modelState.model,
        baseUrl = state.modelState.baseUrl,
        contextWindowTokensOverride =
            state.modelState.modelSelection.activeProfile?.contextWindowTokensOverride,
        deviceRamMb = deviceMemory.totalRamMb,
    )

    internal fun contextBudgetCharsFor(
        state: LocalHarnessState,
        snapshot: HarnessResourceSnapshot,
    ): Int = historyBudgetFor(state, snapshot).maxHistoryChars

    internal fun contextBudgetCharsFor(
        modelState: LocalModelState,
        snapshot: HarnessResourceSnapshot,
    ): Int = localHistoryBudgetFor(
        memoryClassMb = memoryClassMb,
        pressure = localEffectiveHistoryPressure(snapshot, resourceScheduler.startupBudget),
        model = modelState.model,
        baseUrl = modelState.baseUrl,
        contextWindowTokensOverride =
            modelState.modelSelection.activeProfile?.contextWindowTokensOverride,
        deviceRamMb = deviceMemory.totalRamMb,
    ).maxHistoryChars

    internal suspend fun <T> withModelRequestResource(block: suspend () -> T): T =
        withNamedModelRequestResource("automation-planning", block)

    internal suspend fun <T> withNamedModelRequestResource(label: String, block: suspend () -> T): T =
        resourceScheduler.withResource(
            HarnessResourceKind.MODEL_REQUEST,
            label,
            block = block,
        )

    @Synchronized
    internal fun initialize(initialState: LocalHarnessState) {
        check(!initialized) { "LocalRuntimeStateStore 已完成初始化" }
        require(initialState.sessionId.isNotBlank()) { "初始会话编号不能为空" }
        foregroundRunHandle.rebindSession(initialState.sessionId)
        foregroundSessionId = initialState.sessionId
        streamingPreviewStore.selectSession(initialState.sessionId)
        mutable.value = projectResourceSnapshot(
            initialState.copy(safeAutoApprovalEnabled =
                approvalPreferences?.enabled?.value ?: initialState.safeAutoApprovalEnabled),
            resourceScheduler.snapshot(),
        )
        initialized = true
    }

    internal fun publishSendFeedback(feedback: LocalSendFeedbackState) {
        sendFeedbackMutable.value = feedback
    }

    internal fun clearSendFeedback() {
        sendFeedbackMutable.value = LocalSendFeedbackState()
    }

    /** UI-bound operations report failure only to the originating visible Session. */
    internal fun performVisibleOperation(failureMessage: String, block: () -> Unit) {
        val before = state.value
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            mutable.update { current ->
                if (current.sessionId == before.sessionId && current.usageMode == before.usageMode) {
                    current.copy(error = "$failureMessage：${error.message ?: error::class.java.simpleName}")
                } else current
            }
        }
    }

    /**
     * Cancel the one visible foreground run while preserving its single inbox and Job owner.
     *
     * The caller supplies the already-authorized Session EventLog; Runtime owns queue draining,
     * cancellation ordering and visible queued-count projection, but no Feature-specific state.
     */
    internal fun cancelForegroundRun(eventLog: LocalSessionEventLog): Boolean =
        requestForegroundCancellation(eventLog) {}

    internal suspend fun cancelForegroundRunAndJoin(eventLog: LocalSessionEventLog) {
        var owner: Job? = null
        try {
            requestForegroundCancellation(eventLog) { owner = it }
        } finally {
            withContext(NonCancellable) {
                owner?.join()
                synchronized(foregroundRunHandle.lock) {
                    if (foregroundRunHandle.job === owner) foregroundRunHandle.job = null
                }
            }
        }
    }

    /** Explicit fresh input may retry a failed cancellation commit; never resurrect stopped input. */
    internal fun prepareForegroundRestart(eventLog: LocalSessionEventLog) {
        synchronized(foregroundRunHandle.lock) {
            if (foregroundRunHandle.cancellationRequested) {
                foregroundRunHandle.pendingInputs.drainCommitted { discarded ->
                    eventLog.append(LOCAL_AGENT_INBOX_EVENT_TYPE, encodeLocalAgentInboxEvent(
                        action = "cancelled", pending = emptyList(), affected = discarded,
                    ))
                }
            }
            foregroundRunHandle.cancellationRequested = false
            foregroundRunHandle.recoveryBlockedReason = null
        }
    }

    private fun requestForegroundCancellation(
        eventLog: LocalSessionEventLog,
        captureOwner: (Job?) -> Unit,
    ): Boolean {
        foregroundInteractions.cancelAll()
        var running: Job? = null
        try {
            synchronized(foregroundRunHandle.lock) {
                running = foregroundRunHandle.job
                captureOwner(running)
                foregroundRunHandle.cancellationRequested = true
                try {
                    foregroundRunHandle.pendingInputs.drainCommitted { discarded ->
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
                    mutable.update { current ->
                        current.copy(kernel = current.kernel.copy(
                            queuedInputCount = foregroundRunHandle.pendingInputs.size(),
                        ))
                    }
                }
            }
            return running?.isCompleted == false
        } finally {
            // Durable cancellation diagnostics may fail; that cannot veto the real stop request.
            running?.cancel()
        }
    }

    /**
     * Session restoration performs file reads and recovery against a detached staging handle.
     * Only a complete target can replace the visible runtime and its writable projection.
     */
    @Synchronized
    internal fun publishRestoredSession(
        restored: LocalHarnessState,
        staged: LocalAgentRunHandle,
        canPublish: () -> Boolean = { true },
        beforeRebind: () -> Unit = {},
        afterRebind: () -> Unit = {},
    ): Boolean {
        require(restored.sessionId == staged.sessionId && restored.sessionId.isNotBlank()) {
            "恢复的会话身份与运行句柄不一致"
        }
        val history = staged.modelHistory.snapshot()
        val queued = staged.pendingInputs.snapshot()
        synchronized(foregroundRunHandle.lock) {
            // A new tap can arrive while the caller is staging history or waiting for this lock.
            // Only already-prepared, non-suspending in-memory changes belong inside the fence.
            if (!canPublish()) return false
            check(!foregroundRunHandle.hasLiveJob()) { "运行中的会话不能重绑" }
            beforeRebind()
            activateSession(restored.sessionId)
            foregroundRunHandle.modelHistory.reset(history)
            foregroundRunHandle.pendingInputs.restore(queued)
            foregroundRunHandle.transcriptProjectionCursor = staged.transcriptProjectionCursor
            foregroundRunHandle.cancellationRequested = false
            foregroundRunHandle.recoveryBlockedReason = staged.recoveryBlockedReason
            mutable.value = restored
            afterRebind()
            return true
        }
    }

    @Synchronized
    internal fun activateSession(sessionId: String) {
        check(initialized) { "LocalRuntimeStateStore 尚未初始化" }
        require(sessionId.isNotBlank()) { "会话编号不能为空" }
        if (foregroundRunHandle.sessionId != sessionId) {
            foregroundRunHandle.rebindSession(sessionId)
        }
        foregroundSessionId = sessionId
        streamingPreviewStore.selectSession(sessionId)
    }

    private fun publishResourceSnapshot(@Suppress("UNUSED_PARAMETER") snapshot: HarnessResourceSnapshot) {
        synchronized(resourceProjectionLock) {
            // Scheduler callbacks and initial replay may arrive out of order. Re-read the
            // authority under the projection lock instead of publishing a captured snapshot.
            val latest = resourceScheduler.snapshot()
            jobOwner.updateConcurrentLimit(latest.budget.maxAgents)
            mutable.update { current -> projectResourceSnapshot(current, latest) }
            resourceObservers.forEach { observer ->
                runCatching { observer(resourceScheduler.snapshot()) }
            }
        }
    }

    private fun projectResourceSnapshot(
        state: LocalHarnessState,
        snapshot: HarnessResourceSnapshot,
    ): LocalHarnessState = state.copy(
        kernel = state.kernel.copy(
            resources = snapshot.toLocalHarnessResourceState(state.usageMode),
            contextBudgetChars = contextBudgetCharsFor(state, snapshot),
        ),
    )
    init { capacityMonitor?.bind(resourceScheduler) }
}

/** Reuse one OS snapshot for resource scheduling and background job admission. */
private data class LocalRuntimeMemoryProfile(
    val memoryClassMb: Int,
    val deviceMemory: LocalDeviceMemorySnapshot,
)

private fun readLocalRuntimeMemoryProfile(context: Context): LocalRuntimeMemoryProfile =
    LocalRuntimeMemoryProfile(
        memoryClassMb = context.getSystemService(ActivityManager::class.java)?.memoryClass ?: 256,
        deviceMemory = readLocalDeviceMemorySnapshot(context),
    )

/** Android reports both Java heap class and system-wide RAM; never treat them as interchangeable. */
internal fun readLocalDeviceMemorySnapshot(context: Context): LocalDeviceMemorySnapshot {
    val manager = context.getSystemService(ActivityManager::class.java)
        ?: return LocalDeviceMemorySnapshot()
    return runCatching {
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        LocalDeviceMemorySnapshot(
            totalRamMb = (info.totalMem / (1024L * 1024L)).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            availableRamMb = (info.availMem / (1024L * 1024L)).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            lowMemory = info.lowMemory,
            lowRamDevice = manager.isLowRamDevice,
        )
    }.getOrDefault(LocalDeviceMemorySnapshot())
}
