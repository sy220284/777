package com.labteto.dshmobile.ui.screens.local

import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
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
import com.labteto.dshmobile.local.chat.PersonaPreset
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

    private val first = PersonaGalleryEntry("first", PersonaProfile(name = "初次添加", presetId = "panel-test"))
    private val installs = mutableListOf<String>()
    private fun label(id: Int) = compose.activity.getString(id)

    private fun openFirstPreset(refresh: CompletableDeferred<List<PersonaGalleryEntry>>) {
        var reads = 0
        val reader = PersonaGalleryReader {
            when (++reads) {
                1 -> emptyList()
                2 -> refresh.await()
                else -> listOf(first)
            }
        }
        // The overview persists ordering and pins. Never reconcile real preferences with this fixture.
        val isolated = object : ContextWrapper(compose.activity) {
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences("first-install-test-$name", mode)
        }
        compose.setContent {
            CompositionLocalProvider(LocalContext provides isolated) {
                DshTheme {
                    PersonaGalleryScreen(
                        gallery = reader.state.collectAsState().value,
                        presets = listOf(PersonaPreset(first.persona.presetId, "测试", "预置", first.persona)),
                        onReload = reader::reload,
                        onInstallPreset = { id ->
                            installs += id
                            reader.reload() // A committed write may have a failed read-back.
                            Result.success(Unit)
                        },
                        onHistory = { _, _, _ -> error("unexpected history") },
                        onEditStoryDetails = { _, _, _, _ -> error("unexpected edit") },
                        onRenameStory = { _, _, _ -> error("unexpected rename") },
                        onInspect = { _, _ -> error("unexpected inspect") },
                        onApplySuggestions = { _, _, _ -> error("unexpected edit") },
                        onDelete = { error("unexpected delete") }, onDeleteStory = { _, _ -> error("unexpected delete") },
                        onExport = { _, _ -> error("unexpected export") }, onImport = { _, _, _ -> error("unexpected import") },
                        onSetPortrait = { _, _ -> error("unexpected portrait") },
                        onRemovePortrait = { error("unexpected portrait") },
                        onOpenArchive = { false }, onCreate = {}, onDismiss = { error("left gallery") },
                    )
                }
            }
        }
        compose.onNodeWithText(label(R.string.persona_gallery_reading)).assertExists()
        compose.onNodeWithText(label(R.string.persona_gallery_empty_title)).assertDoesNotExist()
        runBlocking { reader.reload().getOrThrow() }
        compose.onNodeWithText(label(R.string.persona_gallery_empty_title)).assertExists()
        compose.onNodeWithText(label(R.string.persona_gallery_add)).performClick()
        compose.onNodeWithText(label(R.string.persona_gallery_preset_taken)).assertDoesNotExist()
        compose.onNodeWithText(label(R.string.persona_gallery_preset_add)).performClick()
        // Hold the read across a real composition; a quick disk read can otherwise skip LOADING.
        compose.onNodeWithText(label(R.string.persona_gallery_reading)).assertExists()
        compose.onNodeWithText(label(R.string.persona_gallery_add_hint)).assertExists()
        compose.onNodeWithText(label(R.string.persona_gallery_preset_add)).assertIsNotEnabled()
    }

    @Test fun firstPresetReadFailureKeepsPanelAndRetriesOnlyTheRead() {
        val refresh = CompletableDeferred<List<PersonaGalleryEntry>>()
        openFirstPreset(refresh)
        compose.runOnIdle { refresh.completeExceptionally(IllegalStateException("read failed")) }
        compose.onNodeWithText(label(R.string.persona_gallery_preset_taken)).assertDoesNotExist()
        compose.onNodeWithText(label(R.string.persona_gallery_preset_add)).assertIsNotEnabled()
        compose.onNodeWithText(label(R.string.persona_gallery_retry_read)).performClick()
        compose.onNodeWithText(label(R.string.persona_gallery_preset_taken)).assertExists()
        back()
        compose.onNodeWithText(first.persona.name).performClick()
        compose.onNodeWithText(label(R.string.persona_gallery_detail_title)).assertExists()
        compose.runOnIdle { assertEquals(listOf(first.persona.presetId), installs) }
    }

    @Test fun closingPresetPanelDuringRefreshCannotReopenIt() {
        val refresh = CompletableDeferred<List<PersonaGalleryEntry>>()
        openFirstPreset(refresh)
        back()
        compose.onNodeWithText(label(R.string.persona_gallery_add_hint)).assertDoesNotExist()
        compose.onNodeWithText(label(R.string.persona_gallery_empty_title)).assertDoesNotExist()
        compose.runOnIdle { refresh.complete(listOf(first)) }
        compose.onNodeWithText(label(R.string.persona_gallery_my_characters)).assertExists()
        compose.onNodeWithText(first.persona.name).assertExists()
        compose.onNodeWithText(label(R.string.persona_gallery_add_hint)).assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(first.persona.presetId), installs) }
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
