package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.ui.audit.captureUiAudit
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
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

    private fun show(text: String) = compose.onNodeWithTag("trail_archive_reader").run {
        performScrollToNode(hasText(text))
        compose.onNodeWithText(text).assertIsDisplayed()
    }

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
        show(ctx.getString(R.string.local_archived_session_failure))
        compose.onNodeWithText(ctx.getString(R.string.local_archived_session_empty)).assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("Orig")
        compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithText(ctx.getString(R.string.local_archived_session_failure)).assertDoesNotExist()
        show("Original")
        compose.runOnIdle {
            assertEquals(listOf("old:", "old:Orig"), reads)
            assertEquals(0, created)
        }
    }

    @Test fun retryReadsTheSameArchiveWithoutCreatingAConversation() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val calls = mutableListOf<String>()
        var created = 0
        compose.setContent {
            DshTheme {
                ArchivedSessionSheet(
                    sessionId = "legacy", title = "Saved",
                    read = { id, cursor, query ->
                        calls += "$id:$cursor:$query"
                        if (calls.size == 1) error("Temporary archive read failure")
                        ArchivedPage(listOf(LocalHarnessMessage("restored", "assistant", "恢复读取", createdAt = 1L)), null)
                    },
                    onDismiss = {}, onNewSession = { created++ },
                )
            }
        }
        show(ctx.getString(R.string.local_archived_session_failure))
        compose.onNodeWithTag("trail_archive_retry").performScrollTo()
        captureUiAudit(compose, "trail-archive-retry", visibleTarget = compose.onNodeWithTag("trail_archive_retry"))
        compose.onNodeWithTag("trail_archive_retry").performScrollTo().performClick()
        show("恢复读取")
        compose.runOnIdle {
            assertEquals(listOf("legacy:null:", "legacy:null:"), calls)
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
        show("Recent")
        show(ctx.getString(R.string.local_archived_session_earlier)).performClick()
        show("Older")
        compose.onNodeWithText("Recent").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf("legacy", "legacy"), opened)
            assertEquals(0, created)
        }
        show(ctx.getString(R.string.local_archived_session_back)).performClick()
        show("Recent")
        compose.runOnIdle {
            assertEquals(listOf("legacy", "legacy", "legacy"), opened)
            assertEquals(0, created)
        }
        show(ctx.getString(R.string.local_archived_session_new)).performClick()
        compose.runOnIdle { assertEquals(1, created) }
    }
}
