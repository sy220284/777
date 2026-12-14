package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.interaction.LocalApproval
import com.labteto.dshmobile.local.interaction.LocalQuestion
import com.labteto.dshmobile.uicontract.UiApprovalOrigin
import com.labteto.dshmobile.uicontract.UiCommandReceipt
import com.labteto.dshmobile.uicontract.UiCommandRejection
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import com.labteto.dshmobile.uicontract.WorkConversationUiCommand

internal class LocalApprovalButtons(
    val onApprove: () -> Unit,
    val onDeny: () -> Unit,
    val onAutoApprove: () -> Unit,
    val onApproveDeviceTurn: () -> Unit,
)

internal fun nativeApprovalButtons(
    approval: LocalApproval,
    onApprove: (String) -> Unit,
    onDeny: (String) -> Unit,
    onAutoApprovePending: (String) -> Unit,
    onApproveDeviceTurn: (String) -> Unit,
): LocalApprovalButtons {
    // An absent owner ID stays invalid: the model's call ID is not a substitute.
    val requestId = approval.requestId.orEmpty()
    return LocalApprovalButtons(
        onApprove = { onApprove(requestId) },
        onDeny = { onDeny(requestId) },
        onAutoApprove = { onAutoApprovePending(requestId) },
        onApproveDeviceTurn = { onApproveDeviceTurn(requestId) },
    )
}

/** The identity is the one captured when rendering, never a fresh lookup on click. */
internal fun nativeApprovalOrigin(identity: UiSessionIdentity?, requestId: String): UiApprovalOrigin? =
    if (identity == null || requestId.isBlank()) null else UiApprovalOrigin(identity, requestId)

/** Capture the question seen in this frame. Null is cancellation, not a separate call-ID path. */
internal fun submitNativeQuestion(
    identity: UiSessionIdentity?,
    question: LocalQuestion?,
    answer: String?,
    submit: (WorkConversationUiCommand.AnswerQuestion) -> UiCommandReceipt,
): UiCommandReceipt {
    val requestId = question?.requestId
    if (identity == null || requestId.isNullOrBlank()) {
        return UiCommandReceipt.Rejected(UiCommandRejection.QUESTION_EXPIRED)
    }
    return submit(WorkConversationUiCommand.AnswerQuestion(identity, requestId, answer))
}

internal fun submitNativeApproval(
    identity: UiSessionIdentity?,
    requestId: String,
    approved: Boolean,
    submit: (WorkConversationUiCommand.AnswerApproval) -> UiCommandReceipt,
): UiCommandReceipt {
    val origin = nativeApprovalOrigin(identity, requestId)
        ?: return UiCommandReceipt.Rejected(UiCommandRejection.APPROVAL_EXPIRED)
    return submit(WorkConversationUiCommand.AnswerApproval(origin.identity, origin.requestId, approved))
}
