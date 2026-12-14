package com.labteto.dshmobile.ui.shenyan

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.shenyan.designsystem.components.SyFlatSurface
import com.shenyan.designsystem.components.SyChatComposer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.shenyan.designsystem.foundation.LocalSyColors
import com.shenyan.designsystem.foundation.LocalSyReduceMotion
import com.shenyan.designsystem.foundation.SyMetric
import com.shenyan.designsystem.foundation.SyMotion
import com.shenyan.designsystem.foundation.LocalSyMotionTempo
import com.labteto.dshmobile.ui.theme.BackgroundRegion
import com.labteto.dshmobile.ui.theme.LocalAppBackgroundState
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.withReadingWeight

const val SY_COMPOSER_FIELD_TAG = "sy-composer-field"
const val SY_CONVERSATION_COMPOSER_TAG = "sy-conversation-composer"

object SyComposerMetrics {
    val actionTouchTarget = SyMetric.touch
    val actionVisualSize = 32.dp
    val primaryActionVisualSize = 34.dp
    val actionIconSize = 18.dp
}

/** Wallpaper analysis stays owned by the host; the new library owns bubble drawing. */
@Composable
fun SyUserBubble(text: String, modifier: Modifier = Modifier) {
    val p = LocalSyColors.current
    val wallpaper = LocalAppBackgroundState.current
    val fill = wallpaper.surfaceColor(p.selected, BackgroundRegion.MIDDLE, .76f, .96f)
    val edge = if (wallpaper.hasImage) {
        if (wallpaper.darkTheme) Color.White.copy(alpha = .28f) else Color.Black.copy(alpha = .24f)
    } else p.border
    com.shenyan.designsystem.components.SyUserBubble(text, modifier, fill, edge, SyType.chatBody.withReadingWeight())
}

/**
 * Real stateful composer input; V5 colours and touch sizing, but no synthetic chat logic.
 * Historical test tag retained so existing IME/scroll tests remain meaningful.
 */
@Composable
fun SyComposerField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    maxLines: Int = 6,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    onFocusedChange: (Boolean) -> Unit = {},
) {
    val p = LocalSyColors.current
    BasicTextField(
        value = value, onValueChange = onValueChange,
        modifier = modifier.testTag(SY_COMPOSER_FIELD_TAG)
            .heightIn(min = SyMetric.touch)
            .onFocusChanged { onFocusedChange(it.isFocused) }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        enabled = enabled, visualTransformation = visualTransformation,
        maxLines = maxLines,
        textStyle = MaterialTheme.typography.bodyMedium.copy(
            color = if (enabled) p.text else p.textTertiary,
        ),
        cursorBrush = SolidColor(p.linkInk),
        decorationBox = { field ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(
                        placeholder, style = MaterialTheme.typography.bodyMedium,
                        color = p.textTertiary, maxLines = minOf(2, maxLines),
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                field()
            }
        },
    )
}

/** Geometry and real callbacks for both Chat and Work composers. */
@Composable
fun SyConversationComposer(
    modifier: Modifier = Modifier,
    surfaceColor: Color = LocalSyColors.current.materialL3,
    shadowElevation: Dp = 0.dp,
    animateSize: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    SyChatComposer(
        modifier = modifier.testTag(SY_CONVERSATION_COMPOSER_TAG)
            .fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
        surfaceColor = surfaceColor,
        shadowElevation = shadowElevation,
        animateSize = animateSize,
        content = content,
    )
}

/** Action wheel: a 32dp glyph plate inside the 48dp accessibility target. */
@Composable
fun SyComposerAction(
    icon: ImageVector?,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = LocalSyColors.current.textSecondary,
    containerColor: Color = Color.Transparent,
    visualSize: Dp = SyComposerMetrics.actionVisualSize,
    iconSize: Dp = SyComposerMetrics.actionIconSize,
    content: (@Composable () -> Unit)? = null,
    iconPainter: Painter? = null,
    disabledTint: Color? = null,
    disabledContainerColor: Color? = null,
) {
    val p = LocalSyColors.current
    SyFlatSurface(
        onClick = onClick, enabled = enabled,
        modifier = modifier.size(SyMetric.touch)
            .semantics { this.contentDescription = contentDescription },
        color = Color.Transparent,
        shape = CircleShape,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(visualSize).background(
                    if (enabled) containerColor else disabledContainerColor ?: containerColor.copy(alpha = .38f),
                    CircleShape,
                ),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    content != null -> content()
                    iconPainter != null -> Icon(iconPainter, contentDescription = null,
                        tint = if (enabled) tint else disabledTint ?: p.textTertiary,
                        modifier = Modifier.size(iconSize))
                    icon != null -> Icon(icon, contentDescription = null,
                        tint = if (enabled) tint else disabledTint ?: p.textTertiary,
                        modifier = Modifier.size(iconSize))
                }
            }
        }
    }
}

/** Keep saveable page state and shared transitions while the navigation owner changes depth. */
@Composable
fun <T> SyHierarchyPage(
    page: T,
    pageKey: (T) -> String,
    depth: (T) -> Int,
    modifier: Modifier = Modifier,
    content: @Composable AnimatedVisibilityScope.(T) -> Unit,
) {
    val holder = rememberSaveableStateHolder()
    val reduceMotion = LocalSyReduceMotion.current
    val tempo = LocalSyMotionTempo.current
    val peerOffset = with(LocalDensity.current) { SyMetric.navigationPeerOffset.roundToPx() }
    val forward = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    AnimatedContent(
        targetState = page,
        modifier = modifier,
        contentKey = pageKey,
        transitionSpec = {
            if (reduceMotion) {
                (EnterTransition.None togetherWith ExitTransition.None).using(null)
            } else {
                val direction = depth(targetState).compareTo(depth(initialState))
                val duration = SyMotion.duration(when {
                    direction > 0 -> SyMotion.pushMs
                    direction < 0 -> SyMotion.pagePopMs
                    else -> SyMotion.pagePeerMs
                }, reducedMotion = false, tempo = tempo)
                // Returning reveals the parent from the opposite edge of the original push.
                val enter = slideInHorizontally(tween(duration, easing = SyMotion.ease)) { width ->
                    forward * when {
                        direction > 0 -> width / 10
                        direction < 0 -> -width / 20
                        else -> peerOffset
                    }
                } + fadeIn(tween(SyMotion.duration(SyMotion.pageEnterFadeMs, false, tempo)))
                val exit = slideOutHorizontally(tween(duration, easing = SyMotion.ease)) { width ->
                    forward * when {
                        direction > 0 -> -width / 20
                        direction < 0 -> width / 10
                        else -> -peerOffset
                    }
                } + fadeOut(tween(SyMotion.duration(SyMotion.pageExitFadeMs, false, tempo)))
                (enter togetherWith exit).using(SizeTransform(clip = false) { _, _ ->
                    tween(duration, easing = SyMotion.ease)
                })
            }
        },
        label = "syHierarchyPage",
    ) { shown ->
        holder.SaveableStateProvider(pageKey(shown)) { content(shown) }
    }
}
