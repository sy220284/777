package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.uicontract.UiCommandReceipt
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

internal fun stopScopeFeedback(receipt: UiCommandReceipt, queued: Int): String {
    val scope = if (queued > 0) "停止本次任务并取消待发项（提交时 $queued 项）" else "停止本次任务"
    return when (receipt) {
        UiCommandReceipt.Accepted -> "已受理：$scope"
        UiCommandReceipt.NotAdmitted, is UiCommandReceipt.Rejected -> "未受理：$scope。请核对当前会话和任务状态"
        is UiCommandReceipt.Failed -> "未能确认：$scope。请检查任务和队列状态"
        else -> "已发请求：$scope。结果尚未确认"
    }
}

internal enum class ComposerArrangement { INLINE, STACKED }

/** The configuration may grow vertically, but must not claim space from the text editor. */
internal fun composerArrangement(
    inlineModelWidth: Int,
    minimumLabelWidth: Int,
): ComposerArrangement = if (inlineModelWidth >= minimumLabelWidth) {
    ComposerArrangement.INLINE
} else {
    ComposerArrangement.STACKED
}

internal fun composerCanSubmit(configured: Boolean, ready: Boolean, hasContent: Boolean): Boolean =
    configured && ready && hasContent
