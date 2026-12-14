package com.labteto.dshmobile.local.work

import com.labteto.dshmobile.local.agent.LocalForegroundAction
import com.labteto.dshmobile.local.agent.claimTaskSteering
import com.labteto.dshmobile.local.agent.modelMessageForAgentInput
import com.labteto.dshmobile.harness.session.ModelHistoryCheckpointCodec
import com.labteto.dshmobile.local.session.LOCAL_AGENT_INBOX_EVENT_TYPE
import com.labteto.dshmobile.local.agent.encodeLocalAgentInboxEvent
import com.labteto.dshmobile.local.model.LocalHistoryCompactor
import com.labteto.dshmobile.local.model.LocalHistorySummaryMode
import com.labteto.dshmobile.local.model.compact
import com.labteto.dshmobile.local.model.compactOverflow
import com.labteto.dshmobile.local.model.durableModelHistorySnapshot
import com.labteto.dshmobile.local.runtime.MODEL_HISTORY_CHECKPOINT_TURN_INTERVAL
import com.labteto.dshmobile.local.runtime.LocalRuntimeStateStore
import com.labteto.dshmobile.local.runtime.LocalSessionStorageRuntime
import com.labteto.dshmobile.local.model.workSystemPrompt
import com.labteto.dshmobile.local.model.recordRuntimeSystemPromptUpdate
import com.labteto.dshmobile.local.model.reorderInterleavedSystemPromptUpdates
import com.labteto.dshmobile.local.model.stableJsonSha256
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Work-owned durable model-history transaction boundary.
 *
 * A Work run owns its history/inbox projection while Shared Runtime supplies only resource budgets
 * and Session snapshot storage. Shared Runtime does not coordinate Work history compaction or checkpoints.
 */
