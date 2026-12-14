package com.labteto.dshmobile.local.work

import com.labteto.dshmobile.local.interaction.LocalApproval
import com.labteto.dshmobile.local.interaction.LocalApprovalMode
import com.labteto.dshmobile.local.interaction.LocalApprovalPreferences
import com.labteto.dshmobile.local.interaction.LocalInteractionCoordinator
import com.labteto.dshmobile.local.interaction.redactedTarget
import com.labteto.dshmobile.local.runtime.LocalRuntimeStateStore
import com.labteto.dshmobile.local.session.LocalSessionEventLog
import com.labteto.dshmobile.local.session.LocalSessionEventLogRegistry
import com.labteto.dshmobile.local.uiBindingIdentity
import com.labteto.dshmobile.uicontract.ApprovalPolicyUiPort
import com.labteto.dshmobile.uicontract.UiApprovalChange
import com.labteto.dshmobile.uicontract.UiApprovalOrigin
import com.labteto.dshmobile.uicontract.UiApprovalReview
import com.labteto.dshmobile.uicontract.UiApprovalScope
import com.labteto.dshmobile.uicontract.UiApprovalTarget
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Work owns approval policy changes; shared capabilities own preferences, waits and durable logs. */
@Singleton
class LocalWorkApprovalCoordinator @Inject internal constructor(
    private val preferences: LocalApprovalPreferences,
    private val events: LocalSessionEventLogRegistry,
    private val runtime: LocalRuntimeStateStore,
    private val runs: LocalWorkRunRegistry,
) : ApprovalPolicyUiPort {
    init {
        runtime.bindApprovalPreferences(preferences)
        runs.bindApprovalPreferences(preferences)
    }

    // Run attach/detach, foreground activation and the approval UI use the same admission lock.
    private var revision = 0L

    private data class Target(
        val interactions: LocalInteractionCoordinator,
        val log: LocalSessionEventLog,
        val pending: LocalApproval? = interactions.pendingApprovalForUi(),
    )

    private fun targets(): List<Target> = buildList {
        runs.forEachBinding { add(Target(it.interactions, it.eventLog)) }
        val state = runtime.state.value
        if (state.sessionId.isNotBlank() && !state.loading && !runtime.sessionTransitioning &&
            state.sessionId == runtime.currentSessionId &&
            (runs[state.sessionId] == null || runtime.foregroundInteractions.pendingApprovalForUi() != null)
        ) add(Target(runtime.foregroundInteractions, events.get(state.sessionId)))
    }

    private fun originTarget(origin: UiApprovalOrigin, active: List<Target>): Target? {
        val state = runtime.state.value
        if (state.loading || runtime.sessionTransitioning || state.sessionId != origin.identity.sessionId ||
            state.work.pendingApproval?.requestId != origin.requestId || runtime.currentSessionId != state.sessionId ||
            runtime.uiBindingIdentity(state) != origin.identity
        ) return null
        val binding = runs[state.sessionId]?.interactions
        return active.firstOrNull {
            (it.interactions === binding || it.interactions === runtime.foregroundInteractions) &&
                it.pending?.requestId == origin.requestId
        }
    }

    private fun LocalApproval.eligible(mode: LocalApprovalMode): Boolean =
        mode == LocalApprovalMode.AUTO || (mode == LocalApprovalMode.DEFAULT && canAutoApproveSafely)

    override fun review(mode: LocalApprovalMode, origin: UiApprovalOrigin?): UiApprovalReview? =
        synchronized(runtime.foregroundRunHandle.lock) {
            val active = targets()
            if (origin != null && originTarget(origin, active) == null) return@synchronized null
            UiApprovalReview(mode, active.mapNotNull { owner ->
                val pending = owner.pending ?: return@mapNotNull null
                UiApprovalTarget(requireNotNull(pending.requestId), pending.toolName,
                    pending.redactedTarget(), pending.eligible(mode))
            }.sortedBy { it.requestId }, origin, revision)
        }

    /** Existing non-interactive settings commands have no authority over unresolved requests. */
    internal fun setApprovalModeFromUi(mode: LocalApprovalMode) = synchronized(runtime.foregroundRunHandle.lock) {
        val future = UiApprovalReview(mode, emptyList(), origin = null, revision = revision)
        check(confirm(future, UiApprovalScope.FUTURE_ONLY) is UiApprovalChange.Applied) {
            "审批设置保存失败，当前设备保持手动审批"
        }
    }

    override fun confirm(review: UiApprovalReview, scope: UiApprovalScope): UiApprovalChange =
        synchronized(runtime.foregroundRunHandle.lock) {
            if (review.revision != revision) return@synchronized UiApprovalChange.Expired
            val active = targets()
            val source = review.origin?.let { originTarget(it, active) ?: return@synchronized UiApprovalChange.Expired }
            val include = scope == UiApprovalScope.INCLUDE_LISTED
            // A count match alone is insufficient: a new waiter can reuse a model call ID.
            if (include && (review.eligibleCount == 0 ||
                    active.mapNotNull { it.pending?.requestId }.sorted() != review.pending.map { it.requestId })
            ) return@synchronized UiApprovalChange.Expired
            val mode = review.mode
            val answerSource = include && source?.pending?.eligible(mode) == true
            try {
                if (source == null) {
                    preferences.setApprovalMode(mode)
                } else {
                    val requestId = requireNotNull(review.origin).requestId
                    val committed = source.interactions.resolveApprovalFromUi(requestId, answer = answerSource) {
                        preferences.setApprovalMode(mode)
                        true
                    }
                    if (!committed) return@synchronized UiApprovalChange.Expired
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IllegalStateException) {
                revision++
                return@synchronized UiApprovalChange.SaveFailed
            }
            revision++
            var approved = if (answerSource) 1 else 0
            if (include) active.forEach { owner ->
                val pending = owner.pending ?: return@forEach
                if (owner !== source && pending.eligible(mode) &&
                    owner.interactions.answerApprovalFromUi(requireNotNull(pending.requestId), true)
                ) approved++
            }
            logMode(active, mode, scope)
            UiApprovalChange.Applied(approved)
        }

    // Diagnostics are secondary to the committed setting. A log failure cannot replay authorization.
    private fun logMode(active: List<Target>, mode: LocalApprovalMode, scope: UiApprovalScope) {
        var logFailure: Exception? = null
        active.forEach { owner ->
            try {
                owner.log.append("approval/mode", buildJsonObject {
                    put("mode", mode.name.lowercase())
                    put("scope", scope.name.lowercase())
                    owner.pending?.toolName?.let { put("tool", it) }
                })
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                if (logFailure == null) logFailure = error
                else logFailure.addSuppressed(error)
            }
        }
        logFailure?.let { error ->
            runtime.performVisibleOperation("审批策略已更新，部分会话日志保存失败") { throw error }
        }
    }

    override fun grantDeviceTurn(origin: UiApprovalOrigin): Boolean = synchronized(runtime.foregroundRunHandle.lock) {
        val target = originTarget(origin, targets()) ?: return@synchronized false
        target.interactions.resolveApprovalFromUi(origin.requestId) { grantDeviceLease(target, it) }
    }

    private fun grantDeviceLease(target: Target, pending: LocalApproval): Boolean {
        if (!pending.canApproveDeviceTurn) {
            target.log.append("approval/device-lease-rejected", buildJsonObject {
                put("reason", "pending-tool-requires-explicit-approval"); put("tool", pending.toolName)
            })
            return false
        }
        target.log.append("approval/device-lease", buildJsonObject { put("active", true) })
        target.interactions.setDeviceApprovalLease(true)
        return true
    }

    internal fun disableDeviceApprovalLease(sessionId: String): Boolean {
        val target = runs[sessionId]?.let { Target(it.interactions, it.eventLog) }
            ?: runtime.state.value
                .takeIf { it.sessionId == sessionId }
                ?.let { Target(runtime.foregroundInteractions, events.get(sessionId)) }
            ?: return false
        target.log.append("approval/device-lease", buildJsonObject { put("active", false) })
        target.interactions.setDeviceApprovalLease(false)
        // The visible mirror may lag or no longer collect a detached binding during transition.
        if (runtime.state.value.sessionId == sessionId) {
            runtime.foregroundInteractions.setDeviceApprovalLease(false)
        }
        return true
    }
}
