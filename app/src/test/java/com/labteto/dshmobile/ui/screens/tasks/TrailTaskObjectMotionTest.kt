package com.labteto.dshmobile.ui.screens.tasks

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrailTaskObjectMotionTest {
    private val key = TrailTaskObjectKey("plan-a", 42, 7, "approval", TaskBoardSection.PENDING, 13)
    private val row = Rect(16f, 305f, 370f, 373f)
    private val detail = Rect(0f, 24f, 390f, 80f)

    @Test fun returnFocusRequiresTheSamePlanVisitAndApproval() {
        val origin = TrailTaskOrigin(key, row)
        assertTrue(origin.matches(key.copy()))
        assertNotSame(origin, TrailTaskOrigin(key, row))
        for (other in listOf(key.copy(id = "similar"), key.copy(createdAt = 43), key.copy(generation = 8),
            key.copy(reviewReference = null), key.copy(section = TaskBoardSection.RUNNING), key.copy(entry = 14))) {
            assertFalse(origin.matches(other))
        }
        assertFalse(origin.matches(null))
    }

    @Test fun sharedBoundsInterpolateActualRowAndDetailWithoutOvershoot() {
        assertEquals(row, trailTaskRect(row, detail, 0f))
        assertEquals(detail, trailTaskRect(row, detail, 1f))
        assertEquals(trailTaskRect(row, detail, .75f), trailTaskRect(detail, row, .25f))
        assertEquals(Rect(8f, 164.5f, 380f, 226.5f), trailTaskRect(row, detail, .5f))
        assertEquals(detail, trailTaskRect(row, detail, 2f))
        assertEquals(row, trailTaskRect(row, detail, Float.NaN))
    }

    @Test fun aReverseOnlySamplesTheVisibleVisitNotAnEarlierIdenticalTrace() {
        val sample = TrailTaskVisualSample()
        val current = TrailTaskTrace(row, detail, closing = false)
        val drawn = trailTaskRect(row, detail, .4f)
        sample.show(current, drawn)
        assertEquals(drawn, sample.current(current))
        assertNull(sample.current(current.copy()))
        assertNull(sample.current(null))
    }

    @Test fun offscreenMissingAndIdenticalBoundsDoNotCreateAFakeSharedTransition() {
        assertNull(trailTaskTrace(null, detail, closing = false))
        assertNull(trailTaskTrace(row, null, closing = true))
        assertNull(trailTaskTrace(row, row, closing = true))
        assertNull(trailTaskTrace(Rect.Zero, detail, closing = false))
        assertNull(trailTaskTrace(Rect(0f, 0f, 100f, Float.POSITIVE_INFINITY), detail, closing = false))
        assertNotNull(trailTaskTrace(row, detail, closing = false))
        assertEquals(TrailTaskTrace(detail, row, closing = true), trailTaskTrace(detail, row, closing = true))
    }
}
