package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.files.LocalWorkspaceDirectoryEntry
import com.labteto.dshmobile.local.files.LocalWorkspaceDirectoryPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Only "所在目录" opts in. Each click may inspect three name pages from this folder, never
 * another subtree or the contents of a file. Ordinary scroll requests still load just one page.
 */
internal suspend fun WorkspaceReadGate.directoryWindow(
    request: WorkspaceReadRequest,
    offset: Int,
    anchor: String?,
    loadDirectoryPage: suspend (String, Int) -> LocalWorkspaceDirectoryPage,
): LocalWorkspaceDirectoryPage {
    require(request.mode == LocalFilesMode.WORKSPACE && request.section >= 0 && request.query.isEmpty())
    val target = anchor?.takeIf {
        isShareableWorkspacePath(it) && it.substringBeforeLast('/', "") == request.directory
    }
    val entries = mutableListOf<LocalWorkspaceDirectoryEntry>()
    var at = offset
    var remaining = LOCATION_PAGE_LIMIT
    suspend fun checkOwner() {
        currentCoroutineContext().ensureActive()
        if (!owns(request)) throw CancellationException("文件目录已切换")
    }
    checkOwner()
    while (true) {
        val page = try {
            loadDirectoryPage(request.directory.ifBlank { "." }, at)
        } catch (failure: Exception) {
            // A cancelled reader may surface an I/O exception instead of CancellationException.
            checkOwner()
            throw failure
        }
        checkOwner()
        val next = page.nextOffset
        require(next == null || next > at) { "目录页码已失效，请刷新" }
        if (target == null) return page
        entries.addAll(page.entries)
        remaining--
        if (next == null || remaining == 0 || page.entries.any { it.path == target && !it.isDirectory }) {
            return LocalWorkspaceDirectoryPage(entries, next)
        }
        at = next
    }
}

private const val LOCATION_PAGE_LIMIT = 3
