package com.labteto.dshmobile.ui.screens.settings

import com.shenyan.designsystem.foundation.SyMetric


import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.components.SyEntryIcons
import com.shenyan.designsystem.components.TrailRule
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight

/** Keep search and menu affordances tied to the destination, not to the search keyword. */
internal val SettingsDestination.settingsIcon: ImageVector
    get() = when (this) {
        SettingsDestination.ROOT -> SyEntryIcons.Settings
        SettingsDestination.SEARCH -> SyEntryIcons.Search
        SettingsDestination.MODELS -> SyEntryIcons.Models
        SettingsDestination.ACCOUNT -> SyEntryIcons.Account
        SettingsDestination.MODEL_PERFORMANCE -> SyEntryIcons.Performance
        SettingsDestination.MODEL_USAGE, SettingsDestination.PRICING, SettingsDestination.USAGE,
        SettingsDestination.USAGE_LOG, SettingsDestination.USAGE_DETAIL -> SyEntryIcons.Usage
        SettingsDestination.MINIMAX_QUOTA -> SyEntryIcons.Quota
        SettingsDestination.SESSION_STORAGE -> SyEntryIcons.SessionStorage
        SettingsDestination.MEMORY, SettingsDestination.MEMORY_MANAGEMENT -> SyEntryIcons.Memory
        SettingsDestination.MEMORY_SETTINGS -> SyEntryIcons.ChatStyle
        SettingsDestination.APPEARANCE -> SyEntryIcons.Appearance
        SettingsDestination.NOTIFICATIONS -> SyEntryIcons.Notifications
        SettingsDestination.PERMISSIONS -> SyEntryIcons.Permissions
        SettingsDestination.ADVANCED, SettingsDestination.DIAGNOSTICS -> SyEntryIcons.Advanced
    }

/**
 * One quiet settings group: a single surface with independent, full-width tap targets.
 * Section headers live outside it so the content reads as a menu, not stacked cards.
 */
@Composable
internal fun AppSettingsSection(compact: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    // Only headings and dividers separate entries; no plate or shadow.
    Column(
        modifier = Modifier.fillMaxWidth().testTag("settingsOpenSection")
            .padding(vertical = if (compact) SyMetric.gapXs else SyMetric.gapSm),
        verticalArrangement = Arrangement.Top,
        content = content,
    )
}

@Composable
internal fun AppSettingsMenuGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd)) {
        com.shenyan.designsystem.components.SySectionHeader(title,
            modifier = Modifier.padding(start = SyMetric.gapLg, top = SyMetric.gapMd))
        AppSettingsSection(compact = true, content = content)
    }
}

@Composable
internal fun SettingsGroupTitle(text: String) {
    TrailManagementHeading(text,
        modifier = Modifier.settingsSearchAnchor(text)
            .padding(top = TrailSpace.gap12, bottom = TrailSpace.gap8))
}

@Composable
internal fun AppSettingsDivider() {
    TrailRule()
}

@Composable
internal fun AppSettingsRow(
    icon: ImageVector?,
    title: String,
    subtitle: String? = null,
    value: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    compact: Boolean = false,
    reservedEntryHeight: Dp? = null,
    showChevron: Boolean = true,
) {
    val colors = LocalTrailColors.current
    val titleStyle = TrailType.rowTitle.withTrailReadingWeight()
    val supportingStyle = TrailType.support.withTrailReadingWeight()
    val labels: @Composable (Modifier, String?) -> Unit = { modifier, stackedValue ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(TrailSpace.gap4)) {
            Text(title, style = titleStyle, color = colors.text)
            subtitle?.takeIf(String::isNotBlank)?.let {
                Text(it, style = supportingStyle, color = colors.supporting)
            }
            stackedValue?.let { Text(it, style = supportingStyle, color = colors.supporting) }
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .settingsSearchAnchor(title)
            .heightIn(min = reservedEntryHeight ?: TrailSpace.rowMin)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = TrailSpace.gap4, vertical = if (compact) TrailSpace.gap12 else TrailSpace.gap16),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap12),
    ) {
        icon?.let { settingsIcon ->
            // Keep the alignment column separate from the 21dp visual glyph.
            Box(
                modifier = Modifier.size(32.dp).testTag("settingsRowIcon"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = settingsIcon,
                    contentDescription = null,
                    tint = colors.supporting,
                    modifier = Modifier.size(TrailSpace.icon),
                )
            }
        }
        if (value.isNullOrBlank()) {
            labels(Modifier.weight(1f), null)
        } else {
            // Measure only rows that have a value, after the icon and controls take their slots.
            BoxWithConstraints(Modifier.weight(1f)) {
                val measurer = rememberTextMeasurer()
                val inlineWidth = measurer.measure(title, style = titleStyle, softWrap = false).size.width +
                    measurer.measure(value, style = supportingStyle, softWrap = false).size.width +
                    with(LocalDensity.current) { TrailSpace.gap12.roundToPx() }
                if (inlineWidth <= constraints.maxWidth) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap12)) {
                        labels(Modifier.weight(1f), null)
                        Text(value, style = supportingStyle, color = colors.supporting)
                    }
                } else {
                    labels(Modifier.fillMaxWidth(), value)
                }
            }
        }
        trailing?.invoke()
        if (onClick != null && showChevron) {
            Icon(
                FeatherIcons.ChevronRight,
                contentDescription = null,
                tint = colors.supporting,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}
