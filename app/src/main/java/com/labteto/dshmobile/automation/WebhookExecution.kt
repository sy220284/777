package com.labteto.dshmobile.automation

import java.util.concurrent.atomic.AtomicInteger
import com.labteto.dshmobile.observability.AppLog
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CancellationException

internal suspend fun executeWebhookRun(
    update: (status: WebhookRunStatus, result: String?, error: String?) -> Unit,
    run: suspend () -> String,
) {
    update(WebhookRunStatus.RUNNING, null, null)
    val output = try {
        run()
    } catch (cancelled: CancellationException) {
        // RUNNING means the action could have reached external systems already.
        // Unlike an unstarted queued request, cancellation cannot prove no side effect.
        update(WebhookRunStatus.INTERRUPTED, null, "Webhook 执行中断，外部副作用可能已发生，请先核实")
        throw cancelled
    } catch (error: Exception) {
        update(WebhookRunStatus.FAILED, null, error.message ?: error::class.java.simpleName)
        return
    }
    // This is outside the execution catch: receipt persistence is not the run's outcome.
    // A successful side effect must never be rewritten to FAILED if its receipt fails.
    update(WebhookRunStatus.COMPLETED, output, null)
}


internal class WebhookExecutionLimiter(
    private val maxPending: Int,
) {
    private val pending = AtomicInteger(0)

    init {
        require(maxPending in 1..1_024) { "Webhook 等待队列上限必须在 1..1024 之间" }
    }

    fun tryAcquire(): Boolean {
        while (true) {
            val current = pending.get()
            if (current >= maxPending) return false
            if (pending.compareAndSet(current, current + 1)) return true
        }
    }

    fun release(): Boolean {
        while (true) {
            val current = pending.get()
            if (current <= 0) return false
            if (pending.compareAndSet(current, current - 1)) return true
        }
    }

    fun pendingCount(): Int = pending.get()
}


internal fun shouldMarkWebhookQueuedCancellation(
    cause: Throwable?,
    currentStatus: WebhookRunStatus?,
): Boolean =
    cause is CancellationException && currentStatus == WebhookRunStatus.QUEUED

/** The request owns the permit and queued receipt until the execution Job takes both. */
internal suspend fun handOffWebhookRun(
    limiter: WebhookExecutionLimiter,
    status: () -> WebhookRunStatus?,
    update: (WebhookRunStatus, String?) -> Unit,
    acknowledge: () -> Unit,
    launchExecution: () -> Job,
): Boolean {
    currentCoroutineContext().ensureActive()
    if (!limiter.tryAcquire()) return false
    var handedOff = false
    try {
        update(WebhookRunStatus.QUEUED, null)
        currentCoroutineContext().ensureActive()
        acknowledge()
        currentCoroutineContext().ensureActive()
        val job = launchExecution()
        job.invokeOnCompletion { cause ->
            try {
                if (shouldMarkWebhookQueuedCancellation(cause, status())) {
                    update(WebhookRunStatus.CANCELLED, "Webhook 服务已停止")
                }
            } catch (error: Exception) {
                AppLog.error("HarnessWebhookService", "Webhook 取消回执提交失败", error)
            } finally {
                limiter.release()
            }
        }
        handedOff = true
        return true
    } finally {
        if (!handedOff) {
            try {
                // This handler never launched work. Preserve a terminal receipt if another
                // service generation has already reconciled this abandoned request.
                if (status() == WebhookRunStatus.QUEUED) {
                    update(WebhookRunStatus.CANCELLED, "Webhook 请求未完成交接，任务未启动")
                }
            } catch (error: Exception) {
                AppLog.error("HarnessWebhookService", "Webhook 未启动回执提交失败", error)
            } finally {
                limiter.release()
            }
        }
    }
}
