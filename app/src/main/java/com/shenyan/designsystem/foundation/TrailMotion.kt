package com.shenyan.designsystem.foundation

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween as composeTween
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

/** The trail is a destination, not a queue: preferences affect visuals, never command admission. */
object TrailMotion {
    const val enterMs = 270
    const val exitMs = 195
    const val drawerEnterMs = 235
    const val drawerExitMs = exitMs
    const val pageMs = 160
    const val progressMs = 240
    val pageTravel = 13.dp

    val objectEase = Easing { fraction ->
        val remaining = 1f - fraction
        1f - remaining * remaining * remaining
    }
    val pageEase = CubicBezierEasing(.16f, .68f, .22f, 1f)
    val progressEase = CubicBezierEasing(.22f, .7f, .16f, 1f)

    /** Use outside non-composable transition lambdas. The app tempo is applied exactly once. */
    @Composable
    fun <T> tween(ms: Int = enterMs): TweenSpec<T> =
        spec(ms, LocalSyReduceMotion.current, LocalSyMotionTempo.current)

    fun <T> spec(ms: Int, reduced: Boolean, tempo: Float = 1f): TweenSpec<T> = composeTween(
        durationMillis = SyMotion.duration(ms, reduced, tempo.takeIf { it.isFinite() } ?: 1f),
        easing = when (ms) {
            pageMs -> pageEase
            progressMs -> progressEase
            else -> objectEase
        },
    )
}
