package com.labteto.dshmobile.local.work

import com.labteto.dshmobile.local.interaction.LocalApproval
import com.labteto.dshmobile.local.interaction.LocalQuestion
import com.labteto.dshmobile.local.jobs.LocalJobInfo
import com.labteto.dshmobile.local.session.LocalHarnessMessage
import com.labteto.dshmobile.local.session.LocalMessageBlock

/** Standalone child is rendered alongside Team members from the existing Job ledger. */
data class LocalAgentChildUiState(
    val id: String,
    val label: String,
    val status: String,
    val continuable: Boolean,
    val pendingMessageCount: Int = 0,
    val canMessage: Boolean = false,
) {
    val canResume: Boolean
        get() = continuable && status in setOf("interrupted", "dormant", "waiting_slice") &&
            (pendingMessageCount > 0 || status == "waiting_slice")
}

data class LocalAgentTeamUiState(
    val standaloneAgents: List<LocalAgentChildUiState> = emptyList(),
    val members: List<LocalAgentTeamMemberUiState> = emptyList(),
    val tasks: List<LocalAgentTeamTaskUiState> = emptyList(),
    val pendingMessageCount: Int = 0,
    val failure: String? = null,
    val activities: List<LocalAgentTeamActivityUiState> = emptyList(),
    val rebuilding: Boolean = false,
) {
    val visible: Boolean
        get() = rebuilding || members.isNotEmpty() || tasks.isNotEmpty() || failure != null || standaloneAgents.isNotEmpty()
    val runningMemberCount: Int
        get() = members.count { it.activity == "running" }
    val stoppingMemberCount: Int
        get() = members.count { it.activity == "stopping" }
    val provisioningMemberCount: Int
        get() = members.count { it.phase == "provisioning" }
    val completedMemberCount: Int
        get() = members.count { it.activity == "completed" && !it.awaitingReview }
    val failedMemberCount: Int
        get() = members.count { it.phase == "failed" || it.activity == "failed" }
    val completedTaskCount: Int
        get() = tasks.count { it.status == "completed" }
    val returnedMemberCount: Int
        get() = members.count { it.awaitingReview }
    val blockedTaskCount: Int
        get() = tasks.count {
            it.status == "pending" && !it.ready && it.blockedByTitles.isNotEmpty()
        }

    fun withJobs(jobs: List<LocalJobInfo>): LocalAgentTeamUiState {
        val byId = jobs.associateBy(LocalJobInfo::id)
        return copy(
            standaloneAgents = jobs.filter { info ->
                info.isAgent && !LocalAgentTeamContract.isTeamJobId(info.id)
            }.map { info ->
                LocalAgentChildUiState(
                    id = info.id,
                    label = info.label.removePrefix("子代理："),
                    status = info.status,
                    continuable = info.continuable,
                    pendingMessageCount = info.pendingMessageCount,
                    canMessage = info.canMessage,
                )
            },
            members = members.map { member ->
                val jobStatus = byId[member.jobId]?.status
                // Only an admitted active member derives activity from its Child Job.
                val phase = LocalTeamMemberPhase.entries.firstOrNull {
                    it.name.equals(member.phase, ignoreCase = true)
                }
                val activity = if (jobStatus != null && phase != null) {
                    projectTeamMemberActivity(
                        phase = phase,
                        jobStatus = jobStatus,
                        blockedTask = member.activity == "blocked",
                    ).name.lowercase()
                } else member.activity
                member.copy(
                    activity = activity,
                    runtimeActivation = byId[member.jobId]?.runtimeActivation.takeIf { activity == "running" },
                )
            },
        )
    }
}

