package com.labteto.dshmobile.local.work

import com.labteto.dshmobile.local.session.LocalConversationMode
import com.labteto.dshmobile.local.LocalHarnessState
import com.labteto.dshmobile.observability.AppLog
import com.labteto.dshmobile.local.LocalForegroundTurnWakeCoordinator
import com.labteto.dshmobile.local.agent.LocalSubagentResult
import com.labteto.dshmobile.local.agent.LocalSubagentCapabilities
import com.labteto.dshmobile.local.agent.LocalSubagentHistoryMode
import com.labteto.dshmobile.local.agent.LocalSubagentLaunchSpec
import com.labteto.dshmobile.local.model.LocalModelRunContext
import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.model.resolveRecoveryModelProfile
import com.labteto.dshmobile.local.runtime.LocalAgentRunRouteIdentity
import com.labteto.dshmobile.local.runtime.LocalAutomationTrigger
import kotlinx.coroutines.currentCoroutineContext
import com.labteto.dshmobile.local.runtime.LOCAL_AUTOMATION_RUN_CHECKPOINT_EVENT
import com.labteto.dshmobile.local.model.truncateWithoutSplittingSurrogatePair
import com.labteto.dshmobile.local.runtime.LOCAL_TRANSCRIPT_RUNTIME_WINDOW_MESSAGES
import com.labteto.dshmobile.local.runtime.LocalRuntimeStateStore
import com.labteto.dshmobile.local.runtime.LocalSessionStorageRuntime
import com.labteto.dshmobile.local.runtime.LocalHarnessBlockedException
import com.labteto.dshmobile.local.runtime.LocalSessionRuntimeKind
import com.labteto.dshmobile.local.runtime.MAX_EVENT_CHARS
import com.labteto.dshmobile.local.session.LocalHarnessMessage
import com.labteto.dshmobile.local.session.LocalHarnessSession
import com.labteto.dshmobile.local.session.isArchivedRecord
import com.labteto.dshmobile.local.session.LocalSessionEventLog
import com.labteto.dshmobile.local.runtime.LocalSessionRuntimeLease
import com.labteto.dshmobile.local.runtime.LocalSessionRuntimeRegistry
import com.labteto.dshmobile.local.session.LocalSessionTranscriptPager
import com.labteto.dshmobile.local.session.appendLocalTranscriptRuntimeIndex
import com.labteto.dshmobile.local.session.encodeTranscriptMessages
import com.labteto.dshmobile.local.session.localTranscriptIndexForSession
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Owns durable Work-automation execution and transcript persistence.
 *
 * Automation stays detached from the visible UI session. Work owns runner construction,
 * recovery semantics, non-interactive approval and durable transcript delivery.
 */
