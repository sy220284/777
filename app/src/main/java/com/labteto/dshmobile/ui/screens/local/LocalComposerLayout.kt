package com.labteto.dshmobile.ui.screens.local

import kotlin.math.floor

/** Visible editor lines only; text remains scrollable and is never truncated. */
internal fun localComposerMaxLines(availableHeightDp: Float, lineHeightDp: Float): Int =
    floor(availableHeightDp * .4f / lineHeightDp).toInt().coerceIn(1, 6)

/** 48dp action, two pairs of 8dp lens/shell insets and two dp for independent rounding. */
internal data class ConversationPageBudget(val composer: Float, val grant: Float)

internal fun conversationPageBudget(heightDp: Float, hasGrant: Boolean, expanded: Boolean): ConversationPageBudget {
    val height = heightDp.coerceAtLeast(0f)
    val composerMin = minOf(height, 82f)
    val grantMin = if (hasGrant) minOf(48f, height - composerMin) else 0f
    val grantTarget = if (hasGrant && expanded) 112f else grantMin
    val composer = minOf(height - grantMin, maxOf(composerMin, minOf(height * .5f, height - grantTarget - 48f)))
    val grant = if (hasGrant) (height - composer - 48f).coerceIn(grantMin, 196f) else 0f
    return ConversationPageBudget(composer, grant)
}

/** Delayed callbacks belong to one visit, not merely an id that might match again after A→B→A. */
internal class ConversationActionOwner {
    private var active = true
    fun retire() { active = false }
    fun ifCurrent(action: () -> Unit) {
        if (active) action()
    }
}
