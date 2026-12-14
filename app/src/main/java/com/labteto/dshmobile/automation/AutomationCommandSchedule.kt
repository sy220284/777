package com.labteto.dshmobile.automation

import java.util.UUID

/** A requested recurring schedule must never silently turn into a one-shot schedule. */
internal fun validAutomationCommandSchedule(
    mode: AutomationMode,
    type: AutomationScheduleType,
    firstRunAt: Long,
    recurringMinutes: Long?,
    now: Long,
): Boolean {
    if (mode != AutomationMode.WORK || firstRunAt <= now) return false
    fun recurring(value: Long?): Boolean = value != null && value >= 15L &&
        runCatching { checkedAutomationMinutesToMillis(value, "任务周期", allowZero = false) }.isSuccess
    return when (type) {
        AutomationScheduleType.ONCE -> recurringMinutes == null
        AutomationScheduleType.INTERVAL, AutomationScheduleType.LEGACY -> recurring(recurringMinutes)
        AutomationScheduleType.DAILY -> recurringMinutes == 24L * 60L
        AutomationScheduleType.WEEKLY -> recurringMinutes == 7L * 24L * 60L
        AutomationScheduleType.MONTHLY -> recurringMinutes == 30L * 24L * 60L
        AutomationScheduleType.SILENCE, AutomationScheduleType.WINDOW -> false
    }
}

/** UUID identity survives two concurrent task creates in the same millisecond. */
internal fun newAutomationTaskId(): String = "ui-${UUID.randomUUID()}"
