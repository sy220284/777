package com.labteto.dshmobile.ui.screens.tasks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.labteto.dshmobile.automation.AutomationMode
import com.labteto.dshmobile.automation.AutomationScheduleType
import com.labteto.dshmobile.automation.AutomationTask
import com.labteto.dshmobile.observability.AppLog
import com.labteto.dshmobile.uicontract.AutomationUiCommand
import com.labteto.dshmobile.uicontract.AutomationUiPort
import com.labteto.dshmobile.uicontract.AutomationUiReceipt
import com.labteto.dshmobile.uicontract.UiAutomationSchedule
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class TasksNotice { PAUSE_AFTER_SET, STOPPED, DECLINED, CANCELLED, MISSING, RUN_STARTED, RUN_FAILED, PAUSED, RESUMED, OPERATION_FAILED, OPERATION_REJECTED, EXPORTED, EXPORT_FAILED }
enum class TaskManagementAction(val success: TasksNotice?) {
    CREATE(null),
    UPDATE(null),
    DELETE(TasksNotice.CANCELLED),
    PAUSE(TasksNotice.PAUSED),
    RESUME(TasksNotice.RESUMED),
    RUN_NOW(TasksNotice.RUN_STARTED),
    APPROVE(TasksNotice.RUN_STARTED),
    REJECT(TasksNotice.DECLINED),
    PAUSE_AFTER(TasksNotice.PAUSE_AFTER_SET),
    STOP(TasksNotice.STOPPED),
}
internal enum class AutomationCadence { ONCE, DAILY, WEEKLY, MONTHLY, CUSTOM }

data class TasksUiState(
    val tasks: List<AutomationTask> = emptyList(),
    val notice: TasksNotice? = null,
    val busyIds: Set<String> = emptySet(),
    val loading: Boolean = false,
    val listLoadFailed: Boolean = false,
    val failedAction: TaskManagementAction? = null,
    val managementFailed: Boolean = false,
    val managementError: String? = null,
    val savingEditor: Boolean = false,
    val unrefreshed: Map<String?, TaskManagementAction> = emptyMap(),
    internal val listRevision: Long = 0L,
) {
    val awaitingCreate: Boolean get() = TaskManagementAction.CREATE in unrefreshed.values
    fun busy(id: String) = id in busyIds || id in unrefreshed
}

internal fun TasksUiState.afterManagement(
    result: TaskManagementResult, id: String?, action: TaskManagementAction,
): TasksUiState {
    val editor = action == TaskManagementAction.CREATE || action == TaskManagementAction.UPDATE
    val pending = if (result.awaitingRefresh) {
        unrefreshed + ((id ?: result.taskId) to action)
    } else unrefreshed
    return copy(
        tasks = result.tasks ?: tasks,
        listRevision = if (result.tasks == null) listRevision else listRevision + 1L,
        managementFailed = result.failed,
        managementError = result.failureMessage,
        failedAction = action.takeUnless { result.accepted || editor },
        unrefreshed = pending,
        notice = when {
            result.awaitingRefresh || editor -> null
            result.accepted -> action.success
            result.failed -> TasksNotice.OPERATION_FAILED
            else -> TasksNotice.OPERATION_REJECTED
        },
    )
}

