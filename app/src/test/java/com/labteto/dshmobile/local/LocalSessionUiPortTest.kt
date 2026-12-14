package com.labteto.dshmobile.local

import com.labteto.dshmobile.local.runtime.LocalRuntimeStateStore
import com.labteto.dshmobile.local.session.*
import com.labteto.dshmobile.uicontract.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class LocalSessionUiPortTest {
    private class Owner : LocalSessionLifecyclePort {
        var creates = 0
        var deleted = emptySet<String>()
        override fun createSession(mode: LocalConversationMode, handoffSummaryOverride: String?): Boolean {
            creates++
            return true
        }
        override fun currentHandoffSummary() = "owner summary"
        override fun switchSession(sessionId: String, settled: CompletableDeferred<Unit>?) = sessionId == "known"
        override suspend fun pendingDrafts() = emptyList<LocalPendingDraft>()
        override suspend fun discardDraft(draft: LocalPendingDraft) = false
        override suspend fun deleteSessionIds(ids: Set<String>): Set<String> { deleted = ids; return ids.intersect(setOf("known")) }
    }
    @Test fun rejectedRestoreKeepsTheVisibleIdentityAndItsSnapshotTogether() {
        val store = LocalRuntimeStateStore()
        val previous = LocalHarnessState(sessionId = "A",
            messages = listOf(LocalHarnessMessage("m", "user", "only A", createdAt = 1L)))
        store.initialize(previous)
        val activation = store.foregroundRunHandle.activationId
        val staged = com.labteto.dshmobile.local.runtime.LocalAgentRunHandle(
            initialSessionId = "B", initialTranscriptProjectionCursor = 8L, maxPendingInputs = 16)
        assertThrows(IllegalArgumentException::class.java) {
            store.publishRestoredSession(previous, staged)
        }
        assertEquals("A", store.currentSessionId)
        assertEquals(activation, store.foregroundRunHandle.activationId)
        val writer = LocalCurrentSessionSnapshotComposition(store)
        assertNull(writer.snapshot("B", LocalSessionSnapshotBoundary(1, 1), 10))
        assertEquals("only A", writer.snapshot("A", LocalSessionSnapshotBoundary(1, 1), 10)
            ?.transcriptWindow?.single()?.content)
        store.publishRestoredSession(LocalHarnessState(sessionId = "B"), staged)
        assertEquals("B", store.currentSessionId)
        assertEquals(8L, store.foregroundRunHandle.transcriptProjectionCursor)
        assertTrue(store.state.value.messages.isEmpty())
        assertNull(writer.snapshot("A", LocalSessionSnapshotBoundary(1, 1), 10))
    }

    @Test fun aNewTapWhileRestorationWaitsForTheForegroundLockPreventsAStaleCommit() {
        val store = LocalRuntimeStateStore()
        store.initialize(LocalHarnessState(sessionId = "A", loading = false))
        val oldActivation = store.foregroundRunHandle.activationId
        val inbox = LocalSessionNavigationInbox(store.foregroundRunHandle.lock)
        inbox.offer(LocalSessionNavigationRequest("B"))
        val restored = requireNotNull(inbox.take())
        val staged = com.labteto.dshmobile.local.runtime.LocalAgentRunHandle(
            initialSessionId = "B", initialTranscriptProjectionCursor = 8L, maxPendingInputs = 16)
        val prepared = java.util.concurrent.CountDownLatch(1)
        var model = "A"
        var preference = "A"
        val publication = synchronized(store.foregroundRunHandle.lock) {
            val waiting = java.util.concurrent.CompletableFuture.supplyAsync {
                prepared.countDown()
                store.publishRestoredSession(
                    LocalHarnessState(sessionId = "B"), staged,
                    canPublish = { inbox.isCurrent(restored) },
                    beforeRebind = { model = "B" },
                    afterRebind = { preference = "B" },
                )
            }
            assertTrue(prepared.await(5, java.util.concurrent.TimeUnit.SECONDS))
            // A newer target is allowed to fail. It must not make the older restore current.
            inbox.offer(LocalSessionNavigationRequest("missing"))
            waiting
        }
        assertFalse(publication.get(5, java.util.concurrent.TimeUnit.SECONDS))
        assertEquals("A", store.currentSessionId)
        assertEquals("A", store.state.value.sessionId)
        assertEquals(oldActivation, store.foregroundRunHandle.activationId)
        assertEquals("A", model)
        assertEquals("A", preference)
        assertEquals("missing", inbox.take()?.id)
    }

    @Test fun aValidPublicationBindsRouteAndPreferenceOnlyOnceUnderTheAdmissionLock() {
        val store = LocalRuntimeStateStore()
        store.initialize(LocalHarnessState(sessionId = "A", loading = false))
        val inbox = LocalSessionNavigationInbox(store.foregroundRunHandle.lock)
        inbox.offer(LocalSessionNavigationRequest("B"))
        val ticket = requireNotNull(inbox.take())
        val events = mutableListOf<String>()
        val staged = com.labteto.dshmobile.local.runtime.LocalAgentRunHandle(
            initialSessionId = "B", initialTranscriptProjectionCursor = 17L, maxPendingInputs = 16)
        assertTrue(store.publishRestoredSession(
            LocalHarnessState(sessionId = "B"), staged,
            canPublish = {
                assertTrue(Thread.holdsLock(store.foregroundRunHandle.lock))
                inbox.isCurrent(ticket)
            },
            beforeRebind = {
                assertTrue(Thread.holdsLock(store.foregroundRunHandle.lock))
                events += "route while ${store.currentSessionId}"
            },
            afterRebind = {
                assertTrue(Thread.holdsLock(store.foregroundRunHandle.lock))
                events += "selection ${store.state.value.sessionId}"
            },
        ))
        assertEquals(listOf("route while A", "selection B"), events)
        assertEquals("B", store.currentSessionId)
        assertEquals(17L, store.foregroundRunHandle.transcriptProjectionCursor)
    }

    @Test fun staleCreateAndRetiredProjectCannotInvokeLifecycleOwner() {
        val state = LocalRuntimeStateStore()
        state.initialize(LocalHarnessState(sessionId = "s", loading = false))
        val owner = Owner()
        val port = LocalSessionUiPortComposition(state, owner)
        val identity = requireNotNull(port.snapshot().identity)
        assertEquals(UiCommandReceipt.Rejected(UiCommandRejection.STALE_IDENTITY), port.submit(SessionUiCommand.Create(
            identity.copy(activationId = "old"), LocalConversationMode.CONTINUATION)))
        assertEquals(UiCommandReceipt.Rejected(UiCommandRejection.UNSUPPORTED), port.submit(SessionUiCommand.Create(
            identity, LocalConversationMode.PROJECT)))
        assertEquals(0, owner.creates)
        assertEquals(UiCommandReceipt.Accepted,
            port.submit(SessionUiCommand.Create(identity, LocalConversationMode.INDEPENDENT)))
        assertEquals(1, owner.creates)
        assertNull(port.handoffSummary(identity.copy(activationId = "old")))
        assertEquals("owner summary", port.handoffSummary(identity))
    }
    @Test fun creatingAContinuationWithUnconsumedAttachmentsCannotCreateAPartialSession() {
        val state = LocalRuntimeStateStore()
        state.initialize(LocalHarnessState(sessionId = "source", loading = false))
        val owner = Owner()
        val port = LocalSessionUiPortComposition(state, owner)
        val identity = requireNotNull(port.snapshot().identity)
        val pdf = com.labteto.dshmobile.local.attachment.LocalImportedAttachment(
            "notes.pdf", "files/notes.pdf", "application/pdf", 128L, pdfPages = listOf(2),
        )
        val request = SessionUiCommand.Create(
            identity, LocalConversationMode.CONTINUATION,
            handoffSummary = "summary", handoffAttachments = listOf(pdf),
        )
        assertEquals(UiCommandReceipt.Rejected(UiCommandRejection.UNSUPPORTED), port.submit(request))
        assertEquals(0, owner.creates)
        assertEquals(identity, port.snapshot().identity)
        assertEquals(UiCommandReceipt.Accepted, port.submit(request.copy(handoffAttachments = emptyList())))
        assertEquals(1, owner.creates)
    }

    @Test fun deletingOneSessionFailsWithoutClearingItsEventLogOrSwitchingVisibleSession() {
        val cleared = mutableListOf<String>()
        val durable = mutableListOf<String>()
        val diskError = IllegalStateException("disk is read-only")
        val error = assertThrows(IllegalStateException::class.java) {
            commitOrderedSessionDeletions(
                ids = linkedSetOf("current", "background"),
                currentSessionId = "current",
                deleteDurably = { id ->
                    if (id == "current") throw diskError
                    durable += id
                },
                cleanupCommitted = { cleared += it },
            )
        }
        assertSame(diskError, error)
        assertEquals(listOf("background"), durable)
        assertEquals(listOf("background"), cleared)
        assertFalse("failed current deletion must retain its event log", "current" in cleared)
    }

    @Test fun failedThirdUnlinkClearsOnlyTheTwoConfirmedIdentitiesAsOneBatch() {
        val commits = mutableListOf<Set<String>>()
        val attempted = mutableListOf<String>()
        val failedUnlink = IllegalStateException("unlink")
        val failedLedger = IllegalStateException("ledger")
        val error = assertThrows(IllegalStateException::class.java) {
            commitOrderedSessionDeletions(
                ids = linkedSetOf("current", "one", "two", "three", "four"),
                currentSessionId = "current",
                deleteDurably = {
                    attempted += it
                    if (it == "three") throw failedUnlink
                },
                cleanupCommitted = {
                    commits.add(it)
                    throw failedLedger
                },
            )
        }
        assertSame(failedUnlink, error)
        assertEquals(listOf(failedLedger), error.suppressed.toList())
        assertEquals(listOf("one", "two", "three"), attempted)
        assertEquals(listOf(setOf("one", "two")), commits)
    }

    @Test fun partialBatchDeletionAlwaysKeepsCurrentSessionForLast() {
        val targets = linkedSetOf("current", "background-1", "background-2")
        assertEquals(
            listOf("background-1", "background-2", "current"),
            localSessionDeletionOrder(targets, "current"),
        )
        assertEquals(
            listOf("background-1", "background-2"),
            localSessionDeletionOrder(setOf("background-1", "background-2"), "current"),
        )
        assertEquals(listOf("current"), localSessionDeletionOrder(setOf("current"), "current"))
    }

    @Test fun navigationReportsAdmissionAndDeletionReportsActualIds() = runTest {
        val state = LocalRuntimeStateStore()
        val owner = Owner()
        val port = LocalSessionUiPortComposition(state, owner)
        assertEquals(UiCommandReceipt.Queued, port.submit(SessionUiCommand.Open("known")))
        assertEquals(UiCommandReceipt.NotAdmitted, port.submit(SessionUiCommand.Open("missing")))
        assertEquals(UiSessionDeletionReceipt.Deleted(setOf("known")), port.delete(setOf("known", "missing")))
        assertEquals(setOf("known", "missing"), owner.deleted)
    }
}
