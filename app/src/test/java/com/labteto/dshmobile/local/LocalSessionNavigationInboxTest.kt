package com.labteto.dshmobile.local

import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class LocalSessionNavigationInboxTest {
    @Test fun replacedAndDiscardedRequestsAlwaysReleaseOnlyTheirOwnPreview() {
        val inbox = LocalSessionNavigationInbox(Any())
        val first = LocalSessionNavigationRequest("B", CompletableDeferred())
        val newer = LocalSessionNavigationRequest("B", CompletableDeferred())
        inbox.offer(first)
        inbox.offer(newer)
        assertTrue(requireNotNull(first.settled).isCompleted)
        assertFalse(requireNotNull(newer.settled).isCompleted)
        val rejected = LocalSessionNavigationRequest("C", CompletableDeferred())
        inbox.offerIfEmpty(rejected)
        assertTrue(requireNotNull(rejected.settled).isCompleted)
        assertFalse(requireNotNull(newer.settled).isCompleted)
        inbox.clear()
        assertTrue(requireNotNull(newer.settled).isCompleted)
    }

    @Test
    fun supersededSlowRestoreCannotPublishEvenWhenTheNextDestinationIsInvalid() {
        val inbox = LocalSessionNavigationInbox(Any())
        val slow = LocalSessionNavigationRequest("slow", CompletableDeferred())
        inbox.offer(slow)
        val restoring = requireNotNull(inbox.take())
        assertTrue(inbox.isCurrent(restoring))
        inbox.offer(LocalSessionNavigationRequest("missing"))
        assertFalse(inbox.isCurrent(restoring))
        val missing = requireNotNull(inbox.take())
        assertEquals("missing", missing.id)
        assertFalse(inbox.isCurrent(restoring))
        restoring.settlePreview()
        assertTrue(requireNotNull(slow.settled).isCompleted)
        assertNull(inbox.take())
    }

    @Test
    fun tappingTheSameDestinationAgainStillSupersedesThePreviousActivation() {
        val inbox = LocalSessionNavigationInbox(Any())
        inbox.offer(LocalSessionNavigationRequest("same"))
        val old = requireNotNull(inbox.take())
        inbox.offer(LocalSessionNavigationRequest("same"))
        assertFalse(inbox.isCurrent(old))
        assertTrue(inbox.hasPending())
        assertTrue(inbox.isCurrent(requireNotNull(inbox.take())))
        assertEquals(false, inbox.hasPending())
    }

    @Test
    fun failedStaleRetryCannotOverwriteNewerTapAndDeleteClearsQueue() {
        val inbox = LocalSessionNavigationInbox(Any())
        val old = LocalSessionNavigationRequest("old")
        inbox.offer(LocalSessionNavigationRequest("work"))
        inbox.offerIfEmpty(old)
        assertEquals(LocalSessionNavigationRequest("work"), inbox.take())
        inbox.offer(old)
        val taken = requireNotNull(inbox.take())
        inbox.clear()
        inbox.offerIfEmpty(taken)
        assertFalse(inbox.isCurrent(taken))
        assertEquals(false, inbox.hasPending())
        assertNull(inbox.take())
    }
}
