package com.labteto.dshmobile.ui.screens.tasks

import com.labteto.dshmobile.automation.AutomationScheduleType
import com.labteto.dshmobile.automation.AutomationTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskEditScheduleTest {
    @Test fun originalMinutesAndPastDueTimeStayExactWithoutSwitchingTheScheduleMode() {
        for (minutes in listOf(15L, 45L, 90L, 120L, 1440L, 10080L)) {
            for (kind in listOf(AutomationScheduleType.INTERVAL, AutomationScheduleType.LEGACY)) {
                val task = AutomationTask("a", "整理", 1L, 250L, minutes, kind, scheduleAnchorAt = 125L)
                val seed = TaskEditSchedule.from(task)
                val interval = recurringMinutesForEditor(seed.cadence, seed.customMinutes)
                assertEquals(minutes, interval)
                assertEquals(kind, seed.scheduleType)
                assertTrue(seed.isNotificationEdit(task.prompt, seed.cadence, 250L, interval))
                assertFalse(seed.isNotificationEdit(task.prompt, seed.cadence, 251L, interval))
                assertFalse(seed.isNotificationEdit("另一项", seed.cadence, 250L, interval))
            }
        }
    }

    @Test fun changingDailyToAnEqualCustomIntervalIsAScheduleEdit() {
        val seed = TaskEditSchedule.from(AutomationTask(
            "a", "整理", 1L, 250L, 1440L, AutomationScheduleType.DAILY,
        ))
        assertFalse(seed.isNotificationEdit("整理", AutomationCadence.CUSTOM, 250L, 1440L))
    }
}
