package com.labteto.dshmobile.ui.screens.tasks

import com.labteto.dshmobile.automation.AutomationScheduleType
import com.labteto.dshmobile.automation.AutomationTask

/** Compare with the frame that opened the editor, never a later scheduler emission. */
internal data class TaskEditSchedule(
    val prompt: String,
    val cadence: AutomationCadence,
    val nextRunAt: Long,
    val recurringMinutes: Long?,
    val scheduleType: AutomationScheduleType,
    val notify: Boolean,
) : java.io.Serializable {
    val customMinutes: String get() = (recurringMinutes ?: 360L).toString()

    fun isNotificationEdit(text: String, selected: AutomationCadence, firstRunAt: Long, minutes: Long?) =
        prompt == text && cadence == selected && nextRunAt == firstRunAt && recurringMinutes == minutes

    companion object {
        fun from(task: AutomationTask): TaskEditSchedule {
            require(!task.isReadOnlyArchive)
            return TaskEditSchedule(task.prompt, cadenceForTask(task), task.nextRunAt,
                task.recurringMinutes, task.scheduleType, task.notify)
        }
    }
}

internal fun recurringMinutesForEditor(cadence: AutomationCadence, customMinutes: String) = when (cadence) {
    AutomationCadence.ONCE -> null
    AutomationCadence.DAILY -> 24L * 60L
    AutomationCadence.WEEKLY -> 7L * 24L * 60L
    AutomationCadence.MONTHLY -> 30L * 24L * 60L
    AutomationCadence.CUSTOM -> customMinutes.toLongOrNull()
}

private fun cadenceForTask(task: AutomationTask): AutomationCadence = when (task.scheduleType) {
    AutomationScheduleType.ONCE -> AutomationCadence.ONCE
    AutomationScheduleType.DAILY -> AutomationCadence.DAILY
    AutomationScheduleType.WEEKLY -> AutomationCadence.WEEKLY
    AutomationScheduleType.MONTHLY -> AutomationCadence.MONTHLY
    AutomationScheduleType.INTERVAL -> AutomationCadence.CUSTOM
    AutomationScheduleType.LEGACY -> when (task.recurringMinutes) {
        null -> AutomationCadence.ONCE
        24L * 60L -> AutomationCadence.DAILY
        7L * 24L * 60L -> AutomationCadence.WEEKLY
        else -> AutomationCadence.CUSTOM
    }
    AutomationScheduleType.SILENCE, AutomationScheduleType.WINDOW -> error("历史任务不可编辑")
}
