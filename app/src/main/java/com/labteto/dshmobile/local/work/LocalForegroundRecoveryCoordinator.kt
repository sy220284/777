package com.labteto.dshmobile.local.work

import com.labteto.dshmobile.harness.agent.AgentInputQueue
import com.labteto.dshmobile.local.session.LOCAL_AGENT_INBOX_EVENT_TYPE
import com.labteto.dshmobile.local.agent.encodeLocalAgentInboxEvent
import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.model.resolveRecoveryModelProfile
import com.labteto.dshmobile.local.runtime.LocalAgentRunCoordinator
import com.labteto.dshmobile.local.runtime.LocalAgentRunRecoveryDecision
import com.labteto.dshmobile.local.session.LocalSessionEventLog

internal data class LocalForegroundRecoveryResult(
    val profile: LocalModelProfile? = null,
    val error: String? = null,
    val autoResumeAllowed: Boolean = true,
)

/** Owns persisted foreground-run recovery after runtime ownership has been ruled out. */
internal class LocalForegroundRecoveryCoordinator(
    private val agentRunCoordinator: LocalAgentRunCoordinator,
    private val hasCredential: suspend (LocalModelProfile) -> Boolean,
) {
    suspend fun restore(
        sessionId: String,
        decision: LocalAgentRunRecoveryDecision?,
        profiles: List<LocalModelProfile>,
        pendingInputs: AgentInputQueue,
        eventLog: LocalSessionEventLog,
    ): LocalForegroundRecoveryResult {
        decision ?: return LocalForegroundRecoveryResult()
        val route = decision.route
        val exactProfile = route?.let { resolveRecoveryModelProfile(profiles, it) }
        if (decision.blockedReason == null && decision.queuedInput != null &&
            (exactProfile == null || !hasCredential(exactProfile))
        ) {
            // This is not an unknown tool outcome. Preserve the original checkpoint and FIFO
            // so that restoring the exact route can make a following load eligible again.
            return LocalForegroundRecoveryResult(
                error = "上次任务的原模型身份或凭据不可用，已保留输入并暂停续跑。请恢复原配置后再继续。",
                autoResumeAllowed = false,
            )
        }
        val blocked = decision.blockedReason
        if (blocked != null) {
            // Keep blocked inputs in the event archive, outside the executable inbox.
            pendingInputs.drainCommitted { blockedInputs ->
                eventLog.append(
                    LOCAL_AGENT_INBOX_EVENT_TYPE,
                    encodeLocalAgentInboxEvent(
                        action = "recovery-blocked",
                        pending = emptyList(),
                        affected = blockedInputs,
                    ),
                )
            }
            agentRunCoordinator.markRecoveryBlocked(
                sessionId, decision.runId, blocked, reasonCode = decision.blockedCode,
            )
            return LocalForegroundRecoveryResult(error = blocked, autoResumeAllowed = false)
        }

        val queued = decision.queuedInput ?: return LocalForegroundRecoveryResult(profile = exactProfile)
        if (pendingInputs.snapshot().any { it.id == queued.id }) {
            return LocalForegroundRecoveryResult(profile = exactProfile)
        }
        if (!pendingInputs.offer(queued) {
            eventLog.append(
                LOCAL_AGENT_INBOX_EVENT_TYPE,
                encodeLocalAgentInboxEvent(
                    action = "recovered-run",
                    pending = pendingInputs.snapshot(),
                    affected = listOf(queued),
                ),
            )
        }) {
            val error = "待处理队列已满，上次任务和排队消息均已保留。请腾出一个位置后重新打开会话。"
            agentRunCoordinator.deferForegroundRecoveryForCapacity(sessionId, decision.runId, error)
            return LocalForegroundRecoveryResult(profile = exactProfile, error = error, autoResumeAllowed = false)
        }

        agentRunCoordinator.markRecoveryQueued(sessionId, decision.runId)
        return LocalForegroundRecoveryResult(profile = exactProfile)
    }
}
