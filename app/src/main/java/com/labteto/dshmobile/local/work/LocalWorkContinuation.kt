package com.labteto.dshmobile.local.work

import com.labteto.dshmobile.local.agent.LocalForegroundAction
import com.labteto.dshmobile.harness.agent.QueuedAgentInput
import com.labteto.dshmobile.harness.agent.QueuedAgentInputKind
import com.labteto.dshmobile.harness.agent.AgentContinuationRef
import com.labteto.dshmobile.local.session.LOCAL_AGENT_INBOX_EVENT_TYPE
import com.labteto.dshmobile.local.agent.encodeLocalAgentInboxEvent
import com.labteto.dshmobile.local.LocalModelException
import com.labteto.dshmobile.local.LocalModelFailureOrigin
import com.labteto.dshmobile.local.model.LocalModelAdmissionState
import com.labteto.dshmobile.local.model.LocalModelCompletionReason
import com.labteto.dshmobile.local.model.LocalModelReply
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal const val WORK_OUTPUT_LIMIT_CONTINUATION = "MODEL_OUTPUT_LIMIT"

/**
 * Incomplete provider replies with visible content are durable partial facts, not completed turns.
 * Recover from a NEW request using that checkpoint; never replay the admitted network POST.
 * Missing text or unfinished tool results require manual reconciliation instead.
 */
internal fun interruptedWorkReplyContinuationError(reply: LocalModelReply?): LocalModelException? {
    if (reply?.completionReason != LocalModelCompletionReason.INTERRUPTED ||
        reply.content.isNullOrBlank() || reply.toolCalls.isNotEmpty()) return null
    return LocalModelException(
        code = "MODEL_PARTIAL_STREAM_INTERRUPTED",
        message = "模型流已中断；先核对已保存的部分正文和工具回执，再继续未完成目标",
        retryable = false,
        admissionState = LocalModelAdmissionState.ADMITTED,
        continuationEligible = true,
        origin = LocalModelFailureOrigin.STREAM_PARSE,
    )
}


internal const val INTERNAL_WORK_CONTINUATION_PROMPT =
    "恢复同一工作任务。对照最新用户要求、检查点和工具回执，核对已做事项及尚缺的交付与验收，从第一个可执行的未完成事项继续。沿用现有审批和已结算的结果；状态不明时先核对现场再决定下一步。"

/** Typed, checkpoint-addressed command; internal resume never masquerades as new user input. */
internal data class LocalWorkResumeCommand(
    val sourceRunId: String,
    val checkpointSequence: Long,
    val failureCode: String,
    val index: Int,
    val sourceMessageId: String?,
    val prompt: String = INTERNAL_WORK_CONTINUATION_PROMPT,
    val goalId: String? = null,
    val goalFingerprint: String? = null,
    val goalRevision: Long? = null,
) {
    init {
        require(sourceRunId.isNotBlank() && checkpointSequence >= 0L && index > 0)
    }

    val id: String get() = "continuation-$sourceRunId-$index"

    fun toQueueInput(action: LocalForegroundAction = LocalForegroundAction.REPLY): QueuedAgentInput = QueuedAgentInput(
        content = prompt,
        memoryInput = "",
        modelMessage = buildJsonObject {
            put("role", "system")
            put("content", prompt)
            if (action != LocalForegroundAction.REPLY) {
                val inherited = if (action == LocalForegroundAction.STEER) LocalForegroundAction.TASK else action
                put(LOCAL_WORK_EXECUTION_MODE_KEY, inherited.wire)
            }
        },
        id = id,
        kind = QueuedAgentInputKind.WORK_CONTINUATION,
        continuation = AgentContinuationRef(
            sourceRunId, checkpointSequence, failureCode, index, sourceMessageId,
            goalId, goalFingerprint, goalRevision,
        ),
    )
}

/**
 * Queue a new Work turn instead of replaying the failed provider request.
 *
 * The continuation is a distinct model request with an explicit history boundary. It is only
 * admitted when the failed operation is marked continuation-safe, no user input is waiting and the
 * per-run continuation bound has not been exhausted.
 */
