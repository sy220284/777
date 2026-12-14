package com.labteto.dshmobile.local.work

import com.labteto.dshmobile.harness.agent.QueuedAgentInput
import com.labteto.dshmobile.local.agent.decodeLocalAgentInboxPending
import com.labteto.dshmobile.local.agent.encodeLocalAgentInboxEvent
import com.labteto.dshmobile.local.agent.LocalForegroundAction
import com.labteto.dshmobile.local.agent.foregroundActionOf
import com.labteto.dshmobile.local.LocalHarnessState
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.model.LocalModelState
import com.labteto.dshmobile.local.runtime.LocalRuntimeStateStore
import com.labteto.dshmobile.local.runtime.LocalSessionRuntimeLease
import com.labteto.dshmobile.local.runtime.LocalSessionRuntimeRegistry
import com.labteto.dshmobile.local.runtime.LocalSessionRuntimeKind
import com.labteto.dshmobile.local.send.LocalPreparedSend
import com.labteto.dshmobile.local.send.LocalSendResult
import com.labteto.dshmobile.local.session.LOCAL_AGENT_INBOX_EVENT_TYPE
import com.labteto.dshmobile.local.session.LocalHarnessMessage
import com.labteto.dshmobile.local.session.LocalSessionEventLog
import com.labteto.dshmobile.local.session.LocalUserMessageEditResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalWorkExecutionCoordinatorTest {
    @Test fun interruptedIdentityAdmissionReportsBlockedWithoutStartingAnotherRun() = runTest {
        var executed = false
        val coordinator = coordinator(RecordingTurnPort(),
            prepareDetachedSession = { _, id, recovering ->
                assertTrue(recovering)
                throw com.labteto.dshmobile.local.runtime.LocalHarnessBlockedException("旧会话记录缺失", id)
            },
            runDetached = { _, _, _, _ -> executed = true; error("不得执行") })
        val result = coordinator.execute(LocalWorkExecutionRequest("任务", "old-run", recoverInterrupted = true))
        assertEquals(LocalWorkExecutionStatus.BLOCKED, result.status)
        assertEquals("old-run", result.sessionId)
        assertFalse(executed)
    }

    @Test fun callerCancellationWaitsUntilDetachedExecutionHasReleasedItsResources() = runTest {
        val started = CompletableDeferred<Unit>()
        val cleanupStarted = CompletableDeferred<Unit>()
        val releaseCleanup = CompletableDeferred<Unit>()
        val cleaned = CompletableDeferred<Unit>()
        val coordinator = coordinator(RecordingTurnPort(),
            runDetached = { _, _, _, _ ->
                started.complete(Unit)
                try { kotlinx.coroutines.awaitCancellation() }
                finally { kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    cleanupStarted.complete(Unit)
                    releaseCleanup.await()
                    cleaned.complete(Unit)
                } }
            })
        val caller = async { coordinator.execute(LocalWorkExecutionRequest("任务", "cancel-owner")) }
        try {
            started.await()
            caller.cancel()
            cleanupStarted.await()
            runCurrent()
            assertFalse("执行入口不能在真实执行清理前返回并移除Owner", caller.isCompleted)
        } finally {
            releaseCleanup.complete(Unit)
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { caller.join(); cleaned.await() }
        }
    }

    @Test fun callerTimeoutCancelsOwnedExecutionAndPropagatesInsteadOfReturningFailure() = runTest {
        val started = java.util.concurrent.CountDownLatch(1)
        val cleaned = CompletableDeferred<Unit>()
        val coordinator = coordinator(RecordingTurnPort(), runDetached = { _, _, _, _ ->
            started.countDown()
            try { kotlinx.coroutines.awaitCancellation() } finally { cleaned.complete(Unit) }
        })
        val caller = async {
            kotlinx.coroutines.withTimeout(100) {
                coordinator.execute(LocalWorkExecutionRequest("任务", "timeout-owner"))
            }
        }
        try {
            // The detached job uses a real IO thread. Suspending on the test dispatcher here
            // advances virtual time to the timeout before that thread has necessarily started.
            runCurrent()
            assertTrue("后台执行必须先启动", started.await(5, java.util.concurrent.TimeUnit.SECONDS))
            advanceTimeBy(100)
            runCurrent()
            try { caller.await(); org.junit.Assert.fail("调用方超时必须传播取消") }
            catch (_: kotlinx.coroutines.TimeoutCancellationException) { }
            assertTrue("外层超时返回前必须完成真实执行清理", cleaned.isCompleted)
        } finally { coordinator.cancelAndJoin("timeout-owner") }
    }

    @Test
    fun emptyInputIsRejectedInsideWorkFeatureWithoutCallingTurnBridge() {
        val fake = RecordingTurnPort()
        val coordinator = coordinator(fake)

        val result = coordinator.send("   ", emptyList())

        assertEquals(LocalSendResult.Empty, result)
        assertEquals(0, fake.startCalls)
    }

    @Test
    fun teamRequestNeverRunsInAnArchivedConversation() {
        val runtime = LocalRuntimeStateStore()
        runtime.initialize(LocalHarnessState(
            sessionId = "legacy-archive", loading = false, usageMode = LocalUsageMode.CHAT,
            modelState = LocalModelState(configured = true),
        ))
        val fake = RecordingTurnPort()
        val result = coordinator(fake, runtime).sendWithTeam("执行团队任务", emptyList())
        assertFalse(result.accepted)
        assertEquals(com.labteto.dshmobile.local.send.LocalSendRejectReason.SESSION_TRANSITION, result.rejectReason)
        assertEquals(0, fake.startCalls)
        assertTrue(runtime.state.value.error.orEmpty().contains("归档会话"))
    }

    @Test
    fun ordinarySendAndTaskUseTheSameTurnBridgeWithoutSharingPermissions() {
        fun sent(explicit: Boolean, text: String): LocalPreparedSend {
            val fake = RecordingTurnPort()
            val execution = coordinator(fake)
            val result = if (explicit) execution.sendTask(text) else execution.send(text)
            assertEquals(LocalSendResult.Started, result)
            return requireNotNull(fake.lastPrepared)
        }
        val plain = sent(false, "/steer hello")
        assertEquals("/steer hello", plain.content)
        assertFalse(plain.steerCurrentRun)
        assertEquals(LocalForegroundAction.REPLY, foregroundActionOf(plain.modelMessage))
        assertEquals(LocalForegroundAction.TASK, foregroundActionOf(sent(true, "hello").modelMessage))
        assertEquals(LocalForegroundAction.STEER, foregroundActionOf(sent(true, "/steer hello").modelMessage))
    }

    @Test
    fun preparedWorkInputStartsThroughTheNarrowTurnBridge() {
        val fake = RecordingTurnPort()
        val coordinator = coordinator(fake)

        val result = coordinator.send("  完成这项任务  ", emptyList())

        assertEquals(LocalSendResult.Started, result)
        assertEquals(1, fake.startCalls)
        assertEquals("完成这项任务", fake.lastPrepared?.content)
        assertEquals("完成这项任务", fake.lastPrepared?.memoryInput)
    }

    @Test fun workerTriggerSurvivesTheDetachedScopeWithoutASecondTaskOwner() = runTest {
        val trigger = com.labteto.dshmobile.local.runtime.LocalAutomationTrigger("task", 3L, "execution")
        val coordinator = coordinator(RecordingTurnPort(),
            prepareDetachedSession = { _, id, _ -> requireNotNull(id) },
            runDetached = { _, target, _, _ ->
                assertEquals(trigger, kotlinx.coroutines.currentCoroutineContext()[
                    com.labteto.dshmobile.local.runtime.LocalAutomationTrigger
                ])
                LocalWorkAutomationResult(requireNotNull(target), "完成")
            })
        val runtime = com.labteto.dshmobile.local.automation.LocalAutomationRuntime(
            LocalWorkAutomationExecutionAdapter(coordinator),
        )
        assertEquals("完成", runtime.runWork("同文", "s", trigger = trigger).output)
    }

    @Test
    fun detachedExecutionTargetsExplicitSessionAndReturnsStructuredCompletion() = runTest {
        val fake = RecordingTurnPort()
        val coordinator = coordinator(
            turn = fake,
            prepareDetachedSession = { _, preferred, recover ->
                assertTrue("恢复标记必须在准备会话前传入", recover)
                preferred ?: "created-session"
            },
            runDetached = { text, target, timeout, recover ->
                assertEquals("后台任务", text)
                assertEquals("session-b", target)
                assertEquals(12_000L, timeout)
                assertTrue(recover)
                LocalWorkAutomationResult(requireNotNull(target), "完成")
            },
        )

        val result = coordinator.execute(
            LocalWorkExecutionRequest(
                text = " 后台任务 ",
                targetSessionId = "session-b",
                timeoutMillis = 12_000L,
                recoverInterrupted = true,
            ),
        )

        assertEquals(LocalWorkExecutionStatus.DELIVERED, result.status)
        assertEquals("session-b", result.sessionId)
        assertEquals("完成", result.output)
    }

    @Test
    fun cancellingDetachedExecutionReturnsStructuredCancellation() = runTest {
        val fake = RecordingTurnPort()
        val started = CompletableDeferred<Unit>()
        val never = CompletableDeferred<Unit>()
        val coordinator = coordinator(
            turn = fake,
            prepareDetachedSession = { _, preferred, _ -> requireNotNull(preferred) },
            runDetached = { _, target, _, _ ->
                started.complete(Unit)
                never.await()
                LocalWorkAutomationResult(requireNotNull(target), "不会到达")
            },
        )

        val running = async {
            coordinator.execute(
                LocalWorkExecutionRequest(
                    text = "执行",
                    targetSessionId = "session-c",
                ),
            )
        }
        started.await()
        assertTrue(coordinator.cancel("session-c"))

        val result = running.await()
        assertEquals(LocalWorkExecutionStatus.CANCELLED, result.status)
        assertEquals("session-c", result.sessionId)
    }

    @Test
    fun staleQueueEditCannotRewriteHistoryAndAnExplicitResendStillWorks() {
        val fake = RecordingTurnPort()
        val runtime = defaultRuntime()
        val input = QueuedAgentInput(content = "等候输入", id = "user-1")
        val queue = runtime.foregroundRunHandle.pendingInputs
        assertTrue(queue.offer(input))
        var rewrites = 0
        val owner = coordinator(fake, runtime, prepareEditedTurn = { _, text ->
            rewrites++
            LocalWorkMessageEditPreparation.Ready(
                requireNotNull(com.labteto.dshmobile.local.send.prepareLocalSend(text, emptyList())),
                requireNotNull(LocalSessionRuntimeRegistry.tryAcquire(
                    runtime.state.value.sessionId, LocalSessionRuntimeKind.FOREGROUND,
                )),
            )
        })
        val opened = owner.queuedUserInputs().single()
        val id = opened.id
        assertTrue(runtime.beginSessionTransition())
        try {
            assertEquals(LocalUserMessageEditResult.BUSY, owner.editQueuedUserInput(id, opened.editRevision, "切换时编辑"))
            assertEquals(listOf(input), queue.snapshot())
        } finally {
            runtime.endSessionTransition()
        }
        assertEquals(input, queue.poll())
        val result = owner.editQueuedUserInput(id, opened.editRevision, "过期编辑")
        assertEquals(0, rewrites)
        assertEquals(0, fake.startCalls)
        assertEquals(LocalUserMessageEditResult.MESSAGE_MISSING, result)
        assertEquals(LocalUserMessageEditResult.SENT, owner.editAndResendUserMessage(id, "明确重新发送"))
        assertEquals(1, rewrites)
        assertEquals(1, fake.startCalls)
        assertEquals("明确重新发送", fake.lastPrepared?.memoryInput)
    }

    @Test
    fun editingPendingInputOnlyChangesThatQueueItemAndPersistsItsOriginalAction() {
        val directory = java.nio.file.Files.createTempDirectory("work-queue-owner-").toFile()
        val log = LocalSessionEventLog(directory.resolve("session.events.jsonl"), kotlinx.serialization.json.Json)
        try {
            val runtime = defaultRuntime()
            val fake = RecordingTurnPort()
            val queue = runtime.foregroundRunHandle.pendingInputs
            val model = LocalForegroundAction.TASK.mark(buildJsonObject {
                put("role", "user"); put("content", "待处理")
            })
            val input = QueuedAgentInput("待处理", modelMessage = model, id = "pending-1")
            val next = QueuedAgentInput("下一句", id = "pending-2")
            assertTrue(queue.offer(input))
            assertTrue(queue.offer(next))
            log.append(LOCAL_AGENT_INBOX_EVENT_TYPE, encodeLocalAgentInboxEvent(
                action = "queued", pending = queue.snapshot(), affected = queue.snapshot(),
                transcript = listOf(
                    LocalHarnessMessage(input.id, "user", input.content, createdAt = 1L),
                    LocalHarnessMessage(next.id, "user", next.content, createdAt = 2L),
                ),
            ))
            var saves = 0
            val owner = coordinator(fake, runtime, eventLogFor = { log }, enqueueSnapshot = { saves++; true },
                prepareEditedTurn = { _, _ -> error("排队消息不允许历史重写") })
            val opened = owner.queuedUserInputs().first()
            val secondReader = owner.queuedUserInputs().first()
            assertEquals(LocalUserMessageEditResult.SENT, owner.editQueuedUserInput(input.id, opened.editRevision, "更新后"))
            val committed = log.latestSequence()
            assertEquals(LocalUserMessageEditResult.MESSAGE_MISSING,
                owner.editQueuedUserInput(input.id, secondReader.editRevision, "另一个窗口的编辑"))
            assertEquals(committed, log.latestSequence())
            val current = queue.snapshot()
            assertEquals(2, current.size)
            assertEquals(input.id, current.first().id)
            assertEquals("更新后", current.first().memoryInput)
            assertEquals(LocalForegroundAction.TASK, foregroundActionOf(current.first().modelMessage))
            assertEquals(next, current.last())
            assertEquals(LocalUserMessageEditResult.UNCHANGED, owner.editQueuedUserInput(input.id, current.first().editRevision, "更新后"))
            assertEquals(1, saves)
            assertEquals(current, decodeLocalAgentInboxPending(requireNotNull(log.latest(LOCAL_AGENT_INBOX_EVENT_TYPE)).data))
            assertEquals(listOf("更新后", "下一句"), runtime.state.value.messages.map { it.content })
            val afterFirstEdit = owner.queuedUserInputs().first()
            val persisted = decodeLocalAgentInboxPending(requireNotNull(log.latest(LOCAL_AGENT_INBOX_EVENT_TYPE)).data)
            queue.restore(requireNotNull(persisted))
            assertEquals(LocalUserMessageEditResult.MESSAGE_MISSING,
                owner.editQueuedUserInput(input.id, afterFirstEdit.editRevision, "恢复前的编辑"))
            assertEquals(committed, log.latestSequence())
            assertEquals(1, saves)
            assertEquals("更新后", queue.snapshot().first().memoryInput)
            assertEquals(LocalUserMessageEditResult.SENT,
                owner.editQueuedUserInput(input.id, owner.queuedUserInputs().first().editRevision, "待处理"))
            assertEquals(LocalUserMessageEditResult.MESSAGE_MISSING,
                owner.editQueuedUserInput(input.id, opened.editRevision, "旧窗口再改"))
            assertEquals("待处理", queue.snapshot().first().memoryInput)
            assertEquals(2, saves)
            assertEquals(0, fake.startCalls)
        } finally {
            log.close()
            directory.deleteRecursively()
        }
    }

    @Test
    fun workEditUsesItsOwnExecutionPortAndStartsOneNewWorkTurn() {
        val fake = RecordingTurnPort()
        val runtime = defaultRuntime()
        val coordinator = coordinator(
            fake, runtime,
            prepareEditedTurn = { messageId, text ->
                assertEquals("old-user-message", messageId)
                LocalWorkMessageEditPreparation.Ready(
                    requireNotNull(com.labteto.dshmobile.local.send.prepareLocalSend(text, emptyList())),
                    requireNotNull(LocalSessionRuntimeRegistry.tryAcquire(
                        runtime.state.value.sessionId, LocalSessionRuntimeKind.FOREGROUND,
                    )),
                )
            },
        )
        val result = coordinator.editAndResendUserMessage("old-user-message", "更新任务")
        assertEquals(com.labteto.dshmobile.local.session.LocalUserMessageEditResult.SENT, result)
        assertEquals(1, fake.startCalls)
        assertEquals("更新任务", fake.lastPrepared?.content)
    }

    @Test
    fun workEditReportsCommittedButNotStartedWhenRunAdmissionThrows() {
        val fake = RecordingTurnPort()
        fake.failNextStart = true
        val runtime = defaultRuntime()
        val coordinator = coordinator(fake, runtime, prepareEditedTurn = { _, text ->
            LocalWorkMessageEditPreparation.Ready(
                requireNotNull(com.labteto.dshmobile.local.send.prepareLocalSend(text, emptyList())),
                requireNotNull(LocalSessionRuntimeRegistry.tryAcquire(
                    runtime.state.value.sessionId, LocalSessionRuntimeKind.FOREGROUND,
                )),
            )
        })
        assertEquals(
            com.labteto.dshmobile.local.session.LocalUserMessageEditResult.COMMITTED_NOT_STARTED,
            coordinator.editAndResendUserMessage("user", "revised"),
        )
    }

    @Test
    fun workEditReturnsPreciseHistoryFailureWithoutStartingAnotherRun() {
        val fake = RecordingTurnPort()
        val coordinator = coordinator(fake)
        assertEquals(
            com.labteto.dshmobile.local.session.LocalUserMessageEditResult.HISTORY_UNAVAILABLE,
            coordinator.editAndResendUserMessage("missing", "更新任务"),
        )
        assertEquals(0, fake.startCalls)
    }

    @Test
    fun regenerateAdmissionIsOwnedByWorkFeatureBeforeStartingRegenerationOwner() {
        val fake = RecordingTurnPort()
        val runtime = readyRuntimeForRegeneration()
        val coordinator = coordinator(fake, runtime)

        assertTrue(coordinator.regenerateReply("assistant-1"))
        assertEquals("assistant-1", fake.lastRegenerateId)
        assertEquals(1, fake.regenerateStartCalls)

        assertFalse(coordinator.regenerateReply("assistant-2"))
        assertEquals(1, fake.regenerateStartCalls)
    }

    private fun coordinator(
        turn: RecordingTurnPort,
        runtime: LocalRuntimeStateStore = defaultRuntime(),
        eventLogFor: (String) -> LocalSessionEventLog = { error("首轮启动不得绕回持久事件日志入口") },
        enqueueSnapshot: (String) -> Boolean = { error("首轮启动不得写排队快照") },
        prepareDetachedSession: suspend (String, String?, Boolean) -> String = { _, preferred, _ ->
            preferred ?: "detached-test"
        },
        runDetached: suspend (String, String?, Long, Boolean) -> LocalWorkAutomationResult =
            { _, target, _, _ -> LocalWorkAutomationResult(requireNotNull(target), "ok") },
        prepareEditedTurn: (String, String) -> LocalWorkMessageEditPreparation = { _, _ ->
            LocalWorkMessageEditPreparation.Rejected(
                com.labteto.dshmobile.local.session.LocalUserMessageEditResult.HISTORY_UNAVAILABLE,
            )
        },
    ): LocalWorkExecutionCoordinator =
        LocalWorkExecutionCoordinator(
            workRunRegistry = LocalWorkRunRegistry(runtime),
            runtimeStateStore = runtime,
            eventLogFor = eventLogFor,
            enqueueSnapshot = enqueueSnapshot,
            startPreparedTurn = turn::startPrepared,
            startRegeneration = turn::startRegeneration,
            prepareEditedTurn = prepareEditedTurn,
            prepareDetachedSession = prepareDetachedSession,
            runDetached = runDetached,
        )

    private fun defaultRuntime(): LocalRuntimeStateStore =
        LocalRuntimeStateStore().also { runtime ->
            runtime.initialize(
                LocalHarnessState(
                    sessionId = "work-execution-test",
                    loading = false,
                    usageMode = LocalUsageMode.WORK,
                    modelState = LocalModelState(configured = true),
                ),
            )
        }

    private fun readyRuntimeForRegeneration(): LocalRuntimeStateStore =
        LocalRuntimeStateStore().also { runtime ->
            runtime.initialize(
                LocalHarnessState(
                    sessionId = "work-regenerate-test",
                    loading = false,
                    usageMode = LocalUsageMode.WORK,
                    modelState = LocalModelState(configured = true),
                    messages = listOf(
                        LocalHarnessMessage("user-1", "user", "任务", createdAt = 1L),
                        LocalHarnessMessage("assistant-1", "assistant", "结果", createdAt = 2L),
                    ),
                ),
            )
            runtime.foregroundRunHandle.modelHistory.append(
                buildJsonObject {
                    put("role", "assistant")
                    put("content", "结果")
                },
            )
        }

    private class RecordingTurnPort : LocalWorkTurnPort {
        var startCalls: Int = 0
        var failNextStart = false
        var regenerateStartCalls: Int = 0
        var lastPrepared: LocalPreparedSend? = null
        var lastRegenerateId: String? = null

        override fun startPrepared(
            prepared: LocalPreparedSend,
            sessionLease: LocalSessionRuntimeLease,
        ): Job {
            if (failNextStart) {
                sessionLease.close()
                throw IllegalStateException("run failed to start")
            }
            startCalls += 1
            lastPrepared = prepared
            sessionLease.close()
            return Job().also { it.complete() }
        }

        fun startRegeneration(messageId: String): Job {
            regenerateStartCalls += 1
            lastRegenerateId = messageId
            return Job().also { it.complete() }
        }
    }
}
