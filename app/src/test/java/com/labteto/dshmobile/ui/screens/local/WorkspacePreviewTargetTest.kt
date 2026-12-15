package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.files.LocalWorkspace
import com.labteto.dshmobile.local.work.LocalWorkProjectCatalog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkspacePreviewTargetTest {
    @get:Rule val temp = TemporaryFolder()
    private val owner = "work-7"
    private val original = "source/record.txt"
    private val current = "archive/one/record.txt"
    private val origin = WorkspaceFileOrigin(owner, original, 12L, "write-12", "a".repeat(64))
    private val root by lazy { temp.newFolder("workspace") }
    private val workspace by lazy { LocalWorkspace(root) }

    private fun movedProject(): LocalWorkProjectCatalog {
        workspace.write(original, "这是当前工作区的文件内容")
        val db = temp.root.resolve("projects.json")
        val catalog = LocalWorkProjectCatalog(db, root, Json)
        val project = catalog.importExisting("案例", "source", initialSessionId = owner)
        root.resolve("archive").mkdirs()
        assertTrue(catalog.moveDirectory(project.id, "source", "archive/one"))
        return LocalWorkProjectCatalog(db, root, Json)
    }

    private fun card(catalog: LocalWorkProjectCatalog, session: String = owner) =
        WorkArtifactPreviewGate(original, false, session, origin, missingSource = true) { id, path ->
            catalog.relocatedReadPath(id, path)
        }

    @Test fun catalogApprovedMoveOpensPagesAndDeliversOnlyTheRealPathWithoutChangingHistory() = runBlocking {
        val catalog = movedProject()
        assertEquals(current, catalog.relocatedReadPath(owner, original))
        val target = WorkspacePreviewTarget.bind(original, owner, origin, catalog::relocatedReadPath)
        val first = target.first { workspace.preview(it, maxBytes = 6) }
        val page = target.page(requireNotNull(first.nextOffset)) { path, offset -> workspace.preview(path, 6, offset) }
        assertEquals("当前", page.text)
        assertEquals(current, page.file.path)
        assertTrue(target.matches(page) { path, offset -> workspace.preview(path, 6, offset) })
        val gate = card(catalog)
        gate.read { requested -> workspace.preview(catalog.relocatedReadPath(owner, requested) ?: requested) }
        assertEquals(current, gate.state.value.preview?.file?.path)
        val delivered = mutableListOf<String>()
        gate.transfer(gate.state.value, { path, offset -> workspace.preview(path, offset = offset) }) { delivered += it }
        assertEquals(listOf(current), delivered)
        assertEquals(original, target.source)
        assertEquals(original, origin.path)
        assertEquals("a".repeat(64), workspacePreviewVersion(owner, original, origin, mapOf(current to "b".repeat(64))))
        assertFalse(root.resolve(original).exists())
    }

    @Test fun wrongSessionOrMissingAssociationNeverLoadsTheOtherSessionsTarget() = runBlocking {
        val catalog = movedProject()
        var reads = 0
        val wrong = card(catalog, "work-8")
        wrong.read { reads++; workspace.preview(current) }
        assertNull(wrong.state.value.preview)
        assertTrue(catalog.assign(setOf(owner), null))
        val expired = card(catalog)
        expired.read { reads++; workspace.preview(current) }
        assertFalse(expired.state.value.transferable)
        assertEquals(0, reads)
        val unconfirmed = WorkspacePreviewTarget.bind(original, owner, origin, catalog::relocatedReadPath)
        assertTrue(runCatching { unconfirmed.first { workspace.preview(current) } }.isFailure)
    }

    @Test fun detachDuringTheReadRevokesPreviewAndNoStalePageCanBeTransferred() = runBlocking {
        val catalog = movedProject()
        val pending = CompletableDeferred<Unit>()
        val loading = card(catalog)
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            loading.read { path -> pending.await(); workspace.preview(path) }
        }
        val active = card(catalog)
        active.read { workspace.preview(it) }
        val shown = active.state.value
        assertTrue(shown.transferable)
        val target = requireNotNull(shown.target)
        val check = launch(start = CoroutineStart.UNDISPATCHED) {
            active.transfer(shown, { path, _ -> pending.await(); workspace.preview(path) }) {
                error("已失效的映射不能导出")
            }
        }
        assertTrue(catalog.assign(setOf(owner), null))
        pending.complete(Unit)
        job.join()
        check.join()
        assertFalse(active.state.value.transferable)
        assertNull(loading.state.value.preview)
        var pageReads = 0
        assertTrue(runCatching { target.page(0) { path, _ -> pageReads++; workspace.preview(path) } }.isFailure)
        assertEquals(0, pageReads)
    }

    @Test fun recreatedOriginalInvalidatesPreviouslyResolvedTargetAndWinsOnExplicitRetry() = runBlocking {
        val catalog = movedProject()
        val target = WorkspacePreviewTarget.bind(original, owner, origin, catalog::relocatedReadPath)
        val shown = target.first { workspace.preview(it) }
        workspace.write(original, "同名新文件")
        assertTrue(runCatching { target.matches(shown) { path, _ -> workspace.preview(path) } }.isFailure)
        val retry = WorkspacePreviewTarget.bind(original, owner, origin, catalog::relocatedReadPath)
        assertEquals(original, retry.path)
        assertEquals("同名新文件", retry.first { workspace.preview(it) }.text)
    }

    @Test fun ordinaryRowsNeverBorrowARelocationAndInvalidMappingsCannotReachIO() = runBlocking {
        val catalog = movedProject()
        val ordinary = WorkspacePreviewTarget.bind(original, owner, null) { _, _ -> error("no origin") }
        assertEquals(original, ordinary.path)
        assertTrue(runCatching { ordinary.first { workspace.preview(current) } }.isFailure)
        for (path in listOf("../escape", "/absolute", ".adsh/config", "bad:alias")) {
            assertTrue(runCatching { WorkspacePreviewTarget.bind(original, owner, origin) { _, _ -> path } }.isFailure)
        }
        val wrongPath = card(catalog)
        workspace.write("other.txt", "wrong")
        wrongPath.read { workspace.preview("other.txt") }
        assertFalse(wrongPath.state.value.transferable)
    }
}
