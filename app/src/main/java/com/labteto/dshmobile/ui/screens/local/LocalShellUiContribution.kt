package com.labteto.dshmobile.ui.screens.local

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.stringResource
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.feature.LocalFeatureModuleId
import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.presentation.LocalConversationSurfaceState
import com.labteto.dshmobile.local.presentation.LocalHarnessShellState
import com.labteto.dshmobile.local.send.LocalSendFeedbackState
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

@Composable
internal fun localShellFeatureUiContribution(
    shell: LocalHarnessShellState,
    state: StateFlow<LocalConversationSurfaceState>,
    activeModelProfile: LocalModelProfile?,
    sendFeedback: LocalSendFeedbackState,
    transcriptHistory: LocalTranscriptHistoryState,
    pinnedSessionIds: Set<String>,
    sessionTitleOverrides: Map<String, String>,
    actions: LocalShellFeatureUiActions,
    workActions: LocalWorkFeatureUiActions,
    nativeDocuments: NativeV6Documents,
    ownsFrame: (UiSessionIdentity?) -> Boolean,
    onOpenWorkArtifact: (UiSessionIdentity?, WorkspaceFileOrigin) -> Unit,
    onOpenLinkedFile: (UiSessionIdentity, ConversationFileTarget) -> Unit,
    onConfigureModel: () -> Unit,
    onNewSession: () -> Unit,
    composerHandoff: List<String>,
    skillDisplayNames: Map<String, String>,
    onLocateMemoryForMessage: (String) -> Unit,
    onConsumeComposerHandoff: () -> Unit,
    onOpenDrawer: () -> Unit,
    onOpenGlobalSearch: (String) -> Unit,
    onOpenWorkspaceFiles: (UiSessionIdentity?) -> Unit,
    onOpenNativeDocuments: () -> Unit,
): LocalFeatureUiContribution {
    val scope = rememberCoroutineScope()
    val surface by state.collectAsStateWithLifecycle()
    return LocalFeatureUiContribution(
        moduleId = LocalFeatureModuleId.SHELL,
        restorePage = ::localFeatureRestoreOwnedPage,
    ) { page ->
        check(page == LocalFeaturePage.HOME) { "Shell received non-HOME route: $page" }
        // Capture now: the actual send may run later on IO after navigation or a profile switch.
        val frame = surface
        val binding = frame.composerIdentity?.takeIf {
            !shell.loading && frame.sessionId == shell.sessionId && frame.usageMode == shell.usageMode &&
                (!frame.configured || it.profileId == activeModelProfile?.id)
        }
        val approval = nativeApprovalActions(binding, actions.approvalPolicy, actions.answerApproval)
        ConversationFileLinks(
            identity = binding, workspacePath = frame.workspacePath, ownsFrame = ownsFrame,
            files = workActions.conversationFiles, receipts = workActions.artifactsForUi,
            onOpen = onOpenLinkedFile,
        ) {
            LocalConversationSurface(
                // The renderer must use exactly the binding admitted for these callbacks.
                state = if (binding == frame.composerIdentity) frame else frame.copy(composerIdentity = binding),
                workActions = workActions,
                queuedUserPort = actions.queuedUserPort,
                nativeDocuments = nativeDocuments,
                onOpenWorkArtifact = { origin -> if (ownsFrame(binding)) onOpenWorkArtifact(binding, origin) },
                usageRevision = actions.usageRevision,
                loadTurnSummaries = actions.turnUsageSummaries,
                loadTurnUsage = actions.turnUsage,
                loadUsageRequest = actions.requestUsage,
                composerHandoff = composerHandoff,
                skillDisplayNames = skillDisplayNames,
                onConsumeComposerHandoff = { if (ownsFrame(binding)) onConsumeComposerHandoff() },
                onOpenDrawer = onOpenDrawer,
                onOpenGlobalSearch = onOpenGlobalSearch,
                onOpenWorkspaceFiles = { if (ownsFrame(binding)) onOpenWorkspaceFiles(binding) },
                onOpenNativeDocuments = { if (ownsFrame(binding)) onOpenNativeDocuments() },
                activeModelProfile = activeModelProfile,
                sendFeedback = sendFeedback,
                streamingState = actions.streamingState,
                transcriptHistory = transcriptHistory,
                onConfigure = onConfigureModel,
                onSelectModel = actions.selectModel,
                onSend = { text, files -> actions.send(binding, text, files, false) },
                onSendTask = { text, files -> actions.send(binding, text, files, true) },
                onSendTeam = { text, files -> actions.sendWithTeam(binding, text, files) },
                onTeamMemberOutput = actions.teamMemberOutput,
                onSendTeamMemberMessage = actions.sendTeamMemberMessage,
                onStopTeamMember = actions.stopTeamMember,
                onStopTeam = actions.stopTeam,
                onEditAndResend = actions.editAndResend,
                onLocateMemoryForMessage = { if (ownsFrame(binding)) onLocateMemoryForMessage(it) },
                onRegenerate = actions.regenerate,
                onSampleSession = actions.sampleSession,
                searchTranscript = actions.searchTranscript,
                onLoadOlderTranscript = actions.loadOlderTranscript,
                onImportAttachment = actions.importAttachment,
                onStop = { actions.stop(binding) },
                onNewSession = { if (ownsFrame(binding)) onNewSession() },
                sessionTitle = sessionTitleOverrides[frame.sessionId]
                    ?: shell.sessions.firstOrNull { it.id == frame.sessionId }?.title
                    ?: stringResource(R.string.chatlist_new_session),
                sessionPinned = frame.sessionId in pinnedSessionIds,
                onTogglePinSession = { if (ownsFrame(binding)) actions.toggleSessionPinned(frame.sessionId) },
                onRenameSession = { title -> ownsFrame(binding) && actions.renameSession(frame.sessionId, title) },
                onDeleteSession = {
                    scope.launch { if (ownsFrame(binding)) actions.deleteSessions(setOf(frame.sessionId)) }
                },
                onPlanModeChange = actions.setPlanMode,
                onApprove = { approval.answer(it, true) },
                onDeny = { approval.answer(it, false) },
                onAutoApprovePending = approval.review,
                onApproveDeviceTurn = approval.deviceTurn,
                onDisableDeviceTurn = actions.disableDeviceApprovalLease,
                onAnswerQuestion = { answer ->
                    submitNativeQuestion(binding, frame.pendingQuestion, answer, actions.answerQuestion) ==
                        com.labteto.dshmobile.uicontract.UiCommandReceipt.Accepted
                },
            )
        }
    }
}
