package com.labteto.dshmobile.uicontract

import com.labteto.dshmobile.local.presentation.LocalArtifactUiItem
import com.labteto.dshmobile.local.presentation.LocalWorkHistoryRevision
import com.labteto.dshmobile.local.presentation.LocalWorkHistoryCursor
import com.labteto.dshmobile.local.presentation.LocalWorkHistoryPageUi
import com.labteto.dshmobile.local.presentation.LocalToolActivityUiItem
import com.labteto.dshmobile.local.work.LocalRequirementEvidenceLink
import kotlinx.coroutines.flow.Flow

data class UiWorkPlanStep(val content: String, val ownerStatus: String)
data class UiWorkPlanSnapshot(val sessionId: String, val plan: List<String>,
    val todos: List<UiWorkPlanStep>, val planMode: Boolean)

enum class UiTaskEffect {
    READ_ONLY, WORKSPACE_WRITE, SESSION_WRITE, PROCESS, AGENT_CONTROL, NETWORK, DEVICE, PRIVILEGED;

    companion object {
        fun fromAccess(access: String): UiTaskEffect? = entries.firstOrNull { it.name.equals(access, ignoreCase = true) }
    }
}

/** No commands, tool arguments, paths or credentials cross this review boundary. */
data class UiTaskApproval(val targetLabel: String, val effect: UiTaskEffect)

data class UiActiveWork(
    val sessionId: String,
    val activationId: String,
    val projectId: String?,
    val title: String,
    val approvalId: String? = null,
    val questionId: String? = null,
    val approval: UiTaskApproval? = null,
) {
    val needsUserAction: Boolean get() = approvalId != null || questionId != null
}

/** Bounded views of actual Work facts. Owners fence cursors and resolve file versions. */
interface WorkReadUiPort {
    val activeTasks: Flow<List<UiActiveWork>>
    fun isCurrentTask(expected: UiActiveWork): Boolean
    fun planForUi(sessionId: String): UiWorkPlanSnapshot?
    fun artifactsForUi(sessionId: String, eventLimit: Int = 384): List<LocalArtifactUiItem>
    fun artifactRevisionForUi(sessionId: String): LocalWorkHistoryRevision?
    fun refreshArtifactFilesForUi(sessionId: String, items: List<LocalArtifactUiItem>): List<LocalArtifactUiItem>
    fun inspectArtifactForUi(sessionId: String, item: LocalArtifactUiItem): LocalArtifactUiItem?
    fun historyPageForUi(sessionId: String, cursor: LocalWorkHistoryCursor?): LocalWorkHistoryPageUi
    fun requirementEvidenceForUi(sessionId: String): List<LocalRequirementEvidenceLink>
    fun eventSequenceForUi(sessionId: String): Long
    fun toolActivitiesForUi(sessionId: String): List<LocalToolActivityUiItem>
    fun toolEvidenceForUi(sessionId: String, callId: String, sequence: Long): String?
}
