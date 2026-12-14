package com.labteto.dshmobile.automation

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.supervisorScope

internal class AutomationTaskExecutionLease internal constructor(
    private val taskId: String,
) : AutoCloseable {
    private class Invocation(val delivery: AutomationDelivery, val job: Job) {
        @Volatile var stopped = false
    }

    @Volatile private var invocation: Invocation? = null

    /** Register before the durable recheck so a stop can win either side of the handoff. */
    suspend fun <T : Any> withDelivery(
        delivery: AutomationDelivery, stillOwner: () -> Boolean, execute: suspend () -> T,
    ): T? = supervisorScope {
        check(delivery.taskId == taskId && invocation == null)
        val child = async(start = CoroutineStart.LAZY) { execute() }
        val bound = Invocation(delivery, child)
        invocation = bound
        try {
            if (!stillOwner()) return@supervisorScope null
            child.await()
        } catch (cancelled: CancellationException) {
            currentCoroutineContext().ensureActive()
            if (!bound.stopped) throw cancelled
            null
        } finally {
            child.cancel()
            invocation = null
        }
    }

    fun stop(delivery: AutomationDelivery): Boolean {
        val active = invocation?.takeIf { it.delivery == delivery } ?: return false
        active.stopped = true
        active.job.cancel()
        return true
    }

    override fun close() {
        AutomationExecutionRegistry.release(taskId, this)
    }
}

/** Exclusion remains per plan. Only the named child may be interrupted, never the periodic Worker. */
internal object AutomationExecutionRegistry {
    private val owners = ConcurrentHashMap<String, AutomationTaskExecutionLease>()

    fun tryAcquire(taskId: String): AutomationTaskExecutionLease? {
        require(taskId.isNotBlank()) { "任务编号不能为空" }
        val owner = AutomationTaskExecutionLease(taskId)
        return owner.takeIf { owners.putIfAbsent(taskId, owner) == null }
    }

    fun stop(delivery: AutomationDelivery) = owners[delivery.taskId]?.stop(delivery) == true

    internal fun isRunning(taskId: String): Boolean = owners.containsKey(taskId)

    internal fun release(taskId: String, owner: AutomationTaskExecutionLease) {
        owners.remove(taskId, owner)
    }
}