@javax.inject.Singleton
internal class LocalWorkAutomationExecutionCoordinator @javax.inject.Inject constructor(
    private val runtimeStateStore: LocalRuntimeStateStore,
    private val sessionStorage: LocalSessionStorageRuntime,
    private val work: LocalWorkComposition,
    private val wake: LocalForegroundTurnWakeCoordinator,
    private val approvalLedger: WorkAutomationApprovalResumeLedger,
) : LocalWorkAutomationExecutionPort {
    private val sessionCoordinator get() = sessionStorage.coordinator
    override fun projectForReceipt(sessionId: String): String? = work.projectForReceipt(sessionId)

    override suspend fun prepareSession(
        text: String,
        preferredSessionId: String?,
        recoverInterrupted: Boolean,
    ): String {
        val prompt = text.trim()
        require(prompt.isNotEmpty()) { "后台任务提示词不能为空" }
        awaitReady()
        return resolveSession(preferredSessionId, prompt, recoverInterrupted).id
    }

    override suspend fun run(
        text: String,
        preferredSessionId: String?,
        timeoutMillis: Long,
        recoverInterrupted: Boolean,
    ): LocalWorkAutomationResult {
        val prompt = text.trim()
        require(prompt.isNotEmpty()) { "后台任务提示词不能为空" }
        awaitReady()

        val sessionId = resolveSession(preferredSessionId, prompt, recoverInterrupted).id
        val budget = LocalWorkAutomationTimeoutBudget(timeoutMillis, 15 * 60_000L)
        val sessionLease = budget.acquireSession(sessionId, LocalSessionRuntimeKind.AUTOMATION_WORK)
        return try {
        LocalSessionRuntimeRegistry.withOwner(
            sessionId, LocalSessionRuntimeKind.AUTOMATION_WORK, sessionLease,
        ) {
        // Re-read after ownership so deletion cannot be undone by a stale preflight snapshot.
        val session = requireWorkAutomationSession(sessionStorage.coordinator.read(sessionId))
        val boundState = boundState(session)
        val boundEventLog = sessionStorage.eventLogs.get(sessionId)
        val trigger = currentCoroutineContext()[LocalAutomationTrigger]
        val approval = trigger?.takeIf { recoverInterrupted && it.approvalBlockSequence != null }
        val checkpoint = approval?.let { boundEventLog.latest(LOCAL_AUTOMATION_RUN_CHECKPOINT_EVENT) }
        val matches = approval != null && checkpoint?.data?.get("automation_trigger") == approval.provenance
        val completed = matches &&
            checkpoint.data["status"]?.jsonPrimitive?.contentOrNull == "completed" &&
            approvalLedger.completedAfterApproval(sessionId, approval, checkpoint.sequence)
        if (matches && !completed) {
            approvalLedger.finalizedFailure(sessionId, approval)?.let { return@withOwner it }
        }
        val pendingApproval = if (matches && !completed) approvalLedger.authorized(sessionId, approval) else null
        val recovery = try {
            if (approval != null && pendingApproval == null && !completed) {
                throw LocalHarnessBlockedException("原审批或执行记录已变更，已停止续跑。", sessionId)
            }
            if (pendingApproval != null) {
                LocalWorkAutomationRecoveryPlan(prompt, profile = approvedModelProfile(boundEventLog))
            } else if (recoverInterrupted) {
                prepareWorkAutomationRecovery(
                    prompt = prompt,
                    sessionId = sessionId,
                    eventLog = boundEventLog,
                    profiles = runtimeStateStore.state.value.modelProfiles,
                    agentRunCoordinator = sessionStorage.agentRunCoordinator,
                    contextPolicy = LocalWorkRecoveryContextPolicy,
                    trigger = trigger,
                )
            } else {
                LocalWorkAutomationRecoveryPlan(prompt)
            }
        } catch (blocked: LocalHarnessBlockedException) {
            val detail = blocked.message ?: "后台任务需要人工处理"
            return@withOwner LocalWorkAutomationResult(
                sessionId = sessionId,
                output = detail,
                status = LocalWorkAutomationStatus.BLOCKED,
                detail = detail,
            )
        }
        recovery.completedOutput?.let { output ->
            ensureRecoveredTranscript(
                session = session,
                output = output,
                trigger = trigger,
                eventLog = boundEventLog,
            )
            return@withOwner LocalWorkAutomationResult(sessionId = sessionId, output = output)
        }
        val executionTask = recovery.executionTask
        val recoveredProfile = recovery.profile

        val userMessage = LocalHarnessMessage(
            id = UUID.randomUUID().toString(),
            role = "user",
            content = prompt,
            createdAt = System.currentTimeMillis(),
        )
        if ((!recoverInterrupted || !hasMatchingUser(boundEventLog, prompt, trigger)) && pendingApproval == null) {
            boundEventLog.append("user/message", buildJsonObject {
                trigger?.let { put("automation_trigger", it.provenance) }
                put("content", prompt)
                put("automation", true)
                put("transcript", encodeTranscriptMessages(listOf(userMessage)))
            })
        }

        val blockedReason = java.util.concurrent.atomic.AtomicReference<String?>()
        val runner = work.automationRunner(
            sessionId = sessionId,
            boundState = boundState,
            onApprovalBlocked = { reason ->
                blockedReason.compareAndSet(null, reason)
            },
        )

        try {
            val result = withTimeout(budget.remainingMillis()) {
                val execute: suspend () -> LocalSubagentResult = {
                    val continuation = pendingApproval?.let { granted ->
                        approvalLedger.execute(granted) { call ->
                            work.executeApprovedAutomationTool(sessionId, call, granted)
                        }
                    }
                    runner.runResult(
                        LocalSubagentLaunchSpec(
                            task = executionTask,
                            modelOverride = null,
                            maxSteps = boundState.subagentMaxSteps,
                            capabilities = LocalSubagentCapabilities(
                                allowMutation = true,
                                continuable = false,
                                virtualScreen = false,
                                historyMode = LocalSubagentHistoryMode.ISOLATED,
                            ),
                        ),
                        recoveredHistory = continuation?.history,
                        recoveredStep = continuation?.step ?: 0,
                        executionFence = { blockedReason.get()?.let { throw CancellationException(it) } },
                    )
                }
                recoveredProfile?.let { profile ->
                    withContext(LocalModelRunContext(profile)) { execute() }
                } ?: execute()
            }

            blockedReason.get()?.let { reason ->
                persistTranscript(
                    session = session,
                    messages = if (pendingApproval != null) emptyList() else listOf(userMessage),
                    finalRole = "system",
                    finalContent = reason,
                    trigger = trigger,
                    eventLog = boundEventLog,
                )
                return@withOwner LocalWorkAutomationResult(
                    sessionId = sessionId,
                    output = reason,
                    status = LocalWorkAutomationStatus.BLOCKED,
                    detail = reason,
                    approvalBlockSequence = trigger?.let { approvalLedger.blockedSequence(sessionId, it) },
                )
            }

            val status = when (result.status) {
                com.labteto.dshmobile.local.agent.LocalSubagentStatus.COMPLETED ->
                    LocalWorkAutomationStatus.DELIVERED
                com.labteto.dshmobile.local.agent.LocalSubagentStatus.CANCELLED ->
                    LocalWorkAutomationStatus.CANCELLED
                com.labteto.dshmobile.local.agent.LocalSubagentStatus.STEP_LIMIT,
                com.labteto.dshmobile.local.agent.LocalSubagentStatus.FAILED ->
                    LocalWorkAutomationStatus.FAILED
            }
            val output = when (status) {
                LocalWorkAutomationStatus.DELIVERED -> result.output.ifBlank { "后台任务已完成" }
                LocalWorkAutomationStatus.CANCELLED -> result.output.ifBlank { "后台任务已取消" }
                else -> result.output.ifBlank { "后台任务失败" }
            }
            if (pendingApproval != null) approvalLedger.finalize(
                sessionId, pendingApproval, status.name.lowercase(), output,
            )
            persistTranscript(
                session = session,
                messages = if (pendingApproval != null) emptyList() else listOf(userMessage),
                finalRole = if (status == LocalWorkAutomationStatus.DELIVERED) "assistant" else "system",
                finalContent = output,
                trigger = trigger,
                eventLog = boundEventLog,
            )
            LocalWorkAutomationResult(
                sessionId = sessionId,
                output = output,
                status = status,
                detail = output.takeIf { status != LocalWorkAutomationStatus.DELIVERED },
                approvalBlockSequence = pendingApproval?.blockSequence,
            )
        } catch (timeout: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            AppLog.warn("WorkAutomation", "failure=true operation=run_scheduled_work " +
                "session_id=${sessionId.take(80)} cause_type=TimeoutCancellationException")
            val detail = "后台任务执行超时，已停止本轮任务"
            persistTranscript(
                session = session,
                messages = if (pendingApproval != null) emptyList() else listOf(userMessage),
                finalRole = "system",
                finalContent = detail,
                trigger = trigger,
                eventLog = boundEventLog,
            )
            LocalWorkAutomationResult(
                sessionId = sessionId,
                output = detail,
                status = LocalWorkAutomationStatus.FAILED,
                detail = detail,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (blocked: LocalHarnessBlockedException) {
            val detail = blocked.message ?: "后台审批续跑需要核对工具执行结果"
            return@withOwner LocalWorkAutomationResult(
                sessionId = sessionId, output = detail,
                status = LocalWorkAutomationStatus.BLOCKED, detail = detail,
            )
        } catch (error: Exception) {
            // An error projecting the transcript cannot reopen an already settled approval.
            if (approval != null) approvalLedger.finalizedFailure(sessionId, approval)?.let { return@withOwner it }
            AppLog.warn("WorkAutomation", "failure=true operation=run_scheduled_work " +
                "session_id=${sessionId.take(80)} cause_type=${error.javaClass.simpleName}")
            val detail = "后台任务失败：" + (error.message ?: error::class.java.simpleName)
            persistTranscript(
                session = session,
                messages = if (pendingApproval != null) emptyList() else listOf(userMessage),
                finalRole = "system",
                finalContent = detail,
                trigger = trigger,
                eventLog = boundEventLog,
            )
            LocalWorkAutomationResult(
                sessionId = sessionId,
                output = detail,
                status = LocalWorkAutomationStatus.FAILED,
                detail = detail,
            )
        }
        }
        } finally {
            if (runtimeStateStore.currentSessionId == sessionId &&
                runtimeStateStore.state.value.sessionId == sessionId
            ) {
                wake.startNextIfIdle()?.start()
            }
        }
    }

    private fun approvedModelProfile(log: LocalSessionEventLog): LocalModelProfile {
        val checkpoint = log.latest(LOCAL_AUTOMATION_RUN_CHECKPOINT_EVENT)
            ?: error("待审批任务缺少原运行记录")
        val data = checkpoint.data
        val route = LocalAgentRunRouteIdentity(
            profileId = data["profile_id"]?.jsonPrimitive?.contentOrNull,
            authKind = data["auth_kind"]?.jsonPrimitive?.contentOrNull,
            protocol = data["protocol"]?.jsonPrimitive?.contentOrNull,
            credentialRef = data["credential_ref"]?.jsonPrimitive?.contentOrNull,
            fingerprint = data["route_fingerprint"]?.jsonPrimitive?.contentOrNull,
            model = data["model"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            baseUrl = data["base_url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
        return resolveRecoveryModelProfile(runtimeStateStore.state.value.modelProfiles, route)
            ?: error("原后台任务的模型账户或路由发生变化，请重新配置后继续")
    }

    private suspend fun awaitReady() {
        awaitWorkAutomationReady { runtimeStateStore.state.value.loading }
        require(runtimeStateStore.state.value.modelState.configured) { "本机 Harness 尚未配置模型" }
    }

    private suspend fun resolveSession(
        preferredSessionId: String?, prompt: String, recoverInterrupted: Boolean = false,
    ): LocalHarnessSession = resolveLocalWorkAutomationSession(
        preferredSessionId, prompt, sessionCoordinator,
        hasEvents = { sessionStorage.eventLogs.get(it).latestSequence() >= 0 },
        recoverInterrupted = recoverInterrupted,
    )

    private fun boundState(session: LocalHarnessSession): LocalHarnessState {
        val runtime = runtimeStateStore.state.value
        val recentTranscript = LocalSessionTranscriptPager(sessionStorage.eventLogs.get(session.id))
            .page(limit = LOCAL_TRANSCRIPT_RUNTIME_WINDOW_MESSAGES)
            .messages
            .ifEmpty {
                session.transcriptWindow
                    .ifEmpty { session.messages.takeLast(LOCAL_TRANSCRIPT_RUNTIME_WINDOW_MESSAGES) }
            }
        return LocalWorkRunState(
            modelState = runtime.modelState,
            mainMaxSteps = runtime.mainMaxSteps,
            subagentMaxSteps = runtime.subagentMaxSteps,
            workspacePath = runtime.workspacePath,
            sessionId = session.id,
            conversationMode = session.conversationMode,
            parentSessionId = session.parentSessionId,
            lineageId = session.lineageId.ifBlank { session.id },
            projectId = session.projectId,
            handoffSummary = session.handoffSummary,
            userRules = runtime.userRules,
            autoRecall = runtime.autoRecall,
            autoMemory = runtime.autoMemory,
            messages = recentTranscript,
            transcriptIndex = localTranscriptIndexForSession(session),
            work = LocalWorkState(
                plan = session.plan,
                todos = session.todos,
                goal = session.goal,
                planMode = false,
                jobs = emptyList(),
                pendingApproval = null,
                pendingQuestion = null,
            ),
            kernel = runtime.kernel.copy(running = false, queuedInputCount = 0),
            safeAutoApprovalEnabled = runtime.safeAutoApprovalEnabled,
            error = null,
        ).toAggregateSnapshot()
    }

    private fun hasMatchingUser(
        eventLog: LocalSessionEventLog,
        prompt: String,
        trigger: LocalAutomationTrigger?,
    ): Boolean {
        val latest = eventLog.latest("user/message") ?: return false
        return trigger != null && latest.data["automation_trigger"] == trigger.provenance &&
            latest.data["automation"]?.jsonPrimitive?.booleanOrNull == true &&
            latest.data["content"]?.jsonPrimitive?.contentOrNull == prompt
    }

    private fun ensureRecoveredTranscript(
        session: LocalHarnessSession,
        output: String,
        trigger: LocalAutomationTrigger?,
        eventLog: LocalSessionEventLog,
    ) {
        val latestAssistant = eventLog.latest("assistant/message")
        val alreadyPersisted = trigger != null && latestAssistant?.data?.get("automation_trigger") == trigger.provenance &&
            latestAssistant.data["automation"]
            ?.jsonPrimitive?.booleanOrNull == true &&
            latestAssistant.data["content"]?.jsonPrimitive?.contentOrNull == output
        if (alreadyPersisted) return
        persistTranscript(
            session = session,
            messages = emptyList(),
            finalRole = "assistant",
            finalContent = output,
            trigger = trigger,
            eventLog = eventLog,
        )
    }

    private fun persistTranscript(
        session: LocalHarnessSession,
        messages: List<LocalHarnessMessage>,
        finalRole: String,
        finalContent: String,
        trigger: LocalAutomationTrigger?,
        eventLog: LocalSessionEventLog,
    ) {
        val finalMessage = LocalHarnessMessage(
            id = UUID.randomUUID().toString(),
            role = finalRole,
            content = truncateWithoutSplittingSurrogatePair(finalContent, MAX_EVENT_CHARS),
            createdAt = System.currentTimeMillis(),
        )
        val event = eventLog.append(
            if (finalRole == "assistant") "assistant/message" else "system/message",
            buildJsonObject {
                put("automation", true)
                trigger?.let { put("automation_trigger", it.provenance) }
                put("content", finalMessage.content)
                put("transcript", encodeTranscriptMessages(listOf(finalMessage)))
            },
        )
        val latest = sessionStorage.coordinator.read(session.id) ?: session
        val appendedTranscript = messages + finalMessage
        val latestWindow = latest.transcriptWindow.ifEmpty {
            latest.messages.takeLast(LOCAL_TRANSCRIPT_RUNTIME_WINDOW_MESSAGES)
        }
        sessionStorage.coordinator.enqueue(
            latest.copy(
                title = latest.title.takeIf { it.isNotBlank() && it != "新会话" } ?: session.title,
                updatedAt = System.currentTimeMillis(),
                messages = emptyList(),
                transcriptWindow = (latestWindow + appendedTranscript)
                    .takeLast(LOCAL_TRANSCRIPT_RUNTIME_WINDOW_MESSAGES),
                transcriptIndex = appendLocalTranscriptRuntimeIndex(
                    localTranscriptIndexForSession(latest),
                    appendedTranscript,
                ),
                transcriptProjectedThroughSequence = event.sequence,
            ),
        )
    }

    private class LocalWorkAutomationTimeoutBudget(
        timeoutMillis: Long,
        maxMillis: Long,
    ) {
        private val deadlineNanos =
            System.nanoTime() + timeoutMillis.coerceIn(5_000L, maxMillis) * 1_000_000L

        fun remainingMillis(): Long =
            ((deadlineNanos - System.nanoTime()) / 1_000_000L).coerceAtLeast(1L)

        suspend fun acquireSession(
            sessionId: String,
            kind: LocalSessionRuntimeKind,
        ): LocalSessionRuntimeLease = withTimeout(remainingMillis()) {
            LocalSessionRuntimeRegistry.acquire(sessionId, kind)
        }
    }

    private fun requireWorkAutomationSession(session: LocalHarnessSession?): LocalHarnessSession {
        val current = session ?: error("后台任务会话已不存在")
        require(!current.isArchivedRecord()) { "当前会话只读，后台任务已停止" }
        return current
    }

}
