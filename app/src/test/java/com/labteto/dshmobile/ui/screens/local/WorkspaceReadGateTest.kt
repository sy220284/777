package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.tools.LocalWorkspaceFile
import com.labteto.dshmobile.local.tools.LocalWorkspaceFilePreview
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceReadGateTest {
    @Test fun localTypingDoesNotInvalidateAnInFlightConversationSnapshot() = runBlocking {
        val gate = WorkspaceReadGate()
        val local = gate.request(LocalFilesMode.CONVERSATION, "session", "", -1, "")
        val result = CompletableDeferred<String>()
        val events = mutableListOf<String>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.read(local, { result.await() }, { events += it }, { throw it }, { events += "settled" })
        }
        assertSame(local, gate.request(LocalFilesMode.CONVERSATION, "session", "", -1, "原稿"))
        assertSame(local, gate.request(LocalFilesMode.CONVERSATION, "session", "", -1, ""))
        result.complete("snapshot")
        job.join()
        assertEquals(listOf("snapshot", "settled"), events)
        assertNotSame(local, gate.request(LocalFilesMode.CONVERSATION, "other", "", -1, ""))
    }

    @Test fun clearingBeforeTheFirstSearchCompletesRejectsTheOldFolderAndTheLateFailure() = runBlocking {
        val gate = WorkspaceReadGate()
        fun request(query: String) = gate.request(LocalFilesMode.WORKSPACE, "s", "任务", 0, query)
        val events = mutableListOf<String>()
        val first = CompletableDeferred<String>()
        val late = CompletableDeferred<String>()
        fun read(ticket: WorkspaceReadRequest, source: CompletableDeferred<String>) =
            launch(start = CoroutineStart.UNDISPATCHED) {
                gate.read(ticket, { source.await() }, { events += it },
                    { events += "failed" }, { events += "settled" })
            }
        val directory = request("")
        val original = read(directory, first)
        val query = request("项目")
        assertSame(query, request(" 项目 "))
        val search = read(query, late)
        val cleared = request("")
        assertNotSame(directory, cleared)
        read(cleared, CompletableDeferred("current folder")).join()
        late.completeExceptionally(IllegalStateException("expired page"))
        first.complete("old folder")
        original.join()
        search.join()
        assertEquals(listOf("current folder", "settled"), events)
    }

    @Test fun duplicateQueryGetsANewGenerationAfterBackAndExplicitRefresh() = runBlocking {
        val gate = WorkspaceReadGate()
        fun search(query: String, force: Boolean = false) =
            gate.request(LocalFilesMode.WORKSPACE, "s", "报告", 2, query, force)
        val old = search("same")
        search("")
        val current = search("same")
        assertNotSame(old, current)
        val fresh = search("same", force = true)
        assertNotSame(current, fresh)
        val events = mutableListOf<String>()
        gate.read(old, { error("stale search must not begin") }, { events += "old" },
            { events += "failure" }, { events += "done" })
        gate.read(fresh, { error("source unavailable") }, { events += "stale" },
            { events += it.message.orEmpty() }, { events += "done" })
        assertEquals(listOf("source unavailable", "done"), events)
    }

    @Test fun cancellationSettlesOnlyTheOwningGeneration() = runBlocking {
        val gate = WorkspaceReadGate()
        val ticket = gate.request(LocalFilesMode.WORKSPACE, "s", "", -1, "one")
        var finished = false
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.read(ticket, { CompletableDeferred<Unit>().await() }, { error("stale") },
                { throw it }, { finished = true })
        }
        job.cancelAndJoin()
        assertTrue(finished)
        assertTrue(job.isCancelled)
    }

    private val preview = LocalWorkspaceFilePreview(
        LocalWorkspaceFile("task/result.md", 7L, 8L), "v1", offset = 3L,
    )

    @Test fun visiblePageMustStillMatchBeforeSharingOrExporting() = runBlocking {
        val reads = mutableListOf<Pair<String, Long>>()
        suspend fun verify(current: LocalWorkspaceFilePreview): Boolean =
            workspacePreviewMatches(preview) { path, offset -> reads += path to offset; current }
        assertTrue(verify(preview))
        assertFalse(verify(preview.copy(text = "v2")))
        assertFalse(verify(preview.copy(offset = 0)))
        assertFalse(verify(preview.copy(file = preview.file.copy(modifiedAt = 9))))
        assertFalse(verify(preview.copy(file = preview.file.copy(path = "task/other.md"))))
        assertEquals(List(5) { preview.file.path to preview.offset }, reads)
    }

    @Test fun failedOrPendingPreviewNeverAllowsExport() {
        fun allowed(loading: Boolean = false, paging: Boolean = false, failure: String? = null,
            path: String? = preview.file.path) = workspaceCanTransferPreview(
            path, preview, loading, paging, failure)
        assertTrue(allowed())
        assertFalse(allowed(loading = true))
        assertFalse(allowed(paging = true))
        assertFalse(allowed(failure = "换版"))
        assertFalse(allowed(path = null))
        assertFalse(allowed(path = "task/other.md"))
        assertTrue(workspaceChangeAffectsPreview("task", preview.file.path))
        assertTrue(workspaceChangeAffectsPreview(preview.file.path, preview.file.path))
        assertFalse(workspaceChangeAffectsPreview("task2", preview.file.path))
    }
}
