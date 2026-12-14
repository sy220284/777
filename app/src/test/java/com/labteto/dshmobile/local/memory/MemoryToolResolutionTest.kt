package com.labteto.dshmobile.local.memory

import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.session.LocalConversationMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MemoryToolResolutionTest {
    @get:Rule val temporary = TemporaryFolder()
    private val work = LocalMemoryToolContext(
        LocalUsageMode.WORK, LocalConversationMode.CONTINUATION, "project", "thread",
    )
    private fun fact(id: String, time: Long) = MemoryRecord(
        id, MemoryScope.GLOBAL, MemoryKind.FACT, "entry $id", createdAt = time, updatedAt = time,
    )
    private fun open(records: List<MemoryRecord>): LocalMemoryTools {
        MemoryDocumentStore(temporary.root, Json).write(MemoryDocument(records = records))
        val store = MemoryStore(temporary.root, Json)
        return LocalMemoryTools(store, MemoryManager(store, MemoryPolicy(), MemoryConflictResolver()), { work }, { "s" })
    }
    private fun active() = MemoryStore(temporary.root, Json)
        .listActive(MemoryScope.entries.toSet(), "project", "thread", limit = 2_000)

    @Test fun searchResultBeyondTwoHundredCanBeEditedAndDisabledAndExactIdBeatsLongerMatch() {
        val records = listOf(fact("needle", 1), fact("past-page", 2)) +
            (3L..250L).map { fact("recent-$it", it) } + fact("needle-more", 251)
        val tools = open(records)
        assertTrue(tools.execute("memory_search", buildJsonObject { put("query", "needle") }, false)
            .contains("id=needle "))
        val result = tools.execute("memory_update", buildJsonObject {
            put("id", "needle"); put("content", "changed")
        }, true)
        assertTrue(result, result.contains("id=needle "))
        assertTrue(tools.execute("memory_forget", buildJsonObject { put("id", "past-") }, true)
            .contains("id=past-page"))
        val remaining = active().associateBy { it.id }
        assertEquals("changed", remaining.getValue("needle").content)
        assertEquals("entry needle-more", remaining.getValue("needle-more").content)
        assertFalse("past-page" in remaining)
    }

    @Test fun prefixAcrossPagesIsAmbiguousForBothActionsAndNothingIsWritten() {
        val records = listOf(fact("shared-older", 1)) + (2L..250L).map { fact("recent-$it", it) } +
            fact("shared-newer", 251)
        val tools = open(records)
        for (tool in listOf("memory_update", "memory_forget")) {
            val reply = tools.execute(tool, buildJsonObject { put("id", "shared-"); put("pinned", true) }, true)
            assertTrue(reply, reply.contains("不唯一"))
        }
        assertEquals(records.reversed(), active())
    }

    @Test fun filterByKindOwnerScopeAndLivenessBeforePagingOrCheckingUniqueness() {
        val visible = fact("selected-mine", 1).copy(scope = MemoryScope.PROJECT, projectId = "project")
        val hidden = listOf(
            fact("selected-away", 2).copy(scope = MemoryScope.PROJECT, projectId = "other"),
            fact("selected-archived", 3).copy(active = false),
            fact("selected-thread", 4).copy(scope = MemoryScope.LINEAGE, lineageId = "other"),
        ) + (5L..240L).map { fact("selected-$it", it).copy(kind = MemoryKind.RELATIONSHIP_FACT) }
        val tools = open(hidden + visible)
        val listing = tools.execute("memory_list", buildJsonObject {}, false)
        assertTrue(listing, listing.contains("id=selected-mine"))
        assertFalse(listing.contains("id=selected-240"))
        for (id in listOf("selected-away", "selected-thread", "selected-archived", "selected-240")) {
            assertTrue(tools.execute("memory_forget", buildJsonObject { put("id", id) }, true).contains("没有找到"))
        }
        val update = buildJsonObject { put("id", "selected-"); put("pinned", true) }
        assertTrue(tools.execute("memory_update", update, false).contains("无权"))
        assertFalse(active().single { it.id == visible.id }.pinned)
        assertTrue(tools.execute("memory_update", update, true).contains("id=selected-mine"))
        assertTrue(active().single { it.id == visible.id }.pinned)
    }

    @Test fun bothWritesRejectARevisionChangedAfterResolvingAPrefix() {
        val store = MemoryStore(temporary.root, Json)
        val manager = MemoryManager(store, MemoryPolicy(), MemoryConflictResolver())
        val original = store.remember("first", MemoryScope.GLOBAL)
        val resolved = requireNotNull(store.resolveActiveId(
            original.id.take(8), setOf(MemoryScope.GLOBAL), null, null, setOf(MemoryKind.FACT),
        ))
        val newer = store.update(original.id, content = "new", expectedUpdatedAt = original.updatedAt)
        assertThrows(IllegalArgumentException::class.java) { manager.update(resolved, pinned = true) }
        assertThrows(IllegalArgumentException::class.java) { store.forget(resolved.id, resolved.updatedAt) }
        assertEquals(newer, active().single())
    }

    @Test fun aWorkEditCannotMoveAFactOutsideItsPermittedKinds() {
        val original = fact("mine", 1)
        val tools = open(listOf(original))
        val reply = tools.execute("memory_update", buildJsonObject {
            put("id", original.id); put("kind", "relationship_fact")
        }, true)
        assertTrue(reply, reply.contains("类型"))
        assertEquals(original, active().single())
    }
}
