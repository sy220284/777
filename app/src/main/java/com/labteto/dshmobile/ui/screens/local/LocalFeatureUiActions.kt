package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.uicontract.WorkTeamUiCommand
import android.net.Uri
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import com.labteto.dshmobile.local.attachment.LocalImportedAttachment
import com.labteto.dshmobile.local.chat.LocalChatUserEditResult
import com.labteto.dshmobile.local.model.LocalHarnessStreamingState
import com.labteto.dshmobile.local.presentation.LocalArtifactUiItem
import com.labteto.dshmobile.local.presentation.LocalToolActivityUiItem
import com.labteto.dshmobile.local.presentation.LocalWorkUiState
import com.labteto.dshmobile.local.presentation.LocalRemoteGitDiffUi
import com.labteto.dshmobile.local.send.LocalSendResult
import com.labteto.dshmobile.local.session.LocalConversationFiles
import com.labteto.dshmobile.local.files.LocalWorkspaceDirectoryEntry
import com.labteto.dshmobile.local.files.LocalWorkspaceDirectoryPage
import com.labteto.dshmobile.local.files.LocalWorkspaceSearchPage
import com.labteto.dshmobile.local.tools.LocalWorkspaceFile
import com.labteto.dshmobile.local.tools.LocalWorkspaceFilePreview
import kotlinx.coroutines.flow.StateFlow

/** Narrow Shell actions consumed by the HOME contribution; composition owns the ViewModel. */
internal data class LocalShellFeatureUiActions(
    val streamingState: StateFlow<LocalHarnessStreamingState>,
    val queuedUserPort: com.labteto.dshmobile.uicontract.UiQueuedUserPort? = null,
    val selectModel: (String) -> Unit,
    val send: (UiSessionIdentity?, String, List<LocalImportedAttachment>, Boolean) -> LocalSendResult,
    val sendWithTeam: (UiSessionIdentity?, String, List<LocalImportedAttachment>) -> LocalSendResult,
    val teamMemberOutput: TeamOutputReader,
    val sendTeamMemberMessage: suspend (String, String) -> LocalWorkUiActionResult,
    val stopTeamMember: suspend (String) -> LocalWorkUiActionResult,
    val stopTeam: suspend (WorkTeamUiCommand.StopTeam) -> LocalWorkUiActionResult,
    val editAndResend: suspend (String, String) -> LocalChatUserEditResult,
    val regenerate: (String) -> Boolean,
    val sampleSession: suspend (String, String) -> com.labteto.dshmobile.local.model.LocalConversationSampleResult,
    val searchTranscript: suspend (String, String, com.labteto.dshmobile.uicontract.UiMessageSearchCursor?) -> com.labteto.dshmobile.uicontract.UiMessageSearchReceipt,
    val loadOlderTranscript: suspend (String) -> Result<Int>,
    val importAttachment: suspend (com.labteto.dshmobile.uicontract.ImportUiAttachmentCommand) ->
        com.labteto.dshmobile.uicontract.UiAttachmentReceipt,
    val stop: (UiSessionIdentity?) -> com.labteto.dshmobile.uicontract.UiCommandReceipt,
    val toggleSessionPinned: (String) -> Unit,
    val renameSession: (String, String) -> Boolean,
    val deleteSessions: suspend (Set<String>) -> Int,
    val setPlanMode: (Boolean) -> Unit,
    val answerApproval: (com.labteto.dshmobile.uicontract.WorkConversationUiCommand.AnswerApproval) ->
        com.labteto.dshmobile.uicontract.UiCommandReceipt,
    val approvalPolicy: com.labteto.dshmobile.uicontract.ApprovalPolicyUiPort,
    val setNetworkSearchEnabled: (Boolean) -> Unit,
    val disableDeviceApprovalLease: () -> Unit,
    val answerQuestion: (com.labteto.dshmobile.uicontract.WorkConversationUiCommand.AnswerQuestion) ->
        com.labteto.dshmobile.uicontract.UiCommandReceipt,
    val usageRevision: StateFlow<Long>? = null,
    val turnUsageSummaries: (String) -> Map<String, com.labteto.dshmobile.local.TokenUsageAggregate> = { emptyMap() },
    val turnUsage: (String, String) -> com.labteto.dshmobile.local.TokenUsageGroupDetail? = { _, _ -> null },
    val requestUsage: (String) -> com.labteto.dshmobile.local.TokenUsageRecord? = { null },
)

internal data class LocalWorkUiActionResult(
    val accepted: Boolean,
    val message: String,
)

