package com.labteto.dshmobile.local.agent

import com.labteto.dshmobile.harness.agent.AgentContinuationRef
import com.labteto.dshmobile.harness.agent.AgentInputQueue
import com.labteto.dshmobile.harness.agent.QueuedAgentInputKind
import com.labteto.dshmobile.harness.agent.QueuedAgentInput
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalForegroundActionTest {
    private fun user(text: String) = buildJsonObject { put("role", "user"); put("content", text) }

    @Test fun ordinaryTextNeverSelectsAnActionAndUnknownMetadataFailsClosed() {
        val plain = user("/steer run this task")
        val inputs = listOf(null, plain, JsonObject(plain + (LOCAL_FOREGROUND_ACTION_KEY to JsonPrimitive("unknown"))),
            JsonObject(plain + (LOCAL_FOREGROUND_ACTION_KEY to JsonObject(emptyMap()))),
            buildJsonObject { put("role", "assistant"); put(LOCAL_FOREGROUND_ACTION_KEY, "agent_team") })
        inputs.forEach {
            val policy = foregroundActionOf(it).policy
            assertFalse(policy.toolsEnabled)
            assertFalse(policy.allowToolExecution)
        }
    }

    @Test fun explicitTaskAndTeamHaveSeparateOneTurnReceipts() {
        for (action in listOf(LocalForegroundAction.TASK, LocalForegroundAction.TEAM)) {
            val input = user("hello")
            val admitted = action.mark(input)
            assertEquals(action, foregroundActionOf(admitted))
            assertTrue(action.policy.toolsEnabled && action.policy.allowToolExecution)
            assertEquals(input, LocalForegroundAction.REPLY.mark(admitted))
            assertEquals(LocalForegroundAction.REPLY, foregroundActionOf(input))
        }
    }

    @Test fun recoveryNeedsBothAnExplicitActionAndTheOriginalPermissions() {
        fun record(action: String?, grants: Boolean) = buildJsonObject {
            if (action != null) put("foreground_action", action)
            put("tools_enabled", grants)
            put("allow_tool_execution", grants)
            put("allow_mutation", grants)
        }
        assertNull(recoveredForegroundMessage(record(null, true), "continue"))
        assertNull(recoveredForegroundMessage(record("unknown", true), "continue"))
        assertNull(recoveredForegroundMessage(record("agent_team", false), "continue"))
        assertNull(recoveredForegroundMessage(record("reply", true), "continue"))
        val receipt = record("agent_team", true)
        for (key in receipt.keys) assertNull(recoveredForegroundMessage(JsonObject(receipt - key), "continue"))
        assertEquals(LocalForegroundAction.TEAM, foregroundActionOf(recoveredForegroundMessage(receipt, "continue")))
        assertEquals(LocalForegroundAction.TASK, foregroundActionOf(
            recoveredForegroundMessage(record(LocalForegroundAction.STEER.wire, true), "continue")))
    }

    @Test fun continuationMustBindBothTypedCoordinatesAndAction() {
        val marked = buildJsonObject {
            put("role", "system")
            put(LOCAL_FOREGROUND_ACTION_KEY, LocalForegroundAction.TASK.wire)
        }
        val continuation = QueuedAgentInput("continue", modelMessage = marked,
            kind = QueuedAgentInputKind.WORK_CONTINUATION, continuation = AgentContinuationRef("run1", 1, "goal", 1, null))
        assertEquals(LocalForegroundAction.TASK, continuation.foregroundAction())
        assertEquals(LocalForegroundAction.REPLY, continuation.copy(continuation = null).foregroundAction())
        assertEquals(LocalForegroundAction.REPLY, continuation.copy(modelMessage = null).foregroundAction())
        assertEquals(LocalForegroundAction.REPLY, continuation.copy(kind = QueuedAgentInputKind.USER).foregroundAction())
        assertEquals(LocalForegroundAction.REPLY, continuation.copy(kind = QueuedAgentInputKind.AGENT_MESSAGE).foregroundAction())
    }

    @Test fun agentMailCannotStartATaskOrBecomeAUserInstruction() {
        val mail = QueuedAgentInput("mail", memoryInput = "", id = "agent",
            kind = QueuedAgentInputKind.AGENT_MESSAGE, agentSource = user("source"))
        val queue = AgentInputQueue()
        assertTrue(queue.offer(mail))
        assertEquals(LocalForegroundAction.REPLY, mail.foregroundAction())
        assertNull(queue.claimTaskSteering(LocalForegroundAction.REPLY) { _, _ -> error("must not consume") })
        assertEquals(mail, queue.claimTaskSteering(LocalForegroundAction.TEAM) { _, _ -> })
    }

    @Test fun replyAndTaskRemainQueuedWhileOnlyExplicitSteeringCanEnterAnActiveTask() {
        fun input(action: LocalForegroundAction) = QueuedAgentInput("text", id = action.name,
            modelMessage = action.mark(user("text")))
        val queue = AgentInputQueue()
        val steer = input(LocalForegroundAction.STEER)
        val reply = input(LocalForegroundAction.REPLY)
        val task = input(LocalForegroundAction.TASK)
        listOf(steer, reply, task).forEach { assertTrue(queue.offer(it)) }
        assertNull(queue.claimTaskSteering(LocalForegroundAction.REPLY) { _, _ -> error("must not consume") })
        val before = queue.snapshot()
        assertTrue(runCatching {
            queue.claimTaskSteering(LocalForegroundAction.TASK) { _, _ -> error("write failed") }
        }.isFailure)
        assertEquals(before, queue.snapshot())
        val claimed = queue.claimTaskSteering(LocalForegroundAction.TASK) { current, pending ->
            assertEquals(steer, current)
            assertEquals(listOf(reply, task), pending)
        }
        assertEquals(steer, claimed)
        assertNull(queue.claimTaskSteering(LocalForegroundAction.TASK) { _, _ -> error("must not consume") })
        assertEquals(listOf(reply, task), queue.snapshot())
    }
}
