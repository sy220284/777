package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.tools.LocalWorkspaceFilePreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class WorkArtifactPreviewIssue { CHANGED, UNAVAILABLE }

internal data class WorkArtifactPreviewState(
    val preview: LocalWorkspaceFilePreview? = null,
    val target: WorkspacePreviewTarget? = null,
    val issue: WorkArtifactPreviewIssue? = null,
    val busy: Boolean = false,
) {
    val transferable get() = preview != null && target?.path == preview.file.path && issue == null && !busy
}

/** One visible Work message, one acknowledged preview. No file copies or publication on refresh. */
internal class WorkArtifactPreviewGate(
    private val path: String,
    knownChange: Boolean,
    private val owner: String? = null,
    private val origin: WorkspaceFileOrigin? = null,
    private val missingSource: Boolean = false,
    private val relocatedReadPath: suspend (String, String) -> String? = { _, _ -> null },
) {
    private val mutable = MutableStateFlow(WorkArtifactPreviewState(
        issue = WorkArtifactPreviewIssue.CHANGED.takeIf { knownChange },
    ))
    val state = mutable.asStateFlow()
    private var retired = false

    fun retire() {
        retired = true
        mutable.value = WorkArtifactPreviewState()
    }

    fun unavailable() {
        if (!retired) mutable.value = WorkArtifactPreviewState(issue = WorkArtifactPreviewIssue.UNAVAILABLE)
    }

    suspend fun read(load: suspend (String) -> LocalWorkspaceFilePreview) {
        if (retired || mutable.value.busy) return
        if (!isShareableWorkspacePath(path)) return unavailable()
        val reading = WorkArtifactPreviewState(busy = true)
        mutable.value = reading
        try {
            val target = WorkspacePreviewTarget.bind(path, owner, origin, relocatedReadPath)
            if (mutable.value !== reading || (missingSource && target.path == path)) return
            val loaded = target.first(load)
            if (mutable.value !== reading) return
            mutable.value = WorkArtifactPreviewState(preview = loaded, target = target)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The still-current read is closed in finally, including on cancellation.
        } finally {
            if (mutable.value === reading) unavailable()
        }
    }

    /** Check the exact displayed page after the tap, not just the name/last-modified metadata.
     * An old menu cannot operate on a re-read preview, a retired row or a different session. */
    suspend fun transfer(
        shown: WorkArtifactPreviewState,
        readPage: suspend (String, Long) -> LocalWorkspaceFilePreview,
        deliver: suspend (String) -> Unit,
    ) {
        if (retired || shown !== mutable.value || !shown.transferable || !isShareableWorkspacePath(path)) return
        val expected = shown.preview ?: return
        val target = shown.target ?: return
        val checking = shown.copy(busy = true)
        mutable.value = checking
        try {
            val unchanged = try {
                target.matches(expected, readPage)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (mutable.value === checking) unavailable()
                return
            }
            currentCoroutineContext().ensureActive()
            if (mutable.value !== checking) return
            if (!unchanged) {
                mutable.value = WorkArtifactPreviewState(issue = WorkArtifactPreviewIssue.CHANGED)
                return
            }
            deliver(target.path)
        } finally {
            if (mutable.value === checking) mutable.value = shown
        }
    }
}
