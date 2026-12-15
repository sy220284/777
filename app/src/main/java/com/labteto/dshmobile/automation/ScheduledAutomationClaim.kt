package com.labteto.dshmobile.automation

import java.util.UUID

internal sealed interface ScheduledClaim {
    data object Wait : ScheduledClaim
    data object Stale : ScheduledClaim
    data class Owned(val task: AutomationTask, val recovering: Boolean) : ScheduledClaim
}

/**
 * The scheduled occurrence, durable manual claim and approval must be compared in the SAME
 * store transaction. A scheduled worker cannot consume a queued manual UUID during handoff.
 * A re-delivered request can recover only its original occurrence and execution identity.
 */
internal fun AutomationStore.claimScheduledRun(
    id: String,
    generation: Long,
    scheduledFor: Long?,
    now: Long,
): ScheduledClaim {
    var outcome: ScheduledClaim = ScheduledClaim.Stale
    updateIf(id, predicate = { current ->
        when {
            !mayStartScheduledAutomation(current, generation) -> false
            scheduledFor != null && scheduledFor != current.nextRunAt -> false
            current.pendingApproval != null || current.activeManualRunId != null ||
                current.activeManualStartedAt != null ||
                (current.status == AutomationStatus.SCHEDULED && current.nextRunAt > now) -> {
                outcome = ScheduledClaim.Wait
                false
            }
            else -> true
        }
    }) { current ->
        val recovering = current.status == AutomationStatus.RUNNING
        val task = current.copy(
            status = AutomationStatus.RUNNING,
            activeExecutionId = if (recovering) current.activeExecutionId else UUID.randomUUID().toString(),
            activeRunProjectId = if (recovering) current.activeRunProjectId else null,
            lastRunAt = if (recovering) current.lastRunAt ?: now else now,
            lastResult = null,
            lastError = null,
        )
        outcome = ScheduledClaim.Owned(task, recovering)
        task
    }
    return outcome
}
