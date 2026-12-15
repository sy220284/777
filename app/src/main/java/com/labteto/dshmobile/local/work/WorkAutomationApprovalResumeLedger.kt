package com.labteto.dshmobile.local.work

import com.labteto.dshmobile.harness.agent.AgentToolResult
import com.labteto.dshmobile.harness.agent.AgentToolSideEffect
import com.labteto.dshmobile.harness.agent.modelVisibleContent
import com.labteto.dshmobile.harness.tools.ToolResultRetention
import com.labteto.dshmobile.local.interaction.redactedApprovalTarget
import com.labteto.dshmobile.uicontract.UiTaskApproval
import com.labteto.dshmobile.uicontract.UiTaskEffect
import com.labteto.dshmobile.local.model.LocalCanonicalModelCodec
import com.labteto.dshmobile.local.model.LocalToolCall
import com.labteto.dshmobile.local.tools.DIRECT_TOOL_CALL
import com.labteto.dshmobile.local.model.localToolHistoryMessage
import com.labteto.dshmobile.local.model.durableToolResultContent
import com.labteto.dshmobile.local.runtime.LocalHarnessBlockedException
import com.labteto.dshmobile.local.runtime.LocalAutomationTrigger
import com.labteto.dshmobile.local.runtime.LocalSessionStorageRuntime
import com.labteto.dshmobile.local.session.LocalSessionEventLog
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** A precise, single-tool grant for a stopped background Work run.
 * No device-wide automatic approval, prompt replay or silent side-effect retries.
 */
