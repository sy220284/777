package com.labteto.dshmobile.local.session

import kotlinx.coroutines.CompletableDeferred

/**
 * Session lifecycle entry owned by the Session capability.
 *
 * Consumers receive only the Session capability contract and never obtain Feature internals or a
 * writable aggregate-state handle.
 */
internal interface LocalSessionLifecyclePort {
    fun createSession(
        mode: LocalConversationMode,
        handoffSummaryOverride: String? = null,
    ): Boolean

    fun currentHandoffSummary(): String

    fun switchSession(sessionId: String, settled: CompletableDeferred<Unit>? = null): Boolean

    suspend fun pendingDrafts(): List<LocalPendingDraft>
    suspend fun discardDraft(draft: LocalPendingDraft): Boolean
    suspend fun deleteSessionIds(ids: Set<String>): Set<String>
}
