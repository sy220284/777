package com.labteto.dshmobile.local.agent

import com.labteto.dshmobile.harness.agent.AgentInputQueue
import com.labteto.dshmobile.harness.agent.QueuedAgentInputKind

/**
 * Complete user-authored text for editing. Truncation and attachment labels belong to display
 * only: neither a shortened preview nor the private model-facing attachment instructions are input.
 */
internal data class LocalQueuedUserPreview(val id: String, val text: String, val editRevision: String)

internal fun AgentInputQueue.userPreviews(): List<LocalQueuedUserPreview> =
    snapshot().filter { it.kind == QueuedAgentInputKind.USER && it.id.isNotBlank() }
        .map { LocalQueuedUserPreview(it.id, it.memoryInput, it.editRevision) }
