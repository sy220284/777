package com.labteto.dshmobile.ui.screens.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.labteto.dshmobile.R
import com.labteto.dshmobile.automation.AutomationStatus
import com.labteto.dshmobile.automation.AutomationTask
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.shenyan.SyDialog
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.withReadingWeight
import com.labteto.dshmobile.uicontract.UiTaskApproval
import com.labteto.dshmobile.uicontract.UiTaskEffect
import com.shenyan.designsystem.foundation.LocalSyColors
import com.shenyan.designsystem.foundation.SyMetric

@Composable
internal fun taskApprovalLabel(summary: UiTaskApproval?): String? {
    val target = summary?.targetLabel?.let(::safeReviewTarget) ?: return null
    val effect = stringResource(when (summary.effect) {
        UiTaskEffect.READ_ONLY -> R.string.tasks_effect_read
        UiTaskEffect.WORKSPACE_WRITE -> R.string.tasks_effect_write
        UiTaskEffect.SESSION_WRITE -> R.string.tasks_effect_session
        UiTaskEffect.PROCESS -> R.string.tasks_effect_process
        UiTaskEffect.AGENT_CONTROL -> R.string.tasks_effect_agent
        UiTaskEffect.NETWORK -> R.string.tasks_effect_network
        UiTaskEffect.DEVICE -> R.string.tasks_effect_device
        UiTaskEffect.PRIVILEGED -> R.string.tasks_effect_privileged
    })
    return "$effect · $target"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TaskOccurrenceControls(
    task: AutomationTask,
    source: String?,
    summary: UiTaskApproval?,
    checking: Boolean,
    enabled: Boolean,
    onApprove: () -> Unit,
    onReject: () -> Unit,
    onStop: () -> Unit,
    onPauseAfter: () -> Unit,
) {
    if (task.isReadOnlyArchive) return
    val colors = LocalSyColors.current
    val review = task.reviewKey
    val delivery = task.delivery
    // Never carry a confirmation across a resumed call, another delivery or a recreated dialog.
    var confirming by remember(review) { mutableStateOf(false) }
    if (delivery != null) {
        Column(verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd)) {
            if (task.pauseAfterRun || task.canPauseAfterRun) {
                Text(
                    stringResource(if (task.pauseAfterRun) R.string.tasks_pause_after_set else R.string.tasks_pause_after_note),
                    style = SyType.small13.withReadingWeight(), color = colors.textSecondary,
                )
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
                verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
            ) {
                SyButton(
                    stringResource(R.string.tasks_stop_once), onClick = onStop,
                    enabled = enabled, variant = SyButtonVariant.Outline,
                )
                if (task.canPauseAfterRun) {
                    SyButton(
                        stringResource(R.string.tasks_pause_after), onClick = onPauseAfter,
                        enabled = enabled, variant = SyButtonVariant.Ghost,
                    )
                }
            }
        }
    } else if (review != null) {
        val label = taskApprovalLabel(summary)
        val message = label ?: stringResource(
            if (checking) R.string.tasks_review_loading else R.string.tasks_review_unknown,
        )
        Text(message, style = SyType.std14.withReadingWeight(), color = colors.textSecondary)
        SyButton(
            stringResource(R.string.tasks_review_request), onClick = { confirming = true },
            enabled = enabled && !checking, variant = SyButtonVariant.Outline,
        )
        if (confirming) {
            SyDialog(
                title = stringResource(R.string.tasks_approve_resume_title),
                onDismiss = { confirming = false },
            ) {
                source?.let {
                    Text(stringResource(R.string.tasks_source_session, it), style = SyType.small13.withReadingWeight(),
                        color = colors.textSecondary)
                }
                Text(message, style = SyType.std14Strong.withReadingWeight(), color = colors.text)
                // Missing evidence is not enough to authorize. Dismissal is not rejection.
                if (label != null && !checking) {
                    Text(stringResource(R.string.tasks_approve_resume_warning),
                        style = SyType.std14.withReadingWeight(), color = colors.textSecondary)
                    SyButton(
                        stringResource(R.string.tasks_approve_resume),
                        onClick = { confirming = false; onApprove() },
                        enabled = enabled, modifier = Modifier.fillMaxWidth(),
                    )
                }
                SyButton(
                    stringResource(R.string.tasks_reject_once),
                    onClick = { confirming = false; onReject() },
                    enabled = enabled, variant = SyButtonVariant.Outline, modifier = Modifier.fillMaxWidth(),
                )
                SyButton(
                    stringResource(R.string.common_cancel),
                    onClick = { confirming = false }, variant = SyButtonVariant.Ghost,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    } else if (task.occurrenceOwnsPlan) {
        val queued = task.status == AutomationStatus.QUEUED ||
            (task.activeManualRunId != null && task.activeExecutionId == null)
        Text(
            stringResource(if (queued) R.string.tasks_queued_note else R.string.tasks_unverified_owner),
            style = SyType.small13.withReadingWeight(), color = colors.textSecondary,
        )
    }
}
