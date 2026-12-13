package com.labteto.dshmobile.automation

import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/** New/edited typed schedules use one anchored calendar/interval engine. */
internal fun automationDispatchPolicy(
    type: AutomationScheduleType,
    recurringMinutes: Long?,
): AutomationDispatchPolicy? = when {
    recurringMinutes == null -> null
    type == AutomationScheduleType.LEGACY -> AutomationDispatchPolicy.PERIODIC
    else -> AutomationDispatchPolicy.CHAINED
}

/**
 * A null policy belongs to an existing task written by an older APK.
 * Preserve its exact WorkManager ownership until the next explicit schedule edit.
 * This prevents two workers racing across an application update/restart.
 */
internal fun usesChainedAutomationScheduling(task: AutomationTask): Boolean =
    !task.isReadOnlyArchive && when (task.dispatchPolicy) {
        AutomationDispatchPolicy.CHAINED -> true
        AutomationDispatchPolicy.PERIODIC -> false
        null -> task.scheduleType == AutomationScheduleType.MONTHLY
    }

internal fun automationWorkName(id: String, generation: Long): String =
    if (generation == 0L) "harness-automation-$id" else "harness-automation-$id-g$generation"

internal fun enqueueAutomationOneTime(
    workManager: WorkManager,
    id: String,
    generation: Long,
    runAt: Long,
    policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE,
) {
    val request = OneTimeWorkRequestBuilder<HarnessAutomationWorker>()
        .setInitialDelay((runAt - System.currentTimeMillis()).coerceAtLeast(0L), TimeUnit.MILLISECONDS)
        .setInputData(
            Data.Builder()
                .putString(HarnessAutomationScheduler.KEY_TASK_ID, id)
                .putLong(HarnessAutomationScheduler.KEY_SCHEDULE_GENERATION, generation)
                .build(),
        )
        .addTag(HarnessAutomationScheduler.WORK_TAG)
        .build()
    workManager.enqueueUniqueWork(automationWorkName(id, generation), policy, request)
}

internal fun enqueueAutomationPeriodic(
    workManager: WorkManager,
    id: String,
    generation: Long,
    intervalMinutes: Long,
    firstRunAt: Long,
) {
    val request = PeriodicWorkRequestBuilder<HarnessAutomationWorker>(
        intervalMinutes,
        TimeUnit.MINUTES,
    )
        .setInitialDelay(
            (firstRunAt - System.currentTimeMillis()).coerceAtLeast(0L),
            TimeUnit.MILLISECONDS,
        )
        .setInputData(
            Data.Builder()
                .putString(HarnessAutomationScheduler.KEY_TASK_ID, id)
                .putLong(HarnessAutomationScheduler.KEY_SCHEDULE_GENERATION, generation)
                .build(),
        )
        .addTag(HarnessAutomationScheduler.WORK_TAG)
        .build()
    workManager.enqueueUniquePeriodicWork(
        automationWorkName(id, generation),
        ExistingPeriodicWorkPolicy.UPDATE,
        request,
    )
}

internal fun reconcileAutomationSchedules(
    store: AutomationStore,
    workManager: WorkManager,
) {
    val tasks = store.list()
    for (name in retiredAutomationWorkNames(tasks)) workManager.cancelUniqueWork(name)
    tasks.asSequence()
        .filter { !it.isReadOnlyArchive && it.status == AutomationStatus.SCHEDULED }
        .forEach { task ->
            val runAt = task.nextRunAt.coerceAtLeast(System.currentTimeMillis())
            if (usesChainedAutomationScheduling(task) || task.recurringMinutes == null) {
                enqueueAutomationOneTime(
                    workManager,
                    task.id,
                    task.scheduleGeneration,
                    runAt,
                    ExistingWorkPolicy.KEEP,
                )
            } else {
                enqueueAutomationPeriodic(
                    workManager,
                    task.id,
                    task.scheduleGeneration,
                    requireNotNull(task.recurringMinutes),
                    runAt,
                )
            }
        }
}

/** Retire scheduled and both manual request generations without touching the persisted task.
 * Historical generation-zero names can coincide with user-chosen Work IDs.
 */
internal fun retiredAutomationWorkNames(tasks: List<AutomationTask>): Set<String> {
    val retired = mutableSetOf<String>()
    val active = mutableSetOf<String>()
    for (task in tasks) {
        val names = if (task.isReadOnlyArchive) retired else active
        names += automationWorkName(task.id, task.scheduleGeneration)
        names += HarnessAutomationScheduler.manualWorkName(task.id, task.scheduleGeneration)
        names += HarnessAutomationScheduler.manualWorkName(task.id)
    }
    return retired - active
}
