package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.components.TrailIconAction
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.ui.components.FeatherIcons

/** A running Work turn queues new messages by default. Show steering only while drafting. */
internal fun shouldShowWorkSteeringChoice(
    mode: LocalUsageMode,
    running: Boolean,
    hasDraft: Boolean,
    dismissed: Boolean,
): Boolean = mode == LocalUsageMode.WORK && running &&
    hasDraft && !dismissed

/**
 * Never put a long warning into the same row as the action: on 393dp phones it becomes
 * a one-character column that expands the entire composer to most of the viewport.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LocalWorkSteeringChoice(
    selected: Boolean,
    showSteering: Boolean,
    onToggle: () -> Unit,
    onSubmit: (() -> Unit)?,
    onSubmitTask: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val palette = LocalTrailColors.current
    Column(
        Modifier.fillMaxWidth().testTag("work-steering-choice"),
        verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
            verticalArrangement = Arrangement.spacedBy(TrailSpace.gap4),
        ) {
            if (showSteering) TrailButton(
                label = stringResource(R.string.local_work_steer_now),
                kind = TrailButtonKind.SECONDARY, onClick = onToggle,
                modifier = Modifier.semantics { stateDescription = if (selected) "已展开" else "未展开" },
            )
            TrailButton(
                label = stringResource(R.string.local_work_submit_queue),
                kind = TrailButtonKind.PRIMARY, enabled = onSubmit != null,
                onClick = { onSubmit?.invoke() },
            )
            if (showSteering) TrailIconAction(FeatherIcons.X, stringResource(R.string.common_close), onDismiss)
        }
        if (selected && showSteering) {
            val shape = RoundedCornerShape(TrailSpace.radiusControl)
            Text(
                text = stringResource(R.string.local_work_steer_boundary),
                modifier = Modifier.fillMaxWidth().clip(shape).background(palette.attention).padding(TrailSpace.gap12),
                style = TrailType.support.withTrailReadingWeight(),
                color = palette.attentionInk,
            )
            TrailButton(
                label = stringResource(R.string.local_work_submit_steer),
                kind = TrailButtonKind.SECONDARY, enabled = onSubmitTask != null,
                onClick = { onSubmitTask?.invoke() },
            )
        }
    }
}
