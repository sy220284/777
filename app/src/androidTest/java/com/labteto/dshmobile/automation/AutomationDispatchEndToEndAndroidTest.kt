package com.labteto.dshmobile.automation

import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkManager
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Actual WorkManager -> Hilt Worker -> durable task receipt, without paid model calls.
 * A persisted Work task with an empty prompt fails input validation before opening a session.
 * This is dispatch-and-settlement E2E, not successful AI task completion latency.
 */
class AutomationDispatchEndToEndAndroidTest {
    @Test fun scheduledTaskDispatchAndPersistedFailureReceiptLatency() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        // Use the exact Hilt-owned singleton Store and Scheduler that the real
        // WorkManager Worker uses. A second Store instance violates the single
        // durable owner contract and races its WAL/read-write transactions.
        val owner = dagger.hilt.android.EntryPointAccessors.fromApplication(
            context.applicationContext,
            HarnessAutomationWorker.WorkerEntryPoint::class.java,
        )
        val store = owner.automationStore()
        val scheduler = owner.automationScheduler()
        val manager = WorkManager.getInstance(context)
        // Ten independent instrumentation rounds still collect 30 real WorkManager
        // receipts per emulator. Submitting 100+ immediate jobs within one test run
        // may trigger OS JobScheduler quotas and contaminate later rounds.
        val samplesPerInvocation = 3
        val measurements = mutableListOf<Double>()
        val prefix = "perf-e2e-" + UUID.randomUUID().toString().take(8)
        try {
            repeat(samplesPerInvocation) { index ->
                val id = "$prefix-$index"
                val start = SystemClock.elapsedRealtimeNanos()
                // The public editor rejects blank input. Exercise recovery of a malformed
                // pre-existing Work definition via the real dispatch and settlement path.
                val admitted = store.upsert(AutomationTask(
                    id = id, prompt = "", createdAt = System.currentTimeMillis(),
                    nextRunAt = System.currentTimeMillis(), scheduleType = AutomationScheduleType.ONCE,
                    notify = false,
                )).admitted
                enqueueAutomationOneTime(manager, id, admitted.scheduleGeneration, admitted.nextRunAt)
                val workName = HarnessAutomationScheduler.workName(
                    id, requireNotNull(store.get(id)).scheduleGeneration
                )
                val task: AutomationTask = try {
                    withTimeout(60_000L) {
                        var settled: AutomationTask? = null
                        while (settled == null) {
                            val current = store.get(id)
                            if (current?.status == AutomationStatus.FAILED &&
                                current.runReceipts.lastOrNull()?.status == AutomationStatus.FAILED) {
                                settled = current
                            } else {
                                delay(100)
                            }
                        }
                        requireNotNull(settled)
                    }
                } catch (timedOut: kotlinx.coroutines.TimeoutCancellationException) {
                    // Differentiate scheduling delays from Worker/settlement defects.
                    // Never turn a timeout into a synthetic successful measurement.
                    val snapshot = store.get(id)
                    val infos = manager.getWorkInfosForUniqueWork(workName).get()
                    throw AssertionError(
                        "Real WorkManager did not settle after 60s: " +
                            "taskStatus=${snapshot?.status} receipts=${snapshot?.runReceipts?.size} " +
                            "lastError=${snapshot?.lastError?.take(160)} " +
                            "workStates=${infos.map { it.state }} " +
                            "attempts=${infos.map { it.runAttemptCount }} " +
                            "workerIds=${infos.map { it.id }}",
                        timedOut,
                    )
                }
                assertEquals(1, task.runReceipts.size)
                assertNotNull(task.lastError)
                assertTrue(task.lastError!!.contains("提示词不能为空"))
                assertEquals(null, task.workSessionId)
                val infos = manager.getWorkInfosForUniqueWork(
                    HarnessAutomationScheduler.workName(id, task.scheduleGeneration)
                ).get()
                assertTrue("WorkManager request must exist", infos.isNotEmpty())
                measurements += (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000.0
                scheduler.cancel(id)
            }
            val sorted = measurements.sorted()
            fun percentile(fraction: Double): Double =
                sorted[(kotlin.math.ceil(fraction * sorted.size).toInt() - 1).coerceIn(0, sorted.lastIndex)]
            val line = String.format(Locale.US,
                "ANDROID_PERF api=%d scenario=automation_real_workmanager_fail_closed_e2e " +
                    "samples=%d p50_ms=%.3f p95_ms=%.3f",
                Build.VERSION.SDK_INT, sorted.size, percentile(0.5), percentile(0.95))
            InstrumentationRegistry.getInstrumentation().sendStatus(2,
                Bundle().apply { putString("stream", line) })
            val dir = File(context.getExternalFilesDir(null), "work-timeline-review")
            check(dir.isDirectory || dir.mkdirs())
            File(dir, "automation-dispatch-api${Build.VERSION.SDK_INT}.txt").writeText(line + "\n")
        } finally {
            (0 until samplesPerInvocation).forEach { scheduler.cancel("$prefix-$it") }
        }
    }
}
