package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.presentation.LocalArtifactUiItem
import com.labteto.dshmobile.local.presentation.LocalRequirementUiTarget
import com.labteto.dshmobile.local.presentation.LocalWorkHistoryPageUi
import com.labteto.dshmobile.local.presentation.LocalWorkUiState
import com.labteto.dshmobile.local.work.LocalGoal
import com.labteto.dshmobile.local.work.LocalRequirementEvidenceLink
import com.labteto.dshmobile.local.work.LocalTodoItem
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalWorkEvidenceControllerTest {
    private val owner = "work-1"
    private val requirement = LocalRequirementUiTarget(0, "核对摘要", "goal-1")
    private val work = MutableStateFlow(LocalWorkUiState(
        sessionId = owner, goal = LocalGoal("提交报告", id = "goal-1", revision = 3),
        todos = listOf(LocalTodoItem(requirement.content, "pending")),
    ))
    private val source = LocalArtifactUiItem(
        "report.md", "file", "call-1", 21L, currentlyAvailable = true,
        versionAtCreation = "a".repeat(64), logIdentity = "log", logGeneration = 1, sourceExecutionId = "run",
    )
    private val verified = source.copy(versionNow = "b".repeat(64))
    private val receipt = LocalRequirementEvidenceLink(
        0, requirement.content, source.reference, source.asOfSequence, "call-1", "b".repeat(64), 52,
    )
    private var inspect: (LocalArtifactUiItem) -> LocalArtifactUiItem? = { verified }
    private var readLinks: () -> List<LocalRequirementEvidenceLink> = { listOf(receipt) }
    private var append: () -> Boolean = { true }
    private val writes = AtomicInteger()

    private fun runController(test: suspend CoroutineScope.(LocalWorkEvidenceController) -> Unit) = runBlocking {
        val controller = LocalWorkEvidenceController(this, owner, actions())
        try { withTimeout(5_000) { test(this@runBlocking, controller) } } finally { controller.close() }
    }

    private suspend fun LocalWorkEvidenceController.settled() =
        state.first { !it.loading && !it.linking }

    @Test fun aNullFirstInspectionIsNotARejectedWriteAndCannotLinkAnUnverifiedFile() = runController { controller ->
        inspect = { null }
        controller.inspect(source)
        val failed = controller.settled()
        assertNull(failed.inspected)
        assertNull(failed.linkAccepted)
        controller.link(requirement, verified)
        controller.settled()
        assertEquals(0, writes.get())
    }

    @Test fun failedVersionReadNeverPermitsALink() = runController { controller ->
        inspect = { error("read failed") }
        controller.inspect(source)
        controller.settled()
        controller.link(requirement, verified)
        controller.settled()
        assertEquals(0, writes.get())
    }

    @Test fun acceptedWriteAndFailedReceiptReadCannotReplayTheWrite() = runController { controller ->
        readLinks = { error("read failed") }
        controller.inspect(source)
        controller.settled()
        controller.link(requirement, verified)
        val failed = controller.settled()
        assertEquals(true, failed.linkAccepted)
        assertTrue(failed.linksFailed)
        controller.link(requirement, verified)
        controller.settled()
        assertEquals(1, writes.get())
    }

    @Test fun refreshingTheSourceRetiresTheOldEpochEvenWhenItsReadIsStillBlocked() = runController { controller ->
        val began = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        inspect = { began.complete(Unit); runBlocking { release.await() }; verified }
        try {
            controller.inspect(source)
            began.await()
            controller.refresh()
            controller.state.first { !it.loading }
            assertFalse(controller.state.value.linking)
        } finally { release.complete(Unit) }
    }

    @Test fun changingTasksDuringInspectionCannotPresentTheOldSourceToANewGoal() = runController { controller ->
        val began = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        inspect = { began.complete(Unit); runBlocking { release.await() }; verified }
        try {
            controller.inspect(source)
            began.await()
            work.value = work.value.copy(goal = LocalGoal("提交报告", id = "goal-2"))
            release.complete(Unit)
            assertNull(controller.settled().inspected)
        } finally { release.complete(Unit) }
    }

    @Test fun retryReadsTheSameEventAndLinkingStillNeedsAnExplicitTaskTap() = runController { controller ->
        val reads = AtomicInteger()
        inspect = {
            assertEquals(source, it)
            if (reads.incrementAndGet() == 1) null else verified
        }
        controller.inspect(source)
        val first = controller.settled()
        assertEquals(source, first.inspectionSource)
        assertNull(first.submitted)
        controller.retryInspection(requireNotNull(first.inspectionSource))
        val next = controller.settled()
        assertEquals(verified, next.inspected)
        assertNull(next.linkAccepted)
        assertEquals(0, writes.get())
        controller.link(requirement, requireNotNull(next.inspected))
        assertEquals(true, controller.settled().linkAccepted)
        assertEquals(2, reads.get())
        assertEquals(1, writes.get())
    }

    @Test fun sameNameDifferentEventAndNoDigestAreNotSuccessfulVerifications() = runController { controller ->
        for (result in listOf(verified.copy(asOfSequence = 22), verified.copy(logGeneration = 2),
            verified.copy(versionNow = null), verified.copy(currentlyAvailable = false))) {
            inspect = { result }
            controller.inspect(source)
            val state = controller.settled()
            assertEquals(source, state.inspectionSource)
            assertNull(state.inspected)
            controller.link(requirement, result)
            controller.settled()
        }
        assertEquals(0, writes.get())
    }

    @Test fun oldFailureAndFinallyCannotClearTheSecondBusyStateAfterRefresh() = runController { controller ->
        val other = source.copy(asOfSequence = 22, sourceCallId = "call-2")
        val first = CompletableDeferred<Unit>()
        val second = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val releaseSecond = CompletableDeferred<Unit>()
        inspect = {
            if (it == source) {
                first.complete(Unit)
                runBlocking { releaseFirst.await() }
                error("late verification failure")
            }
            second.complete(Unit)
            runBlocking { releaseSecond.await() }
            other.copy(versionNow = "c".repeat(64))
        }
        try {
            controller.inspect(source)
            first.await()
            val oldRead = coroutineContext.job.children.flatMap { it.children }.single()
            controller.refresh()
            controller.settled()
            controller.inspect(other)
            second.await()
            releaseFirst.complete(Unit)
            oldRead.join()
            assertTrue(controller.state.value.linking)
            assertEquals(other, controller.state.value.inspectionSource)
            releaseSecond.complete(Unit)
            val result = controller.settled()
            assertEquals("call-2", result.inspected?.sourceCallId)
            controller.retryInspection(source)
            assertEquals(result, controller.state.value)
        } finally {
            releaseFirst.complete(Unit)
            releaseSecond.complete(Unit)
        }
    }

    @Test fun anotherSessionOrDismissalRetiresOldRetryAndWriteCallbacks() = runController { controller ->
        inspect = { null }
        controller.inspect(source)
        assertEquals(source, controller.settled().inspectionSource)
        controller.dismissInspection()
        inspect = { verified }
        controller.retryInspection(source)
        assertNull(controller.settled().inspectionSource)
        controller.inspect(source)
        controller.settled()
        work.value = work.value.copy(sessionId = "other")
        controller.link(requirement, verified)
        controller.settled()
        controller.close()
        assertNull(controller.state.value.inspectionSource)
        assertEquals(0, writes.get())
    }

    @Test fun retryingAfterAnAcceptedWriteOnlyReadsTheExactReceipt() = runController { controller ->
        val reads = AtomicInteger()
        readLinks = {
            if (reads.incrementAndGet() == 1) error("receipt read failed")
            listOf(receipt)
        }
        controller.inspect(source)
        controller.settled()
        controller.link(requirement, verified)
        assertTrue(controller.settled().linksFailed)
        controller.retryReceipt(requirement)
        val result = controller.settled()
        assertEquals(true, result.receiptFound)
        assertEquals(true, result.linkAccepted)
        assertEquals(false, result.linksFailed)
        assertEquals(2, reads.get())
        assertEquals(1, writes.get())
    }

    @Test fun unknownWriteCannotReplayOrTreatAnotherReceiptAsProof() = runController { controller ->
        append = { error("outcome unknown") }
        readLinks = { listOf(receipt.copy(artifactSequence = 22L), receipt.copy(versionAtLink = "c".repeat(64))) }
        controller.inspect(source)
        controller.settled()
        controller.link(requirement, verified)
        assertNull(controller.settled().linkAccepted)
        controller.retryReceipt(requirement)
        assertEquals(false, controller.settled().receiptFound)
        controller.link(requirement, verified)
        controller.settled()
        readLinks = { listOf(receipt) }
        controller.retryReceipt(requirement)
        val result = controller.settled()
        assertEquals(true, result.receiptFound)
        assertNull(result.linkAccepted)
        assertEquals(1, writes.get())
    }

    @Test fun aRejectedWriteCanOnlyReadAndStaleTaskIdentityNeverStartsAWrite() = runController { controller ->
        append = { false }
        readLinks = { emptyList() }
        controller.inspect(source)
        controller.settled()
        controller.link(requirement.copy(content = "另一条要求"), verified)
        controller.link(requirement.copy(goalId = "another-goal"), verified)
        assertEquals(0, writes.get())
        controller.link(requirement, verified)
        assertEquals(false, controller.settled().linkAccepted)
        controller.retryReceipt(requirement)
        assertEquals(false, controller.settled().receiptFound)
        controller.link(requirement, verified)
        controller.settled()
        assertEquals(1, writes.get())
    }

    private fun actions() = LocalWorkFeatureUiActions(
        workState = work,
        agentAction = { _, _, _ -> error("证据清单展示不应触发智能体操作") },
        workspaceFiles = { emptyList() },
        saveWorkspaceFileToDownloads = { error("Evidence-only test cannot publish workspace files") },
        publishedWorkspaceFile = { error("Evidence-only test cannot query published files") },
        workspaceDirectory = { error("Evidence-only test cannot browse directories") },
        workspaceDirectoryPage = { _, _ -> error("Evidence-only test cannot page directories") },
        searchWorkspaceFiles = { error("Evidence-only test cannot search files") },
        searchWorkspacePage = { _, _ -> error("Evidence-only test cannot page searches") },
        stopWorkspaceSearch = { error("Evidence-only test cannot cancel searches") },
        observeWorkspaceFiles = { error("Evidence-only test cannot subscribe to workspace changes") },
        conversationFiles = { error("not used by evidence sheet") },
        previewWorkspaceFile = { error("unexpected preview") },
        previewWorkspaceFilePage = { _, _ -> error("unexpected preview page") },
        artifactsForUi = { emptyList() },
        eventSequenceForUi = { 0L },
        artifactRevision = { null },
        refreshArtifactFiles = { _, files -> files },
        inspectArtifact = { session, artifact -> assertEquals(owner, session); inspect(artifact) },
        historyPage = { _, _ -> LocalWorkHistoryPageUi(emptyList(), null) },
        toolActivities = { emptyList() },
        toolEvidence = { _, _, _ -> null },
        requirementEvidence = { session -> assertEquals(owner, session); readLinks() },
        linkRequirementEvidence = { session, target, item ->
            assertEquals(owner, session)
            assertEquals(requirement, target)
            assertEquals(verified, item)
            writes.incrementAndGet()
            append()
        },
        eventChanges = { MutableStateFlow(0L) },
        artifactFileChanges = { _, _ -> kotlinx.coroutines.flow.emptyFlow() },
    )
}
