package com.labteto.dshmobile.automation

import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AutomationDeliveryControlTest {
    @Test fun legacyTasksHaveNoInventedProjectAndTheStartedSourceSurvivesRecoveryStopAndReview() {
        val legacy = Json.decodeFromString(
            AutomationTask.serializer(),
            """{"id":"old","prompt":"original","createdAt":1,"nextRunAt":2,"workSessionId":"original"}""",
        )
        assertNull(legacy.activeRunProjectId)
        val store = open()
        val first = running(store)
        val captured = requireNotNull(store.update(first.id) { it.bindReceiptSource("original", false) { "a" } })
        val recovered = requireNotNull(open().get(first.id))
        assertEquals("a", recovered.activeRunProjectId)
        assertEquals("a", recovered.bindReceiptSource("original", true) { error("must not reread assignment") }.activeRunProjectId)
        assertNull(recovered.bindReceiptSource("different", true) { error("wrong session") }.activeRunProjectId)
        assertNull(recovered.projectForReceipt("different"))
        assertNull(legacy.bindReceiptSource("original", true) { error("legacy must remain unknown") }.activeRunProjectId)
        val stopped = requireNotNull(store.stopDelivery(requireNotNull(captured.delivery), 401L))
        assertEquals("a", stopped.runReceipts.single().projectId)
        assertNull(stopped.activeRunProjectId)
        val again = requireNotNull(store.update(first.id) {
            it.copy(status = AutomationStatus.RUNNING, lastRunAt = 500, activeExecutionId = "new")
                .bindReceiptSource("original", false) { "b" }
        })
        val review = blocked(store, again)
        val rejected = requireNotNull(open().rejectReview(requireNotNull(review.reviewKey), 601L))
        assertEquals(listOf("a", "b"), rejected.runReceipts.map { it.projectId })
        assertNull(rejected.activeRunProjectId)
        assertNull(again.failedRunSnapshot(false, "original", null, AutomationStatus.FAILED, 602).activeRunProjectId)
    }

    @get:Rule val temp = TemporaryFolder()
    private fun open() = AutomationStore(File(temp.root, "automation.json"), Json { encodeDefaults = true })

    private fun running(store: AutomationStore, manual: Boolean = false): AutomationTask {
        store.upsert(AutomationTask(
            "schedule", "check", 1L, 200L, 45L, AutomationScheduleType.INTERVAL,
            scheduleAnchorAt = 200L, scheduleGeneration = 9L,
            dispatchPolicy = AutomationDispatchPolicy.CHAINED, workSessionId = "original",
        ))
        return requireNotNull(store.update("schedule") {
            it.copy(
                activeExecutionId = "execution",
                activeManualRunId = if (manual) "manual" else null,
                activeManualStartedAt = if (manual) 300L else null,
                lastRunAt = if (manual) 29L else 300L,
                status = if (manual) AutomationStatus.SCHEDULED else AutomationStatus.RUNNING,
            )
        })
    }

    private fun blocked(store: AutomationStore, task: AutomationTask): AutomationTask =
        requireNotNull(store.update(task.id) {
            it.copy(
                status = if (it.activeManualRunId == null) AutomationStatus.BLOCKED else it.status,
                activeExecutionId = null, activeManualRunId = null, activeManualStartedAt = null,
                pendingApproval = it.approvalAfterBlock(it.activeManualRunId != null, "original", 7L, "review"),
            ).honorPauseAfterRun()
        })

    @Test fun pausePersistsAcrossRestartButOnlyTheMatchingReceiptEndsTheRun() {
        val store = open()
        val task = running(store)
        val delivery = requireNotNull(task.delivery)
        assertNull(store.pauseAfterDelivery(delivery.copy(startedAt = 301L)))
        assertEquals(task.copy(pauseAfterRun = true), store.pauseAfterDelivery(delivery))
        val restarted = open()
        val current = requireNotNull(restarted.get(task.id))
        assertEquals(delivery, current.delivery)
        assertTrue(current.pauseAfterRun)
        assertNull(restarted.pauseAfterDelivery(delivery))
        assertTrue(ownsAutomationSettlement(current, 9L, 300L, false, null, "execution"))
        val settled = requireNotNull(restarted.update(task.id) {
            it.copy(status = AutomationStatus.SCHEDULED, activeExecutionId = null).honorPauseAfterRun()
        })
        assertEquals(AutomationStatus.PAUSED, settled.status)
        assertFalse(settled.pauseAfterRun)
        assertFalse(mayEnqueueNextAfterAutomationSettlement(false, settled, 600L))
        assertNull(open().stopDelivery(delivery, 400L))
    }

    @Test fun stoppingOneOccurrenceRejectsLateReceiptsAndKeepsTheAnchoredPlan() {
        val store = open()
        val delivery = requireNotNull(running(store).delivery)
        assertNull(store.stopDelivery(delivery.copy(executionId = "another"), 401L))
        assertNull(store.stopDelivery(delivery.copy(generation = 8L), 401L))
        val settled = requireNotNull(store.stopDelivery(delivery, 401L))
        assertEquals(AutomationStatus.SCHEDULED, settled.status)
        assertEquals(200L + 45L * 60_000L, settled.nextRunAt)
        assertEquals(AutomationStatus.CANCELLED, settled.runReceipts.single().status)
        assertEquals("execution", settled.runReceipts.single().executionId)
        assertFalse(ownsAutomationSettlement(settled, 9L, 300L, false, null, "execution"))
        assertNull(open().stopDelivery(delivery, 402L))
        val replacement = store.update("schedule") {
            it.copy(status = AutomationStatus.RUNNING, lastRunAt = 300L, activeExecutionId = "next")
        }
        assertNull(store.stopDelivery(delivery, 403L))
        assertEquals(replacement, open().get("schedule"))
    }

    @Test fun pausedFutureSurvivesFailureOrReviewUntilAnOccurrenceActuallyEnds() {
        val store = open()
        val task = running(store)
        val paused = requireNotNull(store.pauseAfterDelivery(requireNotNull(task.delivery)))
        val failed = paused.failedRunSnapshot(false, "original", null, AutomationStatus.FAILED, 500L)
        assertEquals(AutomationStatus.PAUSED, failed.status)
        val pending = blocked(store, paused)
        assertTrue(pending.pauseAfterRun)
        val key = requireNotNull(pending.reviewKey)
        val settled = requireNotNull(open().rejectReview(key, 501L))
        assertEquals(AutomationStatus.PAUSED, settled.status)
        assertNull(settled.reviewKey)
        assertFalse(settled.pauseAfterRun)
    }

    @Test fun manualStopOrRejectionPreservesTheExistingDueTime() {
        val store = open()
        val task = running(store, manual = true)
        val delivery = requireNotNull(task.delivery)
        assertNull(store.stopDelivery(delivery.copy(manualRunId = "wrong"), 411L))
        val settled = requireNotNull(store.stopDelivery(delivery, 412L))
        assertEquals(task.nextRunAt, settled.nextRunAt)
        assertEquals(task.lastRunAt, settled.lastRunAt)
        assertEquals(AutomationStatus.SCHEDULED, settled.status)
        val pending = blocked(store, running(store, manual = true))
        val dismissed = requireNotNull(store.rejectReview(requireNotNull(pending.reviewKey), 413L))
        assertEquals(task.nextRunAt, dismissed.nextRunAt)
        assertNull(dismissed.pendingApproval)
    }

    @Test fun approvalMustNameTheOriginalSessionAndRequestAndCannotBeConsumedTwice() {
        val store = open()
        val task = blocked(store, running(store))
        val key = requireNotNull(task.reviewKey)
        assertEquals(key.reference, open().get(task.id)?.reviewKey?.reference)
        assertFalse(key.reference.contains("original"))
        for (stale in listOf(key.copy(sessionId = "elsewhere"), key.copy(blockedSequence = 8L),
            key.copy(generation = 8L), key.copy(executionId = "other"))) {
            assertNotEquals(stale.reference, key.reference)
            assertNull(store.rejectReview(stale, 500L))
        }
        assertEquals("queued", store.claimAndSubmitManualRun("schedule", 9L, "m", task.pendingApproval) { "queued" })
        assertNull(open().get(task.id)?.reviewKey)
        assertNull(store.rejectReview(key, 501L))
        assertNull(store.claimAndSubmitManualRun("schedule", 9L, "n", task.pendingApproval) { error("second grant") })
        assertTrue(store.compensateManualEnqueueFailure("schedule", 9L, "m", "failed"))
        assertEquals(key, open().get(task.id)?.reviewKey)
        assertEquals(AutomationStatus.SCHEDULED, store.rejectReview(key, 502L)?.status)
        assertNull(open().rejectReview(key, 503L))
    }

    @Test fun cancellationIsScopedToTheExactChildAndCannotArmARevokedDelivery() = runBlocking {
        withTimeout(5_000L) {
            val delivery = requireNotNull(running(open()).delivery)
            val lease = requireNotNull(AutomationExecutionRegistry.tryAcquire(delivery.taskId))
            try {
                val began = CompletableDeferred<Unit>()
                val job = async {
                    lease.withDelivery<Unit>(delivery, { true }) {
                        began.complete(Unit)
                        awaitCancellation()
                    }
                }
                began.await()
                assertFalse(AutomationExecutionRegistry.stop(delivery.copy(executionId = "other")))
                assertTrue(job.isActive)
                assertTrue(AutomationExecutionRegistry.stop(delivery))
                assertNull(job.await())
                assertTrue(isActive)
                assertNull(lease.withDelivery<Unit>(delivery, { false }) { error("revoked") })
            } finally {
                lease.close()
            }
        }
    }
}
