package com.labteto.dshmobile.local.work

import com.labteto.dshmobile.local.runtime.LocalExecutionStatus
import com.labteto.dshmobile.local.attachment.LocalImportedAttachment
import com.labteto.dshmobile.local.send.LocalSendResult

internal typealias LocalWorkExecutionStatus = LocalExecutionStatus

internal data class LocalWorkExecutionRequest(
    val text: String,
    val targetSessionId: String? = null,
    val timeoutMillis: Long = 5 * 60_000L,
    val recoverInterrupted: Boolean = false,
    val automationTrigger: com.labteto.dshmobile.local.runtime.LocalAutomationTrigger? = null,
)

internal data class LocalWorkExecutionResult(
    val sessionId: String?,
    val output: String,
    val status: LocalWorkExecutionStatus,
    val detail: String? = null,
    val approvalBlockSequence: Long? = null,
)

/**
 * Work-owned product execution entrypoint.
 *
 * Visible UI sends and explicit target-Session execution share this contract. Callers receive a
 * structured terminal result and never obtain Work binding, runner or writable aggregate state.
 */
internal interface LocalWorkExecutionPort {
    fun send(
        text: String,
        attachments: List<LocalImportedAttachment> = emptyList(),
    ): LocalSendResult

    /** Only a dedicated, explicit task action may request the tool-capable turn. */
    fun sendTask(
        text: String,
        attachments: List<LocalImportedAttachment> = emptyList(),
    ): LocalSendResult = LocalSendResult.rejected(com.labteto.dshmobile.local.send.LocalSendRejectReason.QUEUE_UNAVAILABLE)

    fun sendWithTeam(
        text: String,
        attachments: List<LocalImportedAttachment> = emptyList(),
    ): LocalSendResult = send(text, attachments)

    /** Only an unconsumed queued user item is eligible. Never fall back to rewriting history. */
    fun editQueuedUserInput(
        messageId: String,
        expectedRevision: String,
        replacement: String,
    ): com.labteto.dshmobile.local.session.LocalUserMessageEditResult =
        com.labteto.dshmobile.local.session.LocalUserMessageEditResult.UNAVAILABLE

    /** Explicit historical rewrite and resend, not an inbox operation. */
    fun editAndResendUserMessage(
        messageId: String,
        replacement: String,
    ): com.labteto.dshmobile.local.session.LocalUserMessageEditResult

    fun queuedUserInputs(): List<com.labteto.dshmobile.local.agent.LocalQueuedUserPreview>
    fun removeQueuedUserInput(messageId: String): Boolean
    fun reorderQueuedUserInputs(orderedIds: List<String>): Boolean

    fun regenerateReply(messageId: String): Boolean

    suspend fun prepareSession(
        text: String,
        preferredSessionId: String? = null,
        recoverInterrupted: Boolean = false,
    ): String

    suspend fun execute(request: LocalWorkExecutionRequest): LocalWorkExecutionResult

    fun cancel(sessionId: String): Boolean

    suspend fun cancelAndJoin(sessionId: String): Boolean
}
