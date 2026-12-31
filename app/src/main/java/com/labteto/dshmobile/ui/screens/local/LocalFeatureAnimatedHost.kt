package com.labteto.dshmobile.ui.screens.local

import android.view.View
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import com.labteto.dshmobile.ui.components.LocalFeatureBackEnabled
import com.labteto.dshmobile.ui.shenyan.LocalSyReducedMotion
import com.labteto.dshmobile.ui.theme.SyAnimations
import com.shenyan.designsystem.foundation.LocalSyMotionTempo
import com.shenyan.designsystem.foundation.LocalSyReduceMotion
import com.shenyan.designsystem.foundation.TrailMotion

internal enum class TrailStep(val ms: Int) {
    ENTER(TrailMotion.enterMs), EXIT(TrailMotion.exitMs), PEER(TrailMotion.pageMs),
}

/** A replacement branch is a peer even if the previous branch happened to be deeper. */
internal fun trailStep(from: List<String>, to: List<String>): TrailStep = when {
    from.size < to.size && from.indices.all { from[it] == to[it] } -> TrailStep.ENTER
    from.size > to.size && to.indices.all { from[it] == to[it] } -> TrailStep.EXIT
    else -> TrailStep.PEER
}

internal fun trailBackProgress(value: Float, reduced: Boolean, foreground: Boolean): Float =
    if (reduced || !foreground || !value.isFinite()) 0f else value.coerceIn(-1f, 1f)

/**
 * A single incoming surface, never two superimposed text layers. LocalHarnessScreen still owns
 * saved route state and the only predictive-back commit; this host is purely its visual projection.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun LocalFeatureAnimatedHost(
    stack: List<String>,
    // Physical direction: left-edge progress is positive, right-edge progress is negative.
    predictiveBackProgress: Float = 0f,
    coveredByDrawer: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable (LocalFeaturePage) -> Unit,
) {
    val current = localFeatureCurrent(stack)
    val reduced = LocalSyReduceMotion.current || LocalSyReducedMotion.current
    val tempo = LocalSyMotionTempo.current
    val forward = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val density = LocalDensity.current
    val backPx = with(density) { SyAnimations.predictiveBackMaxOffset.toPx() }
    val routePx = backPx * forward
    val peerPx = with(density) { TrailMotion.pageTravel.roundToPx() } * forward
    val preview = trailBackProgress(
        predictiveBackProgress, reduced, !coveredByDrawer && current != LocalFeaturePage.HOME,
    )
    val navigation = updateTransition(stack, label = "TrailNavigation")
    val step = trailStep(navigation.segment.initialState, navigation.segment.targetState)
    SharedTransitionLayout(modifier = modifier.clipToBounds()) {
        val layout = this
        navigation.AnimatedContent(
            contentKey = { localFeatureCurrent(it).name },
            modifier = Modifier.fillMaxSize().graphicsLayer { translationX = backPx * preview },
            transitionSpec = {
                val enter = if (reduced || coveredByDrawer) EnterTransition.None else {
                    val move = trailStep(initialState, targetState)
                    slideInHorizontally(TrailMotion.spec(move.ms, reduced, tempo)) {
                        when (move) {
                            TrailStep.ENTER -> routePx.toInt()
                            TrailStep.EXIT -> -routePx.toInt()
                            TrailStep.PEER -> peerPx
                        }
                    }
                }
                // No exit scrim, pointer interceptor, duplicated opacity animation or size tween.
                (enter togetherWith ExitTransition.None).using(null)
            },
        ) { renderedStack ->
            val page = localFeatureCurrent(renderedStack)
            val target = page == current
            CompositionLocalProvider(
                LocalFeatureBackEnabled provides (target && !coveredByDrawer),
                LocalFeatureSharedTransitionScope provides layout,
                LocalFeatureVisibilityScope provides this,
                LocalTrailWindow provides LocalView.current,
                LocalTrailStep provides step.takeUnless { coveredByDrawer || reduced },
            ) {
                val surface = if (target) Modifier else Modifier.clearAndSetSemantics { }
                Box(surface.fillMaxSize()) { content(page) }
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
internal val LocalFeatureSharedTransitionScope =
    staticCompositionLocalOf<SharedTransitionScope?> { null }
internal val LocalFeatureVisibilityScope =
    staticCompositionLocalOf<AnimatedVisibilityScope?> { null }
private val LocalTrailWindow = staticCompositionLocalOf<View?> { null }
private val LocalTrailStep = compositionLocalOf<TrailStep?> { null }

/** Length-prefix the workspace: Android file names can themselves contain a colon. */
internal fun localArtifactTransitionKey(workspace: String, file: String): String =
    "workspace-file:${workspace.length}:$workspace:$file"

internal data class TrailArtifactKey(
    val owner: SessionOverlaySource,
    val reference: String,
    val origin: WorkspaceFileOrigin,
)

internal fun trailArtifactKey(
    owner: SessionOverlaySource?,
    workspace: String,
    file: String,
    origin: WorkspaceFileOrigin?,
    version: String?,
): TrailArtifactKey? {
    if (owner == null || origin == null || workspace.isBlank() || file.isBlank()) return null
    if (!origin.matches(owner.identity.sessionId, file)) return null
    if (version.isNullOrBlank() || version != origin.versionAtSource) return null
    return TrailArtifactKey(owner, localArtifactTransitionKey(workspace, file), origin)
}

/** The old path-only API deliberately falls back to the page transition, never a guessed match. */
@Composable
internal fun Modifier.localArtifactSharedBounds(workspace: String, file: String): Modifier =
    localArtifactSharedBounds(workspace, file, origin = null, version = null)

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Modifier.localArtifactSharedBounds(
    workspace: String,
    file: String,
    origin: WorkspaceFileOrigin?,
    version: String?,
): Modifier {
    if (origin == null || version.isNullOrBlank()) return this
    if (LocalSyReduceMotion.current || LocalSyReducedMotion.current) return this
    val ms = LocalTrailStep.current?.ms ?: return this
    val scope = LocalFeatureSharedTransitionScope.current ?: return this
    val visibility = LocalFeatureVisibilityScope.current ?: return this
    // A Dialog/Sheet in another Android view cannot reuse a stale preview from the activity.
    if (LocalTrailWindow.current !== LocalView.current) return this
    val identity = LocalResourceOwner.current.invoke() ?: return this
    val live = SessionOverlaySource(identity, LocalSessionOverlayEpoch.current)
    val captured = remember(workspace, file, origin, version) { live }
    if (live != captured) return this
    val key = trailArtifactKey(captured, workspace, file, origin, version) ?: return this
    val tempo = LocalSyMotionTempo.current
    return with(scope) {
        this@localArtifactSharedBounds.sharedBounds(
            sharedContentState = rememberSharedContentState(key),
            animatedVisibilityScope = visibility,
            enter = EnterTransition.None,
            exit = ExitTransition.None,
            boundsTransform = { _, _ -> TrailMotion.spec(ms, reduced = false, tempo = tempo) },
        )
    }
}
