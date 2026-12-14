package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.files.isSafeLocalArtifactPath
import com.labteto.dshmobile.local.tools.LocalWorkspaceFilePreview
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** A live, non-persisted read binding. Only the project owner's mapping can authorize a move. */
internal class WorkspacePreviewTarget private constructor(
    val source: String,
    val path: String,
    private val resolve: (suspend () -> String)?,
) {
    companion object {
        private const val CHANGE = "文件位置已变化，请重新读取当前文件。"

        suspend fun bind(
            source: String,
            owner: String?,
            origin: WorkspaceFileOrigin?,
            relocatedReadPath: suspend (String, String) -> String?,
        ): WorkspacePreviewTarget {
            if (origin == null) return WorkspacePreviewTarget(source, source, null)
            require(owner != null && origin.matches(owner, source)) { CHANGE }
            require(isSafeLocalArtifactPath(source) && isShareableWorkspacePath(source)) { CHANGE }
            val resolve: suspend () -> String = {
                val current = relocatedReadPath(owner, source) ?: source
                require(isSafeLocalArtifactPath(current) && isShareableWorkspacePath(current)) { CHANGE }
                current
            }
            val path = resolve()
            currentCoroutineContext().ensureActive()
            return WorkspacePreviewTarget(source, path, resolve)
        }
    }

    suspend fun requireCurrent() {
        currentCoroutineContext().ensureActive()
        if (resolve != null) require(resolve.invoke() == path) { CHANGE }
        currentCoroutineContext().ensureActive()
    }

    suspend fun first(read: suspend (String) -> LocalWorkspaceFilePreview): LocalWorkspaceFilePreview {
        val loaded = read(path)
        require(loaded.file.path == path && loaded.offset == 0L) { CHANGE }
        requireCurrent()
        return loaded
    }

    suspend fun page(
        offset: Long,
        readPage: suspend (String, Long) -> LocalWorkspaceFilePreview,
    ): LocalWorkspaceFilePreview {
        requireCurrent()
        val loaded = readPage(path, offset)
        require(loaded.file.path == path && loaded.offset == offset) { CHANGE }
        requireCurrent()
        return loaded
    }

    suspend fun matches(
        expected: LocalWorkspaceFilePreview,
        readPage: suspend (String, Long) -> LocalWorkspaceFilePreview,
    ): Boolean {
        if (path != expected.file.path) return false
        requireCurrent()
        val same = workspacePreviewMatches(expected, readPage)
        requireCurrent()
        return same
    }
}
