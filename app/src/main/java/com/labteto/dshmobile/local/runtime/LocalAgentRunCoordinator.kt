package com.labteto.dshmobile.local.runtime

import com.labteto.dshmobile.local.agent.LocalForegroundAction
import com.labteto.dshmobile.local.agent.recoveredForegroundMessage
import com.labteto.dshmobile.harness.agent.AgentRunIdentity
import com.labteto.dshmobile.harness.agent.AgentRunOwnership
import com.labteto.dshmobile.harness.session.ToolAttemptLedger
import com.labteto.dshmobile.harness.agent.AgentEvent
import com.labteto.dshmobile.harness.agent.QueuedAgentInput
import com.labteto.dshmobile.harness.session.ModelHistoryCheckpointCodec
import com.labteto.dshmobile.harness.session.SessionRecovery
import com.labteto.dshmobile.harness.session.SessionRepairResult
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.agent.LocalAgentRunPolicy
import com.labteto.dshmobile.local.model.LOCAL_MODEL_TOOL_CALLS_EVENT_KEY
import com.labteto.dshmobile.local.model.LocalModelAuthKind
import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.model.LocalModelProtocol
import com.labteto.dshmobile.local.model.routeFingerprint
import com.labteto.dshmobile.local.session.LocalSessionEventLog
import com.labteto.dshmobile.observability.AppLog
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

internal const val LOCAL_AGENT_RUN_CHECKPOINT_EVENT = "agent/run-checkpoint"
internal const val LOCAL_SUBAGENT_RUN_CHECKPOINT_EVENT = "agent/subagent-run-checkpoint"
internal const val LOCAL_AUTOMATION_RUN_CHECKPOINT_EVENT = "agent/automation-run-checkpoint"
internal const val LOCAL_AGENT_RUN_INPUT_EVENT = "agent/run-input"
private const val LOCAL_AGENT_RUN_CHECKPOINT_VERSION = 3

internal enum class LocalAgentRunKind {
    FOREGROUND,
    SUBAGENT,
    AUTOMATION,
}

internal enum class LocalAgentRunCheckpointStatus {
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED,
    STEP_LIMIT,
    RECOVERY_QUEUED,
    RECOVERY_BLOCKED,
}

internal enum class LocalAgentRunPhase {
    TURN_STARTED,
    STEP_STARTED,
    ASSISTANT_OBSERVED,
    TOOL_STARTED,
    TOOL_FINISHED,
    STEP_FINISHED,
    TURN_FINISHED,
    RECOVERY_DEFERRED,
}

internal data class LocalAgentRunResourceBudget(
    val maxModelRequests: Int,
    val maxAgents: Int,
    val maxTerminals: Int,
    val maxVirtualDisplays: Int,
    val maxLanguageServers: Int,
)

internal data class LocalAgentRunContext(
    val runId: String,
    val kind: LocalAgentRunKind,
    val sessionId: String,
    val usageMode: LocalUsageMode,
    val model: String,
    val baseUrl: String,
    val profileId: String? = null,
    val authKind: String? = null,
    val protocol: String? = null,
    val credentialRef: String? = null,
    val routeFingerprint: String? = null,
    val routeContextWindow: Int? = null,
    val planMode: Boolean,
    val policy: LocalAgentRunPolicy,
    val safeAutoApprovalEnabled: Boolean,
    val allowMutation: Boolean,
    val maxSteps: Int,
    val resourceBudget: LocalAgentRunResourceBudget?,
    val toolNames: List<String>,
    val contextChars: Int,
    val input: String,
    val memoryInput: String,
    val startedAt: Long,
    val parentRunId: String? = null,
    val agentId: String? = null,
    val automationProvenance: JsonObject? = null,
)

internal data class LocalAgentRunRouteIdentity(
    val profileId: String?,
    val authKind: String?,
    val protocol: String?,
    val credentialRef: String?,
    val fingerprint: String?,
    val model: String,
    val baseUrl: String,
)

