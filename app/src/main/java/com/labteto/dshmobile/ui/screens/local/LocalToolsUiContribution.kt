package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.feature.LocalFeatureModuleId
import com.labteto.dshmobile.ui.screens.settings.SettingsDestination
import com.labteto.dshmobile.ui.screens.tools.ToolsScreen
import com.labteto.dshmobile.ui.screens.tools.CapabilityDestination

internal fun localToolsFeatureUiContribution(
    destination: CapabilityDestination,
    onUseCapability: (String) -> Unit,
    onSettingsDestinationChange: (SettingsDestination) -> Unit,
    onPushFeature: (LocalFeaturePage) -> Unit,
    onPopFeature: () -> Unit,
    onOpenFromDrawer: (LocalFeaturePage) -> Unit,
    onCloseDrawer: () -> Unit,
): LocalFeatureUiContribution = LocalFeatureUiContribution(
    moduleId = LocalFeatureModuleId.TOOLS,
    drawerActions = mapOf(
        LocalFeatureDrawerEntry.TOOLS to {
            onOpenFromDrawer(LocalFeaturePage.TOOLS)
            onCloseDrawer()
        },
    ),
    backAction = { _, edge -> localFeatureProductBackAction(edge) },
    restorePage = ::localFeatureRestoreOwnedPage,
) { page ->
    check(page == LocalFeaturePage.TOOLS) { "Tools received non-TOOLS route: $page" }
    ToolsScreen(
        onClose = onPopFeature,
        destination = destination,
        onUseCapability = onUseCapability,
        // The ability center owns Back from every tab and returns to the caller.
        handleRootSystemBack = false,
        onOpenSettings = { destination ->
            onSettingsDestinationChange(destination)
            onPushFeature(LocalFeaturePage.SETTINGS)
        },
    )
}
