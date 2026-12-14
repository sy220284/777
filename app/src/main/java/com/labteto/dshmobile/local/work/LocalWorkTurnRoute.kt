package com.labteto.dshmobile.local.work

import com.labteto.dshmobile.harness.agent.AgentInputQueue
import com.labteto.dshmobile.harness.agent.QueuedAgentInput
import com.labteto.dshmobile.harness.agent.QueuedAgentInputKind
import com.labteto.dshmobile.local.agent.encodeLocalAgentInboxEvent
import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.model.LocalModelState
import com.labteto.dshmobile.local.model.forPersistedSessionModel
import com.labteto.dshmobile.local.model.forSessionModel
import com.labteto.dshmobile.local.model.resolveRecoveryModelProfile
import com.labteto.dshmobile.local.model.selectedLocalModelProfileId
import com.labteto.dshmobile.local.runtime.LOCAL_AGENT_RUN_CHECKPOINT_EVENT
import com.labteto.dshmobile.local.runtime.localAgentRunRoute
import com.labteto.dshmobile.local.session.LOCAL_AGENT_INBOX_EVENT_TYPE
import com.labteto.dshmobile.local.session.LocalSessionEventLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

internal data class LocalAdmittedWorkTurn(val input: QueuedAgentInput, val model: LocalModelState)

internal class LocalResumeRouteUnavailable : IllegalStateException(
    "无法核对原任务的模型配置或授权。已保留待处理输入，请恢复原模型配置与授权后再继续。",
)

/** A single queue handoff, never a session-wide authorization or a stored availability cache.
 * The first locked pass selects an exact checkpoint. Only the availability query suspends;
 * the second locked pass must still own the same route and input before committing anything.
 */
internal class LocalWorkResumeAdmission private constructor(private val owner: Job?) {
    internal data class Target(
        val log: LocalSessionEventLog,
        val sessionId: String,
        val input: QueuedAgentInput,
        val sequence: Long,
        val profile: LocalModelProfile,
    )

    private var request: Target? = null
    private var available: Boolean? = null
    val waiting: Boolean get() = request != null && available == null
    val rechecking: Boolean get() = available != null

    fun permits(target: Target?): Boolean {
        if (request == null) {
            request = target
            return target == null
        }
        owner?.ensureActive()
        if (available != true || target != request) throw LocalResumeRouteUnavailable()
        return true
    }

    companion object {
        suspend fun <T> check(
            hasCredential: suspend (LocalModelProfile) -> Boolean,
            lockedAttempt: (LocalWorkResumeAdmission) -> T,
        ): T {
            val check = LocalWorkResumeAdmission(currentCoroutineContext()[Job])
            val immediate = lockedAttempt(check)
            val target = check.request ?: return immediate
            currentCoroutineContext().ensureActive()
            check.available = try {
                hasCredential(target.profile)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Do not surface provider exception details or switch to the selected account.
                false
            }
            currentCoroutineContext().ensureActive()
            return lockedAttempt(check)
        }
    }
}

/** Resolve the queue item's own checkpoint, not the latest run or the conversation's next choice. */
private fun LocalSessionEventLog.resumeTarget(
    input: QueuedAgentInput,
    sessionId: String,
    current: LocalModelState,
): LocalWorkResumeAdmission.Target? {
    val runId = when {
        input.kind == QueuedAgentInputKind.WORK_CONTINUATION ->
            input.continuation?.sourceRunId ?: throw LocalResumeRouteUnavailable()
        input.kind == QueuedAgentInputKind.USER && input.id.startsWith("run-recovery:") ->
            input.id.removePrefix("run-recovery:")
        else -> return null
    }
    if (runId.isBlank()) throw LocalResumeRouteUnavailable()
    val event = latestMatching(setOf(LOCAL_AGENT_RUN_CHECKPOINT_EVENT)) {
        it["run_id"] == JsonPrimitive(runId)
    } ?: throw LocalResumeRouteUnavailable()
    val checkpoint = event.data
    if (checkpoint["session_id"] != JsonPrimitive(sessionId) ||
        checkpoint["run_kind"] != JsonPrimitive("foreground") ||
        checkpoint["mode"] != JsonPrimitive("work")) throw LocalResumeRouteUnavailable()
    if (input.kind == QueuedAgentInputKind.USER &&
        checkpoint["status"] != JsonPrimitive("running") &&
        checkpoint["status"] != JsonPrimitive("recovery_queued")) throw LocalResumeRouteUnavailable()
    val route = checkpoint.localAgentRunRoute() ?: throw LocalResumeRouteUnavailable()
    val exact = resolveRecoveryModelProfile(current.modelSelection.profiles, route)
        ?: throw LocalResumeRouteUnavailable()
    // Existing route fingerprints predate explicit context budgets. Never accept a new
    // configuration for a saved profile when a newer checkpoint also recorded its budget.
    if ("route_context_window" in checkpoint) {
        val window = (checkpoint["route_context_window"] as? JsonPrimitive)?.intOrNull
        if (window != (exact.contextWindowTokensOverride ?: 0)) throw LocalResumeRouteUnavailable()
    }
    return LocalWorkResumeAdmission.Target(this, sessionId, input, event.sequence, exact)
}

/**
 * Both foreground re-entry and a live successor claim the same durable queue.
 * Resolve the route inside pollCommitted, before appending a resumed event. On failure the
 * queue restores its head. No model metadata or credential references enter user messages.
 */
internal fun AgentInputQueue.claimNextWorkTurn(
    sessionId: String,
    log: LocalSessionEventLog,
    work: LocalWorkState,
    model: LocalModelState,
    admission: LocalWorkResumeAdmission,
): LocalAdmittedWorkTurn? {
    // Preview, including any stale goal prefix, without publishing a partial inbox.
    val items = snapshot()
    val index = items.indices.firstOrNull { i ->
        !shouldDiscardWorkGoalContinuation(items[i], items.subList(i + 1, items.size), work, log)
    }
    val candidate = index?.let { items[it] }
    val target = candidate?.let { log.resumeTarget(it, sessionId, model) }
    if (!admission.permits(target)) return null
    while (true) {
        var accepted: LocalAdmittedWorkTurn? = null
        pollCommitted { input, remaining ->
            val stale = shouldDiscardWorkGoalContinuation(input, remaining, work, log)
            if (!stale) {
                if (input != candidate || log.resumeTarget(input, sessionId, model) != target) {
                    throw LocalResumeRouteUnavailable()
                }
                val route = target?.let { model.forSessionModel(it.profile) }
                    ?: model.forPersistedSessionModel(log.selectedLocalModelProfileId())
                accepted = LocalAdmittedWorkTurn(input, route)
            }
            val message = input.modelMessage ?: buildJsonObject {
                put("role", "user")
                put("content", input.content)
            }
            log.append(
                LOCAL_AGENT_INBOX_EVENT_TYPE,
                encodeLocalAgentInboxEvent(
                    action = if (stale) "goal-continuation-discarded-stale" else "resumed",
                    pending = remaining,
                    affected = listOf(input),
                    modelMessages = if (stale) emptyList() else listOf(message),
                ),
            )
        } ?: return null
        accepted?.let { return it }
    }
}