/** The same persisted identity must be used at initial recovery and again at queue admission. */
internal fun JsonObject.localAgentRunRoute(): LocalAgentRunRouteIdentity? {
    val version = (this["version"] as? JsonPrimitive)?.intOrNull ?: return null
    if (version !in 2..LOCAL_AGENT_RUN_CHECKPOINT_VERSION) return null
    fun field(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    val profile = field("profile_id")?.takeIf(String::isNotBlank) ?: return null
    return LocalAgentRunRouteIdentity(
        profileId = profile,
        authKind = field("auth_kind"),
        protocol = field("protocol"),
        credentialRef = field("credential_ref"),
        fingerprint = field("route_fingerprint"),
        model = field("model").orEmpty(),
        baseUrl = field("base_url").orEmpty(),
    )
}

internal data class LocalAgentRunRecoveryDecision(
    val runId: String,
    val queuedInput: QueuedAgentInput? = null,
    val blockedReason: String? = null,
    val blockedCode: String? = null,
    val completedOutput: String? = null,
    val route: LocalAgentRunRouteIdentity? = null,
)

internal data class LocalAgentRunRecoveryContextInput(
    val usageMode: LocalUsageMode?,
    val modelHistory: List<JsonObject>,
    val basePrompt: String,
)

internal fun interface LocalAgentRunRecoveryContextPolicy {
    fun decorate(input: LocalAgentRunRecoveryContextInput): String
}

/**
 * Owns the stable scope and durable recovery checkpoints for one foreground Agent run.
 *
 * The event log remains the source of truth. A restart may automatically continue only after
 * [SessionRecovery] has repaired the interrupted turn and proved that no started tool has an
 * unknown outcome. Unsafe side effects are never retried automatically.
 */
internal class LocalAgentRunCoordinator(
    private val eventLogFor: (String) -> LocalSessionEventLog,
    private val now: () -> Long = System::currentTimeMillis,
    private val idFactory: () -> String = { UUID.randomUUID().toString() },
) {
    private val runOwners = AgentRunOwnership()
    fun start(
        sessionId: String,
        usageMode: LocalUsageMode,
        model: String,
        baseUrl: String,
        routeProfile: LocalModelProfile? = null,
        planMode: Boolean,
        policy: LocalAgentRunPolicy,
        safeAutoApprovalEnabled: Boolean,
        maxSteps: Int,
        input: String,
        memoryInput: String,
        kind: LocalAgentRunKind = LocalAgentRunKind.FOREGROUND,
        allowMutation: Boolean = true,
        resourceBudget: LocalAgentRunResourceBudget? = null,
        toolNames: List<String> = emptyList(),
        contextChars: Int = 0,
        parentRunId: String? = null,
        agentId: String? = null,
        automationProvenance: JsonObject? = null,
    ): LocalAgentRunContext {
        val context = LocalAgentRunContext(
            runId = idFactory(),
            kind = kind,
            sessionId = sessionId,
            usageMode = usageMode,
            model = model,
            baseUrl = baseUrl,
            profileId = routeProfile?.id,
            authKind = routeProfile?.authKind?.name,
            protocol = routeProfile?.let {
                if (it.authKind == LocalModelAuthKind.CHATGPT_PLAN) LocalModelProtocol.RESPONSES.name else it.protocol.name
            },
            credentialRef = routeProfile?.credentialRef,
            routeFingerprint = routeProfile?.routeFingerprint(),
            routeContextWindow = if (kind == LocalAgentRunKind.FOREGROUND && routeProfile != null)
                routeProfile.contextWindowTokensOverride ?: 0 else null,
            planMode = planMode,
            policy = policy,
            safeAutoApprovalEnabled = safeAutoApprovalEnabled,
            allowMutation = allowMutation,
            maxSteps = maxSteps,
            resourceBudget = resourceBudget,
            toolNames = toolNames.distinct().sorted(),
            contextChars = contextChars.coerceAtLeast(0),
            input = input,
            memoryInput = memoryInput,
            startedAt = now(),
            parentRunId = parentRunId,
            agentId = agentId,
            automationProvenance = automationProvenance.takeIf { kind == LocalAgentRunKind.AUTOMATION },
        )
        runOwners.claim(context.ownership()) {
            val log = eventLogFor(sessionId)
            // Store the complete user task exactly once. A checkpoint is a small execution
            // cursor; repeating long prompts on every tool/model step inflates the event log.
            // Recovery links the two durable facts by run ID.
            log.append(LOCAL_AGENT_RUN_INPUT_EVENT, buildJsonObject {
                put("run_id", context.runId)
                put("run_kind", context.kind.name.lowercase())
                context.automationProvenance?.let { put("automation_trigger", it) }
                put("input", context.input)
                put("memory_input", context.memoryInput)
            })
            append(
                context = context,
                status = LocalAgentRunCheckpointStatus.RUNNING,
                phase = LocalAgentRunPhase.TURN_STARTED,
            )
        }
        return context
    }

    fun isCurrentOwner(context: LocalAgentRunContext): Boolean =
        runOwners.isCurrent(context.ownership())

    fun executionContext(context: LocalAgentRunContext) =
        runOwners.executionContext(context.ownership(), context.parentRunId)

    fun ensureCurrentOwner(context: LocalAgentRunContext) {
        if (!isCurrentOwner(context)) {
            throw CancellationException("任务运行时所有权已转移，丢弃旧任务迟到结果")
        }
    }

    fun recordEvent(context: LocalAgentRunContext, event: AgentEvent) {
        val terminal =
            event is AgentEvent.TurnCompleted ||
                event is AgentEvent.TurnStepLimit ||
                event is AgentEvent.TurnFailed ||
                event is AgentEvent.TurnCancelled
        runOwners.commit(context.ownership(), terminal = terminal) {
            when (event) {
                is AgentEvent.TurnStarted -> append(
                    context,
                    LocalAgentRunCheckpointStatus.RUNNING,
                    LocalAgentRunPhase.TURN_STARTED,
                )
                is AgentEvent.StepStarted -> append(
                    context,
                    LocalAgentRunCheckpointStatus.RUNNING,
                    LocalAgentRunPhase.STEP_STARTED,
                    step = event.step,
                )
                is AgentEvent.AssistantObserved -> append(
                    context,
                    LocalAgentRunCheckpointStatus.RUNNING,
                    LocalAgentRunPhase.ASSISTANT_OBSERVED,
                    step = event.step,
                    toolCallCount = event.toolCalls.size,
                    completionReason = event.completionReason.name,
                )
                // AgentTurnEngine reports the model-declared call here. Actual executor admission is
                // persisted as tool/execution-started by the execution coordinator.
                is AgentEvent.ToolStarted -> Unit
                is AgentEvent.ToolFinished -> append(
                    context,
                    LocalAgentRunCheckpointStatus.RUNNING,
                    LocalAgentRunPhase.TOOL_FINISHED,
                    step = event.step,
                    callId = event.call.id,
                    toolName = event.call.name,
                    sideEffect = event.sideEffect.name.lowercase(),
                )
                // ToolFinished already captures the durable continuation point for tool-using steps.
                // Keeping a generic StepFinished checkpoint would erase whether an AssistantObserved
                // event was a final no-tool answer and could cause duplicate replies after restart.
                is AgentEvent.StepFinished -> Unit
                is AgentEvent.TurnCompleted -> append(
                    context,
                    LocalAgentRunCheckpointStatus.COMPLETED,
                    LocalAgentRunPhase.TURN_FINISHED,
                    step = event.steps,
                    answer = event.answer,
                )
                is AgentEvent.TurnStepLimit -> append(
                    context,
                    LocalAgentRunCheckpointStatus.STEP_LIMIT,
                    LocalAgentRunPhase.TURN_FINISHED,
                    step = event.steps,
                    reason = "step_limit",
                )
                is AgentEvent.TurnFailed -> append(
                    context,
                    LocalAgentRunCheckpointStatus.FAILED,
                    LocalAgentRunPhase.TURN_FINISHED,
                    reason = event.completionReason?.name ?: event.reason,
                )
                is AgentEvent.TurnCancelled -> append(
                    context,
                    LocalAgentRunCheckpointStatus.CANCELLED,
                    LocalAgentRunPhase.TURN_FINISHED,
                    reason = "cancelled",
                )
            }
        }
    }

    fun recoveryDecision(
        sessionId: String,
        repair: SessionRepairResult,
        kind: LocalAgentRunKind = LocalAgentRunKind.FOREGROUND,
        contextPolicy: LocalAgentRunRecoveryContextPolicy? = null,
    ): LocalAgentRunRecoveryDecision? {
        val log = eventLogFor(sessionId)
        val checkpointType = eventType(kind)
        val event = log.latest(checkpointType) ?: return null
        val data = event.data
        val version = data["version"]?.jsonPrimitive?.intOrNull ?: return null
        if (version !in 1..LOCAL_AGENT_RUN_CHECKPOINT_VERSION) return null
        val status = data["status"]?.jsonPrimitive?.contentOrNull ?: return null
        val runId = data["run_id"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank) ?: return null
        val route = data.localAgentRunRoute()
        val recoveryUsageMode = data["mode"]?.jsonPrimitive?.contentOrNull?.let { encoded ->
            LocalUsageMode.entries.firstOrNull { mode ->
                mode.name.equals(encoded, ignoreCase = true)
            }
        }

        val requiresExecutableRecovery =
            status == LocalAgentRunCheckpointStatus.RUNNING.name.lowercase() ||
                status == LocalAgentRunCheckpointStatus.RECOVERY_QUEUED.name.lowercase()
        // Version 3 owns complete inputs in a single event. Missing evidence blocks
        // recovery explicitly rather than silently resuming a shortened/new task.
        val durableInputs = if (version >= 3 && requiresExecutableRecovery) {
            log.latestMatching(setOf(LOCAL_AGENT_RUN_INPUT_EVENT)) { input ->
                input["run_id"]?.jsonPrimitive?.contentOrNull == runId
            }?.data ?: return LocalAgentRunRecoveryDecision(
                runId = runId,
                blockedReason = "原任务输入记录缺失，请核对历史消息后手动继续。",
                blockedCode = "RECOVERY_INPUT_MISSING",
                route = route,
            )
        } else null
        if (version < 2 && requiresExecutableRecovery) {
            return LocalAgentRunRecoveryDecision(
                runId = runId,
                blockedReason = "上次任务来自旧版检查点，缺少完整模型路由身份，已停止自动续跑。请手动确认后继续。",
                blockedCode = "RECOVERY_ROUTE_IDENTITY_MISSING",
            )
        }

        if (status == LocalAgentRunCheckpointStatus.COMPLETED.name.lowercase()) {
            if (kind == LocalAgentRunKind.FOREGROUND) return null
            return LocalAgentRunRecoveryDecision(
                runId = runId,
                completedOutput = data["answer"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                route = route,
            )
        }
        if (status == LocalAgentRunCheckpointStatus.RECOVERY_BLOCKED.name.lowercase()) {
            return LocalAgentRunRecoveryDecision(
                runId = runId,
                blockedReason = data["reason"]?.jsonPrimitive?.contentOrNull
                    ?: "上次执行已被恢复保护阻断，请先检查外部状态后再继续。",
                blockedCode = data["reason_code"]?.jsonPrimitive?.contentOrNull,
                route = route,
            )
        }
        val toolRecovery = if (requiresExecutableRecovery) {
            runToolRecoveryFacts(log, checkpointType, runId, kind)
        } else null
        if (requiresExecutableRecovery && (
                repair.toolResults.any { it.code == SessionRecovery.TOOL_OUTCOME_UNKNOWN } ||
                    toolRecovery?.unresolvedEffects == true
            )) {
            return LocalAgentRunRecoveryDecision(
                runId = runId,
                blockedReason = "上次执行的工具副作用仍未结算，已停止自动续跑；请先核实实际结果。",
                blockedCode = "RECOVERY_TOOL_EFFECT_UNKNOWN",
                route = route,
            )
        }
        if (requiresExecutableRecovery && kind != LocalAgentRunKind.FOREGROUND) {
            val allowMutation = data["allow_mutation"]?.jsonPrimitive?.contentOrNull
                ?.toBooleanStrictOrNull() ?: true
            if (allowMutation && toolRecovery?.mutationReceipt == true) {
                return LocalAgentRunRecoveryDecision(
                    runId = runId,
                    blockedReason = "上次后台执行已经进入可能产生副作用的工具阶段。为避免系统重跑造成重复操作，已停止自动续跑，请先检查外部状态。",
                    blockedCode = "RECOVERY_MUTATION_REPLAY_UNSAFE",
                    route = route,
                )
            }
        }
        // A reply has no automatic task to resume. Unknown side effects have already been
        // reconciled above; do not convert a stopped text response into a new execution.
        val foreground = kind == LocalAgentRunKind.FOREGROUND && recoveryUsageMode == LocalUsageMode.WORK
        if (foreground && data["foreground_action"] == JsonPrimitive(LocalForegroundAction.REPLY.wire)) return null
        if (status == LocalAgentRunCheckpointStatus.RECOVERY_QUEUED.name.lowercase()) {
            val continuation = recoveryContinuationPrompt(log, recoveryUsageMode, contextPolicy)
                ?: return recoveryContextFailure(runId, route)
            return LocalAgentRunRecoveryDecision(
                runId = runId,
                queuedInput = QueuedAgentInput(
                    id = "run-recovery:$runId",
                    content = continuation,
                    memoryInput = continuation,
                    modelMessage = if (foreground) recoveredForegroundMessage(data, continuation) else null,
                ),
                route = route,
            )
        }
        if (status != LocalAgentRunCheckpointStatus.RUNNING.name.lowercase()) return null

        if (kind != LocalAgentRunKind.FOREGROUND) {
            val continuation = recoveryContinuationPrompt(log, recoveryUsageMode, contextPolicy)
                ?: return recoveryContextFailure(runId, route)
            return LocalAgentRunRecoveryDecision(
                runId = runId,
                queuedInput = QueuedAgentInput(
                    id = "run-recovery:$runId",
                    content = continuation,
                    memoryInput = (durableInputs ?: data)["memory_input"]?.jsonPrimitive?.contentOrNull
                        ?: (durableInputs ?: data)["input"]?.jsonPrimitive?.contentOrNull
                        ?: continuation,
                ),
                route = route,
            )
        }

        if (repair.repaired && repair.toolResults.isEmpty() && hasDurableFinalAssistant(log)) {
            // Covers the narrower crash window where assistant/message reached disk but the
            // AssistantObserved checkpoint itself did not. Pending/recovered tools always win over
            // this shortcut so unknown side effects can never be hidden.
            return null
        }

        val phase = data["phase"]?.jsonPrimitive?.contentOrNull
        val toolCallCount = data["tool_call_count"]?.jsonPrimitive?.intOrNull
        if (
            phase == LocalAgentRunPhase.ASSISTANT_OBSERVED.name.lowercase() &&
            toolCallCount == 0 &&
            (data["completion_reason"]?.jsonPrimitive?.contentOrNull ?: "COMPLETED") == "COMPLETED"
        ) {
            // The user-visible final answer is already durable. SessionRecovery only needs to close
            // the interrupted bookkeeping tail; replaying the model would duplicate the answer.
            return null
        }

        // A process may die after turn/end is durable but before the terminal run checkpoint is
        // appended. In that narrow window the stale RUNNING checkpoint must never replay a turn
        // that already completed.
        if (!repair.repaired) {
            val durableTurnEnd = log.latest("turn/end")
            if (durableTurnEnd != null && durableTurnEnd.sequence > event.sequence) return null
        }

        val inputEvidence = durableInputs ?: data
        val originalInput = inputEvidence["memory_input"]?.jsonPrimitive?.contentOrNull
            ?: inputEvidence["input"]?.jsonPrimitive?.contentOrNull
            ?: ""
        val continuationPrompt = recoveryContinuationPrompt(log, recoveryUsageMode, contextPolicy)
            ?: return recoveryContextFailure(runId, route)
        val continuation = QueuedAgentInput(
            id = "run-recovery:$runId",
            content = continuationPrompt,
            memoryInput = originalInput.ifBlank { continuationPrompt },
            modelMessage = if (foreground) recoveredForegroundMessage(data, continuationPrompt) else null,
        )
        return LocalAgentRunRecoveryDecision(runId = runId, queuedInput = continuation, route = route)
    }

    private fun recoveryContextFailure(
        runId: String,
        route: LocalAgentRunRouteIdentity?,
    ): LocalAgentRunRecoveryDecision = LocalAgentRunRecoveryDecision(
        runId = runId,
        blockedReason = "恢复上下文生成失败，已保留上次任务与执行记录；请检查诊断信息后手动继续。",
        blockedCode = "RECOVERY_CONTEXT_FAILED",
        route = route,
    )

    private fun recoveryContinuationPrompt(
        log: LocalSessionEventLog,
        usageMode: LocalUsageMode?,
        contextPolicy: LocalAgentRunRecoveryContextPolicy?,
    ): String? {
        val policy = contextPolicy ?: return RECOVERY_CONTINUATION_PROMPT
        return runCatching {
            val modelHistory = log.latest(ModelHistoryCheckpointCodec.EVENT_TYPE)
                ?.let { event -> ModelHistoryCheckpointCodec().decode(event.data) }
                .orEmpty()
            policy.decorate(
                LocalAgentRunRecoveryContextInput(
                    usageMode = usageMode,
                    modelHistory = modelHistory,
                    basePrompt = RECOVERY_CONTINUATION_PROMPT,
                ),
            ).takeIf(String::isNotBlank) ?: error("工作恢复上下文为空")
        }.onFailure { AppLog.failure("AgentRecovery", "decorate_recovery_prompt", it) }
            .getOrNull()
    }
    fun markRecoveryQueued(
        sessionId: String,
        runId: String,
        kind: LocalAgentRunKind = LocalAgentRunKind.FOREGROUND,
    ) {
        appendRecoveryState(
            sessionId = sessionId,
            runId = runId,
            kind = kind,
            status = LocalAgentRunCheckpointStatus.RECOVERY_QUEUED,
            reason = "persisted_runtime_recovery",
        )
    }

    /** Capacity is backpressure, not an unresolved external effect. Keep the original
     * execution evidence eligible after SessionRecovery closes the interrupted tail. */
    fun deferForegroundRecoveryForCapacity(sessionId: String, runId: String, reason: String) {
        appendRecoveryState(
            sessionId, runId, LocalAgentRunKind.FOREGROUND,
            LocalAgentRunCheckpointStatus.RUNNING, reason,
        )
    }

    fun markRecoveryBlocked(
        sessionId: String,
        runId: String,
        reason: String,
        kind: LocalAgentRunKind = LocalAgentRunKind.FOREGROUND,
        reasonCode: String? = null,
    ) {
        appendRecoveryState(
            sessionId = sessionId,
            runId = runId,
            kind = kind,
            status = LocalAgentRunCheckpointStatus.RECOVERY_BLOCKED,
            reason = reason,
            reasonCode = reasonCode,
        )
    }

    private fun append(
        context: LocalAgentRunContext,
        status: LocalAgentRunCheckpointStatus,
        phase: LocalAgentRunPhase,
        step: Int? = null,
        callId: String? = null,
        toolName: String? = null,
        reason: String? = null,
        toolCallCount: Int? = null,
        completionReason: String? = null,
        sideEffect: String? = null,
        answer: String? = null,
    ) {
        eventLogFor(context.sessionId).append(
            eventType(context.kind),
            buildJsonObject {
                put("version", LOCAL_AGENT_RUN_CHECKPOINT_VERSION)
                put("run_id", context.runId)
                put("run_kind", context.kind.name.lowercase())
                context.automationProvenance?.let { put("automation_trigger", it) }
                context.parentRunId?.takeIf(String::isNotBlank)?.let { put("parent_run_id", it) }
                context.agentId?.takeIf(String::isNotBlank)?.let { put("agent_id", it) }
                put("session_id", context.sessionId)
                put("status", status.name.lowercase())
                put("phase", phase.name.lowercase())
                put("mode", context.usageMode.name.lowercase())
                put("model", context.model)
                put("base_url", context.baseUrl)
                context.profileId?.let { put("profile_id", it) }
                context.authKind?.let { put("auth_kind", it) }
                context.protocol?.let { put("protocol", it) }
                context.credentialRef?.let { put("credential_ref", it) }
                context.routeFingerprint?.let { put("route_fingerprint", it) }
                context.routeContextWindow?.let { put("route_context_window", it) }
                put("plan_mode", context.planMode)
                put("safe_auto_approval", context.safeAutoApprovalEnabled)
                context.policy.foregroundAction?.let { put("foreground_action", it.wire) }
                put("tools_enabled", context.policy.toolsEnabled)
                put("allow_tool_execution", context.policy.allowToolExecution)
                put("allow_mutation", context.allowMutation)
                put("max_steps", context.maxSteps)
                put("context_chars", context.contextChars)
                put("tool_names", JsonArray(context.toolNames.map(::JsonPrimitive)))
                context.resourceBudget?.let { budget ->
                    put("max_model_requests", budget.maxModelRequests)
                    put("max_agents", budget.maxAgents)
                    put("max_terminals", budget.maxTerminals)
                    put("max_virtual_displays", budget.maxVirtualDisplays)
                    put("max_language_servers", budget.maxLanguageServers)
                }
                put("started_at", context.startedAt)
                put("updated_at", now())
                step?.let { put("step", it) }
                callId?.let { put("call_id", it) }
                toolName?.let { put("tool_name", it) }
                toolCallCount?.let { put("tool_call_count", it) }
                completionReason?.let { put("completion_reason", it) }
                sideEffect?.takeIf(String::isNotBlank)?.let { put("side_effect", it) }
                answer?.let { put("answer", it) }
                reason?.takeIf(String::isNotBlank)?.let { put("reason", it.take(2_000)) }
            },
        )
    }

    private data class RunToolRecoveryFacts(
        val unresolvedEffects: Boolean = false,
        val mutationReceipt: Boolean = false,
    )

    /** Fold only this run's interval once; prior repair results are never the durable authority. */
    private fun runToolRecoveryFacts(
        log: LocalSessionEventLog,
        checkpointType: String,
        runId: String,
        kind: LocalAgentRunKind,
    ): RunToolRecoveryFacts {
        val start = log.latestMatching(setOf(checkpointType)) { data ->
            data["run_id"]?.jsonPrimitive?.contentOrNull == runId &&
                data["phase"]?.jsonPrimitive?.contentOrNull == LocalAgentRunPhase.TURN_STARTED.name.lowercase()
        } ?: return RunToolRecoveryFacts()
        val ledger = ToolAttemptLedger()
        var mutationReceipt = false
        log.forEachAfter(start.sequence) { event ->
            ledger.observe(event.type, event.data)
            if (event.type == checkpointType &&
                event.data["run_id"]?.jsonPrimitive?.contentOrNull == runId &&
                event.data["phase"]?.jsonPrimitive?.contentOrNull == LocalAgentRunPhase.TOOL_FINISHED.name.lowercase() &&
                event.data["side_effect"]?.jsonPrimitive?.contentOrNull != "none") {
                mutationReceipt = true
            }
            if (event.type == "tool/result" &&
                event.data["settlement_origin"]?.jsonPrimitive?.contentOrNull == "executor_after_cancellation" &&
                event.data["run_id"]?.jsonPrimitive?.contentOrNull == runId &&
                event.data["side_effect"]?.jsonPrimitive?.contentOrNull == "possible") {
                // A cancelled commit can finish before AgentEvent.ToolFinished is delivered.
                // Its exact executor receipt prevents legacy recovery from restarting writes.
                mutationReceipt = true
            }
        }
        val unresolved = ledger.snapshot().any {
            it.unresolvedExternalEffect && (kind != LocalAgentRunKind.SUBAGENT ||
                it.runId == null || it.runId == runId || it.parentRunId == runId)
        }
        // Legacy background recovery restarts a task instead of replaying its exact history;
        // already recorded mutations must still be reconciled before that path can run again.
        return RunToolRecoveryFacts(unresolved, mutationReceipt)
    }

    private fun hasDurableFinalAssistant(log: LocalSessionEventLog): Boolean {
        val turnStart = log.latest("turn/start") ?: return false
        val assistant = log.latest("assistant/message") ?: return false
        if (assistant.sequence <= turnStart.sequence) return false
        if ((assistant.data["_dsh_completion"]?.jsonPrimitive?.contentOrNull ?: "COMPLETED") != "COMPLETED") return false
        val genericToolCalls = assistant.data[LOCAL_MODEL_TOOL_CALLS_EVENT_KEY] as? JsonArray
        if (genericToolCalls != null) return genericToolCalls.isEmpty()
        val legacyToolCalls = assistant.data["tool_calls"] as? JsonArray
        return legacyToolCalls == null || legacyToolCalls.isEmpty()
    }

    private fun eventType(kind: LocalAgentRunKind): String = when (kind) {
        LocalAgentRunKind.FOREGROUND -> LOCAL_AGENT_RUN_CHECKPOINT_EVENT
        LocalAgentRunKind.SUBAGENT -> LOCAL_SUBAGENT_RUN_CHECKPOINT_EVENT
        LocalAgentRunKind.AUTOMATION -> LOCAL_AUTOMATION_RUN_CHECKPOINT_EVENT
    }

    private fun appendRecoveryState(
        sessionId: String,
        runId: String,
        kind: LocalAgentRunKind,
        status: LocalAgentRunCheckpointStatus,
        reason: String,
        reasonCode: String? = null,
    ) {
        val log = eventLogFor(sessionId)
        val previous = log.latest(eventType(kind)) ?: return
        val identity = AgentRunIdentity(
            sessionId, runSlot(kind, previous.data["agent_id"]?.jsonPrimitive?.contentOrNull, runId), runId,
        )
        runOwners.retire(identity) {
            val latest = log.latest(eventType(kind)) ?: return@retire false
            if (latest.data["run_id"]?.jsonPrimitive?.contentOrNull != runId) return@retire false
            val deferring = status == LocalAgentRunCheckpointStatus.RUNNING
            // Do not copy TURN_STARTED: it would move the tool ledger's lower bound.
            val phase = if (deferring) LocalAgentRunPhase.RECOVERY_DEFERRED else LocalAgentRunPhase.TURN_FINISHED
            if (deferring) {
                // Only a live, interrupted foreground checkpoint needs the marker. Never
                // resurrect a completed/cancelled run or overwrite an unknown tool outcome.
                if (kind != LocalAgentRunKind.FOREGROUND ||
                    latest.data["status"] != JsonPrimitive(status.name.lowercase())
                ) return@retire false
                val end = log.latest("turn/end")
                if (end != null && end.sequence > latest.sequence) {
                    if (end.data["recovered"] != JsonPrimitive(true)) return@retire false
                } else if (latest.data["phase"] == JsonPrimitive(phase.name.lowercase())) {
                    return@retire false
                }
            }
            log.append(eventType(kind), buildJsonObject {
                // Status updates preserve the version of the original checkpoint.
                // Legacy v2 inputs remain embedded in that checkpoint; upgrading only
                // the marker would demand a nonexistent v3 run-input event on recovery.
                latest.data.forEach { (key, value) -> put(key, value) }
                put("run_id", runId)
                put("session_id", sessionId)
                put("status", status.name.lowercase())
                put("phase", phase.name.lowercase())
                put("updated_at", now())
                put("reason", reason.take(2_000))
                reasonCode?.takeIf(String::isNotBlank)?.let { put("reason_code", it) }
            })
            true
        }
    }

    private fun LocalAgentRunContext.ownership() =
        AgentRunIdentity(sessionId, runSlot(kind, agentId, runId), runId)

    private fun runSlot(kind: LocalAgentRunKind, agentId: String?, runId: String): String =
        if (kind == LocalAgentRunKind.SUBAGENT) "child:${agentId ?: runId}" else kind.name.lowercase()

    private companion object {
        const val RECOVERY_CONTINUATION_PROMPT =
            "继续执行上次因系统中断而停止的任务。先核对已有结果，再从安全位置继续；不要重复已完成且可能产生副作用的操作。"
    }
}
