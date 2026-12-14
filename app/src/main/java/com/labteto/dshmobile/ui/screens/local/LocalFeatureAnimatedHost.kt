package com.labteto.dshmobile.ui.screens.local

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import com.labteto.dshmobile.ui.components.LocalFeatureBackEnabled
import com.labteto.dshmobile.ui.shenyan.LocalSyReducedMotion
import com.labteto.dshmobile.ui.shenyan.SyHierarchyPage
import com.labteto.dshmobile.ui.theme.SyAnimations

/**
 * Owns the spatial grammar for the local feature stack.
 *
 * Screens provide the semantic page; this host alone decides how push/pop/peer swaps should move
 * so feature pages cannot drift into different transition directions or timings.
 *
 * Predictive back is intentionally a small direct-manipulation cue. Both system edges are Back;
 * opening the drawer is a separate content-area gesture owned by ModalNavigationDrawer.
 */
@Composable
internal fun LocalFeatureAnimatedHost(
    stack: List<String>,
    predictiveBackProgress: Float = 0f,
    coveredByDrawer: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable (LocalFeaturePage) -> Unit,
) {
    val predictiveBackMaxOffsetPx = with(LocalDensity.current) {
        SyAnimations.predictiveBackMaxOffset.toPx()
    }
    val settledBackProgress = predictiveBackProgress.coerceIn(0f, 1f)
    SharedTransitionLayout(modifier = modifier) {
        val sharedScope = this
        SyHierarchyPage(
            page = stack,
            pageKey = { localFeatureCurrent(it).name },
            depth = { it.size },
            modifier = Modifier.fillMaxSize().graphicsLayer {
                translationX = predictiveBackMaxOffsetPx * settledBackProgress
                alpha = 1f - (0.02f * settledBackProgress)
            },
        ) { renderedStack ->
            val renderedPage = localFeatureCurrent(renderedStack)
            CompositionLocalProvider(
                LocalFeatureBackEnabled provides (!coveredByDrawer && renderedPage == localFeatureCurrent(stack)),
                LocalFeatureSharedTransitionScope provides sharedScope,
                LocalFeatureVisibilityScope provides this,
            ) {
                content(renderedPage)
            }
        }
    }
}

/** Shared layout/visibility scopes are owned by this single navigation host. */
@OptIn(ExperimentalSharedTransitionApi::class)
internal val LocalFeatureSharedTransitionScope =
    staticCompositionLocalOf<SharedTransitionScope?> { null }
internal val LocalFeatureVisibilityScope =
    staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

/** Path-qualified bounds key avoids morphing two unrelated workspace files. */
internal fun localArtifactTransitionKey(workspace: String, file: String): String =
    "workspace-file:$workspace:$file"

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun Modifier.localArtifactSharedBounds(workspace: String, file: String): Modifier {
    val scope = LocalFeatureSharedTransitionScope.current ?: return this
    val visibility = LocalFeatureVisibilityScope.current ?: return this
    val motion = com.shenyan.designsystem.foundation.SyMotion
    val reduced = LocalSyReducedMotion.current
    val tempo = com.shenyan.designsystem.foundation.LocalSyMotionTempo.current
    if (reduced || file.isBlank()) return this
    return with(scope) {
        this@localArtifactSharedBounds.sharedBounds(
            sharedContentState = rememberSharedContentState(localArtifactTransitionKey(workspace, file)),
            animatedVisibilityScope = visibility,
            boundsTransform = { _, _ -> tween(motion.duration(motion.morphMs, reduced, tempo)) },
        )
    }
}
