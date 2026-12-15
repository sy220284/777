package com.shenyan.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight

/** Optional host actions; an independent detail/preview never manufactures a global destination. */
@Immutable
data class TrailChromeActions(
    val onHistory: (() -> Unit)? = null,
    val onSearch: (() -> Unit)? = null,
    val onManage: (() -> Unit)? = null,
    val backLabel: String = "返回",
    val isAnchorRoot: Boolean = false,
)

val LocalTrailChromeActions = staticCompositionLocalOf { TrailChromeActions() }

@Composable
fun TrailTopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    leading: @Composable RowScope.() -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = LocalTrailColors.current
    val inset = TrailSpace.pageInset(LocalConfiguration.current.screenWidthDp)
    Row(
        modifier.fillMaxWidth().background(colors.paper).heightIn(min = 56.dp)
            .padding(horizontal = (inset - 8.dp).coerceAtLeast(0.dp)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap4),
    ) {
        if (onBack != null) TrailIconAction(Icons.AutoMirrored.Filled.ArrowBack,
            LocalTrailChromeActions.current.backLabel, onBack)
        leading()
        Text(
            title,
            modifier = Modifier.weight(1f).semantics { heading() }.padding(vertical = TrailSpace.gap12),
            color = colors.text,
            style = TrailType.topBar.withTrailReadingWeight(),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        actions()
    }
}

/** A distinct native window: Back dismisses it without dispatching to the page behind it. */
@Composable
fun TrailFullPageOverlay(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalTrailColors.current
    Dialog(
        onDismissRequest = onBack,
        properties = DialogProperties(
            dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
        ),
    ) {
        Column(
            Modifier.fillMaxSize().background(colors.paper).safeDrawingPadding()
                .then(modifier).semantics { testTagsAsResourceId = true },
            content = content,
        )
    }
}


@Composable
fun TrailIconAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = LocalTrailColors.current
    IconButton(onClick, modifier.size(TrailSpace.hit).trailFocusOutline(24.dp), enabled = enabled) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(TrailSpace.icon),
            tint = if (enabled) colors.text else colors.supporting)
    }
}

enum class TrailButtonKind { PRIMARY, SECONDARY, QUIET, DANGER }

@Composable
fun TrailButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    kind: TrailButtonKind = TrailButtonKind.PRIMARY,
) {
    val colors = LocalTrailColors.current
    val shape = RoundedCornerShape(TrailSpace.radiusControl)
    val fill = when {
        !enabled -> colors.surface
        kind == TrailButtonKind.PRIMARY -> colors.accent
        kind == TrailButtonKind.SECONDARY -> colors.input
        else -> colors.paper
    }
    val ink = when {
        !enabled -> colors.supporting
        kind == TrailButtonKind.PRIMARY -> colors.onAccent
        kind == TrailButtonKind.DANGER -> colors.danger
        kind == TrailButtonKind.QUIET -> colors.accentStrong
        else -> colors.text
    }
    Box(
        modifier.widthIn(min = TrailSpace.hit).heightIn(min = TrailSpace.primaryHeight)
            .trailFocusOutline(TrailSpace.radiusControl)
            .clip(shape)
            .background(fill)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = TrailSpace.gap16, vertical = TrailSpace.gap12),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = ink, textAlign = TextAlign.Center, style = TrailType.rowTitle.withTrailReadingWeight())
    }
}

@Composable
fun TrailListRow(
    title: String,
    supporting: String? = null,
    modifier: Modifier = Modifier,
    leading: @Composable RowScope.() -> Unit = {},
    trailing: @Composable RowScope.() -> Unit = {},
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val colors = LocalTrailColors.current
    TrailRecordRow(modifier = modifier, enabled = enabled, onClick = onClick) {
        leading()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TrailSpace.gap4)) {
            Text(title, color = if (enabled) colors.text else colors.supporting,
                style = TrailType.rowTitle.withTrailReadingWeight())
            if (supporting != null) Text(supporting, color = colors.supporting,
                style = TrailType.support.withTrailReadingWeight())
        }
        trailing()
    }
}

/** Shared reading row when a real record has extra status or independently locatable labels. */
@Composable
fun TrailRecordRow(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    horizontalInset: Dp = 0.dp,
    verticalAlignment: Alignment.Vertical = Alignment.CenterVertically,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = TrailSpace.rowMin)
            .then(if (onClick == null) Modifier else Modifier.trailFocusOutline(0.dp)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick))
            .padding(horizontal = horizontalInset, vertical = TrailSpace.gap12),
        horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap12),
        verticalAlignment = verticalAlignment,
        content = content,
    )
}

@Composable
fun TrailRule(modifier: Modifier = Modifier) {
    HorizontalDivider(modifier, color = LocalTrailColors.current.divider)
}


@Composable
private fun Modifier.trailFocusOutline(radius: Dp): Modifier {
    val focusInk = LocalTrailColors.current.focus
    var focused by remember { mutableStateOf(false) }
    return onFocusChanged { focused = it.isFocused }.drawWithContent {
        drawContent()
        if (focused) {
            val gap = 2.dp.toPx()
            val stroke = 2.dp.toPx()
            val reach = gap + stroke / 2f
            drawRoundRect(
                color = focusInk,
                topLeft = Offset(-reach, -reach),
                size = Size(size.width + 2 * reach, size.height + 2 * reach),
                cornerRadius = CornerRadius(radius.toPx() + reach),
                style = Stroke(width = stroke),
            )
        }
    }
}
