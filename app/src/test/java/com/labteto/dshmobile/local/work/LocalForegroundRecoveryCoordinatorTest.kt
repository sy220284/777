package com.labteto.dshmobile.local.work

import com.labteto.dshmobile.harness.agent.AgentInputQueue
import com.labteto.dshmobile.harness.agent.QueuedAgentInput
import com.labteto.dshmobile.local.session.LOCAL_AGENT_INBOX_EVENT_TYPE
import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.model.routeFingerprint
import com.labteto.dshmobile.local.runtime.LocalAgentRunRouteIdentity
import com.labteto.dshmobile.local.runtime.LocalAgentRunCoordinator
import com.labteto.dshmobile.local.runtime.LocalAgentRunRecoveryDecision
import com.labteto.dshmobile.local.session.LocalSessionEventLog
import java.io.File
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalForegroundRecoveryCoordinatorTest {
    @get:Rule val temporary = TemporaryFolder()
    @Test fun blockedRecoveryIsArchivedOutsideExecutableInbox() = runTest {
        val log = LocalSessionEventLog(File(temporary.root, "events.jsonl"), Json)
        val queue = AgentInputQueue(4)
        queue.offer(QueuedAgentInput("old recovered input", id = "old"))
        try {
            val coordinator = LocalForegroundRecoveryCoordinator(LocalAgentRunCoordinator({ log })) { true }
            val result = coordinator.restore("s", LocalAgentRunRecoveryDecision("r", blockedReason = "unknown tool outcome"),
                emptyList(), queue, log)
            assertFalse(result.autoResumeAllowed)
            assertEquals(0, queue.size())
            val archived = log.latest(LOCAL_AGENT_INBOX_EVENT_TYPE)!!
            assertTrue(archived.data.toString().contains("old recovered input"))
            assertTrue(archived.data.toString().contains("recovery-blocked"))
        } finally { log.close() }
    }

    @Test fun missingRouteHoldsTheOriginalCheckpointWithoutDiscardingUnrelatedInputs() = runTest {
        val log = LocalSessionEventLog(File(temporary.root, "route.jsonl"), Json)
        try {
            val pending = AgentInputQueue(4)
            val unrelated = QueuedAgentInput("next", id = "user")
            pending.offer(unrelated)
            val coordinator = LocalForegroundRecoveryCoordinator(LocalAgentRunCoordinator({ log })) { true }
            val decision = LocalAgentRunRecoveryDecision("old",
                queuedInput = QueuedAgentInput("old", id = "run-recovery:old"))
            val result = coordinator.restore("s", decision, emptyList(), pending, log)
            assertFalse(result.autoResumeAllowed)
            assertNotNull(result.error)
            assertEquals(listOf(unrelated), pending.snapshot())
            assertNull(log.latest(LOCAL_AGENT_INBOX_EVENT_TYPE))
        } finally { log.close() }
    }

    @Test fun recoveryCommitFailureKeepsOriginalInboxAndDoesNotAdmitNewInput() = runTest {
        val blocked = temporary.newFolder("blocked")
        val eventFile = File(blocked, "events.jsonl")
        val log = LocalSessionEventLog(eventFile, Json)
        com.labteto.dshmobile.local.blockEventLogWritesAfterOpen(eventFile)
        val queue = AgentInputQueue(4)
        queue.offer(QueuedAgentInput("old", id = "old"))
        try {
            val coordinator = LocalForegroundRecoveryCoordinator(LocalAgentRunCoordinator({ log })) { true }
            val profile = LocalModelProfile("a", "deepseek-chat", "https://api.deepseek.com")
            val route = LocalAgentRunRouteIdentity(profile.id, "API_KEY", "CHAT_COMPLETIONS", null,
                profile.routeFingerprint(), profile.model, profile.baseUrl)
            assertTrue(runCatching {
                coordinator.restore("s", LocalAgentRunRecoveryDecision("r",
                    queuedInput = QueuedAgentInput("new", id = "run-recovery:r"), route = route),
                    listOf(profile), queue, log)
            }.isFailure)
            assertEquals(listOf("old"), queue.snapshot().map { it.id })
        } finally { log.close() }
    }
}
