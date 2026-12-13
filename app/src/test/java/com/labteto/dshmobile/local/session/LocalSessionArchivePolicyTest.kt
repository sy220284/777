package com.labteto.dshmobile.local.session

import com.labteto.dshmobile.local.LocalUsageMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class LocalSessionArchivePolicyTest {
    @Test fun onlyLiveWorkCanEnterTheTurnRunnerEvenIfAnOldGroupHasNoMembers() {
        assertFalse(isArchivedRecord(LocalUsageMode.WORK, null))
        assertFalse(isArchivedRecord(LocalUsageMode.WORK, "SINGLE"))
        assertTrue(isArchivedRecord(LocalUsageMode.CHAT, null))
        assertTrue(isArchivedRecord(LocalUsageMode.CHAT, "SINGLE"))
        assertTrue(isArchivedRecord(LocalUsageMode.CHAT, "GROUP"))
        assertTrue(isArchivedRecord(LocalUsageMode.WORK, "GROUP"))
    }

    @Test fun unknownChatFactsRoundTripWithoutInvokingEitherEngine() {
        val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
        val group = json.parseToJsonElement("""{"mode":"GROUP","members":[],"future":{"pending":"keep"}}""").jsonObject
        val old = LocalHarnessSession(id = "old", usageMode = LocalUsageMode.CHAT, groupChatPayload = group)
        val loaded = json.decodeFromString(LocalHarnessSession.serializer(),
            json.encodeToString(LocalHarnessSession.serializer(), old))
        assertTrue(loaded.isArchivedRecord())
        val normalized = normalizeLocalSessionDomains(loaded, listOf(object : LocalSessionDomainCodec {
            override val id = "live-only"
            override fun normalizeLoaded(session: LocalHarnessSession): LocalHarnessSession =
                error("archive must not activate a live codec")
        }))
        assertEquals(group, normalized.groupChatPayload)
        val summary = projectLocalSessionSummary(normalized, emptyList())
        assertEquals("GROUP", summary.chatMode)
        assertEquals(0, summary.groupMemberCount)
        assertTrue(summary.isArchivedRecord())
        assertFalse(summary.blank)
    }

    @Test fun workAndFreshDraftRemainEligibleWhileOldDraftAndOldSnapshotStayIsolated() {
        assertTrue(canActivateSession(null, LocalUsageMode.WORK))
        assertTrue(canActivateSession(LocalHarnessSession(id = "live"), null))
        assertFalse(canActivateSession(null, LocalUsageMode.CHAT))
        assertFalse(canActivateSession(LocalHarnessSession(id = "old", usageMode = LocalUsageMode.CHAT),
            LocalUsageMode.WORK))
    }

    @Test fun oldSnapshotWithoutProjectedContentIsSearchableWithoutOpeningItsAttachment() {
        val row = LocalHarnessMessage("entry", "user", "", createdAt = 123L, blocks = listOf(
            LocalMessageBlock.Text("Reference"),
            LocalMessageBlock.File("legacy/path", "text/plain", "old.txt", 13L),
        ))
        assertEquals("Reference\nold.txt", row.archivedText())
        assertEquals("Original", row.copy(content = "Original").archivedText())
    }
}