internal fun queueAutomaticWorkContinuation(
    binding: LocalWorkRunBinding,
    sourceRunId: String,
    error: LocalModelException,
    sourceMessageId: String? = null,
    outputLimitProgress: Boolean = false,
): Boolean {
    if (
        !outputLimitProgress && !shouldAutoContinueWorkFailure(
            error = error,
            automaticContinuationCount = binding.automaticContinuationCount,
            pendingInputs = binding.runHandle.pendingInputs.size(),
        )
    ) {
        return false
    }

    if (outputLimitProgress && (binding.runHandle.cancellationRequested || binding.runHandle.pendingInputs.size() != 0)) return false
    // An unsettled write/effect must be reconciled before any autonomous continuation.
    binding.state.value.work.goal?.let { goal ->
        if (hasUnresolvedWorkGoalToolEffects(binding.eventLog, goal)) return false
    }
    val command = LocalWorkResumeCommand(
        sourceRunId = sourceRunId,
        checkpointSequence = binding.eventLog.latestSequence(),
        failureCode = error.code,
        index = binding.automaticContinuationCount + 1,
        sourceMessageId = sourceMessageId,
        prompt = when {
            outputLimitProgress ->
                "上一响应因输出上限暂停，部分正文已保存在历史中。接续正文末尾，只生成尚未完成的内容，不重复已有正文、已执行工具或副作用。"
            error.code == "MODEL_EMPTY_RESPONSE" ->
                "继续当前任务。上一轮模型声明完成但返回了空白内容，没有可采纳的回答或工具调用。请结合真实任务进度和已有回执，重新生成具体结果或继续所需工具操作；不要重复已完成的副作用。"
            error.code in setOf("MODEL_STREAM_PROTOCOL", "MODEL_RESPONSE_PROTOCOL", "RESPONSES_PROTOCOL_ERROR") ->
                "继续当前任务。上一轮模型生成的工具调用或响应结构不符合当前协议，工具尚未执行。请仔细阅读错误原因，必要时使用 tool_search 查询注册工具的正确参数结构，重新生成有效调用并完成原目标；已有回执的工具操作不得重复执行。"
            error.code == "ANTHROPIC_PROTOCOL_ERROR" ->
                "继续当前任务。上一轮服务商响应中的 SSE 或消息块结构不符合 Anthropic Messages 协议，且未形成可执行工具调用。请检查当前已保存回执，查明真实工具名及 Schema，重新生成合法的工具调用继续任务；已完成操作不可重复执行。"
            error.code == "ANTHROPIC_TOOL_ARGUMENTS_INVALID" ->
                "继续当前任务。上一轮工具参数解析失败（" + (error.toolInputIssue ?: "invalid_json_object") +
                    "），目标=" + (error.providerParam ?: "tool_use") + "，该工具尚未执行。先核对历史真实回执；" +
                    "对未知参数用 tool_search 查询真实 Schema，重新生成完整、可解析的 JSON 对象参数并继续任务；" +
                    "已完成的工具副作用不能重复执行。"
            else -> INTERNAL_WORK_CONTINUATION_PROMPT
        },
    )
    val queued = command.toQueueInput(binding.activeAction)
    // The user may queue a new instruction after the earlier pending-count check.
    // Keep failure recovery behind the same atomic user-priority gate as Goal progress.
    val accepted = binding.runHandle.pendingInputs.offerIfEmpty(queued) {
        // One authoritative inbox snapshot is committed while the queue is locked.
        // A process restart can reconstruct the typed continuation before running it.
        binding.eventLog.append(
            LOCAL_AGENT_INBOX_EVENT_TYPE,
            encodeLocalAgentInboxEvent(
                action = "work-continuation-queued",
                pending = binding.runHandle.pendingInputs.snapshot(),
                affected = listOf(queued),
            ),
        )
    }
    if (!accepted) return false
    // Additional lifecycle annotation; the inbox event above owns durable recovery.
    binding.eventLog.append("turn/continuation-queued", buildJsonObject {
        put("source_run_id", command.sourceRunId)
        put("reason", command.failureCode)
        put("failure_kind", com.labteto.dshmobile.local.model.modelFailureKind(error))
        put("continuation_id", command.id)
        put("continuation_index", command.index)
        put("checkpoint_sequence", command.checkpointSequence)
        put("source_message_id", command.sourceMessageId)
        put("origin", "WORK_CONTINUATION")
    })

    if (!outputLimitProgress) binding.automaticContinuationCount = command.index
    binding.continuationParentRunId = command.sourceRunId
    binding.state.update {
        it.copy(
            kernel = it.kernel.copy(queuedInputCount = binding.runHandle.pendingInputs.size()),
            error = null,
        )
    }
    return true
}
