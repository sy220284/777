package com.labteto.dshmobile.ui.screens.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import kotlinx.coroutines.flow.first
import com.labteto.dshmobile.automation.AutomationTask
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.shenyan.SyMenuItem
import com.labteto.dshmobile.ui.shenyan.SyPopupMenu
import com.shenyan.designsystem.components.TrailIconAction
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailListRow
import com.shenyan.designsystem.components.TrailRule
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight

@Composable
internal fun TaskBoardContent(
    rows: List<TaskBoardRow>,
    section: TaskBoardSection,
    sources: TaskBoardSources,
    onSelect: (TaskBoardSection) -> Unit,
    onOpenPlan: (AutomationTask, Rect?) -> Unit,
    onOpenWork: (TaskBoardRow.Live, TaskListOrigin?) -> Unit,
    onOpenResult: (TaskBoardRow.Result, TaskListOrigin?) -> Unit,
    listReturn: TaskListReturn?,
    listReturnReady: Boolean,
    onListReturnFinished: (TaskListReturn, Boolean) -> Unit,
    isCurrentListRow: (TaskBoardRow) -> Boolean,
    onOpenEvidence: (() -> Unit)?,
    onManualCreate: () -> Unit,
    onCreateViaChat: (() -> Unit)?,
    createEnabled: Boolean,
    entryRequest: Int,
    restoreFocus: TrailTaskOrigin?,
    onOriginReturned: (TrailTaskOrigin, Rect?, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalTrailColors.current
    val visible = remember(rows, section) { rows.filter { it.section == section } }
    val histories = rememberSaveableStateHolder()
    Column(modifier) {
        TaskBoardTabs(section, onSelect)
        histories.SaveableStateProvider(section.name) {
            val listState = rememberLazyListState()
            val linkedFocus = remember(listReturn) { FocusRequester() }
            var linkedPositionReady by remember(listReturn) { mutableStateOf(false) }
            var linkedReturnConsumed by remember(listReturn) { mutableStateOf(false) }
            fun finishLinkedReturn(focused: Boolean) {
                val request = listReturn ?: return
                if (!linkedReturnConsumed) {
                    linkedReturnConsumed = true
                    onListReturnFinished(request, focused)
                }
            }
            val linkedIndex = visible.indexOfFirst { row ->
                listReturn != null && row.listSource() == listReturn.origin.source
            }
            val hasHistoryEvidence = section == TaskBoardSection.HISTORY && onOpenEvidence != null
            val focusClearance = with(LocalDensity.current) { TrailSpace.hit.roundToPx() }
            LaunchedEffect(listReturn, listReturnReady, linkedIndex, hasHistoryEvidence) {
                val request = listReturn ?: return@LaunchedEffect
                if (!listReturnReady || linkedReturnConsumed) return@LaunchedEffect
                linkedPositionReady = false
                val row = visible.getOrNull(linkedIndex)
                if (row == null || !isCurrentListRow(row)) {
                    finishLinkedReturn(false)
                    return@LaunchedEffect
                }
                val layout = snapshotFlow { listState.layoutInfo }.first { it.viewportSize.height > 0 }
                // Restore only a proven row, using its old viewport offset rather than a stale index.
                val maxOffset = (layout.viewportEndOffset - focusClearance).coerceAtLeast(0)
                val minOffset = (layout.viewportStartOffset + focusClearance - layout.viewportSize.height)
                    .coerceAtMost(maxOffset)
                val offset = request.origin.rowOffsetPx.coerceIn(minOffset, maxOffset)
                listState.scrollToItem(linkedIndex + if (hasHistoryEvidence) 1 else 0, -offset)
                if (listState.layoutInfo.visibleItemsInfo.none { it.key == row.key }) {
                    finishLinkedReturn(false)
                } else linkedPositionReady = true
            }
            LaunchedEffect(restoreFocus, visible) {
                val request = restoreFocus ?: return@LaunchedEffect
                val item = visible.firstOrNull { row ->
                    row is TaskBoardRow.Plan && request.matches(row.task.trailObjectKey(section, entryRequest))
                }
                val isVisible = item?.let { target ->
                    snapshotFlow { listState.layoutInfo }.first { it.viewportSize.height > 0 }
                        .visibleItemsInfo.any { it.key == target.key }
                } == true
                // Surviving scroll state owns the position; don't jump to a re-ordered or hidden row.
                if (!isVisible) onOriginReturned(request, null, false)
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().testTag("trail_task_board:" + section.name),
                contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
            ) {
                if (section == TaskBoardSection.HISTORY && onOpenEvidence != null) item(key = "evidence") {
                    TrailListRow(
                        title = stringResource(R.string.tasks_open_current_evidence),
                        leading = {
                            Icon(FeatherIcons.FileText, contentDescription = null, tint = colors.accent)
                        },
                        onClick = onOpenEvidence,
                    )
                }
                if (visible.isEmpty()) item(key = "empty") {
                    TaskEmptyState(
                        section = section,
                        onManualCreate = onManualCreate.takeIf { rows.isEmpty() },
                        onCreateViaChat = onCreateViaChat,
                        enabled = createEnabled,
                    )
                }
                items(visible, key = { it.key }) { row ->
                    val linkedRequest = listReturn?.takeIf { row.listSource() == it.origin.source }
                    var linkedModifier = Modifier.testTag("trail-task-list-source:" + row.key)
                    if (linkedRequest != null) {
                        var linkedPlaced by remember(linkedRequest) { mutableStateOf(false) }
                        LaunchedEffect(linkedRequest, linkedPlaced, linkedPositionReady) {
                            if (linkedPlaced && linkedPositionReady && !linkedReturnConsumed) {
                                val visibleNow = listState.layoutInfo.visibleItemsInfo.any { it.key == row.key }
                                finishLinkedReturn(visibleNow && isCurrentListRow(row) &&
                                    linkedFocus.requestFocus(FocusDirection.Enter))
                            }
                        }
                        linkedModifier = linkedModifier.focusRequester(linkedFocus)
                            .onGloballyPositioned { linkedPlaced = it.isAttached }
                    }
                    when (row) {
                        is TaskBoardRow.Plan -> {
                            val key = row.task.trailObjectKey(section, entryRequest)
                            val focus = remember(key) { FocusRequester() }
                            val bounds = remember(key) { TrailTaskRowBounds() }
                            val request = restoreFocus?.takeIf { it.matches(key) }
                            var placed by remember(key, request) { mutableStateOf<Rect?>(null) }
                            LaunchedEffect(request, placed) {
                                val area = placed ?: return@LaunchedEffect
                                if (request != null) onOriginReturned(request, area, focus.requestFocus(FocusDirection.Enter))
                            }
                            TaskSummaryRow(
                                task = row.task,
                                source = sources.forTask(row.task),
                                modifier = Modifier.focusRequester(focus)
                                    .testTag("trail-task-origin:" + row.task.id)
                                    .onGloballyPositioned {
                                        bounds.current = it.boundsInRoot()
                                        if (request != null) placed = bounds.current
                                    },
                                onClick = { onOpenPlan(row.task, bounds.current) },
                            )
                        }
                        is TaskBoardRow.Live -> {
                            val work = row.work
                            val title = when {
                                work.approvalId != null -> stringResource(R.string.tasks_review_request)
                                work.questionId != null -> stringResource(R.string.tasks_status_waiting_user)
                                work.title.isNotBlank() -> work.title
                                else -> stringResource(R.string.tasks_status_running)
                            }
                            TaskLinkedRow(
                                title = title,
                                source = sources.live(work),
                                detail = taskApprovalLabel(work.approval),
                                awaitingUser = work.approvalId != null || work.questionId != null,
                                modifier = linkedModifier,
                            ) { onOpenWork(row, listState.captureOrigin(row)) }
                        }
                        is TaskBoardRow.Result -> {
                            val receipt = row.receipt
                            if (!receipt.sessionId.isNullOrBlank()) TaskLinkedRow(
                                title = stringResource(R.string.tasks_run_history_item, taskDateTime(receipt.finishedAt),
                                    taskStatusLabel(receipt.status)),
                                source = sources.receipt(receipt),
                                detail = stringResource(R.string.tasks_open_result),
                                awaitingUser = false,
                                modifier = linkedModifier,
                            ) { onOpenResult(row, listState.captureOrigin(row)) }
                        }
                    }
                    TrailRule()
                }
            }
        }
    }
}

@Composable
internal fun TaskBoardTabs(section: TaskBoardSection, onSelect: (TaskBoardSection) -> Unit) {
    val colors = LocalTrailColors.current
    val labels = linkedMapOf(
        TaskBoardSection.PENDING to stringResource(R.string.tasks_board_pending),
        TaskBoardSection.RUNNING to stringResource(R.string.tasks_board_running),
        TaskBoardSection.SCHEDULED to stringResource(R.string.tasks_board_scheduled),
        TaskBoardSection.HISTORY to stringResource(R.string.tasks_board_history),
    )
    val selectedStyle = TrailType.rowTitle.withTrailReadingWeight()
    val quietStyle = TrailType.support.withTrailReadingWeight()
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val labelWidth = labels.values.maxOf { label ->
        measurer.measure(AnnotatedString(label), selectedStyle, softWrap = false, maxLines = 1).size.width
    }
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
        val columns = with(density) {
            if (maxWidth.roundToPx() < (labelWidth + 12.dp.roundToPx()) * 4) 2 else 4
        }
        Column {
            labels.entries.chunked(columns).forEach { group ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                    for ((id, name) in group) {
                        val current = section == id
                        Column(
                            modifier = Modifier.weight(1f).fillMaxHeight()
                                .selectable(current, role = Role.Tab, onClick = { onSelect(id) })
                                .testTag("trail_task_section:" + id.name)
                                .heightIn(min = TrailSpace.hit),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                name,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 12.dp),
                                color = if (current) colors.accent else colors.supporting,
                                textAlign = TextAlign.Center,
                                style = if (current) selectedStyle else quietStyle,
                            )
                            Box(
                                Modifier.fillMaxWidth().height(if (current) 2.dp else 1.dp)
                                    .background(if (current) colors.accent else colors.divider),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun TaskEmptyState(
    section: TaskBoardSection = TaskBoardSection.SCHEDULED,
    onManualCreate: (() -> Unit)?,
    onCreateViaChat: (() -> Unit)?,
    enabled: Boolean = true,
) {
    val colors = LocalTrailColors.current
    val (title, guidance) = when (section) {
        TaskBoardSection.PENDING -> R.string.trail_tasks_no_pending to R.string.trail_tasks_no_pending_help
        TaskBoardSection.RUNNING -> R.string.trail_tasks_no_running to R.string.trail_tasks_no_running_help
        TaskBoardSection.SCHEDULED -> R.string.tasks_empty_title to R.string.tasks_empty_subtitle
        TaskBoardSection.HISTORY -> R.string.trail_tasks_no_history to R.string.trail_tasks_no_history_help
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(title), color = colors.text, style = TrailType.title.withTrailReadingWeight())
        Text(stringResource(guidance), color = colors.supporting, style = TrailType.body.withTrailReadingWeight())
        if (onManualCreate != null) {
            TaskCreateAction(onManualCreate, onCreateViaChat, enabled, compact = false)
        }
    }
}

@Composable
internal fun TaskCreateAction(
    onManualCreate: () -> Unit,
    onCreateViaChat: (() -> Unit)?,
    enabled: Boolean,
    compact: Boolean,
) {
    var expanded by remember(enabled) { mutableStateOf(false) }
    val label = stringResource(R.string.tasks_new)
    val manual = stringResource(R.string.tasks_create_manual)
    val conversation = stringResource(R.string.tasks_create_via_chat)
    Box {
        if (compact) {
            TrailIconAction(
                icon = FeatherIcons.Plus, label = label,
                onClick = { expanded = true }, enabled = enabled,
            )
        } else {
            TrailButton(
                label = stringResource(R.string.trail_tasks_new_plan),
                onClick = { expanded = true },
                enabled = enabled,
                modifier = Modifier.semantics { contentDescription = label }.testTag("trail_task_create"),
            )
        }
        SyPopupMenu(
            expanded = expanded,
            onDismiss = { expanded = false },
            items = buildList {
                add(SyMenuItem(
                    text = manual,
                    icon = FeatherIcons.Edit3,
                    onClick = { expanded = false; onManualCreate() },
                ))
                if (onCreateViaChat != null) add(SyMenuItem(
                    text = conversation,
                    icon = FeatherIcons.MessageCircle,
                    onClick = { expanded = false; onCreateViaChat() },
                ))
            },
        )
    }
}

private fun LazyListState.captureOrigin(row: TaskBoardRow): TaskListOrigin? {
    val source = row.listSource() ?: return null
    val offset = layoutInfo.visibleItemsInfo.firstOrNull { it.key == row.key }?.offset ?: return null
    return TaskListOrigin(source, offset)
}

@Composable
private fun TaskLinkedRow(
    title: String,
    source: String?,
    detail: String?,
    awaitingUser: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = LocalTrailColors.current
    Column {
        if (awaitingUser) Text(
            stringResource(R.string.trail_tasks_attention),
            modifier = Modifier.padding(top = 12.dp)
                .background(colors.attention, RoundedCornerShape(TrailSpace.radiusControl))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            color = colors.attentionInk,
            style = TrailType.metadata.withTrailReadingWeight(),
        )
        TrailListRow(
            title = title,
            modifier = modifier,
            supporting = listOfNotNull(source, detail).takeIf { it.isNotEmpty() }?.joinToString("\n"),
            trailing = {
                Icon(FeatherIcons.ChevronRight, contentDescription = null, tint = colors.supporting,
                    modifier = Modifier.size(20.dp))
            },
            onClick = onClick,
        )
    }
}
