package com.labteto.dshmobile.local.session

import com.labteto.dshmobile.harness.session.SessionDocument
import java.io.IOException
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class LocalSessionCommitOrderingTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun lastCommitWinsWhenTheDeviceClockMovesBackwards() = runTest {
        val repository = LocalSessionRepository(temporary.root, Json, backgroundScope, {}, {})
        val original = LocalHarnessSession(id = "clock", title = "old", updatedAt = 200L)
        repository.writeNow(original)
        assertEquals("old", repository.summaries().single().title)
        repository.enqueue(original.copy(title = "queued", updatedAt = 100L))
        runCurrent()
        assertEquals("queued", repository.read(original.id)?.title)
        assertEquals("queued", repository.summaries().single().title)
        repository.writeNow(original.copy(title = "explicit", updatedAt = 50L))
        val reopened = LocalSessionRepository(temporary.root, Json, backgroundScope, {}, {})
        assertEquals("explicit", reopened.read(original.id)?.title)
        assertEquals(reopened.summaries(), repository.summaries())
    }

    @Test fun aColdCatalogReadCannotPublishARowAfterDeletionAndBarrierRelease() = runTest {
        val files = FileSessionSnapshotStore(temporary.root, Json)
        val original = LocalHarnessSession(id = "removed", title = "gone", updatedAt = 1L)
        val writer = LocalSessionRepository(temporary.root, Json, backgroundScope, {}, {}, snapshotStore = files)
        writer.writeNow(original)
        lateinit var repository: LocalSessionRepository
        val store = object : LocalSessionSnapshotStore by files {
            override val nativeSummaries = true

            override fun readSummaries(): List<LocalSessionSummary> {
                // Simulate a WAL reader holding the previous image while the delete commits.
                if (files.read(original.id) == null) return emptyList()
                val rows = listOf(projectLocalSessionSummary(original, emptyList()))
                assertTrue(repository.delete(original.id))
                repository.releaseDeletionBarrier(setOf(original.id))
                return rows
            }
        }
        repository = LocalSessionRepository(temporary.root, Json, backgroundScope, {}, {}, snapshotStore = store)
        assertTrue(repository.summaries().isEmpty())
        assertFalse(repository.containsForNavigation(original.id))
        assertNull(repository.read(original.id))
        assertTrue(repository.summaries().isEmpty())
    }

    @Test fun failedSaveResumesOnlyTheEarlierQueueEvenWhenTheValueIsReused() = runTest {
        val files = FileSessionSnapshotStore(temporary.root, Json)
        val store = object : LocalSessionSnapshotStore by files {
            var attempts = 0
            override fun write(id: String, payload: JsonObject, updatedAt: Long): SessionDocument {
                if (++attempts == 1) throw IOException("synthetic write failure")
                return files.write(id, payload, updatedAt)
            }
        }
        val repository = LocalSessionRepository(temporary.root, Json, backgroundScope, {}, {}, snapshotStore = store)
        val value = LocalHarnessSession(id = "reused", title = "keep this", updatedAt = 1L)
        repository.enqueue(value)
        assertTrue(runCatching { repository.writeNow(value) }.exceptionOrNull() is IOException)
        runCurrent()
        assertEquals(2, store.attempts)
        assertEquals(value, LocalSessionRepository(temporary.root, Json, backgroundScope, {}, {}).read(value.id))
    }

    @Test fun aFailedExplicitSaveKeepsTheNewestAcceptedQueueEntry() = runTest {
        val files = FileSessionSnapshotStore(temporary.root, Json)
        lateinit var repository: LocalSessionRepository
        val current = LocalHarnessSession(id = "queued", title = "newest", updatedAt = 10L)
        val store = object : LocalSessionSnapshotStore by files {
            override fun write(id: String, payload: JsonObject, updatedAt: Long): SessionDocument {
                if (updatedAt == 9L) {
                    repository.enqueue(current)
                    throw IOException("synthetic write failure")
                }
                return files.write(id, payload, updatedAt)
            }
        }
        repository = LocalSessionRepository(temporary.root, Json, backgroundScope, {}, {}, snapshotStore = store)
        repository.enqueue(current.copy(title = "first", updatedAt = 8L))
        val result = runCatching { repository.writeNow(current.copy(title = "explicit", updatedAt = 9L)) }
        assertTrue(result.exceptionOrNull() is IOException)
        runCurrent()
        assertEquals(current, repository.read(current.id))
        assertEquals("newest", repository.summaries().single().title)
        assertEquals("newest", LocalSessionRepository(temporary.root, Json, backgroundScope, {}, {})
            .read(current.id)?.title)
    }
}
