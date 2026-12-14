package com.labteto.dshmobile.local.work

import com.labteto.dshmobile.harness.agent.AgentEvent
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.agent.LocalAgentRunPolicy
import com.labteto.dshmobile.local.runtime.LocalAgentRunCoordinator
import com.labteto.dshmobile.local.runtime.LocalAgentRunKind
import com.labteto.dshmobile.local.runtime.LocalHarnessBlockedException
import com.labteto.dshmobile.local.session.LocalSessionEventLog
import kotlinx.serialization.json.Json
import com.labteto.dshmobile.local.runtime.LocalAutomationTrigger
import com.labteto.dshmobile.local.runtime.LOCAL_AGENT_RUN_INPUT_EVENT
import com.labteto.dshmobile.local.runtime.LOCAL_AUTOMATION_RUN_CHECKPOINT_EVENT
import org.junit.Assert.*
import org.junit.Test

class LocalWorkAutomationRecoveryTest {
    @Test fun legacyCompletedAnswerCannotSettleAnUnprovenTrigger() = withLog { log, coordinator ->
        val run = coordinator.start(
            sessionId = "s", usageMode = LocalUsageMode.WORK, model = "m", baseUrl = "example",
            planMode = false, policy = LocalAgentRunPolicy(toolsEnabled = true, allowToolExecution = true),
            safeAutoApprovalEnabled = false, maxSteps = 4, input = "同文", memoryInput = "同文",
            kind = LocalAgentRunKind.AUTOMATION,
        )
        coordinator.recordEvent(run, AgentEvent.TurnCompleted(run.runId, 1, "上次结果"))
        val recovered = runCatching {
            prepareWorkAutomationRecovery("同文", "s", log, emptyList(), coordinator)
        }
        assertTrue("不能认领上一次的结果：$recovered", recovered.exceptionOrNull() is LocalHarnessBlockedException)
    }

    @Test fun nextAdmissionAfterRunningMarkerDoesNotInheritPreviousAnswer() = withLog { log, coordinator ->
        val first = LocalAutomationTrigger("task", 3L, "first")
        finish(log, coordinator, first)
        listOf(first.copy(executionId = "next"), first.copy(generation = 4L), first.copy(taskId = "other")).forEach {
            val next = prepareWorkAutomationRecovery("同文", "s", log, emptyList(), coordinator, trigger = it)
            assertEquals("同文", next.executionTask)
            assertNull(next.completedOutput)
        }
        repeat(2) {
            val same = prepareWorkAutomationRecovery("同文", "s", log, emptyList(), coordinator, trigger = first)
            assertEquals("上次结果", same.completedOutput)
        }
        finish(log, coordinator, first.copy(executionId = "next"))
        assertThrows(LocalHarnessBlockedException::class.java) {
            prepareWorkAutomationRecovery("同文", "s", log, emptyList(), coordinator, trigger = first)
        }
    }

    @Test fun mismatchedInputOrMissingEvidenceCannotPublishOrReplay() = withLog { log, coordinator ->
        val trigger = LocalAutomationTrigger("task", 3L, "id")
        finish(log, coordinator, trigger)
        val checkpoint = requireNotNull(log.latest(LOCAL_AUTOMATION_RUN_CHECKPOINT_EVENT))
        log.append(LOCAL_AUTOMATION_RUN_CHECKPOINT_EVENT, kotlinx.serialization.json.JsonObject(
            checkpoint.data + ("run_id" to kotlinx.serialization.json.JsonPrimitive("unknown")),
        ))
        assertThrows(LocalHarnessBlockedException::class.java) {
            prepareWorkAutomationRecovery("同文", "s", log, emptyList(), coordinator, trigger = trigger)
        }
    }

    private fun finish(log: LocalSessionEventLog, coordinator: LocalAgentRunCoordinator, trigger: LocalAutomationTrigger) {
        val run = coordinator.start(
            sessionId = "s", usageMode = LocalUsageMode.WORK, model = "m", baseUrl = "example",
            planMode = false, policy = LocalAgentRunPolicy(toolsEnabled = true, allowToolExecution = true),
            safeAutoApprovalEnabled = false, maxSteps = 4, input = "同文", memoryInput = "同文",
            kind = LocalAgentRunKind.AUTOMATION, automationProvenance = trigger.provenance,
        )
        coordinator.recordEvent(run, AgentEvent.TurnCompleted(run.runId, 1, "上次结果"))
        assertEquals(trigger.provenance, log.latest(LOCAL_AGENT_RUN_INPUT_EVENT)?.data?.get("automation_trigger"))
        assertEquals(trigger.provenance, log.latest(LOCAL_AUTOMATION_RUN_CHECKPOINT_EVENT)?.data?.get("automation_trigger"))
    }

    private fun withLog(block: (LocalSessionEventLog, LocalAgentRunCoordinator) -> Unit) {
        val root = kotlin.io.path.createTempDirectory("automation-recovery-").toFile()
        try {
            val log = LocalSessionEventLog(root.resolve("s.jsonl"), Json)
            block(log, LocalAgentRunCoordinator(eventLogFor = { log }))
        } finally { root.deleteRecursively() }
    }
}
