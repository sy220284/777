package com.labteto.dshmobile.local.work

import com.labteto.dshmobile.local.model.forSessionModel
import com.labteto.dshmobile.harness.agent.AgentEvent
import com.labteto.dshmobile.harness.agent.AgentEventSink
import com.labteto.dshmobile.harness.agent.AgentTurnEngine
import com.labteto.dshmobile.harness.agent.AgentModel
import com.labteto.dshmobile.harness.agent.AgentModelReply
import com.labteto.dshmobile.harness.agent.AgentStepLimitExtender
import com.labteto.dshmobile.harness.agent.AgentStopReason
import com.labteto.dshmobile.harness.agent.AgentToolCall
import com.labteto.dshmobile.harness.agent.AgentToolExecutor
import com.labteto.dshmobile.harness.agent.AgentToolResult
import com.labteto.dshmobile.harness.agent.modelVisibleContent
import com.labteto.dshmobile.harness.jobs.JobContinuationPersistenceException
import com.labteto.dshmobile.harness.jobs.JobExecutionSliceBoundaryException
import com.labteto.dshmobile.harness.resource.HarnessResourceKind
import com.labteto.dshmobile.harness.resource.HarnessResourceScheduler
import com.labteto.dshmobile.local.LocalHarnessState
import com.labteto.dshmobile.local.LocalHistoryBudget
import com.labteto.dshmobile.local.LocalModelException
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.TokenUsageAction
import com.labteto.dshmobile.local.TokenUsageContext
import com.labteto.dshmobile.local.buildTokenUsageContext
import com.labteto.dshmobile.local.agent.LocalSubagentCompactionPolicy
import com.labteto.dshmobile.local.agent.LocalSubagentCapabilities
import com.labteto.dshmobile.local.agent.LocalSubagentHistoryMode
import com.labteto.dshmobile.local.agent.LocalAgentSubtreeBudget
import com.labteto.dshmobile.local.agent.withLocalSubagentAgentSlot
import com.labteto.dshmobile.local.agent.captureLocalAgentParentLink
import com.labteto.dshmobile.local.agent.LocalSubagentLaunchSpec
import com.labteto.dshmobile.local.agent.modelMessageForAgentInput
import com.labteto.dshmobile.local.agent.submittedLocalTeamMessageIds
import com.labteto.dshmobile.local.agent.orderLocalTeamInboxBatch
import com.labteto.dshmobile.local.agent.toJson
import com.labteto.dshmobile.local.agent.LocalSubagentModelStepExecutor
import com.labteto.dshmobile.local.agent.validateLocalSubagentLaunchSpec
import com.labteto.dshmobile.local.agent.validateLocalSubagentToolAllowlist
import com.labteto.dshmobile.local.agent.admitLocalAgentScopedToolGrants
import com.labteto.dshmobile.local.agent.filterLocalSubagentSchemas
import com.labteto.dshmobile.local.agent.LocalSubagentResult
import com.labteto.dshmobile.local.agent.LocalSubagentStatus
import com.labteto.dshmobile.local.agent.LocalSubagentToolCallPolicy
import com.labteto.dshmobile.local.agent.LocalRecursiveReadOnlyToolScope
import com.labteto.dshmobile.local.agent.LocalStructuredSubagentOutputException
import com.labteto.dshmobile.local.agent.validateLocalStructuredSubagentOutput
import com.labteto.dshmobile.local.agent.buildLocalSubagentInitialHistory
import com.labteto.dshmobile.local.agent.inheritedHistoryBeforeToolCall
import com.labteto.dshmobile.local.agent.subagentRunPolicy
import com.labteto.dshmobile.local.jobs.LocalJobManager
import com.labteto.dshmobile.local.model.LocalHistoryCompactor
import com.labteto.dshmobile.local.model.LocalImageInputMode
import com.labteto.dshmobile.local.model.LocalModelGateway
import com.labteto.dshmobile.local.model.LocalModelAdmissionPort
import com.labteto.dshmobile.local.model.LocalModelHistoryBuffer
import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.model.LocalModelReply
import com.labteto.dshmobile.local.model.LocalModelRunContext
import com.labteto.dshmobile.local.model.LocalToolCall
import com.labteto.dshmobile.local.model.durableModelHistorySnapshot
import com.labteto.dshmobile.local.model.durableToolResultContent
import com.labteto.dshmobile.local.model.hasMaterializedImageUrls
import com.labteto.dshmobile.local.model.imageInputUnsupported
import com.labteto.dshmobile.local.model.localToolHistoryMessage
import com.labteto.dshmobile.local.model.toRunModelSurface
import com.labteto.dshmobile.local.model.truncateWithoutSplittingSurrogatePair
import com.labteto.dshmobile.local.runtime.LOCAL_AGENT_RUN_CHECKPOINT_EVENT
import com.labteto.dshmobile.local.runtime.LocalAgentProgressTracker
import com.labteto.dshmobile.local.runtime.LocalAgentRunCoordinator
import com.labteto.dshmobile.local.runtime.LocalAgentRunKind
import com.labteto.dshmobile.local.runtime.LocalAgentRunResourceBudget
import com.labteto.dshmobile.local.runtime.SUBAGENT_VIRTUAL_SCREEN_TOOLS
import com.labteto.dshmobile.local.runtime.adaptiveAgentStepLimit
import com.labteto.dshmobile.local.runtime.nextAdaptiveAgentStepLimit
import com.labteto.dshmobile.local.session.LocalSessionEventLog
import com.labteto.dshmobile.local.tools.LocalModelToolStepSurface
import com.labteto.dshmobile.local.tools.LocalSubagentExecutionScope
import com.labteto.dshmobile.local.tools.directToolTarget
import com.labteto.dshmobile.observability.AppLog
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

internal fun runSubagentTurnBoundaryCleanup(
    primaryFailure: Exception?,
    cleanup: () -> Unit,
) {
    try {
        cleanup()
    } catch (cleanupError: Exception) {
        if (primaryFailure == null) throw cleanupError
        if (cleanupError !== primaryFailure) {
            primaryFailure.addSuppressed(cleanupError)
        }
    }
}

/** A persisted route uses its exact credential-checked context, even when Work's active model differs. */
internal fun subagentModelSelection(modelOverride: String?, inheritedModel: String?, pinnedProfileId: String?): String? =
    if (pinnedProfileId != null && modelOverride == pinnedProfileId) null else modelOverride ?: inheritedModel

