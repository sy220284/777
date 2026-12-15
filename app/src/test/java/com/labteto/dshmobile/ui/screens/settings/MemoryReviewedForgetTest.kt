package com.labteto.dshmobile.ui.screens.settings

import com.labteto.dshmobile.local.memory.MemoryKind
import com.labteto.dshmobile.local.memory.MemoryManagementPage
import com.labteto.dshmobile.local.memory.MemoryRecord
import com.labteto.dshmobile.local.memory.MemoryScope
import com.labteto.dshmobile.local.presentation.LocalSettingsMemoryContext
import com.labteto.dshmobile.local.session.LocalConversationMode
import com.labteto.dshmobile.uicontract.MemoryUiCommand
import com.labteto.dshmobile.uicontract.MemoryUiReceipt
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryReviewedForgetTest {
    @Test fun changedRevisionCannotBeDeactivatedByAnOpenReview() = runBlocking {
        val old = MemoryRecord("item-01", MemoryScope.GLOBAL, MemoryKind.RULE, "候选规则",
            createdAt = 1L, updatedAt = 1L)
        val updated = old.copy(content = "后来保存的规则", updatedAt = 2L)
        val stored = AtomicReference(old)
        val submitted = CopyOnWriteArrayList<MemoryUiCommand>()
        val controller = MemorySettingsController(
            scope = this,
            context = { LocalSettingsMemoryContext(LocalConversationMode.INDEPENDENT, null, "line") },
            read = { MemoryManagementPage(records = listOf(stored.get()), totalMatching = 1) },
            submit = { submitted += it; MemoryUiReceipt.Forgotten },
        )
        controller.refresh()
        withTimeout(3000) { controller.state.first { it.hasResult && it.records == listOf(old) } }
        stored.set(updated)
        controller.refresh()
        withTimeout(3000) { controller.state.first { it.hasResult && it.records == listOf(updated) } }
        val refused = CompletableDeferred<String?>()
        controller.forgetReviewed(old) { refused.complete(it) }
        assertNotNull(withTimeout(3000) { refused.await() })
        assertTrue(submitted.isEmpty())
        val accepted = CompletableDeferred<String?>()
        controller.forgetReviewed(updated) { accepted.complete(it) }
        assertNull(withTimeout(3000) { accepted.await() })
        assertEquals(listOf(MemoryUiCommand.Forget(updated)), submitted.toList())
    }
}
