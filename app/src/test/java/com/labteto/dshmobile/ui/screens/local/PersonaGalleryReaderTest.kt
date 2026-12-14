package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.chat.PersonaGalleryEntry
import com.labteto.dshmobile.local.chat.PersonaProfile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonaGalleryReaderTest {
    private val cards = listOf(PersonaGalleryEntry("a", PersonaProfile(name = "甲")))

    @Test fun missingReadIsNotAnEmptyLibraryAndOnlyAReadIsRetried() = runTest {
        var reads = 0
        val reader = PersonaGalleryReader {
            if (++reads == 1) error("unavailable")
            emptyList()
        }
        assertEquals(GalleryReadStatus.LOADING, reader.state.value.status)
        assertFalse(reader.state.value.hasContentOrConfirmedEmpty)
        assertTrue(reader.reload().isFailure)
        assertEquals(GalleryReadStatus.FAILED, reader.state.value.status)
        assertFalse(reader.state.value.hasContentOrConfirmedEmpty)
        assertFalse(reader.state.value.hasSnapshot)
        assertTrue(reader.reload().isSuccess)
        assertEquals(GalleryReadStatus.READY, reader.state.value.status)
        assertTrue(reader.state.value.entries.isEmpty())
        assertTrue(reader.state.value.hasContentOrConfirmedEmpty)
        assertEquals(2, reads)
    }

    @Test fun failedRefreshRetainsCardsAndCancellingRetryRestoresPreviousState() = runTest {
        var reads = 0
        val started = CompletableDeferred<Unit>()
        val reader = PersonaGalleryReader {
            when (++reads) {
                1 -> cards
                2 -> error("read failed")
                else -> { started.complete(Unit); awaitCancellation() }
            }
        }
        reader.reload().getOrThrow()
        assertTrue(reader.reload().isFailure)
        val previous = reader.state.value
        assertEquals(cards, previous.entries)
        assertTrue(previous.hasContentOrConfirmedEmpty)
        assertEquals(GalleryReadStatus.FAILED, previous.status)
        val job = launch { reader.reload() }
        started.await()
        assertEquals(GalleryReadStatus.LOADING, reader.state.value.status)
        job.cancelAndJoin()
        assertEquals(previous, reader.state.value)
    }

    @Test fun firstInstallKeepsTheConfirmedSnapshotAcrossRefreshFailureAndReadOnlyRetry() = runTest {
        var reads = 0
        val refresh = CompletableDeferred<List<PersonaGalleryEntry>>()
        val reader = PersonaGalleryReader {
            when (++reads) {
                1 -> emptyList()
                2 -> refresh.await()
                else -> cards
            }
        }
        assertFalse(reader.state.value.hasSnapshot)
        reader.reload().getOrThrow()
        assertTrue(reader.state.value.hasSnapshot)
        val pending = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { reader.reload() }
        assertEquals(GalleryReadStatus.LOADING, reader.state.value.status)
        assertTrue(reader.state.value.hasSnapshot)
        assertFalse(reader.state.value.hasContentOrConfirmedEmpty)
        refresh.completeExceptionally(IllegalStateException("offline"))
        assertTrue(pending.await().isFailure)
        assertTrue(reader.state.value.hasSnapshot)
        assertFalse(reader.state.value.hasContentOrConfirmedEmpty)
        reader.reload().getOrThrow()
        assertEquals(cards, reader.state.value.entries)
        assertEquals(3, reads)
    }

    @Test fun aSlowReadCannotOverwriteTheNextRefresh() = runTest {
        val started = CompletableDeferred<Unit>()
        val first = CompletableDeferred<List<PersonaGalleryEntry>>()
        var reads = 0
        val reader = PersonaGalleryReader {
            if (++reads == 1) {
                started.complete(Unit)
                first.await()
            } else cards
        }
        val old = async { reader.reload() }
        started.await()
        val newer = async { reader.reload() }
        kotlinx.coroutines.yield()
        assertEquals(1, reads)
        first.complete(emptyList())
        old.await().getOrThrow()
        newer.await().getOrThrow()
        assertEquals(cards, reader.state.value.entries)
        assertEquals(GalleryReadStatus.READY, reader.state.value.status)
    }
}
