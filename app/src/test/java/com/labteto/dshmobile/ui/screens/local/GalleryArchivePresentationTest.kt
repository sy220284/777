package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.chat.PersonaGalleryEntry
import com.labteto.dshmobile.local.chat.PersonaGalleryStory
import com.labteto.dshmobile.local.chat.PersonaProfile
import com.labteto.dshmobile.uicontract.UiPersonaInspection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryArchivePresentationTest {
    private val profile = PersonaProfile(id = "same-profile", name = "秋白")
    private val entry = PersonaGalleryEntry("card", profile, updatedAt = 80L)

    @Test fun sourceLinkIsAbsentForImportedOrMergedHistoryWithoutOneReliableSource() {
        fun source(vararg ids: String) =
            PersonaGalleryStory(id = "story", sourceSessionIds = ids.toList()).archiveSourceId()
        assertNull(source())
        assertNull(source("", "  "))
        assertNull(source("a", "b"))
        assertEquals("a", source("a", "a", ""))
    }

    @Test fun staleOrForeignSuggestionsCannotBeAppliedToTheVisibleCard() {
        val result = UiPersonaInspection("card", 80L, emptyList(), emptyList())
        assertTrue(result.matchesArchive(entry))
        assertFalse(result.matchesArchive(entry.copy(id = "other")))
        assertFalse(result.matchesArchive(entry.copy(updatedAt = 81L)))
    }

    @Test fun diarySubjectsComeFromDistinctSavedCardsAndNotFromPersonaNames() {
        assertTrue(characterDiarySubjects(emptyList()).isEmpty())
        val other = entry.copy(id = "other")
        val subjects = characterDiarySubjects(listOf(entry, entry, other, entry.copy(id = " ")))
        assertEquals(listOf("gallery:card", "gallery:other"), subjects.map { it.key })
        assertEquals(listOf(profile.name, profile.name), subjects.map { it.name })
    }
}
