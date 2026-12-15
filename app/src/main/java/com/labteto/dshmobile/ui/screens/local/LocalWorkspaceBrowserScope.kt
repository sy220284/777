package com.labteto.dshmobile.ui.screens.local

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import com.labteto.dshmobile.local.files.isSafeLocalArtifactPath

/** A bounded breadcrumb, not a second workspace. Only the visible level runs readers. */
internal data class WorkspaceBrowserFrame(
    val origin: LocalFilesMode,
    val conversationOpen: Boolean = false,
    val anchor: String? = null,
) {
    val mode get() = when {
        anchor != null -> LocalFilesMode.WORKSPACE
        conversationOpen -> LocalFilesMode.CONVERSATION
        else -> origin
    }
    val isEntry get() = !conversationOpen && anchor == null
    val directory get() = anchor?.substringBeforeLast('/', "").orEmpty()
    val section get() = when {
        anchor != null -> workspaceFolderSection(directory)
        mode == LocalFilesMode.CONVERSATION -> 1
        else -> -1
    }

    fun openConversation() = if (isEntry && mode == LocalFilesMode.WORKSPACE)
        copy(conversationOpen = true) else this

    fun locate(path: String) = if (anchor == null && isSafeLocalArtifactPath(path) && isShareableWorkspacePath(path))
        copy(anchor = path) else this

    fun returnsToSource(folder: String): Boolean = anchor != null && (
        folder == directory || directory.isNotEmpty() && !folder.startsWith("$directory/")
    )

    fun parent(): WorkspaceBrowserFrame? = when {
        anchor != null -> copy(anchor = null)
        conversationOpen -> copy(conversationOpen = false)
        else -> null
    }
}

internal fun workspaceFolderSection(folder: String): Int = when (folder.substringBefore('/')) {
    "任务" -> 0
    "交付成果" -> 1
    else -> 2
}

internal fun workspaceConversationMatch(path: String, query: String, names: Map<String, String>): Boolean =
    query.isBlank() || path.contains(query, ignoreCase = true) ||
        names[path]?.contains(query, ignoreCase = true) == true

/** A complete folder listing says nothing about items selected from global search elsewhere. */
internal fun retainedWorkspaceFiles(
    selected: List<String>,
    available: Set<String>,
    complete: Boolean,
    mode: LocalFilesMode,
    section: Int,
    directory: String,
): List<String> {
    if (mode == LocalFilesMode.CONVERSATION) return reconcileWorkspaceSelection(selected, available, complete)
    if (!complete || section < 0) return selected
    return selected.filter { it in available || it.substringBeforeLast('/', "") != directory }
}

/** Saveable inputs are not validated on Android restoration. Match every owner explicitly. */
internal data class WorkspaceBrowserOwner(
    val origin: LocalFilesMode,
    val sessionId: String,
    val workspacePath: String,
    val entryRequest: Int,
) {
    private val identity = listOf(origin.name, sessionId, workspacePath, entryRequest.toString())

    fun encode(frame: WorkspaceBrowserFrame) =
        identity + listOf(frame.conversationOpen.toString(), frame.anchor.orEmpty())

    fun restore(values: List<String>): WorkspaceBrowserFrame? {
        if (values.size != 6 || values.take(4) != identity) return null
        val start = WorkspaceBrowserFrame(origin)
        val source = if (values[4] == "true") start.openConversation() else start
        val restored = if (values[5].isEmpty()) source else source.locate(values[5])
        return restored.takeIf { encode(it) == values }
    }

    fun stateKey(frame: WorkspaceBrowserFrame) = encode(frame).joinToString("") { it.length.toString() + ":" + it }
}

@Composable
internal fun LocalWorkspaceBrowserScope(
    origin: LocalFilesMode,
    sessionId: String,
    workspacePath: String,
    entryRequest: Int,
    onDismiss: () -> Unit,
    content: @Composable (WorkspaceBrowserFrame, () -> Unit, (String) -> Unit, () -> Unit) -> Unit,
) {
    val owner = WorkspaceBrowserOwner(origin, sessionId, workspacePath, entryRequest)
    key(origin.name, sessionId, workspacePath, entryRequest) {
        val saver = listSaver<WorkspaceBrowserFrame, String>(save = { owner.encode(it) }, restore = owner::restore)
        var active by rememberSaveable(owner, stateSaver = saver) { mutableStateOf(WorkspaceBrowserFrame(origin)) }
        val holder = rememberSaveableStateHolder()
        val frame = active
        val stateKey = owner.stateKey(frame)
        holder.SaveableStateProvider(stateKey) {
            content(
                frame,
                { if (active == frame && sessionId.isNotBlank()) active = frame.openConversation() },
                { path -> if (active == frame) active = frame.locate(path) },
                {
                    if (active == frame) {
                        val parent = frame.parent()
                        if (parent == null) onDismiss() else {
                            holder.removeState(stateKey)
                            active = parent
                        }
                    }
                },
            )
        }
    }
}
