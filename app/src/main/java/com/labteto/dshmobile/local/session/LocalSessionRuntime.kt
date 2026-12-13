package com.labteto.dshmobile.local.session

import com.labteto.dshmobile.local.LocalUsageMode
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
        usageMode: LocalUsageMode,
        domainSpec: LocalSessionDomainCreateSpec? = null,
        handoffSummaryOverride: String? = null,
    ) = lifecycle.createSession(
        mode = mode,
        usageMode = usageMode,
        domainSpec = domainSpec,
        handoffSummaryOverride = handoffSummaryOverride,
    )

    internal fun currentHandoffSummary() = lifecycle.currentHandoffSummary()

    internal fun switchDomainMode(command: LocalSessionDomainModeCommand) =
        lifecycle.switchDomainMode(command)
    internal fun switchUsageMode(mode: LocalUsageMode) = lifecycle.switchUsageMode(mode)
    internal fun switchSession(sessionId: String, settled: CompletableDeferred<Unit>? = null) =
        lifecycle.switchSession(sessionId, settled)

    internal fun transcriptTailForUi(sessionId: String, limit: Int) =
        sessionRead.transcriptTail(sessionId, limit)
    internal fun completeTranscriptForUi(sessionId: String) =
        sessionRead.completeTranscript(sessionId)
}
