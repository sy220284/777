package com.labteto.dshmobile.ui.screens.settings

import com.shenyan.designsystem.foundation.SyMetric
import com.shenyan.designsystem.components.TrailRule
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight


import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.labteto.dshmobile.core.wire.dto.LlmConfigurableProvider
import com.labteto.dshmobile.core.wire.dto.SettingsNamespaceView
import com.labteto.dshmobile.local.memory.MemoryKind
import com.labteto.dshmobile.local.memory.MemoryRecord
import com.labteto.dshmobile.local.memory.MemoryScope
import com.labteto.dshmobile.local.model.DeepSeekBillingSchedule
import com.labteto.dshmobile.local.model.DeepSeekPricePeriod
import com.labteto.dshmobile.local.model.DeepSeekPricingState
import com.labteto.dshmobile.local.model.LocalModelAuthKind
import com.labteto.dshmobile.local.model.LocalModelCapability
import com.labteto.dshmobile.local.model.LocalModelPresets
import com.labteto.dshmobile.local.model.LocalModelProtocol
import com.labteto.dshmobile.local.presentation.LocalHarnessSettingsState
import com.labteto.dshmobile.ui.components.DisclosureRow
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonSize
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.shenyan.SyStatus
import com.labteto.dshmobile.ui.shenyan.SyStatusPill
import com.labteto.dshmobile.ui.components.StateDot
import com.labteto.dshmobile.ui.components.StateDotState
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.theme.SyShapes
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.WallpaperSurfaceLevel
import com.labteto.dshmobile.ui.theme.wallpaperSurface
import com.labteto.dshmobile.ui.theme.withReadingWeight
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

@Composable
internal fun DeviceCapabilitiesCard(
    state: DeviceCapabilitiesState,
    viewModel: SettingsViewModel,
    onRequestPostingPermission: () -> Unit,
    onOpenPermissionGuide: () -> Unit,
) {
    val enabledCount = state.readyPermissionCount
    val overallState = when {
        state.error != null -> SyStatus.Failed
        enabledCount == null -> SyStatus.Running
        enabledCount == PermissionSetupFeature.entries.size -> SyStatus.Done
        else -> SyStatus.Neutral
    }
    val overallLabel = when {
        state.error != null -> stringResource(R.string.advanced_device_status_error)
        enabledCount == null -> stringResource(R.string.advanced_device_status_checking)
        overallState == SyStatus.Done -> stringResource(R.string.advanced_device_status_ready)
        else -> stringResource(R.string.permission_setup_enabled_count, enabledCount)
    }

    SettingsCard(stringResource(R.string.advanced_device_capabilities)) {
        SyStatusPill(state = overallState, label = overallLabel)
        SyButton(
            text = stringResource(R.string.permission_setup_entry),
            onClick = onOpenPermissionGuide,
            variant = SyButtonVariant.Outline,
            modifier = Modifier.fillMaxWidth(),
        )
        if (state.permissionsProbed) {
        TrailRule()
        CapabilityRow(
            label = stringResource(R.string.advanced_accessibility),
            enabled = permissionSetupStatus(PermissionSetupFeature.SCREEN_CONTROL, state) == PermissionSetupStatus.READY,
            hint = if (state.accessibilityGranted && !state.accessibility)
                stringResource(R.string.permission_setup_reconnect_hint)
            else stringResource(R.string.advanced_accessibility_hint),
            actionLabel = stringResource(R.string.advanced_enable_accessibility),
            onAction = viewModel::openAccessibilitySettings,
        )
        TrailRule()
        CapabilityRow(
            label = stringResource(R.string.advanced_notification_access),
            enabled = permissionSetupStatus(PermissionSetupFeature.NOTIFICATION_READ, state) == PermissionSetupStatus.READY,
            hint = if (state.notificationAccessGranted && !state.notifications)
                stringResource(R.string.permission_setup_reconnect_hint)
            else stringResource(R.string.advanced_notification_access_hint),
            actionLabel = stringResource(if (state.notificationAccessGranted)
                R.string.permission_setup_rebind_notification else R.string.advanced_enable_notifications),
            onAction = viewModel::repairNotificationAccess,
        )
        TrailRule()
        TaskNotificationPermissionRow(state, onRequestPostingPermission, viewModel::openTaskNotificationSettings)
        TrailRule()
        CapabilityRow(
            label = stringResource(R.string.advanced_virtual_display),
            enabled = state.virtualDisplay,
            hint = stringResource(R.string.advanced_virtual_display_hint),
            successLabel = stringResource(R.string.settings_device_supported_not_granted),
        )
        } // A missing probe is not a user denial.
        SyButton(
            text = stringResource(R.string.common_refresh),
            onClick = viewModel::refreshDeviceCapabilities,
            size = SyButtonSize.Small,
            variant = SyButtonVariant.Ghost,
            modifier = Modifier.fillMaxWidth(),
        )
        state.error?.let { Text(it, style = SyType.caption11.withReadingWeight(), color = com.shenyan.designsystem.foundation.LocalSyColors.current.dangerInk) }
    }
}

