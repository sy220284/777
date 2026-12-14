package com.labteto.dshmobile.ui.screens.local

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.labteto.dshmobile.uicontract.UiCommandReceipt
import com.labteto.dshmobile.uicontract.UiCommandRejection
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import com.labteto.dshmobile.uicontract.WorkConversationUiCommand

// A notification can target the same conversation. Its arrival still retires stale popups.
internal val LocalSessionOverlayEpoch = compositionLocalOf { 0 }

internal data class SessionOverlaySource(val identity: UiSessionIdentity, val epoch: Int)

internal class NewSessionRequest(val source: SessionOverlaySource, val fromDrawer: Boolean)

internal class SessionOverlayOwner {
    var epoch by mutableIntStateOf(0)
        private set

    fun capture(identity: UiSessionIdentity?) = identity?.let { SessionOverlaySource(it, epoch) }

    fun invalidate() { epoch++ }

    fun owns(source: SessionOverlaySource?, isCurrent: (UiSessionIdentity) -> Boolean): Boolean =
        source != null && source.epoch == epoch && isCurrent(source.identity)
}

internal fun submitSessionStop(
    identity: UiSessionIdentity?,
    submit: (WorkConversationUiCommand.Stop) -> UiCommandReceipt,
): UiCommandReceipt {
    identity ?: return UiCommandReceipt.Rejected(UiCommandRejection.SESSION_TRANSITION)
    return submit(WorkConversationUiCommand.Stop(identity))
}

internal fun SessionOverlaySource?.acceptsFile(owner: String, origin: WorkspaceFileOrigin?): Boolean =
    this != null && owner == identity.sessionId &&
        (origin == null || origin.sessionId == owner && origin.path.isNotBlank())
