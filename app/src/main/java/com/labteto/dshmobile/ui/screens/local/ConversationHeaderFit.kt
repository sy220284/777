package com.labteto.dshmobile.ui.screens.local

internal data class ConversationHeaderFit(val showIdentityMark: Boolean, val titleLines: Int)

/** Keep a title on one line if dropping only the decorative mark is enough to do so. */
internal fun conversationHeaderFit(
    available: Int,
    mainActions: Int,
    identityMark: Int,
    disclosure: Int,
    minTitle: Int,
    fullTitle: Int,
): ConversationHeaderFit {
    val space = (available - mainActions - disclosure).coerceAtLeast(0)
    val withMark = space - identityMark
    // Do not turn a readable title into an ellipsis just to show its icon.
    val lines = if (fullTitle > space) 2 else 1
    val showMark = withMark >= minOf(fullTitle, minTitle) &&
        (fullTitle <= withMark * lines || fullTitle > space * lines)
    return ConversationHeaderFit(showMark, lines)
}