/** Screen 28: posting permission is not the notification-listener permission. */
@Composable
internal fun NotificationPostingPermissionCard(
    state: DeviceCapabilitiesState,
    viewModel: SettingsViewModel,
    onRequestPostingPermission: () -> Unit,
) {
    SettingsCard(stringResource(R.string.settings_notifications_system_group)) {
        TaskNotificationPermissionRow(state, onRequestPostingPermission, viewModel::openTaskNotificationSettings)
        if (state.permissionsProbed && state.postingNotifications == false) {
            SyButton(
                text = stringResource(R.string.settings_notifications_open_system),
                onClick = viewModel::openAppNotificationSettings,
                variant = SyButtonVariant.Ghost,
                size = SyButtonSize.Small,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Text(
            stringResource(R.string.settings_notifications_only_events),
            style = SyType.caption11.withReadingWeight(),
            color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
        )
    }
}

/** Android's application grant and the local-jobs channel require different remedies. */
@Composable
internal fun TaskNotificationPermissionRow(
    state: DeviceCapabilitiesState,
    onRequestPostingPermission: () -> Unit,
    onOpenTaskNotificationSettings: () -> Unit,
) {
    if (!state.permissionsProbed) {
        Text(
            stringResource(if (state.error == null) R.string.advanced_device_status_checking
                else R.string.advanced_device_status_error),
            style = SyType.caption11.withReadingWeight(),
            color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
        )
        return
    }
    val status = permissionSetupStatus(PermissionSetupFeature.TASK_ALERTS, state)
    val channelBlocked = status == PermissionSetupStatus.CHANNEL_BLOCKED
    CapabilityRow(
        label = stringResource(R.string.settings_notifications_posting_permission),
        enabled = status == PermissionSetupStatus.READY,
        hint = stringResource(if (channelBlocked) R.string.permission_setup_task_channel_blocked
            else R.string.settings_notifications_posting_hint),
        actionLabel = stringResource(if (channelBlocked) R.string.settings_notifications_open_system
            else R.string.settings_notifications_request),
        onAction = if (channelBlocked) onOpenTaskNotificationSettings else onRequestPostingPermission,
    )
}

@Composable
private fun CapabilityRow(
    label: String,
    enabled: Boolean,
    hint: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    successLabel: String? = null,
) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .settingsSearchAnchor(label)
            .padding(vertical = SyMetric.gapSm),
        verticalArrangement = Arrangement.spacedBy(SyMetric.gapSm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SyMetric.gapSm)) {
            StateDot(if (enabled) StateDotState.Done else StateDotState.Idle)
            Text(label, modifier = Modifier.weight(1f),
                style = TrailType.rowTitle.withTrailReadingWeight(), color = colors.text)
        }
        Text(hint, modifier = Modifier.fillMaxWidth(),
            style = TrailType.support.withTrailReadingWeight(), color = colors.textSecondary)
        if (enabled) {
            Text(
                successLabel ?: stringResource(R.string.advanced_available),
                style = SyType.caption11.withReadingWeight(),
                color = colors.successInk,
            )
        } else if (actionLabel != null && onAction != null) {
            SyButton(
                text = actionLabel,
                onClick = onAction,
                size = SyButtonSize.Small,
                variant = SyButtonVariant.Outline,
            )
        } else {
            Text(
                stringResource(R.string.advanced_not_authorized),
                style = SyType.caption11.withReadingWeight(),
                color = colors.textTertiary,
            )
        }
    }
}
