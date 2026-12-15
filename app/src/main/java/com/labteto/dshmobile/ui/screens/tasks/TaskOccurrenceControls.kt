package com.labteto.dshmobile.ui.screens.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.labteto.dshmobile.R
import com.labteto.dshmobile.automation.AutomationStatus
import com.labteto.dshmobile.automation.AutomationTask
import com.labteto.dshmobile.ui.shenyan.SyDialog
import com.labteto.dshmobile.uicontract.UiTaskApproval
import com.labteto.dshmobile.uicontract.UiTaskEffect
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight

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
    val colors = LocalTrailColors.current
    val review = task.reviewKey
    val delivery = task.delivery
    // Never carry a confirmation across a resumed call, another delivery or a recreated dialog.
    var confirming by remember(review, summary, checking, enabled) { mutableStateOf<Any?>(null) }
    DisposableEffect(review, summary, checking, enabled) { onDispose { confirming = null } }
    if (delivery != null) {
        Column(
            modifier = Modifier.fillMaxWidth()
                .background(colors.surface, RoundedCornerShape(TrailSpace.radiusControl))
                .padding(TrailSpace.gap12),
            verticalArrangement = Arrangement.spacedBy(TrailSpace.gap12),
        ) {
            if (task.pauseAfterRun || task.canPauseAfterRun) {
                Text(
                    stringResource(if (task.pauseAfterRun) R.string.tasks_pause_after_set else R.string.tasks_pause_after_note),
                    style = TrailType.support.withTrailReadingWeight(), color = colors.supporting,
                )
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap12),
                verticalArrangement = Arrangement.spacedBy(TrailSpace.gap12),
            ) {
                TrailButton(
                    stringResource(R.string.tasks_stop_once), onClick = onStop,
                    enabled = enabled, kind = TrailButtonKind.DANGER,
                )
                if (task.canPauseAfterRun) {
                    TrailButton(
                        stringResource(R.string.tasks_pause_after), onClick = onPauseAfter,
                        enabled = enabled, kind = TrailButtonKind.QUIET,
                    )
                }
            }
        }
    } else if (review != null) {
        val label = taskApprovalLabel(summary)
        val message = label ?: stringResource(
            if (checking) R.string.tasks_review_loading else R.string.tasks_review_unknown,
        )
        Column(
            modifier = Modifier.fillMaxWidth()
                .background(colors.surface, RoundedCornerShape(TrailSpace.radiusControl))
                .padding(TrailSpace.gap12),
            verticalArrangement = Arrangement.spacedBy(TrailSpace.gap12),
        ) {
            Text(message, style = TrailType.body.withTrailReadingWeight(), color = colors.text)
            TrailButton(
                stringResource(R.string.tasks_review_request),
                onClick = { confirming = Any() }, enabled = enabled && !checking,
            )
        }
        confirming?.let { receipt ->
            fun dismiss() { if (confirming === receipt) confirming = null }
            SyDialog(title = stringResource(R.string.tasks_approve_resume_title), onDismiss = ::dismiss) {
                source?.let {
                    Text(stringResource(R.string.tasks_source_session, it),
                        style = TrailType.support.withTrailReadingWeight(), color = colors.supporting)
                }
                Text(message, style = TrailType.rowTitle.withTrailReadingWeight(), color = colors.text)
                // Missing evidence is not enough to authorize. Dismissal is not rejection.
                if (label != null && !checking) {
                    Text(stringResource(R.string.tasks_approve_resume_warning),
                        style = TrailType.body.withTrailReadingWeight(), color = colors.supporting)
                    TrailButton(
                        stringResource(R.string.tasks_approve_resume),
                        onClick = {
                            if (confirming === receipt) {
                                confirming = null
                                onApprove()
                            }
                        },
                        enabled = enabled, modifier = Modifier.fillMaxWidth(),
                    )
                }
                TrailButton(
                    stringResource(R.string.tasks_reject_once),
                    onClick = {
                        if (confirming === receipt) {
                            confirming = null
                            onReject()
                        }
                    },
                    enabled = enabled, kind = TrailButtonKind.SECONDARY, modifier = Modifier.fillMaxWidth(),
                )
                TrailButton(
                    stringResource(R.string.common_cancel),
                    onClick = ::dismiss, kind = TrailButtonKind.QUIET, modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    } else if (task.occurrenceOwnsPlan) {
        val queued = task.status == AutomationStatus.QUEUED ||
            (task.activeManualRunId != null && task.activeExecutionId == null)
        Text(
            stringResource(if (queued) R.string.tasks_queued_note else R.string.tasks_unverified_owner),
            style = TrailType.support.withTrailReadingWeight(), color = colors.supporting,
        )
    }
}
