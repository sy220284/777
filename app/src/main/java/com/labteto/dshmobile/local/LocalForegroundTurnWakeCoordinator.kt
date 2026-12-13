package com.labteto.dshmobile.local

import com.labteto.dshmobile.local.session.isArchivedRecord

import com.labteto.dshmobile.local.work.LocalRuntimeOwnershipPolicy
import com.labteto.dshmobile.local.runtime.LocalRuntimeStateStore
import com.labteto.dshmobile.local.runtime.LocalSessionRuntimeLease
import com.labteto.dshmobile.local.runtime.LocalSessionRuntimeKind
import com.labteto.dshmobile.local.runtime.LocalSessionRuntimeRegistry
import com.labteto.dshmobile.local.work.LocalWorkComposition
import com.labteto.dshmobile.local.work.LocalWorkRunRegistry
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Job

/**
 * App-level wake router for a recovered foreground inbox.
 *
 * Resume the visible conversation only. Archived records have no execution owner.
 */
@Singleton
internal class LocalForegroundTurnWakeCoordinator @Inject constructor(
    private val runtimeStateStore: LocalRuntimeStateStore,
    private val work: LocalWorkComposition,
    private val workRuns: LocalWorkRunRegistry,
) {
    internal fun startNextIfIdle(): Job? {
        val handle = runtimeStateStore.foregroundRunHandle
        if (handle.recoveryBlockedReason != null || handle.cancellationRequested) return null
        return synchronized(handle.lock) {
            val snapshot = runtimeStateStore.state.value
            val sessionId = runtimeStateStore.currentSessionId
            if (snapshot.sessionId != sessionId || snapshot.usageMode != LocalUsageMode.WORK ||
                snapshot.loading || snapshot.sessions.any { it.id == sessionId && it.isArchivedRecord() }
            ) return@synchronized null
            if (
                !LocalRuntimeOwnershipPolicy.allowVisibleQueuedTurn(
                    sessionTransitioning = runtimeStateStore.sessionTransitioning,
                    visibleRunActive = handle.job?.isCompleted == false,
                    liveWorkOwner = workRuns.live(sessionId) != null,
                )
            ) return@synchronized null

            val lease = LocalSessionRuntimeRegistry.tryAcquire(
                sessionId,
                LocalSessionRuntimeKind.FOREGROUND,
            ) ?: return@synchronized null
            handoffForegroundSessionLease(lease) { work.turnStarter.startNextResumed(lease) }
        }
    }
}

/** A turn owns the lease only after the lazy Job is returned successfully. */
internal fun handoffForegroundSessionLease(
    lease: LocalSessionRuntimeLease,
    start: () -> Job?,
): Job? = try {
    start().also { if (it == null) lease.close() }
} catch (error: Throwable) {
    lease.close()
    throw error
}
