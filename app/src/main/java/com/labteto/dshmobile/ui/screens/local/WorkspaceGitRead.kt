package com.labteto.dshmobile.ui.screens.local

/**
 * The opt-in is scoped to one visible comparison sheet and one repository directory.
 * Never store it in session preferences, navigation state or the durable review.
 */
internal data class WorkspaceGitRead(
    val repository: String,
    val includeUntracked: Boolean = false,
)

internal fun workspaceGitRead(directory: String, current: WorkspaceGitRead?): WorkspaceGitRead {
    val repository = directory.ifBlank { "." }
    return current?.takeIf { it.repository == repository } ?: WorkspaceGitRead(repository)
}
