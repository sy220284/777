package com.labteto.dshmobile.ui.screens.local

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.components.StateDot
import com.labteto.dshmobile.ui.components.StateDotState
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.withReadingWeight
import com.shenyan.designsystem.foundation.LocalSyColors
import com.shenyan.designsystem.foundation.LocalSyMotionTempo
import com.shenyan.designsystem.foundation.LocalSyReduceMotion
import com.shenyan.designsystem.foundation.SyMetric
import com.shenyan.designsystem.foundation.SyMotion

/** Only the active session can report a run. Never turn cleared activity into a success receipt. */
@Composable
internal fun DrawerSessionDetail(current: Boolean, running: Boolean, archived: Boolean) {
    val live = current && running && !archived
    val detail = when {
        archived -> stringResource(R.string.local_archived_session_badge)
        live -> stringResource(R.string.local_drawer_running)
        current -> stringResource(R.string.sy_v5_session_current)
        else -> return
    }
    val colors = LocalSyColors.current
    Row(
        horizontalArrangement = Arrangement.spacedBy(SyMetric.gapSm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (live) Box(Modifier.clearAndSetSemantics { }) { StateDot(StateDotState.Running) }
        Text(
            detail, style = SyType.xsmall12.withReadingWeight(),
            color = if (live) colors.successInk else colors.textSecondary,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Grow the current mark in place so a transition never shifts touch targets. */
@Composable
internal fun Modifier.currentSessionMark(current: Boolean): Modifier {
    val ink = LocalSyColors.current.linkInk
    val progress = animateFloatAsState(
        if (current) 1f else 0f,
        animationSpec = tween(
            SyMotion.duration(SyMotion.selectMs, LocalSyReduceMotion.current, LocalSyMotionTempo.current),
            easing = SyMotion.ease,
        ),
        label = "drawerCurrentSession",
    )
    return drawBehind {
        if (progress.value > 0f) {
            val x = if (layoutDirection == LayoutDirection.Ltr) 3.dp.toPx() else size.width - 3.dp.toPx()
            val extent = SyMetric.gapLg.toPx() * progress.value
            drawLine(ink, Offset(x, center.y - extent), Offset(x, center.y + extent),
                strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}
