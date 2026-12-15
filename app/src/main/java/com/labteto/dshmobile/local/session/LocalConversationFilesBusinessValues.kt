package com.labteto.dshmobile.local.session

import com.labteto.dshmobile.local.tools.LocalWorkspaceFile

/** Current-session file projection derived from its durable tool event log. */
data class LocalConversationFiles(
    val artifacts: List<LocalWorkspaceFile> = emptyList(),
    val involved: List<LocalWorkspaceFile> = emptyList(),
    /** Display labels only. All lookups still use the workspace path. */
    val attachmentNames: Map<String, String> = emptyMap(),
    /** Producer digests from the latest selected receipt, not a claim about current bytes. */
    val versionsAtCreation: Map<String, String> = emptyMap(),
) {
    val isEmpty: Boolean get() = artifacts.isEmpty() && involved.isEmpty()
}
