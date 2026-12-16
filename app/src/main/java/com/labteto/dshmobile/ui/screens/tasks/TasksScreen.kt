package com.labteto.dshmobile.ui.screens.tasks

import com.shenyan.designsystem.foundation.SyMetric

import com.labteto.dshmobile.ui.components.FeatureBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.focusable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import com.shenyan.designsystem.components.SyFlatSurface
import com.shenyan.designsystem.components.SySkeletonCard
import com.shenyan.designsystem.components.SyPullRefresh
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.labteto.dshmobile.R
import com.labteto.dshmobile.automation.AutomationMode
import com.labteto.dshmobile.automation.AutomationTask
import com.labteto.dshmobile.ui.shenyan.SyToastHost
import com.shenyan.designsystem.components.LocalTrailChromeActions
import com.shenyan.designsystem.components.TrailIconAction
import com.shenyan.designsystem.components.TrailTopBar
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.shenyan.rememberSyToast
import android.text.format.DateFormat
import androidx.compose.ui.platform.LocalContext
import java.util.Date
import com.labteto.dshmobile.uicontract.UiActiveWork
import kotlinx.coroutines.flow.Flow

@Composable
internal fun TasksScreen(
    onClose: () -> Unit,
    onOpenSession: (String, TaskSessionVisit) -> Unit,
    onCreateViaChat: ((String) -> Unit)? = null,
    initialMode: AutomationMode? = null,
    initialSection: TaskBoardSection? = null,
    initialSelectedTaskId: String? = null,
    initialReviewReference: String? = null,
    entryRequest: Int = 0,
    handleRootSystemBack: Boolean = true,
    viewModel: TasksViewModel = hiltViewModel(),
    sources: TaskBoardSources = TaskBoardSources(),
    onOpenEvidence: (() -> Unit)? = null,
    listReturn: TaskListReturn? = null,
    onListReturnConsumed: (TaskListReturn) -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val activeFlow: Flow<List<UiActiveWork>?> = viewModel.activeWork
    val active by activeFlow.collectAsStateWithLifecycle(initialValue = null)
    WorkTasksScreen(
        active = active.orEmpty(),
        liveRowsReady = active != null,
        listReturn = listReturn,
        onListReturnConsumed = onListReturnConsumed,
        sources = sources,
        onOpenEvidence = onOpenEvidence,
        initialMode = initialMode,
        initialSection = initialSection,
        state = state,
        viewModel = viewModel,
        onClose = onClose,
        onOpenSession = onOpenSession,
        onCreateViaChat = onCreateViaChat,
        handleRootSystemBack = handleRootSystemBack,
        initialSelectedTaskId = initialSelectedTaskId,
        initialReviewReference = initialReviewReference,
        entryRequest = entryRequest,
    )
}

