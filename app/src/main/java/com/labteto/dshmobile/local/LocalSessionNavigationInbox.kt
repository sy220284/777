package com.labteto.dshmobile.local

import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import com.labteto.dshmobile.local.session.LocalSessionDomainModeCommand

/** Latest tap wins across the mode tabs and conversation history. */
internal sealed interface LocalSessionNavigationRequest {
    data class Mode(val value: LocalUsageMode) : LocalSessionNavigationRequest
    data class Session(
        val id: String,
        val settled: CompletableDeferred<Unit>? = null,
    ) : LocalSessionNavigationRequest
    data class ChatDomain(val command: LocalSessionDomainModeCommand) : LocalSessionNavigationRequest
}

/** A preview tracks this exact tap, not the destination or a transient loading flag. */
internal fun LocalSessionNavigationRequest.settlePreview() {
    if (this is LocalSessionNavigationRequest.Session) settled?.complete(Unit)
}

internal class LocalSessionNavigationInbox {
    private val latest = AtomicReference<LocalSessionNavigationRequest?>(null)
    fun offer(request: LocalSessionNavigationRequest) {
        latest.getAndSet(request)?.settlePreview()
    }
    fun take(): LocalSessionNavigationRequest? = latest.getAndSet(null)
    /** Non-consuming hint: a new tap supersedes an in-flight, not-yet-activated target. */
    fun hasPending(): Boolean = latest.get() != null
    fun clear() { take()?.settlePreview() }
    fun offerIfEmpty(request: LocalSessionNavigationRequest) {
        if (!latest.compareAndSet(null, request)) request.settlePreview()
    }
}
