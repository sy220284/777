package com.labteto.dshmobile.ui.screens.tasks

import com.shenyan.designsystem.foundation.SyMetric

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.labteto.dshmobile.ui.shenyan.SyPopupMenu
import com.labteto.dshmobile.ui.shenyan.SyMenuItem
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.shenyan.SyDialog
import com.shenyan.designsystem.components.SySwipeActionRow
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.components.TrailIconAction
import com.shenyan.designsystem.components.TrailListRow
import com.shenyan.designsystem.components.TrailRule
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight

@Composable
private fun TaskStatusMark(label: String, waiting: Boolean = false, active: Boolean = false) {
    val colors = LocalTrailColors.current
    val background = when {
        waiting -> colors.attention
        active -> colors.trace
        else -> colors.surface
    }
    val ink = when {
        waiting -> colors.attentionInk
        active -> colors.accentStrong
        else -> colors.supporting
    }
    Text(
        label,
        modifier = Modifier.background(background, RoundedCornerShape(TrailSpace.radiusControl))
            .padding(horizontal = TrailSpace.gap12, vertical = TrailSpace.gap4),
        style = TrailType.metadata.withTrailReadingWeight(), color = ink,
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
    val colors = LocalTrailColors.current
    if (task.isReadOnlyArchive) return // The read-only detail has no actions or session links.
    val occupied = task.occurrenceOwnsPlan
    val sensitive = task.pendingApproval != null || task.status == AutomationStatus.BLOCKED
    var deleteReview by remember(task.id, task.createdAt, task.scheduleGeneration, occupied, enabled) { mutableStateOf<Any?>(null) }
    DisposableEffect(task.id, task.createdAt, task.scheduleGeneration, occupied, enabled) {
        onDispose { deleteReview = null }
    }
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
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = TrailSpace.gap12),
            verticalArrangement = Arrangement.spacedBy(TrailSpace.gap16),
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
                verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
            ) {
                TaskStatusMark(taskStatusLabel(task.boardStatus),
                    waiting = task.reviewKey != null, active = task.delivery != null)
                TaskStatusMark(scheduleLabel)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap12),
                verticalAlignment = Alignment.Top,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8)) {
                    Text(
                        title,
                        maxLines = if (expandable && !expandedPrompt) 2 else Int.MAX_VALUE,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        style = (if (expandedPrompt) TrailType.body else TrailType.title).withTrailReadingWeight(),
                        color = colors.text,
                    )
                    if (expandable) TrailButton(
                        label = stringResource(if (expandedPrompt) R.string.journey_collapse_prompt else R.string.journey_full_prompt),
                        onClick = { expandedPrompt = !expandedPrompt },
                        kind = TrailButtonKind.QUIET,
                    )
                    Text(timing, style = TrailType.metadata.withTrailReadingWeight(), color = colors.supporting)
                }
                if (!occupied) Box {
                    TrailIconAction(
                        icon = FeatherIcons.MoreVertical, label = stringResource(R.string.tasks_actions),
                        onClick = { actionsOpen = true }, enabled = enabled,
                    )
                    SyPopupMenu(
                        expanded = actionsOpen,
                        onDismiss = { actionsOpen = false },
                        items = listOf(
                            SyMenuItem(stringResource(R.string.tasks_edit), FeatherIcons.Edit3, onClick = onEdit),
                            SyMenuItem(stringResource(R.string.tasks_delete_confirm), FeatherIcons.Trash2, danger = true,
                                onClick = { deleteReview = Any() }),
                        ),
                    )
                }
            }

            val sourceSession = task.boardSourceSession?.takeIf(String::isNotBlank)
            if (sourceSession != null) {
                TrailListRow(
                    title = stringResource(if (occupied || sensitive) R.string.tasks_open_source_session else R.string.tasks_open_result),
                    supporting = source?.let { stringResource(R.string.tasks_source_session, it) },
                    leading = {
                        androidx.compose.material3.Icon(FeatherIcons.MessageCircle, contentDescription = null,
                            tint = colors.accent, modifier = Modifier.size(TrailSpace.icon))
                    },
                    onClick = { onOpenSession(sourceSession) },
                )
                TrailRule()
            } else source?.let {
                Text(stringResource(R.string.tasks_source_session, it),
                    style = TrailType.support.withTrailReadingWeight(), color = colors.supporting)
            }
            if (!occupied && !sensitive) {
                if (task.canRequestManualRun) TrailButton(
                    label = stringResource(R.string.tasks_try_now), onClick = { confirmRun = Any() },
                    enabled = enabled, modifier = Modifier.fillMaxWidth(),
                )
                if (task.status == AutomationStatus.SCHEDULED || task.status == AutomationStatus.PAUSED) {
                    val paused = task.status == AutomationStatus.PAUSED
                    TrailButton(
                        label = stringResource(if (paused) R.string.tasks_resume else R.string.tasks_pause),
                        onClick = if (paused) onResume else onPause,
                        enabled = enabled, modifier = Modifier.fillMaxWidth(), kind = TrailButtonKind.SECONDARY,
                    )
                }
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
                    style = TrailType.metadata.withTrailReadingWeight(), color = colors.danger,
                )
            }
            if (!sensitive) {
                task.lastError?.takeIf(String::isNotBlank)?.let {
                    Text(stringResource(R.string.tasks_last_status, it.take(160)),
                        style = TrailType.metadata.withTrailReadingWeight(), color = colors.danger)
                }
                task.lastResult?.takeIf(String::isNotBlank)?.let {
                    Text(stringResource(R.string.tasks_last_result, it.replace("\n", " ").take(180)),
                        style = TrailType.metadata.withTrailReadingWeight(), color = colors.supporting)
                }
            }

            if (!sensitive && task.runReceipts.isNotEmpty()) {
                TrailRule()
                Text(stringResource(R.string.tasks_run_history, task.runReceipts.size),
                    style = TrailType.rowTitle.withTrailReadingWeight(), color = colors.text)
                var historyExpanded by rememberSaveable(task.id) { mutableStateOf(false) }
                TrailButton(
                    label = stringResource(if (historyExpanded) R.string.tasks_history_collapse else R.string.tasks_history_expand),
                    onClick = { historyExpanded = !historyExpanded }, kind = TrailButtonKind.QUIET,
                )
                if (historyExpanded) for (receipt in task.runReceipts.asReversed()) {
                    val sessionId = receipt.sessionId?.takeIf(String::isNotBlank)
                    TrailListRow(
                        title = stringResource(R.string.tasks_run_history_item, taskDateTime(receipt.finishedAt),
                            receiptStatusLabel(receipt)),
                        supporting = listOfNotNull(
                            receiptSource(receipt), if (sessionId != null) stringResource(R.string.tasks_open_result) else null,
                        ).takeIf { it.isNotEmpty() }?.joinToString("\n"),
                        leading = {
                            androidx.compose.material3.Icon(FeatherIcons.Clock, contentDescription = null,
                                tint = colors.accent, modifier = Modifier.size(TrailSpace.icon))
                        },
                        onClick = sessionId?.let { { onOpenSession(it) } },
                    )
                    TrailRule()
                }
            }
        }
    }
    if (enabled && !occupied) {
        SySwipeActionRow(
            actionLabel = stringResource(R.string.tasks_delete_confirm),
            onAction = { deleteReview = Any() },
        ) { cardContent() }
    } else cardContent()

    confirmRun?.let { request ->
        if (enabled && task.canRequestManualRun) {
            SyDialog(
                title = stringResource(R.string.tasks_try_now),
                onDismiss = { if (confirmRun === request) confirmRun = null },
            ) {
                Text(stringResource(R.string.journey_run_effects),
                    style = TrailType.rowTitle.withTrailReadingWeight(), color = colors.text)
                Text(runSource?.let { stringResource(R.string.journey_run_target, it) }
                    ?: stringResource(R.string.journey_dedicated_session),
                    style = TrailType.support.withTrailReadingWeight(), color = colors.supporting)
                Text(scheduleLabel + " · " + timing,
                    style = TrailType.support.withTrailReadingWeight(), color = colors.supporting)
                Text(task.prompt, style = TrailType.body.withTrailReadingWeight(), color = colors.text)
                TrailButton(
                    label = stringResource(R.string.journey_run_confirm),
                    onClick = {
                        if (confirmRun === request) {
                            confirmRun = null
                            onRunNow()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                TrailButton(
                    label = stringResource(R.string.common_cancel),
                    onClick = { if (confirmRun === request) confirmRun = null },
                    kind = TrailButtonKind.QUIET, modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    deleteReview?.let { request ->
        if (enabled && !occupied) SyDialog(
            title = stringResource(R.string.tasks_delete_confirm_title),
            onDismiss = { if (deleteReview === request) deleteReview = null },
        ) {
            Text(stringResource(R.string.tasks_delete_confirm_body),
                style = TrailType.body.withTrailReadingWeight(), color = colors.supporting)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
            ) {
                TrailButton(
                    label = stringResource(R.string.common_cancel),
                    onClick = { if (deleteReview === request) deleteReview = null },
                    kind = TrailButtonKind.QUIET,
                )
                TrailButton(
                    label = stringResource(R.string.tasks_delete_confirm),
                    onClick = {
                        if (deleteReview === request) {
                            deleteReview = null
                            onCancel()
                        }
                    },
                    kind = TrailButtonKind.DANGER,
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
internal fun TaskSummaryRow(
    task: AutomationTask,
    source: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = LocalTrailColors.current
    val fallback = stringResource(R.string.tasks_background_task)
    val heading = when {
        task.reviewKey != null -> stringResource(R.string.tasks_review_request)
        task.pendingApproval != null || task.status == AutomationStatus.BLOCKED -> fallback
        else -> task.prompt.lineSequence().firstOrNull()?.trim().orEmpty().ifBlank { fallback }
    }
    val summary = if (heading.codePointCount(0, heading.length) > 96) {
        heading.substring(0, heading.offsetByCodePoints(0, 96)) + "…"
    } else heading
    val timing = if (task.isReadOnlyArchive) taskDateTime(task.createdAt) else taskTiming(task)
    val status = if (task.isReadOnlyArchive) stringResource(R.string.tasks_archive_read_only)
        else taskStatusLabel(task.boardStatus)
    Column {
        if (task.reviewKey != null) Text(
            status,
            modifier = Modifier.padding(top = 12.dp)
                .background(colors.attention, RoundedCornerShape(TrailSpace.radiusControl))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            color = colors.attentionInk,
            style = TrailType.metadata.withTrailReadingWeight(),
        )
        TrailListRow(
            title = summary,
            modifier = modifier,
            supporting = listOfNotNull(source, timing, status.takeIf { it != timing && task.reviewKey == null })
                .joinToString("\n"),
            trailing = {
                androidx.compose.material3.Icon(FeatherIcons.ChevronRight, contentDescription = null,
                    tint = colors.supporting, modifier = Modifier.size(TrailSpace.icon))
            },
            onClick = onClick,
        )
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
    val colors = LocalTrailColors.current
    LazyColumn(
        modifier = Modifier.fillMaxWidth().weight(1f),
        verticalArrangement = Arrangement.spacedBy(SyMetric.gapLg),
    ) {
        item {
            TaskStatusMark(stringResource(R.string.tasks_archive_read_only))
            Text(listOfNotNull(task.actorName, taskScheduleLabel(task), taskDateTime(task.createdAt)).joinToString(" · "),
                style = TrailType.support.withTrailReadingWeight(), color = colors.supporting)
        }
        item {
            androidx.compose.foundation.text.selection.SelectionContainer {
                Text(task.prompt, style = TrailType.body.withTrailReadingWeight(), color = colors.text)
            }
        }
        item {
            TrailButton(label = stringResource(R.string.tasks_archive_export), enabled = enabled, onClick = onExport,
                kind = TrailButtonKind.SECONDARY)
        }
        task.lastResult?.takeIf(String::isNotBlank)?.let { result ->
            item { Text(stringResource(R.string.tasks_last_result, result), color = colors.supporting) }
        }
        task.lastError?.takeIf(String::isNotBlank)?.let { error ->
            item { Text(stringResource(R.string.tasks_last_status, error), color = colors.supporting) }
        }
        if (task.runReceipts.isNotEmpty()) {
            item { Text(stringResource(R.string.tasks_run_history, task.runReceipts.size),
                style = TrailType.rowTitle.withTrailReadingWeight(), color = colors.text) }
            items(task.runReceipts.asReversed()) { receipt ->
                Text(stringResource(R.string.tasks_run_history_item,
                    taskDateTime(receipt.finishedAt), receiptStatusLabel(receipt)),
                    style = TrailType.support.withTrailReadingWeight(), color = colors.supporting)
            }
        }
    }
}
