package com.labteto.dshmobile.ui.screens.tasks

import androidx.compose.foundation.shape.RoundedCornerShape

import com.shenyan.designsystem.foundation.SyMetric



import com.labteto.dshmobile.ui.components.FeatureBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import com.shenyan.designsystem.components.SyFlatSurface
import com.shenyan.designsystem.components.SySkeletonCard
import com.shenyan.designsystem.components.SyPullRefresh
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.labteto.dshmobile.R
import com.labteto.dshmobile.automation.AutomationMode
import com.labteto.dshmobile.automation.AutomationScheduleType
import com.labteto.dshmobile.automation.AutomationStatus
import com.labteto.dshmobile.automation.AutomationTask
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.shenyan.SySegment
import com.labteto.dshmobile.ui.shenyan.SySegmented
import com.labteto.dshmobile.ui.shenyan.SyToastHost
import com.labteto.dshmobile.ui.shenyan.SyTopBar
import com.shenyan.designsystem.components.SyIconButton
import com.labteto.dshmobile.ui.shenyan.SyPopupMenu
import com.labteto.dshmobile.ui.shenyan.SyMenuItem
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.shenyan.rememberSyToast
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.withReadingWeight
import com.labteto.dshmobile.ui.theme.rootSurface
import android.text.format.DateFormat
import androidx.compose.ui.platform.LocalContext
import java.util.Date

/** Device-side view filter only; never changes the persisted task's real status. */
internal enum class WorkTaskListFilter { ALL, SCHEDULED, RUNNING, PAUSED }

internal fun workTaskMatchesFilter(status: AutomationStatus, filter: WorkTaskListFilter): Boolean =
    when (filter) {
        WorkTaskListFilter.ALL -> true
        WorkTaskListFilter.SCHEDULED ->
            status == AutomationStatus.SCHEDULED || status == AutomationStatus.QUEUED
        WorkTaskListFilter.RUNNING ->
            status == AutomationStatus.RUNNING || status == AutomationStatus.WAITING_USER
        WorkTaskListFilter.PAUSED -> status == AutomationStatus.PAUSED
    }

@Composable
fun TasksScreen(
    onClose: () -> Unit,
    onOpenSession: (String) -> Unit = {},
    onCreateViaChat: ((String) -> Unit)? = null,
    initialMode: AutomationMode? = null,
    initialSelectedTaskId: String? = null,
    entryRequest: Int = 0,
    handleRootSystemBack: Boolean = true,
    viewModel: TasksViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    WorkTasksScreen(
        initialMode = initialMode,
        state = state,
        viewModel = viewModel,
        onClose = onClose,
        onOpenSession = onOpenSession,
        onCreateViaChat = onCreateViaChat,
        handleRootSystemBack = handleRootSystemBack,
        initialSelectedTaskId = initialSelectedTaskId,
        entryRequest = entryRequest,
    )
}

