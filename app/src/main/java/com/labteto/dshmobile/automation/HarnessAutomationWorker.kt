package com.labteto.dshmobile.automation

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.labteto.dshmobile.connection.HostsStore
import com.labteto.dshmobile.local.automation.LocalAutomationRuntime
import com.labteto.dshmobile.local.automation.LocalAutomationRunStatus
import com.labteto.dshmobile.notify.DshNotifications
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException

class HarnessAutomationWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface WorkerEntryPoint {
        fun localAutomationRuntime(): LocalAutomationRuntime
        fun automationStore(): AutomationStore
        fun automationScheduler(): HarnessAutomationScheduler
        fun notifications(): DshNotifications
        fun hostsStore(): HostsStore
    }

    override suspend fun doWork(): Result {
        val id = inputData.getString(HarnessAutomationScheduler.KEY_TASK_ID)
            ?: return Result.failure()
        val manualRun = inputData.getBoolean(HarnessAutomationScheduler.KEY_MANUAL_RUN, false)
        val approvalResume = inputData.getBoolean(HarnessAutomationScheduler.KEY_APPROVAL_RESUME, false)
        val entry = EntryPointAccessors.fromApplication(
            applicationContext,
            WorkerEntryPoint::class.java,
        )
        val store = entry.automationStore()
        val preflightTask = store.get(id) ?: return Result.success()
        // An OS-restored periodic request can wake before the scheduler singleton is built.
        // Success alone rearms periodic work, so retire only this request's exact UUID.
        if (preflightTask.isReadOnlyArchive) {
            WorkManager.getInstance(applicationContext).cancelWorkById(this.id)
            return Result.success()
        }
        val requestedGeneration = inputData.getLong(
            HarnessAutomationScheduler.KEY_SCHEDULE_GENERATION,
            preflightTask.scheduleGeneration,
        )
        val manualExecutionId = this.id.toString().takeIf { manualRun }
        if (
            preflightTask.scheduleGeneration != requestedGeneration ||
            (manualRun && preflightTask.activeManualRunId != manualExecutionId) ||
            (!manualRun && !mayStartScheduledAutomation(preflightTask, requestedGeneration))
        ) return Result.success()

        // A manual request is a real user action, not a disposable probe. If another trigger owns
        // the task, keep this WorkManager request pending instead of reporting a false success.
        val lease = AutomationExecutionRegistry.tryAcquire(id) ?: return Result.retry()
        return try {
            doOwnedWork(id, manualRun, manualExecutionId, entry, requestedGeneration, approvalResume)
        } finally {
            lease.close()
        }
    }

    private suspend fun doOwnedWork(
        id: String,
        manualRun: Boolean,
        manualExecutionId: String?,
        entry: WorkerEntryPoint,
        requestedGeneration: Long,
        approvalResume: Boolean,
    ): Result {
        val store = entry.automationStore()
        val scheduler = entry.automationScheduler()
        val settlement = AutomationWorkerSettlementCoordinator(
            context = applicationContext,
            store = store,
            scheduler = scheduler,
            notifications = entry.notifications(),
            hostsStore = entry.hostsStore(),
        )
        // Re-check after acquiring the task lease. Editing/pausing can race the preflight read;
        // an old generation must release ownership before it creates sessions or starts side effects.
        var task = store.get(id) ?: return Result.success()
        if (
            task.isReadOnlyArchive || task.scheduleGeneration != requestedGeneration ||
            (manualRun && task.activeManualRunId != manualExecutionId) ||
            (!manualRun && !mayStartScheduledAutomation(task, requestedGeneration))
        ) return Result.success()

        // Manual WorkManager re-entry must reconcile the SAME durable execution, not send it again.
        if (approvalResume && (!manualRun ||
            task.workSessionId.isNullOrBlank())) return Result.failure()
        val recovering = if (manualRun) task.activeManualStartedAt != null
            else task.status == AutomationStatus.RUNNING && task.lastRunAt != null
        val started = when {
            manualRun && recovering -> requireNotNull(task.activeManualStartedAt)
            !manualRun && recovering -> requireNotNull(task.lastRunAt)
            else -> System.currentTimeMillis()
        }
        if (manualRun && !recovering) {
            // Mark admission before session creation or any external side effect. This remains
            // durable across Worker and process recreation for the same exact manual request.
            task = store.updateIf(
                id,
                predicate = {
                    it.scheduleGeneration == requestedGeneration &&
                        it.activeManualRunId == manualExecutionId &&
                        it.activeManualStartedAt == null
                },
            ) { it.copy(activeManualStartedAt = started) } ?: return Result.success()
        }
        if (!manualRun) {
            task = store.updateIf(
                id,
                predicate = {
                    mayStartScheduledAutomation(it, requestedGeneration)
                },
            ) {
                it.copy(
                    status = AutomationStatus.RUNNING,
                    lastRunAt = started,
                    lastError = null,
                    // A scheduled worker that was admitted later invalidates any
                    // pending manual receipt from a previous execution epoch.
                    activeManualRunId = null,
                )
            } ?: return Result.success()
        }

        return try {
            val runtime = entry.localAutomationRuntime()
            val workSessionId = runtime.prepareWorkSession(
                text = task.prompt,
                preferredSessionId = task.workSessionId,
                recoverInterrupted = recovering || approvalResume,
            )
            task = store.updateIf(
                id,
                predicate = {
                    ownsAutomationSettlement(it, requestedGeneration, started, manualRun, manualExecutionId)
                },
            ) { current -> current.copy(workSessionId = workSessionId) } ?: return Result.success()
            val run = runtime.runWork(
                text = task.prompt,
                preferredSessionId = workSessionId,
                recoverInterrupted = recovering || approvalResume,
            )
            when (run.status) {
                LocalAutomationRunStatus.DELIVERED,
                LocalAutomationRunStatus.SKIPPED -> settlement.settleSuccess(
                    id = id,
                    requestedGeneration = requestedGeneration,
                    task = task,
                    manualRun = manualRun,
                    started = started,
                    manualExecutionId = manualExecutionId,
                    run = run,
                    approvalResume = approvalResume,
                )
                LocalAutomationRunStatus.BLOCKED -> settlement.settleBlocked(
                    id = id,
                    requestedGeneration = requestedGeneration,
                    task = task,
                    manualRun = manualRun,
                    started = started,
                    manualExecutionId = manualExecutionId,
                    sessionId = run.sessionId,
                    detail = run.detail ?: run.output,
                )
                LocalAutomationRunStatus.CANCELLED -> settlement.settleFailure(
                    id = id,
                    requestedGeneration = requestedGeneration,
                    task = task,
                    manualRun = manualRun,
                    started = started,
                    manualExecutionId = manualExecutionId,
                    sessionId = run.sessionId,
                    detail = run.detail ?: run.output,
                    persistWorkSessionId = true,
                    receiptStatus = AutomationStatus.CANCELLED,
                )
                LocalAutomationRunStatus.FAILED -> settlement.settleFailure(
                    id = id,
                    requestedGeneration = requestedGeneration,
                    task = task,
                    manualRun = manualRun,
                    started = started,
                    manualExecutionId = manualExecutionId,
                    sessionId = run.sessionId,
                    detail = run.detail ?: run.output,
                    persistWorkSessionId = true,
                )
            }
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (blocked: com.labteto.dshmobile.local.runtime.LocalHarnessBlockedException) {
            settlement.settleBlocked(
                id = id, requestedGeneration = requestedGeneration, task = task,
                manualRun = manualRun, started = started, manualExecutionId = manualExecutionId,
                sessionId = blocked.sessionId ?: task.workSessionId,
                detail = blocked.message ?: "原工作会话需要核实后才能恢复",
            )
            Result.success()
        } catch (error: Exception) {
            settlement.settleFailure(
                id = id,
                requestedGeneration = requestedGeneration,
                task = task,
                manualRun = manualRun,
                started = started,
                manualExecutionId = manualExecutionId,
                sessionId = task.workSessionId,
                detail = error.message ?: error::class.java.simpleName,
                persistWorkSessionId = false,
            )
            Result.success()
        }
    }

}

