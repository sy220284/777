package com.labteto.dshmobile.automation

import java.nio.file.Files
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class AutomationArchiveTest {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; encodeDefaults = true }
    private val history = AutomationTask(
        "old", "保存原提示", 1L, 5L, recurringMinutes = 60L, scheduleGeneration = 9L,
        mode = AutomationMode.CHAT, targetSessionId = "original", actorName = "旧角色",
        dispatchPolicy = AutomationDispatchPolicy.CHAINED,
        activeManualRunId = "request", activeManualStartedAt = 3L,
        runReceipts = listOf(AutomationRunReceipt(2L, 3L, AutomationStatus.COMPLETED, "original", "历史结果")),
    )

    @Test fun archivedRunsCannotStartResumeOrCommit() {
        val running = history.copy(status = AutomationStatus.RUNNING, lastRunAt = 3L)
        assertFalse(mayStartScheduledAutomation(history, 9))
        assertFalse(mayStartScheduledAutomation(running, 9))
        assertFalse(ownsAutomationSettlement(running, 9, 3, false))
        assertFalse(ownsAutomationSettlement(history, 9, 3, true, "request"))
        assertFalse(mayEnqueueNextAfterAutomationSettlement(false, history, 5L))
        assertNull(nextAnchoredAutomationRun(history, 10L))
        assertFalse(validAutomationCommandSchedule(AutomationMode.CHAT, AutomationScheduleType.ONCE, 10L, null, 1L))
    }

    @Test fun legacyTaskCannotBeEditedReplacedDeletedOrManuallyClaimedDuringWorkWrites() {
        val root = Files.createTempDirectory("automation-readonly-").toFile()
        try {
            val file = root.resolve("automations.json")
            file.writeText(json.encodeToString(AutomationDocument.serializer(),
                AutomationDocument(tasks = listOf(history))))
            val store = AutomationStore(file, json)
            assertEquals(history, store.get(history.id))
            assertNull(store.update(history.id) { it.copy(prompt = "overwritten") })
            assertFalse(store.removeIfGeneration(history.id, 9))
            assertFalse(store.remove(history.id))
            assertNull(store.claimAndSubmitManualRun(history.id, 9, "new") { error("manual submit") })
            assertFalse(store.withCurrentGeneration(history.id, 9) { error("scheduled submit") })
            val work = AutomationTask("work", "正常任务", 100L, 200L)
            assertThrows(IllegalArgumentException::class.java) { store.upsert(work.copy(id = history.id)) }
            assertThrows(IllegalArgumentException::class.java) { store.upsert(history.copy(id = "new")) }
            val admitted = store.upsert(work).admitted
            assertTrue(admitted.scheduleGeneration > history.scheduleGeneration)
            assertTrue(mayStartScheduledAutomation(admitted, admitted.scheduleGeneration))
            val reopened = AutomationStore(file, json)
            assertEquals(history, reopened.get(history.id))
            assertEquals(admitted, reopened.get(work.id))
        } finally { root.deleteRecursively() }
    }

    @Test fun missingModePreservesHistoricalWorkButNeverPromotesInteractionOrUnrecognizedTarget() {
        fun read(fields: String) = json.decodeFromString(AutomationTask.serializer(),
            """{"id":"old","prompt":"定义","createdAt":1,"nextRunAt":2$fields}""")
        assertTrue(mayStartScheduledAutomation(read(""), 0))
        for (fields in listOf(
            ""","mode":"CHAT"""", ""","mode":"GROUP_CHAT"""", ""","targetSessionId":"group"""",
            ""","scheduleType":"SILENCE"""", ""","scheduleType":"WINDOW"""",
        )) assertFalse(fields, mayStartScheduledAutomation(read(fields), 0))
    }

    @Test fun startupRetiresScheduledAndManualNamesWithoutCancellingLiveWork() {
        val live = AutomationTask("manual-old", "work", 1, 2)
        assertEquals(setOf("harness-automation-old-g9", "harness-automation-manual-old-generation-9"),
            retiredAutomationWorkNames(listOf(history, live)))
        assertTrue(retiredAutomationWorkNames(listOf(live)).isEmpty())
        assertTrue(retiredAutomationWorkNames(listOf(history)).contains("harness-automation-manual-old"))
    }

    @Test fun noPolicyOrTargetRepairWhenReadingOldDefinitions() {
        val historical = history.copy(status = AutomationStatus.WAITING_USER, silenceMinutes = 0L,
            quietStartHour = 26, scheduleType = AutomationScheduleType.SILENCE, lastUserActivityAt = 14L)
        assertEquals(historical, normalizeAutomationTask(historical))
        val grouped = json.decodeFromString(AutomationTask.serializer(),
            """{"id":"g","prompt":"早安","mode":"GROUP_CHAT","createdAt":1,"nextRunAt":9}""")
        assertTrue(grouped.isReadOnlyArchive)
        assertTrue(json.encodeToString(AutomationTask.serializer(), grouped).contains("\"mode\":\"GROUP_CHAT\""))
    }
}
