package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.presentation.LocalArtifactUiItem
import com.labteto.dshmobile.local.session.LocalConversationFiles
import com.labteto.dshmobile.local.tools.LocalWorkspaceFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ConversationFileLinkTest {
    private val file = LocalWorkspaceFile("out/report.md", 17L, 123L)
    private val listing = LocalConversationFiles(artifacts = listOf(file))

    @Test fun validLinksResolveThroughTheSourceSessionOnly() = runBlocking {
        val previews = mutableListOf<String>()
        val opener = ConversationFileLink("a", "/work/a",
            files = { assertEquals("a", it); listing }, receipts = { emptyList() })
        for (link in listOf("out/report.md", "./out/report.md", "/work/a/out/report.md")) {
            opener.resolve(link)?.let { previews.add(it.path) }
        }
        assertEquals(listOf(file.path, file.path, file.path), previews)
        for (path in listOf("/work/b/out/report.md", "/work/ab/out/report.md", ".adsh/config",
            "out/../out/report.md", "../out/report.md", "out\\report.md", "report.md", "out/other.md")) {
            assertNull(path, opener.resolve(path))
        }
    }

    @Test fun receiptIsBoundToTheExactRequestedPathAndOriginalVersion() = runBlocking {
        val item = LocalArtifactUiItem(file.path, "file", "call", 17L, versionAtCreation = "a".repeat(64))
        val opener = ConversationFileLink("a", "/work/a", { LocalConversationFiles() },
            { id -> assertEquals("a", id); listOf(item) })
        val origin = requireNotNull(opener.resolve(file.path)?.origin)
        assertEquals("a", origin.sessionId)
        assertEquals(17L, origin.artifactSequence)
        assertEquals("a".repeat(64), origin.versionAtSource)
        assertNull(opener.resolve("moved/report.md"))
    }

    @Test fun retiredVisitCannotCompleteALateReadOrReopenAnOldLink() = runBlocking {
        lateinit var opener: ConversationFileLink
        var reads = 0
        opener = ConversationFileLink("a", "/work/a",
            files = { reads++; opener.retire(); listing }, receipts = { emptyList() })
        assertNull(opener.resolve(file.path))
        assertNull(opener.resolve(file.path))
        assertEquals(1, reads)
    }
}
