package com.labteto.dshmobile.local.work

import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.model.resolveRecoveryModelProfile
import com.labteto.dshmobile.local.runtime.LOCAL_AGENT_RUN_INPUT_EVENT
import com.labteto.dshmobile.local.runtime.LOCAL_AUTOMATION_RUN_CHECKPOINT_EVENT
import com.labteto.dshmobile.local.runtime.LocalAutomationTrigger
import com.labteto.dshmobile.local.runtime.LocalAgentRunCoordinator
import com.labteto.dshmobile.local.runtime.LocalAgentRunKind
import com.labteto.dshmobile.local.runtime.LocalAgentRunRecoveryContextPolicy
import com.labteto.dshmobile.local.runtime.LocalHarnessBlockedException
import com.labteto.dshmobile.local.session.LocalSessionEventLog

internal data class LocalWorkAutomationRecoveryPlan(
    val executionTask: String,
    val profile: LocalModelProfile? = null,
    val completedOutput: String? = null,
)

internal fun prepareWorkAutomationRecovery(
    prompt: String,
    sessionId: String,
    eventLog: LocalSessionEventLog,
    profiles: List<LocalModelProfile>,
    agentRunCoordinator: LocalAgentRunCoordinator,
    contextPolicy: LocalAgentRunRecoveryContextPolicy? = null,
    trigger: LocalAutomationTrigger? = null,
): LocalWorkAutomationRecoveryPlan {
    fun unproven(): Nothing = throw LocalHarnessBlockedException(
        "本次后台任务的执行记录无法核实，已停止自动续跑。", sessionId,
    )
    val expected = trigger?.provenance ?: unproven()
    val latest = eventLog.latest(LOCAL_AUTOMATION_RUN_CHECKPOINT_EVENT)
    if (latest == null || latest.data["automation_trigger"] != expected) {
        // A new durable admission may have crashed before its first checkpoint. A superseded
        // checkpoint or an already published result, on the other hand, cannot be replayed.
        val prior = eventLog.latestMatching(
            setOf(LOCAL_AUTOMATION_RUN_CHECKPOINT_EVENT, "assistant/message", "system/message"),
        ) { it["automation_trigger"] == expected }
        if (prior != null) unproven()
        return LocalWorkAutomationRecoveryPlan(prompt)
    }
    val runId = latest.data["run_id"] ?: unproven()
    val input = eventLog.latestMatching(setOf(LOCAL_AGENT_RUN_INPUT_EVENT)) { it["run_id"] == runId }
    if (input == null || input.sequence >= latest.sequence ||
        input.data["automation_trigger"] != expected) unproven()
    val repair = eventLog.repairInterruptedTail(force = true)
    val decision = agentRunCoordinator.recoveryDecision(
        sessionId = sessionId,
        repair = repair,
        kind = LocalAgentRunKind.AUTOMATION,
        contextPolicy = contextPolicy,
    ) ?: unproven()
    if (latest.data["run_id"] != kotlinx.serialization.json.JsonPrimitive(decision.runId)) unproven()

    decision.completedOutput?.let { output ->
        return LocalWorkAutomationRecoveryPlan(
            executionTask = prompt,
            completedOutput = output.ifBlank { "后台任务已完成" },
        )
    }

    decision.blockedReason?.let { reason ->
        agentRunCoordinator.markRecoveryBlocked(
            sessionId = sessionId,
            runId = decision.runId,
            reason = reason,
            kind = LocalAgentRunKind.AUTOMATION,
        )
        throw LocalHarnessBlockedException(reason, sessionId)
    }

    val queued = decision.queuedInput ?: unproven()
    val identity = decision.route
    val profile = identity?.let { resolveRecoveryModelProfile(profiles, it) }
    if (identity == null || profile == null) {
        val reason = "后台任务原模型路由已不存在或身份发生变化，已停止自动续跑。"
        agentRunCoordinator.markRecoveryBlocked(
            sessionId = sessionId,
            runId = decision.runId,
            reason = reason,
            kind = LocalAgentRunKind.AUTOMATION,
        )
        throw LocalHarnessBlockedException(reason, sessionId)
    }

    agentRunCoordinator.markRecoveryQueued(
        sessionId = sessionId,
        runId = decision.runId,
        kind = LocalAgentRunKind.AUTOMATION,
    )
    return LocalWorkAutomationRecoveryPlan(
        executionTask = queued.content,
        profile = profile,
    )
}
