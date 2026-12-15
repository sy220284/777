package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.model.LocalMediaCreationJob
import com.labteto.dshmobile.local.model.LocalMediaCreationPhase
import com.labteto.dshmobile.local.model.LocalMediaPage
import com.labteto.dshmobile.local.model.LocalMediaResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaHistoryTest {
    private fun result(id: String, owner: String?) = LocalMediaResult(
        id, "m", "p", "TRANSCRIBE", 10L, textOutput = "synthetic", sessionId = owner, sourceMessageId = "reply",
    )
    private fun job(id: String) = LocalMediaCreationJob(
        id, "a", "TRANSCRIBE", "p", "m", null, 20L, LocalMediaCreationPhase.OUTCOME_UNKNOWN,
    )
    private val page = LocalMediaPage(
        listOf(result("one", "a"), result("other", "b"), result("old", null)),
        listOf(job("one"), job("checking")),
    )

    @Test fun currentShowsEachReceiptOnceWithoutPullingInAnotherConversationsText() {
        val current = page.history("a", false)
        assertEquals(listOf("checking", "one"), current.map { it.id })
        assertEquals("reply", current.last().source("a"))
        assertTrue(page.history("", false).isEmpty())
        assertTrue(page.copy(unavailable = true).history("a", true).isEmpty())
    }

    @Test fun explicitArchiveKeepsUnassignedResultsButCannotFollowTheirSource() {
        val all = page.history("a", true)
        assertEquals(4, all.size)
        assertNull(all.first { it.id == "old" }.source("a"))
        assertNull(all.first { it.id == "other" }.source("a"))
    }

    @Test fun editablePromptLeavesRoomForTheNextActionOnShortScreensAndLargeText() {
        assertEquals(2, mediaPromptMinLines(320, 1f))
        assertEquals(2, mediaPromptMinLines(900, 2f))
        assertEquals(3, mediaPromptMinLines(650, 1f))
        assertEquals(5, mediaPromptMinLines(900, 1f))
    }
}
