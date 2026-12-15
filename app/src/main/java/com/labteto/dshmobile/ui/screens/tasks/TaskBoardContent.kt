package com.labteto.dshmobile.ui.screens.tasks

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.labteto.dshmobile.R
import com.labteto.dshmobile.automation.AutomationTask
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.shenyan.SySegment
import com.labteto.dshmobile.ui.shenyan.SySegmented
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.wallpaperReadingBand
import com.labteto.dshmobile.ui.theme.withReadingWeight
import com.labteto.dshmobile.uicontract.UiActiveWork
import androidx.compose.foundation.layout.Box
import com.shenyan.designsystem.foundation.LocalSyColors
import com.shenyan.designsystem.foundation.SyMetric

@Composable
internal fun TaskBoardContent(
    rows: List<TaskBoardRow>,
    section: TaskBoardSection,
    sources: TaskBoardSources,
    onSelect: (TaskBoardSection) -> Unit,
    onOpenPlan: (AutomationTask) -> Unit,
    onOpenWork: (UiActiveWork) -> Unit,
    onOpenSession: (String) -> Unit,
    onOpenEvidence: (() -> Unit)?,
    onManualCreate: () -> Unit,
    onCreateViaChat: (() -> Unit)?,
    createEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = LocalSyColors.current
    val visible = remember(rows, section) { rows.filter { it.section == section } }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(SyMetric.gapLg)) {
        SySegmented(
            segments = listOf(
                SySegment(TaskBoardSection.PENDING.name, stringResource(R.string.tasks_board_pending)),
                SySegment(TaskBoardSection.RUNNING.name, stringResource(R.string.tasks_board_running)),
                SySegment(TaskBoardSection.SCHEDULED.name, stringResource(R.string.tasks_board_scheduled)),
                SySegment(TaskBoardSection.HISTORY.name, stringResource(R.string.tasks_board_history)),
            ),
            selectedKey = section.name,
            onSelect = { name -> TaskBoardSection.entries.firstOrNull { it.name == name }?.let(onSelect) },
            role = Role.Tab, stretch = true, hapticOnChange = true, modifier = Modifier.fillMaxWidth(),
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            key(section) {
                LazyColumn(
                    modifier = if (visible.isEmpty()) Modifier.fillMaxSize() else
                        Modifier.fillMaxWidth().wallpaperReadingBand(),
                    contentPadding = PaddingValues(bottom = SyMetric.gapLg),
                    verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
                ) {
                    if (section == TaskBoardSection.HISTORY && onOpenEvidence != null) item(key = "evidence") {
                        SyButton(
                            stringResource(R.string.tasks_open_current_evidence), onClick = onOpenEvidence,
                            variant = SyButtonVariant.Outline, modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (visible.isEmpty()) item(key = "empty") {
                        if (section == TaskBoardSection.SCHEDULED) {
                            TaskEmptyState(onManualCreate, onCreateViaChat, enabled = createEnabled)
                        } else {
                            val empty = when (section) {
                                TaskBoardSection.PENDING -> R.string.tasks_no_pending
                                TaskBoardSection.RUNNING -> R.string.tasks_no_running
                                else -> R.string.tasks_no_history
                            }
                            Column(
                                Modifier.fillMaxWidth().wallpaperReadingBand().padding(SyMetric.gapSection),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(stringResource(empty), style = SyType.small13.withReadingWeight(),
                                    color = colors.textSecondary)
                            }
                        }
                    }
                    items(visible, key = { it.key }) { row ->
                        when (row) {
                            is TaskBoardRow.Plan -> TaskSummaryRow(
                                task = row.task,
                                source = sources.record(row.task.boardSourceSession),
                                onClick = { onOpenPlan(row.task) },
                            )
                            is TaskBoardRow.Live -> {
                                val work = row.work
                                val title = when {
                                    work.approvalId != null -> stringResource(R.string.tasks_review_request)
                                    work.questionId != null -> stringResource(R.string.tasks_status_waiting_user)
                                    work.title.isNotBlank() -> work.title
                                    else -> stringResource(R.string.tasks_status_running)
                                }
                                TaskLinkedRow(title, sources.live(work), taskApprovalLabel(work.approval)) {
                                    onOpenWork(work)
                                }
                            }
                            is TaskBoardRow.Result -> {
                                val receipt = row.receipt
                                val session = receipt.sessionId
                                if (!session.isNullOrBlank()) TaskLinkedRow(
                                    stringResource(R.string.tasks_run_history_item, taskDateTime(receipt.finishedAt),
                                        taskStatusLabel(receipt.status)),
                                    sources.record(session), stringResource(R.string.tasks_open_result),
                                ) { onOpenSession(session) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskLinkedRow(title: String, source: String?, detail: String?, onClick: () -> Unit) {
    val colors = LocalSyColors.current
    Column(
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
            .padding(SyMetric.gapSection),
        verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
    ) {
        Text(title, color = colors.text, style = SyType.std14Strong.withReadingWeight(), maxLines = 2)
        if (source != null) Text(source, style = SyType.small13.withReadingWeight(), color = colors.textSecondary)
        if (detail != null) Text(detail, style = SyType.small13.withReadingWeight(), color = colors.linkInk)
    }
}
