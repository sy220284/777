package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.files.LocalWorkspace
import com.labteto.dshmobile.local.files.LocalWorkspaceDirectoryEntry
import com.labteto.dshmobile.local.files.LocalWorkspaceDirectoryPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkspaceDirectoryLocationTest {
    @get:Rule val temp = TemporaryFolder()
    private val gate = WorkspaceReadGate()
    private val request = gate.request(LocalFilesMode.WORKSPACE, "s", "目录", 2, "")
    private val target = "目录/100.txt"
    private fun item(path: String, directory: Boolean = false) = LocalWorkspaceDirectoryEntry(path, directory, 1, 1)

    @Test fun secondPageIsReachedOnlyByAnExplicitLocationInThisFolder() = runBlocking {
        val workspace = LocalWorkspace(temp.root)
        val folder = temp.newFolder("目录")
        repeat(205) { folder.resolve(it.toString().padStart(3, '0') + ".txt").writeText("x") }
        val offsets = mutableListOf<Int>()
        suspend fun read(anchor: String?) = gate.directoryWindow(request, 0, anchor) { parent, offset ->
            assertEquals("目录", parent)
            offsets += offset
            workspace.directoryPage(parent, offset)
        }
        assertEquals(96, read(null).entries.size)
        assertEquals(96, read("另一目录/100.txt").entries.size)
        assertEquals(96, read("目录/001.txt").entries.size)
        assertEquals(listOf(0, 0, 0), offsets)
        offsets.clear()
        val located = read(target)
        assertEquals(listOf(0, 96), offsets)
        assertEquals(192, located.nextOffset)
        assertEquals(target, located.entries[100].path)
    }

    @Test fun boundedWindowStopsWithoutAFalseMatchAndResumesAtTheExactCursor() = runBlocking {
        val offsets = mutableListOf<Int>()
        suspend fun read(from: Int) = gate.directoryWindow(request, from, target) { _, offset ->
            offsets += offset
            when (offset) {
                0 -> LocalWorkspaceDirectoryPage(listOf(item(target, directory = true)), 10)
                10 -> LocalWorkspaceDirectoryPage(emptyList(), 17)
                17 -> LocalWorkspaceDirectoryPage(listOf(item("目录/99.txt")), 23)
                23 -> LocalWorkspaceDirectoryPage(listOf(item(target)), 25)
                else -> error("must not run beyond the requested window")
            }
        }
        val first = read(0)
        assertEquals(listOf(0, 10, 17), offsets)
        assertFalse(first.entries.any { it.path == target && !it.isDirectory })
        assertEquals(23, first.nextOffset)
        val last = read(checkNotNull(first.nextOffset))
        assertEquals(listOf(0, 10, 17, 23), offsets)
        assertEquals(target, last.entries.single().path)
        assertEquals(25, last.nextOffset)
    }

    @Test fun aDifferentFolderOrSessionCancelsThePendingWindowBeforeAnotherPageOrAnyPublication() = runBlocking {
        for ((owner, folder) in listOf("s" to "新目录", "new" to "目录", "s" to "目录")) {
            val old = gate.request(LocalFilesMode.WORKSPACE, "s", "目录", 2, "", force = true)
            val slow = CompletableDeferred<Unit>()
            val reads = mutableListOf<Int>()
            val visible = mutableListOf<String>()
            val pending = launch(start = CoroutineStart.UNDISPATCHED) {
                gate.read(old, {
                    gate.directoryWindow(old, 0, target) { _, offset ->
                        reads += offset
                        if (offset == 1) slow.await()
                        LocalWorkspaceDirectoryPage(emptyList(), offset + 1)
                    }
                }, { visible += "old" }, { visible += "error" }, { visible += "settled" })
            }
            val current = gate.request(LocalFilesMode.WORKSPACE, owner, folder, 2, "", force = true)
            slow.complete(Unit)
            pending.join()
            assertTrue(gate.owns(current))
            assertTrue(pending.isCancelled)
            assertEquals(listOf(0, 1), reads)
            assertTrue(visible.isEmpty())
        }
    }

    @Test fun leavingTheBrowserCancelsEvenANonCooperativeReader() = runBlocking {
        val slow = CompletableDeferred<Unit>()
        val offsets = mutableListOf<Int>()
        val pending = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.directoryWindow(request, 0, target) { _, offset ->
                offsets += offset
                withContext(NonCancellable) { slow.await() }
                LocalWorkspaceDirectoryPage(emptyList(), 1)
            }
        }
        pending.cancel()
        slow.complete(Unit)
        pending.join()
        assertTrue(pending.isCancelled)
        assertEquals(listOf(0), offsets)
    }

    @Test fun cancelledReadCannotSurfaceALateIoFailureOnTheNewScreen() = runBlocking {
        val slow = CompletableDeferred<Unit>()
        val observed = CompletableDeferred<Throwable?>()
        val pending = launch(start = CoroutineStart.UNDISPATCHED) {
            observed.complete(runCatching {
                gate.directoryWindow(request, 0, target) { _, _ ->
                    withContext(NonCancellable) {
                        slow.await()
                        throw java.io.IOException("old page failed")
                    }
                }
            }.exceptionOrNull())
        }
        pending.cancel()
        slow.complete(Unit)
        pending.join()
        assertTrue(observed.await() is CancellationException)
    }

    @Test fun staleCursorAndReadFailureAreNotReportedAsMissingOrLocated() {
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                gate.directoryWindow(request, 96, target) { _, _ ->
                    LocalWorkspaceDirectoryPage(emptyList(), 96)
                }
            }
        }
        val failure = assertThrows(IllegalStateException::class.java) {
            runBlocking {
                gate.directoryWindow(request, 96, target) { _, offset ->
                    if (offset == 101) error("读取已中断")
                    LocalWorkspaceDirectoryPage(emptyList(), 101)
                }
            }
        }
        assertEquals("读取已中断", failure.message)
        val exhausted = runBlocking {
            gate.directoryWindow(request, 96, target) { _, _ -> LocalWorkspaceDirectoryPage(emptyList(), null) }
        }
        assertNull(exhausted.nextOffset)
        assertTrue(exhausted.entries.isEmpty())
    }
}
