package com.labteto.dshmobile.ui.screens.local

/** Match the rows emitted by the lazy transcript. Search, cold start and live updates share these offsets. */
internal data class LocalTranscriptFrame(
    val mediaUnavailable: Boolean = false,
    val olderMedia: Boolean = false,
    val paging: Boolean = false,
    val emptyGuide: Boolean = false,
    val reviewRequestId: String? = null,
    val toolReadError: Boolean = false,
    val artifactReadError: Boolean = false,
    val streaming: Boolean = false,
) {
    val firstMessageIndex: Int = mediaUnavailable.row + olderMedia.row + paging.row + emptyGuide.row

    fun lastIndex(messageCount: Int): Int =
        firstMessageIndex + messageCount + toolReadError.row + artifactReadError.row +
            streaming.row + (reviewRequestId != null).row - 1

    fun tailKey(sessionId: String, lastMessageKey: String): String = when {
        reviewRequestId != null -> "pending-plan-review:$sessionId:$reviewRequestId"
        streaming -> "work-streaming:$sessionId"
        artifactReadError -> "work-artifact-read-error:$sessionId"
        toolReadError -> "work-tool-read-error:$sessionId"
        else -> lastMessageKey
    }
}

private val Boolean.row: Int get() = if (this) 1 else 0

/** Pixel measurements are already density-scaled by LazyColumn. Never move back on IME dismissal. */
internal class ConversationTailTracker(anchoredViewportExtent: Int?) {
    private var previousExtent = anchoredViewportExtent
    private var following = anchoredViewportExtent != null

    fun scrollDelta(extent: Int, gap: Int?, streaming: Boolean): Int {
        if (extent <= 0) return 0
        val shrink = ((previousExtent ?: extent) - extent).coerceAtLeast(0)
        previousExtent = extent
        if (gap == null) {
            // A large keyboard frame can push the last row out of view entirely.
            if (following && shrink > 0) return shrink
            following = false
            return 0
        }
        if (gap <= 0) {
            following = true
            return 0
        }
        if (!streaming && shrink == 0) following = false
        return if (following) gap else 0
    }
}
