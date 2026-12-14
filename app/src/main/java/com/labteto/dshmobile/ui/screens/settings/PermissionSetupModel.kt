package com.labteto.dshmobile.ui.screens.settings

/** Each item is an actual 777 capability; no fictitious install-time permission is advertised. */
internal enum class PermissionSetupFeature {
    SCREEN_CONTROL,
    NOTIFICATION_READ,
    TASK_ALERTS,
}

internal enum class NotificationGrantAction { REQUEST_RUNTIME, OPEN_APP_SETTINGS }

/** Only an unbound, authorized listener is eligible for the Android rebind request. */
internal enum class NotificationAccessRepair { OPEN_SYSTEM_SETTINGS, REQUEST_REBIND, READY }

internal fun notificationAccessRepair(granted: Boolean, connected: Boolean): NotificationAccessRepair = when {
    !granted -> NotificationAccessRepair.OPEN_SYSTEM_SETTINGS
    !connected -> NotificationAccessRepair.REQUEST_REBIND
    else -> NotificationAccessRepair.READY
}

/** After one attempt, system settings are a reliable route even when Android suppresses the dialog. */
internal fun notificationGrantAction(apiLevel: Int, attempted: Boolean): NotificationGrantAction =
    if (apiLevel >= 33 && !attempted) NotificationGrantAction.REQUEST_RUNTIME
    else NotificationGrantAction.OPEN_APP_SETTINGS

internal enum class PermissionSetupStatus {
    READY,
    AUTHORIZED_WAITING,
    CHANNEL_BLOCKED,
    VISITED_NOT_GRANTED,
    NOT_GRANTED,
}

internal fun permissionSetupStatus(
    feature: PermissionSetupFeature,
    state: DeviceCapabilitiesState,
    visited: Boolean = false,
): PermissionSetupStatus {
    if (feature == PermissionSetupFeature.TASK_ALERTS && state.postingNotifications == true &&
        state.taskAlertsEnabled != true) return PermissionSetupStatus.CHANNEL_BLOCKED
    val granted = when (feature) {
        PermissionSetupFeature.SCREEN_CONTROL -> state.accessibilityGranted
        PermissionSetupFeature.NOTIFICATION_READ -> state.notificationAccessGranted
        PermissionSetupFeature.TASK_ALERTS -> state.postingNotifications == true && state.taskAlertsEnabled == true
    }
    val connected = when (feature) {
        PermissionSetupFeature.SCREEN_CONTROL -> state.accessibility
        PermissionSetupFeature.NOTIFICATION_READ -> state.notifications
        PermissionSetupFeature.TASK_ALERTS -> state.postingNotifications == true && state.taskAlertsEnabled == true
    }
    return when {
        granted && connected -> PermissionSetupStatus.READY
        granted -> PermissionSetupStatus.AUTHORIZED_WAITING
        visited -> PermissionSetupStatus.VISITED_NOT_GRANTED
        else -> PermissionSetupStatus.NOT_GRANTED
    }
}

internal val DeviceCapabilitiesState.permissionsProbed: Boolean
    get() = !loading && error == null && postingNotifications != null && taskAlertsEnabled != null

/** Count the same grant, service and channel states as the setup journey. */
internal val DeviceCapabilitiesState.readyPermissionCount: Int?
    get() = if (!permissionsProbed) null else PermissionSetupFeature.entries.count {
        permissionSetupStatus(it, this) == PermissionSetupStatus.READY
    }

/** Skip only verifiably ready or explicitly skipped items. Merely visiting Settings is not success. */
internal fun nextPermissionSetupIndex(
    selected: List<PermissionSetupFeature>,
    fromIndex: Int,
    skipped: Set<PermissionSetupFeature>,
    statusOf: (PermissionSetupFeature) -> PermissionSetupStatus,
): Int? = selected.indices.firstOrNull { index ->
    index >= fromIndex && selected[index] !in skipped &&
        statusOf(selected[index]) != PermissionSetupStatus.READY
}