/** UI projection and interaction state; AutomationUiPort owns all task validation and writes. */
@HiltViewModel
class TasksViewModel @Inject constructor(
    private val appServer: com.labteto.dshmobile.uicontract.AppServerUiPort,
) : ViewModel() {
    private val automation: AutomationUiPort get() = appServer.automation
    private val mutableState = MutableStateFlow(TasksUiState(loading = true))
    val state: StateFlow<TasksUiState> = mutableState.asStateFlow()
    internal val activeWork get() = appServer.workRead.activeTasks
    internal fun isCurrentTask(task: com.labteto.dshmobile.uicontract.UiActiveWork) =
        appServer.workRead.isCurrentTask(task)

    /** Read-only notification resolution. A stale token must never select a newer request. */
    internal suspend fun findReview(sessionId: String, reference: String): String? {
        // Finish any cold initial read first. Never let that older read erase a resolved first frame.
        val revision = state.first { !it.loading }.listRevision
        val matched = try {
            withContext(Dispatchers.IO) {
                resolveReviewTask(automation.snapshot().tasks, sessionId, reference)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: return null
        val settled = mutableState.updateAndGet { current ->
            if (current.loading || current.listRevision != revision || current.busy(matched.id)) current
            else {
                // The observer may still expose yesterday's list. Fill only the proven row, leaving
                // all unrelated rows, editor state and outstanding refresh receipts untouched.
                val index = current.tasks.indexOfFirst { it.id == matched.id }
                val rows = current.tasks.toMutableList()
                if (index < 0) rows.add(0, matched) else rows[index] = matched
                current.copy(tasks = rows, listRevision = revision + 1L)
            }
        }
        return resolveReviewTask(settled.tasks, sessionId, reference)?.id
    }

    internal suspend fun reviewSummary(review: com.labteto.dshmobile.automation.AutomationReviewKey) =
        withContext(Dispatchers.IO) {
            try {
                automation.reviewSummary(review)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null // Missing or unreadable evidence never implies approval.
            }
        }

    private var observation: Job? = null

    private var refreshingSnapshot = false

    init { refresh() }

    fun acknowledgeNotice(notice: TasksNotice) {
        if (mutableState.value.notice == notice) mutableState.update { it.copy(notice = null) }
    }

    fun refresh() = viewModelScope.launch {
        if (refreshingSnapshot) return@launch
        refreshingSnapshot = true
        val receivedBeforeRead = mutableState.value.unrefreshed
        mutableState.update { it.copy(loading = true) }
        try {
            val snapshot = withContext(Dispatchers.IO) { automation.snapshot() }
            mutableState.update { state ->
                state.copy(
                    tasks = snapshot.tasks, listRevision = state.listRevision + 1L,
                    loading = false, listLoadFailed = false,
                    unrefreshed = state.unrefreshed.filterNot { (id, action) -> receivedBeforeRead[id] == action },
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            AppLog.failure("TaskScheduling", "refresh_tasks", failure)
            mutableState.update { it.copy(loading = false, listLoadFailed = true) }
        } finally {
            refreshingSnapshot = false
        }
        observeTasks()
    }

    fun cancel(task: AutomationTask) = manage(task.id, TaskManagementAction.DELETE) {
        AutomationUiCommand.Delete(task.id, task.scheduleGeneration)
    }
    fun pause(task: AutomationTask) = manage(task.id, TaskManagementAction.PAUSE) {
        AutomationUiCommand.Pause(task.id, task.scheduleGeneration)
    }
    fun resume(task: AutomationTask) = manage(task.id, TaskManagementAction.RESUME) {
        AutomationUiCommand.Resume(task.id, task.scheduleGeneration)
    }
    fun runNow(task: AutomationTask) {
        if (!task.canRequestManualRun || mutableState.value.tasks.none { it == task }) return
        manage(task.id, TaskManagementAction.RUN_NOW) {
            AutomationUiCommand.RunNow(task.id, task.scheduleGeneration)
        }
    }
    fun pauseAfter(task: AutomationTask) {
        val delivery = task.delivery?.takeIf { task.canPauseAfterRun } ?: return
        manage(task.id, TaskManagementAction.PAUSE_AFTER) { AutomationUiCommand.PauseAfter(delivery) }
    }
    fun stopDelivery(task: AutomationTask) {
        val delivery = task.delivery ?: return
        manage(task.id, TaskManagementAction.STOP) { AutomationUiCommand.StopDelivery(delivery) }
    }
    fun rejectBlocked(task: AutomationTask) {
        val review = task.reviewKey ?: return
        manage(task.id, TaskManagementAction.REJECT) { AutomationUiCommand.RejectBlocked(review) }
    }
    fun approveBlocked(task: AutomationTask) {
        val review = task.reviewKey ?: return
        manage(task.id, TaskManagementAction.APPROVE) { AutomationUiCommand.ApproveBlocked(review) }
    }

    private fun manage(id: String, action: TaskManagementAction, command: () -> AutomationUiCommand) {
        if (mutableState.value.busy(id)) return
        mutableState.update { it.copy(busyIds = it.busyIds + id, notice = null, managementFailed = false, managementError = null, failedAction = null) }
        viewModelScope.launch {
            try {
                val result = runTaskManagementOperation({ automation.submit(command()) }, {
                    automation.snapshot().tasks
                })
                mutableState.update { it.afterManagement(result, id, action) }
            } finally {
                mutableState.update { it.copy(busyIds = it.busyIds - id) }
            }
        }
    }

    private fun observeTasks() {
        if (observation?.isActive == true) return
        observation = viewModelScope.launch {
            try {
                automation.snapshots.collect { snapshot ->
                    mutableState.update { it.copy(tasks = snapshot.tasks, listRevision = it.listRevision + 1L) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                AppLog.failure("TaskScheduling", "observe_tasks", failure)
                mutableState.update { it.copy(listLoadFailed = true, loading = false) }
            }
        }
    }

    fun exportArchive(id: String, destination: android.net.Uri) {
        if (id in mutableState.value.busyIds) return
        mutableState.update { it.copy(busyIds = it.busyIds + id, notice = null) }
        viewModelScope.launch {
            try {
                automation.exportArchive(id, destination)
                mutableState.update { it.copy(notice = TasksNotice.EXPORTED) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                AppLog.failure("TaskScheduling", "export_task_history", failure)
                mutableState.update { it.copy(notice = TasksNotice.EXPORT_FAILED) }
            } finally {
                mutableState.update { it.copy(busyIds = it.busyIds - id) }
            }
        }
    }

    fun saveManualWorkTask(
        editingId: String?,
        expectedGeneration: Long?,
        prompt: String,
        firstRunAt: Long,
        recurringMinutes: Long?,
        scheduleType: AutomationScheduleType,
        notify: Boolean,
        expectedNotify: Boolean? = null,
        notificationOnly: Boolean = false,
        onComplete: (Boolean) -> Unit,
    ) {
        val before = mutableState.value
        if (before.savingEditor || (if (editingId == null) before.awaitingCreate else before.busy(editingId))) {
            onComplete(false)
            return
        }
        // A refreshed list can already contain a different schedule under this ID.
        // Only the frame that opened the editor can identify the intended version.
        mutableState.update { it.copy(
            savingEditor = true, managementFailed = false, managementError = null, failedAction = null,
            busyIds = if (editingId == null) it.busyIds else it.busyIds + editingId, notice = null,
        ) }
        viewModelScope.launch {
            try {
                val result = runTaskManagementOperation(
                    operation = {
                        val schedule = UiAutomationSchedule(
                            prompt = prompt,
                            firstRunAt = firstRunAt,
                            recurringMinutes = recurringMinutes,
                            mode = AutomationMode.WORK,
                            scheduleType = scheduleType,
                            notify = notify,
                        )
                        when {
                            editingId == null && expectedGeneration == null && expectedNotify == null && !notificationOnly ->
                                automation.submit(AutomationUiCommand.Create(null, schedule))
                            editingId.isNullOrBlank() || expectedGeneration == null -> AutomationUiReceipt.Rejected(
                                com.labteto.dshmobile.uicontract.UiAutomationRejection.STALE_TASK)
                            notificationOnly && expectedNotify == null -> AutomationUiReceipt.Rejected(
                                com.labteto.dshmobile.uicontract.UiAutomationRejection.STALE_TASK)
                            notificationOnly -> automation.submit(AutomationUiCommand.SetNotification(
                                editingId, expectedGeneration, requireNotNull(expectedNotify), notify))
                            else -> automation.submit(AutomationUiCommand.Update(
                                editingId, expectedGeneration, schedule, expectedNotify))
                        }
                    },
                    readTasks = { automation.snapshot().tasks },
                )
                val action = if (editingId == null) TaskManagementAction.CREATE else TaskManagementAction.UPDATE
                mutableState.update { it.afterManagement(result, editingId, action) }
                onComplete(result.accepted)
            } finally {
                mutableState.update { it.copy(
                    savingEditor = false, busyIds = if (editingId == null) it.busyIds else it.busyIds - editingId,
                ) }
            }
        }
    }
}

internal fun resolveReviewTask(
    tasks: List<AutomationTask>, sessionId: String, reference: String,
): AutomationTask? = tasks.singleOrNull { task ->
    task.reviewKey?.let { it.sessionId == sessionId && it.reference == reference } == true
}
