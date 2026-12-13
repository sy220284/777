package com.labteto.dshmobile.local

import com.labteto.dshmobile.local.session.canActivateSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalSessionLifecyclePolicyTest {
    @Test
    fun deletingCurrentAlwaysReturnsFreshLiveSession() {
        assertEquals(
            LocalUsageMode.WORK,
            localDeletedCurrentSessionMode("active", setOf("active", "work")),
        )
        assertEquals(
            LocalUsageMode.WORK,
            localDeletedCurrentSessionMode("active", setOf("active")),
        )
        assertEquals(
            null,
            localDeletedCurrentSessionMode("active", setOf("other")),
        )
    }

    @Test
    fun sessionNavigationIgnoresDetachedWorkRunsAndKeepsVisibleGuards() {
        assertFalse(
            localSessionNavigationBusy(
                sessionTransitioning = false,
                visibleRunActive = false,
            ),
        )
        assertTrue(
            localSessionNavigationBusy(
                sessionTransitioning = true,
                visibleRunActive = false,
            ),
        )
        assertTrue(
            localSessionNavigationBusy(
                sessionTransitioning = false,
                visibleRunActive = true,
            ),
        )
    }

    @Test
    fun startupRequiresKnownOwnershipBeforeActivatingAnyPendingSession() {
        assertFalse(canActivateSession(null, null))
        assertFalse(canActivateSession(null, LocalUsageMode.CHAT))
        assertTrue(canActivateSession(null, LocalUsageMode.WORK))
    }
}