@Singleton
internal class LocalWorkModelHistoryRuntime @Inject constructor(
    private val runtimeStateStore: LocalRuntimeStateStore,
    private val sessionStorage: LocalSessionStorageRuntime,
    private val workMemory: LocalWorkMemoryRuntime,
    private val workSessionProjection: LocalWorkSessionProjectionRuntime,
) {
    private val compactor = LocalHistoryCompactor(summaries = LocalWorkHistorySummaryStrategy, )
    private val checkpointCodec = ModelHistoryCheckpointCodec()

    internal fun ensureSystemMessage(binding: LocalWorkRunBinding) {
        val history = binding.runHandle.modelHistory
        if (history.firstOrNull()?.get("role")?.jsonPrimitive?.contentOrNull == "system") return
        val prompt = workSystemPrompt(
            workspacePath = sessionStorage.files.workspace.path,
            planMode = binding.state.value.work.planMode,
        )
        history.prepend(
            buildJsonObject {
                put("role", "system")
                put("content", prompt)
            },
        )
        binding.eventLog.append("system/prompt", buildJsonObject { put("content", prompt) })
        updateContextMetrics(binding)
    }

    /**
     * Repair only the proven legacy ordering defect: a system override emitted while a tool
     * receipt was still pending. Complete tool calls and their original results are preserved.
     */
    internal fun repairInterleavedPromptUpdates(binding: LocalWorkRunBinding) {
        val history = binding.runHandle.modelHistory
        val before = history.snapshot()
        val repaired = reorderInterleavedSystemPromptUpdates(before)
        if (repaired == before) return
        history.reset(repaired)
        binding.eventLog.append("model-history/prompt-order-repaired", buildJsonObject {
            put("message_count", repaired.size)
            put("reason", "interleaved_system_prompt_in_tool_batch")
        })
        checkpoint(binding, "model-history/prompt-order-repaired")
        updateContextMetrics(binding)
        persist(binding)
    }

    /** The approving tool's result is already durable when this is called. */
    internal fun publishApprovedPlanPrompt(binding: LocalWorkRunBinding) {
        val snapshot = binding.aggregateSnapshot()
        recordRuntimeSystemPromptUpdate(
            history = binding.runHandle.modelHistory,
            prompt = workSystemPrompt(sessionStorage.files.workspace.path, planMode = false),
            modelState = snapshot.modelState,
            log = binding.eventLog,
        )
        updateContextMetrics(binding)
        persist(binding)
    }

    internal suspend fun claimTaskSteering(binding: LocalWorkRunBinding, action: LocalForegroundAction) {
        val pending = binding.runHandle.pendingInputs
        val history = binding.runHandle.modelHistory
        var claimed = false
        while (true) {
            val input = pending.claimTaskSteering(action) { next, remaining ->
                binding.eventLog.append(
                    LOCAL_AGENT_INBOX_EVENT_TYPE,
                    encodeLocalAgentInboxEvent(
                        action = "claimed",
                        pending = remaining,
                        affected = listOf(next),
                        modelMessages = listOf(modelMessageForAgentInput(next)),
                    ),
                )
            } ?: break
            claimed = true
            history.append(modelMessageForAgentInput(input))
            if (input.memoryInput.isNotBlank()) workMemory.captureAutoMemoryDirective(
                text = input.memoryInput,
                sourceMessageId = input.id,
                binding = binding,
            )
        }
        if (!claimed) return
        binding.state.update { current ->
            current.copy(
                kernel = current.kernel.copy(queuedInputCount = pending.size()),
            )
        }
        updateContextMetrics(binding)
        persist(binding)
    }

    internal fun updateContextMetrics(binding: LocalWorkRunBinding) {
        val resources = runtimeStateStore.resourceSnapshot()
        val budget = runtimeStateStore.historyBudgetFor(
            binding.aggregateSnapshot(),
            resources,
        )
        binding.state.update { current ->
            current.copy(
                kernel = current.kernel.copy(
                    contextChars = binding.runHandle.modelHistory.encodedChars,
                    contextBudgetChars = budget.maxHistoryChars,
                ),
            )
        }
    }

    internal fun compactIfNeeded(
        binding: LocalWorkRunBinding,
        extraTokens: Int = 0,
    ): Boolean {
        val snapshot = binding.aggregateSnapshot()
        val resources = runtimeStateStore.resourceSnapshot()
        val baseBudget = runtimeStateStore.historyBudgetFor(snapshot, resources)
        val history = binding.runHandle.modelHistory
        val budget = workSteadyStateHistoryBudget(
            base = baseBudget,
            currentHistoryTokens = history.estimatedTokens,
            extraTokens = extraTokens,
            state = snapshot,
        )
        val steadyStateApplied = budget.maxHistoryTokens != baseBudget.maxHistoryTokens
        val sourceAsOfSequence = binding.eventLog.latestSequence()
        val sourceCheckpointSequence =
            binding.eventLog.latest(ModelHistoryCheckpointCodec.EVENT_TYPE)?.sequence
        val sourceMessageCount = history.size
        val compaction = history.compact(
            compactor = compactor,
            budget = budget,
            extraTokens = extraTokens,
            summaryMode = LocalHistorySummaryMode.WORK,
            structuredWorkState = structuredWorkState(snapshot, binding.eventLog, workSessionProjection),
        ) ?: run {
            updateContextMetrics(binding)
            return false
        }

        runtimeStateStore.requestPressureStore.advanceGeneration(
            binding.sessionId,
            compaction.estimatedTokensAfter,
        )
        binding.eventLog.append(
            "session/compaction",
            buildJsonObject {
                put("version", 2)
                put("source_as_of_sequence", sourceAsOfSequence)
                sourceCheckpointSequence?.let { put("source_checkpoint_sequence", it) }
                put("source_message_count", sourceMessageCount)
                put("result_message_count", history.size)
                put("omitted_messages", compaction.omittedMessages)
                put("summary", compaction.summary)
                put("summary_digest", stableJsonSha256(JsonPrimitive(compaction.summary)))
                put("estimated_tokens_before", compaction.estimatedTokensBefore)
                put("estimated_tokens_after", compaction.estimatedTokensAfter)
                put("extra_request_tokens", extraTokens)
                put("work_steady_state", steadyStateApplied)
                budget.maxHistoryTokens?.let { put("history_budget_tokens", it) }
                budget.tailTokens?.let { put("tail_budget_tokens", it) }
            },
        )
        checkpoint(binding, "session/compaction")
        updateContextMetrics(binding)
        persist(binding)
        return true
    }

    /** Runs before the foreground request acquires its model slot; never called from overflow. */
    internal suspend fun compactSemanticallyBeforeStep(
        binding: LocalWorkRunBinding,
        extraTokens: Int,
        summarize: suspend (LocalWorkSummaryRequest) -> String?,
    ): Boolean {
        val history = binding.runHandle.modelHistory
        val source = history.snapshot()
        val snapshot = binding.aggregateSnapshot()
        val steering = binding.steeringRevision.value
        val generation = binding.eventLog.resetGeneration
        val budget = workSteadyStateHistoryBudget(
            runtimeStateStore.historyBudgetFor(snapshot, runtimeStateStore.resourceSnapshot()),
            history.estimatedTokens, extraTokens, snapshot)
        val candidate = semanticWorkCompaction(source, budget, extraTokens,
            structuredWorkState(snapshot, binding.eventLog, workSessionProjection), summarize) ?: return false
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        // The auxiliary request's own request/usage events may advance EventLog. Compare the
        // actual source history and Work state, rather than treating those events as edits.
        if (binding.runHandle.cancellationRequested || binding.eventLog.isClosed ||
            binding.eventLog.resetGeneration != generation || binding.steeringRevision.value != steering ||
            history.snapshot() != source || binding.state.value.work != snapshot.work ||
            !LocalWorkSummarySettings.state.value) return false
        val sourceSequence = binding.eventLog.latestSequence()
        history.reset(candidate.messages)
        runtimeStateStore.requestPressureStore.advanceGeneration(binding.sessionId, candidate.estimatedTokensAfter)
        binding.eventLog.append("session/compaction", buildJsonObject {
            put("version", 2); put("trigger", "semantic-background")
            put("source_as_of_sequence", sourceSequence); put("source_message_count", source.size)
            put("result_message_count", candidate.messages.size); put("omitted_messages", candidate.omittedMessages)
            put("summary", candidate.summary); put("summary_digest", stableJsonSha256(JsonPrimitive(candidate.summary)))
            put("estimated_tokens_before", candidate.estimatedTokensBefore)
            put("estimated_tokens_after", candidate.estimatedTokensAfter)
        })
        checkpoint(binding, "session/semantic-compaction")
        updateContextMetrics(binding)
        persist(binding)
        return true
    }

    internal fun persistOverflowCompaction(
        snapshot: com.labteto.dshmobile.local.LocalHarnessState,
        summaryMode: LocalHistorySummaryMode,
        binding: LocalWorkRunBinding,
    ) {
        if (snapshot.sessionId != binding.sessionId) return
        val history = binding.runHandle.modelHistory
        val sourceAsOfSequence = binding.eventLog.latestSequence()
        val sourceCheckpointSequence =
            binding.eventLog.latest(ModelHistoryCheckpointCodec.EVENT_TYPE)?.sequence
        val sourceMessageCount = history.size
        val compaction = history.compactOverflow(
            compactor = compactor,
            summaryMode = summaryMode,
        ) ?: return

        runtimeStateStore.requestPressureStore.advanceGeneration(
            binding.sessionId,
            compaction.estimatedTokensAfter,
        )
        binding.eventLog.append("session/compaction", buildJsonObject {
            put("version", 2)
            put("trigger", "context-overflow")
            put("source_as_of_sequence", sourceAsOfSequence)
            sourceCheckpointSequence?.let { put("source_checkpoint_sequence", it) }
            put("source_message_count", sourceMessageCount)
            put("result_message_count", history.size)
            put("omitted_messages", compaction.omittedMessages)
            put("summary", compaction.summary)
            put("summary_digest", stableJsonSha256(JsonPrimitive(compaction.summary)))
            put("estimated_tokens_before", compaction.estimatedTokensBefore)
            put("estimated_tokens_after", compaction.estimatedTokensAfter)
        })
        checkpoint(binding, "session/context-overflow")
        updateContextMetrics(binding)
        persist(binding)
    }

    internal fun checkpoint(
        binding: LocalWorkRunBinding,
        reason: String,
    ) {
        binding.eventLog.append(
            ModelHistoryCheckpointCodec.EVENT_TYPE,
            checkpointCodec.encode(
                messages = durableModelHistorySnapshot(binding.runHandle.modelHistory.snapshot()),
                reason = reason,
                asOfSequence = binding.eventLog.latestSequence(),
            ),
        )
        binding.runHandle.turnsSinceModelHistoryCheckpoint = 0
    }

    internal fun checkpointAtTurnBoundary(
        binding: LocalWorkRunBinding,
        reason: String,
    ) {
        if (!LocalWorkSummarySettings.state.value) compactIfNeeded(binding)
        binding.runHandle.turnsSinceModelHistoryCheckpoint += 1
        if (
            binding.runHandle.turnsSinceModelHistoryCheckpoint >=
                MODEL_HISTORY_CHECKPOINT_TURN_INTERVAL
        ) {
            checkpoint(binding, reason)
        }
    }

    internal fun persist(binding: LocalWorkRunBinding) {
        sessionStorage.enqueueSnapshot(binding.persistenceSnapshot())
    }
}
