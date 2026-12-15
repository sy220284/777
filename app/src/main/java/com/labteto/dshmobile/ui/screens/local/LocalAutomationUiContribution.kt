package com.labteto.dshmobile.ui.screens.local

import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.labteto.dshmobile.automation.AutomationMode
import com.labteto.dshmobile.local.session.LocalSessionSummary
import com.labteto.dshmobile.ui.screens.tasks.TaskBoardSources
import com.labteto.dshmobile.ui.screens.tasks.TaskBoardSection
import com.labteto.dshmobile.ui.screens.tasks.TaskListReturn
import com.labteto.dshmobile.local.feature.LocalFeatureModuleId
import com.labteto.dshmobile.ui.screens.tasks.TasksScreen

internal fun localAutomationFeatureUiContribution(
    taskMode: AutomationMode?,
    initialSection: TaskBoardSection?,
    listReturn: TaskListReturn?,
    onListReturnConsumed: (TaskListReturn) -> Unit,
    searchedTaskId: String?,
    initialReviewReference: String?,
    entryRequest: Int,
    sessions: List<LocalSessionSummary>,
    titleOverrides: Map<String, String>,
    projectActions: LocalWorkProjectsUiActions,
    onOpenEvidence: (() -> Unit)?,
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
    val projects by projectActions.snapshots.collectAsStateWithLifecycle()
    val sources = remember(sessions, titleOverrides, projects) {
        TaskBoardSources(
            sessions.associate { it.id to it.title } + titleOverrides,
            projects.projects.associate { it.id to it.name },
            projects.sessionProjects,
        )
    }
    // A new drawer entry or notification must not inherit another task editor.
    key(entryRequest) {
        TasksScreen(
            sources = sources,
            onOpenEvidence = onOpenEvidence,
            onClose = {
                onTaskModeChange(null)
                onPopFeature()
            },
            onOpenSession = { sessionId, source ->
                // Keep the task page until the new conversation is actually visible.
                actions.switchSession(sessionId, source)
            },
            initialMode = taskMode,
            initialSection = initialSection,
            listReturn = listReturn,
            onListReturnConsumed = onListReturnConsumed,
            initialSelectedTaskId = searchedTaskId,
            initialReviewReference = initialReviewReference,
            entryRequest = entryRequest,
            onCreateViaChat = onCreateViaChat,
            // Only task children consume system Back. The root delegates predictive Back to the shell.
            handleRootSystemBack = false,
        )
    }
}
