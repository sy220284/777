package com.labteto.dshmobile.local

import com.labteto.dshmobile.local.interaction.LOCAL_QUESTION_CANCELLED_RESPONSE
import com.labteto.dshmobile.local.interaction.LocalApproval
import com.labteto.dshmobile.local.interaction.LocalInteractionCoordinator
import com.labteto.dshmobile.local.interaction.LocalInteractionStatePort
import com.labteto.dshmobile.local.interaction.LocalQuestion
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalInteractionCoordinatorTest {
    private class TestState : LocalInteractionStatePort {
        var approval: LocalApproval? = null
        var question: LocalQuestion? = null
        var deviceLease: Boolean = false
        var failApprovalPublish = false
        var failQuestionPublish = false
        var onApprovalPublish: (() -> Unit)? = null

        override fun pendingQuestion() = question
        override fun pendingApproval(): LocalApproval? = approval
        override fun setPendingApproval(approval: LocalApproval?) {
            onApprovalPublish?.invoke()
            this.approval = approval
            if (failApprovalPublish) throw IllegalStateException("UI projection failed")
        }
        override fun clearPendingApproval(requestId: String) { if (approval?.requestId == requestId) approval = null }
        override fun setPendingQuestion(question: LocalQuestion?) {
            this.question = question
            if (failQuestionPublish) throw IllegalStateException("UI projection failed")
        }
        override fun clearPendingQuestion(requestId: String) { if (question?.requestId == requestId) question = null }
        override fun clearPendingInteractions() { approval = null; question = null }
        override fun deviceApprovalLeaseEnabled(): Boolean = deviceLease
        override fun setDeviceApprovalLease(enabled: Boolean) { deviceLease = enabled }
    }

    @Test
    fun failedUiPublicationDoesNotStrandApprovalOrQuestionWaiters() = runTest {
        val state = TestState()
        val coordinator = LocalInteractionCoordinator(state)
        state.failApprovalPublish = true
        assertTrue(runCatching {
            coordinator.awaitApproval(LocalApproval("a", "write", "write", "{}", "workspace_write"))
        }.isFailure)
        assertNull(state.approval)
        assertNull(coordinator.pendingApprovalForUi())
        state.failApprovalPublish = false
        val approval = async {
            coordinator.awaitApproval(LocalApproval("b", "write", "write", "{}", "workspace_write"))
        }
        runCurrent()
        assertTrue(coordinator.answerApprovalFromUi(
            requireNotNull(coordinator.pendingApprovalForUi()?.requestId), true))
        assertTrue(approval.await())

        state.failQuestionPublish = true
        assertTrue(runCatching {
            coordinator.awaitQuestion(LocalQuestion("q", "continue?"))
        }.isFailure)
        assertNull(state.question)
        assertNull(coordinator.pendingQuestionForUi())
        state.failQuestionPublish = false
        val question = async { coordinator.awaitQuestion(LocalQuestion("next", "continue?")) }
        runCurrent()
        assertTrue(coordinator.answerQuestionFromUi(
            requireNotNull(coordinator.pendingQuestionForUi()?.requestId), "continue"))
        assertEquals("continue", question.await())
    }

    @Test
    fun cancellationDuringApprovalPublicationCannotResurrectStaleUiDecision() = runTest {
        val state = TestState()
        val coordinator = LocalInteractionCoordinator(state)
        state.onApprovalPublish = { coordinator.cancelAll() }
        val result = runCatching {
            coordinator.awaitApproval(LocalApproval("race", "write", "write", "{}", "workspace_write"))
        }
        assertTrue(result.isFailure)
        assertNull(state.approval)
        assertNull(coordinator.pendingApprovalForUi())
        state.onApprovalPublish = null
        val replacement = async {
            coordinator.awaitApproval(LocalApproval("new", "write", "write", "{}", "workspace_write"))
        }
        runCurrent()
        assertTrue(coordinator.answerApprovalFromUi(
            requireNotNull(coordinator.pendingApprovalForUi()?.requestId), true))
        assertTrue(replacement.await())
    }

    @Test fun lateQuestionCleanupDoesNotClearAnotherWaiterWithTheSameCallId() = runTest {
        val state = TestState()
        val coordinator = LocalInteractionCoordinator(state)
        val pending = LocalQuestion("reused", "第一问")
        val first = async { coordinator.awaitQuestion(pending) }
        runCurrent()
        val issued = requireNotNull(state.question?.requestId)
        assertTrue(coordinator.answerQuestionFromUi(issued, "first"))
        val replacement = pending.copy(question = "下一问", requestId = "separate-waiter")
        state.question = replacement
        assertEquals("first", first.await())
        assertEquals(replacement, state.question)
    }

    @Test fun reusedQuestionCallIdDoesNotReuseUiAnswerAuthority() = runTest {
        val state = TestState()
        val coordinator = LocalInteractionCoordinator(state)
        val modelQuestion = LocalQuestion("same-call", "Continue?", requestId = "untrusted")
        val first = async { coordinator.awaitQuestion(modelQuestion) }
        runCurrent()
        val firstId = requireNotNull(coordinator.pendingQuestionForUi()?.requestId)
        assertFalse(firstId == "untrusted")
        assertTrue(coordinator.answerQuestionFromUi(firstId, "first"))
        assertFalse(coordinator.answerQuestionFromUi(firstId, "replay"))
        assertEquals("first", first.await())
        val second = async { coordinator.awaitQuestion(modelQuestion) }
        runCurrent()
        val secondId = requireNotNull(coordinator.pendingQuestionForUi()?.requestId)
        assertFalse(firstId == secondId)
        assertFalse(coordinator.answerQuestionFromUi(firstId, "stale"))
        assertTrue(coordinator.answerQuestionFromUi(secondId, null))
        assertEquals(LOCAL_QUESTION_CANCELLED_RESPONSE, second.await())
    }

    @Test
    fun reusedModelCallIdCannotReuseUiApprovalAuthority() = runTest {
        val state = TestState()
        val coordinator = LocalInteractionCoordinator(state)
        val approval = LocalApproval("same-model-id", "write", "write", "{}", "workspace_write", requestId = "untrusted-id")
        val first = async { coordinator.awaitApproval(approval) }
        runCurrent()
        val firstId = requireNotNull(coordinator.pendingApprovalForUi()?.requestId)
        assertFalse(coordinator.answerApprovalFromUi("untrusted-id", true))
        assertTrue(coordinator.answerApprovalFromUi(firstId, true))
        assertTrue(first.await())
        val second = async { coordinator.awaitApproval(approval) }
        runCurrent()
        assertFalse(coordinator.answerApprovalFromUi(firstId, true))
        assertFalse(second.isCompleted)
        assertEquals(approval.copy(requestId = null), state.approval?.copy(requestId = null))
        val secondId = requireNotNull(coordinator.pendingApprovalForUi()?.requestId)
        assertTrue(coordinator.answerApprovalFromUi(secondId, false))
        assertFalse(second.await())
        assertNull(coordinator.pendingApprovalForUi())
    }

    @Test
    fun staleApprovalIdCannotResolveCurrentInteraction() = runTest {
        val state = TestState()
        val coordinator = LocalInteractionCoordinator(state)
        val approval = LocalApproval(
            callId = "approval-1",
            toolName = "write",
            summary = "write",
            arguments = "{}",
            access = "workspace_write",
        )

        val result = async { coordinator.awaitApproval(approval) }
        runCurrent()

        assertEquals("approval-1", state.approval?.callId)
        assertFalse(coordinator.answerApprovalFromUi("stale-id", true))
        assertFalse(coordinator.answerApprovalFromUi("approval-1", true))
        assertTrue(coordinator.answerApprovalFromUi(requireNotNull(state.approval?.requestId), true))
        assertTrue(result.await())
        assertNull(state.approval)
    }

    @Test
    fun concurrentInteractionsAreSerializedInsteadOfOverwritingState() = runTest {
        val state = TestState()
        val coordinator = LocalInteractionCoordinator(state)
        val first = LocalApproval(
            callId = "first",
            toolName = "write",
            summary = "first",
            arguments = "{}",
            access = "workspace_write",
        )
        val second = LocalQuestion("second", "继续吗？")

        val approval = async { coordinator.awaitApproval(first) }
        runCurrent()
        val question = async { coordinator.awaitQuestion(second) }
        runCurrent()

        assertEquals("first", state.approval?.callId)
        assertNull(state.question)

        assertTrue(coordinator.answerApprovalFromUi(requireNotNull(state.approval?.requestId), true))
        assertTrue(approval.await())
        runCurrent()

        assertEquals("second", state.question?.callId)
        assertTrue(coordinator.answerQuestionFromUi(requireNotNull(state.question?.requestId), "继续"))
        assertEquals("继续", question.await())
        assertNull(state.question)
    }

    @Test
    fun cancelAllInvalidatesInteractionsAlreadyQueuedBehindCurrentOne() = runTest {
        val state = TestState()
        val coordinator = LocalInteractionCoordinator(state)
        val approval = async {
            coordinator.awaitApproval(
                LocalApproval(
                    callId = "approval",
                    toolName = "write",
                    summary = "write",
                    arguments = "{}",
                    access = "workspace_write",
                ),
            )
        }
        runCurrent()
        val queuedQuestion = async {
            runCatching {
                coordinator.awaitQuestion(LocalQuestion("queued", "继续吗？"))
            }
        }
        runCurrent()

        coordinator.cancelAll()
        assertFalse(approval.await())
        runCurrent()

        assertTrue(queuedQuestion.await().isFailure)
        assertNull(state.approval)
        assertNull(state.question)
    }

    @Test
    fun cancellingQuestionUsesStableModelVisibleSemantic() = runTest {
        val state = TestState()
        val coordinator = LocalInteractionCoordinator(state)
        val question = async {
            coordinator.awaitQuestion(LocalQuestion("question-1", "请选择"))
        }
        runCurrent()

        assertTrue(coordinator.answerQuestionFromUi(requireNotNull(state.question?.requestId), null))
        assertEquals(LOCAL_QUESTION_CANCELLED_RESPONSE, question.await())
        assertNull(state.question)
    }

    @Test
    fun staleApprovalFromCancelledGenerationCannotResolveReplacementApproval() = runTest {
        val state = TestState()
        val coordinator = LocalInteractionCoordinator(state)
        val old = async {
            coordinator.awaitApproval(
                LocalApproval(
                    callId = "old",
                    toolName = "write",
                    summary = "old",
                    arguments = "{}",
                    access = "workspace_write",
                ),
            )
        }
        runCurrent()
        val priorId = requireNotNull(state.approval?.requestId)
        coordinator.cancelAll()
        assertFalse(old.await())

        val replacement = async {
            coordinator.awaitApproval(
                LocalApproval(
                    callId = "replacement",
                    toolName = "write",
                    summary = "replacement",
                    arguments = "{}",
                    access = "workspace_write",
                ),
            )
        }
        runCurrent()

        assertEquals("replacement", state.approval?.callId)
        assertFalse(coordinator.answerApprovalFromUi(priorId, true))
        assertTrue(coordinator.answerApprovalFromUi(requireNotNull(state.approval?.requestId), true))
        assertTrue(replacement.await())
        assertNull(state.approval)
    }

}
