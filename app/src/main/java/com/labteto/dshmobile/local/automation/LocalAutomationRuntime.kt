package com.labteto.dshmobile.local.automation

import com.labteto.dshmobile.local.runtime.LocalAutomationWorkException
import com.labteto.dshmobile.local.runtime.LocalHarnessBlockedException
import com.labteto.dshmobile.local.work.LocalWorkAutomationExecutionPort
import javax.inject.Inject
import com.labteto.dshmobile.local.runtime.LocalAutomationTrigger
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import javax.inject.Singleton

/** Scheduled and Webhook tasks are the only executable automation requests. */
@Singleton
class LocalAutomationRuntime @Inject internal constructor(
    private val workExecution: LocalWorkAutomationExecutionPort,
) {
    internal suspend fun runPrompt(text: String, timeoutMillis: Long = 5 * 60_000L): String {
        val result = runWork(text = text, timeoutMillis = timeoutMillis)
        return when (result.status) {
            LocalAutomationRunStatus.DELIVERED, LocalAutomationRunStatus.SKIPPED -> result.output
            LocalAutomationRunStatus.BLOCKED -> throw LocalHarnessBlockedException(
                result.detail ?: result.output,
                result.sessionId,
            )
            LocalAutomationRunStatus.CANCELLED -> throw CancellationException(
                result.detail ?: result.output,
            )
            LocalAutomationRunStatus.FAILED -> throw LocalAutomationWorkException(
                result.detail ?: result.output,
                result.sessionId,
            )
        }
    }

    internal fun projectForReceipt(sessionId: String): String? = workExecution.projectForReceipt(sessionId)

    internal suspend fun prepareWorkSession(text: String, preferredSessionId: String? = null, recoverInterrupted: Boolean = false): String =
        workExecution.prepareSession(text, preferredSessionId, recoverInterrupted)
    internal suspend fun runWork(
        text: String,
        preferredSessionId: String? = null,
        timeoutMillis: Long = 5 * 60_000L,
        recoverInterrupted: Boolean = false,
        trigger: LocalAutomationTrigger? = null,
    ): LocalAutomationRunResult = withContext(trigger ?: EmptyCoroutineContext) {
        workExecution.run(
            text = text,
            preferredSessionId = preferredSessionId,
            timeoutMillis = timeoutMillis,
            recoverInterrupted = recoverInterrupted,
        )
    }.let { result ->
        LocalAutomationRunResult(
            sessionId = result.sessionId,
            output = result.output,
            status = result.status,
            detail = result.detail,
            approvalBlockSequence = result.approvalBlockSequence,
        )
    }
}
