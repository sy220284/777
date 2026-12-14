package com.labteto.dshmobile.local.session

import com.labteto.dshmobile.local.LocalUsageMode
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalSessionDomainCodecBehaviorTest {
    @Serializable
    private data class Payload(val value: String)

    @Test
    fun domainJsonRoundTripsTypedPayload() {
        val encoded = encodeLocalSessionDomain(Payload("ok"))
        val decoded = decodeLocalSessionDomain<Payload>(encoded)

        assertEquals(Payload("ok"), decoded)
    }

    @Test
    fun normalizationRunsInRegistrationOrder() {
        val first = codec(
            id = "first",
            normalize = { it.copy(title = it.title + "-first") },
        )
        val second = codec(
            id = "second",
            normalize = { it.copy(title = it.title + "-second") },
        )

        val normalized = normalizeLocalSessionDomains(
            LocalHarnessSession(id = "s", title = "base"),
            listOf(first, second),
        )

        assertEquals("base-first-second", normalized.title)
    }

    @Test
    fun summaryUsesNormalizedSessionAndProjectsThroughEveryCodec() {
        val longPreview = "  hello   world  " + "x".repeat(80)
        val normalize = codec(
            id = "normalize",
            normalize = { it.copy(title = "normalized") },
            project = { normalized, summary ->
                assertEquals("normalized", normalized.title)
                assertEquals("project-1", summary.projectId)
                summary.copy(projectId = "${summary.projectId}-first")
            },
        )
        val project = codec(
            id = "project",
            project = { normalized, summary ->
                assertEquals("normalized", normalized.title)
                summary.copy(projectId = "${summary.projectId}-second")
            },
        )
        val session = LocalHarnessSession(
            id = "session-1",
            title = "old",
            updatedAt = 42L,
            usageMode = LocalUsageMode.WORK,
            projectId = "project-1",
            lineageId = "",
            transcriptIndex = LocalTranscriptRuntimeIndex(
                totalMessageCount = 1L,
                latestUserContent = longPreview,
            ),
        )

        val summary = projectLocalSessionSummary(session, listOf(normalize, project))

        assertEquals("session-1", summary.id)
        assertEquals("normalized", summary.title)
        assertEquals(42L, summary.updatedAt)
        assertEquals(LocalUsageMode.WORK, summary.usageMode)
        assertFalse(summary.blank)
        assertFalse(summary.isArchivedRecord())
        assertEquals("project-1-first-second", summary.projectId)
        assertEquals("session-1", summary.lineageId)
        assertEquals(73, requireNotNull(summary.summaryPreview).length)
        assertTrue(summary.summaryPreview!!.endsWith("…"))
        assertFalse(summary.summaryPreview!!.contains("  "))
    }

    @Test
    fun archivedSummariesPreserveStoredFactsWithoutInvokingLiveCodecs() {
        val liveOnly = object : LocalSessionDomainCodec {
            override val id = "live-only"
            override fun normalizeLoaded(session: LocalHarnessSession): LocalHarnessSession =
                error("An archive cannot be normalized by a live codec")
            override fun projectSummary(
                session: LocalHarnessSession, summary: LocalSessionSummary,
            ): LocalSessionSummary = error("An archive cannot be projected by a live codec")
            override fun hasSessionWork(session: LocalHarnessSession): Boolean =
                error("An archive cannot be classified as live work")
        }
        val archive = LocalHarnessSession(
            id = "session-1", title = "old", updatedAt = 42L, usageMode = LocalUsageMode.CHAT,
            projectId = "project-1", personaId = "p", galleryId = "gallery",
        )
        val group = LocalSessionDomainJson.parseToJsonElement(
            """{"mode":"GROUP","members":[{"id":"a"},{"id":"b"},{"id":"c"}],"futureField":true}""",
        ).jsonObject
        val single = projectLocalSessionSummary(archive, listOf(liveOnly))
        assertEquals(LocalUsageMode.CHAT, single.usageMode)
        assertEquals("old", single.title)
        assertNull(single.chatMode)
        assertEquals(0, single.groupMemberCount)
        assertTrue(single.isArchivedRecord())

        // A legacy GROUP marker wins even if the outer document was tagged WORK.
        for (mode in listOf(LocalUsageMode.CHAT, LocalUsageMode.WORK)) {
            val stored = archive.copy(usageMode = mode, groupChatPayload = group)
            val summary = projectLocalSessionSummary(stored, listOf(liveOnly))
            assertTrue(summary.isArchivedRecord())
            assertFalse(summary.blank)
            assertEquals(mode, summary.usageMode)
            assertEquals("old", summary.title)
            assertEquals(42L, summary.updatedAt)
            assertEquals("project-1", summary.projectId)
            assertEquals("session-1", summary.lineageId)
            assertEquals("GROUP", summary.chatMode)
            assertEquals(3, summary.groupMemberCount)
            assertEquals("p", summary.personaId)
            assertEquals("gallery", summary.galleryId)
            assertEquals(group, stored.groupChatPayload)
        }
    }

    @Test
    fun blankSummaryRequiresNoIndexedOrVisibleNonBlankContent() {
        val blank = projectLocalSessionSummary(
            LocalHarnessSession(
                id = "blank",
                transcriptWindow = listOf(message("w", "   ")),
                messages = listOf(message("m", "\n")),
            ),
            emptyList(),
        )
        assertTrue(blank.blank)
        assertNull(blank.summaryPreview)

        val indexed = projectLocalSessionSummary(
            LocalHarnessSession(
                id = "indexed",
                transcriptIndex = LocalTranscriptRuntimeIndex(totalMessageCount = 1L),
            ),
            emptyList(),
        )
        assertFalse(indexed.blank)

        val window = projectLocalSessionSummary(
            LocalHarnessSession(
                id = "window",
                transcriptWindow = listOf(message("visible", "content")),
            ),
            emptyList(),
        )
        assertFalse(window.blank)

        val legacy = projectLocalSessionSummary(
            LocalHarnessSession(
                id = "legacy",
                messages = listOf(message("legacy", "content")),
            ),
            emptyList(),
        )
        assertFalse(legacy.blank)
    }

    @Test
    fun newEditorIsNotDurableUntilItHasActualConversationOrWorkFacts() {
        val newChat = LocalHarnessSession(id = "pending-chat", usageMode = LocalUsageMode.CHAT)
        assertTrue(isUnstartedSessionSnapshot(newChat, emptyList()))
        assertFalse(isUnstartedSessionSnapshot(
            newChat.copy(transcriptIndex = LocalTranscriptRuntimeIndex(totalMessageCount = 1L)),
            emptyList(),
        ))
        assertFalse(isUnstartedSessionSnapshot(
            newChat.copy(transcriptWindow = listOf(message("u", "hello"))), emptyList(),
        ))
        assertFalse(isUnstartedSessionSnapshot(
            newChat.copy(handoffSummary = "移交的内容"), emptyList(),
        ))
        assertFalse(isUnstartedSessionSnapshot(
            LocalHarnessSession(id = "work", plan = listOf("真实任务")),
            emptyList(),
        ))
        val featureCodec = object : LocalSessionDomainCodec {
            override val id = "feature"
            override fun normalizeLoaded(session: LocalHarnessSession) = session
            override fun hasSessionWork(session: LocalHarnessSession) = session.personaId == "custom"
        }
        assertFalse(isUnstartedSessionSnapshot(
            newChat.copy(personaId = "custom"), listOf(featureCodec),
        ))
    }

    private fun message(id: String, content: String) = LocalHarnessMessage(
        id = id,
        role = "user",
        content = content,
        createdAt = 1L,
    )

    private fun codec(
        id: String,
        normalize: (LocalHarnessSession) -> LocalHarnessSession = { it },
        project: (LocalHarnessSession, LocalSessionSummary) -> LocalSessionSummary = { _, summary -> summary },
    ): LocalSessionDomainCodec = object : LocalSessionDomainCodec {
        override val id: String = id

        override fun normalizeLoaded(session: LocalHarnessSession): LocalHarnessSession = normalize(session)

        override fun projectSummary(
            session: LocalHarnessSession,
            summary: LocalSessionSummary,
        ): LocalSessionSummary = project(session, summary)
    }
}
