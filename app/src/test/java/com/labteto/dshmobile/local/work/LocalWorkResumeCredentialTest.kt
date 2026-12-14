package com.labteto.dshmobile.local.work

import com.labteto.dshmobile.harness.agent.AgentInputQueue
import com.labteto.dshmobile.harness.agent.QueuedAgentInput
import com.labteto.dshmobile.harness.agent.QueuedAgentInputKind
import com.labteto.dshmobile.local.LocalHarnessState
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.agent.LocalForegroundAction
import com.labteto.dshmobile.local.agent.decodeLocalAgentInboxPending
import com.labteto.dshmobile.local.agent.encodeLocalAgentInboxEvent
import com.labteto.dshmobile.local.handoffForegroundSessionLease
import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.model.LocalModelSelectionState
import com.labteto.dshmobile.local.model.LocalModelState
import com.labteto.dshmobile.local.model.recordLocalModelSelection
import com.labteto.dshmobile.local.runtime.LOCAL_AGENT_RUN_CHECKPOINT_EVENT
import com.labteto.dshmobile.local.runtime.LocalAgentRunCoordinator
import com.labteto.dshmobile.local.runtime.LocalAgentRunHandle
import com.labteto.dshmobile.local.runtime.LocalRuntimeStateStore
import com.labteto.dshmobile.local.runtime.LocalSessionRuntimeKind
import com.labteto.dshmobile.local.runtime.LocalSessionRuntimeRegistry
import com.labteto.dshmobile.local.session.LOCAL_AGENT_INBOX_EVENT_TYPE
import com.labteto.dshmobile.local.session.LocalHarnessSession
import com.labteto.dshmobile.local.session.LocalSessionEventLog
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalWorkResumeCredentialTest {
    @get:Rule val temporary = TemporaryFolder()
    private val session = "resume-test"
    private val a = LocalModelProfile("a", "original", "https://model.invalid", credentialBinding = "revision-a")
    private val b = LocalModelProfile("b", "visible", "https://model.invalid")
    private fun visible(saved: LocalModelProfile = a) =
        LocalModelState(true, b.model, b.baseUrl, LocalModelSelectionState(listOf(saved, b), b.id))

    private inner class Fixture : AutoCloseable {
        val runtime = LocalRuntimeStateStore()
        val registry = LocalWorkRunRegistry(runtime)
        val original = Job()
        val file = File(temporary.root, "resume.events.jsonl")
        val log = LocalSessionEventLog(file, Json, sessionId = session)
        val active: LocalWorkRunBinding
        val pending: List<QueuedAgentInput>
        val checkpoint: Long
        val inboxSequence: Long
        init {
            val state = LocalHarnessState(loading = false, sessionId = session, usageMode = LocalUsageMode.WORK,
                modelState = visible())
            runtime.initialize(state)
            active = LocalWorkRunBinding(
                sessionId = session, initialState = state.toLocalWorkRunState(),
                sessionBase = LocalHarnessSession(id = session, usageMode = LocalUsageMode.WORK),
                runHandle = LocalAgentRunHandle(initialSessionId = session, maxPendingInputs = 8),
                eventLog = log,
            )
            val run = LocalAgentRunCoordinator({ log }).start(
                session, LocalUsageMode.WORK, a.model, a.baseUrl, a,
                planMode = false, policy = LocalForegroundAction.TASK.policy, safeAutoApprovalEnabled = false,
                maxSteps = 8, input = "first", memoryInput = "first",
            )
            checkpoint = requireNotNull(log.latest(LOCAL_AGENT_RUN_CHECKPOINT_EVENT)).sequence
            val waiting = LocalWorkResumeCommand(run.runId, checkpoint,
                WORK_OUTPUT_LIMIT_CONTINUATION, 1, "initial").toQueueInput(LocalForegroundAction.TASK)
            log.recordLocalModelSelection(b.id)
            pending = listOf(waiting, QueuedAgentInput("later", memoryInput = "", id = "agent",
                kind = QueuedAgentInputKind.AGENT_MESSAGE, agentSource = buildJsonObject { put("id", "worker") }))
            active.runHandle.pendingInputs.restore(pending)
            inboxSequence = log.append(LOCAL_AGENT_INBOX_EVENT_TYPE,
                encodeLocalAgentInboxEvent("work-continuation-queued", pending, pending)).sequence
            active.runHandle.job = original
            registry.attach(active)
        }

        fun assertUnconsumed() {
            assertNull(registry[session])
            assertEquals(pending, runtime.foregroundRunHandle.pendingInputs.snapshot())
            assertEquals(inboxSequence, log.latest(LOCAL_AGENT_INBOX_EVENT_TYPE)?.sequence)
            assertEquals(checkpoint, log.latest(LOCAL_AGENT_RUN_CHECKPOINT_EVENT)?.sequence)
        }

        override fun close() {
            original.cancel()
            registry.detach(active)
            log.close()
        }
    }

    @Test fun queuedContinuationCannotDepartWithoutProofForItsOwnAvailableProfile() = runTest {
        val f = Fixture()
        f.use {
            var starts = 0
            val next = f.registry.finishTurn(f.active, f.original, hasCredential = { profile ->
                assertFalse(Thread.holdsLock(f.runtime.foregroundRunHandle.lock))
                assertEquals(a, profile)
                profile == b
            }) { _, _ -> starts++; Job() }
            assertEquals(0, starts)
            assertNull(next)
            f.assertUnconsumed()
            assertTrue(f.runtime.state.value.error.orEmpty().contains("模型"))
        }

        val reopened = LocalSessionEventLog(f.file, Json, sessionId = session)
        try {
            val queue = AgentInputQueue()
            val last = requireNotNull(reopened.latest(LOCAL_AGENT_INBOX_EVENT_TYPE))
            queue.restore(requireNotNull(decodeLocalAgentInboxPending(last.data)))
            assertEquals(f.pending, queue.snapshot())
            suspend fun claim(available: Boolean) = LocalWorkResumeAdmission.check({ profile ->
                assertEquals(a, profile)
                available
            }) { check -> queue.claimNextWorkTurn(session, reopened, f.active.state.value.work, visible(), check) }
            assertTrue(runCatching { claim(false) }.exceptionOrNull() is LocalResumeRouteUnavailable)
            assertEquals(f.pending, queue.snapshot())
            val resumed = requireNotNull(claim(true))
            assertEquals(f.pending.first(), resumed.input)
            assertEquals(a, resumed.model.modelSelection.activeProfile)
            assertEquals(listOf(f.pending.last()), queue.snapshot())
            val fresh = QueuedAgentInput("new", id = "new")
            queue.offer(fresh)
            val next = requireNotNull(claim(false))
            assertEquals(fresh, next.input)
            assertEquals(b, next.model.modelSelection.activeProfile)
            assertEquals(listOf(f.pending.last()), queue.snapshot())
        } finally { reopened.close() }
    }

    @Test fun suspendedLookupCannotApproveAChangedOriginalBinding() = runTest {
        Fixture().use { f ->
            val checking = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val finishing = launch {
                assertNull(f.registry.finishTurn(f.active, f.original, hasCredential = {
                    assertEquals(a, it)
                    checking.complete(Unit)
                    release.await()
                    true
                }) { _, _ -> error("changed binding must wait") })
            }
            checking.await()
            synchronized(f.runtime.foregroundRunHandle.lock) {
                f.active.state.value = f.active.state.value.copy(
                    modelState = visible(a.copy(credentialBinding = "revision-b")),
                )
            }
            release.complete(Unit)
            finishing.join()
            f.assertUnconsumed()
        }
    }

    @Test fun cancelledLookupReleasesTheFinishedOwnerWithoutLosingAnyQueuedInput() = runTest {
        Fixture().use { f ->
            val checking = CompletableDeferred<Unit>()
            val finishing = launch {
                f.registry.finishTurn(f.active, f.original, hasCredential = {
                    checking.complete(Unit)
                    awaitCancellation()
                }) { _, _ -> error("cancelled") }
            }
            checking.await()
            finishing.cancelAndJoin()
            f.assertUnconsumed()
        }
    }

    @Test fun aReplacementHeadCannotReuseThePreviousAvailabilityCheck() = runTest {
        Fixture().use { f ->
            val checking = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val queue = AgentInputQueue().apply { restore(f.pending) }
            val claim = launch {
                val failure = runCatching {
                    LocalWorkResumeAdmission.check({
                        checking.complete(Unit)
                        release.await()
                        true
                    }) { admission ->
                        queue.claimNextWorkTurn(session, f.log, f.active.state.value.work, visible(), admission)
                    }
                }.exceptionOrNull()
                assertTrue(failure is LocalResumeRouteUnavailable)
            }
            checking.await()
            val updated = listOf(f.pending.first().copy(id = "replacement"), f.pending.last())
            queue.drain()
            queue.restore(updated)
            release.complete(Unit)
            claim.join()
            assertEquals(updated, queue.snapshot())
            assertEquals(f.inboxSequence, f.log.latest(LOCAL_AGENT_INBOX_EVENT_TYPE)?.sequence)
        }
    }

    @Test fun coldAdmissionReleasesItsLeaseBeforeCheckingAndPreservesTheInboxOnCancellation() = runTest {
        Fixture().use { f ->
            val checking = CompletableDeferred<Unit>()
            val queue = AgentInputQueue().apply { restore(f.pending) }
            val wake = launch {
                LocalWorkResumeAdmission.check({
                    checking.complete(Unit)
                    awaitCancellation()
                }) { admission ->
                    val lease = requireNotNull(LocalSessionRuntimeRegistry.tryAcquire(
                        session, LocalSessionRuntimeKind.FOREGROUND,
                    ))
                    handoffForegroundSessionLease(lease) {
                        queue.claimNextWorkTurn(session, f.log, f.active.state.value.work, visible(), admission)
                            ?.let { error("must not start") }
                    }
                }
            }
            checking.await()
            val maintenance = requireNotNull(LocalSessionRuntimeRegistry.tryAcquire(
                session, LocalSessionRuntimeKind.MAINTENANCE,
            ))
            try { wake.cancelAndJoin() } finally { maintenance.close() }
            assertEquals(f.pending, queue.snapshot())
            assertEquals(f.inboxSequence, f.log.latest(LOCAL_AGENT_INBOX_EVENT_TYPE)?.sequence)
            assertEquals(f.checkpoint, f.log.latest(LOCAL_AGENT_RUN_CHECKPOINT_EVENT)?.sequence)
        }
    }

    @Test fun unreadableAvailabilityIsNotAReasonToRerouteOrPublishTheException() = runTest {
        Fixture().use { f ->
            val marker = "synthetic-lookup-failure"
            assertNull(f.registry.finishTurn(f.active, f.original, hasCredential = { error(marker) }) { _, _ ->
                error("unavailable")
            })
            f.assertUnconsumed()
            assertFalse(marker in f.runtime.state.value.error.orEmpty())
            assertFalse(marker in f.file.readText())
        }
    }
}
