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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class TasksNotice { CANCELLED, MISSING, RUN_STARTED, RUN_FAILED, PAUSED, RESUMED, OPERATION_FAILED, OPERATION_REJECTED, EXPORTED, EXPORT_FAILED }
enum class TaskManagementAction(val success: TasksNotice) {
    DELETE(TasksNotice.CANCELLED),
    PAUSE(TasksNotice.PAUSED),
    RESUME(TasksNotice.RESUMED),
    RUN_NOW(TasksNotice.RUN_STARTED),
    APPROVE(TasksNotice.RUN_STARTED),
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
)

/** UI projection and interaction state; AutomationUiPort owns all task validation and writes. */
@HiltViewModel
class TasksViewModel @Inject constructor(
    private val appServer: com.labteto.dshmobile.uicontract.AppServerUiPort,
) : ViewModel() {
    private val automation: AutomationUiPort get() = appServer.automation
    private val mutableState = MutableStateFlow(TasksUiState(loading = true))
    val state: StateFlow<TasksUiState> = mutableState.asStateFlow()
    private var observation: Job? = null

    private var refreshingSnapshot = false

    init { refresh() }

    fun acknowledgeNotice(notice: TasksNotice) {
        if (mutableState.value.notice == notice) mutableState.update { it.copy(notice = null) }
    }

    fun refresh() = viewModelScope.launch {
        if (refreshingSnapshot) return@launch
        refreshingSnapshot = true
        mutableState.update { it.copy(loading = true) }
        try {
            val snapshot = withContext(Dispatchers.IO) { automation.snapshot() }
            mutableState.update { it.copy(tasks = snapshot.tasks, loading = false, listLoadFailed = false) }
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
    fun runNow(task: AutomationTask) = manage(task.id, TaskManagementAction.RUN_NOW) {
        AutomationUiCommand.RunNow(task.id, task.scheduleGeneration)
    }
    fun approveBlocked(task: AutomationTask) {
        val review = task.reviewableApproval ?: return
        manage(task.id, TaskManagementAction.APPROVE) {
            AutomationUiCommand.ApproveBlocked(
                task.id, task.scheduleGeneration, review.executionId, review.blockedSequence,
            )
        }
    }

    private fun manage(id: String, action: TaskManagementAction, command: () -> AutomationUiCommand) {
        if (id in mutableState.value.busyIds) return
        mutableState.update { it.copy(busyIds = it.busyIds + id, notice = null, managementFailed = false, managementError = null, failedAction = null) }
        viewModelScope.launch {
            try {
                val result = runTaskManagementOperation({ automation.submit(command()) }, {
                    automation.snapshot().tasks
                })
                mutableState.update { it.copy(
                    tasks = result.tasks ?: it.tasks,
                    managementFailed = result.failed,
                    managementError = result.failureMessage,
                    failedAction = action.takeIf { result.failed || !result.accepted },
                    notice = when {
                        result.accepted -> action.success
                        result.failed -> TasksNotice.OPERATION_FAILED
                        else -> TasksNotice.OPERATION_REJECTED
                    },
                ) }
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
                    mutableState.update { it.copy(tasks = snapshot.tasks) }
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
        onComplete: (Boolean) -> Unit,
    ) {
        if (mutableState.value.savingEditor) return
        // A refreshed list can already contain a different schedule under this ID.
        // Only the frame that opened the editor can identify the intended version.
        mutableState.update { it.copy(savingEditor = true, managementFailed = false, managementError = null, failedAction = null) }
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
                            editingId == null && expectedGeneration == null ->
                                automation.submit(AutomationUiCommand.Create(null, schedule))
                            editingId.isNullOrBlank() || expectedGeneration == null -> AutomationUiReceipt.Rejected(
                                com.labteto.dshmobile.uicontract.UiAutomationRejection.STALE_TASK)
                            else -> automation.submit(AutomationUiCommand.Update(
                                editingId, expectedGeneration, schedule))
                        }
                    },
                    readTasks = { automation.snapshot().tasks },
                )
                mutableState.update { it.copy(
                    tasks = result.tasks ?: it.tasks,
                    managementFailed = result.failed,
                    managementError = result.failureMessage,
                ) }
                onComplete(result.accepted)
            } finally {
                mutableState.update { it.copy(savingEditor = false) }
            }
        }
    }
}
