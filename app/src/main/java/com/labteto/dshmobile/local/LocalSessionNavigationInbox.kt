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
internal class LocalSessionNavigationInbox {
    private var latest: LocalSessionNavigationRequest? = null
    private var pending = false

    fun offer(request: LocalSessionNavigationRequest) {
        val discarded = synchronized(this) {
            val prior = latest.takeIf { pending }
            latest = request
            pending = true
            prior
        }
        discarded?.settlePreview()
    }

    @Synchronized fun take(): LocalSessionNavigationRequest? {
        if (!pending) return null
        pending = false
        return latest
    }

    @Synchronized fun isCurrent(request: LocalSessionNavigationRequest): Boolean = latest === request
    @Synchronized fun hasPending(): Boolean = pending

    fun clear() {
        val discarded = synchronized(this) {
            val prior = latest
            latest = null
            pending = false
            prior
        }
        discarded?.settlePreview()
    }

    fun offerIfEmpty(request: LocalSessionNavigationRequest) {
        synchronized(this) {
            if (!pending && (latest == null || latest === request)) {
                latest = request
                pending = true
                return
            }
        }
        request.settlePreview()
    }
}