internal data class LocalWorkFeatureUiActions(
    val workState: StateFlow<LocalWorkUiState>,
    val agentAction: suspend (String, com.labteto.dshmobile.uicontract.UiWorkAgentOperation, String?) -> LocalWorkUiActionResult,
    val projectActions: LocalWorkProjectsUiActions? = null,
    val queuedUserPort: com.labteto.dshmobile.uicontract.UiQueuedUserPort? = null,
    val workspaceFiles: suspend () -> List<LocalWorkspaceFile>,
    val saveWorkspaceFileToDownloads: suspend (String) -> String,
    val importWorkspaceFile: (suspend (Uri) -> String)? = null,
    val exportWorkspaceArchive: (suspend (String, Uri) -> Int)? = null,
    val publishedWorkspaceFile: suspend (String) -> com.labteto.dshmobile.uicontract.UiPublishedDownload?,
    val workspaceDirectory: suspend (String) -> List<LocalWorkspaceDirectoryEntry>,
    val workspaceDirectoryPage: suspend (String, Int) -> LocalWorkspaceDirectoryPage,
    val searchWorkspaceFiles: suspend (String) -> List<LocalWorkspaceFile>,
    val searchWorkspacePage: suspend (String, Int) -> LocalWorkspaceSearchPage,
    val stopWorkspaceSearch: suspend (String) -> Boolean,
    val observeWorkspaceFiles: (List<String>) -> kotlinx.coroutines.flow.Flow<com.labteto.dshmobile.local.files.LocalWorkspaceFileChange>,
    val remoteGitBranches: (suspend (String) -> List<String>)? = null,
    val compareLocalGit: (suspend (String, Boolean) -> LocalRemoteGitDiffUi)? = null,
    val compareRemoteGit: (suspend (String, String, String) -> LocalRemoteGitDiffUi)? = null,
    val compareCommitGit: (suspend (String, String) -> LocalRemoteGitDiffUi)? = null,
    val findIndependentCodeReview: (suspend (String, String, LocalRemoteGitDiffUi) -> com.labteto.dshmobile.local.work.LocalIndependentCodeReview?)? = null,
    val runIndependentCodeReview: (suspend (String, String, LocalRemoteGitDiffUi) -> com.labteto.dshmobile.local.work.LocalIndependentCodeReview)? = null,
    val acceptIndependentCodeReview: (suspend (String, String, com.labteto.dshmobile.local.work.LocalIndependentCodeReview, LocalRemoteGitDiffUi) -> Boolean)? = null,
    val findIndependentSecurityReview: (suspend (String, String, LocalRemoteGitDiffUi) -> com.labteto.dshmobile.local.work.LocalSecurityReview?)? = null,
    val runIndependentSecurityReview: (suspend (String, String, LocalRemoteGitDiffUi) -> com.labteto.dshmobile.local.work.LocalSecurityReview)? = null,
    val approveIndependentSecurityReview: (suspend (String, String, com.labteto.dshmobile.local.work.LocalSecurityReview, LocalRemoteGitDiffUi) -> Boolean)? = null,
    val conversationFiles: suspend (String) -> LocalConversationFiles,
    val previewWorkspaceFile: suspend (String) -> LocalWorkspaceFilePreview,
    val previewWorkspaceFilePage: suspend (String, Long) -> LocalWorkspaceFilePreview,
    val artifactsForUi: (String) -> List<LocalArtifactUiItem>,
    val eventSequenceForUi: (String) -> Long,
    val artifactRevision: (String) -> com.labteto.dshmobile.local.presentation.LocalWorkHistoryRevision?,
    val refreshArtifactFiles: (String, List<LocalArtifactUiItem>) -> List<LocalArtifactUiItem>,
    val inspectArtifact: (String, LocalArtifactUiItem) -> LocalArtifactUiItem?,
    val historyPage: (String, com.labteto.dshmobile.local.presentation.LocalWorkHistoryCursor?) -> com.labteto.dshmobile.local.presentation.LocalWorkHistoryPageUi,
    val toolActivities: (String) -> List<LocalToolActivityUiItem>,
    val toolEvidence: (String, String, Long) -> String?,
    val requirementEvidence: (String) -> List<com.labteto.dshmobile.local.work.LocalRequirementEvidenceLink>,
    val linkRequirementEvidence: (String, com.labteto.dshmobile.local.presentation.LocalRequirementUiTarget, LocalArtifactUiItem) -> Boolean,
    val eventChanges: (String) -> kotlinx.coroutines.flow.Flow<Long>,
    val artifactFileChanges: (String, List<String>) -> kotlinx.coroutines.flow.Flow<Unit>,
    val relocatedReadPath: suspend (sessionId: String, historicalPath: String) -> String? = { _, _ -> null },
)

internal data class LocalAutomationFeatureUiActions(
    val switchSession: (String, com.labteto.dshmobile.ui.screens.tasks.TaskSessionVisit) -> Boolean,
)
