package com.labteto.dshmobile.local.work

import com.labteto.dshmobile.harness.agent.QueuedAgentInput
import com.labteto.dshmobile.harness.jobs.JobSnapshot
import com.labteto.dshmobile.harness.session.ModelHistoryCheckpointCodec
import com.labteto.dshmobile.local.LocalHarnessState
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.session.LOCAL_AGENT_INBOX_EVENT_TYPE
import com.labteto.dshmobile.local.jobs.LocalJobInfo
import com.labteto.dshmobile.local.jobs.LocalPersistentJobStore
import com.labteto.dshmobile.harness.session.SessionRepairResult
import com.labteto.dshmobile.local.agent.LocalForegroundAction
import com.labteto.dshmobile.local.agent.decodeLocalAgentInboxPending
import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.model.LocalModelSelectionState
import com.labteto.dshmobile.local.model.LocalModelState
import com.labteto.dshmobile.local.model.recordLocalModelSelection
import com.labteto.dshmobile.local.runtime.LocalAgentRunCoordinator
import com.labteto.dshmobile.local.runtime.LocalAgentRunHandle
import com.labteto.dshmobile.local.runtime.LocalRuntimeJobOwner
import com.labteto.dshmobile.local.runtime.LocalRuntimeStateStore
import com.labteto.dshmobile.local.send.LocalPreparedSend
import com.labteto.dshmobile.local.send.LocalSendRejectReason
import com.labteto.dshmobile.local.send.LocalSendResult
import com.labteto.dshmobile.local.session.LocalHarnessSession
import com.labteto.dshmobile.local.session.LocalMessageBlock
import com.labteto.dshmobile.local.session.LocalSessionEventLog
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class LocalWorkRunRegistryTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun sharedJobsProjectToLateBindingsWithoutLeakingIntoChatOrOtherSessions() = runTest {
        val runtime = LocalRuntimeStateStore(jobOwner = LocalRuntimeJobOwner(this, null))
        runtime.initialize(LocalHarnessState(sessionId = "chat", usageMode = LocalUsageMode.CHAT))
        val gate = CompletableDeferred<Unit>()
        val firstId = runtime.jobManager.start("first", ownerSessionId = "session-a") { _, report ->
            report("partial")
            gate.await()
            "done"
        }.substringAfterLast('：')
        val secondId = runtime.jobManager.start("second", ownerSessionId = "session-b") { _, _ ->
            awaitCancellation()
        }.substringAfterLast('：')
        val notifications = mutableListOf<List<LocalJobInfo>>()
        val registry = LocalWorkRunRegistry(
            runtimeStateStore = runtime,
            notifyJobs = { jobs, _ -> notifications += jobs },
        )
        val first = binding("session-a")
        val second = binding("session-b")
        try {
            registry.attach(first)
            registry.attach(second)
            runCurrent()
            assertEquals(listOf(firstId), first.state.value.work.jobs.map { it.id })
            assertEquals(listOf(secondId), second.state.value.work.jobs.map { it.id })
            assertTrue(runtime.state.value.work.jobs.isEmpty())
            assertEquals(2, notifications.last().count { it.status == "running" })
            assertTrue(runtime.jobManager.kill(secondId, "session-a").contains("不存在"))
            gate.complete(Unit)
            runCurrent()
            assertEquals("completed", first.state.value.work.jobs.single().status)
            assertEquals("running", second.state.value.work.jobs.single().status)
            runtime.jobManager.kill(secondId, "session-b")
            runCurrent()
            assertEquals("cancelled", second.state.value.work.jobs.single().status)
            assertEquals(0, notifications.last().count { it.status == "running" })
        } finally {
            runtime.jobManager.stopAllAndJoin()
            first.eventLog.close()
            second.eventLog.close()
        }
    }

    @Test
    fun restartedJobsReplayAsInterruptedToLateBindingsWithoutRunningNotification() = runTest {
        val store = LocalPersistentJobStore(File(temporary.root, "jobs.json"), json)
        store.write(listOf(JobSnapshot(
            id = "job-restored", label = "restore", status = "running",
            resumeKind = "web_fetch", resumePayload = "{}", ownerId = "session-a",
        )))
        val runtime = LocalRuntimeStateStore(jobOwner = LocalRuntimeJobOwner(this, store))
        runtime.initialize(LocalHarnessState(sessionId = "chat", usageMode = LocalUsageMode.CHAT))
        val notifications = mutableListOf<List<LocalJobInfo>>()
        val registry = LocalWorkRunRegistry(
            runtimeStateStore = runtime,
            notifyJobs = { jobs, _ -> notifications += jobs },
        )
        val restored = binding("session-a")
        try {
            registry.attach(restored)
            assertEquals("interrupted", restored.state.value.work.jobs.single().status)
            assertTrue(runtime.state.value.work.jobs.isEmpty())
            assertTrue(notifications.last().none { it.status == "running" })
            assertEquals("session-a", runtime.jobManager.interruptedSnapshots().single().ownerId)
            assertEquals("interrupted", store.read().single().status)
        } finally {
            restored.eventLog.close()
        }
    }

    @Test
    fun registryOwnsAttachLiveAndDetachLifecycle() {
        val registry = LocalWorkRunRegistry(LocalRuntimeStateStore())
        val first = binding("session-a")
        val second = binding("session-b")
        val firstJob = Job()
        first.runHandle.job = firstJob
        second.runHandle.job = Job()

        assertNull(registry.attach(first))
        assertNull(registry.attach(second))
        assertSame(first, registry["session-a"])
        assertEquals(first.aggregateSnapshot(), registry.state("session-a"))
        assertSame(first, registry.live("session-a"))
        assertTrue(registry.anyLive())

        firstJob.cancel()
        assertNull(registry.live("session-a"))

        val removed = registry.detachAll(setOf("session-a", "session-b"))
        assertEquals(setOf(first, second), removed.toSet())
        assertFalse(registry.anyLive())
        assertNull(registry["session-a"])

        first.eventLog.close()
        second.eventLog.close()
    }

    @Test
    fun liveWorkBindingOwnsAdditionalInputQueueAndDurableProjection() {
        val runtime = LocalRuntimeStateStore()
        runtime.initialize(
            LocalHarnessState(
                loading = false,
                sessionId = "session-a",
                usageMode = LocalUsageMode.WORK,
                modelState = LocalModelState(configured = true),
            ),
        )
        var persisted: LocalHarnessSession? = null
        val registry = LocalWorkRunRegistry(
            runtimeStateStore = runtime,
            persistBinding = { binding -> persisted = binding.persistenceSnapshot() },
        )
        val active = binding("session-a")
        val activeJob = Job()
        active.runHandle.job = activeJob
        registry.attach(active)
        try {
            val result = registry.enqueueIntoLiveRun(
                LocalPreparedSend(
                    content = "追加条件\n\n本次附件已导入本机工作区：\n- 图片：cat.jpg → .dsh/attachments/cat.jpg（12 B）",
                    visibleContent = "追加条件",
                    memoryInput = "追加条件",
                    modelMessage = buildJsonObject {
                        put("role", "user")
                        put("content", "追加条件")
                    },
                    blocks = listOf(
                        LocalMessageBlock.Text("追加条件"),
                        LocalMessageBlock.Image(
                            relativePath = ".dsh/attachments/cat.jpg",
                            mediaType = "image/jpeg",
                            name = "cat.jpg",
                            bytes = 12L,
                            width = 640,
                            height = 480,
                        ),
                    ),
                ),
            )

            assertEquals(LocalSendResult.Queued, result)
            assertEquals(1, active.runHandle.pendingInputs.size())
            assertEquals(1, active.state.value.kernel.queuedInputCount)
            val projected = active.state.value.messages.last()
            assertEquals("追加条件", projected.content)
            assertEquals(2, projected.blocks.size)
            assertTrue(projected.blocks[1] is LocalMessageBlock.Image)
            assertFalse(projected.content.contains("本次附件已导入本机工作区"))
            assertEquals("session-a", persisted?.id)
            assertEquals(1, persisted?.transcriptWindow?.size)
            assertEquals(2, persisted?.transcriptWindow?.single()?.blocks?.size)
        } finally {
            activeJob.cancel()
            active.eventLog.close()
        }
    }

    @Test
    fun liveWorkBindingRejectsAdditionalInputDuringSessionTransition() {
        val runtime = LocalRuntimeStateStore()
        runtime.initialize(
            LocalHarnessState(
                loading = false,
                sessionId = "session-a",
                usageMode = LocalUsageMode.WORK,
                modelState = LocalModelState(configured = true),
            ),
        )
        val registry = LocalWorkRunRegistry(runtime)
        val active = binding("session-a")
        val activeJob = Job()
        active.runHandle.job = activeJob
        registry.attach(active)
        assertTrue(runtime.beginSessionTransition())
        try {
            val result = registry.enqueueIntoLiveRun(
                LocalPreparedSend(
                    content = "不能现在排队",
                    memoryInput = "不能现在排队",
                    modelMessage = buildJsonObject {
                        put("role", "user")
                        put("content", "不能现在排队")
                    },
                ),
            )

            assertEquals(LocalSendRejectReason.SESSION_TRANSITION, result?.rejectReason)
            assertEquals(0, active.runHandle.pendingInputs.size())
            assertEquals(0, active.state.value.kernel.queuedInputCount)
        } finally {
            runtime.endSessionTransition()
            activeJob.cancel()
            active.eventLog.close()
        }
    }

    @Test
    fun cancellationTargetsOnlyTheRequestedSessionBindingAndDoesNotPublishIdleEarly() {
        val registry = LocalWorkRunRegistry(LocalRuntimeStateStore())
        val first = binding("session-a")
        val second = binding("session-b")
        val firstJob = Job()
        val secondJob = Job()
        first.runHandle.job = firstJob
        second.runHandle.job = secondJob
        first.state.value = first.state.value.copy(
            kernel = first.state.value.kernel.copy(running = true),
        )
        second.state.value = second.state.value.copy(
            kernel = second.state.value.kernel.copy(running = true),
        )
        registry.attach(first)
        registry.attach(second)

        assertTrue(registry.requestCancel("session-a"))
        assertTrue(firstJob.isCancelled)
        assertTrue(first.state.value.kernel.running)
        assertFalse(secondJob.isCancelled)
        assertTrue(second.state.value.kernel.running)
        assertFalse(registry.requestCancel("missing"))

        first.eventLog.close()
        secondJob.cancel()
        second.eventLog.close()
    }

    @Test
    fun staleWorkBindingCannotCheckpointOrOverwriteCurrentSessionAfterReplacement() = runTest {
        val runtime = LocalRuntimeStateStore()
        runtime.initialize(LocalHarnessState(
            loading = false, sessionId = "session-a", usageMode = LocalUsageMode.WORK,
            modelState = LocalModelState(configured = true),
        ))
        val registry = LocalWorkRunRegistry(runtime)
        val oldOwner = binding("session-a")
        val currentOwner = binding("session-a")
        val oldJob = Job()
        val currentJob = Job()
        oldOwner.runHandle.job = oldJob
        currentOwner.runHandle.job = currentJob
        oldOwner.runHandle.modelHistory.append(buildJsonObject {
            put("role", "assistant")
            put("content", "stale historical reply")
        })
        val abandonedProjection = Job()
        oldOwner.runHandle.projectionJob = abandonedProjection
        registry.attach(oldOwner)
        registry.attach(currentOwner)
        assertTrue("replaced run must be cancelled at ownership handover", oldJob.isCancelled)
        assertTrue("replaced state collector must be cancelled", abandonedProjection.isCancelled)
        assertNull(oldOwner.runHandle.projectionJob)
        assertFalse(currentJob.isCancelled)
        val beforeVisible = runtime.state.value
        oldOwner.state.value = oldOwner.state.value.copy(error = "stale projection")
        registry.mirrorVisible(oldOwner)
        assertEquals(beforeVisible, runtime.state.value)
        val oldCursor = runtime.foregroundRunHandle.transcriptProjectionCursor
        try {
            assertNull(registry.finishTurn(oldOwner, oldJob) { _, _ ->
                error("outdated binding must never claim queued input")
            })
            registry.releaseCompletedTurn(oldOwner, oldJob)
            assertSame(currentOwner, registry["session-a"])
            assertSame(currentJob, currentOwner.runHandle.job)
            assertEquals(oldCursor, runtime.foregroundRunHandle.transcriptProjectionCursor)
            assertFalse(runtime.foregroundRunHandle.modelHistory.snapshot()
                .toString().contains("stale historical reply"))
            assertNull(oldOwner.eventLog.latest(ModelHistoryCheckpointCodec.EVENT_TYPE))
        } finally {
            oldJob.cancel()
            currentJob.cancel()
            oldOwner.eventLog.close()
            currentOwner.eventLog.close()
        }
    }

    @Test
    fun finishTurnDetachesIdleBindingAndMirrorsDurableHistoryToVisibleRuntime() = runTest {
        val runtime = LocalRuntimeStateStore()
        runtime.initialize(
            LocalHarnessState(
                loading = false,
                sessionId = "session-a",
                usageMode = LocalUsageMode.WORK,
                modelState = LocalModelState(configured = true),
            ),
        )
        var persisted: LocalHarnessSession? = null
        val registry = LocalWorkRunRegistry(
            runtimeStateStore = runtime,
            persistBinding = { binding -> persisted = binding.persistenceSnapshot() },
        )
        val active = binding("session-a")
        active.runHandle.modelHistory.append(buildJsonObject {
            put("role", "assistant")
            put("content", "已完成")
        })
        active.runHandle.transcriptProjectionCursor = 42L
        val completedJob = Job()
        active.runHandle.job = completedJob
        registry.attach(active)

        try {
            val next = registry.finishTurn(active, completedJob) { _, _ ->
                error("无待处理输入时不得启动下一轮")
            }

            assertNull(next)
            assertNull(registry["session-a"])
            assertNull(active.runHandle.job)
            assertEquals(
                active.runHandle.modelHistory.snapshot(),
                runtime.foregroundRunHandle.modelHistory.snapshot(),
            )
            assertEquals(42L, runtime.foregroundRunHandle.transcriptProjectionCursor)
            assertEquals("session-a", persisted?.id)
            assertNotNull(active.eventLog.latest(ModelHistoryCheckpointCodec.EVENT_TYPE))
        } finally {
            completedJob.cancel()
            active.eventLog.close()
        }
    }

    @Test
    fun recoveredInputUsesItsOwnDurableRouteAndFreshInputUsesTheNextSessionChoice() = runTest {
        val a = LocalModelProfile("a", "deepseek-chat", "https://api.deepseek.com", contextWindowTokensOverride = 8192)
        val b = LocalModelProfile("b", "deepseek-reasoner", "https://api.deepseek.com", contextWindowTokensOverride = 65536)
        val next = LocalModelState(true, b.model, b.baseUrl, LocalModelSelectionState(listOf(a, b), b.id))
        val session = "selection"
        val first = binding(session)
        try {
            val coordinator = LocalAgentRunCoordinator({ first.eventLog })
            val context = coordinator.start(
                session, LocalUsageMode.WORK, a.model, a.baseUrl, a,
                planMode = false, policy = LocalForegroundAction.TASK.policy, safeAutoApprovalEnabled = false,
                maxSteps = 8, input = "resume", memoryInput = "resume",
            )
            first.eventLog.recordLocalModelSelection(b.id)
            val decision = requireNotNull(coordinator.recoveryDecision(session, SessionRepairResult()))
            assertEquals(context.runId, decision.runId)
            val restored = LocalForegroundRecoveryCoordinator(coordinator) { true }.restore(
                session, decision, listOf(a, b), first.runHandle.pendingInputs, first.eventLog,
            )
            assertTrue(restored.autoResumeAllowed)
            assertEquals(a, restored.profile)
        } finally {
            first.eventLog.close()
        }

        val active = binding(session)
        val runtime = LocalRuntimeStateStore()
        runtime.initialize(LocalHarnessState(loading = false, sessionId = session,
            usageMode = LocalUsageMode.WORK, modelState = next))
        val registry = LocalWorkRunRegistry(runtime)
        val original = Job()
        val resumed = Job()
        val successor = Job()
        try {
            val pending = requireNotNull(decodeLocalAgentInboxPending(
                requireNotNull(active.eventLog.latest(LOCAL_AGENT_INBOX_EVENT_TYPE)).data,
            ))
            active.runHandle.pendingInputs.restore(pending)
            active.runHandle.pendingInputs.offer(QueuedAgentInput("new", id = "new"))
            active.state.value = active.state.value.copy(modelState = next)
            active.runHandle.job = original
            registry.attach(active)
            assertSame(resumed, registry.finishTurn(active, original, hasCredential = { it == a }) { _, _ -> resumed })
            val actual = active.state.value
            assertEquals(a, actual.modelState.modelSelection.activeProfile)
            assertEquals(runtime.contextBudgetCharsFor(actual.modelState, runtime.resourceSnapshot()),
                actual.kernel.contextBudgetChars)
            assertEquals(LocalForegroundAction.TASK, active.activeAction)
            assertEquals(b, runtime.state.value.modelState.modelSelection.activeProfile)
            assertSame(successor, registry.finishTurn(active, resumed) { _, _ -> successor })
            assertEquals(b, active.state.value.modelState.modelSelection.activeProfile)
            assertEquals(LocalForegroundAction.REPLY, active.activeAction)
        } finally {
            original.cancel(); resumed.cancel(); successor.cancel()
            registry.detach(active); active.eventLog.close()
        }
    }

    @Test
    fun unprovableRecoveryCannotConsumeItsQueueOrUseTheVisibleModel() = runTest {
        val runtime = LocalRuntimeStateStore()
        runtime.initialize(LocalHarnessState(loading = false, sessionId = "missing", usageMode = LocalUsageMode.WORK))
        val registry = LocalWorkRunRegistry(runtime)
        val active = binding("missing")
        val original = Job()
        try {
            val waiting = QueuedAgentInput("recover", id = "run-recovery:missing-source")
            active.runHandle.pendingInputs.offer(waiting)
            active.runHandle.job = original
            registry.attach(active)
            var calls = 0
            assertNull(registry.finishTurn(active, original) { _, _ -> calls++; Job() })
            assertEquals(0, calls)
            assertEquals(listOf(waiting), runtime.foregroundRunHandle.pendingInputs.snapshot())
            assertTrue(runtime.state.value.error.orEmpty().contains("模型"))
            assertNull(active.eventLog.latest(LOCAL_AGENT_INBOX_EVENT_TYPE))
        } finally {
            original.cancel(); registry.detach(active); active.eventLog.close()
        }
    }

    @Test
    fun pickerUpdatesAndLaterStepsCannotRewriteAnAdmittedTurn() {
        val active = binding("steps")
        try {
            val a = LocalModelProfile("a", "deepseek-chat", "https://api.deepseek.com")
            val b = LocalModelProfile("b", "deepseek-reasoner", "https://api.deepseek.com")
            val catalog = LocalModelSelectionState(listOf(a, b), a.id)
            val launch = LocalModelState(true, a.model, a.baseUrl, catalog)
            active.state.value = active.state.value.copy(modelState = launch)
            val admitted = LocalBoundWorkTurn(active)
            assertEquals(a, admitted.value.modelState.modelSelection.activeProfile)
            active.eventLog.recordLocalModelSelection(b.id)
            active.state.value = active.state.value.copy(
                modelState = LocalModelState(true, b.model, b.baseUrl, catalog.copy(activeProfileId = b.id)),
                error = "latest projection",
            )
            assertEquals(a, admitted.value.modelState.modelSelection.activeProfile)
            assertEquals("latest projection", admitted.value.error)
            assertEquals(b, LocalBoundWorkTurn(active).value.modelState.modelSelection.activeProfile)
        } finally { active.eventLog.close() }
    }

    @Test
    fun typedContinuationCannotAcquireAChangedBudgetOrAnotherCredential() = runTest {
        val active = binding("resume")
        try {
            val profile = LocalModelProfile("a", "deepseek-chat", "https://api.deepseek.com",
                credentialBinding = "version-a", contextWindowTokensOverride = 8192)
            val coordinator = LocalAgentRunCoordinator({ active.eventLog })
            val original = coordinator.start(
                "resume", LocalUsageMode.WORK, profile.model, profile.baseUrl, profile,
                planMode = false, policy = LocalForegroundAction.TASK.policy, safeAutoApprovalEnabled = false,
                maxSteps = 8, input = "first", memoryInput = "first",
            )
            val queued = LocalWorkResumeCommand(original.runId, active.eventLog.latestSequence(),
                "WORK_BUDGET_EXHAUSTED", 1, "initial").toQueueInput(LocalForegroundAction.TASK)
            val inbox = active.runHandle.pendingInputs
            inbox.offer(queued)
            val next = LocalModelProfile("b", "deepseek-reasoner", "https://api.deepseek.com")
            active.eventLog.recordLocalModelSelection(next.id)
            suspend fun claim(candidate: LocalModelProfile) = LocalWorkResumeAdmission.check({ it == profile }) { check ->
                inbox.claimNextWorkTurn(
                    "resume", active.eventLog, active.state.value.work,
                    LocalModelState(true, next.model, next.baseUrl, LocalModelSelectionState(listOf(candidate, next), next.id)),
                    check,
                )
            }
            for (changed in listOf(profile.copy(contextWindowTokensOverride = 16384), profile.copy(credentialBinding = "version-b"))) {
                assertTrue(runCatching { claim(changed) }.exceptionOrNull() is LocalResumeRouteUnavailable)
                assertEquals(listOf(queued), inbox.snapshot())
                assertNull(active.eventLog.latest(LOCAL_AGENT_INBOX_EVENT_TYPE))
            }
            val actual = requireNotNull(claim(profile))
            assertEquals(profile, actual.model.modelSelection.activeProfile)
            assertEquals(queued, actual.input)
            assertEquals(0, inbox.size())
        } finally { active.eventLog.close() }
    }

    @Test
    fun finishTurnClaimsQueuedInputAndKeepsBindingOwnedForNextRun() = runTest {
        val runtime = LocalRuntimeStateStore()
        runtime.initialize(
            LocalHarnessState(
                loading = false,
                sessionId = "session-a",
                usageMode = LocalUsageMode.WORK,
                modelState = LocalModelState(configured = true),
            ),
        )
        var persistCount = 0
        val registry = LocalWorkRunRegistry(
            runtimeStateStore = runtime,
            persistBinding = { persistCount += 1 },
        )
        val active = binding("session-a")
        val completedJob = Job()
        active.runHandle.job = completedJob
        val queued = QueuedAgentInput(
            content = "继续处理",
            memoryInput = "继续处理",
            modelMessage = buildJsonObject {
                put("role", "user")
                put("content", "继续处理")
            },
            id = "queued-next",
        )
        active.runHandle.pendingInputs.offer(queued) {}
        active.state.value = active.state.value.copy(
            kernel = active.state.value.kernel.copy(queuedInputCount = 1),
        )
        registry.attach(active)
        val nextJob = Job()
        var claimed: QueuedAgentInput? = null

        try {
            val next = registry.finishTurn(active, completedJob) { input, owner ->
                assertSame(active, owner)
                claimed = input
                nextJob
            }

            assertSame(nextJob, next)
            assertSame(nextJob, active.runHandle.job)
            assertSame(active, registry["session-a"])
            assertEquals("queued-next", claimed?.id)
            assertEquals(0, active.runHandle.pendingInputs.size())
            assertEquals(0, active.state.value.kernel.queuedInputCount)
            assertTrue(active.runHandle.modelHistory.snapshot().last().toString().contains("继续处理"))
            assertNotNull(active.eventLog.latest(LOCAL_AGENT_INBOX_EVENT_TYPE))
            assertTrue(persistCount >= 2)
        } finally {
            completedJob.cancel()
            nextJob.cancel()
            active.eventLog.close()
        }
    }

    @Test
    fun staleDurableGoalContinuationIsDiscardedBeforeAnyModelWorkAndUserMessageSurvives() = runTest {
        val runtime = LocalRuntimeStateStore()
        runtime.initialize(LocalHarnessState(sessionId = "session-a", usageMode = LocalUsageMode.WORK))
        val registry = LocalWorkRunRegistry(runtime)
        val binding = binding("session-a")
        val original = LocalGoal("原目标", id = "goal-123", startedAtSequence = 2L)
        binding.state.value = binding.state.value.copy(
            work = LocalWorkState(goal = original.copy(note = "用户已经修改目标")),
        )
        val previous = LocalWorkResumeCommand(
            sourceRunId = "source-run",
            checkpointSequence = 4L,
            failureCode = WORK_GOAL_PROGRESS_CONTINUATION,
            index = 1,
            sourceMessageId = "source-message",
            goalId = original.id,
            goalFingerprint = localWorkGoalFingerprint(original),
        ).toQueueInput()
        binding.runHandle.pendingInputs.offer(previous)
        binding.runHandle.pendingInputs.offer(QueuedAgentInput("新要求", id = "new-user"))
        val completed = Job()
        val successor = Job()
        binding.runHandle.job = completed
        registry.attach(binding)
        var consumed: QueuedAgentInput? = null
        try {
            assertSame(successor, registry.finishTurn(binding, completed) { input, _ ->
                consumed = input
                successor
            })
            assertEquals("new-user", consumed?.id)
            assertEquals(0, binding.runHandle.pendingInputs.size())
            val actions = binding.eventLog.snapshot()
                .filter { it.type == LOCAL_AGENT_INBOX_EVENT_TYPE }
                .mapNotNull { it.data["action"]?.toString() }
            assertTrue(actions.any { it.contains("goal-continuation-discarded-stale") })
            assertTrue(actions.any { it.contains("resumed") })
            val history = binding.runHandle.modelHistory.snapshot().toString()
            assertTrue(history.contains("新要求"))
            assertFalse(history.contains(INTERNAL_WORK_GOAL_PROGRESS_PROMPT))
        } finally {
            completed.cancel()
            successor.cancel()
            binding.eventLog.close()
        }
    }

    @Test
    fun onlyStaleGoalContinuationReleasesOwnerWithoutLaunchingNextRun() = runTest {
        val runtime = LocalRuntimeStateStore()
        runtime.initialize(LocalHarnessState(sessionId = "session-a", usageMode = LocalUsageMode.WORK))
        val registry = LocalWorkRunRegistry(runtime)
        val binding = binding("session-a")
        val original = LocalGoal("原目标", id = "goal-123", startedAtSequence = 2L)
        binding.state.value = binding.state.value.copy(
            work = LocalWorkState(goal = original.copy(status = "paused")),
            kernel = binding.state.value.kernel.copy(queuedInputCount = 1),
        )
        binding.runHandle.pendingInputs.offer(LocalWorkResumeCommand(
            sourceRunId = "previous-run",
            checkpointSequence = 4L,
            failureCode = WORK_GOAL_PROGRESS_CONTINUATION,
            index = 1,
            sourceMessageId = null,
            goalId = original.id,
            goalFingerprint = localWorkGoalFingerprint(original),
        ).toQueueInput())
        val completed = Job()
        binding.runHandle.job = completed
        registry.attach(binding)
        try {
            assertNull(registry.finishTurn(binding, completed) { _, _ ->
                error("过期任务不能启动模型")
            })
            assertNull(registry["session-a"])
            assertEquals(0, binding.state.value.kernel.queuedInputCount)
            assertEquals(0, runtime.state.value.kernel.queuedInputCount)
            assertTrue(binding.eventLog.snapshot().any {
                it.type == LOCAL_AGENT_INBOX_EVENT_TYPE &&
                    it.data["action"]?.toString()?.contains("goal-continuation-discarded-stale") == true
            })
        } finally {
            completed.cancel()
            binding.eventLog.close()
        }
    }

    @Test
    fun attachingSameSessionReplacesPreviousBindingAtomically() {
        val registry = LocalWorkRunRegistry(LocalRuntimeStateStore())
        val first = binding("shared")
        val replacement = binding("shared")

        assertNull(registry.attach(first))
        assertSame(first, registry.attach(replacement))
        assertSame(replacement, registry["shared"])
        assertFalse(registry.detach(first))
        assertSame(replacement, registry["shared"])
        assertTrue(registry.detach(replacement))
        assertNull(registry["shared"])

        first.eventLog.close()
        replacement.eventLog.close()
    }

    @Test
    fun snapshotFailureCannotKeepFinishedBindingOrProjectionAlive() = runTest {
        val runtime = LocalRuntimeStateStore()
        runtime.initialize(LocalHarnessState(sessionId = "session-a", usageMode = LocalUsageMode.WORK))
        val registry = LocalWorkRunRegistry(runtime, persistBinding = { throw java.io.IOException("snapshot full") })
        val active = binding("session-a")
        val completed = Job()
        val observer = Job()
        active.runHandle.job = completed
        active.runHandle.projectionJob = observer
        registry.attach(active)
        try {
            assertNull(registry.finishTurn(active, completed) { _, _ -> error("no queued input") })
            assertNull(registry["session-a"])
            assertNull(active.runHandle.job)
            assertNull(active.runHandle.projectionJob)
            assertTrue(observer.isCancelled)
            assertFalse(active.state.value.kernel.running)
            assertTrue(runtime.state.value.error.orEmpty().contains("snapshot full"))
        } finally { completed.cancel(); active.eventLog.close() }
    }

    @Test
    fun cancellationNeverStartsRemainderAndReturnsItToForegroundOwner() = runTest {
        val runtime = LocalRuntimeStateStore()
        runtime.initialize(LocalHarnessState(sessionId = "session-a", usageMode = LocalUsageMode.WORK))
        val registry = LocalWorkRunRegistry(runtime)
        val active = binding("session-a")
        val completed = Job()
        active.runHandle.job = completed
        active.runHandle.cancellationRequested = true
        active.runHandle.pendingInputs.offer(QueuedAgentInput("uncommitted cancellation", id = "held"))
        registry.attach(active)
        try {
            assertNull(registry.finishTurn(active, completed) { _, _ -> error("cancelled must not start") })
            assertNull(registry["session-a"])
            assertEquals(listOf("held"), runtime.foregroundRunHandle.pendingInputs.snapshot().map { it.id })
            assertTrue(runtime.foregroundRunHandle.cancellationRequested)
        } finally { completed.cancel(); active.eventLog.close() }
    }

    @Test
    fun stoppingALazySuccessorBeforeItStartsReleasesItsBindingAndProjection() = runTest {
        val runtime = LocalRuntimeStateStore()
        runtime.initialize(LocalHarnessState(sessionId = "stop", usageMode = LocalUsageMode.WORK))
        val registry = LocalWorkRunRegistry(runtime)
        val active = binding("stop")
        val completed = Job()
        val mirror = Job()
        active.runHandle.job = completed
        active.runHandle.projectionJob = mirror
        active.runHandle.pendingInputs.offer(QueuedAgentInput("next", id = "queued-next"))
        registry.attach(active)
        val successor = launch(start = CoroutineStart.LAZY) { error("cancelled successor ran") }
        try {
            assertSame(successor, registry.finishTurn(active, completed) { _, _ -> successor })
            assertTrue(registry.requestCancel("stop"))
            successor.join()
            assertTrue(successor.isCancelled)
            assertNull(registry["stop"])
            assertNull(active.runHandle.job)
            assertTrue(mirror.isCancelled)
            assertTrue(runtime.foregroundRunHandle.cancellationRequested)
        } finally {
            successor.cancel()
            completed.cancel()
            mirror.cancel()
            registry.detach(active)
            active.eventLog.close()
        }
    }

    @Test
    fun setupFailureCleanupReleasesOnlyTheCompletedJobOwner() {
        val runtime = LocalRuntimeStateStore()
        runtime.initialize(LocalHarnessState(sessionId = "session-a", usageMode = LocalUsageMode.WORK))
        val registry = LocalWorkRunRegistry(runtime)
        val active = binding("session-a")
        val completed = Job()
        active.runHandle.job = completed
        active.runHandle.projectionJob = Job()
        registry.attach(active)
        try {
            registry.releaseCompletedTurn(active, Job().also { it.cancel() })
            assertSame(active, registry["session-a"])
            registry.releaseCompletedTurn(active, completed)
            assertNull(registry["session-a"])
            assertNull(active.runHandle.projectionJob)
        } finally { completed.cancel(); active.eventLog.close() }
    }

    @Test
    fun turnHandoffUsesRegisteredOwnerAcrossExecutionContextJobs() = runTest {
        val runtime = LocalRuntimeStateStore()
        runtime.initialize(LocalHarnessState(sessionId = "context-owner", usageMode = LocalUsageMode.WORK))
        val registry = LocalWorkRunRegistry(runtime)
        val active = binding("context-owner")
        val owner = Job()
        val successor = Job()
        val leases = com.labteto.dshmobile.harness.session.SessionExecutionRegistry()
        val lease = leases.acquire("context-owner",
            com.labteto.dshmobile.harness.session.SessionExecutionOwner("work", true))
        active.runHandle.job = owner
        registry.attach(active)
        try {
            kotlinx.coroutines.withContext(com.labteto.dshmobile.harness.session.SessionExecutionContext(lease)) {
                org.junit.Assert.assertNotSame(owner, kotlinx.coroutines.currentCoroutineContext()[Job])
                val next = registry.finishTurn(active, owner, onIdle = {
                    active.runHandle.pendingInputs.offer(QueuedAgentInput("next", id = "next"))
                }) { input, _ ->
                    assertEquals("next", input.id)
                    successor
                }
                assertSame(successor, next)
                assertSame(successor, active.runHandle.job)
            }
        } finally {
            lease.close(); owner.cancel(); successor.cancel()
            registry.detach(active); active.eventLog.close()
        }
    }

    @Test
    fun boardUsesOriginalRunProjectAndWaiterEvenWhileAnotherSessionIsVisible() = runTest {
        val state = LocalRuntimeStateStore()
        state.initialize(LocalHarnessState(sessionId = "viewing", usageMode = LocalUsageMode.WORK))
        val registry = LocalWorkRunRegistry(state)
        val a = binding("a", "project-a")
        val b = binding("b", "project-b")
        val next = binding("a", "project-b")
        fun activate(owner: LocalWorkRunBinding) {
            owner.state.value = owner.state.value.copy(kernel = owner.state.value.kernel.copy(running = true))
            registry.attach(owner)
        }
        try {
            activate(a)
            activate(b)
            // Ordinary sends do not become tasks just because their reply is streaming.
            assertTrue(registry.activeTasks.first().isEmpty())
            a.activeAction = LocalForegroundAction.TASK
            b.activeAction = LocalForegroundAction.TEAM
            val approval = com.labteto.dshmobile.local.interaction.LocalApproval(
                "call", "write", "sensitive input", """{"path":"/private/token.txt"}""",
                "workspace_write", requestId = "first",
            )
            a.state.value = a.state.value.copy(
                projectId = "project-b", work = a.state.value.work.copy(pendingApproval = approval),
            )
            val rows = registry.activeTasks.first()
            assertEquals(listOf("a", "b"), rows.map { it.sessionId })
            val original = rows.first()
            assertEquals("project-a", original.projectId)
            assertEquals("project-b", rows.last().projectId)
            assertTrue(original.needsUserAction)
            assertTrue(registry.isCurrentTask(original))
            assertTrue(requireNotNull(original.approval).targetLabel.startsWith("文件 #"))
            assertFalse(original.toString().contains("token.txt"))
            assertFalse(original.toString().contains("sensitive input"))
            a.state.value = a.state.value.copy(work =
                a.state.value.work.copy(pendingApproval = approval.copy(requestId = "second")))
            assertFalse(registry.isCurrentTask(original))
            val updated = registry.activeTasks.first().first()
            assertEquals("second", updated.approvalId)
            next.activeAction = LocalForegroundAction.TASK
            activate(next)
            assertFalse(registry.isCurrentTask(updated))
            assertFalse(registry.detach(a))
            assertEquals(2, registry.activeTasks.first().size)
            assertTrue(registry.detach(next))
            assertEquals("b", registry.activeTasks.first().single().sessionId)
            assertTrue(registry.detach(b))
            assertTrue(registry.activeTasks.first().isEmpty())
        } finally {
            for (binding in listOf(a, b, next)) {
                registry.detach(binding)
                binding.eventLog.close()
            }
        }
    }

    private fun binding(sessionId: String, projectId: String? = null): LocalWorkRunBinding =
        LocalWorkRunBinding(
            sessionId = sessionId,
            initialState = LocalHarnessState(
                sessionId = sessionId,
                projectId = projectId,
                usageMode = LocalUsageMode.WORK,
            ).toLocalWorkRunState(),
            sessionBase = LocalHarnessSession(
                id = sessionId,
                usageMode = LocalUsageMode.WORK,
            ),
            runHandle = LocalAgentRunHandle(
                initialSessionId = sessionId,
                maxPendingInputs = 8,
            ),
            eventLog = LocalSessionEventLog(
                file = File(temporary.root, "$sessionId.events.jsonl"),
                json = json,
                sessionId = sessionId,
            ),
        )
}
