package com.labteto.dshmobile.ui.screens.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class LocalTranscriptFrameTest {
    @Test fun offsetsCountEveryCombinationOfOptionalRows() {
        for (mask in 0 until 256) {
            fun flag(bit: Int) = mask and (1 shl bit) != 0
            val frame = LocalTranscriptFrame(
                mediaUnavailable = flag(0), olderMedia = flag(1), paging = flag(2), emptyGuide = flag(3),
                reviewRequestId = if (flag(4)) "r" else null, toolReadError = flag(5),
                artifactReadError = flag(6), streaming = flag(7),
            )
            assertEquals((mask and 15).countOneBits(), frame.firstMessageIndex)
            assertEquals(23 + mask.countOneBits() - 1, frame.lastIndex(23))
        }
    }

    @Test fun reviewGoesAfterReceiptsAndStreamingWithoutShiftingHistorySearch() {
        val frame = LocalTranscriptFrame(
            mediaUnavailable = true, olderMedia = true, paging = true, reviewRequestId = "one",
            toolReadError = true, artifactReadError = true, streaming = true,
        )
        assertEquals(3, frame.firstMessageIndex)
        assertEquals(8, frame.lastIndex(2))
        assertEquals("pending-plan-review:s:one", frame.tailKey("s", "message:answer"))
        assertNotEquals(frame.tailKey("s", "a"), frame.copy(reviewRequestId = "two").tailKey("s", "a"))
        val stream = frame.copy(reviewRequestId = null)
        assertEquals(frame.firstMessageIndex, stream.firstMessageIndex)
        assertEquals("work-streaming:s", stream.tailKey("s", "message:answer"))
        val errors = stream.copy(streaming = false)
        assertEquals(6, errors.lastIndex(2))
        assertEquals("work-artifact-read-error:s", errors.tailKey("s", "message:answer"))
        assertEquals(-1, LocalTranscriptFrame().lastIndex(0))
        assertEquals(0, LocalTranscriptFrame(emptyGuide = true).lastIndex(0))
    }

    @Test fun keyboardAndGrowingReplyUseOneMeasuredGapAndNeverScrollBackOnDismiss() {
        val tracker = ConversationTailTracker(anchoredViewportExtent = 400)
        assertEquals(0, tracker.scrollDelta(400, -12, streaming = true))
        assertEquals(138, tracker.scrollDelta(300, 138, streaming = true))
        assertEquals(0, tracker.scrollDelta(300, 0, streaming = true))
        assertEquals(0, tracker.scrollDelta(400, -100, streaming = true))
        assertEquals(0, tracker.scrollDelta(360, -60, streaming = true))
        assertEquals(410, tracker.scrollDelta(360, 410, streaming = true))
    }

    @Test fun tallReplyDoesNotStealPositionButAShrinkCanRecoverAnAnchoredHiddenTail() {
        val reading = ConversationTailTracker(anchoredViewportExtent = null)
        assertEquals(0, reading.scrollDelta(320, 1600, streaming = true))
        assertEquals(0, reading.scrollDelta(160, 1760, streaming = true))
        val anchored = ConversationTailTracker(anchoredViewportExtent = 320)
        assertEquals(160, anchored.scrollDelta(160, null, streaming = false))
        assertEquals(0, anchored.scrollDelta(160, -10, streaming = false))
        assertEquals(50, anchored.scrollDelta(100, 50, streaming = false))
        assertEquals(0, anchored.scrollDelta(160, 0, streaming = false))
    }
}
