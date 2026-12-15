package com.labteto.dshmobile.ui.screens.tasks

import com.shenyan.designsystem.foundation.SyMetric

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.labteto.dshmobile.automation.AutomationRunReceipt
import com.labteto.dshmobile.automation.AutomationScheduleType
import com.labteto.dshmobile.automation.AutomationStatus
import com.labteto.dshmobile.automation.AutomationTask
import com.shenyan.designsystem.components.SyIconButton
import com.labteto.dshmobile.ui.shenyan.SyPopupMenu
import com.labteto.dshmobile.ui.shenyan.SyMenuItem
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonSize
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.shenyan.SyDialog
import com.shenyan.designsystem.components.SyPill
import com.shenyan.designsystem.components.SyMaterialFrame
import com.shenyan.designsystem.components.SyMaterialTier
import com.shenyan.designsystem.components.SySwipeActionRow
import com.labteto.dshmobile.ui.shenyan.SyStatus
import com.labteto.dshmobile.ui.shenyan.SyStatusPill
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.withReadingWeight

@Composable
private fun TaskCardSurface(
    status: AutomationStatus,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    val borderColor = when (status) {
        AutomationStatus.RUNNING, AutomationStatus.QUEUED -> colors.primary.copy(alpha = 0.28f)
        AutomationStatus.WAITING_USER -> colors.warning.copy(alpha = 0.34f)
        AutomationStatus.FAILED, AutomationStatus.BLOCKED -> colors.dangerInk.copy(alpha = 0.28f)
        else -> colors.border
    }
    SyMaterialFrame(
        modifier = Modifier.fillMaxWidth(),
        tier = SyMaterialTier.L3_CARD,
        border = BorderStroke(1.dp, borderColor),
        horizontalPadding = SyMetric.gapSection,
        verticalPadding = SyMetric.gapSection,
        content = content,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TaskCard(
    task: AutomationTask,
    onCancel: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRunNow: () -> Unit,
    onEdit: () -> Unit,
    onOpenSession: (String) -> Unit,
    enabled: Boolean = true,
    onApproveBlocked: () -> Unit = {},
    onRejectBlocked: () -> Unit = {},
    onStopDelivery: () -> Unit = {},
    onPauseAfter: () -> Unit = {},
    source: String? = null,
    runSource: String? = null,
    receiptSource: (AutomationRunReceipt) -> String? = { null },
    approval: com.labteto.dshmobile.uicontract.UiTaskApproval? = null,
    checkingApproval: Boolean = false,
) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    if (task.isReadOnlyArchive) return // The read-only detail has no actions or session links.
    val occupied = task.occurrenceOwnsPlan
    val sensitive = task.pendingApproval != null || task.status == AutomationStatus.BLOCKED
    var confirmDelete by remember(task.id, task.scheduleGeneration, occupied) { mutableStateOf(false) }
    var actionsOpen by remember(task, enabled) { mutableStateOf(false) }
    var expandedPrompt by remember(task.id, task.prompt, sensitive) { mutableStateOf(false) }
    // Each opening owns one decision. A detached button must not approve a later visit.
    var confirmRun by remember(task, runSource, enabled) { mutableStateOf<Any?>(null) }
    DisposableEffect(task, runSource, enabled) { onDispose { confirmRun = null } }
    val backgroundTaskLabel = stringResource(R.string.tasks_background_task)
    val scheduleLabel = taskScheduleLabel(task)
    val title = if (sensitive) backgroundTaskLabel else task.prompt.ifBlank { backgroundTaskLabel }
    val expandable = !sensitive && (title.length > 56 || '\n' in title || '\r' in title)
    val timing = taskTiming(task)

    val cardContent: @Composable () -> Unit = {
        TaskCardSurface(status = task.boardStatus) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    maxLines = if (expandable && !expandedPrompt) 2 else Int.MAX_VALUE,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    style = if (expandedPrompt) SyType.std14.withReadingWeight() else SyType.std14Strong.withReadingWeight(),
                    color = colors.text,
                )
                if (expandable) SyButton(
                    text = stringResource(if (expandedPrompt) R.string.journey_collapse_prompt else R.string.journey_full_prompt),
                    onClick = { expandedPrompt = !expandedPrompt },
                    variant = SyButtonVariant.Ghost, size = SyButtonSize.Small,
                )
                Text(
                    timing,
                    style = SyType.caption11.withReadingWeight(),
                    color = colors.textTertiary,
                )
            }
            if (!occupied) Box {
                SyIconButton(
                    icon = FeatherIcons.MoreVertical,
                    contentDescription = stringResource(R.string.tasks_actions),
                    onClick = { actionsOpen = true },
                    enabled = enabled,
                )
                SyPopupMenu(
                    expanded = actionsOpen,
                    onDismiss = { actionsOpen = false },
                    items = listOfNotNull(
                        SyMenuItem(stringResource(R.string.tasks_edit), FeatherIcons.Edit3, onClick = onEdit),
                        if (!task.canRequestManualRun) null else
                            SyMenuItem(stringResource(R.string.tasks_try_now), FeatherIcons.Activity, onClick = { confirmRun = Any() }),
                        if (task.status == AutomationStatus.SCHEDULED || task.status == AutomationStatus.PAUSED)
                            SyMenuItem(
                                stringResource(if (task.status == AutomationStatus.PAUSED) R.string.tasks_resume else R.string.tasks_pause),
                                FeatherIcons.Clock,
                                onClick = if (task.status == AutomationStatus.PAUSED) onResume else onPause,
                            ) else null,
                        SyMenuItem(stringResource(R.string.tasks_delete_confirm), FeatherIcons.Trash2, danger = true, onClick = { confirmDelete = true }),
                    ),
                )
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
            verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
        ) {
            SyStatusPill(
                state = taskStatus(task.boardStatus),
                label = taskStatusLabel(task.boardStatus),
            )
            SyPill(text = scheduleLabel)
        }

        source?.let {
            Text(stringResource(R.string.tasks_source_session, it),
                style = SyType.small13.withReadingWeight(), color = colors.textSecondary)
        }
        TaskOccurrenceControls(
            task, source, approval, checkingApproval, enabled,
            onApproveBlocked, onRejectBlocked, onStopDelivery, onPauseAfter,
        )
        if (task.failureStreak > 0 && task.recurringMinutes != null) {
            Text(
                stringResource(
                    when {
                        task.status == AutomationStatus.PAUSED -> R.string.tasks_failure_streak_paused
                        task.status == AutomationStatus.SCHEDULED || task.status == AutomationStatus.RUNNING ||
                            task.status == AutomationStatus.QUEUED -> R.string.tasks_failure_streak_active
                        else -> R.string.tasks_failure_streak_inactive
                    },
                    task.failureStreak,
                ),
                style = SyType.caption11.withReadingWeight(),
                color = colors.dangerInk,
            )
        }
        if (!sensitive) task.lastError?.takeIf(String::isNotBlank)?.let {
            Text(
                stringResource(R.string.tasks_last_status, it.take(160)),
                style = SyType.caption11.withReadingWeight(),
                color = colors.dangerInk,
            )
        }
        if (!sensitive) task.lastResult?.takeIf(String::isNotBlank)?.let {
            Text(
                stringResource(R.string.tasks_last_result, it.replace("\n", " ").take(180)),
                style = SyType.caption11.withReadingWeight(),
                color = colors.textSecondary,
                maxLines = 2,
            )
        }

        if (!sensitive && task.runReceipts.isNotEmpty()) {
            Text(
                stringResource(R.string.tasks_run_history, task.runReceipts.size),
                style = SyType.caption11.withReadingWeight(),
                color = colors.textTertiary,
            )
            var historyExpanded by remember(task.id) { mutableStateOf(false) }
            SyButton(
                text = stringResource(if (historyExpanded) R.string.tasks_history_collapse else R.string.tasks_history_expand),
                onClick = { historyExpanded = !historyExpanded },
                size = SyButtonSize.Small,
                variant = SyButtonVariant.Ghost,
            )
            if (historyExpanded) {
                for (receipt in task.runReceipts.asReversed()) {
                    receiptSource(receipt)?.let { original ->
                        Text(original, style = SyType.small13.withReadingWeight(), color = colors.textSecondary)
                    }
                    Text(
                        stringResource(R.string.tasks_run_history_item, taskDateTime(receipt.finishedAt), receiptStatusLabel(receipt)),
                        style = SyType.caption11.withReadingWeight(),
                        color = colors.textSecondary,
                    )
                    receipt.sessionId?.takeIf(String::isNotBlank)?.let { sessionId ->
                        SyButton(
                            text = stringResource(R.string.tasks_open_result),
                            onClick = { onOpenSession(sessionId) },
                            size = SyButtonSize.Small,
                            variant = SyButtonVariant.Ghost,
                        )
                    }
                }
            }
        }

        task.boardSourceSession?.takeIf(String::isNotBlank)?.let { sessionId ->
            SyButton(
                text = stringResource(if (occupied || sensitive) R.string.tasks_open_source_session else R.string.tasks_open_result),
                onClick = { onOpenSession(sessionId) },
                variant = SyButtonVariant.Outline,
            )
        }
        }
    }
    if (enabled && !occupied) {
        SySwipeActionRow(
            actionLabel = stringResource(R.string.tasks_delete_confirm),
            onAction = { confirmDelete = true },
        ) { cardContent() }
    } else cardContent()

    confirmRun?.let { request ->
        if (enabled && task.canRequestManualRun) {
            SyDialog(
                title = stringResource(R.string.tasks_try_now),
                onDismiss = { if (confirmRun === request) confirmRun = null },
            ) {
                Text(stringResource(R.string.journey_run_effects),
                    style = SyType.std14Strong.withReadingWeight(), color = colors.text)
                Text(runSource?.let { stringResource(R.string.journey_run_target, it) }
                    ?: stringResource(R.string.journey_dedicated_session),
                    style = SyType.small13.withReadingWeight(), color = colors.textSecondary)
                Text(scheduleLabel + " · " + timing,
                    style = SyType.small13.withReadingWeight(), color = colors.textSecondary)
                Text(task.prompt, style = SyType.std14.withReadingWeight(), color = colors.text)
                SyButton(
                    text = stringResource(R.string.journey_run_confirm),
                    onClick = {
                        if (confirmRun === request) {
                            confirmRun = null
                            onRunNow()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                SyButton(
                    text = stringResource(R.string.common_cancel),
                    onClick = { if (confirmRun === request) confirmRun = null },
                    variant = SyButtonVariant.Ghost, modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    if (confirmDelete) {
        SyDialog(
            title = stringResource(R.string.tasks_delete_confirm_title),
            onDismiss = { confirmDelete = false },
        ) {
            Text(
                stringResource(R.string.tasks_delete_confirm_body),
                style = SyType.std14.withReadingWeight(),
                color = colors.textSecondary,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                SyButton(
                    text = stringResource(R.string.common_cancel),
                    onClick = { confirmDelete = false },
                    variant = SyButtonVariant.Ghost,
                )
                SyButton(
                    text = stringResource(R.string.tasks_delete_confirm),
                    onClick = {
                        confirmDelete = false
                        onCancel()
                    },
                    variant = SyButtonVariant.Danger,
                )
            }
        }
    }
}

@Composable
private fun receiptStatusLabel(receipt: AutomationRunReceipt): String {
    val state = when (receipt.status) {
        AutomationStatus.COMPLETED -> stringResource(R.string.tasks_run_completed)
        AutomationStatus.BLOCKED -> stringResource(R.string.tasks_run_blocked)
        AutomationStatus.FAILED -> stringResource(R.string.tasks_run_failed)
        AutomationStatus.CANCELLED -> stringResource(R.string.local_execution_notification_cancelled)
        AutomationStatus.SKIPPED -> stringResource(R.string.tasks_run_skipped)
        AutomationStatus.RUNNING, AutomationStatus.QUEUED -> stringResource(R.string.tasks_status_running)
        AutomationStatus.SCHEDULED -> stringResource(R.string.tasks_status_scheduled)
        AutomationStatus.PAUSED -> stringResource(R.string.tasks_status_paused)
        AutomationStatus.WAITING_USER -> stringResource(R.string.tasks_status_waiting_user)
    }
    if (receipt.status == AutomationStatus.BLOCKED) return state
    val detail = receipt.errorPreview ?: receipt.resultPreview
    return if (detail.isNullOrBlank()) state else "$state · $detail"
}

private fun taskStatus(status: AutomationStatus): SyStatus = when (status) {
    AutomationStatus.RUNNING, AutomationStatus.QUEUED -> SyStatus.Running
    AutomationStatus.COMPLETED -> SyStatus.Done
    AutomationStatus.BLOCKED, AutomationStatus.WAITING_USER -> SyStatus.Warning
    AutomationStatus.FAILED -> SyStatus.Failed
    else -> SyStatus.Neutral
}

@Composable
internal fun taskStatusLabel(status: AutomationStatus): String = when (status) {
    AutomationStatus.RUNNING -> stringResource(R.string.tasks_status_running)
    AutomationStatus.QUEUED -> stringResource(R.string.tasks_status_queued)
    AutomationStatus.SCHEDULED -> stringResource(R.string.tasks_status_scheduled)
    AutomationStatus.COMPLETED -> stringResource(R.string.tasks_run_completed)
    AutomationStatus.BLOCKED -> stringResource(R.string.tasks_run_blocked)
    AutomationStatus.FAILED -> stringResource(R.string.tasks_run_failed)
    AutomationStatus.PAUSED -> stringResource(R.string.tasks_status_paused)
    AutomationStatus.WAITING_USER -> stringResource(R.string.tasks_status_waiting_user)
    AutomationStatus.CANCELLED -> stringResource(R.string.local_execution_notification_cancelled)
    AutomationStatus.SKIPPED -> stringResource(R.string.tasks_run_skipped)
}

@Composable
private fun taskTiming(task: AutomationTask): String {
    return when (task.boardStatus) {
        AutomationStatus.WAITING_USER -> stringResource(R.string.tasks_waiting_user_timing)
        AutomationStatus.SCHEDULED -> stringResource(R.string.tasks_planned_run, taskDateTime(task.nextRunAt))
        AutomationStatus.QUEUED -> stringResource(R.string.tasks_status_queued)
        AutomationStatus.RUNNING -> (task.delivery?.startedAt ?: task.lastRunAt)?.let { stringResource(R.string.tasks_started_at, taskDateTime(it)) }
            ?: taskStatusLabel(task.boardStatus)
        else -> task.lastRunAt?.let { stringResource(R.string.tasks_last_run, taskDateTime(it)) }
            ?: taskStatusLabel(task.boardStatus)
    }
}

@Composable
internal fun TaskSummaryRow(task: AutomationTask, source: String? = null, onClick: () -> Unit) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    Column(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(SyMetric.gapSection),
        verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SyMetric.gapMd)) {
            androidx.compose.material3.Icon(
                FeatherIcons.Clock,
                contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
            if (task.isReadOnlyArchive) SyPill(text = stringResource(R.string.tasks_archive_read_only))
            else SyStatusPill(state = taskStatus(task.boardStatus), label = taskStatusLabel(task.boardStatus))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SyMetric.gapLg),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd)) {
                val title = when {
                    task.reviewKey != null -> stringResource(R.string.tasks_review_request)
                    task.pendingApproval != null || task.status == AutomationStatus.BLOCKED ->
                        stringResource(R.string.tasks_background_task)
                    else -> task.prompt.lineSequence().firstOrNull().orEmpty()
                }
                Text(title, style = SyType.std14Strong.withReadingWeight(), color = colors.text, maxLines = 2)
                if (source != null) Text(source, style = SyType.small13.withReadingWeight(), color = colors.textSecondary)
                Text(if (task.isReadOnlyArchive) taskDateTime(task.createdAt) else taskTiming(task),
                    style = SyType.caption11.withReadingWeight(), color = colors.textSecondary)
            }
            androidx.compose.material3.Icon(FeatherIcons.ChevronRight, contentDescription = null, tint = colors.textTertiary)
        }
    }
}

@Composable
private fun taskScheduleLabel(task: AutomationTask): String =
    when (task.scheduleType) {
        AutomationScheduleType.SILENCE -> (task.silenceMinutes ?: task.recurringMinutes)?.let { minutes ->
            stringResource(R.string.tasks_schedule_silence) + " · " + stringResource(R.string.time_minutes, minutes)
        } ?: stringResource(R.string.tasks_schedule_silence)
        AutomationScheduleType.WINDOW -> {
            val start = task.windowStartMinuteOfDay
            val end = task.windowEndMinuteOfDay
            if (start != null && end != null) stringResource(
                R.string.tasks_schedule_window_value, formatMinuteOfDay(start), formatMinuteOfDay(end),
            ) else stringResource(R.string.tasks_schedule_window)
        }
        AutomationScheduleType.DAILY -> stringResource(R.string.tasks_schedule_daily)
        AutomationScheduleType.WEEKLY -> stringResource(R.string.tasks_schedule_weekly)
        AutomationScheduleType.MONTHLY -> stringResource(R.string.tasks_schedule_monthly)
        AutomationScheduleType.INTERVAL -> {
            val minutes = task.recurringMinutes
            if (minutes == null) stringResource(R.string.tasks_schedule_custom)
            else if (minutes % 60L == 0L) {
                stringResource(R.string.tasks_every_hours, minutes / 60L)
            } else {
                stringResource(R.string.tasks_every_minutes, minutes)
            }
        }
        AutomationScheduleType.ONCE -> stringResource(R.string.tasks_once)
        AutomationScheduleType.LEGACY -> when (task.recurringMinutes) {
            null -> stringResource(R.string.tasks_once)
            24L * 60L -> stringResource(R.string.tasks_schedule_daily)
            7L * 24L * 60L -> stringResource(R.string.tasks_schedule_weekly)
            else -> {
                val minutes = task.recurringMinutes
                if (minutes % 60L == 0L) {
                    stringResource(R.string.tasks_every_hours, minutes / 60L)
                } else {
                    stringResource(R.string.tasks_every_minutes, minutes)
                }
            }
        }
    }

/** No edit/delete swipe, resume, approval or session navigation for archived definitions. */
@Composable
internal fun ColumnScope.ArchivedTaskDetails(
    task: AutomationTask, enabled: Boolean, onExport: () -> Unit,
) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    LazyColumn(
        modifier = Modifier.fillMaxWidth().weight(1f),
        verticalArrangement = Arrangement.spacedBy(SyMetric.gapLg),
    ) {
        item {
            SyPill(text = stringResource(R.string.tasks_archive_read_only))
            Text(listOfNotNull(task.actorName, taskScheduleLabel(task), taskDateTime(task.createdAt)).joinToString(" · "),
                style = SyType.small13.withReadingWeight(), color = colors.textSecondary)
        }
        item {
            androidx.compose.foundation.text.selection.SelectionContainer {
                Text(task.prompt, style = SyType.std14.withReadingWeight(), color = colors.text)
            }
        }
        item {
            SyButton(text = stringResource(R.string.tasks_archive_export), enabled = enabled, onClick = onExport,
                variant = SyButtonVariant.Outline)
        }
        task.lastResult?.takeIf(String::isNotBlank)?.let { result ->
            item { Text(stringResource(R.string.tasks_last_result, result), color = colors.textSecondary) }
        }
        task.lastError?.takeIf(String::isNotBlank)?.let { error ->
            item { Text(stringResource(R.string.tasks_last_status, error), color = colors.textSecondary) }
        }
        if (task.runReceipts.isNotEmpty()) {
            item { Text(stringResource(R.string.tasks_run_history, task.runReceipts.size),
                style = SyType.std14Strong.withReadingWeight(), color = colors.text) }
            items(task.runReceipts.asReversed()) { receipt ->
                Text(stringResource(R.string.tasks_run_history_item,
                    taskDateTime(receipt.finishedAt), receiptStatusLabel(receipt)),
                    style = SyType.small13.withReadingWeight(), color = colors.textSecondary)
            }
        }
    }
}
