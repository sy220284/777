package com.labteto.dshmobile.local

import com.labteto.dshmobile.local.session.isArchivedRecord

import com.labteto.dshmobile.local.persistence.LocalHarnessPreferences
import android.content.Context
import com.labteto.dshmobile.local.runtime.LocalAgentRunHandle
import com.labteto.dshmobile.local.runtime.MAX_PENDING_INPUTS
import com.labteto.dshmobile.harness.session.FutureSessionVersionException
import com.labteto.dshmobile.harness.session.ModelHistoryCheckpointCodec
import com.labteto.dshmobile.harness.session.SessionRepairResult
import com.labteto.dshmobile.local.session.LOCAL_AGENT_INBOX_EVENT_TYPE
import com.labteto.dshmobile.local.agent.LocalAgentRuntimeSettings
import com.labteto.dshmobile.local.agent.decodeLocalAgentInboxPending
import com.labteto.dshmobile.local.context.ContextComposer
import com.labteto.dshmobile.local.interaction.LocalApprovalPreferences
import com.labteto.dshmobile.local.model.DeepSeekUsageTracker
import com.labteto.dshmobile.local.model.LocalImageInputMode
import com.labteto.dshmobile.local.model.LocalModelConfigContract
import com.labteto.dshmobile.local.model.LocalModelExecutionSettings
import com.labteto.dshmobile.local.model.LocalModelGateway
import com.labteto.dshmobile.local.model.LocalModelMutationGate
import com.labteto.dshmobile.local.model.LocalModelSelectionState
import com.labteto.dshmobile.local.model.LocalModelState
import com.labteto.dshmobile.local.model.forPersistedSessionModel
import com.labteto.dshmobile.local.model.selectedLocalModelProfileId
import com.labteto.dshmobile.local.model.durableModelHistorySnapshot
import com.labteto.dshmobile.local.model.migrateOfficialClaudeModel
import com.labteto.dshmobile.local.model.workSystemPrompt
import com.labteto.dshmobile.local.runtime.LOCAL_PROJECT_ID
import com.labteto.dshmobile.local.work.LOCAL_WORK_CONTROL_EVENT_TYPES
import com.labteto.dshmobile.local.work.LocalForegroundRecoveryCoordinator
import com.labteto.dshmobile.local.work.projectWorkSessionControls
import com.labteto.dshmobile.local.work.LocalWorkTimelineMemoryRecovery
import com.labteto.dshmobile.local.runtime.LocalKernelState
import com.labteto.dshmobile.local.runtime.LocalRuntimeStateStore
import com.labteto.dshmobile.local.runtime.LocalSessionRuntimeRegistry
import com.labteto.dshmobile.local.runtime.LocalSessionStorageRuntime
import com.labteto.dshmobile.local.runtime.PROJECTION_BASELINE_EVENT
import com.labteto.dshmobile.local.runtime.toLocalHarnessResourceState
import com.labteto.dshmobile.local.session.LocalConversationMode
import com.labteto.dshmobile.local.session.LocalHarnessSession
import com.labteto.dshmobile.local.session.LocalSessionEventLog
import com.labteto.dshmobile.local.session.LocalSessionSummary
import com.labteto.dshmobile.local.session.requireSessionSnapshotCursorsWithinLog
import com.labteto.dshmobile.local.session.LocalPendingSessionRegistry
import com.labteto.dshmobile.local.session.projectionReplayCursor
import com.labteto.dshmobile.local.work.LocalWorkRecoveryContextPolicy
import com.labteto.dshmobile.local.work.LocalWorkRunBinding
import com.labteto.dshmobile.local.work.LocalWorkRunRegistry
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** Cross-Feature foreground Session restore/composition owner. */
@Singleton
internal class LocalForegroundSessionLoader @Inject constructor(
    @ApplicationContext context: Context,
    private val runtimeStateStore: LocalRuntimeStateStore,
    private val sessionStorage: LocalSessionStorageRuntime,
    private val workRuns: LocalWorkRunRegistry,
    private val modelGateway: LocalModelGateway,
    private val modelConfiguration: LocalModelConfigurationCoordinator,
    private val usageTracker: DeepSeekUsageTracker,
    private val contextComposer: ContextComposer,
    private val workTimelineMemoryRecovery: LocalWorkTimelineMemoryRecovery,
    private val approvalPreferences: LocalApprovalPreferences,
    private val pendingSessions: LocalPendingSessionRegistry,
) {
    private val preferences = LocalHarnessPreferences.from(context)
    private val workspace get() = sessionStorage.files.workspace
    private val coordinator get() = sessionStorage.coordinator
    private val agentRunCoordinator get() = sessionStorage.agentRunCoordinator
    private val modelHistory get() = runtimeStateStore.foregroundRunHandle.modelHistory
    private val eventLog get() = sessionStorage.eventLogs.get(runtimeStateStore.currentSessionId)
    private val codec = ModelHistoryCheckpointCodec()
    private val recovery by lazy {
        LocalForegroundRecoveryCoordinator(agentRunCoordinator, modelGateway::hasCredential)
    }

    internal suspend fun loadStartup(sessionId: String, deferReady: Boolean = false) {
        val storedModel = preferences.getString(LocalModelConfigContract.KEY_MODEL, LocalModelConfigContract.DEFAULT_MODEL)
            ?: LocalModelConfigContract.DEFAULT_MODEL
        val baseUrl = preferences.getString(LocalModelConfigContract.KEY_BASE_URL, LocalModelConfigContract.DEFAULT_BASE_URL)
            ?: LocalModelConfigContract.DEFAULT_BASE_URL
        val model = migrateOfficialClaudeModel(modelConfiguration.normalizeModel(storedModel, baseUrl), baseUrl)
        if (model != storedModel) {
            preferences.edit().putString(LocalModelConfigContract.KEY_MODEL, model).apply()
        }
        modelConfiguration.prepareStartup(model, baseUrl)
        loadSession(sessionId, model, baseUrl, deferReady)
    }

    internal suspend fun loadSession(
        sessionId: String,
        model: String = preferences.getString(LocalModelConfigContract.KEY_MODEL, LocalModelConfigContract.DEFAULT_MODEL)
            ?: LocalModelConfigContract.DEFAULT_MODEL,
        baseUrl: String = preferences.getString(LocalModelConfigContract.KEY_BASE_URL, LocalModelConfigContract.DEFAULT_BASE_URL)
            ?: LocalModelConfigContract.DEFAULT_BASE_URL,
        deferReady: Boolean = false,
        canPublish: () -> Boolean = { true },
    ): Boolean {
        workRuns.live(sessionId)?.let { liveBinding ->
            return syncVisibleWorkRun(sessionId, liveBinding, canPublish)
        }

        // Failure must propagate before rebind, prefs, recovery scheduling or projection publication.
        val loaded = coordinator.readWithLegacyApproval(sessionId)
        val stored = loaded?.session ?: LocalHarnessSession(
            id = sessionId, usageMode = requireNotNull(pendingSessions.modeFor(sessionId)) { "会话已不存在" },
        )
        require(stored.id == sessionId) { "会话快照身份不一致，已停止恢复" }
        require(!stored.isArchivedRecord()) { "这段历史只能查看，无法启动会话" }
        val log = sessionStorage.eventLogs.get(sessionId)
        // Preflight both cursors before timeline repairs or legacy baseline appends.
        // A mismatch blocks automatic replay and leaves the persisted snapshot intact.
        requireSessionSnapshotCursorsWithinLog(stored, log.latestSequence())
        val repaired = log.repairInterruptedTail()
        val legacyProjectionBaseline = if (stored.controlProjectedThroughSequence == null && loaded != null) {
            log.latest(PROJECTION_BASELINE_EVENT)?.sequence ?: log.append(
                PROJECTION_BASELINE_EVENT,
                buildJsonObject { put("source", "legacy-session-snapshot") },
            ).sequence
        } else {
            null
        }
        val projectionCursor = projectionReplayCursor(
            snapshot = stored,
            persistedSnapshotExists = loaded != null,
            legacyBaselineSequence = legacyProjectionBaseline,
        )
        val durableLatest = log.latestSequence()
        check(projectionCursor <= durableLatest) {
            "会话控制游标 $projectionCursor 超过事件日志末尾 $durableLatest；原历史已保留，停止自动恢复"
        }
        // Read only the control types owned by the live conversation engine.
        val controlTail = log.eventsOfTypesAfter(
            projectionCursor, LOCAL_WORK_CONTROL_EVENT_TYPES,
        )
        val projectedWorkControls = projectWorkSessionControls(stored, controlTail)
        val restoredTranscript = coordinator.restoreTranscript(
            stored = stored,
            persistedSnapshotExists = loaded != null,
        )
        val restoredHistory = restoreLocalModelHistory(
            events = loadModelHistoryReplayEvents(log, codec, stored.legacyModelHistory),
            legacyFallback = stored.legacyModelHistory,
            codec = codec,
        )
        val staged = LocalAgentRunHandle(
            initialSessionId = sessionId,
            initialHistory = restoredHistory.messages,
            initialTranscriptProjectionCursor = restoredTranscript.projectedThroughSequence,
            maxPendingInputs = MAX_PENDING_INPUTS,
        )
        buildRecoveredToolResultMessages(staged.modelHistory.snapshot(), repaired)
            .forEach(staged.modelHistory::append)
        val inboxEvent = log.latest(LOCAL_AGENT_INBOX_EVENT_TYPE)
        val runCheckpoint = log.latest(com.labteto.dshmobile.local.runtime.LOCAL_AGENT_RUN_CHECKPOINT_EVENT)
        val cancelledAfterInbox = runCheckpoint?.data?.get("status")?.jsonPrimitive?.contentOrNull == "cancelled" &&
            (runCheckpoint.sequence > (inboxEvent?.sequence ?: -1L))
        val restoredInbox = if (cancelledAfterInbox) emptyList() else inboxEvent
            ?.let { decodeLocalAgentInboxPending(it.data) }.orEmpty()
        staged.pendingInputs.restore(restoredInbox)

        val modelProfiles = modelConfiguration.readProfiles()
        val agentSettings = LocalAgentRuntimeSettings.read(preferences)
        val modelExecutionSettings = LocalModelExecutionSettings.read(preferences, modelProfiles)
        val recoveryDecision = agentRunCoordinator.recoveryDecision(
            sessionId = sessionId,
            repair = repaired,
            contextPolicy = LocalWorkRecoveryContextPolicy,
        )
        val recoveryState = recovery.restore(
            sessionId,
            recoveryDecision,
            modelProfiles,
            staged.pendingInputs,
            log,
        )
        staged.recoveryBlockedReason =
            recoveryState.error.takeUnless { recoveryState.autoResumeAllowed }
        val profile = contextComposer.userProfile()
        val restoredLineageId = stored.lineageId.ifBlank { stored.id.ifBlank { sessionId } }
        val restoredProjectId = stored.projectId ?: when (stored.conversationMode) {
            LocalConversationMode.INDEPENDENT -> null
            LocalConversationMode.PROJECT,
            LocalConversationMode.CONTINUATION -> LOCAL_PROJECT_ID
        }
        // A conversation's explicit selection wins over the application default and over
        // the route used by an earlier completed turn. A live Work run is handled above.
        val chosenSessionProfile = log.selectedLocalModelProfileId()?.let { id ->
            modelProfiles.firstOrNull { it.id == id }
        }
        val activeModelProfile = chosenSessionProfile ?: recoveryState.profile
            ?: modelConfiguration.activeProfile(model, baseUrl, modelProfiles)
        val modelConfigured = activeModelProfile != null && modelGateway.hasCredential(activeModelProfile)
        val restoredModel = activeModelProfile?.model ?: model
        val restoredBaseUrl = activeModelProfile?.baseUrl ?: baseUrl
        val resources = runtimeStateStore.resourceSnapshot()
        val restoredState = LocalHarnessState(
            loading = deferReady,
            modelState = LocalModelState(
                configured = modelConfigured,
                model = restoredModel,
                baseUrl = restoredBaseUrl,
                modelSelection = LocalModelSelectionState.restored(
                    modelProfiles,
                    activeModelProfile?.id,
                    modelExecutionSettings.workerProfileId,
                ),
                modelAttempts = modelExecutionSettings.modelAttempts,
                imageInputMode = runCatching {
                    LocalImageInputMode.valueOf(
                        preferences.getString(
                            LocalModelConfigContract.KEY_IMAGE_INPUT_MODE,
                            LocalImageInputMode.AUTO.name,
                        ) ?: LocalImageInputMode.AUTO.name,
                    )
                }.getOrDefault(LocalImageInputMode.AUTO),
            ),
            mainMaxSteps = agentSettings.mainMaxSteps,
            subagentMaxSteps = agentSettings.subagentMaxSteps,
            workspacePath = workspace.path,
            sessionId = sessionId,
            usageMode = stored.usageMode,
            conversationMode = stored.conversationMode,
            parentSessionId = stored.parentSessionId,
            lineageId = restoredLineageId,
            projectId = restoredProjectId,
            handoffSummary = stored.handoffSummary,
            userRules = profile.customRules,
            autoRecall = profile.autoRecall,
            autoMemory = profile.autoMemory,
            usage = usageTracker.state.value,
            sessions = summaries(),
            messages = restoredTranscript.messages,
            transcriptIndex = restoredTranscript.index,
            work = com.labteto.dshmobile.local.work.LocalWorkSessionLifecyclePlanner.restoreState(
                projectedWorkControls, stored.usageMode, stored.id, runtimeStateStore.jobManager.snapshotInfos(),
            ),
            safeAutoApprovalEnabled = approvalPreferences.isSafeAutoApprovalEnabled(
                loaded?.legacySafeAutoApproval == true,
            ),
            kernel = LocalKernelState(
                queuedInputCount = staged.pendingInputs.size(),
                resources = resources.toLocalHarnessResourceState(stored.usageMode),
                contextChars = staged.modelHistory.encodedChars,
                contextBudgetChars = runtimeStateStore.historyBudgetFor(
                    runtimeStateStore.state.value,
                    resources,
                ).maxHistoryChars,
            ),
            error = recoveryState.error,
        )
        // A session may be restoring while a model configuration transaction commits.
        // The catalog collected earlier in this long-running load can be stale; reconcile
        // against the durable model owner under the same mutation gate at publication time.
        val published = LocalModelMutationGate.run {
            val latestProfiles = modelConfiguration.readProfiles()
            val sessionChoice = log.selectedLocalModelProfileId()?.let { id ->
                latestProfiles.firstOrNull { it.id == id }
            }
            val recoveredChoice = recoveryState.profile?.let { recovered ->
                latestProfiles.firstOrNull { it.id == recovered.id }
            }
            val selected = sessionChoice ?: recoveredChoice
                ?: modelConfiguration.activeProfile(model, baseUrl, latestProfiles)
            val configuredNow = selected != null && modelGateway.hasCredential(selected)
            // Resolve the newest request after disk and model IO, before any visible mutation.
            if (!canPublish()) return@run false
            if (configuredNow) modelGateway.activate(selected!!) else modelGateway.clearActive()
            val refreshed = restoredState.modelState.copy(
                configured = configuredNow,
                model = selected?.model ?: model,
                baseUrl = selected?.baseUrl ?: baseUrl,
                modelSelection = LocalModelSelectionState.restored(
                    latestProfiles, selected?.id, modelExecutionSettings.workerProfileId,
                ),
            )
            publishSession(restoredState.copy(modelState = refreshed), staged)
            true
        }
        if (!published) return false

        LocalSessionRuntimeRegistry.submitWhenIdle(sessionId) {
            workTimelineMemoryRecovery.recover(log)
            if (runtimeStateStore.currentSessionId != sessionId) return@submitWhenIdle
            var wroteHistoryCheckpoint = false
            if (modelHistory.firstOrNull()?.get("role")?.jsonPrimitive?.contentOrNull == "system") {
                modelHistory.replaceSystem(
                    buildJsonObject { put("role", "system"); put("content", systemPrompt()) },
                )
                updateContextMetrics()
                checkpointModelHistory("load/system-refresh")
                wroteHistoryCheckpoint = true
            } else if (repaired.repaired || restoredHistory.checkpointRecommended) {
                checkpointModelHistory(
                    if (restoredHistory.usedLegacyFallback) "load/legacy-history-migration"
                    else "load/event-replay",
                )
                wroteHistoryCheckpoint = true
            }
            if (restoredHistory.usedLegacyFallback && !wroteHistoryCheckpoint) {
                checkpointModelHistory("load/legacy-history-migration")
            }
            if (restoredHistory.usedLegacyFallback || restoredTranscript.needsPersist) {
                persistCurrent()
            }
        }
        return true
    }

    private fun syncVisibleWorkRun(
        sessionId: String,
        binding: LocalWorkRunBinding,
        canPublish: () -> Boolean,
    ): Boolean {
        val liveState = binding.aggregateSnapshot()
        require(liveState.sessionId == sessionId && liveState.usageMode == LocalUsageMode.WORK)
        // The running request keeps its frozen route; the picker displays the choice
        // reserved for the next turn, including after navigation away and back.
        val visibleModel = liveState.modelState.forPersistedSessionModel(
            sessionStorage.eventLogs.get(sessionId).selectedLocalModelProfileId(),
        )
        val resources = runtimeStateStore.resourceSnapshot()
        val visibleState = liveState.copy(
            modelState = visibleModel,
            loading = runtimeStateStore.state.value.loading,
            usage = usageTracker.state.value,
            sessions = summaries(),
            kernel = liveState.kernel.copy(
                resources = resources.toLocalHarnessResourceState(liveState.usageMode),
                contextBudgetChars = runtimeStateStore.historyBudgetFor(liveState, resources).maxHistoryChars,
            ),
        )
        // A live Work binding owns its own queue and must never donate it to the foreground.
        val staged = LocalAgentRunHandle(
            initialSessionId = sessionId,
            initialHistory = binding.runHandle.modelHistory.snapshot(),
            initialTranscriptProjectionCursor = binding.runHandle.transcriptProjectionCursor,
            maxPendingInputs = MAX_PENDING_INPUTS,
        )
        if (!canPublish()) return false
        visibleModel.modelSelection.activeProfile
            ?.takeIf { visibleModel.configured }
            ?.let(modelGateway::activate)
        publishSession(visibleState, staged)
        return true
    }

    private fun publishSession(state: LocalHarnessState, staged: LocalAgentRunHandle) {
        runtimeStateStore.publishRestoredSession(state, staged)
        preferences.edit().putString(LocalSessionLifecycleCoordinator.SESSION_ID_PREFERENCE, state.sessionId).apply()
    }

    internal fun persistCurrent(): Boolean =
        sessionStorage.enqueueCurrentSnapshot(runtimeStateStore.currentSessionId)

    internal fun summaries(): List<LocalSessionSummary> = try {
        coordinator.summaries()
    } catch (future: FutureSessionVersionException) {
        runtimeStateStore.projection.update { it.copy(error = future.message) }
        emptyList()
    }

    private fun checkpointModelHistory(reason: String) {
        eventLog.append(
            ModelHistoryCheckpointCodec.EVENT_TYPE,
            codec.encode(
                messages = durableModelHistorySnapshot(modelHistory.snapshot()),
                reason = reason,
                asOfSequence = eventLog.latestSequence(),
            ),
        )
        runtimeStateStore.foregroundRunHandle.turnsSinceModelHistoryCheckpoint = 0
    }

    private fun systemPrompt(): String {
        val snapshot = runtimeStateStore.state.value
        return workSystemPrompt(workspace.path, snapshot.work.planMode)
    }

    private fun updateContextMetrics() {
        val snapshot = runtimeStateStore.state.value
        val resources = runtimeStateStore.resourceSnapshot()
        runtimeStateStore.projection.update {
            it.copy(
                kernel = it.kernel.copy(
                    contextChars = modelHistory.encodedChars,
                    contextBudgetChars = runtimeStateStore.historyBudgetFor(snapshot, resources).maxHistoryChars,
                ),
            )
        }
    }
}

