package com.labteto.dshmobile.uicontract

import com.labteto.dshmobile.local.interaction.LocalApprovalMode

/** Origin is required for a dialog action. Settings changes have no implicit current request. */
data class UiApprovalOrigin(val identity: UiSessionIdentity, val requestId: String)

enum class UiApprovalScope { FUTURE_ONLY, INCLUDE_LISTED }

data class UiApprovalTarget internal constructor(
    val requestId: String,
    val toolName: String,
    val target: String,
    val eligible: Boolean,
)

/** A process-local review, not a durable permission. It expires on the next policy write. */
class UiApprovalReview internal constructor(
    val mode: LocalApprovalMode,
    val pending: List<UiApprovalTarget>,
    internal val origin: UiApprovalOrigin?,
    internal val revision: Long,
) {
    val eligibleCount: Int get() = pending.count { it.eligible }
}

sealed interface UiApprovalChange {
    data class Applied(val approvedRequests: Int) : UiApprovalChange
    data object Expired : UiApprovalChange
    data object SaveFailed : UiApprovalChange
}

interface ApprovalPolicyUiPort {
    fun review(mode: LocalApprovalMode, origin: UiApprovalOrigin? = null): UiApprovalReview?
    fun confirm(review: UiApprovalReview, scope: UiApprovalScope): UiApprovalChange

    /** This is a run-local device lease, never a global mode change. */
    fun grantDeviceTurn(origin: UiApprovalOrigin): Boolean
}
