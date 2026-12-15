package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.attachment.inspectImportedAttachmentFile
import com.labteto.dshmobile.local.session.LocalMessageBlock
import com.labteto.dshmobile.local.session.LocalMessageMediaSource
import com.labteto.dshmobile.uicontract.InspectUiAttachmentCommand
import com.labteto.dshmobile.uicontract.UiAttachmentInspectionReceipt
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import java.nio.file.Files
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TranscriptAttachmentReaderTest {
    @get:Rule val temp = TemporaryFolder()
    private val owner = UiSessionIdentity("a", "first", 4L, null, null)

    @Test fun neverFollowAliasesOrAnUntrustedRelativePathInTheCurrentWorkspace() {
        val file = temp.newFile("private.txt")
        Files.createSymbolicLink(temp.root.resolve("alias.txt").toPath(), file.toPath())
        assertNull(resolveLocalTranscriptFile(temp.root.path, "alias.txt"))
        assertNull(resolveLocalTranscriptFile(temp.root.path, "other/../private.txt"))
        assertNull(resolveLocalTranscriptFile(temp.root.path, ".adsh/settings"))
        assertEquals(file.canonicalFile, resolveLocalTranscriptFile(temp.root.path, "private.txt"))
    }

    @Test fun evenSameLengthReplacementFailsTheFileOwnersDigestAndModelPathsAreNeverImports() = runBlocking {
        val text = "work draft"
        val sha = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val file = temp.newFolder(".dsh", "attachments").resolve("$sha.txt").apply { writeText(text) }
        val block = LocalMessageBlock.File(".dsh/attachments/$sha.txt", "text/plain", "draft.txt", file.length(), sha)
        val item = requireNotNull(block.importedAttachment())
        assertNull(block.copy(source = LocalMessageMediaSource.MODEL).importedAttachment())
        assertNull(block.copy(relativePath = "private.txt").importedAttachment())
        val inspect: suspend (InspectUiAttachmentCommand) -> UiAttachmentInspectionReceipt = { request ->
            assertEquals(owner, request.identity)
            inspectImportedAttachmentFile(temp.root, request.attachment)
        }
        val before = inspectAttachmentForReading(owner, item, temp.root.path, inspect)
        assertNotNull(before)
        assertEquals(text, before?.info?.preview)
        file.writeText("work spoof")
        assertEquals(item.bytes, file.length())
        assertNull(inspectAttachmentForReading(owner, item, temp.root.path, inspect))
    }
}
