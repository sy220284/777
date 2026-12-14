package com.labteto.dshmobile.local.presentation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

/**
 * Never return a durable receipt to a cancellable page before the media owner takes responsibility.
 * Only the submitter can settle a cancellation before handoff. Afterwards only the owner can settle
 * it, using the existing provider-request markers, without repeating the request.
 */
internal suspend fun <T> CoroutineScope.admitMediaReceipt(
    begin: () -> T,
    failed: (T, Exception) -> Unit,
    execute: suspend (T) -> Unit,
): T = withContext(Dispatchers.IO) {
    val owner = this@admitMediaReceipt
    owner.ensureActive()
    val receipt = begin()
    try {
        ensureActive()
        owner.ensureActive()
    } catch (cancelled: CancellationException) {
        failed(receipt, CancellationException("已取消，尚未发送到服务商"))
        throw cancelled
    }
    // Install the failure handler before dispatch so an owner cancellation cannot skip cleanup.
    owner.launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            yield()
            execute(receipt)
        } catch (failure: Exception) {
            failed(receipt, failure)
            if (failure is CancellationException) throw failure
        }
    }
    receipt
}
