package com.labteto.dshmobile.local.session

import com.labteto.dshmobile.local.LocalUsageMode
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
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

    @Test fun diaryAnchorSelectsOnlyTheExactOldSnapshotRowOrExplicitlyReturnsMissing() = runTest {
        val rows = List(150) { LocalHarnessMessage("m$it", "assistant", "消息 $it", createdAt = it.toLong()) }
        val group = Json.parseToJsonElement("""{"mode":"GROUP"}""").jsonObject
        val record = LocalHarnessSession(id = "old", usageMode = LocalUsageMode.CHAT,
            groupChatPayload = group, messages = rows)
        val page = record.readArchiveRows(null, "", "m9", "copy", 1L) { error("snapshot only") }
        assertEquals(listOf(rows[9]), page.messages)
        assertNull(page.next)
        val missing = record.readArchiveRows(null, "", "gone", "copy", 1L) { error("snapshot only") }
        assertTrue(missing.messages.isEmpty())
        assertNull(missing.next)
        val latest = record.readArchiveRows(null, "", null, "copy", 1L) { error("snapshot only") }
        assertEquals(rows.takeLast(64), latest.messages)
        assertNotNull(latest.next)
    }

    @Test fun diaryAnchorReadsOnlyAsFarAsTheMatchingEventAndRejectsAStuckCursor() = runTest {
        val record = LocalHarnessSession(id = "old", usageMode = LocalUsageMode.CHAT)
        val source = LocalHarnessMessage("source", "assistant", "旧消息", createdAt = 1L)
        val recent = source.copy(id = "other", content = "近况")
        val older = LocalTranscriptPageCursor(beforeSequenceExclusive = 7L)
        var pages = 0
        val found = record.readArchiveRows(null, "", "source", "epoch", 1L) { cursor ->
            pages++
            if (cursor == null) LocalTranscriptPage(listOf(recent), older)
            else LocalTranscriptPage(listOf(source), older.copy(beforeSequenceExclusive = 4L))
        }
        assertEquals(listOf(source), found.messages)
        assertNull(found.next)
        assertEquals(2, pages)
        var attempts = 0
        val failure = runCatching {
            record.readArchiveRows(null, "", "missing", "epoch", 1L) {
                check(++attempts <= 2)
                LocalTranscriptPage(listOf(recent), older)
            }
        }
        assertTrue(failure.exceptionOrNull() is IllegalStateException)
        assertEquals(2, attempts)
    }

    @Test fun closingTheDiarySourceStopsReadingAtThePageBoundary() = runTest {
        val record = LocalHarnessSession(id = "old", usageMode = LocalUsageMode.CHAT)
        var pages = 0
        val search = launch {
            val owner = coroutineContext.job
            record.readArchiveRows(null, "", "missing", "epoch", 1L) {
                pages++
                owner.cancel()
                LocalTranscriptPage(emptyList(), LocalTranscriptPageCursor(beforeSequenceExclusive = 1L))
            }
        }
        search.join()
        assertTrue(search.isCancelled)
        assertEquals(1, pages)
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
