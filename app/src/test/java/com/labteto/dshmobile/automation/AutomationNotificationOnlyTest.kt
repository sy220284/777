package com.labteto.dshmobile.automation

import java.io.File
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AutomationNotificationOnlyTest {
    @get:Rule val temp = TemporaryFolder()
    private val json = Json { encodeDefaults = true }

    @Test fun switchingNotificationsDoesNotChangePeriodAnchorDispatchOrGenerationAcrossRestart() {
        val file = File(temp.root, "automation.json")
        val store = AutomationStore(file, json)
        for (minutes in listOf(15L, 45L, 90L)) {
            for (kind in listOf(AutomationScheduleType.INTERVAL, AutomationScheduleType.LEGACY)) {
                val source = store.upsert(AutomationTask(
                    "a", "整理", 1L, 250L, minutes, kind, scheduleAnchorAt = 125L,
                    dispatchPolicy = AutomationDispatchPolicy.CHAINED, status = AutomationStatus.PAUSED,
                    failureStreak = 2, lastError = "prior failure",
                )).admitted
                val expected = source.copy(notify = false)
                assertEquals(expected, store.updateNotification("a", source.scheduleGeneration, true, false))
                assertEquals(expected, AutomationStore(file, json).get("a"))
            }
        }
    }

    @Test fun aStaleEditorOrOccupiedTaskCannotOverwriteTheCurrentChoice() {
        val store = AutomationStore(File(temp.root, "automation.json"), json)
        val source = store.upsert(AutomationTask("a", "整理", 1L, 250L)).admitted
        val generation = source.scheduleGeneration
        assertNull(store.updateNotification("a", generation + 1L, true, false))
        assertNull(store.updateNotification("a", generation, false, true))
        store.updateNotification("a", generation, true, false)
        assertNull(store.updateSchedule("a", generation, expectedNotify = true) { it.copy(prompt = "stale") })
        val occupied = store.update("a") { it.copy(activeManualRunId = "queued") }
        assertNull(store.updateNotification("a", generation, false, true))
        assertEquals(occupied, store.get("a"))
    }
}
