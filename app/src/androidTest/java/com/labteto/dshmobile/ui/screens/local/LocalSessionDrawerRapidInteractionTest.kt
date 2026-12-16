package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.junit4.createComposeRule
import com.labteto.dshmobile.local.session.LocalPendingDraft
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.theme.DshTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LocalSessionDrawerRapidInteractionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun separateDraftRowsOpenTheirOwnIdAndDiscardDoesNotAlsoOpen() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val drafts = listOf(
            LocalPendingDraft("first", "未发送的文字", false, "r1"),
            LocalPendingDraft("files", "", true, "r2"),
        )
        val actions = mutableListOf<String>()
        compose.setContent {
            DshTheme {
                Column {
                    drafts.forEachIndexed { index, draft ->
                        LocalPendingDraftRow(draft, index + 1,
                            onOpen = { actions += "open:" + draft.sessionId },
                            onDiscard = { actions += "discard:" + draft.sessionId })
                    }
                }
            }
        }
        val fileTitle = context.getString(R.string.local_draft_attachments, 2)
        compose.onNodeWithText(drafts.first().preview).performClick()
        compose.onNodeWithText(fileTitle).performClick()
        compose.onNodeWithContentDescription(context.getString(R.string.local_draft_discard_label, fileTitle))
            .performClick()
        compose.runOnIdle { assertEquals(listOf("open:first", "open:files", "discard:files"), actions) }
    }

    @Test fun repeatedHomeWorkspaceAndTaskTapsRemainLiveTogether() {
        val selected = androidx.compose.runtime.mutableStateOf(TrailAnchor.CONVERSATION)
        var home = 0
        var workspace = 0
        var tasks = 0
        compose.setContent {
            DshTheme {
                TrailAnchors(
                    selected = selected.value, hasPendingReview = false, rail = false,
                    onSelect = {
                        selected.value = it
                        when (it) {
                            TrailAnchor.CONVERSATION -> home++
                            TrailAnchor.PROJECTS -> workspace++
                            TrailAnchor.TASKS -> tasks++
                        }
                    },
                )
            }
        }
        repeat(40) {
            compose.onNodeWithTag("trail-anchor-conversation").performClick().assertIsSelected()
            compose.onNodeWithTag("trail-anchor-projects").performClick().assertIsSelected()
            compose.onNodeWithTag("trail-anchor-tasks").performClick().assertIsSelected()
        }
        compose.runOnIdle {
            assertEquals(40, home)
            assertEquals(40, workspace)
            assertEquals(40, tasks)
        }
    }
}
