package com.labteto.dshmobile.harness.jobs

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class JobActivationEvidenceTest {
    @Test fun queuedRunningStatusDoesNotProveExecutionAndResumeGetsNewEvidence() = runTest {
        val jobs = HarnessJobManager(scope = backgroundScope, onChanged = {})
        val start = jobs.startPersistentResult(
            label = "子代理：activation", resumeKind = "subagent_readonly", resumePayload = "{}",
            ownerId = "session", continuable = true,
        ) { _, _ -> awaitCancellation() }
        val id = requireNotNull(start.id)
        fun registration() = jobs.agentRegistrations("session").single()
        assertEquals("running", registration().info.status)
        assertFalse(registration().executionActive)
        assertEquals(0L, registration().runtimeActivation)
        runCurrent()
        assertTrue(registration().executionActive)
        assertEquals(1L, registration().runtimeActivation)
        jobs.interruptContinuableAgent(id, "session")
        runCurrent()
        assertFalse(registration().executionActive)
        jobs.resumePersistent(id, "session") { _, _ -> awaitCancellation() }
        assertFalse(registration().executionActive)
        assertEquals(1L, registration().runtimeActivation)
        runCurrent()
        assertTrue(registration().executionActive)
        assertEquals(2L, registration().runtimeActivation)
        jobs.kill(id, "session")
    }

    @Test fun reviewedBatchCannotStopANewerActivationOrAJustStartedPeer() = runTest {
        val jobs = HarnessJobManager(scope = backgroundScope, onChanged = {})
        val owner = "team"
        fun start(who: String) = requireNotNull(jobs.startPersistentResult(
            label = "子代理：" + who, resumeKind = "subagent_readonly", resumePayload = "{}",
            ownerId = owner, continuable = true,
        ) { _, _ -> awaitCancellation() }.id)
        val first = start("a")
        runCurrent()
        fun active(id: String) = jobs.infos().single { it.id == id }
        val old = requireNotNull(active(first).runtimeActivation)
        val peer = start("b")
        runCurrent()
        val all = setOf(first, peer)
        val oneOnly = ReviewedAgentInterrupt(all, mapOf(first to old))
        assertTrue(runCatching { jobs.interruptContinuableAgents(setOf(first), owner, oneOnly) }.isFailure)
        assertEquals(listOf("running", "running"), jobs.infos().map { it.status })

        jobs.interruptContinuableAgent(first, owner)
        jobs.interruptContinuableAgent(peer, owner)
        runCurrent()
        jobs.resumePersistent(first, owner) { _, _ -> awaitCancellation() }
        runCurrent()
        val generation = requireNotNull(active(first).runtimeActivation)
        assertTrue(generation > old)
        assertTrue(runCatching { jobs.interruptContinuableAgents(setOf(first), owner, oneOnly) }.isFailure)
        assertEquals("running", active(first).status)

        val current = ReviewedAgentInterrupt(all, mapOf(first to generation))
        jobs.interruptContinuableAgents(setOf(first), owner, current)
        assertEquals("interrupted", active(first).status)
        assertEquals("interrupted", active(peer).status)
        assertTrue(runCatching { jobs.interruptContinuableAgents(setOf(first), owner, current) }.isFailure)
    }

    @Test fun restoredRunningSnapshotNeverInventsRuntimeEvidence() = runTest {
        val jobs = HarnessJobManager(scope = backgroundScope, onChanged = {}, initialSnapshots = listOf(
            JobSnapshot(id = "old", label = "子代理：old", status = "running", ownerId = "session",
                resumeKind = "subagent_readonly", resumePayload = "{}", continuable = true),
        ))
        val restored = jobs.agentRegistrations("session").single()
        assertFalse(restored.executionActive)
        assertEquals(0L, restored.runtimeActivation)
        assertEquals("interrupted", restored.info.status)
    }
}
