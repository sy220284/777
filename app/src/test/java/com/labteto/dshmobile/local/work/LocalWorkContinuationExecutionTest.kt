package com.labteto.dshmobile.local.work

import com.labteto.dshmobile.harness.agent.QueuedAgentInput
import com.labteto.dshmobile.harness.agent.QueuedAgentInputKind
import com.labteto.dshmobile.local.LocalHarnessState
import com.labteto.dshmobile.local.LocalModelException
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.agent.LocalForegroundAction
import com.labteto.dshmobile.local.agent.decodeLocalAgentInboxPending
import com.labteto.dshmobile.local.agent.encodeLocalAgentInboxEvent
import com.labteto.dshmobile.local.model.LocalModelAdmissionState
import com.labteto.dshmobile.local.runtime.LocalAgentRunHandle
import com.labteto.dshmobile.local.session.LOCAL_AGENT_INBOX_EVENT_TYPE
import com.labteto.dshmobile.local.session.LocalHarnessSession
import com.labteto.dshmobile.local.session.LocalSessionEventLog
import java.io.File
import kotlinx.coroutines.Job
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalWorkContinuationExecutionTest {
    @get:Rule val files = TemporaryFolder()

    private fun withBinding(block: (LocalWorkRunBinding) -> Unit) {
        val log = LocalSessionEventLog(File(files.newFolder(), "events.jsonl"), Json)
        val binding = LocalWorkRunBinding(
            sessionId = "test-session",
            initialState = LocalHarnessState(
                sessionId = "test-session",
                usageMode = LocalUsageMode.WORK,
            ).toLocalWorkRunState(),
            sessionBase = LocalHarnessSession(
                id = "test-session",
                usageMode = LocalUsageMode.WORK,
            ),
            runHandle = LocalAgentRunHandle(
                initialSessionId = "test-session", maxPendingInputs = 8,
            ),
            eventLog = log,
        )
        try {
            block(binding)
        } finally {
            log.close()
        }
    }

    private fun interruptedError() = LocalModelException(
        code = "ANTHROPIC_STREAM_INTERRUPTED_AFTER_ADMISSION",
        message = "连接在模型响应中断开",
        retryable = false,
        admissionState = LocalModelAdmissionState.ADMITTED,
        continuationEligible = true,
    )

    @Test fun recoverableModelFailureEnqueuesExactlyOneDurableContinuation() = withBinding { binding ->
        val checkpoint = binding.eventLog.append("turn/checkpoint", buildJsonObject {
            put("kind", "stream")
        })
        assertTrue(queueAutomaticWorkContinuation(
            binding, "run-1", interruptedError(), sourceMessageId = "user-1",
        ))
        val queue = binding.runHandle.pendingInputs.snapshot()
        assertEquals(1, queue.size)
        assertEquals(QueuedAgentInputKind.WORK_CONTINUATION, queue.single().kind)
        val continuation = requireNotNull(queue.single().continuation)
        assertEquals("run-1", continuation.sourceRunId)
        assertEquals(checkpoint.sequence, continuation.checkpointSequence)
        assertEquals("user-1", continuation.sourceMessageId)
        assertEquals(1, binding.automaticContinuationCount)
        assertNotNull(binding.eventLog.latest("turn/continuation-queued"))
        assertFalse(queueAutomaticWorkContinuation(
            binding, "run-1", interruptedError(), sourceMessageId = "user-1",
        ))
        assertEquals(1, binding.runHandle.pendingInputs.size())
    }

    @Test fun invalidToolArgumentsUseBoundedAndSpecificContinuation() = withBinding { binding ->
        binding.eventLog.append("turn/checkpoint", buildJsonObject { put("kind", "invalid-tool-arguments") })
        val failure = LocalModelException(
            code = "ANTHROPIC_TOOL_ARGUMENTS_INVALID",
            message = "tool_use 参数不是合法 JSON 对象",
            retryable = false,
            admissionState = LocalModelAdmissionState.ADMITTED,
            continuationEligible = true,
        )
        assertTrue(queueAutomaticWorkContinuation(binding, "run-invalid", failure, sourceMessageId = "user-invalid"))
        val queued = binding.runHandle.pendingInputs.snapshot().single()
        assertEquals(QueuedAgentInputKind.WORK_CONTINUATION, queued.kind)
        assertTrue(queued.content.contains("重新生成完整、可解析的 JSON 对象参数"))
        assertTrue(queued.content.contains("已完成的工具副作用不能重复执行"))
        assertEquals("ANTHROPIC_TOOL_ARGUMENTS_INVALID", queued.continuation?.failureCode)
        assertFalse(queueAutomaticWorkContinuation(binding, "run-invalid", failure))
    }

    @Test fun coldAndLiveTurnsBindTheSameContinuationAndClearItOnTheNextUserInput() = withBinding { binding ->
        val goal = LocalGoal("original", id = "goal", revision = 7L)
        val followUp = LocalWorkResumeCommand(
            sourceRunId = "parent", checkpointSequence = 5, failureCode = WORK_GOAL_PROGRESS_CONTINUATION,
            index = 3, sourceMessageId = "user-1", goalId = goal.id, goalRevision = goal.revision,
        ).toQueueInput(LocalForegroundAction.TASK)
        val encoded = encodeLocalAgentInboxEvent("queued", listOf(followUp))
        val replay = requireNotNull(decodeLocalAgentInboxPending(encoded)).single()
        for (input in listOf(replay, followUp)) {
            binding.bindQueuedTurn(input)
            assertEquals(followUp.continuation, binding.activeContinuation)
            assertEquals(LocalForegroundAction.TASK, binding.activeAction)
            assertEquals(3, binding.automaticContinuationCount)
            assertTrue(isCurrentWorkGoalContinuation(binding.activeContinuation, LocalWorkState(goal = goal)))
            assertFalse(isCurrentWorkGoalContinuation(binding.activeContinuation,
                LocalWorkState(goal = goal.copy(revision = 8L))))
            binding.bindQueuedTurn(QueuedAgentInput("new", id = "user-2"))
            assertEquals(null, binding.activeContinuation)
            assertEquals(LocalForegroundAction.REPLY, binding.activeAction)
            assertEquals(0, binding.automaticContinuationCount)
        }
    }

    @Test fun outputLimitResumeKeepsPriorFailureBudgetWithoutChargingAnotherFailure() = withBinding { binding ->
        val input = LocalWorkResumeCommand("run", 5, WORK_OUTPUT_LIMIT_CONTINUATION, 3, "source").toQueueInput()
        binding.bindQueuedTurn(input)
        assertEquals(2, binding.automaticContinuationCount)
        assertEquals(input.continuation, binding.activeContinuation)
    }

    @Test fun stoppedRunCannotQueueALateStreamOrOutputLimitContinuation() = withBinding { binding ->
        binding.eventLog.append("turn/checkpoint", buildJsonObject { put("kind", "stream") })
        val job = Job()
        binding.runHandle.job = job
        assertTrue(binding.requestCancel())
        for (limit in listOf(false, true)) {
            assertFalse(queueAutomaticWorkContinuation(binding, "stopped", interruptedError(),
                sourceMessageId = "user-1", outputLimitProgress = limit))
        }
        assertEquals(0, binding.runHandle.pendingInputs.size())
        assertEquals(0, binding.automaticContinuationCount)
        assertEquals(null, binding.eventLog.latest("turn/continuation-queued"))
        assertEquals(null, binding.eventLog.latest(LOCAL_AGENT_INBOX_EVENT_TYPE))
    }

    @Test fun nonContinuableFailureLeavesInboxUnchanged() = withBinding { binding ->
        val denied = LocalModelException(
            code = "AUTH_REJECTED",
            message = "授权失败",
            retryable = false,
            continuationEligible = false,
        )
        assertFalse(queueAutomaticWorkContinuation(binding, "run-1", denied))
        assertEquals(0, binding.runHandle.pendingInputs.size())
        assertEquals(0, binding.automaticContinuationCount)
        assertEquals(null, binding.eventLog.latest("turn/continuation-queued"))
    }
}
