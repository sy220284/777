package com.labteto.dshmobile.local.work

import com.labteto.dshmobile.harness.agent.AgentInputQueue
import com.labteto.dshmobile.harness.agent.QueuedAgentInput
import com.labteto.dshmobile.harness.agent.QueuedAgentInputKind
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.agent.LocalForegroundAction
import com.labteto.dshmobile.local.agent.decodeLocalAgentInboxPending
import com.labteto.dshmobile.local.agent.encodeLocalAgentInboxEvent
import com.labteto.dshmobile.local.agent.foregroundActionOf
import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.runtime.LOCAL_AGENT_RUN_CHECKPOINT_EVENT
import com.labteto.dshmobile.local.runtime.LocalAgentRunCoordinator
import com.labteto.dshmobile.local.session.LOCAL_AGENT_INBOX_EVENT_TYPE
import com.labteto.dshmobile.local.session.LocalSessionEventLog
import java.io.File
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalForegroundRecoveryCapacityTest {
    @get:Rule val temporary = TemporaryFolder()
    private val profile = LocalModelProfile("original", "deepseek-chat", "https://api.deepseek.com")
    private val path get() = File(temporary.root, "events.jsonl")

    private fun pending(size: Int) = List(size - 1) { index ->
        QueuedAgentInput(
            id = "message-$index", content = "body-$index", memoryInput = "original-$index",
            modelMessage = buildJsonObject {
                put("role", "user")
                put("content", "file-$index")
                put("attachment", "local-$index")
            },
        )
    } + QueuedAgentInput("note", id = "agent", memoryInput = "",
        kind = QueuedAgentInputKind.AGENT_MESSAGE,
        agentSource = buildJsonObject { put("agent_id", "a1") })

    private fun seed(inputs: List<QueuedAgentInput>, unknown: Boolean = false): String {
        val log = LocalSessionEventLog(path, Json)
        try {
            val run = LocalAgentRunCoordinator({ log }).start(
                "s", LocalUsageMode.WORK, profile.model, profile.baseUrl, routeProfile = profile,
                planMode = false, policy = LocalForegroundAction.TASK.policy,
                safeAutoApprovalEnabled = false, maxSteps = 8,
                input = "original task", memoryInput = "original memory",
            )
            log.append("turn/start", buildJsonObject { put("turn_id", run.runId) })
            if (unknown) {
                log.append("step/start", buildJsonObject { put("step", 1) })
                log.append("tool/call", buildJsonObject { put("id", "write"); put("execution_started", false) })
                log.append("tool/execution-started", buildJsonObject {
                    put("id", "write"); put("execution_id", "write-instance")
                })
            }
            log.append(LOCAL_AGENT_INBOX_EVENT_TYPE, encodeLocalAgentInboxEvent("queued", inputs))
            return "run-recovery:" + run.runId
        } finally { log.close() }
    }

    private suspend fun cold(
        profiles: List<LocalModelProfile> = listOf(profile),
        available: Boolean = true,
        check: (LocalForegroundRecoveryResult, AgentInputQueue, LocalSessionEventLog) -> Unit,
    ) {
        val log = LocalSessionEventLog(path, Json)
        try {
            val runs = LocalAgentRunCoordinator({ log })
            val repair = log.repairInterruptedTail(force = true)
            val queue = AgentInputQueue()
            fun fromDisk() = requireNotNull(decodeLocalAgentInboxPending(log.latest(LOCAL_AGENT_INBOX_EVENT_TYPE)!!.data))
            queue.restore(fromDisk())
            val decision = runs.recoveryDecision("s", repair, contextPolicy = LocalWorkRecoveryContextPolicy)
            val result = LocalForegroundRecoveryCoordinator(runs) { available }
                .restore("s", decision, profiles, queue, log)
            assertEquals(queue.snapshot(), fromDisk())
            check(result, queue, log)
        } finally { log.close() }
    }

    @Test fun fullOnTwoColdStartsRetainsFifoAndResumesOnceAfterAUserFreesOneSlot() = runTest {
        val inputs = pending(16)
        val recoveredId = seed(inputs)
        var checkpoint: Long? = null
        repeat(2) { attempt ->
            cold { result, queue, log ->
                assertFalse(result.autoResumeAllowed)
                assertNotNull(result.error)
                assertEquals(inputs, queue.snapshot())
                val current = log.latest(LOCAL_AGENT_RUN_CHECKPOINT_EVENT)!!
                if (attempt == 0) checkpoint = current.sequence else {
                    assertEquals(checkpoint, current.sequence)
                    assertTrue(queue.removeUserCommitted(inputs.first().id) { remaining ->
                        log.append(LOCAL_AGENT_INBOX_EVENT_TYPE,
                            encodeLocalAgentInboxEvent("removed", remaining, listOf(inputs.first())))
                    })
                }
            }
        }
        repeat(2) {
            cold { result, queue, _ ->
                assertTrue(result.autoResumeAllowed)
                assertEquals(profile, result.profile)
                val snapshot = queue.snapshot()
                assertEquals(inputs.drop(1), snapshot.filterNot { it.id == recoveredId })
                val resumed = snapshot.single { it.id == recoveredId }
                assertEquals("original memory", resumed.memoryInput)
                assertEquals(LocalForegroundAction.TASK, foregroundActionOf(resumed.modelMessage))
                assertEquals(resumed, snapshot[14])
            }
        }
    }

    @Test fun temporarilyMissingOriginalRouteRetainsItsTurnAcrossColdStarts() = runTest {
        val inputs = pending(3)
        val recoveredId = seed(inputs)
        var deferredSequence: Long? = null
        repeat(2) { attempt ->
            cold(profiles = if (attempt == 0) emptyList() else listOf(profile), available = false) { result, queue, log ->
                assertFalse(result.autoResumeAllowed)
                assertNotNull(result.error)
                assertEquals(inputs, queue.snapshot())
                val checkpoint = requireNotNull(log.latest(LOCAL_AGENT_RUN_CHECKPOINT_EVENT))
                if (attempt == 0) deferredSequence = checkpoint.sequence
                else assertEquals(deferredSequence, checkpoint.sequence)
            }
        }
        repeat(2) {
            cold { result, queue, _ ->
                assertTrue(result.autoResumeAllowed)
                assertEquals(profile, result.profile)
                val recovered = queue.snapshot().single { it.id == recoveredId }
                assertEquals("original memory", recovered.memoryInput)
                assertEquals(LocalForegroundAction.TASK, foregroundActionOf(recovered.modelMessage))
                assertEquals(inputs, queue.snapshot().filterNot { it.id == recoveredId })
            }
        }
    }

    @Test fun oneFreeSlotAllowsRecoveryWithoutDroppingMessages() = runTest {
        val inputs = pending(15)
        val recoveredId = seed(inputs)
        cold { result, queue, _ ->
            assertTrue(result.autoResumeAllowed)
            assertEquals(16, queue.size())
            assertEquals(inputs, queue.snapshot().filterNot { it.id == recoveredId })
        }
    }

    @Test fun aLateFullQueueResultCannotReviveATurnThatFinishedWhileLoading() = runTest {
        val inputs = pending(16)
        seed(inputs)
        val log = LocalSessionEventLog(path, Json)
        try {
            val runs = LocalAgentRunCoordinator({ log })
            val decision = requireNotNull(runs.recoveryDecision("s", log.repairInterruptedTail(force = true)))
            val before = log.latest(LOCAL_AGENT_RUN_CHECKPOINT_EVENT)!!.sequence
            log.append("turn/end", buildJsonObject { put("reason", "completed") })
            val queue = AgentInputQueue().apply { restore(inputs) }
            LocalForegroundRecoveryCoordinator(runs) { true }.restore("s", decision, listOf(profile), queue, log)
            assertEquals(before, log.latest(LOCAL_AGENT_RUN_CHECKPOINT_EVENT)!!.sequence)
            assertNull(runs.recoveryDecision("s", log.repairInterruptedTail(force = true)))
            assertEquals(inputs, queue.snapshot())
        } finally { log.close() }
    }

    @Test fun unknownEffectStillStopsReplayEvenWhenTheQueueIsFull() = runTest {
        val inputs = pending(16)
        seed(inputs, unknown = true)
        repeat(2) {
            cold { result, queue, log ->
                assertFalse(result.autoResumeAllowed)
                assertEquals(0, queue.size())
                val record = log.latest(LOCAL_AGENT_INBOX_EVENT_TYPE)!!.data
                assertEquals(JsonPrimitive("recovery-blocked"), record["action"])
                assertEquals(encodeLocalAgentInboxEvent("recovery-blocked", emptyList(), inputs), record)
                assertEquals(JsonPrimitive("RECOVERY_TOOL_EFFECT_UNKNOWN"),
                    log.latest(LOCAL_AGENT_RUN_CHECKPOINT_EVENT)!!.data["reason_code"])
            }
        }
    }
}
