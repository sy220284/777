package com.labteto.dshmobile.local

import com.labteto.dshmobile.harness.jobs.JobSnapshot
import com.labteto.dshmobile.local.jobs.LocalJobManager
import com.labteto.dshmobile.local.jobs.LocalPersistentJobStore
import com.labteto.dshmobile.local.session.LocalSessionDeletionCleanup
import java.io.File
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalSessionJobDeletionTest {
    @get:Rule val temporary = TemporaryFolder()

    private val jobs = listOf(
        JobSnapshot(id = "old", label = "gone", status = "interrupted", ownerId = "deleted",
            resumeKind = "web_fetch", resumePayload = """{"session_id":"deleted"}"""),
        JobSnapshot(id = "keep", label = "live", status = "completed", ownerId = "survivor", output = "receipt"),
        JobSnapshot(id = "other", label = "unowned", status = "completed", output = "unrelated"),
    )

    @Test
    fun acknowledgedRemovalCannotResurrectFromRecoveryCopy() = runTest {
        val file = temporary.newFolder().resolve("jobs.json")
        val store = LocalPersistentJobStore(file, Json)
        store.write(jobs)
        val manager = LocalJobManager(this, store) {}
        manager.removeOwnedAndJoin(setOf("deleted"))
        assertEquals(jobs.drop(1), store.read())
        assertTrue(file.delete())
        val restored = LocalPersistentJobStore(file, Json)
        assertEquals(jobs.drop(1), restored.read())
        assertTrue(LocalJobManager(this, restored) {}.resumableSnapshots().isEmpty())
    }

    @Test
    fun failedPrimaryWriteIsVisibleAndTheRetryStillPersistsAnAlreadyForgottenOwner() = runTest {
        val file = temporary.newFolder().resolve("jobs.json")
        val store = LocalPersistentJobStore(file, Json)
        store.write(jobs)
        val manager = LocalJobManager(this, store) {}
        val before = file.readText()
        file.writeText("damaged during deletion")
        val failure = runCatching { manager.removeOwnedAndJoin(setOf("deleted")) }
        assertTrue(failure.isFailure)
        assertEquals("damaged during deletion", file.readText())
        assertTrue(manager.resumableSnapshots().isEmpty())
        file.writeText(before)
        manager.removeOwnedAndJoin(setOf("deleted"))
        assertEquals(jobs.drop(1), store.read())
        assertTrue(file.delete())
        assertEquals(jobs.drop(1), store.read())
    }

    @Test
    fun backupFailureLeavesIntentUntilRestartRepairsBothCopiesWithoutLosingSurvivors() = runTest {
        val root = temporary.newFolder()
        val file = File(root, "jobs.json")
        val store = LocalPersistentJobStore(file, Json)
        store.write(jobs)
        val manager = LocalJobManager(this, store) {}
        val sessions = root.resolve("sessions").apply { mkdir() }
        fun cleanup(owner: LocalJobManager) = LocalSessionDeletionCleanup(
            sessions, {}, {}, clearJobs = owner::removeStoppedOwned,
        )
        cleanup(manager).markIntent("deleted")
        // Fail precisely between the two durable replacements. The former backup still
        // contains the deleted row, while the primary already contains only survivors.
        val block = root.resolve("jobs.json.bak.commit.tmp").apply { mkdir() }
        assertEquals("deleted", cleanup(manager).recoverPending().single().first)
        val marker = sessions.resolve(".pending-deletions/deleted.pending")
        assertTrue(marker.isFile)
        assertEquals(jobs.drop(1), store.read())
        assertTrue(root.resolve("jobs.json.bak").readText().contains("deleted"))
        assertTrue(block.delete())
        val restarted = LocalJobManager(this, LocalPersistentJobStore(file, Json)) {}
        assertTrue(cleanup(restarted).recoverPending().isEmpty())
        assertFalse(marker.exists())
        assertTrue(cleanup(restarted).recoverPending().isEmpty())
        assertTrue(file.delete())
        assertEquals(jobs.drop(1), LocalPersistentJobStore(file, Json).read())
    }

    @Test
    fun aLiveOwnerMustBeJoinedBeforeSynchronousDeletion() = runTest {
        val manager = LocalJobManager(this) {}
        manager.start("still running", ownerSessionId = "live") { _, _ -> kotlinx.coroutines.awaitCancellation() }
        assertTrue(runCatching { manager.removeStoppedOwned(setOf("live")) }.isFailure)
        assertEquals("live", manager.snapshots().single().ownerId)
        manager.stopOwnedAndJoin(setOf("live"))
        manager.removeStoppedOwned(setOf("live"))
        assertTrue(manager.snapshots().isEmpty())
    }

    @Test
    fun unreadableOriginalOrFallbackCannotBeInterpretedAsEmptyStorage() {
        for (name in listOf("jobs.json", "jobs.json.bak")) {
            val root = temporary.newFolder()
            val file = File(root, "jobs.json")
            val unreadable = root.resolve(name).apply { mkdir() }
            val store = LocalPersistentJobStore(file, Json)
            assertTrue(runCatching { store.read() }.isFailure)
            assertTrue(runCatching { store.writeAfterOwnerRemoval(emptyList()) }.isFailure)
            assertTrue(unreadable.isDirectory)
        }
    }
}
