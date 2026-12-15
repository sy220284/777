package com.labteto.dshmobile.local

import com.labteto.dshmobile.local.work.WorkAutomationApprovalResumeLedger
import com.labteto.dshmobile.automation.HarnessAutomationScheduler
import com.labteto.dshmobile.automation.validAutomationCommandSchedule
import com.labteto.dshmobile.automation.newAutomationTaskId
import com.labteto.dshmobile.local.runtime.LocalRuntimeStateStore
import com.labteto.dshmobile.observability.AppLog
import com.labteto.dshmobile.uicontract.AutomationUiPort
import com.labteto.dshmobile.uicontract.AutomationUiCommand
import com.labteto.dshmobile.uicontract.AutomationUiReceipt
import com.labteto.dshmobile.uicontract.UiAutomationContext
import com.labteto.dshmobile.uicontract.UiAutomationSnapshot
import com.labteto.dshmobile.uicontract.UiAutomationSchedule
import com.labteto.dshmobile.uicontract.UiAutomationRejection
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers

/** Application composition joins existing Automation ownership with the shared foreground fence. */
@Singleton
class LocalAutomationUiPortComposition @Inject internal constructor(
    private val scheduler: HarnessAutomationScheduler,
    private val state: LocalRuntimeStateStore,
    private val approvalLedger: WorkAutomationApprovalResumeLedger,
) : AutomationUiPort {
    private fun context(snapshot: LocalHarnessState) = UiAutomationContext(state.uiBindingIdentity(snapshot),
        snapshot.usageMode)
    override val snapshots = flow {
        // Task storage is initialized only during collection on IO, never during Hilt creation.
        emitAll(combine(state.state, scheduler.tasks) { snapshot, tasks ->
            UiAutomationSnapshot(context(snapshot), tasks)
        }.distinctUntilChanged())
    }.flowOn(Dispatchers.IO)
    override fun context() = synchronized(state.foregroundRunHandle.lock) { context(state.state.value) }
    override suspend fun exportArchive(id: String, destination: android.net.Uri) =
        scheduler.exportArchive(id, destination)

    override fun snapshot(): UiAutomationSnapshot {
        val tasks = scheduler.list()
        return UiAutomationSnapshot(context(), tasks)
    }
    override fun reviewSummary(
        review: com.labteto.dshmobile.automation.AutomationReviewKey,
    ): com.labteto.dshmobile.uicontract.UiTaskApproval? {
        if (scheduler.list().none { it.reviewKey == review }) return null
        val trigger = com.labteto.dshmobile.local.runtime.LocalAutomationTrigger(
            review.taskId, review.generation, review.executionId, review.blockedSequence,
        )
        return approvalLedger.reviewSummary(review.sessionId, trigger)
    }

    override fun submit(command: AutomationUiCommand): AutomationUiReceipt = try {
        synchronized(state.foregroundRunHandle.lock) {
            val applied = when (command) {
                is AutomationUiCommand.Create -> {
                    val spec = command.schedule
                    if (!spec.isValid()) return AutomationUiReceipt.Rejected(UiAutomationRejection.INVALID_INPUT)
                    val id = newAutomationTaskId()
                    val interval = spec.recurringMinutes
                    if (interval == null) {
                        scheduler.scheduleOnce(id, spec.prompt.trim(), spec.firstRunAt, spec.notify)
                    } else {
                        scheduler.schedulePeriodic(id, spec.prompt.trim(), interval, spec.firstRunAt,
                            spec.notify, spec.scheduleType)
                    }
                    return AutomationUiReceipt.Applied(id)
                }
                is AutomationUiCommand.Update -> {
                    val spec = command.schedule
                    if (!spec.isValid()) return AutomationUiReceipt.Rejected(UiAutomationRejection.INVALID_INPUT)
                    val task = scheduler.list().firstOrNull { it.id == command.id }
                        ?: return AutomationUiReceipt.Rejected(UiAutomationRejection.MISSING)
                    if (task.isReadOnlyArchive || task.scheduleGeneration != command.expectedGeneration ||
                        task.mode != spec.mode) return AutomationUiReceipt.Rejected(UiAutomationRejection.STALE_TASK)
                    scheduler.updateTask(task.id, spec.prompt, spec.firstRunAt, spec.recurringMinutes,
                        spec.scheduleType, spec.notify, command.expectedGeneration, command.expectedNotify)
                }
                is AutomationUiCommand.SetNotification -> scheduler.updateNotification(
                    command.id, command.expectedGeneration, command.expectedNotify, command.notify,
                )
                is AutomationUiCommand.Delete -> scheduler.cancelTask(command.id, command.expectedGeneration)
                is AutomationUiCommand.Pause -> scheduler.pauseTask(command.id, command.expectedGeneration)
                is AutomationUiCommand.Resume -> scheduler.resumeTask(command.id, command.expectedGeneration)
                is AutomationUiCommand.RunNow -> scheduler.runTaskNow(command.id, command.expectedGeneration)
                is AutomationUiCommand.PauseAfter -> scheduler.pauseAfter(command.delivery)
                is AutomationUiCommand.StopDelivery -> scheduler.stopDelivery(command.delivery)
                is AutomationUiCommand.RejectBlocked -> scheduler.rejectReview(command.review)
                is AutomationUiCommand.ApproveBlocked -> {
                    val key = command.review
                    val task = scheduler.list().firstOrNull { it.id == key.taskId }
                        ?: return AutomationUiReceipt.Rejected(UiAutomationRejection.MISSING)
                    if (task.reviewKey != key) return AutomationUiReceipt.Rejected(UiAutomationRejection.STALE_TASK)
                    val review = task.reviewableApproval
                        ?: return AutomationUiReceipt.Rejected(UiAutomationRejection.INVALID_INPUT)
                    val trigger = com.labteto.dshmobile.local.runtime.LocalAutomationTrigger(
                        task.id, task.scheduleGeneration, review.executionId, review.blockedSequence,
                    )
                    approvalLedger.authorize(review.sessionId, trigger) &&
                        scheduler.runTaskNow(task.id, key.generation, expectedApproval = review)
                }
            }
            if (applied) AutomationUiReceipt.Applied()
            else AutomationUiReceipt.Rejected(UiAutomationRejection.OWNER_REJECTED)
        }
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (failure: Exception) {
        AppLog.failure("TaskScheduling", "submit_automation_command", failure)
        AutomationUiReceipt.Failed(failure.message)
    }

    private fun UiAutomationSchedule.isValid(): Boolean = prompt.isNotBlank() &&
        validAutomationCommandSchedule(mode, scheduleType, firstRunAt, recurringMinutes, System.currentTimeMillis())
}

@dagger.Module
@dagger.hilt.InstallIn(dagger.hilt.components.SingletonComponent::class)
abstract class LocalAutomationUiBindings {
    @dagger.Binds @Singleton
    abstract fun automation(implementation: LocalAutomationUiPortComposition): AutomationUiPort
}