@Composable
private fun WorkTasksScreen(
    initialMode: AutomationMode?,
    state: TasksUiState,
    viewModel: TasksViewModel,
    onClose: () -> Unit,
    onOpenSession: (String) -> Unit,
    onCreateViaChat: ((String) -> Unit)?,
    handleRootSystemBack: Boolean,
    initialSelectedTaskId: String?,
    entryRequest: Int,
) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    val (archived, visibleTasks) = remember(state.tasks) { state.tasks.partition { it.isReadOnlyArchive } }
    var showArchive by com.labteto.dshmobile.ui.components.rememberNavigationEntryState(
        initialMode != null && initialMode != AutomationMode.WORK, entryRequest,
    )
    var exportTaskId by rememberSaveable { mutableStateOf<String?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val requestedId = exportTaskId
        exportTaskId = null
        if (uri != null && requestedId != null) viewModel.exportArchive(requestedId, uri)
    }
    var listFilter by rememberSaveable { mutableStateOf(WorkTaskListFilter.ALL) }
    val filteredTasks = visibleTasks.filter { workTaskMatchesFilter(it.status, listFilter) }
    val chatCreatePrompt = stringResource(R.string.tasks_create_chat_prompt)
    val createFromChat = { if (onCreateViaChat != null) onCreateViaChat(chatCreatePrompt) else Unit }
    val createInvalidMessage = stringResource(R.string.tasks_create_invalid)
    var showCreate by com.labteto.dshmobile.ui.components.rememberNavigationEntryState(false, entryRequest)
    var selectedTaskId by com.labteto.dshmobile.ui.components.rememberNavigationEntryState(initialSelectedTaskId, entryRequest)
    // Drawer search may arrive before the first snapshot. Never erase a pending deep link
    // during loading or silently translate an old target into a live conversation.
    val selectedTask = state.tasks.firstOrNull { it.id == selectedTaskId }
    LaunchedEffect(state.loading, state.listLoadFailed, selectedTask, selectedTaskId, archived.isEmpty()) {
        if (!state.loading && !state.listLoadFailed) {
            if (selectedTaskId != null && selectedTask == null) selectedTaskId = null
            if (archived.isEmpty()) showArchive = false
            else if (selectedTask != null) showArchive = selectedTask.isReadOnlyArchive
        }
    }
    var createMenuOpen by rememberSaveable { mutableStateOf(false) }
    val editingTaskIdState = rememberSaveable { mutableStateOf<String?>(null) }
    val editingGenerationState = rememberSaveable { mutableStateOf<Long?>(null) }
    val promptState = rememberSaveable { mutableStateOf("") }
    val cadenceState = rememberSaveable { mutableStateOf(AutomationCadence.ONCE) }
    val firstRunAtState = rememberSaveable {
        mutableStateOf(System.currentTimeMillis() + 60L * 60_000L)
    }
    val customHoursState = rememberSaveable { mutableStateOf("6") }
    val notifyState = rememberSaveable { mutableStateOf(true) }
    val createErrorState = rememberSaveable { mutableStateOf<String?>(null) }
    val editorState = TaskEditorStateRefs(
        editingTaskId = editingTaskIdState,
        editingGeneration = editingGenerationState,
        prompt = promptState,
        cadence = cadenceState,
        firstRunAt = firstRunAtState,
        customHours = customHoursState,
        notify = notifyState,
        createError = createErrorState,
    )
    fun resetEditor() {
        showCreate = false
        editingTaskIdState.value = null
        editingGenerationState.value = null
        promptState.value = ""
        cadenceState.value = AutomationCadence.ONCE
        firstRunAtState.value = System.currentTimeMillis() + 60L * 60_000L
        customHoursState.value = "6"
        notifyState.value = true
        createErrorState.value = null
    }
    fun startCreate() {
        resetEditor()
        showCreate = true
    }
    fun startEdit(task: AutomationTask) {
        if (task.isReadOnlyArchive) return
        editingTaskIdState.value = task.id
        editingGenerationState.value = task.scheduleGeneration
        promptState.value = task.prompt
        cadenceState.value = cadenceForTask(task)
        firstRunAtState.value = maxOf(
            task.nextRunAt,
            System.currentTimeMillis() + 60_000L,
        )
        customHoursState.value = customHoursForTask(task)
        notifyState.value = task.notify
        createErrorState.value = null
        showCreate = true
    }
    val navigateBack = {
        when {
            showCreate -> resetEditor()
            selectedTaskId != null -> selectedTaskId = null
            showArchive -> showArchive = false
            else -> onClose()
        }
    }
    FeatureBackHandler(enabled = showCreate || selectedTaskId != null || showArchive || handleRootSystemBack) { navigateBack() }

    val toast = rememberSyToast()
    val archiveExportFailure = stringResource(R.string.tasks_archive_export_failed)
    val noticeMessage = state.notice?.let { notice ->
        stringResource(
            when (notice) {
                TasksNotice.EXPORTED -> R.string.tasks_archive_exported
                TasksNotice.EXPORT_FAILED -> R.string.tasks_archive_export_failed
                TasksNotice.CANCELLED -> R.string.tasks_cancelled
                TasksNotice.MISSING -> R.string.tasks_missing
                TasksNotice.RUN_STARTED -> R.string.tasks_run_started
                TasksNotice.RUN_FAILED -> R.string.tasks_run_now_failed
                TasksNotice.PAUSED -> R.string.tasks_paused_notice
                TasksNotice.RESUMED -> R.string.tasks_resumed_notice
                TasksNotice.OPERATION_FAILED -> R.string.tasks_operation_failed
                TasksNotice.OPERATION_REJECTED -> R.string.tasks_operation_rejected
            },
        )
    }
    LaunchedEffect(state.notice, noticeMessage) {
        state.notice?.let { notice ->
            noticeMessage?.let(toast.second)
            viewModel.acknowledgeNotice(notice)
        }
    }

    Box(Modifier.fillMaxSize()) {
        SyFlatSurface(Modifier.fillMaxSize(), color = colors.rootSurface()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .safeDrawingPadding(),
            ) {
                Box(Modifier.fillMaxWidth()) {
                    SyTopBar(
                        title = stringResource(
                            if (showCreate) {
                                if (editingTaskIdState.value != null) R.string.tasks_edit else R.string.tasks_new
                            } else if (selectedTask != null) R.string.tasks_details
                            else if (showArchive) R.string.tasks_archive_title else R.string.tasks_title,
                        ),
                        onBack = navigateBack,
                        backContentDescription = stringResource(R.string.common_back),
                        largeTitle = false,
                        backIcon = if (showCreate || selectedTask != null || showArchive) FeatherIcons.ChevronLeft else FeatherIcons.X,
                    )
                    if (!showCreate && selectedTask == null && !showArchive) {
                        Box(Modifier.align(Alignment.CenterEnd)) {
                            SyIconButton(
                                icon = FeatherIcons.Plus,
                                contentDescription = stringResource(R.string.tasks_new),
                                onClick = { createMenuOpen = true },
                                tint = colors.text,
                            )
                            SyPopupMenu(
                                expanded = createMenuOpen,
                                onDismiss = { createMenuOpen = false },
                                items = listOf(
                                    SyMenuItem(
                                        text = stringResource(R.string.tasks_create_manual),
                                        icon = FeatherIcons.Edit3,
                                        onClick = ::startCreate,
                                    ),
                                ) + if (onCreateViaChat != null) listOf(
                                    SyMenuItem(
                                        text = stringResource(R.string.tasks_create_via_chat),
                                        icon = FeatherIcons.MessageCircle,
                                        onClick = createFromChat,
                                    ),
                                ) else emptyList(),
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f)
                        .padding(horizontal = SyMetric.gapSection, vertical = SyMetric.gapLg),
                    verticalArrangement = Arrangement.spacedBy(SyMetric.gapLg),
                ) {
                    TaskManagementFeedback(
                        state, onRefresh = { viewModel.refresh() }, showNotice = false, showLoading = false,
                    )
                    if (!showCreate && selectedTask == null && !showArchive && archived.isNotEmpty()) {
                        SyButton(
                            text = stringResource(R.string.tasks_archive_title) + " · " + archived.size,
                            onClick = { showArchive = true },
                            variant = SyButtonVariant.Outline,
                        )
                    }
                    when {
                        state.loading && state.tasks.isEmpty() && !showCreate -> {
                            Text(stringResource(R.string.common_loading), style = SyType.small13)
                            SySkeletonCard(Modifier.fillMaxWidth(), includeImage = false)
                        }
                        state.listLoadFailed && state.tasks.isEmpty() && !showCreate -> Unit
                        showCreate -> TaskEditorPane(
                            state = editorState,
                            viewModel = viewModel,
                            createInvalidMessage = createInvalidMessage,
                            saving = state.savingEditor,
                            onReset = ::resetEditor,
                        )
                        selectedTask?.isReadOnlyArchive == true -> ArchivedTaskDetails(
                            task = selectedTask,
                            enabled = exportTaskId == null && selectedTask.id !in state.busyIds,
                            onExport = {
                                exportTaskId = selectedTask.id
                                try {
                                    export.launch("task-history-${selectedTask.createdAt}.json")
                                } catch (_: android.content.ActivityNotFoundException) {
                                    exportTaskId = null
                                    toast.second(archiveExportFailure)
                                }
                            },
                        )
                        showArchive && selectedTask == null -> LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
                        ) {
                            items(archived, key = AutomationTask::id) { task ->
                                TaskSummaryRow(task = task, onClick = { selectedTaskId = task.id })
                            }
                        }
                        visibleTasks.isEmpty() -> SyPullRefresh(
                            refreshing = state.loading, onRefresh = { viewModel.refresh() },
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        ) {
                            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                                TaskEmptyState(
                                    onManualCreate = ::startCreate,
                                    onCreateViaChat = onCreateViaChat?.let { createFromChat },
                                )
                            }
                        }
                        selectedTask != null -> Column(
                            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        ) {
                            TaskCard(
                                task = selectedTask,
                                enabled = selectedTask.id !in state.busyIds,
                                onCancel = { viewModel.cancel(selectedTask) },
                                onPause = { viewModel.pause(selectedTask) },
                                onResume = { viewModel.resume(selectedTask) },
                                onRunNow = { viewModel.runNow(selectedTask) },
                                onEdit = { startEdit(selectedTask) },
                                onOpenSession = onOpenSession,
                                onApproveBlocked = { viewModel.approveBlocked(selectedTask) },
                            )
                        }
                        else -> Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(SyMetric.gapLg),
                        ) {
                            // Screen 19: show the real schedule state in the same glass tab
                            // language as the work/history pages; never fabricate budget figures.
                            val statusFilters = WorkTaskListFilter.entries
                            val titles = listOf(
                                stringResource(R.string.tasks_filter_all),
                                stringResource(R.string.tasks_filter_scheduled),
                                stringResource(R.string.tasks_filter_running),
                                stringResource(R.string.tasks_filter_paused),
                            )
                            SySegmented(
                                segments = statusFilters.mapIndexed { index, filter ->
                                    SySegment(filter.name, "${titles[index]} · ${visibleTasks.count { workTaskMatchesFilter(it.status, filter) }}")
                                },
                                selectedKey = listFilter.name,
                                onSelect = { key ->
                                    listFilter = WorkTaskListFilter.entries.firstOrNull { it.name == key }
                                        ?: WorkTaskListFilter.ALL
                                },
                                role = Role.Tab,
                                stretch = true,
                                hapticOnChange = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            SyPullRefresh(
                                refreshing = state.loading, onRefresh = { viewModel.refresh() },
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                            ) {
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = SyMetric.gapLg),
                                    verticalArrangement = Arrangement.spacedBy(SyMetric.gapLg),
                                ) {
                                    if (filteredTasks.isEmpty()) item(key = "empty-filter") {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(SyMetric.gapSection),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
                                        ) {
                                            Text(stringResource(R.string.tasks_filter_empty),
                                                style = SyType.small13.withReadingWeight(), color = colors.textSecondary)
                                            SyButton(stringResource(R.string.tasks_filter_all),
                                                onClick = { listFilter = WorkTaskListFilter.ALL },
                                                variant = SyButtonVariant.Outline)
                                        }
                                    }
                                    items(filteredTasks, key = AutomationTask::id) { task ->
                                        TaskSummaryRow(task = task, onClick = { selectedTaskId = task.id })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        SyToastHost(toast, Modifier.safeDrawingPadding())
    }
}

@Composable
private fun TaskEmptyState(
    onManualCreate: () -> Unit,
    onCreateViaChat: (() -> Unit)?,
) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.align(Alignment.Center).fillMaxWidth()
                .padding(horizontal = SyMetric.gapPage),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
        ) {
            Image(
                painter = painterResource(R.drawable.ic_ui_task_empty),
                contentDescription = null,
                colorFilter = ColorFilter.tint(colors.textTertiary.copy(alpha = 0.72f)),
                modifier = Modifier.padding(bottom = SyMetric.gapLg),
            )
            Text(
                stringResource(R.string.tasks_empty_title),
                style = SyType.base16Strong.withReadingWeight(),
                color = colors.text,
                textAlign = TextAlign.Center,
            )
            Text(
                stringResource(R.string.tasks_empty_subtitle),
                style = SyType.small13.withReadingWeight(),
                color = colors.textTertiary,
                textAlign = TextAlign.Center,
            )
        }
        Column(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .padding(bottom = SyMetric.gapLg),
            verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
        ) {
            SyButton(
                text = stringResource(R.string.tasks_create_manual),
                onClick = onManualCreate,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            )
            if (onCreateViaChat != null) {
                SyButton(
                    text = stringResource(R.string.tasks_create_via_chat),
                    onClick = onCreateViaChat,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    variant = SyButtonVariant.Outline,
                )
            }
        }
    }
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

private fun customHoursForTask(task: AutomationTask): String =
    maxOf(1L, (task.recurringMinutes ?: 6L * 60L) / 60L).toString()

@Composable
internal fun taskDateTime(time: Long): String {
    val context = LocalContext.current
    val date = Date(time)
    return stringResource(R.string.tasks_date_time_display,
        DateFormat.getDateFormat(context).format(date), DateFormat.getTimeFormat(context).format(date))
}