@Singleton
internal class WorkAutomationApprovalResumeLedger private constructor(
    private val eventLogFor: (String) -> LocalSessionEventLog,
) {
    @Inject internal constructor(storage: LocalSessionStorageRuntime) : this(storage.eventLogs::get)
    /** File-backed EventLogs in JVM tests exercise the same durable event protocol. */
    internal constructor(eventLogFor: (String) -> LocalSessionEventLog, testOwner: Unit) : this(eventLogFor)
    internal data class Pending(
        val sessionId: String,
        val blockSequence: Long,
        val approvalSequence: Long,
        val call: LocalToolCall,
        val step: Int,
        val history: List<JsonObject>,
        val agentId: String,
        val trigger: LocalAutomationTrigger? = null,
        val rootId: String,
        val contractFingerprint: String?,
    ) {
        fun executionCall() = call.copy(id = "approved:$blockSequence:" + call.id)
    }
    internal data class Continuation(
        val history: List<JsonObject>,
        val step: Int,
        val callId: String,
    )
    private fun log(sessionId: String) = eventLogFor(sessionId)

    private fun callDigest(call: LocalToolCall): String {
        val bytes = (call.name + "\n" + call.id + "\n" + call.arguments.toString())
            .toByteArray(Charsets.UTF_8)
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it.toInt() and 255) }
    }
    private data class Blocked(
        val sequence: Long,
        val call: LocalToolCall,
        val rootId: String,
        val evidence: JsonObject,
    )
    private fun latestBlocked(eventLog: LocalSessionEventLog): Blocked? {
        val event = eventLog.latest("approval/blocked") ?: return null
        val args = event.data["arguments"] as? JsonObject ?: return null
        val id = event.data["call_id"]?.jsonPrimitive?.contentOrNull
            ?.takeIf(String::isNotBlank) ?: return null
        val name = event.data["tool"]?.jsonPrimitive?.contentOrNull
            ?.takeIf(String::isNotBlank) ?: return null
        val root = event.data["root_call_id"]?.jsonPrimitive?.contentOrNull ?: id
        if (root.isBlank()) return null
        return Blocked(event.sequence, LocalToolCall(id, name, args, args.toString()), root, event.data)
    }

    private fun stepFor(
        log: LocalSessionEventLog, blocked: Blocked, trigger: LocalAutomationTrigger?,
    ): Pair<Int,Pair<String,List<JsonObject>>>? {
        val event = log.latestMatching(setOf("automation/approval-step"), blocked.sequence) { true } ?: return null
        if (event.data["call_id"]?.jsonPrimitive?.contentOrNull != blocked.rootId) return null
        if (event.sequence >= blocked.sequence || event.data["automation_trigger"] != trigger?.provenance) return null
        if (trigger != null) {
            val previous = log.latestMatching(setOf("approval/blocked"), blocked.sequence) { true }
            if (previous != null && previous.sequence > event.sequence) return null
        }
        val raw = event.data["history"] as? JsonArray ?: return null
        val history = raw.mapNotNull { it as? JsonObject }
        if (history.size != raw.size || history.isEmpty()) return null
        val agent = event.data["agent_id"]?.jsonPrimitive?.contentOrNull
            ?.takeIf(String::isNotBlank) ?: return null
        val step = event.data["step"]?.jsonPrimitive?.intOrNull?.takeIf { it > 0 } ?: return null
        // The recovered model history must explicitly contain the declared call.
        // Otherwise a stale or forged event cannot authorize arbitrary execution.
        val assistant = history.lastOrNull {
            it["role"]?.jsonPrimitive?.contentOrNull == "assistant"
        } ?: return null
        if (trigger != null) {
            val data = blocked.evidence
            if (data["automation_trigger"] != trigger.provenance || blocked.rootId == blocked.call.id ||
                data["contract_sha256"]?.jsonPrimitive?.contentOrNull.isNullOrBlank() ||
                data["concrete_sha256"]?.jsonPrimitive?.contentOrNull != approvalCallFingerprint(blocked.call)
            ) return null
            val declared = runCatching { LocalCanonicalModelCodec.canonicalToolCalls(assistant) }
                .getOrNull()?.singleOrNull { it.id == blocked.rootId } ?: return null
            val root = LocalToolCall(declared.id, declared.name, declared.arguments, declared.rawArguments)
            if (root.name != DIRECT_TOOL_CALL ||
                data["root_sha256"]?.jsonPrimitive?.contentOrNull != approvalCallFingerprint(root)) return null
        } else {
            // Legacy direct records have no delegated target and cannot grant a scheduled execution.
            if (blocked.evidence["automation_trigger"] != null || blocked.rootId != blocked.call.id) return null
            val calls = assistant["tool_calls"] as? JsonArray ?: return null
            val direct = calls.filterIsInstance<JsonObject>().singleOrNull {
                it["id"]?.jsonPrimitive?.contentOrNull == blocked.call.id
            } ?: return null
            if (direct["name"]?.jsonPrimitive?.contentOrNull != blocked.call.name ||
                direct["arguments"] != blocked.call.arguments) return null
        }
        if (history.drop(history.lastIndexOf(assistant) + 1).any {
                it["tool_call_id"]?.jsonPrimitive?.contentOrNull == blocked.rootId
            }) return null
        return step to (agent to history)
    }

    /** An unrelated block or an old step in the same session is not a reviewable execution. */
    fun blockedSequence(sessionId: String, trigger: LocalAutomationTrigger): Long? {
        val log = log(sessionId)
        val blocked = latestBlocked(log) ?: return null
        if (stepFor(log, blocked, trigger) == null) return null
        return blocked.sequence
    }

    /** Display facts only when the same recorded step that gates authorization still matches. */
    fun reviewSummary(sessionId: String, trigger: LocalAutomationTrigger): UiTaskApproval? {
        val log = log(sessionId)
        val blocked = latestBlocked(log) ?: return null
        if (blocked.sequence != trigger.approvalBlockSequence || stepFor(log, blocked, trigger) == null) return null
        val access = blocked.evidence["access"]?.jsonPrimitive?.contentOrNull ?: return null
        val effect = UiTaskEffect.fromAccess(access) ?: return null
        val target = redactedApprovalTarget(blocked.call.arguments.toString(), approvalCallFingerprint(blocked.call))
        return UiTaskApproval(target, effect)
    }

    /** Called only from the task's explicit review action, with task/generation fenced by UI. */
    fun authorize(sessionId: String, trigger: LocalAutomationTrigger? = null): Boolean {
        require(sessionId.isNotBlank()) { "后台任务会话不存在" }
        val eventLog = log(sessionId)
        val blocked = latestBlocked(eventLog) ?: return false
        if (trigger != null && blocked.sequence != trigger.approvalBlockSequence) return false
        val step = stepFor(eventLog, blocked, trigger) ?: return false
        val latest = eventLog.latest("approval/resume-authorized")
        if (latest != null && latest.sequence > blocked.sequence) {
            // A WorkManager enqueue may fail after authorization was committed.
            // Let the user resubmit the SAME authorization until execution starts,
            // without silently broadening the grant or creating a second approval.
            return authorized(sessionId, trigger) != null &&
                eventOf(eventLog,"approval/resume-execution-started",blocked.sequence) == null
        }
        val finished = eventLog.latest("approval/resume-finalized")
        if (finished != null && finished.sequence > blocked.sequence) return false
        val previousExecution = eventLog.latestMatching(
            setOf("approval/resume-execution-started"),
        ) { it["blocked_sequence"]?.jsonPrimitive?.contentOrNull == blocked.sequence.toString() }
        if (previousExecution != null) return false
        eventLog.append("approval/resume-authorized", buildJsonObject {
            trigger?.let { put("automation_trigger", it.provenance) }
            put("blocked_sequence", blocked.sequence)
            put("call_id", blocked.call.id)
            put("root_call_id", blocked.rootId)
            blocked.evidence["contract_sha256"]?.let { put("contract_sha256", it) }
            put("name", blocked.call.name)
            put("arguments_sha256", callDigest(blocked.call))
            put("step", step.first)
            put("approved_at", System.currentTimeMillis())
        })
        return true
    }

    /** A final model answer after the exact grant is replayable without invoking the tool again. */
    fun completedAfterApproval(sessionId: String, trigger: LocalAutomationTrigger, checkpoint: Long): Boolean {
        val grant = readGrant(sessionId, trigger, includeFinalized = true) ?: return false
        val finished = verifiedReceipt(log(sessionId), grant) ?: return false
        return finished.sequence < checkpoint
    }

    /** An already-finalized failure may be settled after restart, never authorized anew. */
    fun finalizedFailure(sessionId: String, trigger: LocalAutomationTrigger): LocalWorkAutomationResult? {
        val grant = readGrant(sessionId, trigger, includeFinalized = true) ?: return null
        val receipt = verifiedReceipt(log(sessionId), grant) ?: return null
        val event = eventOf(log(sessionId), "approval/resume-finalized", grant.blockSequence) ?: return null
        if (event.sequence <= receipt.sequence || !grant.matches(event.data)) return null
        val status = when (event.data["status"]?.jsonPrimitive?.contentOrNull) {
            "failed" -> LocalWorkAutomationStatus.FAILED
            "cancelled" -> LocalWorkAutomationStatus.CANCELLED
            else -> return null
        }
        val detail = event.data["output"]?.jsonPrimitive?.contentOrNull ?: return null
        return LocalWorkAutomationResult(sessionId, detail, status, detail, grant.blockSequence)
    }

    /** No approval event means no replay privilege, even if global preferences changed. */
    fun authorized(sessionId: String, trigger: LocalAutomationTrigger? = null): Pending? =
        readGrant(sessionId, trigger, includeFinalized = false)

    private fun readGrant(sessionId: String, trigger: LocalAutomationTrigger?, includeFinalized: Boolean): Pending? {
        val eventLog = log(sessionId)
        val blocked = latestBlocked(eventLog) ?: return null
        val approved = eventLog.latest("approval/resume-authorized") ?: return null
        if ((trigger != null && blocked.sequence != trigger.approvalBlockSequence) ||
            approved.data["automation_trigger"] != trigger?.provenance ||
            approved.sequence <= blocked.sequence ||
            approved.data["blocked_sequence"]?.jsonPrimitive?.contentOrNull != blocked.sequence.toString() ||
            approved.data["call_id"]?.jsonPrimitive?.contentOrNull != blocked.call.id ||
            approved.data["root_call_id"]?.jsonPrimitive?.contentOrNull != blocked.rootId ||
            approved.data["contract_sha256"] != blocked.evidence["contract_sha256"] ||
            approved.data["name"]?.jsonPrimitive?.contentOrNull != blocked.call.name ||
            approved.data["arguments_sha256"]?.jsonPrimitive?.contentOrNull != callDigest(blocked.call))
            return null
        val finalized = eventLog.latest("approval/resume-finalized")
        if (!includeFinalized && finalized != null && finalized.sequence > approved.sequence) return null
        val step = stepFor(eventLog, blocked, trigger) ?: return null
        return Pending(sessionId, blocked.sequence, approved.sequence,
            blocked.call, step.first, step.second.second, step.second.first, trigger,
            blocked.rootId, approved.data["contract_sha256"]?.jsonPrimitive?.contentOrNull)
    }

    private fun eventOf(
        eventLog: LocalSessionEventLog, type: String, blockSequence: Long,
    ) = eventLog.latestMatching(setOf(type)) { data ->
        data["blocked_sequence"]?.jsonPrimitive?.contentOrNull == blockSequence.toString()
    }

    private fun Pending.matches(data: JsonObject) =
        data["automation_trigger"] == trigger?.provenance &&
            data["authorization_sequence"]?.jsonPrimitive?.contentOrNull == approvalSequence.toString() &&
            data["blocked_sequence"]?.jsonPrimitive?.contentOrNull == blockSequence.toString() &&
            data["root_call_id"]?.jsonPrimitive?.contentOrNull == rootId &&
            data["call_id"]?.jsonPrimitive?.contentOrNull == call.id &&
            data["arguments_sha256"]?.jsonPrimitive?.contentOrNull == callDigest(call)

    private fun kotlinx.serialization.json.JsonObjectBuilder.addOwner(pending: Pending) {
        pending.trigger?.let { put("automation_trigger", it.provenance) }
        put("blocked_sequence", pending.blockSequence)
        put("authorization_sequence", pending.approvalSequence)
        put("root_call_id", pending.rootId)
        put("call_id", pending.call.id)
        put("arguments_sha256", callDigest(pending.call))
    }

    private fun verifiedReceipt(log: LocalSessionEventLog, pending: Pending): LocalSessionEventLog.Event? {
        val start = eventOf(log, "approval/resume-execution-started", pending.blockSequence) ?: return null
        val finish = eventOf(log, "approval/resume-execution-finished", pending.blockSequence) ?: return null
        return finish.takeIf {
            start.sequence > pending.approvalSequence && start.sequence < finish.sequence &&
                pending.matches(start.data) && pending.matches(finish.data)
        }
    }

    /** Executed inside the same Session runtime lease as the resumed model run.
     * Once STARTED is durable, an unknown result MUST be checked by the user,
     * even if WorkManager restarts between the external effect and its receipt.
     */
    suspend fun execute(pending: Pending, invoke: suspend (LocalToolCall) -> AgentToolResult): Continuation {
        val eventLog = log(pending.sessionId)
        val authorized = authorized(pending.sessionId, pending.trigger)
        pending.trigger?.let { requireApprovalLease(pending.sessionId, it) }
        require(authorized == pending) {
            "用户授权已过期，拒绝后台操作"
        }
        val recorded = eventOf(eventLog,"approval/resume-execution-finished",pending.blockSequence)
        val result = if (recorded != null) {
            val payload = verifiedReceipt(eventLog, pending)?.data ?: throw LocalHarnessBlockedException(
                "审批原操作回执无法核对，请先核实已有结果", pending.sessionId,
            )
            AgentToolResult(
                content = payload["content"]?.jsonPrimitive?.contentOrNull
                    ?: error("已完成工具操作的持久结果缺失"),
                isError = payload["is_error"]?.jsonPrimitive?.booleanOrNull ?: false,
                errorCode = payload["error_code"]?.jsonPrimitive?.contentOrNull,
                retryable = false,
                sideEffect = payload["side_effect"]?.jsonPrimitive?.contentOrNull?.let {
                    AgentToolSideEffect.valueOf(it.uppercase())
                } ?: AgentToolSideEffect.NONE,
            )
        } else {
            if (eventOf(eventLog,"approval/resume-execution-started",pending.blockSequence) != null) {
                throw LocalHarnessBlockedException(
                    "上次批准的工具操作已经开始，但尚无可靠执行回执；请先核对外部结果，再决定是否重新授权。",
                    pending.sessionId,
                )
            }
            eventLog.append("approval/resume-execution-started", buildJsonObject {
                addOwner(pending)
            })
            val actual = invoke(pending.executionCall())
            // Durable tool receipt precedes the next model request.
            eventLog.append("approval/resume-execution-finished", buildJsonObject {
                addOwner(pending)
                put("content", durableToolResultContent(actual.content,actual.retention))
                put("is_error", actual.isError)
                actual.errorCode?.let { put("error_code",it) }
                put("side_effect", actual.sideEffect.name.lowercase())
            })
            actual
        }
        return Continuation(
            history = pending.history + localToolHistoryMessage(
                pending.rootId,result.modelVisibleContent(),ToolResultRetention.DURABLE,
            ),
            step = pending.step,
            callId = pending.rootId,
        )
    }
    fun finalize(sessionId: String, pending: Pending, status: String, output: String) {
        check(sessionId == pending.sessionId && authorized(sessionId, pending.trigger) == pending &&
            verifiedReceipt(log(sessionId), pending) != null) { "无法终结不属于当前审批的执行" }
        log(sessionId).append("approval/resume-finalized",buildJsonObject {
            addOwner(pending)
            put("status",status)
            put("output",output.take(4_000))
        })
    }
}
