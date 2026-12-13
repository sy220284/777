package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.local.chat.PersonaGalleryEntry
import com.labteto.dshmobile.local.chat.PersonaGalleryStory
import com.labteto.dshmobile.local.chat.PersonaProfile
import com.labteto.dshmobile.ui.theme.DshTheme
import com.labteto.dshmobile.ui.theme.ThemePreference
import com.labteto.dshmobile.uicontract.UiMessageContentBlock
import com.labteto.dshmobile.uicontract.UiMessageRole
import com.labteto.dshmobile.uicontract.UiMessageSnapshot
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class GalleryArchiveInteractionTest {
    @get:Rule val compose = createComposeRule()
    private var sourceOpens = 0
    private var olderLoads = 0

    private fun showStory(withSource: Boolean, loading: Boolean) {
        val story = PersonaGalleryStory(id = "story", title = "雨后")
        val entry = PersonaGalleryEntry("card", PersonaProfile(id = "author", name = "秋白"))
        val message = UiMessageSnapshot(
            id = "m1", role = UiMessageRole.ASSISTANT, text = "这是留在旧记录里的一句话。", createdAt = 1,
            blocks = listOf(UiMessageContentBlock.Text("这是留在旧记录里的一句话。")),
        )
        compose.setContent {
            DshTheme(preference = ThemePreference.MATTE_BLACK) {
                var expanded by remember { mutableStateOf(true) }
                Column(Modifier.width(320.dp).verticalScroll(rememberScrollState())) {
                    GalleryArchiveSection(
                        entry = entry, story = story,
                        showHistory = expanded, onToggleHistory = { expanded = !expanded },
                        history = listOf(message), workspacePath = "", historyLoading = loading,
                        historyLoaded = true, hasOlderHistory = true, onMoreHistory = { olderLoads++ },
                        busy = false, onOpenArchive = if (withSource) ({ sourceOpens++ }) else null,
                    )
                }
            }
        }
    }

    @Test fun archiveIsReadOnlyAndOnlyExplicitActionsOpenTheSourceOrLoadMore() {
        showStory(withSource = true, loading = false)
        compose.onAllNodesWithText("这是留在旧记录里的一句话。").assertCountEquals(1)
        compose.onNodeWithText("秋白").assertExists()
        compose.onNodeWithText("删除这条归档对白？").assertDoesNotExist()
        compose.onNodeWithText("收起故事历史").performClick()
        compose.onNodeWithText("查看来源记录").assertDoesNotExist()
        compose.onNodeWithText("查看故事历史").performClick()
        compose.runOnIdle { assertEquals(0, sourceOpens) }
        compose.onNodeWithText("查看来源记录").performScrollTo().performClick()
        compose.onNodeWithText("再看较早的对白").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(1, sourceOpens)
            assertEquals(1, olderLoads)
        }
    }

    @Test fun missingSourceHasNoLinkAndPendingPageCannotBeRequestedTwice() {
        showStory(withSource = false, loading = true)
        compose.onNodeWithText("查看来源记录").assertDoesNotExist()
        compose.onNodeWithText("再看较早的对白").assertIsNotEnabled()
        compose.onNodeWithText("这是留在旧记录里的一句话。").assertExists()
    }
}
