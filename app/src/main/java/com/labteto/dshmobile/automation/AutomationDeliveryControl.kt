package com.labteto.dshmobile.automation

/** Leave the current execution and its review untouched. A terminal settlement consumes the flag. */
internal fun AutomationTask.honorPauseAfterRun(): AutomationTask {
    if (!pauseAfterRun || activeExecutionId != null || pendingApproval != null) return this
    return copy(
        status = if (status == AutomationStatus.SCHEDULED) AutomationStatus.PAUSED else status,
        pauseAfterRun = false,
    )
}

internal fun AutomationStore.pauseAfterDelivery(delivery: AutomationDelivery): AutomationTask? =
    updateIf(delivery.taskId, predicate = { it.delivery == delivery && it.canPauseAfterRun }) {
        it.copy(pauseAfterRun = true)
    }

internal fun AutomationStore.stopDelivery(delivery: AutomationDelivery, finished: Long): AutomationTask? =
    updateIf(delivery.taskId, predicate = { it.delivery == delivery }) { task ->
        task.endOccurrence(
            delivery.executionId, delivery.startedAt, finished,
            advance = delivery.manualRunId == null || task.reviewableApproval?.manual == false,
            reason = "已停止本次执行",
        )
    }

internal fun AutomationStore.rejectReview(key: AutomationReviewKey, finished: Long): AutomationTask? =
    updateIf(key.taskId, predicate = { it.reviewKey == key }) { task ->
        val approval = requireNotNull(task.reviewableApproval)
        val started = task.runReceipts.lastOrNull { it.executionId == key.executionId }?.startedAt
            ?: task.lastRunAt?.takeUnless { approval.manual } ?: finished
        task.endOccurrence(key.executionId, started, finished, advance = !approval.manual, reason = "已拒绝本次操作")
    }

private fun AutomationTask.endOccurrence(
    execution: String, started: Long, finished: Long, advance: Boolean, reason: String,
): AutomationTask {
    val next = when {
        !advance || recurringMinutes == null -> nextRunAt
        usesChainedAutomationScheduling(this) -> requireNotNull(nextAnchoredAutomationRun(this, finished))
        else -> checkedAutomationFutureMillis(finished, recurringMinutes, "任务周期")
    }
    return copy(
        activeExecutionId = null, activeManualRunId = null, activeManualStartedAt = null, pendingApproval = null,
        activeRunProjectId = null,
        status = when {
            !advance -> status
            recurringMinutes == null -> AutomationStatus.CANCELLED
            else -> AutomationStatus.SCHEDULED
        },
        nextRunAt = next,
        lastError = reason,
        runReceipts = appendAutomationReceipt(
            runReceipts,
            AutomationRunReceipt(
                startedAt = started, finishedAt = finished, status = AutomationStatus.CANCELLED,
                sessionId = workSessionId, executionId = execution, errorPreview = reason,
                projectId = projectForReceipt(workSessionId),
            ),
        ),
    ).honorPauseAfterRun()
}
