package com.labteto.dshmobile.ui.screens.local

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.stringResource
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.chat.PersonaGalleryEntry
import com.labteto.dshmobile.local.feature.LocalFeatureModuleId
import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.presentation.LocalConversationSurfaceState
import com.labteto.dshmobile.local.presentation.LocalHarnessShellState
import com.labteto.dshmobile.local.send.LocalSendFeedbackState
import com.labteto.dshmobile.ui.screens.settings.SettingsDestination
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

@Composable
internal fun localShellFeatureUiContribution(
    shell: LocalHarnessShellState,
    state: StateFlow<LocalConversationSurfaceState>,
    activeModelProfile: LocalModelProfile?,
    sendFeedback: LocalSendFeedbackState,
    gallery: List<PersonaGalleryEntry>,
    transcriptHistory: LocalTranscriptHistoryState,
    transcriptJumpTarget: LocalTranscriptJumpTarget?,
    onTranscriptJumpConsumed: (LocalTranscriptJumpTarget) -> Unit,
    modeIntro: LocalModeIntro?,
    pinnedSessionIds: Set<String>,
    sessionTitleOverrides: Map<String, String>,
    actions: LocalShellFeatureUiActions,
    workActions: LocalWorkFeatureUiActions,
    nativeDocuments: NativeV6Documents,
    onOpenWorkArtifact: (String) -> Unit,
    onSettingsDestinationChange: (SettingsDestination) -> Unit,
    onPushFeature: (LocalFeaturePage) -> Unit,
    onNewSession: () -> Unit,
    composerHandoff: List<String>,
    skillDisplayNames: Map<String, String>,
    onUseWorkCapability: (String) -> Unit,
    onLocateMemoryForMessage: (String) -> Unit,
    onOpenRecallSource: (String, String) -> Unit,
    onConsumeComposerHandoff: () -> Unit,
    onOpenDrawer: () -> Unit,
    onOpenGlobalSearch: () -> Unit,
    onOpenPersonaGallery: () -> Unit,
    onOpenWorkspaceFiles: () -> Unit,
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
        LocalConversationSurface(
            // The renderer must use exactly the binding admitted for these callbacks.
            state = if (binding == frame.composerIdentity) frame else frame.copy(composerIdentity = binding),
            workActions = workActions,
            queuedUserPort = actions.queuedUserPort,
            nativeDocuments = nativeDocuments,
            onOpenWorkArtifact = onOpenWorkArtifact,
            usageRevision = actions.usageRevision,
            loadTurnSummaries = actions.turnUsageSummaries,
            loadTurnUsage = actions.turnUsage,
            loadUsageRequest = actions.requestUsage,
            composerHandoff = composerHandoff,
            skillDisplayNames = skillDisplayNames,
            onUseWorkCapability = onUseWorkCapability,
            onConsumeComposerHandoff = onConsumeComposerHandoff,
            onOpenDrawer = onOpenDrawer,
            onOpenGlobalSearch = onOpenGlobalSearch,
            onOpenPersonaGallery = onOpenPersonaGallery,
            onOpenWorkspaceFiles = onOpenWorkspaceFiles,
            onOpenNativeDocuments = onOpenNativeDocuments,
            activeModelProfile = activeModelProfile,
            sendFeedback = sendFeedback,
            streamingState = actions.streamingState,
            gallery = gallery,
            transcriptHistory = transcriptHistory,
            transcriptJumpTarget = transcriptJumpTarget,
            onTranscriptJumpConsumed = onTranscriptJumpConsumed,
            modeIntro = modeIntro,
            onConfigure = {
                onSettingsDestinationChange(SettingsDestination.ROOT)
                onPushFeature(LocalFeaturePage.SETTINGS)
            },
            onSelectModel = actions.selectModel,
            onSend = { text, files -> actions.send(binding, text, files) },
            onSendTeam = { text, files -> actions.sendWithTeam(binding, text, files) },
            onTeamMemberOutput = actions.teamMemberOutput,
            onSendTeamMemberMessage = actions.sendTeamMemberMessage,
            onStopTeamMember = actions.stopTeamMember,
            onStopTeam = actions.stopTeam,
            onEditAndResend = actions.editAndResend,
            onLocateMemoryForMessage = onLocateMemoryForMessage,
            onReadChatRecallEvidence = actions.recallEvidence,
            onOpenRecallSource = onOpenRecallSource,
            onSelectMessageVariant = actions.selectMessageVariant,
            onRegenerate = actions.regenerate,
            onRetryFailedGroupReply = actions.retryFailedGroupReply,
            onResumeGroupPending = actions.resumeGroupPending,
            onGenerateReplySuggestions = actions.generateReplySuggestions,
            onSampleSession = actions.sampleSession,
            searchTranscript = actions.searchTranscript,
            onLoadOlderTranscript = actions.loadOlderTranscript,
            onImportAttachment = actions.importAttachment,
            onStop = { actions.stop(binding) },
            onNewSession = onNewSession,
            onExitGroupChat = actions.exitGroupChat,
            sessionTitle = sessionTitleOverrides[surface.sessionId]
                ?: shell.sessions.firstOrNull { it.id == surface.sessionId }?.title
                ?: stringResource(R.string.chatlist_new_session),
            sessionPinned = surface.sessionId in pinnedSessionIds,
            onTogglePinSession = { actions.toggleSessionPinned(surface.sessionId) },
            onRenameSession = { title -> actions.renameSession(surface.sessionId, title) },
            onDeleteSession = { scope.launch { actions.deleteSessions(setOf(frame.sessionId)) } },
            onConfigureChatPersona = actions.configureChatPersona,
            onConfigureGroupMembers = actions.configureGroupMembers,
            onSelectGalleryPersona = actions.selectGalleryPersona,
            onAutoFillChatPersona = actions.autoFillChatPersona,
            onSaveGroupAnnouncement = actions.saveGroupAnnouncement,
            onUndoPersonaCorrection = actions.undoPersonaCorrection,
            onPlanModeChange = actions.setPlanMode,
            onApprove = actions.approve,
            onDeny = actions.deny,
            onAutoApprovePending = actions.enableAutoApprovalForPending,
            onApproveDeviceTurn = actions.enableDeviceApprovalLease,
            onDisableDeviceTurn = actions.disableDeviceApprovalLease,
            onAnswerQuestion = actions.answerQuestion,
            onCancelQuestion = actions.cancelQuestion,
        )
    }
}
