package com.labteto.dshmobile.local.runtime

import com.labteto.dshmobile.local.LocalStartupPhase
import com.labteto.dshmobile.observability.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Owned only by the main-process Kernel. A waiting screen or worker never owns the opener. */
internal class LocalRuntimeStartupGate(
    private val scope: CoroutineScope,
    private val openStorage: () -> Unit,
    private val bindRuntime: () -> Unit,
) {
    private val phase = MutableStateFlow(LocalStartupPhase.PENDING)
    val state = phase.asStateFlow()

    fun start() = begin(LocalStartupPhase.PENDING)
    fun retryStorage() = begin(LocalStartupPhase.STORAGE_FAILED)

    private fun begin(expected: LocalStartupPhase) {
        if (!phase.compareAndSet(expected, LocalStartupPhase.OPENING_STORAGE)) return
        scope.launch(Dispatchers.IO) {
            try {
                openStorage()
                // Storage has been published. Binding can create observers and must never be replayed.
                phase.value = LocalStartupPhase.BINDING
                bindRuntime()
                phase.value = LocalStartupPhase.READY
            } catch (error: Exception) {
                val failed = if (phase.value == LocalStartupPhase.OPENING_STORAGE)
                    LocalStartupPhase.STORAGE_FAILED else LocalStartupPhase.BINDING_FAILED
                phase.value = failed
                AppLog.error("LocalRuntimeKernel", "startup=$failed cause_type=${error.javaClass.simpleName}")
                if (error is CancellationException) throw error
            }
        }
    }

    /** A timeout concerns only this caller. WorkManager may retry; it must not resolve the graph. */
    suspend fun awaitReady(timeoutMillis: Long): Boolean = withTimeoutOrNull(timeoutMillis) {
        state.first {
            it == LocalStartupPhase.READY || it == LocalStartupPhase.STORAGE_FAILED ||
                it == LocalStartupPhase.BINDING_FAILED
        } == LocalStartupPhase.READY
    } ?: false
}
