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
import com.labteto.dshmobile.local.runtime.LocalAutomationTrigger
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

class HarnessAutomationWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface WorkerEntryPoint {
        fun runtimeKernel(): com.labteto.dshmobile.local.runtime.LocalRuntimeKernel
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
        if (!entry.runtimeKernel().awaitStorageReady()) return Result.retry()
        val store = entry.automationStore()
        val preflightTask = store.get(id) ?: return Result.success()
        // An OS-restored periodic request can wake before the scheduler singleton is built.
        // Success alone rearms periodic work, so retire only this request's exact UUID.
        if (preflightTask.isReadOnlyArchive || (!manualRun && preflightTask.status == AutomationStatus.PAUSED)) {
            WorkManager.getInstance(applicationContext).cancelWorkById(this.id)
            return Result.success()
        }
        val requestedGeneration = inputData.getLong(
            HarnessAutomationScheduler.KEY_SCHEDULE_GENERATION,
            0L, // Only generation-zero legacy requests may omit the original generation.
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
            doOwnedWork(id, manualRun, manualExecutionId, entry, requestedGeneration, approvalResume, lease)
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
        lease: AutomationTaskExecutionLease,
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
        val scheduled = if (manualRun) null else {
            val occurrence = inputData.getLong(HarnessAutomationScheduler.KEY_SCHEDULED_FOR, Long.MIN_VALUE)
                .takeUnless { it == Long.MIN_VALUE }
            when (val claim = store.claimScheduledRun(id, requestedGeneration, occurrence, System.currentTimeMillis())) {
                ScheduledClaim.Stale -> return Result.success()
                ScheduledClaim.Wait -> return Result.retry()
                is ScheduledClaim.Owned -> claim
            }
        }
        if (scheduled != null) task = scheduled.task
        val recovering = scheduled?.recovering ?: (task.activeManualStartedAt != null)
        val started = when {
            scheduled != null -> requireNotNull(task.lastRunAt)
            recovering -> requireNotNull(task.activeManualStartedAt)
            else -> System.currentTimeMillis()
        }
        val executionId = when {
            scheduled != null || recovering -> task.activeExecutionId
            approvalResume -> task.reviewableApproval?.executionId
            else -> UUID.randomUUID().toString()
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
            ) { it.copy(
                activeManualStartedAt = started, activeExecutionId = executionId,
                activeRunProjectId = if (approvalResume) it.activeRunProjectId else null,
                lastResult = null, lastError = if (approvalResume) it.lastError else null,
            ) } ?: return Result.success()
        }
        val delivery = task.delivery
        if (delivery == null) {
            settlement.settleBlocked(
                id = id, requestedGeneration = requestedGeneration, task = task,
                manualRun = manualRun, started = started, manualExecutionId = manualExecutionId,
                sessionId = task.workSessionId, detail = "旧任务缺少本次执行身份，请先核对结果；已停止自动续跑。",
            )
            return Result.success()
        }
        return lease.withDelivery(delivery, { store.get(id)?.delivery == delivery }) {
            executeDelivery(task, delivery, recovering, approvalResume, entry, settlement)
        } ?: Result.success()
    }

    private suspend fun executeDelivery(
        admitted: AutomationTask,
        delivery: AutomationDelivery,
        recovering: Boolean,
        approvalResume: Boolean,
        entry: WorkerEntryPoint,
        settlement: AutomationWorkerSettlementCoordinator,
    ): Result {
        val (id, requestedGeneration, executionId, started, manualExecutionId) = delivery
        val manualRun = manualExecutionId != null
        val store = entry.automationStore()
        var task = admitted
        return try {
            val approval = task.reviewableApproval
            if (approvalResume && (approval == null || approval.executionId != executionId)) {
                throw com.labteto.dshmobile.local.runtime.LocalHarnessBlockedException(
                    "待审批操作与本次任务不匹配，已停止续跑。", task.workSessionId,
                )
            }
            val trigger = LocalAutomationTrigger(
                id, requestedGeneration, executionId, approval?.blockedSequence.takeIf { approvalResume },
            )
            val runtime = entry.localAutomationRuntime()
            currentCoroutineContext().ensureActive()
            val workSessionId = runtime.prepareWorkSession(
                text = task.prompt,
                preferredSessionId = task.workSessionId,
                recoverInterrupted = recovering || approvalResume,
            )
            // Resolve the optional display association before taking the store monitor. A change
            // to notification or pause settings during lookup still belongs to the current row.
            val source = task.bindReceiptSource(workSessionId, recovering || approvalResume, runtime::projectForReceipt)
            task = store.updateIf(
                id,
                predicate = {
                    ownsAutomationSettlement(it, requestedGeneration, started, manualRun, manualExecutionId, executionId)
                },
            ) { current -> current.copy(
                workSessionId = workSessionId, activeRunProjectId = source.activeRunProjectId,
            ) } ?: return Result.success()
            currentCoroutineContext().ensureActive()
            val run = runtime.runWork(
                trigger = trigger,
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
                    approvalResume = approvalResume && approval?.manual == false,
                )
                LocalAutomationRunStatus.BLOCKED -> settlement.settleBlocked(
                    approvalBlockSequence = run.approvalBlockSequence,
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
                    finalizedBlockSequence = run.approvalBlockSequence.takeIf { approvalResume },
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
                    finalizedBlockSequence = run.approvalBlockSequence.takeIf { approvalResume },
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

