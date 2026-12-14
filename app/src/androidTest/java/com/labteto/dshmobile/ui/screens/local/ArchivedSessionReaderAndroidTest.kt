package com.labteto.dshmobile.ui.screens.local

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performTextInput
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

    @Test fun archiveReadFailureIsNotEmptyAndRecoveryStaysReadOnly() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val reads = mutableListOf<String>()
        var created = 0
        compose.setContent {
            DshTheme {
                ArchivedSessionSheet(
                    sessionId = "old",
                    title = "Saved",
                    read = { id, _, query ->
                        reads.add("$id:$query")
                        if (query.isEmpty()) error("archive unavailable")
                        ArchivedPage(listOf(LocalHarnessMessage("m1", "user", "Original", createdAt = 1L)), null)
                    },
                    onDismiss = {},
                    onNewSession = { created++ },
                )
            }
        }
        compose.onNodeWithText(ctx.getString(R.string.local_archived_session_failure)).assertExists()
        compose.onNodeWithText(ctx.getString(R.string.local_archived_session_empty)).assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("Orig")
        compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithText(ctx.getString(R.string.local_archived_session_failure)).assertDoesNotExist()
        compose.onNodeWithText("Original").assertExists()
        compose.runOnIdle {
            assertEquals(listOf("old:", "old:Orig"), reads)
            assertEquals(0, created)
        }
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
