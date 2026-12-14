package com.labteto.dshmobile.ui.screens.local

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.chat.PersonaGalleryEntry
import com.labteto.dshmobile.local.chat.PersonaProfile
import com.labteto.dshmobile.local.files.LocalWorkspaceSearchPage
import com.labteto.dshmobile.local.session.LocalSessionSectionSnapshot
import com.labteto.dshmobile.local.tools.LocalWorkspaceFile
import com.labteto.dshmobile.ui.theme.DshTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LibraryNavigationInteractionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun back() {
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    @Test fun diaryDistinguishesFailedGalleryFromEmptyAndReturnsOneLevelPerBack() {
        val drawer = mutableStateOf(false)
        val retry = CompletableDeferred<Unit>()
        var rootBack = 0
        var reads = 0
        val reader = PersonaGalleryReader {
            if (++reads == 1) error("library unavailable")
            retry.await()
            listOf(PersonaGalleryEntry("a", PersonaProfile(name = "甲")))
        }
        runBlocking { reader.reload() }
        compose.setContent {
            DshTheme {
                BackHandler { if (drawer.value) drawer.value = false else rootBack++ }
                LocalFeatureAnimatedHost(
                    stack = localFeaturePush(localFeatureHome(), LocalFeaturePage.DIARY),
                    coveredByDrawer = drawer.value,
                ) {
                    CharacterDiaryScreen(
                        gallery = reader.state.collectAsState().value,
                        onReload = reader::reload,
                        loadEntries = { emptyList() }, onCorrectEntry = { _, _, _, _ -> false },
                        onDeactivateEntry = { _, _, _ -> false }, onOpenSourceSession = { _, _ -> false },
                        onDismiss = { error("Host owns root Back") },
                    )
                }
            }
        }
        val activity = compose.activity
        compose.onNodeWithText(activity.getString(R.string.chat_diary_no_character_title)).assertDoesNotExist()
        compose.onNodeWithText(activity.getString(R.string.persona_gallery_retry_read)).performClick()
        compose.onNodeWithText(activity.getString(R.string.persona_gallery_reading)).assertExists()
        compose.runOnIdle { retry.complete(Unit) }
        compose.onNodeWithTag("diary_browse_toggle").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("甲")
        compose.runOnIdle { drawer.value = true }
        back()
        compose.onNode(hasSetTextAction()).assertExists()
        back()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(0, rootBack)
            assertEquals(2, reads)
        }
        back()
        compose.runOnIdle { assertEquals(1, rootBack) }
    }

    @Test fun sidebarSearchWaitsForOpenAndRetriesTheFailedPageWithoutDroppingEarlierFiles() {
        val opened = mutableStateOf(false)
        val offsets = mutableListOf<Int>()
        compose.setContent {
            DshTheme {
                LocalSessionDrawer(
                    currentSessionId = "", sessions = emptyList(),
                    gallery = PersonaGalleryUiState(status = GalleryReadStatus.READY),
                    onReloadGallery = { Result.success(Unit) }, drawerOpen = opened.value,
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
                    onSearchTask = {}, onSearchFile = {}, onOpenPersonaGallery = {},
                    onOpenPersonaSearchResult = {}, onOpenDiary = {}, onTasks = {}, onTools = {},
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
