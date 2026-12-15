package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.files.isSafeLocalArtifactPath
import com.labteto.dshmobile.local.presentation.LocalArtifactUiItem
import com.labteto.dshmobile.local.session.LocalConversationFiles

internal data class ConversationFileTarget(val path: String, val origin: WorkspaceFileOrigin?)

/**
 * A link in model text is untrusted. Resolve only the exact path already owned by this
 * conversation, never a basename or an arbitrary file in the process-wide workspace.
 */
internal class ConversationFileLink(
    private val sessionId: String,
    private val workspace: String,
    private val files: suspend (String) -> LocalConversationFiles,
    private val receipts: suspend (String) -> List<LocalArtifactUiItem>,
) {
    private var active = true
    private var visit = 0L

    fun retire() { active = false }

    suspend fun resolve(link: String): ConversationFileTarget? {
        if (!active || sessionId.isBlank()) return null
        val request = ++visit
        val root = workspace.trimEnd('/')
        val path = when {
            link.startsWith('/') && root.isNotBlank() -> link.removePrefix("$root/")
            else -> link.removePrefix("./")
        }
        if (!isSafeLocalArtifactPath(path) || !isShareableWorkspacePath(path)) return null
        val list = files(sessionId)
        if (!active || request != visit) return null
        if (list.artifacts.any { it.path == path } || list.involved.any { it.path == path }) {
            // The file browser reads its own current listing and producer digest, not model text.
            return ConversationFileTarget(path, null)
        }
        // A project move can remove the old name from the listing. Only a matching durable
        // receipt may enter the existing owner-controlled relocation and version checks.
        val item = receipts(sessionId).filter { it.category == "file" && it.reference == path }
            .maxByOrNull { it.asOfSequence } ?: return null
        if (!active || request != visit) return null
        return ConversationFileTarget(path, workspaceArtifactOrigin(sessionId, item))
    }
}
