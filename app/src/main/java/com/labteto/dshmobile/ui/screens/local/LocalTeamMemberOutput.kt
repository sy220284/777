package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.uicontract.UiCommandReceipt
import com.labteto.dshmobile.uicontract.UiCommandRejection
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import com.labteto.dshmobile.uicontract.UiWorkTeamResult
import com.labteto.dshmobile.uicontract.WorkAgentUiPort

/** Bound to the displayed frame; neither a member ID nor a job ID alone identifies an output. */
internal data class TeamOutputKey(val identity: UiSessionIdentity?, val memberId: String, val jobId: String)
internal typealias TeamOutputReader = (TeamOutputKey) -> UiWorkTeamResult

internal fun readMemberOutput(port: WorkAgentUiPort, key: TeamOutputKey): UiWorkTeamResult {
    val identity = key.identity ?: return UiWorkTeamResult(
        UiCommandReceipt.Rejected(UiCommandRejection.STALE_IDENTITY), "会话已变更",
    )
    return port.readOutput(identity, key.memberId, key.jobId)
}

/** Only a successful read may replace selectable/copyable text. Notices are separate. */
internal data class TeamOutputState(
    val key: TeamOutputKey,
    val body: String = "",
    val failed: Boolean = false,
) {
    fun receive(source: TeamOutputKey, reply: UiWorkTeamResult): TeamOutputState = when {
        source != key -> this
        reply.receipt == UiCommandReceipt.Accepted -> copy(body = reply.message, failed = false)
        else -> copy(failed = true)
    }
}
