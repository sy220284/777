package com.labteto.dshmobile.ui.screens.settings

import com.labteto.dshmobile.local.TokenUsageRecord
import com.labteto.dshmobile.uicontract.UiUsageHistoryPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageLogViewportTest {
    @Test fun retryKeepsTheOlderCursorAndTheLastReadablePage() = runTest {
        val latest = TokenUsageRecord("latest", 2, "model-A")
        val older = TokenUsageRecord("older", 1, "model-A")
        val viewport = UsageLogViewport()
        val requests = mutableListOf<Pair<String?, String?>>()
        var fail = true
        suspend fun read(model: String?, cursor: String?): UiUsageHistoryPage {
            requests += model to cursor
            return when {
                cursor == null -> UiUsageHistoryPage(listOf(latest), "before-latest", 2)
                fail -> throw IllegalStateException("Read failed")
                else -> UiUsageHistoryPage(listOf(older), null, 2)
            }
        }
        viewport.readCurrentPage("model-A", ::read)
        viewport.requestMore()
        viewport.requestMore()
        viewport.readCurrentPage("model-A", ::read)
        assertTrue(viewport.error)
        assertEquals(listOf(latest), viewport.records)
        assertEquals("before-latest", viewport.cursor)
        fail = false
        viewport.requestMore()
        viewport.readCurrentPage("model-A", ::read)
        viewport.readCurrentPage("model-A", ::read)
        assertFalse(viewport.error)
        assertEquals(listOf(latest, older), viewport.records)
        assertEquals(listOf("model-A" to null, "model-A" to "before-latest", "model-A" to "before-latest"), requests)
    }

    @Test fun cancellationIsNotShownAsFailureAndCanResumeTheSameRead() = runTest {
        val viewport = UsageLogViewport()
        try {
            viewport.readCurrentPage("model-A") { _, _ -> throw CancellationException("Page closed") }
        } catch (_: CancellationException) { }
        assertFalse(viewport.error)
        viewport.readCurrentPage("model-A") { model, cursor ->
            assertEquals("model-A", model)
            assertEquals(null, cursor)
            UiUsageHistoryPage(listOf(TokenUsageRecord("present", 4, "model-A")), null, 1)
        }
        assertEquals(listOf("present"), viewport.records.map { it.requestId })
    }
}
