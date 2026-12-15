package com.labteto.dshmobile.automation

/** A resume uses only its own durable evidence, even after the conversation was moved. */
internal fun AutomationTask.bindReceiptSource(
    sessionId: String,
    resuming: Boolean,
    readAssociation: (String) -> String?,
): AutomationTask = copy(
    workSessionId = sessionId,
    activeRunProjectId = when {
        activeExecutionId.isNullOrBlank() -> null
        resuming -> projectForReceipt(sessionId)
        else -> readAssociation(sessionId)?.takeIf(String::isNotBlank)
    },
)

internal fun AutomationTask.projectForReceipt(sessionId: String?): String? =
    activeRunProjectId?.takeIf { !sessionId.isNullOrBlank() && sessionId == workSessionId }


/** A scheduled Worker may claim only a fresh schedule or an interrupted, durable run. */
internal fun mayStartScheduledAutomation(task: AutomationTask, generation: Long): Boolean =
    !task.isReadOnlyArchive && task.scheduleGeneration == generation &&
        task.status in setOf(AutomationStatus.SCHEDULED, AutomationStatus.RUNNING)

/**
 * Generation fences edits, but not two executions of the SAME schedule generation.
 * Check the original durable startedAt as well, within AutomationStore.updateIf's lock,
 * so an old Worker cannot settle a newer run or settle twice after restart.
 * Manual runs retain the scheduled task's lastRunAt/status, but use their
 * durable WorkManager request UUID as an independent settlement capability.
 * Editing/replacing a manual request revokes the old UUID before enqueuing
 * its replacement. A stale Worker cannot publish even within one generation.
 */
internal fun ownsAutomationSettlement(
    task: AutomationTask,
    generation: Long,
    startedAt: Long,
    manualRun: Boolean,
    manualExecutionId: String? = null,
    executionId: String? = null,
): Boolean = task.activeExecutionId == executionId && !task.isReadOnlyArchive && task.scheduleGeneration == generation &&
    (if (manualRun) {
        !manualExecutionId.isNullOrBlank() && task.activeManualRunId == manualExecutionId &&
            task.activeManualStartedAt == startedAt
    } else {
        task.status == AutomationStatus.RUNNING && task.lastRunAt == startedAt
    })

/** A one-off manual receipt must never replace an already armed scheduled chain. */
internal fun mayEnqueueNextAfterAutomationSettlement(
    manualRun: Boolean,
    updated: AutomationTask?,
    nextRunAt: Long?,
): Boolean = !manualRun && updated?.status == AutomationStatus.SCHEDULED && !updated.isReadOnlyArchive &&
    nextRunAt != null &&
    (usesChainedAutomationScheduling(updated) || updated.recurringMinutes == null)

/** A second block during an approval continuation still belongs to the original trigger. */
internal fun AutomationTask.approvalAfterBlock(
    manualRun: Boolean,
    sessionId: String?,
    sequence: Long?,
    detail: String,
): AutomationPendingApproval? {
    val execution = activeExecutionId?.takeIf(String::isNotBlank) ?: return pendingApproval
    if (sequence == null || sessionId.isNullOrBlank() || workSessionId != sessionId) return pendingApproval
    return AutomationPendingApproval(
        execution, scheduleGeneration, sessionId, sequence, pendingApproval?.manual ?: manualRun, detail,
    )
}

/** A manual WorkRequest may be continuing a scheduled approval rather than a manual run.
 * Only a durable terminal sequence closes that wait. Admission failures and uncertain results
 * must not free a different execution or skip the previously scheduled interval.
 */
internal fun AutomationTask.failedRunSnapshot(
    manualRun: Boolean,
    sessionId: String?,
    finalizedBlockSequence: Long?,
    receiptStatus: AutomationStatus,
    finished: Long,
): AutomationTask {
    val finalized = reviewableApproval?.takeIf {
        manualRun && it.blockedSequence == finalizedBlockSequence && it.sessionId == sessionId &&
            it.executionId == activeExecutionId
    }
    val advance = !manualRun || finalized?.manual == false
    val next = when {
        !advance || recurringMinutes == null -> nextRunAt
        usesChainedAutomationScheduling(this) -> requireNotNull(nextAnchoredAutomationRun(this, finished))
        else -> checkedAutomationFutureMillis(finished, recurringMinutes, "任务周期")
    }
    return copy(
        activeExecutionId = null,
        activeRunProjectId = if (finalized == null && pendingApproval != null) activeRunProjectId else null,
        activeManualRunId = if (manualRun) null else activeManualRunId,
        activeManualStartedAt = if (manualRun) null else activeManualStartedAt,
        pendingApproval = if (finalized != null) null else pendingApproval,
        // A rejected or unrelated receipt must not detach the review from its original session.
        workSessionId = if (pendingApproval != null) workSessionId else sessionId ?: workSessionId,
        status = when {
            !advance -> status
            recurringMinutes != null -> AutomationStatus.SCHEDULED
            else -> receiptStatus
        },
        nextRunAt = next,
        failureStreak = if (advance) failureStreak.saturatingIncrement() else failureStreak,
    ).honorPauseAfterRun()
}
