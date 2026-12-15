package com.labteto.dshmobile.automation

import android.content.Context
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.labteto.dshmobile.harness.capability.HarnessScheduler
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.Dispatchers

@Singleton
class HarnessAutomationScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: AutomationStore,
) : HarnessScheduler {
    private val workManager get() = WorkManager.getInstance(context)

    init {
        reconcileAutomationSchedules(store, workManager)
    }

    override suspend fun schedule(id: String, triggerAtMillis: Long, payload: String) {
        scheduleOnce(id, payload, triggerAtMillis, notify = true)
    }

    override suspend fun cancel(id: String) {
        val task = store.get(id)
        if (task != null && store.removeIfGeneration(id, task.scheduleGeneration)) cancelCapturedWork(task)
    }

    private fun replaceScheduledTask(task: AutomationTask): AutomationTask {
        val admission = store.upsert(task)
        admission.replaced?.let(::cancelCapturedWork)
        return admission.admitted
    }

    private fun cancelCapturedWork(task: AutomationTask) {
        workManager.cancelUniqueWork(workName(task.id, task.scheduleGeneration))
        if (usesChainedAutomationScheduling(task)) workManager.cancelUniqueWork(automationDeliveryName(task))
        workManager.cancelUniqueWork(manualWorkName(task.id, task.scheduleGeneration))
        // Retire pre-migration manual work without touching new generation-scoped requests.
        workManager.cancelUniqueWork(manualWorkName(task.id))
    }

    fun scheduleOnce(
        id: String,
        prompt: String,
        triggerAtMillis: Long,
        notify: Boolean,
    ) {
        validateId(id)
        require(prompt.isNotBlank()) { "任务提示词不能为空" }
        val now = System.currentTimeMillis()
        val runAt = triggerAtMillis.coerceAtLeast(now)
        val admitted = replaceScheduledTask(
            AutomationTask(
                id = id,
                prompt = prompt,
                createdAt = now,
                nextRunAt = runAt,
                scheduleType = AutomationScheduleType.ONCE,
                scheduleAnchorAt = runAt,
                notify = notify,
            ),
        )
        enqueueOneTime(id, runAt, admitted.scheduleGeneration)
    }

    fun schedulePeriodic(
        id: String,
        prompt: String,
        intervalMinutes: Long,
        firstRunAtMillis: Long = System.currentTimeMillis(),
        notify: Boolean,
        scheduleType: AutomationScheduleType = AutomationScheduleType.LEGACY,
    ) {
        validateId(id)
        require(prompt.isNotBlank()) { "任务提示词不能为空" }
        require(intervalMinutes >= 15L) { "Android 后台周期任务最短间隔为 15 分钟" }
        checkedAutomationMinutesToMillis(intervalMinutes, "任务周期", allowZero = false)
        require(scheduleType !in setOf(AutomationScheduleType.SILENCE, AutomationScheduleType.WINDOW)) {
            "历史互动任务只读"
        }
        if (scheduleType == AutomationScheduleType.MONTHLY) {
            require(intervalMinutes == 30L * 24L * 60L) { "月度任务的兼容周期必须为 30 天" }
        }
        val now = System.currentTimeMillis()
        val firstRun = firstRunAtMillis.coerceAtLeast(now)
        val task = AutomationTask(
            id = id,
            prompt = prompt,
            createdAt = now,
            nextRunAt = firstRun,
            recurringMinutes = intervalMinutes,
            scheduleType = scheduleType,
            dispatchPolicy = automationDispatchPolicy(scheduleType, intervalMinutes),
            scheduleAnchorAt = firstRun,
            notify = notify,
        )
        val admitted = replaceScheduledTask(task)
        if (usesChainedAutomationScheduling(task)) {
            enqueueOneTime(id, firstRun, admitted.scheduleGeneration)
        } else {
            enqueuePeriodic(id, intervalMinutes, firstRun, admitted.scheduleGeneration)
        }
    }

    val tasks: kotlinx.coroutines.flow.StateFlow<List<AutomationTask>> get() = store.tasks

    fun list(): List<AutomationTask> = store.list()

    internal suspend fun exportArchive(id: String, destination: android.net.Uri) =
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            require(destination.scheme == android.content.ContentResolver.SCHEME_CONTENT) { "请选择导出位置" }
            val bytes = store.exportArchive(id)
            requireNotNull(context.contentResolver.openOutputStream(destination, "wt")) {
                "无法打开导出位置"
            }.use { output -> output.write(bytes) }
        }

    fun pauseAfter(delivery: AutomationDelivery): Boolean = store.pauseAfterDelivery(delivery) != null

    fun stopDelivery(delivery: AutomationDelivery): Boolean {
        // Commit first: a stale callback cannot interrupt a successor, and a stopped job cannot
        // settle again even if the process dies between the durable write and cancellation.
        val updated = store.stopDelivery(delivery, System.currentTimeMillis()) ?: return false
        AutomationExecutionRegistry.stop(delivery)
        rearmAfterOccurrence(updated)
        return true
    }

    fun rejectReview(review: AutomationReviewKey): Boolean {
        val updated = store.rejectReview(review, System.currentTimeMillis()) ?: return false
        rearmAfterOccurrence(updated)
        return true
    }

    private fun rearmAfterOccurrence(updated: AutomationTask) {
        if (updated.status == AutomationStatus.SCHEDULED && updated.recurringMinutes != null &&
            usesChainedAutomationScheduling(updated)) {
            enqueueNextChained(updated.id, updated.nextRunAt, updated.scheduleGeneration)
        }
    }

    fun pauseTask(id: String, expectedGeneration: Long): Boolean {
        val task = store.get(id)?.takeIf { it.scheduleGeneration == expectedGeneration } ?: return false
        val paused = store.updateSchedule(id, expectedGeneration) {
            it.copy(status = AutomationStatus.PAUSED)
        } ?: return false
        if (paused.scheduleGeneration != expectedGeneration) cancelCapturedWork(task)
        return true
    }

    fun resumeTask(id: String, expectedGeneration: Long): Boolean {
        val task = store.get(id)?.takeIf {
            !it.isReadOnlyArchive && it.scheduleGeneration == expectedGeneration && it.status == AutomationStatus.PAUSED
        } ?: return false
        val now = System.currentTimeMillis()
        val runAt = when {
            usesChainedAutomationScheduling(task) ->
                nextAnchoredAutomationRun(task, now) ?: now
            else -> task.nextRunAt.coerceAtLeast(now)
        }
        val resumed = store.updateSchedule(id, expectedGeneration, AutomationStatus.PAUSED) {
            it.copy(
                status = AutomationStatus.SCHEDULED,
                nextRunAt = runAt,
                lastError = null,
                failureStreak = 0,
            )
        } ?: return false

        if (usesChainedAutomationScheduling(resumed) || resumed.recurringMinutes == null) {
            enqueueOneTime(id, runAt, resumed.scheduleGeneration)
        } else {
            enqueuePeriodic(id, requireNotNull(resumed.recurringMinutes), runAt, resumed.scheduleGeneration)
        }
        return true
    }

    fun runTaskNow(
        id: String,
        expectedGeneration: Long,
        expectedApproval: AutomationPendingApproval? = null,
    ): Boolean {
        val approvalResume = expectedApproval != null
        val task = store.get(id)?.takeIf {
            !it.isReadOnlyArchive && it.scheduleGeneration == expectedGeneration
        } ?: return false
        // Blocked Work may contain a side-effectful tool; ordinary "Run now"
        // would start the prompt from the beginning and could repeat that effect.
        if (task.status == AutomationStatus.BLOCKED &&
            !approvalResume) return false
        if (task.pendingApproval != expectedApproval || task.reviewableApproval != expectedApproval) return false
        val request = OneTimeWorkRequestBuilder<HarnessAutomationWorker>()
            .setInputData(
                Data.Builder()
                    .putString(KEY_TASK_ID, id)
                    .putBoolean(KEY_MANUAL_RUN, true)
                    .putBoolean(KEY_APPROVAL_RESUME, approvalResume)
                    .putLong(KEY_SCHEDULE_GENERATION, task.scheduleGeneration)
                    .build(),
            )
            .addTag(WORK_TAG)
            .build()
        // Submit and persist under the SAME AutomationStore monitor. Two callers can
        // no longer reorder claim(A)/enqueue(A) with claim(B)/enqueue(B).
        val claimId = request.id.toString()
        val operation = store.claimAndSubmitManualRun(id, task.scheduleGeneration, claimId, expectedApproval) {
            workManager.enqueueUniqueWork(
                manualWorkName(id, task.scheduleGeneration),
                ExistingWorkPolicy.REPLACE,
                request,
            )
        } ?: return false
        // enqueueUniqueWork returns immediately, before the WorkManager database
        // transaction finishes. A synchronous try/catch cannot observe an async
        // rejection. Compensate the exact failed claim without erasing a successor.
        operation.result.addListener({
            val failure = try {
                operation.result.get()
                null
            } catch (error: ExecutionException) {
                error.cause ?: error
            } catch (error: InterruptedException) {
                Thread.currentThread().interrupt()
                error
            } catch (error: Exception) {
                error
            }
            if (failure != null) {
                store.compensateManualEnqueueFailure(
                    id, task.scheduleGeneration, claimId,
                    "手动任务提交失败：${failure.javaClass.simpleName}",
                )
                com.labteto.dshmobile.observability.AppLog.failure(
                    "AutomationScheduler", "enqueue_manual", failure,
                )
            }
        }, Executor { runnable -> Dispatchers.IO.dispatch(EmptyCoroutineContext, runnable) })
        // This means the enqueue request was accepted locally, not that an async
        // WorkManager transaction or user task execution has already succeeded.
        return true
    }

    fun updateNotification(
        id: String, generation: Long, expectedNotify: Boolean, notify: Boolean,
    ): Boolean = store.updateNotification(id, generation, expectedNotify, notify) != null

    fun updateTask(
        id: String,
        prompt: String,
        firstRunAtMillis: Long,
        recurringMinutes: Long?,
        scheduleType: AutomationScheduleType,
        notify: Boolean? = null,
        expectedGeneration: Long,
        expectedNotify: Boolean? = null,
    ): Boolean {
        val current = store.get(id)?.takeUnless { it.isReadOnlyArchive } ?: return false
        if (current.scheduleGeneration != expectedGeneration) return false
        require(prompt.isNotBlank()) { "任务提示词不能为空" }
        val recurring = when (scheduleType) {
            AutomationScheduleType.SILENCE, AutomationScheduleType.WINDOW -> return false
            AutomationScheduleType.ONCE -> null
            AutomationScheduleType.DAILY -> {
                require(recurringMinutes == 24L * 60L) { "每日任务周期必须为 24 小时" }
                recurringMinutes
            }
            AutomationScheduleType.WEEKLY -> {
                require(recurringMinutes == 7L * 24L * 60L) { "每周任务周期必须为 7 天" }
                recurringMinutes
            }
            AutomationScheduleType.MONTHLY -> {
                require(recurringMinutes == 30L * 24L * 60L) { "月度任务的兼容周期必须为 30 天" }
                recurringMinutes
            }
            AutomationScheduleType.INTERVAL -> {
                require(recurringMinutes != null) { "自定义周期不能为空" }
                recurringMinutes
            }
            AutomationScheduleType.LEGACY -> recurringMinutes
        }
        if (recurring != null) {
            require(recurring >= 15L) { "任务周期过短" }
            checkedAutomationMinutesToMillis(recurring, "任务周期", allowZero = false)
        }
        val nextRun = firstRunAtMillis.coerceAtLeast(System.currentTimeMillis())
        val updated = store.updateSchedule(id, expectedGeneration, expectedNotify = expectedNotify) { latest ->
            latest.copy(
                prompt = prompt.trim(),
                nextRunAt = nextRun,
                recurringMinutes = recurring,
                scheduleType = scheduleType,
                dispatchPolicy = automationDispatchPolicy(scheduleType, recurring),
                scheduleAnchorAt = nextRun,
                notify = notify ?: latest.notify,
                status = if (latest.status == AutomationStatus.PAUSED) AutomationStatus.PAUSED else AutomationStatus.SCHEDULED,
                lastError = null,
                failureStreak = 0,
            )
        } ?: return false
        if (updated.scheduleGeneration == expectedGeneration) return true
        if (updated.status != AutomationStatus.PAUSED) {
            if (usesChainedAutomationScheduling(updated) || updated.recurringMinutes == null) {
                enqueueOneTime(id, nextRun, updated.scheduleGeneration)
            } else {
                enqueuePeriodic(id, requireNotNull(updated.recurringMinutes), nextRun, updated.scheduleGeneration)
            }
        }
        cancelCapturedWork(current)
        return true
    }

    fun cancelTask(id: String, expectedGeneration: Long): Boolean {
        val task = store.get(id)?.takeIf {
            !it.isReadOnlyArchive && it.scheduleGeneration == expectedGeneration
        } ?: return false
        if (!store.removeIfGeneration(id, expectedGeneration)) return false
        cancelCapturedWork(task)
        return true
    }

    internal fun enqueueNextChained(id: String, runAt: Long, generation: Long) {
        store.withCurrentGeneration(id, generation) { current ->
            if (current.status == AutomationStatus.SCHEDULED && current.nextRunAt == runAt) {
                enqueueAutomationOneTime(workManager, id, generation, runAt, ExistingWorkPolicy.KEEP, automationDeliveryName(current))
            }
        }
    }

    private fun enqueueOneTime(
        id: String,
        runAt: Long,
        generation: Long,
        policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE,
    ) {
        store.withCurrentGeneration(id, generation) { current ->
            if (current.status == AutomationStatus.SCHEDULED && current.nextRunAt == runAt) {
                enqueueAutomationOneTime(workManager, id, generation, runAt, policy, automationDeliveryName(current))
            }
        }
    }

    private fun enqueuePeriodic(id: String, intervalMinutes: Long, firstRunAt: Long, generation: Long) {
        store.withCurrentGeneration(id, generation) { current ->
            if (current.status == AutomationStatus.SCHEDULED && current.nextRunAt == firstRunAt &&
                current.recurringMinutes == intervalMinutes) {
                enqueueAutomationPeriodic(workManager, id, generation, intervalMinutes, firstRunAt)
            }
        }
    }

    private fun validateId(id: String) {
        require(id.matches(Regex("[A-Za-z0-9._-]{1,80}"))) { "任务编号仅允许字母、数字、点、下划线和横线" }
    }

    companion object {
        const val KEY_TASK_ID = "task_id"
        const val KEY_MANUAL_RUN = "manual_run"
        const val KEY_SCHEDULE_GENERATION = "schedule_generation"
        const val KEY_SCHEDULED_FOR = "scheduled_for"
        const val KEY_APPROVAL_RESUME = "approval_resume"
        const val WORK_TAG = "harness-automation"
        fun workName(id: String, generation: Long = 0L) = automationWorkName(id, generation)
        fun manualWorkName(id: String, generation: Long? = null) =
            "harness-automation-manual-$id" + (generation?.let { "-generation-$it" } ?: "")
    }
}

