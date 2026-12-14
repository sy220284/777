package com.labteto.dshmobile.local.chat

import com.labteto.dshmobile.uicontract.ExportPersonaDocumentCommand
import com.labteto.dshmobile.uicontract.ImportPersonaDocumentCommand
import com.labteto.dshmobile.uicontract.UiPersonaExportReceipt
import com.labteto.dshmobile.uicontract.UiPersonaImportReceipt
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalPersonaTransferOwnerTest {
    @get:Rule val temporary = TemporaryFolder()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val profile = PersonaProfile(name = "小苗", coreIdentity = "花艺师，记录季节变化")
    private fun gallery() = ChatPersonaGalleryStore(File(temporary.root, "gallery.json"), json)
    private fun diary() = ChatDiaryStore(File(temporary.root, "diary"), json)
    private fun archive(): ImportPersonaDocumentCommand {
        val entry = PersonaGalleryEntry("source", profile, updatedAt = 10)
        val note = ChatDiaryEntry("note", "gallery:source", profile.name, "春天一起挑了一束花",
            sources = listOf(ChatDiarySourceRef("old", "old-u", "old-a")), createdAt = 1, updatedAt = 1)
        val encoded = PersonaTransferDocuments.encode(json, entry, PersonaTransferFormat.JSON, listOf(note))
        return ImportPersonaDocumentCommand(encoded.bytes, "test.persona.json", "application/json")
    }

    @Test fun shareReturnsTheStoredIdWithoutCreatingAStoryOrDiary() = runBlocking {
        val source = ChatPersonaGalleryStore(File(temporary.newFolder(), "source.json"), json)
        val saved = source.save(profile, "", emptyList(), ChatCharacterState(), "").entry
        val bytes = source.exportPersona(saved.id).toByteArray()
        val owner = LocalPersonaTransferOwner(diary(), gallery())
        val receipt = owner.import(ImportPersonaDocumentCommand(bytes, "sample.json", "application/json"))
            as UiPersonaImportReceipt.Imported
        val entry = gallery().list().single()
        assertEquals(receipt.galleryId, entry.id)
        assertEquals(profile.name, entry.persona.name)
        assertTrue(entry.stories.isEmpty())
        assertTrue(diary().listForTransfer("gallery:" + receipt.galleryId).isEmpty())
    }

    @Test fun archiveAndAllExportFormatsUseOneGalleryIdAndStripDeviceLinks() = runBlocking {
        val owner = LocalPersonaTransferOwner(diary(), gallery())
        val id = (owner.import(archive()) as UiPersonaImportReceipt.Imported).galleryId
        assertEquals(id, gallery().list().single().id)
        assertTrue(diary().listForTransfer("gallery:" + id).single().sources.isEmpty())
        for (format in listOf(PersonaTransferFormat.JSON, PersonaTransferFormat.MARKDOWN, PersonaTransferFormat.WORD)) {
            val receipt = owner.export(ExportPersonaDocumentCommand(id, format)) as UiPersonaExportReceipt.Ready
            val target = temporary.newFile("sample." + format.extension)
            target.writeBytes(receipt.document.bytes)
            val payload = PersonaTransferDocuments.decodeToCanonicalJson(target.readBytes(), target.name, format.mimeType)
            val decoded = PersonaTransferDocuments.decodeArchive(json, payload)
            assertEquals(profile.name, decoded.entry.persona.name)
            assertEquals("春天一起挑了一束花", decoded.diaryEntries.single().event)
            assertTrue(decoded.diaryEntries.single().sources.isEmpty())
        }
        assertTrue(owner.export(ExportPersonaDocumentCommand("missing", PersonaTransferFormat.JSON))
            is UiPersonaExportReceipt.Failed)
    }

    @Test fun diaryFailurePreventsTheGalleryCommitAndLeavesTheExistingFileUntouched() = runBlocking {
        val existing = gallery().save(profile.copy(name = "一朵"), "", emptyList(), ChatCharacterState(), "").entry
        val diaryPath = temporary.newFile("diary").apply { writeText("unavailable") }
        val owner = LocalPersonaTransferOwner(diary(), gallery())
        assertTrue(owner.import(archive()) is UiPersonaImportReceipt.Failed)
        assertEquals("unavailable", diaryPath.readText())
        assertEquals(existing.id, gallery().list().single().id)
    }
}
