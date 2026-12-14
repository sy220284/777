package com.labteto.dshmobile.automation

import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomationExecutionSafetyTest {
    @Test fun liveManualAndApprovalCannotLeakIntoEditedOrPausedGenerations() {
        val dir = Files.createTempDirectory("automation-owner-edit").toFile()
        try {
            val file = dir.resolve("tasks.json")
            val store = AutomationStore(file, json)
            val source = store.upsert(AutomationTask(
                id = "a", prompt = "task", createdAt = 1L, nextRunAt = 10L,
                workSessionId = "s", scheduleGeneration = 4L,
            )).admitted
            for (occupied in listOf(
                source.copy(activeManualRunId = "queued"),
                source.copy(activeManualRunId = "active", activeManualStartedAt = 2L, activeExecutionId = "x"),
                source.copy(pendingApproval = AutomationPendingApproval("x", 4L, "s", 1L, true, "review")),
                source.copy(status = AutomationStatus.BLOCKED),
                source.copy(status = AutomationStatus.RUNNING, activeExecutionId = "x"),
            )) {
                store.update("a") { occupied }
                assertNull(store.updateSchedule("a", 4L) { it.copy(prompt = "new") })
                assertNull(store.updateSchedule("a", 4L) { it.copy(status = AutomationStatus.PAUSED) })
                assertEquals(occupied, AutomationStore(file, json).get("a"))
            }
            store.update("a") { source }
            assertEquals(source, store.updateSchedule("a", 4L) { it })
            val paused = requireNotNull(store.updateSchedule("a", 4L) { it.copy(status = AutomationStatus.PAUSED) })
            assertEquals(5L, paused.scheduleGeneration)
            val resumed = requireNotNull(store.updateSchedule("a", 5L, AutomationStatus.PAUSED) {
                it.copy(status = AutomationStatus.SCHEDULED)
            })
            assertEquals(6L, resumed.scheduleGeneration)
            assertNull(store.updateSchedule("a", 5L, AutomationStatus.PAUSED) { error("stale resume") })
            assertNull(store.updateSchedule("a", 4L) { error("stale edit") })
            assertNull(store.claimAndSubmitManualRun("a", 4L, "old") { error("stale run") })
            assertFalse(store.removeIfGeneration("a", 5L))
            assertEquals(resumed, AutomationStore(file, json).get("a"))
        } finally { dir.deleteRecursively() }
    }


    @Test fun finalizedFailureReleasesOnlyTheReviewedBlockAndPreservesTheOriginalSchedule() {
        val grant = AutomationPendingApproval("execution", 7L, "s", 17L, true, "review")
        val running = AutomationTask(
            id = "t", prompt = "work", createdAt = 1L, nextRunAt = 42L,
            recurringMinutes = 30L, scheduleGeneration = 7L, workSessionId = "s",
            activeManualRunId = "work-a", activeManualStartedAt = 2L, activeExecutionId = "execution",
            pendingApproval = grant,
        )
        fun end(task: AutomationTask, seq: Long? = 17L, session: String = "s") =
            task.failedRunSnapshot(true, session, seq, AutomationStatus.FAILED, 12L)
        assertEquals(grant, end(running, null).pendingApproval)
        assertEquals(grant, end(running, 16L).pendingApproval)
        assertEquals(grant, end(running, session = "other").reviewableApproval)
        assertEquals("s", end(running, session = "other").workSessionId)
        assertEquals("new", end(running.copy(pendingApproval = null), session = "new").workSessionId)
        assertEquals(grant, end(running.copy(activeExecutionId = "other")).pendingApproval)
        val manual = end(running)
        assertNull(manual.pendingApproval)
        assertNull(manual.activeManualRunId)
        assertNull(manual.activeExecutionId)
        assertEquals(42L, manual.nextRunAt)
        assertEquals(AutomationStatus.SCHEDULED, manual.status)
        val blocked = running.copy(status = AutomationStatus.BLOCKED, pendingApproval = grant.copy(manual = false))
        assertEquals(AutomationStatus.BLOCKED, end(blocked, null).status)
        assertEquals(AutomationStatus.FAILED, end(blocked.copy(recurringMinutes = null)).status)
        val periodic = end(blocked)
        assertEquals(AutomationStatus.SCHEDULED, periodic.status)
        assertNull(periodic.pendingApproval)
        assertTrue(periodic.nextRunAt > 42L)
    }

    @Test fun manualApprovalRetainsItsOriginalPlanAcrossRestartAndRejectsStaleReceipt() {
        val dir = Files.createTempDirectory("automation-review").toFile()
        try {
            val file = dir.resolve("tasks.json")
            val store = AutomationStore(file, json)
            val source = store.upsert(AutomationTask(
                id = "t", prompt = "work", createdAt = 1L, nextRunAt = 42L,
                recurringMinutes = 30L, scheduleGeneration = 7L, workSessionId = "s",
            )).admitted
            val claimed = source.copy(activeManualRunId = "worker", activeManualStartedAt = 1L,
                activeExecutionId = "execution")
            val pending = requireNotNull(claimed.approvalAfterBlock(true, "s", 17L, "review"))
            assertTrue(pending.manual)
            assertFalse(requireNotNull(claimed.approvalAfterBlock(false, "s", 17L, "review")).manual)
            assertNull(claimed.approvalAfterBlock(true, "s", null, "non-approval"))
            store.update("t") { it.copy(pendingApproval = pending) }
            val reopened = AutomationStore(file, json)
            val task = requireNotNull(reopened.get("t"))
            assertEquals(pending, task.reviewableApproval)
            assertEquals(AutomationStatus.SCHEDULED, task.status)
            assertEquals(42L, task.nextRunAt)
            assertNull(task.copy(scheduleGeneration = 8L).reviewableApproval)
            assertNull(task.copy(workSessionId = "other").reviewableApproval)
            assertNull(reopened.claimAndSubmitManualRun("t", 7L, "ordinary") { error("no replay") })
            assertNull(reopened.claimAndSubmitManualRun("t", 7L, "stale", pending.copy(blockedSequence = 16L)) {
                error("stale approval")
            })
            assertEquals("queued", reopened.claimAndSubmitManualRun("t", 7L, "approved", pending) { "queued" })
            assertEquals(42L, reopened.get("t")?.nextRunAt)
        } finally { dir.deleteRecursively() }
    }

    @Test fun sameGenerationAndClockStillRequireTheCapturedExecution() {
        val task = AutomationTask(
            id = "task", prompt = "same", createdAt = 1L, nextRunAt = 2L, scheduleGeneration = 3L,
            status = AutomationStatus.RUNNING, lastRunAt = 5L, activeExecutionId = "new",
        )
        assertFalse(ownsAutomationSettlement(task, 3L, 5L, false, executionId = "old"))
        assertFalse(ownsAutomationSettlement(task, 3L, 5L, false))
        assertTrue(ownsAutomationSettlement(task, 3L, 5L, false, executionId = "new"))
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun taskLeaseRejectsOverlappingExecutionUntilOwnerReleases() {
        val first = AutomationExecutionRegistry.tryAcquire("task-a")
        assertNotNull(first)
        assertNull(AutomationExecutionRegistry.tryAcquire("task-a"))

        first!!.close()

        val next = AutomationExecutionRegistry.tryAcquire("task-a")
        assertNotNull(next)
        next!!.close()
    }

    @Test
    fun staleGenerationCannotOverwriteEditedTask() {
        val directory = Files.createTempDirectory("automation-generation").toFile()
        try {
            val store = AutomationStore(directory.resolve("automations.json"), json)
            store.upsert(
                AutomationTask(
                    id = "task-a",
                    prompt = "旧任务",
                    createdAt = 1L,
                    nextRunAt = 2L,
                    scheduleGeneration = 7L,
                ),
            )

            val edited = store.updateIf(
                "task-a",
                predicate = { it.scheduleGeneration == 7L },
            ) {
                it.copy(prompt = "新任务", scheduleGeneration = 8L, status = AutomationStatus.SCHEDULED)
            }
            assertNotNull(edited)

            val staleCommit = store.updateIf(
                "task-a",
                predicate = { it.scheduleGeneration == 7L },
            ) {
                it.copy(status = AutomationStatus.COMPLETED, lastResult = "旧 Worker 结果")
            }

            assertNull(staleCommit)
            assertEquals("新任务", store.get("task-a")!!.prompt)
            assertEquals(8L, store.get("task-a")!!.scheduleGeneration)
            assertEquals(AutomationStatus.SCHEDULED, store.get("task-a")!!.status)
            assertNull(store.get("task-a")!!.lastResult)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun overlappingManualRequestsSubmitInTheirDurableClaimOrder() {
        val dir = Files.createTempDirectory("automation-submit-order").toFile()
        val executor = Executors.newFixedThreadPool(2)
        val firstSubmitted = CountDownLatch(1)
        val secondStarted = CountDownLatch(1)
        val allowFirstReturn = CountDownLatch(1)
        try {
            val store = AutomationStore(dir.resolve("automations.json"), json)
            val admitted = store.upsert(AutomationTask(
                id = "task", prompt = "run", createdAt = 1L, nextRunAt = 2L,
            )).admitted
            val submitted = java.util.Collections.synchronizedList(mutableListOf<String>())
            val first = executor.submit<String?> {
                store.claimAndSubmitManualRun("task", admitted.scheduleGeneration, "request-a") {
                    submitted.add("request-a")
                    firstSubmitted.countDown()
                    check(allowFirstReturn.await(5, TimeUnit.SECONDS))
                    "submitted-a"
                }
            }
            assertTrue(firstSubmitted.await(5, TimeUnit.SECONDS))
            val second = executor.submit<String?> {
                secondStarted.countDown()
                store.claimAndSubmitManualRun("task", admitted.scheduleGeneration, "request-b") {
                    submitted.add("request-b")
                    "submitted-b"
                }
            }
            // While A's enqueue call is held, B cannot publish a newer claim
            // and submit a second request that A might later REPLACE.
            // The second enqueue must not finish while the first is still inside
            // the store's critical section. Avoid read() here: it shares the lock.
            assertTrue(secondStarted.await(5, TimeUnit.SECONDS))
            assertFalse(second.isDone)
            assertEquals(listOf("request-a"), submitted.toList())
            allowFirstReturn.countDown()
            assertEquals("submitted-a", first.get(5, TimeUnit.SECONDS))
            assertEquals("submitted-b", second.get(5, TimeUnit.SECONDS))
            assertEquals(listOf("request-a", "request-b"), submitted.toList())
            assertEquals("request-b", store.get("task")!!.activeManualRunId)
        } finally {
            allowFirstReturn.countDown()
            executor.shutdownNow()
            dir.deleteRecursively()
        }
    }

    @Test
    fun failedManualAdmissionCompensatesOnlyItsExactClaim() {
        val dir = Files.createTempDirectory("automation-submit-failure").toFile()
        try {
            val store = AutomationStore(dir.resolve("automations.json"), json)
            val task = store.upsert(AutomationTask(
                id = "task", prompt = "run", createdAt = 1L, nextRunAt = 2L,
            )).admitted
            assertTrue(runCatching {
                store.claimAndSubmitManualRun("task", task.scheduleGeneration, "failed") {
                    error("simulate synchronous WorkManager rejection")
                }
            }.isFailure)
            assertNull(store.get("task")!!.activeManualRunId)
            assertEquals("queued", store.claimAndSubmitManualRun(
                "task", task.scheduleGeneration, "current",
            ) { "queued" })
            // An asynchronously rejected old request may clear only its own claim.
            assertFalse(store.compensateManualEnqueueFailure(
                "task", task.scheduleGeneration, "failed", "old async failure",
            ))
            assertEquals("current", store.get("task")!!.activeManualRunId)
            assertTrue(store.compensateManualEnqueueFailure(
                "task", task.scheduleGeneration, "current", "current async failure",
            ))
            assertNull(store.get("task")!!.activeManualRunId)
            assertEquals("current async failure", store.get("task")!!.lastError)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun manualSettlementNeverReplacesAlreadyScheduledNextRun() {
        val task = AutomationTask(
            id = "scheduled", prompt = "work", createdAt = 1L, nextRunAt = 99L,
            status = AutomationStatus.SCHEDULED,
        )
        assertFalse(mayEnqueueNextAfterAutomationSettlement(true, task, 99L))
        assertTrue(mayEnqueueNextAfterAutomationSettlement(false, task, 99L))
        assertFalse(mayEnqueueNextAfterAutomationSettlement(false,
            task.copy(status = AutomationStatus.PAUSED), 99L))
        assertFalse(mayEnqueueNextAfterAutomationSettlement(false, task, null))
    }

    @Test
    fun scheduledAutomationCannotRestartAfterTerminalSettlement() {
        val generation = 42L
        val active = AutomationTask(
            id = "scheduled", prompt = "work", createdAt = 1L, nextRunAt = 2L,
            scheduleGeneration = generation, status = AutomationStatus.RUNNING, lastRunAt = 1_000L,
        )
        assertTrue(mayStartScheduledAutomation(active, generation))
        assertTrue(ownsAutomationSettlement(active, generation, 1_000L, manualRun = false))
        for (terminal in listOf(
            AutomationStatus.COMPLETED, AutomationStatus.FAILED,
            AutomationStatus.PAUSED, AutomationStatus.BLOCKED, AutomationStatus.WAITING_USER,
        )) {
            val finished = active.copy(status = terminal)
            assertFalse(mayStartScheduledAutomation(finished, generation))
            assertFalse(ownsAutomationSettlement(finished, generation, 1_000L, manualRun = false))
        }
    }

    @Test
    fun staleScheduledWorkerCannotSettleAnotherRunOfTheSameGeneration() {
        val directory = Files.createTempDirectory("automation-attempt-fencing").toFile()
        try {
            val store = AutomationStore(directory.resolve("automations.json"), json)
            val admitted = store.upsert(AutomationTask(
                id = "scheduled", prompt = "work", createdAt = 1L, nextRunAt = 2L,
                status = AutomationStatus.RUNNING, lastRunAt = 200L,
            )).admitted
            val generation = admitted.scheduleGeneration
            // The next run uses the same schedule generation: that is not a run identity.
            store.updateIf("scheduled", predicate = { it.scheduleGeneration == generation }) {
                it.copy(status = AutomationStatus.RUNNING, lastRunAt = 300L)
            }
            assertNull(store.updateIf("scheduled", predicate = {
                ownsAutomationSettlement(it, generation, 200L, manualRun = false)
            }) { it.copy(status = AutomationStatus.COMPLETED, lastResult = "stale") })
            assertEquals(AutomationStatus.RUNNING, store.get("scheduled")!!.status)
            assertNull(store.get("scheduled")!!.lastResult)
            assertNotNull(store.updateIf("scheduled", predicate = {
                ownsAutomationSettlement(it, generation, 300L, manualRun = false)
            }) { it.copy(status = AutomationStatus.COMPLETED, lastResult = "current") })
            assertNull(store.updateIf("scheduled", predicate = {
                ownsAutomationSettlement(it, generation, 300L, manualRun = false)
            }) { it.copy(lastResult = "duplicate") })
            assertEquals("current", store.get("scheduled")!!.lastResult)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun automationSettlementRequiresExactDurableManualExecutionIdentity() {
        val task = AutomationTask(
            id = "manual", prompt = "work", createdAt = 1L, nextRunAt = 2L,
            scheduleGeneration = 10L, status = AutomationStatus.PAUSED,
        )
        val claimed = task.copy(activeManualRunId = "work-request-a", activeManualStartedAt = 10L)
        assertFalse(ownsAutomationSettlement(claimed, 9L, 10L, manualRun = true, manualExecutionId = "work-request-a"))
        assertFalse(ownsAutomationSettlement(claimed, 10L, 10L, manualRun = true))
        assertFalse(ownsAutomationSettlement(claimed, 10L, 10L, manualRun = true, manualExecutionId = "work-request-b"))
        assertTrue(ownsAutomationSettlement(claimed, 10L, 10L, manualRun = true, manualExecutionId = "work-request-a"))
        assertFalse(ownsAutomationSettlement(claimed, 10L, 10L, manualRun = false))
        // Replacing a manual WorkManager request revokes every late settlement of
        // its predecessor even when the scheduler generation is unchanged.
        val replacement = claimed.copy(activeManualRunId = "work-request-b", activeManualStartedAt = null)
        assertFalse(ownsAutomationSettlement(replacement, 10L, 10L, manualRun = true, manualExecutionId = "work-request-a"))
        assertFalse(ownsAutomationSettlement(replacement, 10L, 10L, manualRun = true, manualExecutionId = "work-request-b"))
        val restarted = replacement.copy(activeManualStartedAt = 11L)
        assertTrue(ownsAutomationSettlement(restarted, 10L, 11L, manualRun = true, manualExecutionId = "work-request-b"))
        assertFalse(ownsAutomationSettlement(replacement.copy(activeManualRunId = null), 10L, 10L,
            manualRun = true, manualExecutionId = "work-request-b"))
    }

    @Test
    fun manualRunDurableClaimSurvivesReopenAndFencesReplacedReceipt() {
        val dir = Files.createTempDirectory("automation-manual-identity").toFile()
        try {
            val file = dir.resolve("automations.json")
            val firstProcess = AutomationStore(file, json)
            val task = firstProcess.upsert(AutomationTask(
                id = "manual", prompt = "one shot", createdAt = 1L,
                nextRunAt = 2L, status = AutomationStatus.PAUSED,
            )).admitted
            assertNull(task.activeManualRunId)
            assertNotNull(firstProcess.updateIf("manual", predicate = {
                it.scheduleGeneration == task.scheduleGeneration
            }) { it.copy(activeManualRunId = "request-a", activeManualStartedAt = 100L) })

            val restarted = AutomationStore(file, json)
            assertEquals("request-a", restarted.get("manual")!!.activeManualRunId)
            assertNotNull(restarted.updateIf("manual", predicate = {
                it.scheduleGeneration == task.scheduleGeneration
            }) { it.copy(activeManualRunId = "request-b", activeManualStartedAt = 200L) })
            val staleCommit = restarted.updateIf("manual", predicate = {
                ownsAutomationSettlement(it, task.scheduleGeneration, 100L,
                    manualRun = true, manualExecutionId = "request-a")
            }) { it.copy(lastResult = "stale", activeManualRunId = null) }
            assertNull(staleCommit)
            assertEquals("request-b", restarted.get("manual")!!.activeManualRunId)
            assertNull(restarted.get("manual")!!.lastResult)
            val currentCommit = restarted.updateIf("manual", predicate = {
                ownsAutomationSettlement(it, task.scheduleGeneration, 200L,
                    manualRun = true, manualExecutionId = "request-b")
            }) { it.copy(lastResult = "genuine", activeManualRunId = null, activeManualStartedAt = null) }
            assertNotNull(currentCommit)
            assertNull(restarted.updateIf("manual", predicate = {
                ownsAutomationSettlement(it, task.scheduleGeneration, 200L,
                    manualRun = true, manualExecutionId = "request-b")
            }) { it.copy(lastResult = "duplicate") })
            assertEquals("genuine", AutomationStore(file, json).get("manual")!!.lastResult)
            val edited = restarted.upsert(requireNotNull(restarted.get("manual"))
                .copy(prompt = "edited", activeManualRunId = "old-request")).admitted
            assertTrue(edited.scheduleGeneration > task.scheduleGeneration)
            assertNull(edited.activeManualRunId)
        } finally {
            dir.deleteRecursively()
        }
    }
}
