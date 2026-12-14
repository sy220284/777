package com.labteto.dshmobile.local

import kotlinx.coroutines.CompletableDeferred

/** A preview tracks one tap. Equal session IDs must never stand in for one another. */
internal data class LocalSessionNavigationRequest(
    val id: String,
    val settled: CompletableDeferred<Unit>? = null,
) {
    fun settlePreview() { settled?.complete(Unit) }
}

/** One requested destination, retained through restore. Never perform IO or callbacks under lock. */
internal class LocalSessionNavigationInbox(private val foregroundLock: Any) {
    private var latest: LocalSessionNavigationRequest? = null
    private var pending = false

    fun offer(request: LocalSessionNavigationRequest) {
        val discarded = synchronized(foregroundLock) {
            val prior = latest.takeIf { pending }
            latest = request
            pending = true
            prior
        }
        discarded?.settlePreview()
    }

    fun take(): LocalSessionNavigationRequest? = synchronized(foregroundLock) {
        if (!pending) return@synchronized null
        pending = false
        latest
    }

    // Offer and the final foreground rebind must have the same linearization point.
    // Session IDs are not tickets: a second tap on B also invalidates the earlier B.
    fun isCurrent(request: LocalSessionNavigationRequest): Boolean =
        synchronized(foregroundLock) { latest === request && !pending }

    fun hasPending(): Boolean = synchronized(foregroundLock) { pending }

    fun clear() {
        val discarded = synchronized(foregroundLock) {
            val prior = latest
            latest = null
            pending = false
            prior
        }
        discarded?.settlePreview()
    }

    fun offerIfEmpty(request: LocalSessionNavigationRequest) {
        synchronized(foregroundLock) {
            if (!pending && latest === request) {
                pending = true
                return
            }
        }
        request.settlePreview()
    }
}
