package com.labteto.dshmobile.automation

import kotlinx.coroutines.awaitCancellation
import kotlinx.serialization.SerializationException
import java.io.IOException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class WebhookExecutionTest {
    @Test fun fullQueueDoesNotAcknowledgeOrAcquireAnExtraPermit() = runTest {
        val limiter = WebhookExecutionLimiter(1)
        assertTrue(limiter.tryAcquire())
        assertFalse(handOffWebhookRun(
            limiter, { error("no receipt") }, { _, _ -> error("not admitted") },
            acknowledge = { error("no response") }, launchExecution = { error("no job") },
        ))
        assertEquals(1, limiter.pendingCount())
    }

    @Test fun transportFailureOrJobCreationFailureCannotLeaveAnUnownedQueue() = runTest {
        for (failedResponse in listOf(true, false)) {
            val states = mutableListOf<WebhookRunStatus>()
            val limiter = WebhookExecutionLimiter(2)
            assertTrue(limiter.tryAcquire()) // A different request still owns one slot.
            var launches = 0
            val failed = runCatching {
                handOffWebhookRun(
                    limiter, { states.lastOrNull() }, { status, _ -> states += status },
                    acknowledge = { if (failedResponse) throw IOException("flush") },
                    launchExecution = { launches++; throw IOException("create") },
                )
            }
            assertEquals(if (failedResponse) "flush" else "create", failed.exceptionOrNull()?.message)
            assertEquals(if (failedResponse) 0 else 1, launches)
            assertEquals(listOf(WebhookRunStatus.QUEUED, WebhookRunStatus.CANCELLED), states)
            assertEquals(1, limiter.pendingCount())
        }
    }

    @Test fun cancellationDuringAcknowledgementDoesNotStartAnExecution() = runTest {
        val states = mutableListOf<WebhookRunStatus>()
        val limiter = WebhookExecutionLimiter(1)
        var launches = 0
        val handler = launch {
            handOffWebhookRun(
                limiter, { states.lastOrNull() }, { status, _ -> states += status },
                acknowledge = { coroutineContext[kotlinx.coroutines.Job]?.cancel() },
                launchExecution = { launches++; kotlinx.coroutines.Job().apply { complete() } },
            )
        }
        handler.join()
        assertTrue(handler.isCancelled)
        assertEquals(0, launches)
        assertEquals(listOf(WebhookRunStatus.QUEUED, WebhookRunStatus.CANCELLED), states)
        assertEquals(0, limiter.pendingCount())
    }

    @Test fun immediateCompletionOrQueuedCancellationTransfersExactlyOnePermit() = runTest {
        for (cancelled in listOf(true, false)) {
            val states = mutableListOf<WebhookRunStatus>()
            val limiter = WebhookExecutionLimiter(2)
            assertTrue(limiter.tryAcquire())
            assertTrue(handOffWebhookRun(
                limiter, { states.lastOrNull() }, { status, _ -> states += status },
                acknowledge = { assertEquals(WebhookRunStatus.QUEUED, states.single()) },
                launchExecution = {
                    if (cancelled) kotlinx.coroutines.Job().apply { cancel() }
                    else launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                        executeWebhookRun({ status, _, _ -> states += status }) { "ok" }
                    }
                },
            ))
            assertEquals(if (cancelled) listOf(WebhookRunStatus.QUEUED, WebhookRunStatus.CANCELLED)
                else listOf(WebhookRunStatus.QUEUED, WebhookRunStatus.RUNNING, WebhookRunStatus.COMPLETED), states)
            assertEquals(1, limiter.pendingCount())
        }
    }

    @Test fun startedRunTimeoutIsInterruptedOnceAndNeverResent() = runTest {
        val states = mutableListOf<WebhookRunStatus>()
        val limiter = WebhookExecutionLimiter(1)
        var executions = 0
        assertTrue(handOffWebhookRun(
            limiter, { states.lastOrNull() }, { status, _ -> states += status }, acknowledge = {},
            launchExecution = {
                launch {
                    executeWebhookRun({ status, _, _ -> states += status }) {
                        executions++
                        kotlinx.coroutines.withTimeout(10L) { awaitCancellation() }
                    }
                }
            },
        ))
        advanceUntilIdle()
        assertEquals(1, executions)
        assertEquals(listOf(WebhookRunStatus.QUEUED, WebhookRunStatus.RUNNING, WebhookRunStatus.INTERRUPTED), states)
        assertEquals(0, limiter.pendingCount())
    }


    @Test fun persistedWebhookStatusKeepsExistingWireValue() {
        val json = Json { encodeDefaults = true }
        val decoded = json.decodeFromString(
            WebhookRunResult.serializer(),
            """{"requestId":"r1","status":"queued","updatedAt":1}""",
        )

        assertEquals(WebhookRunStatus.QUEUED, decoded.status)
        assertTrue(
            json.encodeToString(WebhookRunResult.serializer(), decoded)
                .contains("\"status\":\"queued\""),
        )
    }

    @Test fun unknownPersistedWebhookStatusIsNotMisclassifiedAsFailed() {
        val json = Json { encodeDefaults = true }
        org.junit.Assert.assertThrows(SerializationException::class.java) {
            json.decodeFromString(
                WebhookRunResult.serializer(),
                """{"requestId":"r-future","status":"future_waiting","updatedAt":1}""",
            )
        }
    }

    @Test fun cancellationWhileRunningIsRecordedAndPropagated() = runTest {
        val states = mutableListOf<WebhookRunStatus>()
        val job = launch { executeWebhookRun({ state, _, _ -> states += state }) { awaitCancellation() } }
        runCurrent()
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertEquals(listOf(WebhookRunStatus.RUNNING, WebhookRunStatus.INTERRUPTED), states)
    }
    @Test fun cancellationBeforeWorkCompletesSettlesWithoutRetry() = runTest {
        val states = mutableListOf<WebhookRunStatus>()
        val job = launch {
            executeWebhookRun({ state, _, _ -> states += state }) {
                awaitCancellation()
            }
        }
        runCurrent()
        job.cancelAndJoin()
        assertEquals(listOf(WebhookRunStatus.RUNNING, WebhookRunStatus.INTERRUPTED), states)
    }
    @Test fun successfulRunStoresResult() = runTest {
        val states = mutableListOf<WebhookRunStatus>()
        var output: String? = null
        executeWebhookRun({ state, result, _ -> states += state; output = result }) { "done" }
        assertEquals(listOf(WebhookRunStatus.RUNNING, WebhookRunStatus.COMPLETED), states)
        assertEquals("done", output)
    }

    @Test fun failedCompletionReceiptDoesNotMisreportSuccessfulExternalWork() = runTest {
        val states = mutableListOf<WebhookRunStatus>()
        var executed = 0
        try {
            executeWebhookRun(update = { status, _, _ ->
                states += status
                if (status == WebhookRunStatus.COMPLETED) throw IOException("disk full")
            }) {
                executed++
                "success"
            }
            fail("完成回执存储失败应传出异常")
        } catch (expected: IOException) {
            assertEquals("disk full", expected.message)
        }
        assertEquals(1, executed)
        assertEquals(listOf(WebhookRunStatus.RUNNING, WebhookRunStatus.COMPLETED), states)
        assertFalse(WebhookRunStatus.FAILED in states)
    }

    @Test fun independentWebhookRunsMayOverlapAndAllSettle() = runTest {
        var active = 0
        var maxActive = 0
        val completed = mutableSetOf<Int>()
        val jobs = (0 until 8).map { index ->
            launch {
                executeWebhookRun(
                    update = { state, _, _ ->
                        if (state == WebhookRunStatus.COMPLETED) completed += index
                    },
                ) {
                    active += 1
                    maxActive = maxOf(maxActive, active)
                    try {
                        delay(1)
                        "done-$index"
                    } finally {
                        active -= 1
                    }
                }
            }
        }

        runCurrent()
        assertTrue(maxActive > 1)
        advanceUntilIdle()
        jobs.forEach { assertTrue(it.isCompleted) }
        assertEquals(0, active)
        assertEquals((0 until 8).toSet(), completed)
    }

    @Test fun failedRunDoesNotPoisonNextQueuedRun() = runTest {
        val firstStates = mutableListOf<WebhookRunStatus>()
        val secondStates = mutableListOf<WebhookRunStatus>()

        val first = launch {
            executeWebhookRun({ state, _, _ -> firstStates += state }) {
                error("boom")
            }
        }
        val second = launch {
            executeWebhookRun({ state, _, _ -> secondStates += state }) {
                "ok"
            }
        }

        advanceUntilIdle()
        assertTrue(first.isCompleted)
        assertTrue(second.isCompleted)
        assertEquals(listOf(WebhookRunStatus.RUNNING, WebhookRunStatus.FAILED), firstStates)
        assertEquals(listOf(WebhookRunStatus.RUNNING, WebhookRunStatus.COMPLETED), secondStates)
    }


    @Test fun executionLimiterRejectsOverflowAndRecoversCapacity() {
        val limiter = WebhookExecutionLimiter(3)

        assertTrue(limiter.tryAcquire())
        assertTrue(limiter.tryAcquire())
        assertTrue(limiter.tryAcquire())
        assertFalse(limiter.tryAcquire())
        assertEquals(3, limiter.pendingCount())

        assertTrue(limiter.release())
        assertEquals(2, limiter.pendingCount())
        assertTrue(limiter.tryAcquire())
        assertEquals(3, limiter.pendingCount())
    }

    @Test fun executionLimiterNeverUnderflowsOnExtraRelease() {
        val limiter = WebhookExecutionLimiter(1)

        assertFalse(limiter.release())
        assertEquals(0, limiter.pendingCount())
        assertTrue(limiter.tryAcquire())
        assertTrue(limiter.release())
        assertFalse(limiter.release())
        assertEquals(0, limiter.pendingCount())
    }

    @Test(expected = IllegalArgumentException::class)
    fun executionLimiterRejectsZeroCapacity() {
        WebhookExecutionLimiter(0)
    }


    @Test fun queuedCancellationCompletionIsRecognized() {
        assertTrue(
            shouldMarkWebhookQueuedCancellation(
                cause = kotlinx.coroutines.CancellationException("stop"),
                currentStatus = WebhookRunStatus.QUEUED,
            ),
        )
        assertFalse(
            shouldMarkWebhookQueuedCancellation(
                cause = kotlinx.coroutines.CancellationException("stop"),
                currentStatus = WebhookRunStatus.RUNNING,
            ),
        )
        assertFalse(
            shouldMarkWebhookQueuedCancellation(
                cause = IllegalStateException("boom"),
                currentStatus = WebhookRunStatus.QUEUED,
            ),
        )
    }

}
