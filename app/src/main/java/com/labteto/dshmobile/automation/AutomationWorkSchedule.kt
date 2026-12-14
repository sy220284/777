package com.labteto.dshmobile.automation

import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor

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

/** Distinct work names let a settled chain arm the next tick without cancelling itself.
 * One-offs and legacy periodic work retain their existing names and WorkManager types. */
internal fun automationDeliveryName(task: AutomationTask): String =
    if (usesChainedAutomationScheduling(task)) {
        "harness-automation-tick:${task.id}:${task.scheduleGeneration}:${task.nextRunAt}"
    } else automationWorkName(task.id, task.scheduleGeneration)

internal fun enqueueAutomationOneTime(
    workManager: WorkManager,
    id: String,
    generation: Long,
    runAt: Long,
    policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE,
    deliveryName: String = automationWorkName(id, generation),
) {
    val request = OneTimeWorkRequestBuilder<HarnessAutomationWorker>()
        .setInitialDelay((runAt - System.currentTimeMillis()).coerceAtLeast(0L), TimeUnit.MILLISECONDS)
        .setInputData(
            Data.Builder()
                .putString(HarnessAutomationScheduler.KEY_TASK_ID, id)
                .putLong(HarnessAutomationScheduler.KEY_SCHEDULE_GENERATION, generation)
                .putLong(HarnessAutomationScheduler.KEY_SCHEDULED_FOR, runAt)
                .build(),
        )
        .addTag(HarnessAutomationScheduler.WORK_TAG)
        .build()
    workManager.enqueueUniqueWork(deliveryName, policy, request)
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
    for (task in tasks) reconcileQueuedManualClaim(task, store, workManager)
    tasks.asSequence()
        .filter { !it.isReadOnlyArchive && it.status == AutomationStatus.SCHEDULED }
        .forEach { task ->
            val runAt = task.nextRunAt // Delay is clamped separately; identity is never changed on startup.
            if (usesChainedAutomationScheduling(task) || task.recurringMinutes == null) {
                enqueueAutomationOneTime(
                    workManager,
                    task.id,
                    task.scheduleGeneration,
                    runAt,
                    ExistingWorkPolicy.KEEP,
                    automationDeliveryName(task),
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

/** A process may stop between recording a manual claim and enqueueing it. Only a
 * confirmed missing/terminal request that has NOT started can release that exact claim. */
private fun reconcileQueuedManualClaim(task: AutomationTask, store: AutomationStore, manager: WorkManager) {
    val id = task.activeManualRunId ?: return
    if (task.isReadOnlyArchive || task.activeManualStartedAt != null || task.activeExecutionId != null) return
    val uuid = runCatching { UUID.fromString(id) }.getOrNull() ?: return
    val lookup = manager.getWorkInfoById(uuid)
    lookup.addListener({
        val info = runCatching { lookup.get() }.getOrElse { return@addListener }
        if (info == null || info.state.isFinished) {
            store.compensateManualEnqueueFailure(
                task.id, task.scheduleGeneration, id, "上次手动请求没有开始执行，请重新确认",
            )
        }
    }, Dispatchers.IO.asExecutor())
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
