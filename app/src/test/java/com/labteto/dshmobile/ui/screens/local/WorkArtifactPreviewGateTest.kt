package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.files.LocalWorkspace
import com.labteto.dshmobile.local.tools.LocalWorkspaceFile
import com.labteto.dshmobile.local.tools.LocalWorkspaceFilePreview
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkArtifactPreviewGateTest {
    @get:Rule val temp = TemporaryFolder()
    private val path = "原稿.md"
    private val first = LocalWorkspaceFilePreview(LocalWorkspaceFile(path, 2, 10), "v1")
    private val second = first.copy(text = "v2")

    @Test fun oldAndNewBytesWithTheSamePathSizeAndTimeRequireANewReadAndANewTap() = runBlocking {
        val workspace = LocalWorkspace(temp.root)
        workspace.write(path, "v1")
        val localFile = temp.root.resolve(path)
        val oldStamp = localFile.lastModified()
        val gate = WorkArtifactPreviewGate(path, false)
        gate.read { workspace.preview(it) }
        val v1 = gate.state.value
        assertTrue(v1.transferable)
        localFile.writeText("v2")
        assertTrue(localFile.setLastModified(oldStamp))
        val delivered = mutableListOf<String>()
        suspend fun send(shown: WorkArtifactPreviewState) {
            gate.transfer(shown, { name, offset -> workspace.preview(name, offset = offset) }) {
                delivered += localFile.readText()
            }
        }
        send(v1)
        assertEquals(WorkArtifactPreviewIssue.CHANGED, gate.state.value.issue)
        assertNull(gate.state.value.preview)
        gate.read { workspace.preview(it) }
        send(v1)
        assertTrue(delivered.isEmpty())
        send(gate.state.value)
        assertEquals(listOf("v2"), delivered)
    }

    @Test fun knownChangeAndFailedRefreshStayBlockedUntilAnExplicitSuccessfulRead() = runBlocking {
        val gate = WorkArtifactPreviewGate(path, true)
        var deliveries = 0
        suspend fun save() = gate.transfer(gate.state.value, { _, _ -> second }) { deliveries++ }
        assertEquals(WorkArtifactPreviewIssue.CHANGED, gate.state.value.issue)
        save()
        gate.read { error("read failed") }
        assertEquals(WorkArtifactPreviewIssue.UNAVAILABLE, gate.state.value.issue)
        save()
        val pending = CompletableDeferred<LocalWorkspaceFilePreview>()
        val read = launch(start = CoroutineStart.UNDISPATCHED) { gate.read { pending.await() } }
        assertTrue(gate.state.value.busy)
        save()
        pending.complete(second)
        read.join()
        assertTrue(gate.state.value.transferable)
        assertEquals(0, deliveries)
        save()
        assertEquals(1, deliveries)
    }

    @Test fun failedTransferCheckRetiresThePreviewNotJustTheSingleAction() = runBlocking {
        val gate = WorkArtifactPreviewGate(path, false)
        gate.read { first }
        val original = gate.state.value
        gate.transfer(original, { _, _ -> error("preview unavailable") }) { error("no delivery") }
        assertEquals(WorkArtifactPreviewIssue.UNAVAILABLE, gate.state.value.issue)
        assertFalse(gate.state.value.transferable)
        gate.transfer(original, { _, _ -> error("no retry") }) { error("no delivery") }
        assertNull(gate.state.value.preview)
    }

    @Test fun aSecondTapAndAnOldSessionCannotPublishWhileTheFirstCheckIsRunning() = runBlocking {
        val gate = WorkArtifactPreviewGate(path, false)
        gate.read { first }
        val shown = gate.state.value
        var reads = 0
        var delivered = 0
        val page = CompletableDeferred<LocalWorkspaceFilePreview>()
        suspend fun deliver() = gate.transfer(shown, { _, _ -> reads++; page.await() }) { delivered++ }
        val pending = launch(start = CoroutineStart.UNDISPATCHED) { deliver() }
        assertFalse(gate.state.value.transferable)
        deliver()
        gate.retire()
        page.complete(first)
        pending.join()
        gate.read { second }
        deliver()
        assertFalse(gate.state.value.transferable)
        assertEquals(1, reads)
        assertEquals(0, delivered)
    }

    @Test fun wrongPathOffsetAndPrivateWorkspaceMetadataNeverBecomeTransferTargets() = runBlocking {
        val gate = WorkArtifactPreviewGate(path, false)
        gate.read { first.copy(file = first.file.copy(path = "另一份.md")) }
        assertFalse(gate.state.value.transferable)
        gate.read { first.copy(offset = 10) }
        assertFalse(gate.state.value.transferable)
        val internalFile = WorkArtifactPreviewGate(".adsh/config", false)
        internalFile.read { first.copy(file = first.file.copy(path = it)) }
        var attempts = 0
        internalFile.transfer(internalFile.state.value, { _, _ -> attempts++; first }) { attempts++ }
        assertEquals(0, attempts)
    }
}
