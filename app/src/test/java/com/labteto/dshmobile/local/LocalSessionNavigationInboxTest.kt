package com.labteto.dshmobile.local

import com.labteto.dshmobile.local.chat.LocalChatMode
import com.labteto.dshmobile.local.chat.LocalChatSessionModeCommand
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class LocalSessionNavigationInboxTest {
    @Test fun replacedAndDiscardedRequestsAlwaysReleaseOnlyTheirOwnPreview() {
        val inbox = LocalSessionNavigationInbox()
        val first = LocalSessionNavigationRequest.Session("B", CompletableDeferred())
        val newer = LocalSessionNavigationRequest.Session("B", CompletableDeferred())
        inbox.offer(first)
        inbox.offer(newer)
        assertTrue(requireNotNull(first.settled).isCompleted)
        assertFalse(requireNotNull(newer.settled).isCompleted)
        val rejected = LocalSessionNavigationRequest.Session("C", CompletableDeferred())
        inbox.offerIfEmpty(rejected)
        assertTrue(requireNotNull(rejected.settled).isCompleted)
        assertFalse(requireNotNull(newer.settled).isCompleted)
        inbox.clear()
        assertTrue(requireNotNull(newer.settled).isCompleted)
    }

    @Test
    fun lastTapWinsAcrossModeTabsAndHistory() {
        val inbox = LocalSessionNavigationInbox()
        inbox.offer(LocalSessionNavigationRequest.Mode(LocalUsageMode.CHAT))
        inbox.offer(LocalSessionNavigationRequest.Session("work-old"))
        inbox.offer(LocalSessionNavigationRequest.Mode(LocalUsageMode.WORK))
        inbox.offer(LocalSessionNavigationRequest.ChatDomain(LocalChatSessionModeCommand(LocalChatMode.GROUP)))
        inbox.offer(LocalSessionNavigationRequest.Session("chat-new"))
        assertEquals(LocalSessionNavigationRequest.Session("chat-new"), inbox.take())
        assertNull(inbox.take())
    }

    @Test
    fun tappingTheCurrentModeCancelsAnOlderQueuedMode() {
        val inbox = LocalSessionNavigationInbox()
        inbox.offer(LocalSessionNavigationRequest.Mode(LocalUsageMode.CHAT))
        inbox.offer(LocalSessionNavigationRequest.Mode(LocalUsageMode.WORK))
        assertEquals(true, inbox.hasPending())
        assertEquals(LocalSessionNavigationRequest.Mode(LocalUsageMode.WORK), inbox.take())
        assertEquals(false, inbox.hasPending())
    }

    @Test
    fun failedStaleRetryCannotOverwriteNewerTapAndDeleteClearsQueue() {
        val inbox = LocalSessionNavigationInbox()
        val old = LocalSessionNavigationRequest.Session("old")
        inbox.offer(LocalSessionNavigationRequest.Mode(LocalUsageMode.WORK))
        inbox.offerIfEmpty(old)
        assertEquals(LocalSessionNavigationRequest.Mode(LocalUsageMode.WORK), inbox.take())
        inbox.offer(old)
        inbox.clear()
        assertEquals(false, inbox.hasPending())
        assertNull(inbox.take())
    }
}
