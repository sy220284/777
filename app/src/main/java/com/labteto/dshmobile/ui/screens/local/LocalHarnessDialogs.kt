package com.labteto.dshmobile.ui.screens.local

import com.shenyan.designsystem.foundation.SyMetric




import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.shenyan.designsystem.components.SyTextField
import com.labteto.dshmobile.local.interaction.LocalApproval
import com.labteto.dshmobile.local.interaction.LocalApprovalImpact
import com.labteto.dshmobile.local.interaction.redactedTarget
import com.labteto.dshmobile.local.session.LocalConversationMode
import com.labteto.dshmobile.ui.agentApprovalPurposeRes
import com.labteto.dshmobile.ui.agentOperationLabelRes
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet
import com.shenyan.designsystem.components.SySheetChoiceRow
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.withReadingWeight
import kotlinx.coroutines.launch

@Composable
internal fun NewSessionModeDialog(
    onDismiss: () -> Unit,
    onSelect: (LocalConversationMode) -> Unit,
) {
    SyResponsiveSheet(
        title = stringResource(R.string.local_new_session_dialog_title),
        onDismiss = onDismiss,
        seamlessBackground = true,
    ) {
        SySheetChoiceRow(
            modifier = Modifier.heightIn(min = 72.dp),
            title = stringResource(R.string.local_new_session_continue),
            onClick = { onSelect(LocalConversationMode.CONTINUATION) },
        )
        SySheetChoiceRow(
            modifier = Modifier.heightIn(min = 72.dp),
            title = stringResource(R.string.local_new_session_independent),
            onClick = { onSelect(LocalConversationMode.INDEPENDENT) },
        )
    }
}

@Composable
internal fun ApprovalDialog(
    approval: LocalApproval,
    safeAutoApprovalEnabled: Boolean,
    buttons: LocalApprovalButtons,
) {
    val target = remember(approval) { approval.redactedTarget() }
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    val impactLabel = stringResource(
        when (approval.impact) {
            LocalApprovalImpact.LOW -> R.string.local_approval_impact_low
            LocalApprovalImpact.MEDIUM -> R.string.local_approval_impact_medium
            LocalApprovalImpact.HIGH -> R.string.local_approval_impact_high
            LocalApprovalImpact.CRITICAL -> R.string.local_approval_impact_critical
        },
    )
    SyResponsiveSheet(title = stringResource(R.string.local_approval_title), onDismiss = buttons.onDeny,
        dismissEnabled = false, showDragHandle = false, scrollable = true, seamlessBackground = false) {
        Text(
            stringResource(agentOperationLabelRes(approval.toolName)) + " · " + target,
            style = SyType.base16Strong.withReadingWeight(),
            color = colors.text,
        )
        Text(
            stringResource(R.string.local_approval_impact, impactLabel),
            style = SyType.caption11Strong.withReadingWeight(),
            color = when (approval.impact) {
                LocalApprovalImpact.LOW -> colors.textTertiary
                LocalApprovalImpact.MEDIUM -> colors.warningInk
                LocalApprovalImpact.HIGH,
                LocalApprovalImpact.CRITICAL -> colors.dangerInk
            },
        )

        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                Modifier.padding(SyMetric.gapLg),
                verticalArrangement = Arrangement.spacedBy(SyMetric.gapXs),
            ) {
                Text(
                    stringResource(R.string.local_approval_purpose_title),
                    style = SyType.small13Strong.withReadingWeight(),
                    color = colors.text,
                )
                Text(
                    stringResource(agentApprovalPurposeRes(approval.toolName)),
                    style = SyType.small13.withReadingWeight(),
                    color = colors.textSecondary,
                )
            }
        }

        Text(
            stringResource(
                when {
                    approval.canAutoApproveSafely -> R.string.local_approval_safe_scope
                    approval.canApproveDeviceTurn -> R.string.local_approval_device_scope
                    else -> R.string.local_approval_high_risk_scope
                },
            ),
            style = SyType.caption11.withReadingWeight(),
            color = colors.textTertiary,
        )

        SyButton(
            stringResource(R.string.local_approval_once),
            buttons.onApprove,
            modifier = Modifier.fillMaxWidth(),
        )
        SyButton(
            stringResource(R.string.local_approval_reject),
            buttons.onDeny,
            modifier = Modifier.fillMaxWidth(),
            variant = SyButtonVariant.Outline,
        )
        if (!safeAutoApprovalEnabled) {
            SyButton(
                stringResource(R.string.local_approval_enable_safe),
                buttons.onAutoApprove,
                modifier = Modifier.fillMaxWidth(),
                variant = SyButtonVariant.Ghost,
            )
        } else {
            Text(
                stringResource(R.string.local_approval_safe_enabled),
                style = SyType.caption11.withReadingWeight(),
                color = colors.textTertiary,
            )
        }
        if (approval.canApproveDeviceTurn) {
            SyButton(
                stringResource(R.string.local_approval_device_turn),
                buttons.onApproveDeviceTurn,
                modifier = Modifier.fillMaxWidth(),
                variant = SyButtonVariant.Ghost,
            )
        }
    }
}

@Composable
internal fun QuestionDialog(
    question: String,
    options: List<String>,
    onAnswer: suspend (String) -> Boolean,
    onDismiss: () -> Unit,
    requireConfirmation: Boolean = false,
    questionId: String = question,
) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    var answer by rememberSaveable(questionId) { mutableStateOf("") }
    var selected by rememberSaveable(questionId) { mutableStateOf("") }
    var failed by rememberSaveable(questionId) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun submit(value: String) {
        scope.launch { failed = !onAnswer(value) }
    }
    SyResponsiveSheet(
        title = stringResource(R.string.local_question_title),
        onDismiss = onDismiss,
        dismissEnabled = false,
        showDragHandle = false,
        scrollable = true,
        seamlessBackground = !requireConfirmation,
    ) {
        Text(question, style = SyType.base16Strong.withReadingWeight(), color = colors.text)
        options.forEach { option ->
            SySheetChoiceRow(
                title = option,
                selected = requireConfirmation && selected == option,
                onClick = {
                    if (requireConfirmation) {
                        selected = option
                        answer = ""
                        failed = false
                    } else {
                        submit(option)
                    }
                },
            )
        }
        SyTextField(
            value = answer,
            onValueChange = {
                answer = it
                selected = ""
                failed = false
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.local_question_custom_answer)) },
            maxLines = 4,
        )
        if (failed) {
            Text(stringResource(R.string.local_question_submit_failed), color = colors.dangerInk)
        }
        SyButton(
            text = stringResource(R.string.local_question_submit),
            onClick = { submit(answer.ifBlank { if (requireConfirmation) selected else "" }) },
            modifier = Modifier.fillMaxWidth(),
            enabled = answer.isNotBlank() || (requireConfirmation && selected.isNotBlank()),
        )
        SyButton(
            text = stringResource(R.string.common_cancel),
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth(),
            variant = SyButtonVariant.Ghost,
        )
    }
}
