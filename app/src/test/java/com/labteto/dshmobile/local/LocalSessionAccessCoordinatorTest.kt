package com.labteto.dshmobile.local

import com.labteto.dshmobile.local.memory.MemoryScope
import com.labteto.dshmobile.local.memory.MemoryStore
import com.labteto.dshmobile.local.runtime.LOCAL_PROJECT_ID
import com.labteto.dshmobile.local.session.LocalConversationMode
import com.labteto.dshmobile.local.session.LocalHarnessSession
import com.labteto.dshmobile.local.session.LocalSessionAccessCoordinator
import com.labteto.dshmobile.local.session.LocalSessionAccessScope
import com.labteto.dshmobile.local.session.LocalSessionEventLog
import com.labteto.dshmobile.local.session.LocalSessionSummary
import java.nio.file.Files
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalSessionAccessCoordinatorTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun reopeningAnIndependentContinuationKeepsHistoryAndMemoryInTheOriginalLineage() {
        val directory = Files.createTempDirectory("local-session-reopen").toFile()
        val log = LocalSessionEventLog(directory.resolve("sample.events.jsonl"), json)
        try {
            val memoryRoot = directory.resolve("memory")
            MemoryStore(memoryRoot, json).apply {
                remember("samplegem green", MemoryScope.LINEAGE, lineageId = "a")
                remember("samplegem blue", MemoryScope.LINEAGE, lineageId = "b")
                remember("samplegem gold", MemoryScope.PROJECT, projectId = LOCAL_PROJECT_ID)
            }
            log.append("user/message", buildJsonObject { put("content", "samplegem") })
            val rows = listOf(
                LocalSessionSummary(id = "parent", title = "原链", updatedAt = 1, lineageId = "a"),
                LocalSessionSummary(id = "other", title = "另一链", updatedAt = 2, lineageId = "b"),
                LocalSessionSummary(id = "workspace", title = "项目", updatedAt = 3, projectId = LOCAL_PROJECT_ID),
            )
            val snapshot = directory.resolve("snapshot.json")
            var session = LocalHarnessSession(
                id = "child", parentSessionId = "parent", lineageId = "a",
                conversationMode = LocalConversationMode.CONTINUATION,
            )
            repeat(2) {
                snapshot.writeText(json.encodeToString(LocalHarnessSession.serializer(), session))
                val stored = json.decodeFromString(LocalHarnessSession.serializer(), snapshot.readText())
                session = stored.copy(projectId = stored.restoredSessionProjectId())
                val scanned = mutableSetOf<String>()
                val coordinator = LocalSessionAccessCoordinator(
                    summaries = { rows },
                    currentSessionId = { session.id },
                    currentScope = { LocalSessionAccessScope(session.projectId, session.lineageId) },
                    activeScope = { null },
                    eventLogFor = { id -> scanned += id; log },
                )
                assertTrue(coordinator.search("samplegem").contains("会话 parent"))
                assertEquals(setOf("child", "parent"), scanned)
                assertSame(log, coordinator.authorizedLog("parent"))
                for (id in listOf("other", "workspace")) {
                    assertTrue(runCatching { coordinator.authorizedLog(id) }.exceptionOrNull() is IllegalArgumentException)
                }
                val recalled = MemoryStore(memoryRoot, json).search(
                    "samplegem", MemoryScope.values().toSet(), session.projectId, session.lineageId,
                )
                assertEquals(listOf("samplegem green"), recalled.map { it.content })
                assertNull(session.projectId)
            }
        } finally {
            log.close()
            directory.deleteRecursively()
        }
    }

    @Test
    fun onlyLegacyProjectSessionsFallBackToTheLocalWorkspace() {
        for (mode in LocalConversationMode.values()) {
            val stored = LocalHarnessSession(conversationMode = mode)
            val expected = if (mode == LocalConversationMode.PROJECT) LOCAL_PROJECT_ID else null
            assertEquals(expected, stored.restoredSessionProjectId())
            assertEquals("explicit", stored.copy(projectId = "explicit").restoredSessionProjectId())
        }
    }

    @Test
    fun activeDetachedSessionKeepsLineageAccessWithoutPersistedSummary() {
        val directory = Files.createTempDirectory("local-session-access-active").toFile()
        try {
            val currentLog = LocalSessionEventLog(directory.resolve("current.events.jsonl"), json)
            val activeLog = LocalSessionEventLog(directory.resolve("active.events.jsonl"), json)
            val coordinator = LocalSessionAccessCoordinator(
                summaries = { emptyList() },
                currentSessionId = { "current" },
                currentScope = { LocalSessionAccessScope(projectId = null, lineageId = "lineage-a") },
                activeScope = { sessionId ->
                    if (sessionId == "active") {
                        LocalSessionAccessScope(projectId = null, lineageId = "lineage-a")
                    } else {
                        null
                    }
                },
                eventLogFor = { sessionId -> if (sessionId == "active") activeLog else currentLog },
            )

            assertSame(activeLog, coordinator.authorizedLog("active"))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun activeDetachedSessionFromAnotherLineageRemainsRejected() {
        val directory = Files.createTempDirectory("local-session-access-reject").toFile()
        try {
            val coordinator = LocalSessionAccessCoordinator(
                summaries = { emptyList() },
                currentSessionId = { "current" },
                currentScope = { LocalSessionAccessScope(projectId = null, lineageId = "lineage-a") },
                activeScope = { sessionId ->
                    if (sessionId == "other") {
                        LocalSessionAccessScope(projectId = null, lineageId = "lineage-b")
                    } else {
                        null
                    }
                },
                eventLogFor = { sessionId ->
                    LocalSessionEventLog(directory.resolve("$sessionId.events.jsonl"), json)
                },
            )

            val failure = runCatching { coordinator.authorizedLog("other") }.exceptionOrNull()
            assertTrue(failure is IllegalArgumentException)
            assertTrue(failure?.message?.contains("会话不存在或不属于当前项目/会话链") == true)
        } finally {
            directory.deleteRecursively()
        }
    }
    @Test
    fun searchContinuesAfterSixtyFourSessionsWithoutLeakingOtherProjectSessions() {
        val directory = Files.createTempDirectory("local-session-search-pages").toFile()
        val empty = LocalSessionEventLog(directory.resolve("empty.events.jsonl"), json)
        val matching = LocalSessionEventLog(directory.resolve("match.events.jsonl"), json)
        try {
            matching.append("user/message", buildJsonObject {
                put("content", "unique-search-needle")
            })
            val all = (0 until 130).map { index ->
                LocalSessionSummary(
                    id = "s" + index.toString().padStart(3, '0'),
                    title = "会话", updatedAt = index.toLong(), projectId = "project-a",
                )
            } + LocalSessionSummary(
                id = "s065-secret", title = "其他项目", updatedAt = 1L, projectId = "project-b",
            )
            val searched = mutableListOf<String>()
            val coordinator = LocalSessionAccessCoordinator(
                summaries = { all },
                currentSessionId = { "s000" },
                currentScope = { LocalSessionAccessScope(projectId = "project-a", lineageId = "root-a") },
                activeScope = { null },
                eventLogFor = { id ->
                    searched += id
                    if (id == "s110" || id == "s065-secret") matching else empty
                },
            )
            val first = coordinator.search("unique-search-needle")
            assertTrue(first.contains("next_cursor=s063"))
            assertTrue(first.contains("本页未找到"))
            val second = coordinator.search("unique-search-needle", cursor = "s063")
            assertTrue(second.contains("会话 s110"))
            assertTrue(second.contains("next_cursor=s127"))
            val third = coordinator.search("unique-search-needle", cursor = "s127")
            assertTrue(!third.contains("next_cursor="))
            assertTrue(searched.size == 130)
            assertTrue("不能查看其它项目", "s065-secret" !in searched)
        } finally {
            empty.close()
            matching.close()
            directory.deleteRecursively()
        }
    }

}
