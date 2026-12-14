package com.labteto.dshmobile.uicontract

import kotlinx.coroutines.flow.Flow

const val UI_CONTRACT_VERSION = 1

/** Opaque owner-issued activation identity; UI cannot derive execution authority from this value. */
@kotlinx.serialization.Serializable
data class UiSessionIdentity(
    val sessionId: String,
    val activationId: String,
    val contextGeneration: Long,
    val profileId: String?,
    val projectId: String?,
) {
    init { require(sessionId.isNotBlank() && activationId.isNotBlank()) }
}

enum class UiSceneStatus { LOADING, EMPTY, CONTENT, ERROR }
enum class UiExecutionPhase { IDLE, RUNNING, WAITING_FOR_USER }

data class UiActionAvailability(val available: Boolean, val reason: UiCommandRejection? = null)
enum class UiCommandRejection {
    EMPTY_INPUT, LOADING, UNCONFIGURED, STALE_IDENTITY, SESSION_TRANSITION,
    QUEUE_FULL, QUEUE_UNAVAILABLE, APPROVAL_EXPIRED, QUESTION_EXPIRED, UNSUPPORTED,
}

sealed interface UiCommandReceipt {
    /** Accepted is admission, not execution completion or verification. */
    data object Accepted : UiCommandReceipt
    data object Queued : UiCommandReceipt
    data class Rejected(val reason: UiCommandRejection, val limit: Int? = null) : UiCommandReceipt
    data class Failed(val message: String) : UiCommandReceipt
    /** Owner declined an operation without exposing a more specific cause. */
    data object NotAdmitted : UiCommandReceipt
    data class MessageEdited(val result: UiMessageEditOutcome) : UiCommandReceipt
    data object OutcomeUnknown : UiCommandReceipt
}

/** All original Owner outcomes are preserved, but no Session domain class crosses the UI API. */
enum class UiMessageEditOutcome {
    SENT,
    COMMITTED_NOT_STARTED,
    BUSY,
    UNAVAILABLE,
    WRONG_MODE,
    UNCONFIGURED,
    HISTORY_UNAVAILABLE,
    MESSAGE_MISSING,
    EMPTY,
    UNCHANGED,
    FAILED,
}
enum class UiMessageRole { USER, ASSISTANT, SYSTEM, TOOL }
data class UiMessageBranch(val index: Int, val count: Int)

/** Display-only block projection. No mutable Session domain objects or binary image bodies cross UI. */
enum class UiMessageMediaSource { USER, MODEL, TOOL }
sealed interface UiMessageContentBlock {
    data class Text(val text: String) : UiMessageContentBlock
    data class Image(
        val relativePath: String, val mediaType: String, val name: String, val bytes: Long,
        val attachmentId: String?, val width: Int?, val height: Int?,
        val source: UiMessageMediaSource,
    ) : UiMessageContentBlock
    data class File(
        val relativePath: String, val mediaType: String, val name: String, val bytes: Long,
        val attachmentId: String?, val source: UiMessageMediaSource,
    ) : UiMessageContentBlock
    /** Retain unknown future block data for fidelity without giving it execution authority. */
    data class Unknown(val kind: String, val payload: kotlinx.serialization.json.JsonObject) : UiMessageContentBlock
}

/** A tool execution's identity and outcome are evidence, not a new UI permission grant. */
data class UiMessageToolState(
    val name: String?, val isError: Boolean?, val errorCode: String?,
    val callId: String?, val executionId: String?,
    val declaredAt: Long?, val declaredSequence: Long?,
)

/** Transient owner-scoped model text. Durable transcript replaces it when committed. */
data class UiStreamingReplyPreview(val requestId: String, val text: String)
data class UiMessageSnapshot(val id: String, val role: UiMessageRole, val text: String, val createdAt: Long,
    val editableText: String? = null, val branch: UiMessageBranch? = null, val proactive: Boolean = false,
    val progressive: Boolean = false,
    val speakerId: String? = null, val speakerName: String? = null,
    val tool: UiMessageToolState? = null,
    val blocks: List<UiMessageContentBlock> = emptyList())

