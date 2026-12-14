package com.labteto.dshmobile.automation

import java.nio.file.Files
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class AutomationDispatchOwnershipTest {
    private val plan = AutomationTask(
        id = "period", prompt = "test", createdAt = 1L, nextRunAt = 100L,
        recurringMinutes = 15L, scheduleGeneration = 7L, scheduleType = AutomationScheduleType.INTERVAL,
        dispatchPolicy = AutomationDispatchPolicy.CHAINED,
    )

    private fun withStore(test: (AutomationStore, () -> AutomationStore) -> Unit) {
        val dir = Files.createTempDirectory("automation-dispatch").toFile()
        try {
            val file = dir.resolve("synthetic.json")
            val open = { AutomationStore(file, Json { encodeDefaults = true; ignoreUnknownKeys = true }) }
            val store = open()
            store.upsert(plan)
            test(store, open)
        } finally { dir.deleteRecursively() }
    }

    @Test fun queuedManualKeepsItsReceiptAndTheScheduledOccurrenceWaitsWithoutConsumingIt() = withStore { store, _ ->
        assertEquals("submitted", store.claimAndSubmitManualRun(plan.id, 7L, "manual") { "submitted" })
        assertEquals(ScheduledClaim.Wait, store.claimScheduledRun(plan.id, 7L, 100L, 100L))
        assertEquals("manual", store.get(plan.id)?.activeManualRunId)
        store.update(plan.id) { it.copy(activeManualStartedAt = 102L, activeExecutionId = "user-run") }
        assertFalse(store.compensateManualEnqueueFailure(plan.id, 7L, "manual", "late"))
        assertEquals(ScheduledClaim.Wait, store.claimScheduledRun(plan.id, 7L, 100L, 103L))
        store.update(plan.id) { it.copy(activeManualRunId = null, activeManualStartedAt = null, activeExecutionId = null) }
        val started = store.claimScheduledRun(plan.id, 7L, 100L, 108L) as ScheduledClaim.Owned
        assertFalse(started.recovering)
        assertNotNull(started.task.activeExecutionId)
        assertNull(store.claimAndSubmitManualRun(plan.id, 7L, "later") { error("overlap") })
    }

    @Test fun deliveryIdentitySurvivesRestartAndIsNotTheExecutionIdentity() = withStore { store, reopen ->
        assertEquals(ScheduledClaim.Stale, store.claimScheduledRun(plan.id, 6L, 100L, 100L))
        assertEquals(ScheduledClaim.Wait, store.claimScheduledRun(plan.id, 7L, 100L, 99L))
        val first = store.claimScheduledRun(plan.id, 7L, 100L, 100L) as ScheduledClaim.Owned
        val restarted = reopen()
        val recovery = restarted.claimScheduledRun(plan.id, 7L, 100L, 120L) as ScheduledClaim.Owned
        assertTrue(recovery.recovering)
        assertEquals(first.task.activeExecutionId, recovery.task.activeExecutionId)
        assertEquals(first.task.lastRunAt, recovery.task.lastRunAt)
        val next = requireNotNull(restarted.update(plan.id) {
            it.copy(status = AutomationStatus.SCHEDULED, activeExecutionId = null, nextRunAt = 1_000L)
        })
        assertNotEquals(automationDeliveryName(first.task), automationDeliveryName(next))
        assertEquals(ScheduledClaim.Stale, restarted.claimScheduledRun(plan.id, 7L, 100L, 125L))
        assertEquals(ScheduledClaim.Stale, restarted.claimScheduledRun(plan.id, 7L, 100L, 1_010L))
        assertEquals(ScheduledClaim.Wait, restarted.claimScheduledRun(plan.id, 7L, null, 125L))
        assertEquals(next, restarted.get(plan.id))
        val fresh = restarted.claimScheduledRun(plan.id, 7L, 1_000L, 1_012L) as ScheduledClaim.Owned
        assertFalse(fresh.recovering)
        assertNotEquals(first.task.activeExecutionId, fresh.task.activeExecutionId)
    }

    @Test fun legacyPeriodicNameAndApprovalGateRemainIndependentOfOneTimeDeliveries() = withStore { store, _ ->
        val legacy = plan.copy(dispatchPolicy = null, scheduleType = AutomationScheduleType.LEGACY)
        assertEquals(automationWorkName(plan.id, 7L), automationDeliveryName(legacy))
        val pending = AutomationPendingApproval("e", 7L, "s", 8L, true, "waiting")
        store.update(plan.id) { legacy.copy(pendingApproval = pending, workSessionId = "s") }
        assertEquals(ScheduledClaim.Wait, store.claimScheduledRun(plan.id, 7L, null, 111L))
        store.update(plan.id) { legacy }
        assertTrue(store.claimScheduledRun(plan.id, 7L, null, 112L) is ScheduledClaim.Owned)
    }
}