@Composable
private fun WorkTasksScreen(
    active: List<UiActiveWork>,
    liveRowsReady: Boolean,
    listReturn: TaskListReturn?,
    onListReturnConsumed: (TaskListReturn) -> Unit,
    sources: TaskBoardSources,
    onOpenEvidence: (() -> Unit)?,
    initialMode: AutomationMode?,
    initialSection: TaskBoardSection?,
    state: TasksUiState,
    viewModel: TasksViewModel,
    onClose: () -> Unit,
    onOpenSession: (String, TaskSessionVisit) -> Unit,
    onCreateViaChat: ((String) -> Unit)?,
    handleRootSystemBack: Boolean,
    initialSelectedTaskId: String?,
    initialReviewReference: String?,
    entryRequest: Int,
) {
    val colors = LocalTrailColors.current
    val rows = remember(state.tasks, active) { taskBoardRows(state.tasks, active) }
    var chosenSection by com.labteto.dshmobile.ui.components.rememberNavigationEntryState<TaskBoardSection?>(
        initialSection ?: if (initialMode != null && initialMode != AutomationMode.WORK) TaskBoardSection.HISTORY else null,
        entryRequest,
    )
    val boardSection = chosenSection ?: rows.minByOrNull { it.section.ordinal }?.section
        ?: TaskBoardSection.PENDING
    var exportTaskId by rememberSaveable { mutableStateOf<String?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val requestedId = exportTaskId
        exportTaskId = null
        if (uri != null && requestedId != null) viewModel.exportArchive(requestedId, uri)
    }
    val chatCreatePrompt = stringResource(R.string.tasks_create_chat_prompt)
    val createFromChat = { if (onCreateViaChat != null) onCreateViaChat(chatCreatePrompt) else Unit }
    val createInvalidMessage = stringResource(R.string.tasks_create_invalid)
    var showCreate by com.labteto.dshmobile.ui.components.rememberNavigationEntryState(false, entryRequest)
    var selectedTaskId by com.labteto.dshmobile.ui.components.rememberNavigationEntryState(initialSelectedTaskId, entryRequest)
    var reviewReference by com.labteto.dshmobile.ui.components.rememberNavigationEntryState(
        initialReviewReference, entryRequest,
    )
    fun selectTask(id: String?) {
        reviewReference = null
        selectedTaskId = id
    }
    var taskOrigin by remember(entryRequest) { mutableStateOf<TrailTaskOrigin?>(null) }
    var detailBounds by remember(entryRequest) { mutableStateOf<Rect?>(null) }
    var taskTrace by remember(entryRequest) { mutableStateOf<TrailTaskTrace?>(null) }
    var restoreTaskFocus by remember(entryRequest) { mutableStateOf<TrailTaskOrigin?>(null) }
    val visualSample = remember(entryRequest) { TrailTaskVisualSample() }
    val boardHeadingFocus = remember { FocusRequester() }
    var boardHeadingRequest by remember(entryRequest) { mutableIntStateOf(0) }
    // Drawer search may arrive before the first snapshot. Never erase a pending deep link
    // during loading or silently translate an old target into a live conversation.
    val selectedTask = state.tasks.firstOrNull {
        it.id == selectedTaskId && (reviewReference == null || it.reviewKey?.reference == reviewReference)
    }
    val sourceVisit = remember(entryRequest, boardSection, selectedTask, showCreate) {
        TaskSessionVisit(entryRequest, boardSection, selectedTask)
    }
    var activeListVisit by remember(sourceVisit) { mutableStateOf<TaskSessionVisit?>(null) }
    DisposableEffect(sourceVisit) {
        onDispose {
            activeListVisit?.retire()
            sourceVisit.retire()
        }
    }
    val enterSession: (String) -> Unit = { sessionId ->
        if (sourceVisit.canOpen(sessionId, entryRequest)) onOpenSession(sessionId, sourceVisit)
    }
    fun enterListSession(sessionId: String, origin: TaskListOrigin?) {
        if (!sourceVisit.canOpen(sessionId, entryRequest)) return
        activeListVisit?.retire()
        val visit = TaskSessionVisit(entryRequest, boardSection, task = null, listOrigin = origin)
        if (!visit.canOpen(sessionId, entryRequest)) return
        activeListVisit = visit
        onOpenSession(sessionId, visit)
    }
    fun resultOwner(row: TaskBoardRow.Result): AutomationTask? = viewModel.state.value.tasks.firstOrNull {
        it.id == row.taskId && it.createdAt == row.taskCreatedAt && it.scheduleGeneration == row.taskGeneration
    }
    fun finishListReturn(request: TaskListReturn, focused: Boolean) {
        if (listReturn !== request) return
        onListReturnConsumed(request)
        if (!focused) boardHeadingRequest++
    }
    LaunchedEffect(listReturn, state.loading, state.listLoadFailed) {
        if (listReturn != null && !state.loading && state.listLoadFailed) finishListReturn(listReturn, false)
    }
    LaunchedEffect(state.loading, state.listLoadFailed, selectedTask, selectedTaskId) {
        if (!state.loading && !state.listLoadFailed) {
            if (selectedTaskId != null && selectedTask == null) {
                taskOrigin = null
                detailBounds = null
                taskTrace = null
                restoreTaskFocus = null
                boardHeadingRequest++
                selectTask(null)
            }
            if (selectedTask != null && chosenSection == null) chosenSection = selectedTask.boardSection
        }
    }
    val taskBoardState = rememberSaveableStateHolder()
    var editorVisit by remember(entryRequest) { mutableStateOf(TaskEditorVisit()) }
    val frameVisit = editorVisit
    DisposableEffect(frameVisit) { onDispose { frameVisit.retire() } }
    val editingTaskIdState = rememberSaveable { mutableStateOf<String?>(null) }
    val editingGenerationState = rememberSaveable { mutableStateOf<Long?>(null) }
    val promptState = rememberSaveable { mutableStateOf("") }
    val cadenceState = rememberSaveable { mutableStateOf(AutomationCadence.ONCE) }
    val firstRunAtState = rememberSaveable {
        mutableStateOf(System.currentTimeMillis() + 60L * 60_000L)
    }
    val editSchedule = rememberSaveable { mutableStateOf<TaskEditSchedule?>(null) }
    val customMinutesState = rememberSaveable { mutableStateOf("360") }
    val notifyState = rememberSaveable { mutableStateOf(true) }
    val createErrorState = rememberSaveable { mutableStateOf<String?>(null) }
    val editorState = TaskEditorStateRefs(
        editingTaskId = editingTaskIdState,
        editingGeneration = editingGenerationState,
        prompt = promptState,
        cadence = cadenceState,
        firstRunAt = firstRunAtState,
        editSchedule = editSchedule,
        customMinutes = customMinutesState,
        notify = notifyState,
        createError = createErrorState,
    )
    fun resetEditor() {
        editorVisit.retire()
        showCreate = false
        editingTaskIdState.value = null
        editingGenerationState.value = null
        promptState.value = ""
        cadenceState.value = AutomationCadence.ONCE
        firstRunAtState.value = System.currentTimeMillis() + 60L * 60_000L
        editSchedule.value = null
        customMinutesState.value = "360"
        notifyState.value = true
        createErrorState.value = null
    }
    fun startCreate() {
        if (state.awaitingCreate) return
        listReturn?.let(onListReturnConsumed)
        resetEditor()
        editorVisit = TaskEditorVisit()
        showCreate = true
    }
    fun startEdit(task: AutomationTask) {
        if (task.isReadOnlyArchive || state.busy(task.id)) return
        editorVisit.retire()
        editorVisit = TaskEditorVisit()
        editingTaskIdState.value = task.id
        editingGenerationState.value = task.scheduleGeneration
        promptState.value = task.prompt
        val seed = TaskEditSchedule.from(task)
        editSchedule.value = seed
        cadenceState.value = seed.cadence
        firstRunAtState.value = seed.nextRunAt
        customMinutesState.value = seed.customMinutes
        notifyState.value = task.notify
        createErrorState.value = null
        showCreate = true
    }
    val navigateBack = {
        when {
            showCreate -> if (frameVisit === editorVisit) resetEditor() else Unit
            selectedTaskId != null -> {
                val current = selectedTask?.trailObjectKey(boardSection, entryRequest)
                restoreTaskFocus = taskOrigin?.takeIf { it.matches(current) }
                detailBounds = visualSample.current(taskTrace) ?: detailBounds
                if (restoreTaskFocus == null) {
                    taskOrigin = null
                    detailBounds = null
                    boardHeadingRequest++
                }
                taskTrace = null
                selectTask(null)
            }
            else -> onClose()
        }
    }
    FeatureBackHandler(enabled = showCreate || selectedTaskId != null || handleRootSystemBack) { navigateBack() }

    val toast = rememberSyToast()
    val expiredHint = stringResource(R.string.tasks_review_expired)
    val archiveExportFailure = stringResource(R.string.tasks_archive_export_failed)
    val noticeMessage = state.notice?.let { stringResource(it.messageResource()) }
    LaunchedEffect(state.notice, noticeMessage) {
        state.notice?.let { notice ->
            noticeMessage?.let(toast.second)
            viewModel.acknowledgeNotice(notice)
        }
    }

    val chrome = LocalTrailChromeActions.current
    val isChild = showCreate || selectedTaskId != null
    LaunchedEffect(isChild, boardHeadingRequest) {
        if (!isChild && boardHeadingRequest != 0) {
            boardHeadingFocus.requestFocus()
            boardHeadingRequest = 0
        }
    }
    val detailOrigin = taskOrigin?.takeIf {
        !showCreate && it.matches(selectedTask?.trailObjectKey(boardSection, entryRequest))
    }
    val directEntry = initialMode != null || initialSection != null || initialSelectedTaskId != null ||
        initialReviewReference != null
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val pageInset = TrailSpace.pageInset(maxWidth)
        SyFlatSurface(Modifier.fillMaxSize(), color = colors.paper) {
            Column(
                Modifier
                    .fillMaxSize()
                    .safeDrawingPadding(),
            ) {
                TrailTopBar(
                    title = stringResource(
                        if (showCreate) {
                            if (editingTaskIdState.value != null) R.string.tasks_edit else R.string.tasks_new
                        } else if (selectedTaskId != null) R.string.tasks_details
                        else R.string.trail_tasks_anchor_title,
                    ),
                    modifier = if (detailOrigin == null) Modifier else Modifier.onGloballyPositioned { layout ->
                        // The active detail's heading is the actual destination. Do not retain controls as an exit layer.
                        val nextBounds = layout.boundsInRoot()
                        if (detailBounds == null) taskTrace = trailTaskTrace(detailOrigin.bounds, nextBounds, closing = false)
                        detailBounds = nextBounds
                    },
                    onBack = if (isChild || directEntry || (handleRootSystemBack && !chrome.isAnchorRoot)) navigateBack else null,
                    actions = {
                        if (!isChild) {
                            if (rows.isNotEmpty() && !(state.listLoadFailed && state.tasks.isEmpty())) {
                                TaskCreateAction(::startCreate, onCreateViaChat?.let { createFromChat },
                                    !state.awaitingCreate, compact = true)
                            }
                            chrome.onManage?.let {
                                TrailIconAction(
                                    icon = FeatherIcons.MoreVertical,
                                    label = stringResource(R.string.trail_tasks_manage),
                                    onClick = it,
                                )
                            }
                        }
                    },
                )

                Column(
                    modifier = Modifier.weight(1f)
                        .padding(horizontal = pageInset, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(SyMetric.gapLg),
                ) {
                    if (!isChild) Text(
                        stringResource(R.string.tasks_title),
                        modifier = Modifier.focusRequester(boardHeadingFocus).focusable().semantics { heading() },
                        color = colors.text, style = TrailType.display.withTrailReadingWeight(),
                    )
                    // A late failure from a previous visit must not be attributed to this draft.
                    if (!showCreate || frameVisit.attempted || (editingTaskIdState.value == null && state.awaitingCreate)) {
                        TaskManagementFeedback(
                            state, onRefresh = { viewModel.refresh() }, showNotice = false, showLoading = false,
                            visibleTaskId = if (showCreate) editingTaskIdState.value else selectedTask?.id,
                        )
                    }
                    when {
                        state.loading && state.tasks.isEmpty() && !showCreate -> {
                            Text(stringResource(R.string.common_loading), style = TrailType.support.withTrailReadingWeight(), color = colors.supporting)
                            SySkeletonCard(Modifier.fillMaxWidth(), includeImage = false)
                        }
                        state.listLoadFailed && state.tasks.isEmpty() && !showCreate -> Unit
                        showCreate -> TaskEditorPane(
                            state = editorState,
                            viewModel = viewModel,
                            createInvalidMessage = createInvalidMessage,
                            visit = frameVisit,
                            saveInProgress = state.savingEditor,
                            onReset = { if (frameVisit === editorVisit) resetEditor() },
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
                        selectedTask != null -> Column(
                            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        ) {
                            val review = selectedTask.reviewKey
                            var summary by remember(review) {
                                mutableStateOf<com.labteto.dshmobile.uicontract.UiTaskApproval?>(null)
                            }
                            var checking by remember(review) { mutableStateOf(review != null) }
                            LaunchedEffect(review) {
                                if (review != null) {
                                    summary = viewModel.reviewSummary(review)
                                    checking = false
                                }
                            }
                            TaskCard(
                                task = selectedTask,
                                source = sources.forTask(selectedTask),
                                runSource = sources.record(selectedTask.workSessionId),
                                receiptSource = sources::receipt,
                                approval = summary,
                                checkingApproval = checking,
                                enabled = !state.busy(selectedTask.id),
                                onCancel = { viewModel.cancel(selectedTask) },
                                onPause = { viewModel.pause(selectedTask) },
                                onResume = { viewModel.resume(selectedTask) },
                                onRunNow = { viewModel.runNow(selectedTask) },
                                onEdit = { startEdit(selectedTask) },
                                onOpenSession = enterSession,
                                onApproveBlocked = { viewModel.approveBlocked(selectedTask) },
                                onRejectBlocked = { viewModel.rejectBlocked(selectedTask) },
                                onStopDelivery = { viewModel.stopDelivery(selectedTask) },
                                onPauseAfter = { viewModel.pauseAfter(selectedTask) },
                            )
                        }
                        else -> SyPullRefresh(
                            refreshing = state.loading, onRefresh = { viewModel.refresh() },
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        ) {
                            taskBoardState.SaveableStateProvider("task-board") {
                                TaskBoardContent(
                                    rows = rows,
                                    section = boardSection,
                                    sources = sources,
                                    onSelect = {
                                        listReturn?.let(onListReturnConsumed)
                                        chosenSection = it
                                        restoreTaskFocus = null
                                        taskOrigin = null
                                        detailBounds = null
                                        taskTrace = null
                                    },
                                    onOpenPlan = { task, bounds ->
                                        listReturn?.let(onListReturnConsumed)
                                        chosenSection = boardSection
                                        restoreTaskFocus = null
                                        detailBounds = null
                                        taskTrace = null
                                        taskOrigin = TrailTaskOrigin(task.trailObjectKey(boardSection, entryRequest), bounds)
                                        selectTask(task.id)
                                    },
                                    onOpenWork = { row, origin ->
                                        val work = row.work
                                        if (viewModel.isCurrentTask(work)) {
                                            if (row.section == TaskBoardSection.RUNNING) enterListSession(work.sessionId, origin)
                                            else enterSession(work.sessionId)
                                        } else toast.second(expiredHint)
                                    },
                                    onOpenResult = { row, origin ->
                                        val session = row.receipt.sessionId
                                        if (!session.isNullOrBlank() && resultOwner(row)?.runReceipts?.contains(row.receipt) == true) enterListSession(session, origin)
                                        else toast.second(expiredHint)
                                    },
                                    listReturn = listReturn?.takeIf { it.entry == entryRequest },
                                    listReturnReady = !state.loading && !state.listLoadFailed &&
                                        (listReturn?.origin?.source !is TaskListSource.Live || liveRowsReady),
                                    onListReturnFinished = ::finishListReturn,
                                    isCurrentListRow = { row ->
                                        when (row) {
                                            is TaskBoardRow.Live -> viewModel.isCurrentTask(row.work)
                                            is TaskBoardRow.Result -> resultOwner(row)?.boardReceipt() == row.receipt
                                            is TaskBoardRow.Plan -> false
                                        }
                                    },
                                    onOpenEvidence = onOpenEvidence,
                                    onManualCreate = ::startCreate,
                                    onCreateViaChat = onCreateViaChat?.let { createFromChat },
                                    createEnabled = !state.awaitingCreate,
                                    entryRequest = entryRequest,
                                    restoreFocus = restoreTaskFocus,
                                    onOriginReturned = { origin, bounds, focused ->
                                        if (restoreTaskFocus === origin) {
                                            taskTrace = trailTaskTrace(detailBounds, bounds, closing = true)
                                            restoreTaskFocus = null
                                            taskOrigin = null
                                            detailBounds = null
                                            if (!focused) boardHeadingRequest++
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }
            }
        }
        TrailTaskSharedTrace(taskTrace, visualSample, Modifier.matchParentSize())
        SyToastHost(toast, Modifier.safeDrawingPadding())
    }
}

@Composable
internal fun taskDateTime(time: Long): String {
    val context = LocalContext.current
    val date = Date(time)
    return stringResource(R.string.tasks_date_time_display,
        DateFormat.getDateFormat(context).format(date), DateFormat.getTimeFormat(context).format(date))
}
