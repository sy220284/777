package com.labteto.dshmobile.ui.screens.local

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.files.LocalWorkspaceSearchPage
import com.labteto.dshmobile.local.session.LocalSessionSectionSnapshot
import com.labteto.dshmobile.local.tools.LocalWorkspaceFile
import com.labteto.dshmobile.ui.theme.DshTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LibraryNavigationInteractionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun back() {
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    @Test fun retiredLibraryRoutesRestoreOnlyLiveDestinationsAndReturnOneLevelPerBack() {
        val contributions = com.labteto.dshmobile.local.feature.LocalFeatureCatalog.modules.map {
            LocalFeatureUiContribution(it.id, restorePage = ::localFeatureRestoreOwnedPage) {}
        }
        val stack = mutableStateOf(localFeatureRestoreStack(
            listOf("HOME", "PERSONA_GALLERY", "WORKSPACE", "DIARY", "WORKSPACE", "TASKS"),
            contributions,
        ))
        compose.setContent {
            BackHandler(enabled = stack.value.size > 1) {
                stack.value = localFeatureBack(stack.value, null).stack
            }
            androidx.compose.material3.Text(localFeatureCurrent(stack.value).name)
        }
        compose.onNodeWithText("TASKS").assertExists()
        back()
        compose.onNodeWithText("WORKSPACE").assertExists()
        back()
        compose.onNodeWithText("HOME").assertExists()
        compose.runOnIdle { assertEquals(localFeatureHome(), stack.value) }
    }

    @Test fun sidebarSearchWaitsForOpenAndRetriesTheFailedPageWithoutDroppingEarlierFiles() {
        val opened = mutableStateOf(false)
        val offsets = mutableListOf<Int>()
        compose.setContent {
            DshTheme {
                LocalSessionDrawer(
                    currentSessionId = "", sessions = emptyList(),
                    drawerOpen = opened.value,
                    pinnedSessionIds = emptySet(), sessionTitleOverrides = emptyMap(),
                    sectionCatalog = LocalSessionSectionSnapshot(), onCreateSection = { false },
                    onRenameSection = { _, _ -> false }, onDeleteSection = { false },
                    onMoveSection = { _, _ -> false }, onAssignSessionSection = { _, _ -> false },
                    running = false, onNewSession = {}, onSwitchSession = {}, readDrafts = { emptyList() },
                    onOpenDraft = {}, onDiscardDraft = { false }, onDeleteSessions = { 0 },
                    onRenameSession = { _, _ -> false }, onTogglePinSession = {}, onWorkspaceFiles = {},
                    searchTasks = emptyList(), searchWorkspaceFiles = { _, offset ->
                        offsets += offset
                        if (offsets.size == 2) error("temporary")
                        LocalWorkspaceSearchPage(
                            listOf(LocalWorkspaceFile("notes/page-$offset.txt", 12L, 1L)),
                            if (offset == 0) 4 else null,
                        )
                    },
                    onSearchTask = {}, onSearchFile = {}, onHome = {},
                    onTasks = {}, onTools = {},
                    onSettings = {}, globalSearchOpenRequest = 1,
                )
            }
        }
        compose.onNode(hasSetTextAction()).assertIsNotFocused()
        compose.runOnIdle { opened.value = true }
        compose.onNode(hasSetTextAction()).assertIsFocused().performTextInput("page")
        compose.onNode(hasSetTextAction()).performImeAction()
        val activity = compose.activity
        val more = activity.getString(R.string.sidebar_file_search_more)
        compose.waitUntil(5_000) { compose.onAllNodesWithText(more).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(more).performClick()
        compose.onNodeWithText(activity.getString(R.string.sidebar_file_search_retry)).performClick()
        compose.runOnIdle { assertEquals(listOf(0, 4, 4), offsets) }
        compose.onNodeWithText("page-0.txt").assertExists()
        compose.onNodeWithText("page-4.txt").assertExists()
    }
}
