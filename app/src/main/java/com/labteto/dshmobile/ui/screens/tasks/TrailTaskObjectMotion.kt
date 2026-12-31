package com.labteto.dshmobile.ui.screens.tasks

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.automation.AutomationTask
import com.shenyan.designsystem.foundation.LocalSyReduceMotion
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailMotion

/** A visit proves which visual row opened the detail, never which action is authorized. */
internal data class TrailTaskObjectKey(
    val id: String,
    val createdAt: Long,
    val generation: Long,
    val reviewReference: String?,
    val section: TaskBoardSection,
    val entry: Int,
)

internal fun AutomationTask.trailObjectKey(section: TaskBoardSection, entry: Int) =
    TrailTaskObjectKey(id, createdAt, scheduleGeneration, reviewKey?.reference, section, entry)

internal class TrailTaskOrigin(val key: TrailTaskObjectKey, val bounds: Rect?) {
    fun matches(current: TrailTaskObjectKey?) = key == current
}

internal class TrailTaskRowBounds {
    var current: Rect? = null
}

internal data class TrailTaskTrace(val from: Rect, val to: Rect, val closing: Boolean)

// A plain visual sample, not Compose state; drawing it never schedules another recomposition.
internal class TrailTaskVisualSample {
    private var pose: Pair<TrailTaskTrace, Rect>? = null
    fun show(trace: TrailTaskTrace, bounds: Rect) { pose = trace to bounds }
    fun current(trace: TrailTaskTrace?) = pose?.takeIf { it.first === trace }?.second
}

internal fun trailTaskTrace(from: Rect?, to: Rect?, closing: Boolean): TrailTaskTrace? {
    fun usable(rect: Rect?) = rect != null && rect.width > 0f && rect.height > 0f &&
        rect.left.isFinite() && rect.top.isFinite() && rect.right.isFinite() && rect.bottom.isFinite()
    return if (usable(from) && usable(to) && from != to) TrailTaskTrace(checkNotNull(from), checkNotNull(to), closing)
    else null
}

internal fun trailTaskRect(from: Rect, to: Rect, progress: Float): Rect {
    val fraction = progress.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
    fun mix(a: Float, b: Float) = a + (b - a) * fraction
    return Rect(mix(from.left, to.left), mix(from.top, to.top), mix(from.right, to.right), mix(from.bottom, to.bottom))
}

/** Only a noninteractive outline travels. The real title and controls belong to one pane. */
@Composable
internal fun TrailTaskSharedTrace(trace: TrailTaskTrace?, sample: TrailTaskVisualSample, modifier: Modifier = Modifier) {
    if (trace == null || LocalSyReduceMotion.current) return
    val color = LocalTrailColors.current.accent
    val progress = remember(trace) { Animatable(0f) }
    var position by remember { mutableStateOf<Offset?>(null) }
    val spec = TrailMotion.tween<Float>(if (trace.closing) TrailMotion.exitMs else TrailMotion.enterMs)
    LaunchedEffect(trace, position != null) {
        if (position != null && progress.value < 1f) progress.animateTo(1f, spec)
    }
    Canvas(modifier.onGloballyPositioned { position = it.positionInRoot() }) {
        val root = position ?: return@Canvas
        val fraction = progress.value
        val bounds = trailTaskRect(trace.from, trace.to, fraction)
        sample.show(trace, bounds)
        if (fraction >= 1f) return@Canvas
        val frame = bounds.translate(-root)
        val size = Size(frame.width, frame.height)
        val corner = CornerRadius(12.dp.toPx())
        val strength = 1f - fraction
        drawRoundRect(color.copy(alpha = .09f * strength), frame.topLeft, size, corner)
        drawRoundRect(color.copy(alpha = .60f * strength), frame.topLeft, size, corner, style = Stroke(1.5.dp.toPx()))
    }
}
