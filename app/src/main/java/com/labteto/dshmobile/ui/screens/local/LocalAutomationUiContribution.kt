package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.automation.AutomationMode
import com.labteto.dshmobile.local.feature.LocalFeatureModuleId
import com.labteto.dshmobile.ui.screens.tasks.TasksScreen

internal fun localAutomationFeatureUiContribution(
    taskMode: AutomationMode?,
    searchedTaskId: String?,
    initialReviewReference: String?,
    entryRequest: Int,
    onCreateViaChat: (String) -> Unit,
    actions: LocalAutomationFeatureUiActions,
    onTaskModeChange: (AutomationMode?) -> Unit,
    onPopFeature: () -> Unit,
    onOpenFromDrawer: (LocalFeaturePage) -> Unit,
    onCloseDrawer: () -> Unit,
): LocalFeatureUiContribution = LocalFeatureUiContribution(
    moduleId = LocalFeatureModuleId.AUTOMATION,
    drawerActions = mapOf(
        LocalFeatureDrawerEntry.TASKS to {
            onTaskModeChange(null)
            onOpenFromDrawer(LocalFeaturePage.TASKS)
            onCloseDrawer()
        },
    ),
    backAction = { _, edge -> localFeatureProductBackAction(edge) },
    restorePage = ::localFeatureRestoreOwnedPage,
) { page ->
    check(page == LocalFeaturePage.TASKS) { "Automation received non-TASKS route: $page" }
    TasksScreen(
        onClose = {
            onTaskModeChange(null)
            onPopFeature()
        },
        onOpenSession = { sessionId ->
            // Keep the task page until the new conversation is actually visible.
            actions.switchSession(sessionId)
        },
        initialMode = taskMode,
        initialSelectedTaskId = searchedTaskId,
        initialReviewReference = initialReviewReference,
        entryRequest = entryRequest,
        onCreateViaChat = onCreateViaChat,
        // Inside the editor Back closes the editor; at the task root it must
        // also return to the calling feature when a system Back press occurs.
        handleRootSystemBack = false,
    )
}
