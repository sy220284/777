package com.labteto.dshmobile.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.BuildConfig
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.shenyan.designsystem.components.TrailListRow
import com.shenyan.designsystem.components.TrailRule
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.LocalSyColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight

/** A heading and reading flow, not a stack of independent plates. */
@Composable
internal fun TrailManagementHeading(title: String, modifier: Modifier = Modifier) {
    Text(
        text = title,
        modifier = modifier.semantics { heading() },
        color = LocalTrailColors.current.text,
        style = TrailType.title.withTrailReadingWeight(),
    )
}

@Composable
internal fun TrailManagementSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8)) {
        TrailManagementHeading(title)
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

/** Keep settings fields on the same opaque reading plane without altering other domains. */
@Composable
internal fun TrailManagementReadingPlane(content: @Composable () -> Unit) {
    val host = LocalSyColors.current
    val trail = LocalTrailColors.current
    val local = remember(host, trail) {
        host.copy(
            canvas = trail.paper, topBar = trail.paper,
            materialL1 = trail.surface, materialL2 = trail.surface, materialL3 = trail.surface,
            materialL4 = trail.paper, materialL5 = trail.paper, materialSheen = trail.paper,
            surface = trail.surface, surfaceRaised = trail.input, surfaceSolid = trail.paper,
            border = trail.outline, text = trail.text, textSecondary = trail.supporting,
            textTertiary = trail.supporting, primary = trail.accent,
            primaryPressed = trail.accentStrong, onPrimary = trail.onAccent,
            selected = trail.trace, overlay = trail.scrim, danger = trail.danger, readingBackdrop = trail.paper,
        )
    }
    CompositionLocalProvider(LocalSyColors provides local, content = content)
}

@Composable
internal fun TrailSettingsHome(
    modelCount: Int?,
    readyPermissions: Int?,
    permissionReadFailed: Boolean,
    updateStatus: String?,
    onSearch: () -> Unit,
    onOpen: (SettingsDestination) -> Unit,
    onCheckUpdate: () -> Unit,
) {
    val colors = LocalTrailColors.current
    val search = stringResource(R.string.settings_search_title)
    Column(
        Modifier.fillMaxWidth().testTag("trail-settings-home"),
        verticalArrangement = Arrangement.spacedBy(TrailSpace.gap24),
    ) {
        TrailListRow(
            title = search,
            supporting = stringResource(R.string.settings_search_hint),
            modifier = Modifier.clip(RoundedCornerShape(TrailSpace.radiusControl))
                .background(colors.input).semantics { contentDescription = search }
                .testTag("trail-settings-home-search"),
            leading = {
                Icon(FeatherIcons.Search, contentDescription = null,
                    tint = colors.accentStrong, modifier = Modifier.padding(start = TrailSpace.gap16))
            },
            trailing = {
                Icon(FeatherIcons.ChevronRight, contentDescription = null,
                    tint = colors.accentStrong, modifier = Modifier.padding(end = TrailSpace.gap12))
            },
            onClick = onSearch,
        )
        SettingsHomeSection.entries.forEach { section ->
            TrailManagementSection(stringResource(section.titleRes)) {
                section.destinations.forEachIndexed { index, destination ->
                    if (index > 0) TrailRule()
                    val status = when (destination) {
                        SettingsDestination.MODELS -> modelCount?.let { stringResource(R.string.fluid_item_count, it) }
                        SettingsDestination.PERMISSIONS -> when (readyPermissions) {
                            null -> stringResource(if (permissionReadFailed)
                                R.string.settings_permissions_check_failed else R.string.common_loading)
                            PermissionSetupFeature.entries.size -> stringResource(R.string.advanced_device_status_ready)
                            else -> stringResource(R.string.permission_setup_enabled_count, readyPermissions)
                        }
                        else -> null
                    }
                    AppSettingsRow(
                        icon = destination.settingsIcon,
                        title = stringResource(checkNotNull(settingsPageEntry(destination)).titleRes),
                        value = status,
                        onClick = { onOpen(destination) },
                        compact = true,
                    )
                }
                if (section == SettingsHomeSection.SYSTEM) {
                    TrailRule()
                    UpdateCheckSettingsRow(updateStatus, onCheckUpdate)
                }
            }
        }
        Text(
            "${stringResource(R.string.app_name)} ${BuildConfig.VERSION_NAME}",
            style = TrailType.metadata.withTrailReadingWeight(),
            color = colors.supporting,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}
