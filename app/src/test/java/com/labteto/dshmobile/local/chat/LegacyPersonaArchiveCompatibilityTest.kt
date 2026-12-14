package com.labteto.dshmobile.local.chat

import java.io.File
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The archived document codecs must work without the retired UI, owner, or dependency graph. */
class LegacyPersonaArchiveCompatibilityTest {
    @get:Rule val temporary = TemporaryFolder()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val profile = PersonaProfile(name = "小苗", coreIdentity = "花艺师，记录季节变化")
    private fun gallery() = ChatPersonaGalleryStore(File(temporary.root, "gallery.json"), json)
    private fun diary() = ChatDiaryStore(File(temporary.root, "diary"), json)
    private fun archive(): ByteArray {
        val entry = PersonaGalleryEntry("source", profile, updatedAt = 10)
        val note = ChatDiaryEntry("note", "gallery:source", profile.name, "春天一起挑了一束花",
            sources = listOf(ChatDiarySourceRef("old", "old-u", "old-a")), createdAt = 1, updatedAt = 1)
        val encoded = PersonaTransferDocuments.encode(json, entry, PersonaTransferFormat.JSON, listOf(note))
        return encoded.bytes
    }

    private fun restore(bytes: ByteArray): PersonaGalleryEntry {
        val store = gallery()
        val prepared = store.preparePersonaDocumentImport(bytes, "test.persona.json", "application/json")
        return when (prepared) {
            is PersonaGalleryPreparedImport.Share -> store.commitPersonaDocumentImport(prepared)
            is PersonaGalleryPreparedImport.Archive -> diary().importForTransfer(
                "gallery:" + prepared.entry.id, prepared.entry.persona.name, prepared.diaryEntries,
            ) { store.commitPersonaDocumentImport(prepared) }
        }
    }

    @Test fun startupDoesNotCreateOrClearLegacyFiles() {
        val root = temporary.newFolder("existing")
        val documents = File(root, "local-harness/chat").apply { mkdirs() }
        val originals = listOf("personas-v4.json", "persona-gallery-v6.json", "persona-gallery-v6.json.bak")
        originals.forEach { name -> File(documents, name).writeText("unchanged:$name") }
        val persistence = LocalChatPersistence(root, json)
        val journal = File(root, "local-harness/chat-diary")
        assertTrue(!journal.exists())
        assertEquals(0, persistence.diaryStore.detachSourceSessions(setOf("missing")))
        originals.forEach { name -> assertEquals("unchanged:$name", File(documents, name).readText()) }
    }

    @Test fun shareReturnsTheStoredIdWithoutCreatingAStoryOrDiary() {
        val source = ChatPersonaGalleryStore(File(temporary.newFolder(), "source.json"), json)
        val saved = source.save(profile, "", emptyList(), ChatCharacterState(), "").entry
        val bytes = source.exportPersona(saved.id).toByteArray()
        val restored = restore(bytes)
        val entry = gallery().list().single()
        assertEquals(restored.id, entry.id)
        assertEquals(profile.name, entry.persona.name)
        assertTrue(entry.stories.isEmpty())
        assertTrue(diary().listForTransfer("gallery:" + restored.id).isEmpty())
    }

    @Test fun archiveAndAllExportFormatsUseOneGalleryIdAndStripDeviceLinks() {
        val id = restore(archive()).id
        assertEquals(id, gallery().list().single().id)
        assertTrue(diary().listForTransfer("gallery:" + id).single().sources.isEmpty())
        for (format in listOf(PersonaTransferFormat.JSON, PersonaTransferFormat.MARKDOWN, PersonaTransferFormat.WORD)) {
            val document = gallery().exportPersonaDocument(id, format, diary().listForTransfer("gallery:" + id))
            val target = temporary.newFile("sample." + format.extension)
            target.writeBytes(document.bytes)
            val payload = PersonaTransferDocuments.decodeToCanonicalJson(target.readBytes(), target.name, format.mimeType)
            val decoded = PersonaTransferDocuments.decodeArchive(json, payload)
            assertEquals(profile.name, decoded.entry.persona.name)
            assertEquals("春天一起挑了一束花", decoded.diaryEntries.single().event)
            assertTrue(decoded.diaryEntries.single().sources.isEmpty())
        }
        assertTrue(runCatching {
            gallery().exportPersonaDocument("missing", PersonaTransferFormat.JSON, emptyList())
        }.isFailure)
    }

    @Test fun diaryFailurePreventsTheGalleryCommitAndLeavesTheExistingFileUntouched() {
        val existing = gallery().save(profile.copy(name = "一朵"), "", emptyList(), ChatCharacterState(), "").entry
        val diaryPath = temporary.newFile("diary").apply { writeText("unavailable") }
        val bytes = archive()
        val original = File(temporary.root, "gallery.json").readBytes()
        assertTrue(runCatching { restore(bytes) }.isFailure)
        assertTrue(original.contentEquals(File(temporary.root, "gallery.json").readBytes()))
        assertEquals("unavailable", diaryPath.readText())
        assertEquals(existing.id, gallery().list().single().id)
    }
}
