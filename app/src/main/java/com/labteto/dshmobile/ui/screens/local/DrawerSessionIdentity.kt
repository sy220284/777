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
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.session.LocalSessionSummary
import com.labteto.dshmobile.ui.components.StateDot
import com.labteto.dshmobile.ui.components.StateDotState
import com.shenyan.designsystem.foundation.LocalSyMotionTempo
import com.shenyan.designsystem.foundation.LocalSyReduceMotion
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.SyMotion
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight

internal enum class TrailHistoryPresentation {
    HISTORY, SESSION_SEARCH, GLOBAL_SEARCH;

    fun globalNeedle(query: String): String = if (this == GLOBAL_SEARCH) query.trim() else ""
}

internal enum class HistoryRowState { ARCHIVED, RUNNING, CURRENT, RECENT }

/** A stopped run is not a completion receipt. Old records never carry a live state. */
internal fun historyRowState(current: Boolean, running: Boolean, archived: Boolean) = when {
    archived -> HistoryRowState.ARCHIVED
    current && running -> HistoryRowState.RUNNING
    current -> HistoryRowState.CURRENT
    else -> HistoryRowState.RECENT
}

@Composable
internal fun DrawerSessionDetail(current: Boolean, running: Boolean, archived: Boolean) {
    val state = historyRowState(current, running, archived)
    val detail = when (state) {
        HistoryRowState.ARCHIVED -> stringResource(R.string.local_archived_session_badge)
        HistoryRowState.RUNNING -> stringResource(R.string.local_drawer_running)
        HistoryRowState.CURRENT -> stringResource(R.string.sy_v5_session_current)
        HistoryRowState.RECENT -> return
    }
    val colors = LocalTrailColors.current
    Row(
        horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state == HistoryRowState.RUNNING) {
            Box(Modifier.clearAndSetSemantics { }) { StateDot(StateDotState.Running) }
        }
        Text(
            text = detail,
            style = TrailType.metadata.withTrailReadingWeight(),
            color = if (state == HistoryRowState.ARCHIVED) colors.supporting else colors.accentStrong,
        )
    }
}

/** Grow the current mark in place so a transition never shifts touch targets. */
@Composable
internal fun Modifier.currentSessionMark(current: Boolean): Modifier {
    val ink = LocalTrailColors.current.accent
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
            val extent = TrailSpace.gap16.toPx() * progress.value
            drawLine(ink, Offset(x, center.y - extent), Offset(x, center.y + extent),
                strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}

/** Match the actual row, not an obsolete override or the first object of a batch. */
internal fun historyDeleteTitle(
    ids: Set<String>,
    sessions: List<LocalSessionSummary>,
    titleOverrides: Map<String, String>,
): String? {
    val id = ids.singleOrNull() ?: return null
    val session = sessions.firstOrNull { it.id == id } ?: return null
    return (titleOverrides[id] ?: session.title).takeIf { it.isNotBlank() }
}
