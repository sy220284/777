package com.labteto.dshmobile.local.session

import com.labteto.dshmobile.local.detachDeletedSessionSources
import com.labteto.dshmobile.local.chat.ChatDiaryDocument
import com.labteto.dshmobile.local.chat.ChatDiaryDocumentStore
import com.labteto.dshmobile.local.chat.ChatDiaryEntry
import com.labteto.dshmobile.local.chat.ChatDiaryRevision
import com.labteto.dshmobile.local.chat.ChatDiarySourceRef
import com.labteto.dshmobile.local.chat.ChatDiaryStore
import com.labteto.dshmobile.local.memory.MemoryDocument
import com.labteto.dshmobile.local.memory.MemoryDocumentStore
import com.labteto.dshmobile.local.memory.MemoryKind
import com.labteto.dshmobile.local.memory.MemoryRecord
import com.labteto.dshmobile.local.memory.MemoryScope
import com.labteto.dshmobile.local.memory.MemorySourceRef
import com.labteto.dshmobile.local.memory.MemoryStore
import java.io.File
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalSessionDeletionBatchTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun entry(id: String): ChatDiaryEntry = ChatDiaryEntry(
        id, "persona", "reader", "episode $id", sources = listOf(ChatDiarySourceRef(id, "u")),
        createdAt = 1L, updatedAt = 2L,
    )

    @Test
    fun legacyMarkersAreReplayedWithBoundedSharedScans() {
        for (k in listOf(1, 10, 100)) {
            val root = temporary.newFolder()
            val journal = root.resolve(".pending-deletions").apply { mkdir() }
            val expected = (1..k).map { "s-$it" }.toSet()
            expected.forEach { journal.resolve("$it.pending").createNewFile() }
            val batches = mutableListOf<Set<String>>()
            val cleanup = LocalSessionDeletionCleanup(root, { batches += it }, {})
            assertTrue(cleanup.recoverPending().isEmpty())
            assertEquals((k + 31) / 32, batches.size)
            assertTrue(batches.all { it.size in 1..32 })
            assertEquals(expected, batches.flatten().toSet())
            assertEquals(k, batches.sumOf { it.size })
            assertTrue(journal.listFiles()!!.isEmpty())
        }
    }

    @Test
    fun deletedDiaryCannotReturnFromThePreviousBackup() {
        val root = temporary.newFolder()
        ChatDiaryDocumentStore(root, Json).write(ChatDiaryDocument(entries = listOf(entry("gone"), entry("live"))))
        val diary = ChatDiaryStore(root, Json)
        assertEquals(1, diary.detachSourceSessions(setOf("gone")))
        assertTrue(root.resolve("diary.json").delete())
        assertEquals(listOf("live"), ChatDiaryStore(root, Json).listActive("persona").map { it.id })
    }

    @Test
    fun deletionWithoutADurableIntentCannotTouchSidecars() {
        val root = temporary.newFolder()
        val event = root.resolve("live.events.jsonl").apply { writeText("event") }
        var touched = false
        val cleanup = LocalSessionDeletionCleanup(root, { touched = true }, {})
        cleanup.cleanupCommitted("live")
        assertFalse(touched)
        assertTrue(event.exists())
    }

    private class CountingRoot(dir: File) : File(dir.path) {
        var listings = 0
        override fun listFiles(): Array<File>? {
            listings++
            return super.listFiles()
        }
    }

    @Test
    fun realStoresVisitOneUnaffectedRecordPerConfirmedBatchAndKeepItsReceiptAfterRestart() {
        for (k in listOf(1, 10, 100)) {
            val root = temporary.newFolder()
            val sessions = CountingRoot(root.resolve("sessions").apply { mkdir() })
            val deleted = (1..k).mapTo(linkedSetOf()) { "old-$it" }
            val memoryRoot = root.resolve("memory")
            val diaryRoot = root.resolve("diary")
            val memoryEntries = (deleted + "memory-survivor").map { id ->
                MemoryRecord(
                    id, MemoryScope.GLOBAL, MemoryKind.FACT, "fact $id", sourceSessionId = id,
                    createdAt = 1L, updatedAt = 2L,
                )
            }
            MemoryDocumentStore(memoryRoot, Json).write(MemoryDocument(records = memoryEntries))
            val entries = (deleted + "diary-survivor").map(::entry)
            ChatDiaryDocumentStore(diaryRoot, Json).write(ChatDiaryDocument(entries = entries))
            val memory = MemoryStore(memoryRoot, Json)
            val diary = ChatDiaryStore(diaryRoot, Json)
            var memoryVisits = 0
            var diaryVisits = 0
            var jobs = 0
            var events = 0
            var tools = 0
            val times = mutableListOf<Long>()
            val cleanup = LocalSessionDeletionCleanup(
                sessions, { events++ }, { tools++ }, clearJobs = { jobs++ },
                clearReferenceBatch = { ids ->
                    assertTrue(ids.size in 1..32)
                    // Count actual membership tests at the unchanged sentinel, not a fake store
                    // invocation. Both sentinels have exactly one source and no revisions.
                    val observed = object : Set<String> by ids {
                        override fun contains(element: String): Boolean {
                            when (element) {
                                "memory-survivor" -> {
                                    assertTrue(Thread.holdsLock(memory))
                                    memoryVisits++
                                }
                                "diary-survivor" -> {
                                    assertTrue(Thread.holdsLock(diary))
                                    diaryVisits++
                                }
                            }
                            return element in ids
                        }
                    }
                    times += kotlin.system.measureNanoTime {
                        detachDeletedSessionSources(observed, memory, diary)
                    }
                },
            )
            deleted.forEach(cleanup::markIntent)
            cleanup.cleanupCommittedBatch(deleted)
            val batches = (k + 31) / 32
            assertEquals(batches, memoryVisits)
            assertEquals(batches, diaryVisits)
            assertEquals(batches, jobs)
            assertEquals(batches, events)
            assertEquals(batches, sessions.listings)
            assertEquals(k, tools)
            val persisted = MemoryDocumentStore(memoryRoot, Json).read().records
            assertEquals(k + 1, persisted.size)
            assertEquals(memoryEntries.last(), persisted.single { it.sourceSessionId != null })
            assertEquals(listOf(entries.last()), ChatDiaryStore(diaryRoot, Json).listActive("persona"))
            assertTrue(cleanup.recoverPending().isEmpty())
            cleanup.cleanupCommittedBatch(deleted)
            assertEquals(batches, times.size)
            println("delete k=$k memory=$memoryVisits diary=$diaryVisits jobs=$jobs events=$events " +
                "rootScans=" + sessions.listings + " toolDeletes=$tools sourceBatchNanos=$times")
        }
    }

    @Test
    fun onlyConfirmedOwnersLoseReferencesAndOneToolFailureDoesNotBlockItsPeers() {
        val root = temporary.newFolder()
        val ids = linkedSetOf("gone", "live", "pending", "unreadable", "tool-failure")
        val jobCalls = mutableListOf<Set<String>>()
        val references = mutableListOf<Set<String>>()
        var blocked = true
        fun owner() = LocalSessionDeletionCleanup(
            root, {}, { if (blocked && it == "tool-failure") error("busy") },
            persistedSnapshotExists = {
                if (it == "unreadable") error("read failed")
                it == "live"
            },
            clearJobs = { jobCalls += it.toSet() },
            clearReferenceBatch = { references += it.toSet() },
        )
        val marker = root.resolve(".pending-deletions")
        ids.filterNot { it == "pending" }.forEach { owner().markIntent(it) }
        val files = (ids + "gone.checkpoint-v1").associateWith {
            root.resolve("$it.events.jsonl").apply { writeText("history") }
        }
        val old = listOf("gone.json.corrupt-123", "gone.events.jsonl.part-2.gz",
            "gone.events.jsonl.projection-work.agent-team.json", "gone.backup.json.tmp")
            .map { root.resolve(it).apply { writeText("obsolete") } }
        assertTrue(runCatching { owner().cleanupCommittedBatch(ids) }.isFailure)
        assertEquals(setOf("gone", "tool-failure"), jobCalls.single())
        assertEquals(setOf("gone"), references.single())
        assertFalse(marker.resolve("gone.pending").exists())
        assertTrue(old.none { it.exists() })
        assertTrue(files.filterKeys { it != "gone" }.values.all { it.exists() })
        assertTrue(marker.resolve("tool-failure.pending").isFile)
        blocked = false
        assertEquals("unreadable", owner().recoverPending().single().first)
        assertEquals(setOf("tool-failure"), references.last())
        assertTrue(marker.resolve("live.pending").isFile)
        assertTrue(marker.resolve("unreadable.pending").isFile)
        assertTrue(files.getValue("live").exists())
        assertFalse(files.getValue("tool-failure").exists())
        assertEquals("unreadable", owner().recoverPending().single().first)
        assertEquals(2, references.size)
    }

    @Test
    fun failedSharedOwnerKeepsItsWholeBatchAndLaterBatchesCanFinish() {
        val root = temporary.newFolder()
        val ids = (1..33).mapTo(linkedSetOf()) { "s-$it" }
        val calls = mutableListOf<Set<String>>()
        fun cleanup() = LocalSessionDeletionCleanup(root, {}, {}, clearReferenceBatch = {
            calls += it.toSet()
            if (calls.size == 1) error("partial commit")
        })
        ids.forEach { cleanup().markIntent(it) }
        assertTrue(runCatching { cleanup().cleanupCommittedBatch(ids) }.isFailure)
        assertEquals(listOf(32, 1), calls.map { it.size })
        assertEquals(32, root.resolve(".pending-deletions").listFiles()!!.size)
        assertTrue(cleanup().recoverPending().isEmpty())
        assertEquals(calls.first(), calls.last())
        assertTrue(cleanup().recoverPending().isEmpty())
        assertEquals(3, calls.size)
    }

    @Test
    fun interruptedDiaryBackupRetriesBeforeRetiringOnlyTheDeletedOutboxReferences() {
        val root = temporary.newFolder()
        val sessions = root.resolve("sessions").apply { mkdir() }
        val memoryRoot = root.resolve("memory")
        val diaryRoot = root.resolve("diary")
        val sources = listOf("gone", "keep")
        val refs = sources.map { MemorySourceRef(it, "user") }
        val memory = MemoryRecord("fact", MemoryScope.GLOBAL, MemoryKind.FACT, "preserve",
            sourceMessages = refs, pendingSourceInvalidations = refs, createdAt = 1L, updatedAt = 2L)
        MemoryDocumentStore(memoryRoot, Json).write(MemoryDocument(records = listOf(memory)))
        val links = sources.map { ChatDiarySourceRef(it, "user") }
        val mixed = entry("mixed").copy(
            sources = links,
            revisions = listOf(ChatDiaryRevision("decision", sources = links, updatedAt = 1L)),
        )
        val disabled = entry("disabled").copy(active = false, sources = links)
        ChatDiaryDocumentStore(diaryRoot, Json).write(
            ChatDiaryDocument(entries = listOf(mixed, disabled), invalidatedSourceRefs = links),
        )
        fun owner() = LocalSessionDeletionCleanup(sessions, {}, {}, clearReferenceBatch = {
            detachDeletedSessionSources(it, MemoryStore(memoryRoot, Json), ChatDiaryStore(diaryRoot, Json))
        })
        owner().markIntent("gone")
        val blocker = diaryRoot.resolve("diary.json.bak.commit.tmp").apply { mkdir() }
        assertEquals("gone", owner().recoverPending().single().first)
        assertEquals(refs, MemoryDocumentStore(memoryRoot, Json).read().records.single().pendingSourceInvalidations)
        assertTrue(sessions.resolve(".pending-deletions/gone.pending").isFile)
        assertTrue(blocker.delete())
        assertTrue(owner().recoverPending().isEmpty())
        assertTrue(owner().recoverPending().isEmpty())
        val retained = MemoryDocumentStore(memoryRoot, Json).read().records.single()
        assertEquals(refs.takeLast(1), retained.sourceMessages)
        assertEquals(refs.takeLast(1), retained.pendingSourceInvalidations)
        assertEquals("preserve", retained.content)
        assertTrue(diaryRoot.resolve("diary.json").delete())
        val restored = ChatDiaryDocumentStore(diaryRoot, Json).read()
        assertEquals(links.takeLast(1), restored.invalidatedSourceRefs)
        assertTrue(restored.entries.all { it.sources == links.takeLast(1) })
        assertEquals(listOf("mixed"), restored.entries.filter { it.active }.map { it.id })
        assertEquals(links.takeLast(1), restored.entries.first().revisions.single().sources)
    }

    @Test
    fun replayRepairsAStaleDiaryBackupEvenThoughThePrimaryAlreadyHasNoDeletedSource() {
        val root = temporary.newFolder()
        val diaryRoot = root.resolve("diary")
        val docs = ChatDiaryDocumentStore(diaryRoot, Json)
        docs.write(ChatDiaryDocument(entries = listOf(entry("gone"), entry("kept"))))
        docs.write(ChatDiaryDocument(entries = listOf(entry("kept"))))
        val backup = diaryRoot.resolve("diary.json.bak")
        assertTrue(backup.readText().contains("gone"))
        val cleanup = LocalSessionDeletionCleanup(root, {}, {}, clearReferenceBatch = { ids ->
            assertEquals(0, ChatDiaryStore(diaryRoot, Json).detachSourceSessions(ids))
        })
        cleanup.markIntent("gone")
        val blocker = diaryRoot.resolve("diary.json.bak.commit.tmp").apply { mkdir() }
        assertEquals("gone", cleanup.recoverPending().single().first)
        assertTrue(root.resolve(".pending-deletions/gone.pending").isFile)
        assertTrue(blocker.delete())
        assertTrue(cleanup.recoverPending().isEmpty())
        assertFalse(backup.readText().contains("gone"))
        assertTrue(diaryRoot.resolve("diary.json").delete())
        assertEquals(listOf(entry("kept")), ChatDiaryDocumentStore(diaryRoot, Json).read().entries)
    }

    @Test
    fun unavailableDirectoryCannotAcknowledgeAnUnfinishedDeletion() {
        val root = temporary.newFolder()
        val unavailable = object : File(root.path) {
            override fun listFiles(): Array<File>? = null
        }
        val cleanup = LocalSessionDeletionCleanup(unavailable, {}, {})
        cleanup.markIntent("gone")
        assertEquals("gone", cleanup.recoverPending().single().first)
        val marker = root.resolve(".pending-deletions/gone.pending")
        assertTrue(marker.isFile)
        assertTrue(LocalSessionDeletionCleanup(root, {}, {}).recoverPending().isEmpty())
        assertFalse(marker.exists())
    }
}