/** An approval is an existing owner-issued waiter, never a model-created permission. */
enum class UiApprovalImpact { LOW, MEDIUM, HIGH, CRITICAL }
data class UiApprovalSnapshot(
    val pendingId: String,
    val toolName: String,
    val summary: String,
    val arguments: String,
    val impact: UiApprovalImpact,
    val canApproveDeviceTurn: Boolean = false,
)

data class UiQuestionSnapshot(val pendingId: String, val question: String, val options: List<String>)

data class WorkConversationSceneSnapshot(
    val identity: UiSessionIdentity?,
    val status: UiSceneStatus,
    val phase: UiExecutionPhase,
    val messages: List<UiMessageSnapshot>,
    val queuedInputCount: Int,
    val send: UiActionAvailability,
    val approval: UiApprovalSnapshot?,
    val error: String?,
    val question: UiQuestionSnapshot? = null,
    val livePreview: UiStreamingReplyPreview? = null,
)

sealed interface WorkConversationUiCommand {
    /** Null is an explicit cancellation answer, not an empty affirmative response. */
    data class AnswerQuestion(val identity: UiSessionIdentity, val pendingId: String, val answer: String?) : WorkConversationUiCommand
    data class SendMessage(
        val identity: UiSessionIdentity,
        val text: String,
        val attachments: List<com.labteto.dshmobile.local.attachment.LocalImportedAttachment>,
        /** Explicit per-message action from the composer. No text, session or preference can opt in. */
        val explicitTask: Boolean = false,
    ) : WorkConversationUiCommand
    data class EditUserMessage(val identity: UiSessionIdentity, val messageId: String, val replacement: String) : WorkConversationUiCommand
    data class RegenerateReply(val identity: UiSessionIdentity, val messageId: String) : WorkConversationUiCommand
    data class SendWithTeam(val identity: UiSessionIdentity, val text: String, val attachments: List<com.labteto.dshmobile.local.attachment.LocalImportedAttachment>) : WorkConversationUiCommand
    data class Stop(val identity: UiSessionIdentity) : WorkConversationUiCommand
    data class SendText(val identity: UiSessionIdentity, val text: String) : WorkConversationUiCommand
    data class AnswerApproval(
        val identity: UiSessionIdentity,
        val pendingId: String,
        val approved: Boolean,
    ) : WorkConversationUiCommand
}

/** One active session's user-queued input, never an internal continuation or tool payload. */
data class UiQueuedUserInput(val id: String, val preview: String, val editRevision: String)
data class UiQueuedUserSnapshot(
    val identity: UiSessionIdentity?,
    val inputs: List<UiQueuedUserInput>,
)

/** Queue operations have owner identity checks and durable admission; UI receives only receipts. */
/** Queue commands are admitted by the existing conversation owner under its session lock. */
sealed interface UiQueuedUserCommand {
    /** Capture identity and revision when the editor opens, not when the draft is submitted. */
    data class Edit(
        val identity: UiSessionIdentity,
        val messageId: String,
        val expectedRevision: String,
        val text: String,
    ) : UiQueuedUserCommand
    data class Remove(val identity: UiSessionIdentity, val messageId: String) : UiQueuedUserCommand
    data class Reorder(val identity: UiSessionIdentity, val orderedIds: List<String>) : UiQueuedUserCommand
}

interface UiQueuedUserPort {
    fun snapshot(): UiQueuedUserSnapshot
    fun edit(command: UiQueuedUserCommand.Edit): UiCommandReceipt
    fun remove(identity: UiSessionIdentity, messageId: String): UiCommandReceipt
    fun reorder(identity: UiSessionIdentity, orderedIds: List<String>): UiCommandReceipt
}

interface WorkConversationUiPort {
    val snapshots: Flow<WorkConversationSceneSnapshot>
    fun snapshot(): WorkConversationSceneSnapshot
    fun submit(command: WorkConversationUiCommand): UiCommandReceipt
}
