package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.tools.LocalWorkspaceFile
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReadOnlyResourceTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun noAliasOrReplacedVersionMayBeOpenedByTheNativeReader() {
        val file = temp.newFile("notes.docx").apply { writeText("example") }
        val record = LocalWorkspaceFile(file.name, file.length(), file.lastModified())
        val resource = ReadOnlyResource(temp.root.path, record)
        assertEquals(file.canonicalFile, resource.verifiedFile())
        Files.createSymbolicLink(temp.root.resolve("alias.docx").toPath(), file.toPath())
        for (path in listOf("alias.docx", "../notes.docx", ".adsh/notes.docx", "/notes.docx")) {
            assertThrows(IllegalArgumentException::class.java) {
                resource.copy(expected = record.copy(path = path)).verifiedFile()
            }
        }
        file.writeText("updated version")
        assertThrows(IllegalArgumentException::class.java) { resource.verifiedFile() }
        assertEquals("updated version", file.readText())
    }

    @Test fun complexDocumentsMayUseAnExplicitViewerButExecutablesNeverDispatch() {
        assertTrue(offersWorkspaceViewer("nested/Book.DOCX"))
        assertTrue(offersWorkspaceViewer("slides.pdf"))
        assertFalse(offersWorkspaceViewer("run.apk"))
        assertFalse(offersWorkspaceViewer("page.html"))
        assertFalse(offersWorkspaceViewer("../book.docx"))
        assertFalse(offersWorkspaceViewer(".adsh/book.pdf"))
        assertFalse(offersWorkspaceViewer("archive.zip.exe"))
    }

    @Test fun cancellingConsumesAReviewAndOneApprovalCannotBeReplayedEvenFromInsideTheCallback() {
        var opened = 0
        val cancelled = ExternalViewerConsent { opened++ }
        cancelled.cancel()
        cancelled.confirm()
        assertEquals(0, opened)
        lateinit var confirmed: ExternalViewerConsent
        confirmed = ExternalViewerConsent { opened++; confirmed.confirm() }
        confirmed.confirm()
        confirmed.confirm()
        assertEquals(1, opened)
    }
}
