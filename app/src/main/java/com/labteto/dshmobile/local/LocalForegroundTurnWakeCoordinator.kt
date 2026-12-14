package com.labteto.dshmobile.local

import com.labteto.dshmobile.local.session.isArchivedRecord

import com.labteto.dshmobile.local.model.LocalModelGateway
import com.labteto.dshmobile.local.work.LocalWorkResumeAdmission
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
    private val modelGateway: LocalModelGateway,
) {
    internal suspend fun startNextIfIdle(): Job? = startNextIfIdle { true }

    internal suspend fun startNextIfIdle(canStart: () -> Boolean): Job? {
        val sessionId = runtimeStateStore.currentSessionId
        return LocalWorkResumeAdmission.check(modelGateway::hasCredential) { admission ->
            startChecked(sessionId, canStart, admission)
        }
    }

    private fun startChecked(
        sessionId: String,
        canStart: () -> Boolean,
        admission: LocalWorkResumeAdmission,
    ): Job? {
        val handle = runtimeStateStore.foregroundRunHandle
        return synchronized(handle.lock) {
            if (!canStart() || runtimeStateStore.currentSessionId != sessionId ||
                handle.recoveryBlockedReason != null || handle.cancellationRequested
            ) return@synchronized null
            val snapshot = runtimeStateStore.state.value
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
            handoffForegroundSessionLease(lease) { work.turnStarter.startNextResumed(lease, admission) }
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
