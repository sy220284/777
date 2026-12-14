package com.labteto.dshmobile.local.presentation

import com.labteto.dshmobile.local.model.LocalMediaVideoPhase
import com.labteto.dshmobile.local.model.LocalMediaVideoTask
import com.labteto.dshmobile.local.model.LocalMediaVideoTransitions
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test

class LocalMediaReceiptHandoffTest {
    private fun video() = LocalMediaVideoTask(
        "receipt", "offer", "route", "local", "model", "profile", 1, 1, LocalMediaVideoPhase.SUBMITTING,
    )

    @Test fun cancellationDuringCommitSettlesExactlyThatUnsentReceipt() = runBlocking {
        val ownerJob = SupervisorJob()
        val owner = CoroutineScope(ownerJob + Dispatchers.Default)
        val stored = AtomicReference<LocalMediaVideoTask>()
        val starts = AtomicInteger()
        val failures = AtomicInteger()
        val page = launch {
            val caller = coroutineContext.job
            owner.admitMediaReceipt<LocalMediaVideoTask>(
                begin = { video().also { stored.set(it); caller.cancel() } },
                failed = { task, error ->
                    failures.incrementAndGet()
                    check(task.id == stored.get().id)
                    stored.set(LocalMediaVideoTransitions.submissionFailed(task, error, false, 2L))
                },
            ) { starts.incrementAndGet() }
        }
        page.join()
        ownerJob.complete()
        ownerJob.join()
        check(page.isCancelled && starts.get() == 0)
        check(failures.get() == 1 && stored.get().phase == LocalMediaVideoPhase.FAILED)
    }

    @Test fun closedOwnerCannotLeaveAPreparedReceiptWithoutAWitness() = runBlocking {
        val ownerJob = SupervisorJob()
        val owner = CoroutineScope(ownerJob + Dispatchers.Default)
        val settled = AtomicReference<String>()
        val starts = AtomicInteger()
        val page = launch {
            owner.admitMediaReceipt<String>(
                begin = { ownerJob.cancel(); "prepared" },
                failed = { id, _ -> settled.set(id) },
            ) { starts.incrementAndGet() }
        }
        page.join()
        check(page.isCancelled && starts.get() == 0 && settled.get() == "prepared")
    }

    @Test fun dismissalAfterHandoffDoesNotReplayOrReclassifySubmittedVideo() = runBlocking {
        withTimeout(10_000) {
            for (accepted in listOf(false, true)) {
                val ownerJob = SupervisorJob()
                val owner = CoroutineScope(ownerJob + Dispatchers.Default)
                val stored = AtomicReference(video())
                val starts = AtomicInteger()
                val sent = CompletableDeferred<Unit>()
                val release = CompletableDeferred<Unit>()
                try {
                    val page = launch {
                        owner.admitMediaReceipt<LocalMediaVideoTask>(
                            begin = { stored.get() },
                            failed = { _, failure ->
                                stored.set(LocalMediaVideoTransitions.submissionFailed(stored.get(), failure, true, 3L))
                            },
                        ) { task ->
                            starts.incrementAndGet()
                            sent.complete(Unit)
                            release.await()
                            if (accepted) stored.set(LocalMediaVideoTransitions.accepted(task, "provider-id", 2L))
                            throw IOException("No final response")
                        }
                        awaitCancellation()
                    }
                    sent.await()
                    page.cancelAndJoin()
                    release.complete(Unit)
                    ownerJob.complete()
                    ownerJob.join()
                    check(starts.get() == 1)
                    val expected = if (accepted) LocalMediaVideoPhase.QUEUED else LocalMediaVideoPhase.OUTCOME_UNKNOWN
                    check(stored.get().phase == expected)
                    check(LocalMediaVideoTransitions.recover(listOf(stored.get())).single() == stored.get())
                } finally {
                    ownerJob.cancel()
                }
            }
        }
    }
}
