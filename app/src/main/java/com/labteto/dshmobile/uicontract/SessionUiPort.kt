package com.labteto.dshmobile.uicontract

import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.session.LocalConversationMode
import com.labteto.dshmobile.local.session.LocalSessionSummary
import com.labteto.dshmobile.local.session.LocalPendingDraft
import kotlinx.coroutines.flow.Flow

/** Durable history and private unfinished-editor identities are independent collections. */
data class UiSessionsSnapshot(val identity: UiSessionIdentity?, val usageMode: LocalUsageMode,
    val loading: Boolean, val sessions: List<LocalSessionSummary>, val error: String?)
sealed interface SessionUiCommand {
    /** Navigation has an explicit target and does not retarget a domain mutation. */
    data class Open(val sessionId: String) : SessionUiCommand
    data class Create(val identity: UiSessionIdentity?, val mode: LocalConversationMode,
        val handoffSummary: String? = null,
        val handoffAttachments: List<com.labteto.dshmobile.local.attachment.LocalImportedAttachment> = emptyList()) : SessionUiCommand
}
sealed interface UiSessionDeletionReceipt {
    data class Deleted(val sessionIds: Set<String>) : UiSessionDeletionReceipt
    /** Cleanup may have partially committed. Refresh the real catalog before another attempt. */
    data class Failed(val message: String?) : UiSessionDeletionReceipt
}
interface SessionUiPort {
    val snapshots: Flow<UiSessionsSnapshot>
    fun snapshot(): UiSessionsSnapshot
    fun submit(command: SessionUiCommand): UiCommandReceipt
    fun handoffSummary(identity: UiSessionIdentity): String?
    suspend fun pendingDrafts(): List<LocalPendingDraft>
    suspend fun discardDraft(draft: LocalPendingDraft): Boolean
    suspend fun delete(sessionIds: Set<String>): UiSessionDeletionReceipt
}
