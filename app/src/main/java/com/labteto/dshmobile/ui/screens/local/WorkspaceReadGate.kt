package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.tools.LocalWorkspaceFilePreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal enum class LocalFilesMode { WORKSPACE, CONVERSATION }

internal data class WorkspaceReadRequest(
    val generation: Long,
    val mode: LocalFilesMode,
    val sessionId: String,
    val directory: String,
    val section: Int,
    val query: String,
)

/**
 * One UI-thread owner for first pages. A conversation is read once and filtered locally;
 * a workspace query, including clearing it, always addresses a separate owner snapshot.
 */
internal class WorkspaceReadGate {
    private var current: WorkspaceReadRequest? = null

    fun request(
        mode: LocalFilesMode,
        sessionId: String,
        directory: String,
        section: Int,
        query: String,
        force: Boolean = false,
    ): WorkspaceReadRequest {
        val previous = current
        val normalized = if (mode == LocalFilesMode.WORKSPACE) query.trim() else ""
        if (!force && previous != null && previous.mode == mode && previous.sessionId == sessionId &&
            previous.directory == directory && previous.section == section && previous.query == normalized
        ) return previous
        return WorkspaceReadRequest(
            (previous?.generation ?: 0L) + 1L, mode, sessionId, directory, section, normalized,
        ).also { current = it }
    }

    fun owns(request: WorkspaceReadRequest): Boolean = current === request

    suspend fun <T> read(
        request: WorkspaceReadRequest,
        load: suspend () -> T,
        success: (T) -> Unit,
        failure: (Exception) -> Unit,
        settled: () -> Unit,
    ) {
        if (!owns(request)) return
        try {
            val result = load()
            currentCoroutineContext().ensureActive()
            if (owns(request)) success(result)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (owns(request)) failure(error)
        } finally {
            if (owns(request)) settled()
        }
    }
}

internal fun workspaceCanTransferPreview(
    path: String?,
    preview: LocalWorkspaceFilePreview?,
    loading: Boolean,
    previewLoading: Boolean,
    error: String?,
): Boolean = path != null && path == preview?.file?.path && !loading && !previewLoading && error == null

/** Re-read only the visible bounded page; never spool a copy of a user's file for a UI check. */
internal suspend fun workspacePreviewMatches(
    expected: LocalWorkspaceFilePreview,
    loadPage: suspend (String, Long) -> LocalWorkspaceFilePreview,
): Boolean = loadPage(expected.file.path, expected.offset) == expected

internal fun workspaceChangeAffectsPreview(change: String, path: String): Boolean =
    change.isEmpty() || change == "." || change == path || path.startsWith("$change/")