internal class LocalSubagentRunner(
    private val modelGateway: LocalModelGateway,
    private val resolveBackend: suspend (LocalSubagentCapabilities) -> com.labteto.dshmobile.harness.agent.AgentTurnBackend? = { capabilities ->
        require(capabilities.executionBackend == com.labteto.dshmobile.local.agent.LocalAgentExecutionBackend.IN_PROCESS) { "AGENT_BACKEND_OWNER_REQUIRED" }; null
    },
    private val state: StateFlow<LocalHarnessState>,
    private val jobs: LocalJobManager,
    private val historySnapshot: () -> List<JsonObject>,
    private val contextSnapshot: (String) -> String,
    private val eventLog: () -> LocalSessionEventLog,
    private val schemas: (Boolean, Boolean, MutableSet<String>) -> JsonArray,
    private val captureToolBindings: ((JsonArray) -> com.labteto.dshmobile.harness.tools.ToolBindingSnapshot)? = null,
    private val execute: suspend (LocalToolCall, Boolean, MutableSet<String>) -> AgentToolResult,
    private val teamSchemas: (() -> JsonArray)? = null,
    private val nestedReadonlySchemas: (() -> JsonArray)? = null,
    private val newNestedRunner: (() -> LocalSubagentRunner)? = null,
    private val executeTeamTool: (suspend (String, LocalToolCall) -> AgentToolResult)? = null,
    private val requireTeamRootAuthorization: ((String) -> Unit)? = null,
    private val requireTeamTaskOwnership: ((String) -> Unit)? = null,
    private val spillToolOutput: (String, String) -> Boolean = { _, _ -> false },
    private val prepareMessages: suspend (List<JsonObject>, LocalImageInputMode, LocalModelProfile) -> List<JsonObject>,
    private val resolveImageMode: (LocalImageInputMode, String, String) -> LocalImageInputMode,
    private val onUsage: (String, LocalModelReply, TokenUsageContext) -> Unit = { _, _, _ -> },
    private val onNativeImageAccepted: (String, String) -> Unit = { _, _ -> },
    private val onNativeImageRejected: (String, String) -> Unit = { _, _ -> },
    private val resourceScheduler: HarnessResourceScheduler,
    private val acquireVirtualScreen: suspend (String) -> String? = { null },
    private val releaseVirtualScreen: (String) -> Unit = { },
    private val historyBudget: ((LocalModelProfile) -> LocalHistoryBudget)? = null,
    private val historyCompactor: LocalHistoryCompactor = LocalHistoryCompactor(summaries = LocalWorkHistorySummaryStrategy, ),
    private val runCoordinator: LocalAgentRunCoordinator? = null,
    private val runSessionId: () -> String = { state.value.sessionId },
    private val runKind: LocalAgentRunKind = LocalAgentRunKind.SUBAGENT,
    private val modelAdmission: LocalModelAdmissionPort? = null,
    private val compactionPolicy: LocalSubagentCompactionPolicy,
    private val importToolImages: suspend (com.labteto.dshmobile.harness.tools.ToolRichContent?) -> List<com.labteto.dshmobile.local.attachment.LocalImportedAttachment> = { emptyList() },
) {
    private val historyPolicy = com.labteto.dshmobile.local.agent.LocalSubagentHistoryPolicy(
        spillToolOutput = spillToolOutput,
        historyCompactor = historyCompactor,
        eventLog = eventLog,
    )

    private val modelStepExecutor = LocalSubagentModelStepExecutor(
        modelGateway = modelGateway,
        modelAttempts = { state.value.modelState.modelAttempts },
        resourceScheduler = resourceScheduler,
        eventLog = eventLog,
        historyCompactor = historyCompactor,
        admission = modelAdmission,
    )

    suspend fun run(
        spec: LocalSubagentLaunchSpec,
    ): String = runResult(spec).output

    internal fun prepareForkSeed(
        task: String,
        parentCallId: String,
        outputSchema: JsonObject? = null,
        instructions: String = "",
        allowMutation: Boolean,
    ): List<JsonObject> =
        durableModelHistorySnapshot(
            buildLocalSubagentInitialHistory(
                baseHistory = inheritedHistoryBeforeToolCall(historySnapshot(), parentCallId),
                task = task,
                inheritParentHistory = true,
                allowMutation = allowMutation,
                context = contextSnapshot(task),
                outputSchema = outputSchema,
                instructions = instructions,
            ),
        )

    suspend fun runResult(
        spec: LocalSubagentLaunchSpec,
        recoveredHistory: List<JsonObject>? = null,
        recoveredClaimedMessageIds: Set<String> = emptySet(),
        recoveredStep: Int = 0,
        recoveredSoftStepLimit: Int? = null,
        recoveredEnabledOptionalTools: Set<String> = emptySet(),
        resumeAfterCompletion: Boolean = false,
        onCheckpointProgress: ((step: Int, totalLimit: Int) -> Unit)? = null,
        executionFence: () -> Unit = {},
        subtreeBudget: LocalAgentSubtreeBudget = LocalAgentSubtreeBudget(),
        agentSlotWaitMillis: Long? = null,
    ): LocalSubagentResult {
        val validated = validateLocalSubagentLaunchSpec(
            spec,
            structuredOutputSupported = true,
        )
        return withLocalSubagentAgentSlot(
            scheduler = resourceScheduler,
            owner = "subagent:" + validated.task.take(80),
            waitMillis = agentSlotWaitMillis,
        ) {
            var virtualScreenId: String? = null
            try {
                if (validated.capabilities.virtualScreen) {
                    virtualScreenId = acquireVirtualScreen(validated.task.take(80))
                    require(virtualScreenId != null) {
                        "SUBAGENT_VIRTUAL_SCREEN_UNAVAILABLE：请求了独立虚拟屏，但当前无法分配"
                    }
                }
                runResultWithLease(
                    spec = validated,
                    virtualScreenId = virtualScreenId,
                    recoveredHistory = recoveredHistory,
                    recoveredClaimedMessageIds = recoveredClaimedMessageIds,
                    recoveredStep = recoveredStep,
                    recoveredSoftStepLimit = recoveredSoftStepLimit,
                    recoveredEnabledOptionalTools = recoveredEnabledOptionalTools,
                    resumeAfterCompletion = resumeAfterCompletion,
                    onCheckpointProgress = onCheckpointProgress,
                    executionFence = executionFence,
                    subtreeBudget = subtreeBudget,
                )
            } finally {
                virtualScreenId?.let(releaseVirtualScreen)
            }
        }
    }

    private suspend fun runResultWithLease(
        spec: LocalSubagentLaunchSpec,
        virtualScreenId: String?,
        recoveredHistory: List<JsonObject>?,
        recoveredClaimedMessageIds: Set<String>,
        recoveredStep: Int,
        recoveredSoftStepLimit: Int?,
        recoveredEnabledOptionalTools: Set<String>,
        resumeAfterCompletion: Boolean,
        onCheckpointProgress: ((step: Int, totalLimit: Int) -> Unit)?,
        executionFence: () -> Unit,
        subtreeBudget: LocalAgentSubtreeBudget,
    ): LocalSubagentResult {
        val task = spec.task
        val instructions = spec.instructions
        val capabilities: LocalSubagentCapabilities = spec.capabilities
        require(!capabilities.workflowManaged || currentCoroutineContext()[LocalWorkflowExecutionFence] != null) {
            "WORKFLOW_EXECUTION_FENCE_REQUIRED"
        }
        val inheritHistory = capabilities.historyMode == LocalSubagentHistoryMode.INHERIT_PARENT
        val allowMutation = capabilities.allowMutation
        val backgroundJobId = spec.backgroundJobId
        suspend fun ensureTeamRootAuthorization() {
            if (!capabilities.teamManaged) return
            val jobId = requireNotNull(backgroundJobId) { "TEAM_MEMBER_JOB_ID_REQUIRED" }
            val check = requireNotNull(requireTeamRootAuthorization) {
                "TEAM_MEMBER_AUTHORIZATION_GATE_REQUIRED"
            }
            awaitCommittedTeamAgentAdmission(check = { check(jobId) })
        }
        val parentCallId = spec.parentCallId
        val modelOverride = spec.modelOverride
        val maxSteps = spec.maxSteps
        val subagentId = backgroundJobId
            ?.let(::localPersistentSubagentId)
            ?: "sa-" + UUID.randomUUID().toString().replace("-", "").take(12)
        val recoveringHistory = recoveredHistory != null
        val history = LocalModelHistoryBuffer().apply {
            reset(
                recoveredHistory
                    ?: if (inheritHistory) {
                        inheritedHistoryBeforeToolCall(historySnapshot(), parentCallId)
                    } else {
                        emptyList()
                    },
            )
        }
        history.reset(history.snapshot().map { JsonObject(it - LOCAL_WORK_EXECUTION_MODE_KEY) })
        val claimedMessageIds = linkedSetOf<String>().apply {
            addAll(recoveredClaimedMessageIds)
        }
        val progress = ArrayDeque<String>()
        val progressTracker = LocalAgentProgressTracker()
        val current = state.value
        val inheritedModel = current.modelState.modelSelection.activeProfileId
        val pinnedProfile = currentCoroutineContext()[LocalModelRunContext]?.profile
        val selection = subagentModelSelection(modelOverride, inheritedModel, pinnedProfile?.id)
        val runProfile = try { modelGateway.profileForRun(selection) } catch (error: Exception) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            return LocalSubagentResult(LocalSubagentStatus.FAILED,
                "[subagent][$subagentId] ${error.message}", (error as? LocalModelException)?.code ?: "NO_MODEL_CREDENTIAL")
        }
        val runSurface = runProfile.toRunModelSurface()
        val snapshot = current.copy(
            modelState = current.modelState.forSessionModel(runProfile),
        )
        val routeModel = runSurface.model
        val runHistoryBudget = historyBudget?.invoke(runProfile)
        val runCachePolicy = runSurface.promptCachePolicy
        val stepLimit = adaptiveAgentStepLimit(
            configuredBase = maxSteps,
            task = task,
            contextChars = history.encodedChars + task.length + instructions.length,
            contextBudgetChars = runHistoryBudget?.maxHistoryChars ?: snapshot.kernel.contextBudgetChars,
            pressure = resourceScheduler.snapshot().pressure,
            kind = runKind,
        )
        val repliesByStep = mutableMapOf<Int, LocalModelReply>()
        // Step-local evidence only: never infer an unseen provider reply from recovered Inbox ACKs.
        val submittedMessageIdsByStep = mutableMapOf<Int, Set<String>>()
        val recoveredBaseStep = recoveredStep.coerceAtLeast(0)
        var activationStep = 0
        var modelStep = recoveredBaseStep
        var totalBudgetLimit = resolveSubagentTotalBudgetLimit(
            adaptiveStepLimit = stepLimit,
            recoveredStep = recoveredBaseStep,
            recoveredSoftStepLimit = recoveredSoftStepLimit,
            resumeAfterCompletion = resumeAfterCompletion,
            maxDynamicSteps = MAX_DYNAMIC_STEPS,
        )
        var pendingTerminalOutput: String? = null
        val modelToolStepSurface = LocalModelToolStepSurface()
        val canDelegateNested = !capabilities.allowMutation && !capabilities.continuable &&
            capabilities.depth < capabilities.maxDepth && runCoordinator != null &&
            snapshot.kernel.resources.maxAgents > capabilities.depth
        val toolCallPolicy = LocalSubagentToolCallPolicy(
            allowMutation, virtualScreenId, modelToolStepSurface, capabilities.toolAllowlist,
            teamManaged = capabilities.teamManaged,
        )
        val enabledOptionalTools = admitLocalAgentScopedToolGrants(
            capabilities, recoveredEnabledOptionalTools,
        ).toCollection(linkedSetOf())
        fun executionSchemas(mutation: Boolean, virtual: Boolean, enabled: MutableSet<String>): JsonArray {
            val normal = schemas(mutation, virtual, enabled)
            val team = if (capabilities.teamManaged && backgroundJobId != null)
                teamSchemas?.invoke().orEmpty() else emptyList()
            val nested = if (canDelegateNested) nestedReadonlySchemas?.invoke().orEmpty() else emptyList()
            return LocalRecursiveReadOnlyToolScope.visibleSchemas(
                JsonArray(normal + team + nested),
                capabilities,
            )
        }
        val initialToolSchemas = executionSchemas(
            allowMutation,
            virtualScreenId != null,
            enabledOptionalTools,
        )
        validateLocalSubagentToolAllowlist(initialToolSchemas, capabilities)
        require(spec.parentLink == null || spec.parentLink.sessionId == runSessionId()) {
            "AGENT_PARENT_SESSION_MISMATCH"
        }

        eventLog().append("subagent/start", buildJsonObject {
            put("agent_id", subagentId)
            put("background_job_id", backgroundJobId ?: "")
            spec.parentLink?.let { put("parent_link", it.toJson()) }
            put("model", routeModel)
            put("profile_id", runProfile.id)
            put("auth_kind", runProfile.authKind.name)
            put("protocol", runProfile.protocol.name)
            put("base_url", runProfile.baseUrl)
            put("max_steps", stepLimit)
            put("task", task.take(2_000))
            put("instructions_chars", instructions.length)
            put("allow_mutation", capabilities.allowMutation)
            put("continuable", capabilities.continuable)
            put("history_mode", capabilities.historyMode.name.lowercase())
            put("max_depth", capabilities.maxDepth)
            put("depth", capabilities.depth)
            capabilities.toolAllowlist?.let { allowlist ->
                put("tool_allowlist", JsonArray(allowlist.sorted().map(::JsonPrimitive)))
            }
            virtualScreenId?.let { put("virtual_screen_id", it) }
        })
        if (!modelGateway.hasCredential(runProfile)) {
            val output = "[subagent][$subagentId][NO_MODEL_CREDENTIAL] 子代理无法读取当前模型凭据"
            eventLog().append("subagent/end", buildJsonObject {
                put("agent_id", subagentId)
                put("status", "failed")
                put("code", "NO_MODEL_CREDENTIAL")
            })
            return LocalSubagentResult(LocalSubagentStatus.FAILED, output, "NO_MODEL_CREDENTIAL")
        }
        val parentRunId = spec.parentLink?.parentRunId ?: parentCallId?.let { callId ->
            eventLog().latestMatching(setOf(LOCAL_AGENT_RUN_CHECKPOINT_EVENT)) { data ->
                data["call_id"]?.jsonPrimitive?.contentOrNull == callId
            }?.data?.get("run_id")?.jsonPrimitive?.contentOrNull
        }
        val taskRunId = com.labteto.dshmobile.local.usage.resolveTokenUsageTaskRunId(eventLog(), parentRunId)
        val runContext = runCoordinator?.start(
            sessionId = runSessionId(),
            usageMode = LocalUsageMode.WORK,
            model = routeModel,
            baseUrl = snapshot.modelState.baseUrl,
            routeProfile = runProfile,
            planMode = snapshot.work.planMode,
            policy = subagentRunPolicy,
            safeAutoApprovalEnabled = snapshot.safeAutoApprovalEnabled,
            maxSteps = stepLimit,
            input = task,
            memoryInput = task,
            kind = runKind,
            allowMutation = allowMutation,
            resourceBudget = LocalAgentRunResourceBudget(
                maxModelRequests = snapshot.kernel.resources.maxModelRequests,
                maxAgents = snapshot.kernel.resources.maxAgents,
                maxTerminals = snapshot.kernel.resources.maxTerminals,
                maxVirtualDisplays = snapshot.kernel.resources.maxVirtualDisplays,
                maxLanguageServers = snapshot.kernel.resources.maxLanguageServers,
            ),
            toolNames = filterLocalSubagentSchemas(
                initialToolSchemas,
                capabilities,
            ).mapNotNull { element ->
                val function = (element as? JsonObject)?.get("function") as? JsonObject
                (function?.get("name") as? JsonPrimitive)?.content
            },
            contextChars = history.encodedChars + task.length + instructions.length,
            parentRunId = parentRunId,
            agentId = subagentId,
            automationProvenance = if (runKind == LocalAgentRunKind.AUTOMATION) {
                kotlinx.coroutines.currentCoroutineContext()[com.labteto.dshmobile.local.runtime.LocalAutomationTrigger]?.provenance
            } else null,
        )

        val resultIds = mutableMapOf<Int, String>()

        fun persistContinuationCheckpoint(
            step: Int,
            terminalOutput: String? = null,
        ) {
            val jobId = backgroundJobId ?: return
            val previousResultId = resultIds[step]
            val resultId = terminalOutput?.takeIf(String::isNotBlank)?.let {
                previousResultId ?: UUID.randomUUID().toString()
            }
            try {
                eventLog().append(
                    LOCAL_SUBAGENT_HISTORY_CHECKPOINT_EVENT,
                    encodeLocalSubagentHistoryCheckpoint(
                        backgroundJobId = jobId,
                        agentId = subagentId,
                        step = step,
                        history = durableModelHistorySnapshot(history.snapshot()),
                        claimedMessageIds = claimedMessageIds,
                        softStepLimit = totalBudgetLimit,
                        enabledOptionalTools = enabledOptionalTools.toSet(),
                        terminalOutput = terminalOutput,
                        resultId = resultId,
                        resultFirst = previousResultId == null,
                    ),
                )
                if (resultId != null) resultIds[step] = resultId
                onCheckpointProgress?.let { sink ->
                    runCatching { sink(step, totalBudgetLimit) }
                        .onFailure { error ->
                            AppLog.warn(
                                "LocalSubagentRunner",
                                "子智能体进度上报失败 agent=$subagentId step=$step",
                                error,
                            )
                        }
                }
            } catch (error: Exception) {
                throw JobContinuationPersistenceException(
                    "持久子代理历史检查点写入失败",
                    error,
                )
            }
        }

        var primaryFailure: Exception? = null
        try {
            if (!recoveringHistory) {
                history.reset(
                    buildLocalSubagentInitialHistory(
                        baseHistory = history.snapshot(),
                        task = task,
                        inheritParentHistory = inheritHistory,
                        allowMutation = allowMutation,
                        context = contextSnapshot(task),
                        outputSchema = capabilities.outputSchema,
                        instructions = instructions,
                    ),
                )
            }
            if (recoveringHistory) {
                history.reset(
                    history.snapshot().filterNot { message ->
                        message["role"]?.jsonPrimitive?.contentOrNull == "system" &&
                            message["content"]?.jsonPrimitive?.contentOrNull
                                ?.startsWith("【独立虚拟屏】id=") == true
                    },
                )
            }
            virtualScreenId?.let { id ->
                history.append(buildJsonObject {
                    put("role", "system")
                    put(
                        "content",
                        "【独立虚拟屏】id=$id；界面操作仅用 android_vscreen_* 并传入该 id，禁止操作主屏。",
                    )
                })
            }
            backgroundJobId?.let { jobId ->
                val staleClaimedIds = jobs.peekMessages(jobId)
                    .mapTo(linkedSetOf()) { it.id }
                    .intersect(claimedMessageIds)
                if (staleClaimedIds.isNotEmpty()) {
                    jobs.acknowledgeMessages(jobId, staleClaimedIds, runSessionId())
                }
            }
            persistContinuationCheckpoint(step = modelStep)
            if (totalBudgetLimit <= recoveredBaseStep) {
                return LocalSubagentResult(
                    LocalSubagentStatus.STEP_LIMIT,
                    "[subagent][$subagentId][STEP_LIMIT] 已恢复到第 $recoveredBaseStep 步，当前执行预算已用尽；没有重跑已完成步骤。",
                    "STEP_LIMIT",
                )
            }
            val remainingSteps = totalBudgetLimit - recoveredBaseStep
            val loop = AgentTurnEngine(
                backend = resolveBackend(capabilities),
                model = AgentModel {
                    executionFence()
                    ensureTeamRootAuthorization()
                    currentCoroutineContext().ensureActive()
                    val claimedForThisRequest = mutableListOf<com.labteto.dshmobile.harness.agent.QueuedAgentInput>()
                    backgroundJobId?.let { jobId ->
                        val freshInputs = jobs.peekMessages(jobId)
                            .filterNot { message -> message.id in claimedMessageIds }
                        val queuedMessages = if (capabilities.teamManaged) {
                            orderLocalTeamInboxBatch(freshInputs, runSessionId())
                        } else freshInputs
                        if (queuedMessages.isNotEmpty()) {
                            eventLog().append(
                                LOCAL_SUBAGENT_INBOX_CLAIM_EVENT,
                                encodeLocalSubagentInboxClaimEvent(
                                    agentId = subagentId,
                                    backgroundJobId = jobId,
                                    messages = queuedMessages,
                                ),
                            )
                            queuedMessages.forEach { message ->
                                history.append(modelMessageForAgentInput(message))
                                claimedMessageIds += message.id
                                claimedForThisRequest += message
                            }
                            persistContinuationCheckpoint(step = modelStep)
                            jobs.acknowledgeMessages(
                                jobId,
                                queuedMessages.mapTo(linkedSetOf()) { it.id },
                                runSessionId(),
                            )
                        }
                    }
                    compactionPolicy.beforeModelStep(
                        historyPolicy,
                        history,
                        subagentId,
                        modelStep,
                        runHistoryBudget,
                        runCachePolicy,
                    )
                    activationStep += 1
                    modelStep = addSubagentSteps(recoveredBaseStep, activationStep)
                    val durableHistory = history.snapshot()
                    val selectedMode = resolveImageMode(snapshot.modelState.imageInputMode, snapshot.modelState.baseUrl, routeModel)
                    com.labteto.dshmobile.local.model.requireLocalImageInputSupported(
                        durableHistory,
                        unsupported = resolveImageMode(LocalImageInputMode.AUTO, snapshot.modelState.baseUrl, routeModel) == LocalImageInputMode.TOOL,
                    )
                    val preparedHistory = prepareMessages(
                        durableHistory,
                        selectedMode,
                        runProfile,
                    )
                    // Only record a delivery as submitted when the exact normalized message survived
                    // compaction and reached the model request. Dropped history remains unconfirmed.
                    val actuallySubmitted = submittedLocalTeamMessageIds(
                        claimedForThisRequest, preparedHistory,
                    )
                    if (actuallySubmitted.isNotEmpty()) {
                        submittedMessageIdsByStep[activationStep] = actuallySubmitted
                    }
                    val nativeImagesSent = hasMaterializedImageUrls(preparedHistory)
                    val reply = try {
                        // A child tree shares one bounded model-step grant across every descendant.
                        if (capabilities.depth > 1) subtreeBudget.claimModelStep()
                        modelStepExecutor.complete(
                            surface = runSurface,
                            history = preparedHistory,
                            tools = filterLocalSubagentSchemas(
                                executionSchemas(allowMutation, virtualScreenId != null, enabledOptionalTools),
                                capabilities,
                            ).let { advertised ->
                                modelToolStepSurface.capture(advertised, captureToolBindings?.invoke(advertised))
                            },
                            subagentId = subagentId,
                            step = modelStep,
                            responseFormat = capabilities.outputSchema
                                ?.takeIf {
                                    runProfile.protocol == com.labteto.dshmobile.local.model.LocalModelProtocol.RESPONSES &&
                                        com.labteto.dshmobile.local.model.DeepSeekChatRequestPolicy.isOfficial(
                                            runProfile.model, runProfile.baseUrl)
                                }?.let { schema ->
                                    buildJsonObject {
                                        put("type", "json_schema")
                                        put("name", "subagent_result")
                                        put("schema", schema)
                                    }
                                },
                            durableHistory = history,
                        ).also {
                            // An ancestor may lose its Run while a remote model request is in flight.
                            // Discard the late reply before usage/history/ToolStarted can commit.
                            executionFence()
                            if (nativeImagesSent) {
                                onNativeImageAccepted(snapshot.modelState.baseUrl, routeModel)
                            }
                        }
                    } catch (error: Throwable) {
                        val nativeImageRejected =
                            nativeImagesSent &&
                                imageInputUnsupported(error)
                        if (nativeImageRejected) {
                            onNativeImageRejected(snapshot.modelState.baseUrl, routeModel)
                        }
                        if (nativeImageRejected) {
                            throw IllegalStateException(
                                "当前模型不支持图片理解，请切换支持图片的模型后重试。",
                                error,
                            )
                        } else {
                            throw error
                        }
                    }
                    currentCoroutineContext().ensureActive()
                    val usageAction = if (runKind == LocalAgentRunKind.AUTOMATION) {
                        TokenUsageAction.AUTOMATION
                    } else {
                        TokenUsageAction.WORK_SUBAGENT
                    }
                    val usageContext = buildTokenUsageContext(
                        snapshot = snapshot,
                        action = usageAction,
                        turnId = runContext?.runId ?: subagentId,
                        runId = runContext?.runId ?: subagentId,
                        parentRunId = parentRunId,
                        taskRunId = taskRunId ?: runContext?.runId ?: subagentId,
                        runKind = runKind,
                        agentId = subagentId,
                        taskLabel = task,
                        step = modelStep,
                    ).copy(sessionId = runSessionId())
                    onUsage(routeModel, reply, usageContext)
                    repliesByStep[activationStep] = reply
                    AgentModelReply(
                        completionReason = reply.completionReason,
                        rawStopReason = reply.rawStopReason,
                        reportedUsage = com.labteto.dshmobile.local.model.agentReportedModelUsage(reply.usage),
                        content = reply.content.orEmpty(),
                        toolCalls = reply.toolCalls.map { call ->
                            AgentToolCall(
                                id = call.id,
                                name = call.name,
                                arguments = call.arguments,
                                rawArguments = call.rawArguments,
                            )
                        },
                    )
                },
                tools = AgentToolExecutor { call ->
                    modelToolStepSurface.executeBound {
                        executionFence()
                        ensureTeamRootAuthorization()
                        currentCoroutineContext().ensureActive()
                        val targetCall = call.directToolTarget() ?: call
                        LocalRecursiveReadOnlyToolScope.rejection(targetCall, capabilities)
                            ?: toolCallPolicy.rejection(call, targetCall)
                            ?: withContext(LocalModelRunContext(runProfile) +
                                LocalSubagentExecutionScope(capabilities, virtualScreenId, canDelegateNested)) {
                            currentCoroutineContext().ensureActive()
                            if (capabilities.teamManaged) {
                                requireNotNull(requireTeamTaskOwnership) {
                                    "TEAM_TASK_OWNERSHIP_GATE_REQUIRED"
                                }(requireNotNull(backgroundJobId))
                            }
                            if (canDelegateNested && targetCall.name == "subagent") {
                                dispatchLocalNestedSubagent(
                                    call = targetCall,
                                    parentCapabilities = capabilities,
                                    parentProfileId = runProfile.id,
                                    parentMaxSteps = maxSteps,
                                    subtreeBudget = subtreeBudget,
                                    availableAgentSlots = {
                                        resourceScheduler.snapshot().availableAgentSlots
                                    },
                                    captureParent = { toolId -> captureLocalAgentParentLink(toolId) },
                                    ensureParentOwner = {
                                        executionFence()
                                        runContext?.let { parentContext ->
                                            runCoordinator?.ensureCurrentOwner(parentContext)
                                        }
                                    },
                                    runChild = { childSpec, sharedBudget ->
                                        requireNotNull(newNestedRunner) {
                                            "NESTED_DELEGATION_RUNNER_UNAVAILABLE"
                                        }().runResult(
                                            spec = childSpec,
                                            executionFence = {
                                                executionFence()
                                                // Parent must still own its Run before a descendant acts.
                                                runContext?.let { parentContext ->
                                                    runCoordinator?.ensureCurrentOwner(parentContext)
                                                }
                                            },
                                            subtreeBudget = sharedBudget,
                                            agentSlotWaitMillis = 5_000L,
                                        )
                                    },
                                )
                            } else if (capabilities.teamManaged &&
                                LocalAgentTeamContract.isTeamChildControlCall(targetCall.name)) {
                                requireNotNull(executeTeamTool) { "TEAM_CALLER_UNAVAILABLE" }(
                                    requireNotNull(backgroundJobId), targetCall.toLocalToolCall(),
                                )
                            } else {
                                val admittedCall = call.toLocalToolCall()
                                val invoke: suspend () -> AgentToolResult = {
                                    execute(admittedCall, allowMutation, enabledOptionalTools)
                                        .also { currentCoroutineContext().ensureActive() }
                                }
                                if (capabilities.teamManaged) {
                                    val jobId = requireNotNull(backgroundJobId)
                                    val check = requireNotNull(requireTeamTaskOwnership) {
                                        "TEAM_TASK_OWNERSHIP_GATE_REQUIRED"
                                    }
                                    withContext(LocalTeamToolExecutionAdmission {
                                        executionFence()
                                        ensureTeamRootAuthorization()
                                        runContext?.let { runCoordinator?.ensureCurrentOwner(it) }
                                        check(jobId)
                                    }) { invoke() }
                                } else invoke()
                            }
                        }
                    }
                },
                eventSink = AgentEventSink { event ->
                    if (runContext != null && runCoordinator?.isCurrentOwner(runContext) == false) {
                        return@AgentEventSink
                    }
                    when (event) {
                        is AgentEvent.AssistantObserved -> {
                            val absoluteStep = addSubagentSteps(recoveredBaseStep, event.step)
                            val reply = repliesByStep.remove(event.step)
                                ?: error("缺少子代理第 $absoluteStep 步模型响应")
                            progressTracker.recordAssistant(reply.content.orEmpty(), reply.toolCalls.size)
                            history.append(reply.message)
                            pendingTerminalOutput = if (reply.completionReason == com.labteto.dshmobile.local.model.LocalModelCompletionReason.COMPLETED && reply.toolCalls.isEmpty()) {
                                reply.content.orEmpty().ifBlank { "子代理已结束，但没有返回文字。" }
                            } else {
                                null
                            }
                            if (capabilities.outputSchema == null) {
                                pendingTerminalOutput?.let { terminal ->
                                    persistContinuationCheckpoint(
                                        step = absoluteStep,
                                        terminalOutput = terminal,
                                    )
                                }
                            }
                            reply.content?.takeIf(String::isNotBlank)?.let { content ->
                                historyPolicy.rememberProgress(
                                    progress,
                                    "第 $absoluteStep 步回复：${content.take(1_500)}",
                                )
                            }
                        }
                        is AgentEvent.ToolStarted -> {
                            val absoluteStep = addSubagentSteps(recoveredBaseStep, event.step)
                            eventLog().append("subagent/tool-call", buildJsonObject {
                                put("agent_id", subagentId)
                                put("step", absoluteStep)
                                put("id", event.call.id)
                                put("name", event.call.name)
                                put("arguments", event.call.arguments)
                                put("execution_started", false)
                            })
                            if (runKind == LocalAgentRunKind.AUTOMATION) {
                                // Durable pre-execution model history allows an explicitly
                                // approved blocked tool to resume this SAME model step.
                                // Capture it before any tool side effect or approval decision.
                                eventLog().append("automation/approval-step", buildJsonObject {
                                    runContext?.automationProvenance?.let { put("automation_trigger", it) }
                                    put("agent_id", subagentId)
                                    put("call_id", event.call.id)
                                    put("step", absoluteStep)
                                    put("history", JsonArray(durableModelHistorySnapshot(history.snapshot())))
                                })
                            }
                        }
                        is AgentEvent.ToolFinished -> {
                            val absoluteStep = addSubagentSteps(recoveredBaseStep, event.step)
                            progressTracker.recordToolResult(event.call, event.output, event.isError)
                            val delivery = com.labteto.dshmobile.local.model.deliverLocalToolResult(
                                retain = {
                                    historyPolicy.retainToolResult(
                                        event.call.id,
                                        event.output,
                                        event.retention,
                                        requireStored = event.richContent != null,
                                        preview = event.richContent?.modelPreview(),
                                    )
                                },
                                materialize = { importToolImages(event.richContent) },
                            )
                            currentCoroutineContext().ensureActive()
                            if (runContext != null && runCoordinator?.isCurrentOwner(runContext) == false) return@AgentEventSink
                            val boundedContent = delivery.content
                            val toolImages = delivery.images
                            val deliveryIsError = event.isError || delivery.failed
                            val deliveryErrorCode = if (delivery.failed) "TOOL_RESULT_DELIVERY_FAILED" else event.errorCode
                            val deliveryRetryable = !delivery.failed && event.retryable
                            val modelOutput = AgentToolResult(
                                content = boundedContent,
                                isError = deliveryIsError,
                                errorCode = deliveryErrorCode,
                                retryable = deliveryRetryable,
                                sideEffect = event.sideEffect,
                                recoveryHint = event.recoveryHint,
                            ).modelVisibleContent()
                            historyPolicy.rememberProgress(
                                progress,
                                "第 $absoluteStep 步 · ${event.call.name}：" +
                                    truncateWithoutSplittingSurrogatePair(
                                        durableToolResultContent(event.output, event.retention), 1_500,
                                    ),
                            )
                            eventLog().append("subagent/tool-result", buildJsonObject {
                                backgroundJobId?.let { put("background_job_id", it) }
                                put("agent_id", subagentId)
                                put("step", absoluteStep)
                                put("id", event.call.id)
                                put("name", event.call.name)
                                put(
                                    "content",
                                    truncateWithoutSplittingSurrogatePair(
                                        durableToolResultContent(event.output, event.retention), SUBAGENT_EVENT_CHARS,
                                    ),
                                )
                                put("model_content", durableToolResultContent(modelOutput, event.retention))
                                com.labteto.dshmobile.local.model.retainedToolOutputReference(boundedContent)?.let { put("tool_output_ref", it) }
                                put("tool_images", com.labteto.dshmobile.local.model.toolImageReferences(toolImages))
                                put("is_error", deliveryIsError)
                                deliveryErrorCode?.let { put("error_code", it) }
                                put("retryable", deliveryRetryable)
                                event.executionId?.let { put("execution_id", it) }
                                put("file_versions", JsonObject(event.fileVersions.mapValues { JsonPrimitive(it.value) }))
                                put("side_effect", event.sideEffect.name.lowercase())
                                event.recoveryHint?.let { put("recovery_hint", it) }
                            })
                            history.append(localToolHistoryMessage(event.call.id, modelOutput, event.retention, toolImages))
                        }
                        is AgentEvent.StepFinished -> {
                            if (pendingTerminalOutput == null) {
                                persistContinuationCheckpoint(
                                    step = addSubagentSteps(recoveredBaseStep, event.step),
                                )
                            }
                            // Persist the assistant/tool history before advancing receipt semantics.
                            // Terminal output without a durable checkpoint (schema path) is not proof.
                            val evidence = submittedMessageIdsByStep.remove(event.step).orEmpty()
                            if (backgroundJobId != null && evidence.isNotEmpty() &&
                                (pendingTerminalOutput == null || capabilities.outputSchema == null)
                            ) {
                                eventLog().append(LOCAL_SUBAGENT_INBOX_MODEL_REPLY_EVENT, buildJsonObject {
                                    put("background_job_id", backgroundJobId)
                                    put("agent_id", subagentId)
                                    put("step", addSubagentSteps(recoveredBaseStep, event.step))
                                    put("message_ids", kotlinx.serialization.json.JsonArray(evidence.sorted().map { JsonPrimitive(it) }))
                                })
                            }
                        }
                        is AgentEvent.TurnCompleted -> {
                            if (capabilities.outputSchema == null) {
                                eventLog().append("subagent/end", buildJsonObject {
                                    put("agent_id", subagentId)
                                    put("status", "completed")
                                    put("steps", addSubagentSteps(recoveredBaseStep, event.steps))
                                })
                                persistContinuationCheckpoint(
                                    step = addSubagentSteps(recoveredBaseStep, event.steps),
                                    terminalOutput = event.answer.ifBlank { "子代理已结束，但没有返回文字。" },
                                )
                            }
                        }
                        is AgentEvent.TurnStepLimit -> {
                            eventLog().append("subagent/end", buildJsonObject {
                                put("agent_id", subagentId)
                                put("status", "step_limit")
                                put("steps", addSubagentSteps(recoveredBaseStep, event.steps))
                            })
                        }
                        is AgentEvent.TurnCancelled -> {
                            eventLog().append("subagent/end", buildJsonObject {
                                put("agent_id", subagentId)
                                put("status", "cancelled")
                            })
                        }
                        is AgentEvent.TurnFailed -> {
                            eventLog().append("subagent/end", buildJsonObject {
                                put("agent_id", subagentId)
                                put("status", "failed")
                                put("detail", event.reason.take(2_000))
                            })
                        }
                        else -> Unit
                    }
                    runContext?.let { context ->
                        runCoordinator?.recordEvent(
                            context,
                            event.withStepOffset(recoveredBaseStep),
                        )
                    }
                },
                maxSteps = remainingSteps,
                stepLimitExtender = AgentStepLimitExtender { currentLimit, stepsUsed ->
                    val liveBudget = historyBudget?.invoke(runProfile)
                    val currentTotalLimit = addSubagentSteps(recoveredBaseStep, currentLimit)
                    totalBudgetLimit = maxOf(totalBudgetLimit, currentTotalLimit)
                    if (currentTotalLimit >= MAX_DYNAMIC_STEPS) return@AgentStepLimitExtender null
                    if (!progressTracker.claimExtensionProgress()) {
                        eventLog().append("subagent/budget-stopped", buildJsonObject {
                            put("agent_id", subagentId)
                            put("steps_used", addSubagentSteps(recoveredBaseStep, stepsUsed))
                            put("reason", "no-new-evidence")
                        })
                        return@AgentStepLimitExtender null
                    }
                    val next = nextAdaptiveAgentStepLimit(
                        currentLimit = currentTotalLimit,
                        configuredBase = maxSteps,
                        task = task,
                        contextChars = history.encodedChars,
                        contextBudgetChars = liveBudget?.maxHistoryChars ?: state.value.kernel.contextBudgetChars,
                        pressure = resourceScheduler.snapshot().pressure,
                        kind = runKind,
                    )
                    val boundedNextTotal = next?.coerceAtMost(MAX_DYNAMIC_STEPS)
                    if (boundedNextTotal != null && boundedNextTotal > currentTotalLimit) {
                        totalBudgetLimit = boundedNextTotal
                        persistContinuationCheckpoint(
                            step = addSubagentSteps(recoveredBaseStep, stepsUsed),
                        )
                        eventLog().append("subagent/budget-extended", buildJsonObject {
                            put("agent_id", subagentId)
                            put("steps_used", addSubagentSteps(recoveredBaseStep, stepsUsed))
                            put("previous_limit", currentTotalLimit)
                            put("next_limit", boundedNextTotal)
                            put("context_chars", history.encodedChars)
                            put("resource_pressure", resourceScheduler.snapshot().pressure.name.lowercase())
                        })
                    }
                    boundedNextTotal
                        ?.minus(recoveredBaseStep)
                        ?.takeIf { it > currentLimit }
                },
                idFactory = { runContext?.runId ?: UUID.randomUUID().toString() },
            )

            val executionContext = runContext?.let { runCoordinator?.executionContext(it) }
            val result = executeLocalSubagentTurn(loop, task, executionContext).getOrThrow()
            if (result.stopReason == com.labteto.dshmobile.harness.agent.AgentStopReason.COMPLETED) {
                val answer = result.answer.ifBlank { "子代理已结束，但没有返回文字。" }
                val outputSchema = capabilities.outputSchema
                if (outputSchema == null) {
                    return LocalSubagentResult(
                        status = LocalSubagentStatus.COMPLETED,
                        output = answer,
                    )
                }

                val structured = validateLocalStructuredSubagentOutput(answer, outputSchema)
                val failure = structured.exceptionOrNull() as? LocalStructuredSubagentOutputException
                if (failure != null) {
                    val absoluteSteps = addSubagentSteps(recoveredBaseStep, result.steps)
                    eventLog().append("subagent/end", buildJsonObject {
                        put("agent_id", subagentId)
                        put("status", "failed")
                        put("steps", absoluteSteps)
                        put("code", failure.failure.code)
                        put("detail", failure.failure.detail.take(2_000))
                    })
                    persistContinuationCheckpoint(step = absoluteSteps)
                    return LocalSubagentResult(
                        status = LocalSubagentStatus.FAILED,
                        output =
                            "[subagent][$subagentId][${failure.failure.code}] " +
                                "结构化结果校验失败：${failure.failure.detail}",
                        errorCode = failure.failure.code,
                    )
                }
                val verified = structured.getOrThrow()
                val absoluteSteps = addSubagentSteps(recoveredBaseStep, result.steps)
                eventLog().append("subagent/structured-result", buildJsonObject {
                    put("agent_id", subagentId)
                    put("step", absoluteSteps)
                    put("schema_digest", verified.schemaDigest)
                    put("result_digest", verified.resultDigest)
                })
                eventLog().append("subagent/end", buildJsonObject {
                    put("agent_id", subagentId)
                    put("status", "completed")
                    put("steps", absoluteSteps)
                    put("structured", true)
                })
                persistContinuationCheckpoint(
                    step = absoluteSteps,
                    terminalOutput = verified.canonicalJson,
                )
                return LocalSubagentResult(
                    status = LocalSubagentStatus.COMPLETED,
                    output = verified.canonicalJson,
                    structuredOutput = verified.value,
                )
            }

            if (result.stopReason != AgentStopReason.STEP_LIMIT) {
                persistContinuationCheckpoint(step = addSubagentSteps(recoveredBaseStep, result.steps))
                return LocalSubagentResult(LocalSubagentStatus.FAILED,
                    result.answer, result.stopReason.name)
            }
            val partial = progress.joinToString("\n")
            val output = buildString {
                append(
                    "[subagent][$subagentId][STEP_LIMIT] 动态执行预算已无法继续扩展，任务在第 " +
                        "${addSubagentSteps(recoveredBaseStep, result.steps)} 步暂停。",
                )
                if (partial.isNotBlank()) {
                    append("\n已完成的最近进度：\n")
                    append(partial)
                }
                append("\n已有进度已保留；正常情况下预算会自动续算直到任务完成。")
            }
            return LocalSubagentResult(LocalSubagentStatus.STEP_LIMIT, output, "STEP_LIMIT")
        } catch (cancelled: CancellationException) {
            if (!currentCoroutineContext().isActive) {
                primaryFailure = cancelled
                throw cancelled
            }
            val partial = progress.joinToString("\n")
            val output = buildString {
                append("[subagent][$subagentId][TASK_CANCELLED] 子代理自身被取消；同批其他子代理不会被级联取消。")
                cancelled.message?.takeIf(String::isNotBlank)?.let { append("\n原因：$it") }
                if (partial.isNotBlank()) append("\n已完成的最近进度：\n$partial")
            }
            return LocalSubagentResult(LocalSubagentStatus.CANCELLED, output, "TASK_CANCELLED")
        } catch (superseded: LocalWorkflowSuperseded) {
            primaryFailure = superseded
            throw superseded // The Jobs owner retains a recoverable slice after checking tool settlement.
        } catch (error: JobContinuationPersistenceException) {
            // The outer persistent Job owner is the authority for this failure. Converting it into
            // a normal subagent failure would permanently mark a safely resumable activation as failed.
            primaryFailure = error
            throw error
        } catch (error: LocalModelException) {
            if (error.code == "WORK_BUDGET_EXHAUSTED" &&
                backgroundJobId != null && capabilities.continuable
            ) {
                // This request was rejected by the local admission budget before provider
                // execution. Resume only from a committed, already-settled step.
                val safeStep = (modelStep - 1).coerceAtLeast(recoveredBaseStep)
                persistContinuationCheckpoint(step = safeStep)
                eventLog().append("subagent/slice-suspended", buildJsonObject {
                    put("agent_id", subagentId)
                    put("background_job_id", backgroundJobId)
                    put("step", safeStep)
                    put("reason", error.code)
                })
                val pause = JobExecutionSliceBoundaryException(error)
                primaryFailure = pause
                throw pause
            }
            AppLog.warn(
                "LocalSubagentRunner",
                "子智能体模型失败 agent=$subagentId model=$routeModel code=${error.code} detail=${error.message.orEmpty().take(800)}",
            )
            val partial = progress.joinToString("\n")
            val output = buildString {
                append("[subagent][$subagentId][${error.code}] 模型阶段失败：${error.message}")
                if (partial.isNotBlank()) append("\n已完成的最近进度：\n$partial")
                append("\n建议：模型超时可重试；网页/工具超时请查看对应工具错误码。")
            }
            return LocalSubagentResult(LocalSubagentStatus.FAILED, output, error.code, error.retryable)
        } catch (error: Exception) {
            val partial = progress.joinToString("\n")
            val output = buildString {
                append("[subagent][$subagentId][SUBAGENT_ERROR] ${error.message ?: error::class.java.simpleName}")
                if (partial.isNotBlank()) append("\n已完成的最近进度：\n$partial")
            }
            return LocalSubagentResult(LocalSubagentStatus.FAILED, output, "SUBAGENT_ERROR")
        } finally {
            runSubagentTurnBoundaryCleanup(primaryFailure) {
                compactionPolicy.atTurnBoundary(
                    historyPolicy,
                    history,
                    subagentId,
                    runHistoryBudget,
                    runCachePolicy,
                )
            }
        }
    }

    private fun AgentEvent.withStepOffset(offset: Int): AgentEvent {
        if (offset == 0) return this
        return when (this) {
            is AgentEvent.StepStarted -> copy(step = offset + step)
            is AgentEvent.AssistantObserved -> copy(step = offset + step)
            is AgentEvent.ToolStarted -> copy(step = offset + step)
            is AgentEvent.ToolFinished -> copy(step = offset + step)
            is AgentEvent.StepFinished -> copy(step = offset + step)
            is AgentEvent.TurnCompleted -> copy(steps = offset + steps)
            is AgentEvent.TurnStepLimit -> copy(steps = offset + steps)
            is AgentEvent.TurnStarted,
            is AgentEvent.TurnFailed,
            is AgentEvent.TurnCancelled -> this
        }
    }

    private fun AgentToolCall.toLocalToolCall() = LocalToolCall(id, name, arguments, rawArguments)
    private companion object {
        // Configuration's 512 steps are a starting budget, not a ceiling for productive work.
        // Novel, durable progress gates each extension; device pressure and user cancellation remain effective.
        const val MAX_DYNAMIC_STEPS = Int.MAX_VALUE
        const val SUBAGENT_EVENT_CHARS = 65_536
        val SUBAGENT_VIRTUAL_SCREEN_TOOLS = setOf(
            "android_vscreen_status",
            "android_vscreen_launch",
            "android_vscreen_tap",
            "android_vscreen_swipe",
            "android_vscreen_screenshot",
            "vision_analyze_vscreen",
        )
    }
}
