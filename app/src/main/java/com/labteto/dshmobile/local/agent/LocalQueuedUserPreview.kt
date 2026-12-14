package com.labteto.dshmobile.local.agent

import com.labteto.dshmobile.harness.agent.AgentInputQueue
import com.labteto.dshmobile.harness.agent.QueuedAgentInput
import com.labteto.dshmobile.harness.agent.QueuedAgentInputKind

/**
 * Complete user-authored text for editing. Truncation and attachment labels belong to display
 * only: neither a shortened preview nor the private model-facing attachment instructions are input.
 */
internal data class LocalQueuedUserPreview(val id: String, val text: String, val editRevision: String)

/** The existing inbox stores interrupted foreground runs in a USER envelope. Unlike an
 * authored input, the recovery command has no transcript row to edit or remove. */
internal val QueuedAgentInput.foregroundRecoveryRunId: String?
    get() = if (kind == QueuedAgentInputKind.USER && id.startsWith("run-recovery:")) {
        id.removePrefix("run-recovery:")
    } else null

internal val QueuedAgentInput.isEditableQueuedUser: Boolean
    get() = kind == QueuedAgentInputKind.USER && id.isNotBlank() && foregroundRecoveryRunId == null

internal fun AgentInputQueue.userPreviews(): List<LocalQueuedUserPreview> =
    snapshot().filter { it.isEditableQueuedUser }
        .map { LocalQueuedUserPreview(it.id, it.memoryInput, it.editRevision) }