data class LocalAgentTeamMemberUiState(
    val id: String,
    val jobId: String,
    val name: String,
    val description: String,
    val phase: String,
    val activity: String,
    val currentTask: String? = null,
    // Execution steps measure consumed work, never percentage of the user's goal completed.
    val executionSteps: Int? = null,
    val executionStepLimit: Int? = null,
    val resultMessageCount: Int = 0,
    val pendingMessageCount: Int = 0,
    val error: String? = null,
    val hasCurrentTaskResult: Boolean = false,
    val displayName: String = "",
    val mutableToolsEnabled: Boolean = false,
    val grantedExtensions: Set<String> = emptySet(),
    val runtimeActivation: Long? = null,
) {
    val friendlyName: String
        get() = displayName.ifBlank { teamMemberFriendlyName(name) }
    val canReceiveMessage: Boolean
        get() = phase == "active"

    val awaitingReview: Boolean
        get() = hasCurrentTaskResult && activity in setOf("idle", "dormant", "completed")
}

data class LocalAgentTeamTaskUiState(
    val id: String,
    val subject: String,
    val description: String,
    val status: String,
    val ownerName: String? = null,
    val blockedByTitles: List<String> = emptyList(),
    val ready: Boolean = false,
    val writeConflict: Boolean = false,
    val revision: Int = 0,
    /** Durable verification pointer, not independent review approval. */
    val completionResultId: String? = null,
    val completionEvidenceSequence: Long? = null,
    /**
     * Event-replayed, proof-checked reviewer judgement. reviewer_approved is a model
     * reviewer report, not objective test or Goal acceptance.
     */
    val independentReviewStatus: String = "legacy_unknown",
)

/** Work-owned runtime state. Session persistence remains a separate projection boundary. */
data class LocalWorkState(
    val plan: List<String> = emptyList(),
    val todos: List<LocalTodoItem> = emptyList(),
    val goal: LocalGoal? = null,
    val planMode: Boolean = false,
    val jobs: List<LocalJobInfo> = emptyList(),
    val team: LocalAgentTeamUiState = LocalAgentTeamUiState(),
    val workflowProgress: LocalWorkflowProgress? = null,
    val pendingApproval: LocalApproval? = null,
    val pendingQuestion: LocalQuestion? = null,
    val deviceApprovalLease: Boolean = false,
    val failedRequest: LocalFailedWorkRequest? = null,
)

/** Live, reference-identified receipt: copied UI frames share it; a new issuance never does,
 * even if every transcript field is identical. It permits editing, not automatic replay. */
class LocalFailedWorkRequest internal constructor(
    val sessionId: String,
    val source: LocalHarnessMessage,
    val terminal: LocalHarnessMessage,
)

internal fun LocalWorkRunState.withTerminalRequestFailure(
    sourceMessageId: String?,
    visibleInput: String,
    terminal: LocalHarnessMessage,
): LocalWorkRunState {
    // Only a committed foreground failure, not an inferred document source or a continuation.
    // A text-only editor cannot faithfully restore mixed or attachment-only input.
    val source = messages.singleOrNull { it.id == sourceMessageId }?.takeIf {
        it.id.isNotBlank() && it.role == "user" && it.content.isNotBlank() && it.content == visibleInput &&
            (it.blocks.isEmpty() || it.blocks.singleOrNull() == LocalMessageBlock.Text(it.content))
    }
    val receipt = if (source != null && terminal.role == "system" && terminal == messages.lastOrNull()) {
        LocalFailedWorkRequest(sessionId, source, terminal)
    } else null
    return copy(error = terminal.content, work = work.copy(failedRequest = receipt))
}

/** Bounded display projection of durable team events; never an execution owner. */
@kotlinx.serialization.Serializable
data class LocalAgentTeamActivityUiState(
    val sequence: Long,
    val kind: String,
    val title: String,
    val status: String,
    val memberName: String? = null,
)

internal fun teamMemberFriendlyName(name: String): String = when {
    name.any { it in '\u4e00'..'\u9fff' } -> name
    name.contains("web", true) || name.contains("network", true) -> "联网验证员"
    name.contains("capability", true) || name.contains("tool", true) -> "能力检查员"
    name.contains("workspace", true) || name.contains("audit", true) -> "工作区审计员"
    name.contains("code", true) || name.contains("developer", true) -> "开发工程师"
    name.contains("test", true) || name.contains("qa", true) -> "测试工程师"
    name.contains("research", true) -> "研究助手"
    name.contains("review", true) -> "审查助手"
    else -> "协作助手" + ((name.hashCode().ushr(1) % 90) + 10)
}
