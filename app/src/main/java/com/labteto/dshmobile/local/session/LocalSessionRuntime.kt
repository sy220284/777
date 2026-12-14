package com.labteto.dshmobile.local.session

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred

/** Session lifecycle and transcript access. Files and attachments use their own typed ports. */
@Singleton
class LocalSessionRuntime @Inject internal constructor(
    private val lifecycle: LocalSessionLifecyclePort,
    private val sessionRead: LocalSessionReadRuntime,
) {
    internal fun createSession(
        mode: LocalConversationMode,
        handoffSummaryOverride: String? = null,
    ) = lifecycle.createSession(
        mode = mode,
        handoffSummaryOverride = handoffSummaryOverride,
    )

    internal fun currentHandoffSummary() = lifecycle.currentHandoffSummary()

    internal fun switchSession(sessionId: String, settled: CompletableDeferred<Unit>? = null) =
        lifecycle.switchSession(sessionId, settled)

    internal suspend fun archivedPage(
        sessionId: String, cursor: ArchivedPageCursor?, query: String, sourceMessageId: String? = null,
    ) = sessionRead.archivedPage(sessionId, cursor, query, sourceMessageId)

    internal fun transcriptTailForUi(sessionId: String, limit: Int) =
        sessionRead.transcriptTail(sessionId, limit)
    internal fun completeTranscriptForUi(sessionId: String) =
        sessionRead.completeTranscript(sessionId)
}
