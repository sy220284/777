package com.labteto.dshmobile.local.jobs

import com.labteto.dshmobile.harness.agent.QueuedAgentInput
import com.labteto.dshmobile.harness.jobs.HarnessJobManager
import com.labteto.dshmobile.harness.jobs.JobInfo
import com.labteto.dshmobile.harness.jobs.ReviewedAgentInterrupt
import com.labteto.dshmobile.harness.jobs.JobMessageAdmission
import com.labteto.dshmobile.harness.jobs.JobStartResult
import com.labteto.dshmobile.harness.jobs.JobSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.serialization.json.JsonPrimitive

/** Android projection adapter for the process-agnostic core job controller. */
internal class LocalJobManager(
    scope: CoroutineScope,
    private val store: LocalPersistentJobStore? = null,
    maxConcurrentJobs: Int = 4,
    onChanged: (List<LocalJobInfo>) -> Unit,
) {
    private val delegate = HarnessJobManager(
        scope = scope,
        maxConcurrentJobs = maxConcurrentJobs,
        onChanged = { jobs ->
            onChanged(jobs.map { it.toLocalJobInfo() })
        },
        initialSnapshots = store?.read().orEmpty(),
        onSnapshotsChanged = { snapshots -> store?.write(snapshots) },
    )

    fun start(
        label: String,
        expectedDurationMillis: Long? = null,
        ownerSessionId: String? = null,
        block: suspend (String, (String) -> Unit) -> String,
    ): String = startResult(label, expectedDurationMillis, ownerSessionId, block).message

    fun startResult(
        label: String,
        expectedDurationMillis: Long? = null,
        ownerSessionId: String? = null,
        block: suspend (String, (String) -> Unit) -> String,
    ): JobStartResult = delegate.startResult(label, expectedDurationMillis, ownerSessionId, block)

    fun startPersistent(
        label: String,
        resumeKind: String,
        resumePayload: String,
        ownerSessionId: String? = null,
        continuable: Boolean = false,
        requestedId: String? = null,
        block: suspend (String, (String) -> Unit) -> String,
    ): String = startPersistentResult(
        label, resumeKind, resumePayload, ownerSessionId, continuable, requestedId, block,
    ).message

    fun startPersistentResult(
        label: String,
        resumeKind: String,
        resumePayload: String,
        ownerSessionId: String? = null,
        continuable: Boolean = false,
        requestedId: String? = null,
        block: suspend (String, (String) -> Unit) -> String,
    ): JobStartResult = delegate.startPersistentResult(
        label = label,
        resumeKind = resumeKind,
        resumePayload = resumePayload,
        ownerId = ownerSessionId,
        continuable = continuable,
        requestedId = requestedId,
        block = block,
    )

    fun interruptedSnapshots(): List<JobSnapshot> = delegate.interruptedSnapshots()

    fun resumableSnapshots(): List<JobSnapshot> = delegate.resumableSnapshots()

    fun pendingContinuableAgentMessageSnapshots(): List<JobSnapshot> =
        delegate.pendingContinuableAgentMessageSnapshots()

    fun updateConcurrentLimit(limit: Int) = delegate.updateConcurrentLimit(limit)

    fun availableSlots(): Int = delegate.availableSlots()

    fun failInterrupted(id: String, detail: String): String = delegate.failInterrupted(id, detail)

    fun failResumable(id: String, detail: String): String = delegate.failResumable(id, detail)

    fun markRecoveryUnverifiable(id: String, detail: String): String =
        delegate.markRecoveryUnverifiable(id, detail)

    fun completeInterrupted(
        id: String,
        output: String,
        ownerSessionId: String? = null,
    ): String = delegate.completeInterrupted(id, output, ownerSessionId)


    fun settleResumableAgentIfInboxClaimed(
        id: String,
        output: String,
        claimedMessageIds: Set<String>,
        ownerSessionId: String? = null,
    ): Boolean = delegate.settleResumableAgentIfInboxClaimed(
        id = id,
        output = output,
        claimedMessageIds = claimedMessageIds,
        ownerId = ownerSessionId,
    )

    fun resumePersistent(
        id: String,
        ownerSessionId: String? = null,
        block: suspend (String, (String) -> Unit) -> String,
    ): String = delegate.resumePersistent(id, ownerSessionId, block)

    fun snapshots(): List<JobSnapshot> = delegate.snapshots()

    fun snapshotInfos(): List<LocalJobInfo> = delegate.infos().map { it.toLocalJobInfo() }

    val changes: kotlinx.coroutines.flow.StateFlow<Long> get() = delegate.changes

    /** Coherent Agent identity/state view from one underlying Job-lock acquisition. */
    fun agentRegistrations(ownerSessionId: String): List<LocalJobRegistration> =
        delegate.agentRegistrations(ownerSessionId).map { registration ->
            LocalJobRegistration(registration.info.toLocalJobInfo(), registration.snapshot,
                registration.executionActive, registration.runtimeActivation)
        }


    fun list(ownerSessionId: String? = null): String = delegate.list(ownerSessionId)

    fun listAgents(ownerSessionId: String? = null): String = delegate.listAgents(ownerSessionId)

    fun output(id: String, ownerSessionId: String? = null): String = delegate.output(id, ownerSessionId)

    fun interruptContinuableAgent(
        id: String,
        ownerSessionId: String? = null,
    ): String = delegate.interruptContinuableAgent(id, ownerSessionId)

    fun interruptContinuableAgents(
        ids: Set<String>,
        ownerSessionId: String? = null,
        reviewed: ReviewedAgentInterrupt? = null,
    ): String = delegate.interruptContinuableAgents(ids, ownerSessionId, reviewed)

    fun kill(id: String, ownerSessionId: String? = null): String = delegate.kill(id, ownerSessionId)

    fun send(id: String, message: String, ownerSessionId: String? = null): String =
        delegate.send(id, message, ownerSessionId)

    fun sendInput(
        id: String,
        input: QueuedAgentInput,
        ownerSessionId: String? = null,
    ): JobMessageAdmission = delegate.sendInput(id, input, ownerSessionId)

    fun peekMessages(id: String): List<QueuedAgentInput> = delegate.peekMessages(id)

    fun acknowledgeMessages(
        id: String,
        messageIds: Set<String>,
        ownerSessionId: String? = null,
    ) = delegate.acknowledgeMessages(id, messageIds, ownerSessionId)

    fun drainMessages(id: String): List<String> = delegate.drainMessages(id)

    fun stopAll() = delegate.stopAll()

    suspend fun stopAllAndJoin() = delegate.stopAllAndJoin()

    suspend fun stopNonPersistentAndJoin() = delegate.stopNonPersistentAndJoin()

    suspend fun stopOwnedNonPersistentAndJoin(sessionIds: Set<String>) =
        delegate.stopOwnedNonPersistentAndJoin(sessionIds)

    suspend fun stopOwnedAndJoin(sessionIds: Set<String>) = delegate.stopOwnedAndJoin(sessionIds)

    suspend fun removeOwnedAndJoin(sessionIds: Set<String>) =
        delegate.removeOwnedAndJoin(sessionIds, ::persistRemoval)

    fun removeStoppedOwned(sessionIds: Set<String>) =
        delegate.removeStoppedOwned(sessionIds, ::persistRemoval)

    private fun persistRemoval(retained: List<JobSnapshot>) {
        store?.writeAfterOwnerRemoval(retained)
    }
}

private fun JobInfo.toLocalJobInfo(): LocalJobInfo = LocalJobInfo(
    id = id,
    label = label,
    status = status,
    ownerSessionId = ownerId,
    isAgent = isAgent,
    canMessage = canMessage,
    continuable = continuable,
    pendingMessageCount = pendingMessageCount,
    updatedAt = updatedAt,
    runtimeActivation = runtimeActivation,
)

internal fun JobStartResult.toToolReceipt(): String {
    val jobId = id ?: return message
    if (!accepted) return message
    return "$message\n需要结果时调用 tool_call({\"name\":\"job_output\",\"arguments\":{\"job_id\":${JsonPrimitive(jobId)}}}) 查看状态与输出。任务运行期间可继续做独立事项。"
}
