package com.labteto.dshmobile.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.session.LocalSessionSectionSnapshot
import com.labteto.dshmobile.local.session.LocalSessionSummary
import com.labteto.dshmobile.ui.screens.local.LocalSessionDrawer
import com.labteto.dshmobile.ui.theme.DshTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SidebarSystemBackRegressionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun sidebarSearchAndSelectionConsumeOneBackEach() {
        val title = "回退测试"
        var hostReturns = 0
        compose.setContent {
            DshTheme {
                BackHandler { hostReturns++ }
                LocalSessionDrawer(
                    currentSessionId = "one", sessions = listOf(LocalSessionSummary("one", title, 1L)),
                    drawerOpen = true, pinnedSessionIds = emptySet(), sessionTitleOverrides = emptyMap(),
                    sectionCatalog = LocalSessionSectionSnapshot(), onCreateSection = { false },
                    onRenameSection = { _, _ -> false }, onDeleteSection = { false },
                    onMoveSection = { _, _ -> false }, onAssignSessionSection = { _, _ -> false },
                    running = false, onNewSession = {}, onSwitchSession = {}, readDrafts = { emptyList() },
                    onOpenDraft = {}, onDiscardDraft = { false }, onDeleteSessions = { 0 },
                    onRenameSession = { _, _ -> false }, onTogglePinSession = {}, onWorkspaceFiles = {},
                    searchTasks = emptyList(), searchWorkspaceFiles = { _, _ ->
                        com.labteto.dshmobile.local.files.LocalWorkspaceSearchPage(emptyList(), null)
                    },
                    onSearchTask = {}, onSearchFile = {}, onHome = {}, onTasks = {}, onTools = {},
                    onSettings = {}, globalSearchOpenRequest = 1,
                )
            }
        }
        fun back() {
            compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.waitForIdle()
        }
        val context = compose.activity
        val selected = context.getString(R.string.local_selected_count, 1)
        compose.onNode(hasSetTextAction()).performTextInput("回退")
        compose.onNodeWithText(title).performTouchInput { longClick() }
        compose.onNodeWithText(context.getString(R.string.local_drawer_multi_select)).performClick()
        compose.onNodeWithText(selected).assertExists()
        back()
        compose.onNodeWithText(selected).assertDoesNotExist()
        compose.onNode(hasSetTextAction()).assertExists()
        back()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, hostReturns) }
        back()
        compose.runOnIdle { assertEquals(1, hostReturns) }
    }
}
