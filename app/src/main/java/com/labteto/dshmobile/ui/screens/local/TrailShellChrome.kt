package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.shenyan.designsystem.components.TrailListRow
import com.shenyan.designsystem.components.TrailFullPageOverlay
import com.shenyan.designsystem.components.TrailRule
import com.shenyan.designsystem.components.TrailTopBar
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight

/** The only three primary destinations. History and management own separate surfaces. */
@Composable
internal fun TrailAnchors(
    selected: TrailAnchor,
    hasPendingReview: Boolean,
    onSelect: (TrailAnchor) -> Unit,
    rail: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = LocalTrailColors.current
    val labels = listOf(
        stringResource(R.string.trail_anchor_conversation),
        stringResource(R.string.trail_anchor_projects),
        stringResource(R.string.trail_anchor_tasks),
    )
    if (rail) {
        Column(
            modifier.width(88.dp).fillMaxHeight().background(colors.surface)
                .safeDrawingPadding().padding(top = TrailSpace.gap16).selectableGroup()
                .testTag("trail-primary-rail"),
            verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
        ) {
            TrailAnchor.entries.zip(labels).forEach { (anchor, label) ->
                TrailAnchorButton(anchor, label, anchor == selected, hasPendingReview && anchor == TrailAnchor.TASKS,
                    stacked = true, onClick = { onSelect(anchor) }, modifier = Modifier.fillMaxWidth())
            }
        }
    } else {
        Column(modifier.fillMaxWidth().background(colors.paper).navigationBarsPadding().testTag("trail-primary-bar")) {
            TrailRule()
            val measurer = rememberTextMeasurer()
            val density = LocalDensity.current
            val labelStyle = TrailType.metadata.withTrailReadingWeight()
            val longestLabel = labels.maxOf { with(density) { measurer.measure(it, labelStyle).size.width.toDp() } }
            BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
                val stacked = longestLabel + TrailSpace.icon + TrailSpace.gap4 * 3 > maxWidth / 3
                Row(Modifier.fillMaxWidth()) {
                    TrailAnchor.entries.zip(labels).forEach { (anchor, label) ->
                        TrailAnchorButton(anchor, label, anchor == selected, hasPendingReview && anchor == TrailAnchor.TASKS,
                            stacked = stacked, onClick = { onSelect(anchor) }, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun TrailAnchorButton(
    anchor: TrailAnchor,
    label: String,
    selected: Boolean,
    needsReview: Boolean,
    stacked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val colors = LocalTrailColors.current
    val glyph = when (anchor) {
        TrailAnchor.CONVERSATION -> FeatherIcons.MessageCircle
        TrailAnchor.PROJECTS -> FeatherIcons.Folder
        TrailAnchor.TASKS -> FeatherIcons.CheckCircle
    }
    val pendingLabel = if (needsReview) stringResource(R.string.trail_navigation_pending) else null
    val ink = if (selected) colors.accentStrong else colors.supporting
    var focused by remember { mutableStateOf(false) }
    val tag = "trail-anchor-" + anchor.name.lowercase(java.util.Locale.ROOT)
    Column(
        modifier.heightIn(min = 58.dp).testTag(tag)
            .onFocusChanged { focused = it.isFocused }
            .then(if (focused) Modifier.border(2.dp, colors.focus) else Modifier)
            .then(if (pendingLabel == null) Modifier else Modifier.semantics { stateDescription = pendingLabel })
            .selectable(selected, role = Role.Tab, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.width(36.dp).height(3.dp).background(if (selected) colors.accent else Color.Transparent))
        val pictogram: @Composable () -> Unit = {
            Box(Modifier.size(TrailSpace.icon)) {
                Icon(glyph, null, Modifier.fillMaxSize(), tint = ink)
                if (needsReview) {
                    Box(Modifier.align(Alignment.TopEnd).size(7.dp).background(colors.attention, CircleShape)
                        .border(1.dp, colors.attentionInk, CircleShape))
                }
            }
        }
        val title: @Composable () -> Unit = {
            Text(label, color = ink, style = TrailType.metadata.withTrailReadingWeight(), textAlign = TextAlign.Center)
        }
        if (stacked) {
            Column(
                Modifier.padding(horizontal = TrailSpace.gap4, vertical = TrailSpace.gap4),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(TrailSpace.gap4),
            ) { pictogram(); title() }
        } else {
            Row(
                Modifier.heightIn(min = 54.dp).padding(horizontal = TrailSpace.gap4),
                horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap4),
                verticalAlignment = Alignment.CenterVertically,
            ) { pictogram(); title() }
        }
    }
}

/** The overlay changes destinations only. It never alters policy, credentials or tools. */
@Composable
internal fun TrailManagement(
    close: () -> Unit,
    showCapabilities: () -> Unit,
    showSettings: () -> Unit,
) {
    val colors = LocalTrailColors.current
    TrailFullPageOverlay(onBack = close, modifier = Modifier.testTag("trail-management")) {
        TrailTopBar(stringResource(R.string.trail_manage), onBack = close)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = TrailSpace.gap16, vertical = TrailSpace.gap24),
            verticalArrangement = Arrangement.spacedBy(TrailSpace.gap4),
        ) {
            Text(
                stringResource(R.string.trail_management_group),
                Modifier.semantics { heading() }.padding(bottom = TrailSpace.gap16),
                color = colors.text, style = TrailType.display.withTrailReadingWeight(),
            )
            TrailListRow(
                title = stringResource(R.string.tools_title),
                modifier = Modifier.testTag("trail-management-tools"),
                leading = { Icon(FeatherIcons.CheckSquare, null, tint = colors.accent) },
                trailing = { Icon(FeatherIcons.ChevronRight, null, tint = colors.supporting) },
                onClick = showCapabilities,
            )
            TrailRule()
            TrailListRow(
                title = stringResource(R.string.settings_title),
                modifier = Modifier.testTag("trail-management-settings"),
                leading = { Icon(FeatherIcons.SettingsOutline, null, tint = colors.accent) },
                trailing = { Icon(FeatherIcons.ChevronRight, null, tint = colors.supporting) },
                onClick = showSettings,
            )
        }
    }
}
