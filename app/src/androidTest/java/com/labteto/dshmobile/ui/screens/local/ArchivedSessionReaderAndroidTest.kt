package com.labteto.dshmobile.ui.screens.local

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.session.ArchivedPage
import com.labteto.dshmobile.local.session.ArchivedPageCursor
import com.labteto.dshmobile.local.session.LocalHarnessMessage
import com.labteto.dshmobile.ui.theme.DshTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ArchivedSessionReaderAndroidTest {
    @get:Rule val compose = createComposeRule()

    @Test fun diarySourceNeverSubstitutesTheLatestTextOrOffersAnActionOnTheOldRecord() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        var browsed = false
        compose.setContent {
            DshTheme {
                ArchivedSessionSheet(
                    sessionId = "old", title = "历史",
                    sourceMessageId = "source",
                    read = { _, _, _ ->
                        ArchivedPage(listOf(LocalHarnessMessage("different", "user", "不是来源", createdAt = 1L)), null)
                    },
                    onBrowseArchive = { browsed = true },
                    onDismiss = {},
                    onNewSession = { error("source view must stay inert") },
                )
            }
        }
        compose.onNodeWithText(ctx.getString(R.string.chat_diary_source_unavailable)).assertExists()
        compose.onNodeWithText("不是来源").assertDoesNotExist()
        compose.onNodeWithText(ctx.getString(R.string.local_archived_session_new)).assertDoesNotExist()
        compose.onNodeWithText(ctx.getString(R.string.local_archived_browse_all)).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(true, browsed) }
    }

    @Test fun pagingHistoryDoesNotStartOrActivateASession() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val opened = mutableListOf<String>()
        var created = 0
        compose.setContent {
            DshTheme {
                ArchivedSessionSheet(
                    sessionId = "legacy",
                    title = "Saved",
                    read = { id, cursor, query ->
                        opened.add(id)
                        val line = if (cursor == null) "Recent" else "Older"
                        ArchivedPage(
                            listOf(LocalHarnessMessage(line, "assistant", line, createdAt = 0L)),
                            if (cursor == null) ArchivedPageCursor(id, query, "epoch", 1L) else null,
                        )
                    },
                    onDismiss = {},
                    onNewSession = { created++ },
                )
            }
        }
        compose.onNodeWithText("Recent").assertExists()
        compose.onNodeWithText(ctx.getString(R.string.local_archived_session_earlier)).performScrollTo().performClick()
        compose.onNodeWithText("Older").assertExists()
        compose.onNodeWithText("Recent").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf("legacy", "legacy"), opened)
            assertEquals(0, created)
        }
        compose.onNodeWithText(ctx.getString(R.string.local_archived_session_new)).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, created) }
    }
}
