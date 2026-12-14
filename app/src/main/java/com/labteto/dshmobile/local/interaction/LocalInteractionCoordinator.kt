package com.labteto.dshmobile.local.interaction

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import java.util.UUID

internal const val LOCAL_QUESTION_CANCELLED_RESPONSE = "用户取消了问题"
private const val LOCAL_QUESTION_EMPTY_RESPONSE = "用户未提供文字回答"

/**
 * Narrow state surface owned by one interaction runtime.
 *
 * Approval/question coordination must not know the aggregate app state. Implementations expose only
 * the interaction facts required by this lifecycle, so foreground and detached Work can share the
 * same semantics without receiving a writable application aggregate.
 */
internal interface LocalInteractionStatePort {
    fun pendingQuestion(): LocalQuestion?
    fun pendingApproval(): LocalApproval?
    fun setPendingApproval(approval: LocalApproval?)
    fun clearPendingApproval(requestId: String)
    fun setPendingQuestion(question: LocalQuestion?)
    fun clearPendingQuestion(requestId: String)
    fun clearPendingInteractions()
    fun deviceApprovalLeaseEnabled(): Boolean
    fun setDeviceApprovalLease(enabled: Boolean)
}

/**
 * Owns all user-mediated wait/response state for one local Harness run.
 *
 * One interaction mutex preserves the current UI contract of showing a single decision at a time.
 * UI approvals and questions bind to owner-issued waiter identities; model call IDs may be reused.
 */
internal class LocalInteractionCoordinator(
    private val state: LocalInteractionStatePort,
) {
    private data class ApprovalWaiter(
        val approval: LocalApproval,
        val response: CompletableDeferred<Boolean>,
    )

    private data class QuestionWaiter(
        val question: LocalQuestion,
        val response: CompletableDeferred<String>,
    )

    private val interactionMutex = Mutex()
    private val waiterLock = Any()
    private var approvalWaiter: ApprovalWaiter? = null
    private var questionWaiter: QuestionWaiter? = null
    private var cancellationGeneration = 0L

    internal fun pendingApproval(): LocalApproval? = state.pendingApproval()

    internal fun deviceApprovalLeaseEnabled(): Boolean = state.deviceApprovalLeaseEnabled()

    internal fun setDeviceApprovalLease(enabled: Boolean) {
        state.setDeviceApprovalLease(enabled)
    }

    suspend fun awaitApproval(approval: LocalApproval): Boolean {
        val generation = synchronized(waiterLock) { cancellationGeneration }
        interactionMutex.lock()
        try {
            val response = CompletableDeferred<Boolean>()
            val requestId = UUID.randomUUID().toString()
            val activeApproval = approval.copy(requestId = requestId)
            synchronized(waiterLock) {
                if (generation != cancellationGeneration) {
                    throw CancellationException("用户交互所属回合已取消")
                }
                check(approvalWaiter == null && questionWaiter == null) {
                    "已有用户交互正在等待处理"
                }
                approvalWaiter = ApprovalWaiter(activeApproval, response)
                // Publish under the same cancellation fence. Failure to publish must
                // not strand a waiter that blocks all later interactions.
                try {
                    state.setPendingApproval(activeApproval)
                    if (generation != cancellationGeneration) {
                        throw CancellationException("用户交互所属回合已取消")
                    }
                } catch (error: Throwable) {
                    approvalWaiter = null
                    runCatching { state.clearPendingApproval(requestId) }
                    throw error
                }
            }
            return try {
                response.await()
            } finally {
                synchronized(waiterLock) {
                    if (approvalWaiter?.approval?.requestId == requestId) approvalWaiter = null
                }
                state.clearPendingApproval(requestId)
            }
        } finally {
            interactionMutex.unlock()
        }
    }

    suspend fun awaitQuestion(question: LocalQuestion): String {
        val generation = synchronized(waiterLock) { cancellationGeneration }
        interactionMutex.lock()
        try {
            val response = CompletableDeferred<String>()
            val requestId = UUID.randomUUID().toString()
            val activeQuestion = question.copy(requestId = requestId)
            synchronized(waiterLock) {
                if (generation != cancellationGeneration) {
                    throw CancellationException("用户交互所属回合已取消")
                }
                check(approvalWaiter == null && questionWaiter == null) {
                    "已有用户交互正在等待处理"
                }
                questionWaiter = QuestionWaiter(activeQuestion, response)
                try {
                    state.setPendingQuestion(activeQuestion)
                    if (generation != cancellationGeneration) {
                        throw CancellationException("用户交互所属回合已取消")
                    }
                } catch (error: Throwable) {
                    questionWaiter = null
                    runCatching { state.clearPendingQuestion(requestId) }
                    throw error
                }
            }
            return try {
                response.await().trim().ifBlank { LOCAL_QUESTION_EMPTY_RESPONSE }
            } finally {
                synchronized(waiterLock) {
                    if (questionWaiter?.question?.requestId == requestId) questionWaiter = null
                }
                state.clearPendingQuestion(requestId)
            }
        } finally {
            interactionMutex.unlock()
        }
    }

    /** UI authority comes from this unresolved waiter, not from a possibly reused model call ID. */
    fun pendingApprovalForUi(): LocalApproval? = synchronized(waiterLock) {
        val waiter = approvalWaiter ?: return@synchronized null
        if (waiter.response.isCompleted || state.pendingApproval()?.requestId != waiter.approval.requestId) {
            return@synchronized null
        }
        waiter.approval
    }

    fun answerApprovalFromUi(requestId: String, approved: Boolean): Boolean = synchronized(waiterLock) {
        val waiter = approvalWaiter ?: return@synchronized false
        if (waiter.approval.requestId != requestId ||
            state.pendingApproval()?.requestId != requestId) return@synchronized false
        waiter.response.complete(approved)
    }

    fun pendingQuestionForUi(): LocalQuestion? = synchronized(waiterLock) {
        val waiter = questionWaiter ?: return@synchronized null
        if (waiter.response.isCompleted || state.pendingQuestion()?.requestId != waiter.question.requestId) null
        else waiter.question
    }

    /** Keep the exact waiter live during commit; future-only changes must not answer it. */
    fun resolveApprovalFromUi(
        requestId: String,
        answer: Boolean = true,
        commit: (LocalApproval) -> Boolean,
    ): Boolean = synchronized(waiterLock) {
        val waiter = approvalWaiter ?: return@synchronized false
        val pending = state.pendingApproval() ?: return@synchronized false
        if (waiter.response.isCompleted || waiter.approval.requestId != requestId || pending.requestId != requestId)
            return@synchronized false
        if (!commit(waiter.approval)) return@synchronized false
        !answer || waiter.response.complete(true)
    }

    fun answerQuestionFromUi(requestId: String, answer: String?): Boolean = synchronized(waiterLock) {
        val waiter = questionWaiter ?: return@synchronized false
        if (waiter.response.isCompleted || waiter.question.requestId != requestId ||
            state.pendingQuestion()?.requestId != requestId) return@synchronized false
        waiter.response.complete(answer?.trim() ?: LOCAL_QUESTION_CANCELLED_RESPONSE)
    }

    fun cancelAll() {
        synchronized(waiterLock) {
            cancellationGeneration += 1L
            state.clearPendingInteractions()
            approvalWaiter?.response?.complete(false)
            questionWaiter?.response?.cancel()
        }
    }
}