internal fun loadModelHistoryReplayEvents(
    eventLog: LocalSessionEventLog,
    codec: ModelHistoryCheckpointCodec,
    legacyFallback: List<JsonObject>,
): List<LocalSessionEventLog.Event> {
    var beforeSequence = Long.MAX_VALUE
    while (true) {
        val checkpoint = eventLog.latest(
            ModelHistoryCheckpointCodec.EVENT_TYPE,
            beforeSequenceExclusive = beforeSequence,
        ) ?: break
        val decoded = codec.decodeCheckpoint(checkpoint.data)
        val asOfSequence = decoded?.asOfSequence
        // A checkpoint cannot cover a future event; retain the next older valid
        // one instead of potentially replaying tool effects from bad metadata.
        if (decoded != null &&
            (asOfSequence == null || asOfSequence < checkpoint.sequence)
        ) {
            // Some checkpoints deliberately snapshot history at a watermark older
            // than their own durable sequence. Include every subsequent semantic
            // event to avoid losing a queued input committed in between.
            val watermark = decoded.asOfSequence ?: (checkpoint.sequence - 1L)
            return eventLog.eventsOfTypesAfter(watermark, LOCAL_MODEL_HISTORY_REPLAY_TYPES)
        }
        beforeSequence = checkpoint.sequence
    }
    return if (legacyFallback.isNotEmpty()) emptyList()
        else eventLog.eventsOfTypesAfter(-1L, LOCAL_MODEL_HISTORY_REPLAY_TYPES)
}

private fun buildRecoveredToolResultMessages(
    modelHistory: List<JsonObject>,
    recovery: SessionRepairResult,
): List<JsonObject> {
    if (recovery.toolResults.isEmpty()) return emptyList()
    val seenCallIds = modelHistory.asSequence()
        .filter { message -> message["role"]?.jsonPrimitive?.contentOrNull == "tool" }
        .mapNotNull { message -> message["tool_call_id"]?.jsonPrimitive?.contentOrNull }
        .toMutableSet()
    return buildList {
        recovery.toolResults.forEach { recovered ->
            if (seenCallIds.add(recovered.callId)) {
                add(buildJsonObject {
                    put("role", "tool")
                    put("tool_call_id", recovered.callId)
                    put("content", recovered.modelContent)
                })
            }
        }
    }
}
