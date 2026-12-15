package com.labteto.dshmobile.ui.screens.local

import androidx.compose.runtime.rememberUpdatedState
import com.shenyan.designsystem.foundation.SyMetric

import com.shenyan.designsystem.components.SyMaterialTier

import com.shenyan.designsystem.components.SyMaterialSurface


import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import com.labteto.dshmobile.uicontract.UiCommandReceipt
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.labteto.dshmobile.local.presentation.mediaCreativeDraft
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.attachment.LocalImportedAttachment
import com.labteto.dshmobile.local.chat.LocalChatUserEditResult
import com.labteto.dshmobile.local.model.LocalHarnessStreamingState
import com.labteto.dshmobile.local.model.LocalMediaRevisionDraft
import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.model.LocalModelPresets
import com.labteto.dshmobile.local.presentation.LocalWorkTemperatureControls
import com.labteto.dshmobile.local.presentation.LocalModelPerformanceControls
import com.labteto.dshmobile.local.presentation.LocalReasoningUiMode
import com.labteto.dshmobile.local.presentation.LocalReasoningControls
import com.labteto.dshmobile.local.presentation.LocalConversationSurfaceState
import com.labteto.dshmobile.local.send.LocalSendFeedbackState
import com.labteto.dshmobile.local.send.LocalSendRejectReason
import com.labteto.dshmobile.local.send.LocalSendResult
import com.labteto.dshmobile.local.session.LocalConversationMode
import com.labteto.dshmobile.local.session.LocalHarnessMessage
import com.labteto.dshmobile.local.session.LocalSessionDraftKeys
import com.labteto.dshmobile.local.session.LocalMessageBlock
import com.labteto.dshmobile.local.session.visibleBlocks
import com.labteto.dshmobile.ui.components.ConversationTranscriptGlass
import com.labteto.dshmobile.ui.components.ConversationScrollTarget
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet
import com.labteto.dshmobile.ui.shenyan.SyMenuItem
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.shenyan.SyGlassCard
import com.shenyan.designsystem.components.SyIconButton
import com.labteto.dshmobile.ui.shenyan.SyPopupMenu
import com.shenyan.designsystem.components.SySheetChoiceRow
import com.shenyan.designsystem.components.SyQuickActionTile
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.components.SyEntryIcons
import com.labteto.dshmobile.ui.components.rememberConversationScrollHint
import com.labteto.dshmobile.ui.theme.SyHostMetrics
import com.labteto.dshmobile.ui.theme.SyShapes
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.LocalAppBackgroundState
import com.labteto.dshmobile.ui.shenyan.LocalSyPalette
import com.labteto.dshmobile.ui.theme.rootSurface
import com.labteto.dshmobile.ui.theme.withReadingWeight
import com.labteto.dshmobile.ui.theme.wallpaperReadingBand
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Hide platform filesystem paths while preserving actionable validation errors. */
internal fun localComposerAttachmentFailureMessage(error: Exception, fallback: String): String =
    if (error is java.io.IOException || error is SecurityException) fallback
    else error.message ?: fallback

internal data class LocalTranscriptJumpTarget(val sessionId: String, val messageId: String)

/** Parameter boundary for the 61-argument Compose shell. Keeps the original public
 * callsite intact while cutting the renderer's DEX register pressure on API 36/37.
 * No mutable business state, run scheduling, permissions or model calls are duplicated.
 */
internal class LocalConversationSurfaceArgs(
    val state: LocalConversationSurfaceState,
    val workActions: LocalWorkFeatureUiActions?,
    val queuedUserPort: com.labteto.dshmobile.uicontract.UiQueuedUserPort?,
    val nativeDocuments: NativeV6Documents?,
    val onOpenWorkArtifact: (WorkspaceFileOrigin) -> Unit,
    val activeModelProfile: LocalModelProfile?,
    val sendFeedback: LocalSendFeedbackState,
    val streamingState: StateFlow<LocalHarnessStreamingState>,
    val transcriptHistory: LocalTranscriptHistoryState,
    val onConfigure: () -> Unit,
    val onSelectModel: (String) -> Unit,
    val onSend: (String, List<LocalImportedAttachment>) -> LocalSendResult,
    val onSendTask: (String, List<LocalImportedAttachment>) -> LocalSendResult,
    val onSendTeam: (String, List<LocalImportedAttachment>) -> LocalSendResult,
    val onTeamMemberOutput: TeamOutputReader,
    val onSendTeamMemberMessage: suspend (String, String) -> LocalWorkUiActionResult,
    val onStopTeamMember: suspend (String) -> LocalWorkUiActionResult,
    val onStopTeam: suspend () -> LocalWorkUiActionResult,
    val onEditAndResend: suspend (String, String) -> LocalChatUserEditResult,
    val onLocateMemoryForMessage: (String) -> Unit,
    val onRegenerate: (String) -> Boolean,
    val onSampleSession: (suspend (String, String) -> com.labteto.dshmobile.local.model.LocalConversationSampleResult)?,
    val searchTranscript: suspend (String, String, com.labteto.dshmobile.uicontract.UiMessageSearchCursor?) -> com.labteto.dshmobile.uicontract.UiMessageSearchReceipt,
    val onLoadOlderTranscript: suspend (String) -> Result<Int>,
    val onImportAttachment: suspend (com.labteto.dshmobile.uicontract.ImportUiAttachmentCommand) -> com.labteto.dshmobile.uicontract.UiAttachmentReceipt,
    val onStop: () -> UiCommandReceipt,
    val onNewSession: () -> Unit,
    val sessionTitle: String,
    val sessionPinned: Boolean,
    val onTogglePinSession: () -> Unit,
    val onRenameSession: (String) -> Boolean,
    val onDeleteSession: () -> Unit,
    val onPlanModeChange: (Boolean) -> Unit,
    val onApprove: (String) -> Unit,
    val onDeny: (String) -> Unit,
    val onAutoApprovePending: (String) -> Unit,
    val onApproveDeviceTurn: (String) -> Unit,
    val onDisableDeviceTurn: () -> Unit,
    val onAnswerQuestion: (String?) -> Boolean,
    val composerHandoff: List<String>,
    val skillDisplayNames: Map<String, String>,
    val onConsumeComposerHandoff: () -> Unit,
    val onOpenDrawer: (() -> Unit)?,
    val onOpenGlobalSearch: (String) -> Unit,
    val onOpenWorkspaceFiles: () -> Unit,
    val onOpenNativeDocuments: () -> Unit,
    val usageRevision: StateFlow<Long>?,
    val loadTurnSummaries: (String) -> Map<String, com.labteto.dshmobile.local.TokenUsageAggregate>,
    val loadTurnUsage: (String, String) -> com.labteto.dshmobile.local.TokenUsageGroupDetail?,
    val loadUsageRequest: (String) -> com.labteto.dshmobile.local.TokenUsageRecord?,
)

@Composable
internal fun LocalConversationSurface(
    state: LocalConversationSurfaceState,
    workActions: LocalWorkFeatureUiActions? = null,
    queuedUserPort: com.labteto.dshmobile.uicontract.UiQueuedUserPort? = null,
    nativeDocuments: NativeV6Documents? = null,
    onOpenWorkArtifact: (WorkspaceFileOrigin) -> Unit = {},
    activeModelProfile: LocalModelProfile?,
    sendFeedback: LocalSendFeedbackState,
    streamingState: StateFlow<LocalHarnessStreamingState>,
    transcriptHistory: LocalTranscriptHistoryState,
    onConfigure: () -> Unit,
    onSelectModel: (String) -> Unit,
    onSend: (String, List<LocalImportedAttachment>) -> LocalSendResult,
    onSendTask: (String, List<LocalImportedAttachment>) -> LocalSendResult,
    onSendTeam: (String, List<LocalImportedAttachment>) -> LocalSendResult,
    onTeamMemberOutput: TeamOutputReader,
    onSendTeamMemberMessage: suspend (String, String) -> LocalWorkUiActionResult,
    onStopTeamMember: suspend (String) -> LocalWorkUiActionResult,
    onStopTeam: suspend () -> LocalWorkUiActionResult,
    onEditAndResend: suspend (String, String) -> LocalChatUserEditResult,
    onLocateMemoryForMessage: (String) -> Unit = {},
    onRegenerate: (String) -> Boolean,
    onSampleSession: (suspend (String, String) -> com.labteto.dshmobile.local.model.LocalConversationSampleResult)? = null,
    searchTranscript: suspend (String, String, com.labteto.dshmobile.uicontract.UiMessageSearchCursor?) -> com.labteto.dshmobile.uicontract.UiMessageSearchReceipt,
    onLoadOlderTranscript: suspend (String) -> Result<Int>,
    onImportAttachment: suspend (com.labteto.dshmobile.uicontract.ImportUiAttachmentCommand) -> com.labteto.dshmobile.uicontract.UiAttachmentReceipt,
    onStop: () -> UiCommandReceipt,
    onNewSession: () -> Unit,
    sessionTitle: String,
    sessionPinned: Boolean,
    onTogglePinSession: () -> Unit,
    onRenameSession: (String) -> Boolean,
    onDeleteSession: () -> Unit,
    onPlanModeChange: (Boolean) -> Unit,
    onApprove: (String) -> Unit,
    onDeny: (String) -> Unit,
    onAutoApprovePending: (String) -> Unit,
    onApproveDeviceTurn: (String) -> Unit,
    onDisableDeviceTurn: () -> Unit,
    onAnswerQuestion: (String?) -> Boolean,
    composerHandoff: List<String> = emptyList(),
    skillDisplayNames: Map<String, String> = emptyMap(),
    onConsumeComposerHandoff: () -> Unit = {},
    onOpenDrawer: (() -> Unit)? = null,
    onOpenGlobalSearch: (String) -> Unit = {},
    onOpenWorkspaceFiles: () -> Unit = {},
    onOpenNativeDocuments: () -> Unit = {},
    usageRevision: StateFlow<Long>? = null,
    loadTurnSummaries: (String) -> Map<String, com.labteto.dshmobile.local.TokenUsageAggregate> = { emptyMap() },
    loadTurnUsage: (String, String) -> com.labteto.dshmobile.local.TokenUsageGroupDetail? = { _, _ -> null },
    loadUsageRequest: (String) -> com.labteto.dshmobile.local.TokenUsageRecord? = { null },
) {
    val args = LocalConversationSurfaceArgs(
        state = state,
        workActions = workActions,
        queuedUserPort = queuedUserPort,
        nativeDocuments = nativeDocuments,
        onOpenWorkArtifact = onOpenWorkArtifact,
        activeModelProfile = activeModelProfile,
        sendFeedback = sendFeedback,
        streamingState = streamingState,
        transcriptHistory = transcriptHistory,
        onConfigure = onConfigure,
        onSelectModel = onSelectModel,
        onSend = onSend,
        onSendTask = onSendTask,
        onSendTeam = onSendTeam,
        onTeamMemberOutput = onTeamMemberOutput,
        onSendTeamMemberMessage = onSendTeamMemberMessage,
        onStopTeamMember = onStopTeamMember,
        onStopTeam = onStopTeam,
        onEditAndResend = onEditAndResend,
        onLocateMemoryForMessage = onLocateMemoryForMessage,
        onRegenerate = onRegenerate,
        onSampleSession = onSampleSession,
        searchTranscript = searchTranscript,
        onLoadOlderTranscript = onLoadOlderTranscript,
        onImportAttachment = onImportAttachment,
        onStop = onStop,
        onNewSession = onNewSession,
        sessionTitle = sessionTitle,
        sessionPinned = sessionPinned,
        onTogglePinSession = onTogglePinSession,
        onRenameSession = onRenameSession,
        onDeleteSession = onDeleteSession,
        onPlanModeChange = onPlanModeChange,
        onApprove = onApprove,
        onDeny = onDeny,
        onAutoApprovePending = onAutoApprovePending,
        onApproveDeviceTurn = onApproveDeviceTurn,
        onDisableDeviceTurn = onDisableDeviceTurn,
        onAnswerQuestion = onAnswerQuestion,
        composerHandoff = composerHandoff,
        skillDisplayNames = skillDisplayNames,
        onConsumeComposerHandoff = onConsumeComposerHandoff,
        onOpenDrawer = onOpenDrawer,
        onOpenGlobalSearch = onOpenGlobalSearch,
        onOpenWorkspaceFiles = onOpenWorkspaceFiles,
        onOpenNativeDocuments = onOpenNativeDocuments,
        usageRevision = usageRevision,
        loadTurnSummaries = loadTurnSummaries,
        loadTurnUsage = loadTurnUsage,
        loadUsageRequest = loadUsageRequest,
    )
    LocalConversationSurfaceBody(args)
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@Composable
private fun LocalConversationSurfaceBody(args: LocalConversationSurfaceArgs) {
    val state = args.state
    val source = rememberConversationActionOwner(state.sessionId, state.composerIdentity)
    val workActions = args.workActions
    val queuedUserPort = args.queuedUserPort
    var queuedMessagesOpen by remember(source) { mutableStateOf(false) }
    val nativeDocuments = args.nativeDocuments
    val nativeDocumentSnapshot by (nativeDocuments?.snapshots ?: kotlinx.coroutines.flow.flowOf(
        com.labteto.dshmobile.uicontract.UiDocumentsSceneSnapshot(null, emptyList(), false, null)
    )).collectAsStateWithLifecycle(initialValue = com.labteto.dshmobile.uicontract.UiDocumentsSceneSnapshot(null, emptyList(), false, null))
    val onOpenWorkArtifact = args.onOpenWorkArtifact
    val activeModelProfile = args.activeModelProfile
    val sendFeedback = args.sendFeedback
    val streamingState = args.streamingState
    val transcriptHistory = args.transcriptHistory
    val toastFeedback = androidx.compose.runtime.key(source) {
        com.labteto.dshmobile.ui.shenyan.rememberSyToast()
    }
    var searchJumpTarget by remember(source) { mutableStateOf<LocalTranscriptJumpTarget?>(null) }
    val transcriptJumpTarget = searchJumpTarget
    val onConfigure = args.onConfigure
    val onSelectModel = args.onSelectModel
    val onSend = args.onSend
    val onSendTask = args.onSendTask
    val onSendTeam = args.onSendTeam
    val onTeamMemberOutput = args.onTeamMemberOutput
    val onSendTeamMemberMessage = args.onSendTeamMemberMessage
    val onStopTeamMember = args.onStopTeamMember
    val onStopTeam = args.onStopTeam
    val onEditAndResend = args.onEditAndResend
    val onLocateMemoryForMessage = args.onLocateMemoryForMessage
    val onRegenerate = args.onRegenerate
    val onSampleSession = args.onSampleSession
    val onLoadOlderTranscript = args.onLoadOlderTranscript
    val onImportAttachment = args.onImportAttachment
    val onStop = args.onStop
    val onNewSession = args.onNewSession
    val sessionTitle = args.sessionTitle
    val sessionPinned = args.sessionPinned
    val onTogglePinSession = args.onTogglePinSession
    val onRenameSession = args.onRenameSession
    val onDeleteSession = args.onDeleteSession
    val onPlanModeChange = args.onPlanModeChange
    val onApprove = args.onApprove
    val onDeny = args.onDeny
    val onAutoApprovePending = args.onAutoApprovePending
    val onApproveDeviceTurn = args.onApproveDeviceTurn
    val onDisableDeviceTurn = args.onDisableDeviceTurn
    val onAnswerQuestion = args.onAnswerQuestion
    val composerHandoff = args.composerHandoff
    val skillDisplayNames = args.skillDisplayNames
    val onConsumeComposerHandoff = args.onConsumeComposerHandoff
    val onOpenDrawer = args.onOpenDrawer
    val onOpenGlobalSearch = args.onOpenGlobalSearch
    val onOpenWorkspaceFiles = args.onOpenWorkspaceFiles
    val onOpenNativeDocuments = args.onOpenNativeDocuments
    val usageRevision = args.usageRevision
    val loadTurnSummaries = args.loadTurnSummaries
    val loadTurnUsage = args.loadTurnUsage
    val loadUsageRequest = args.loadUsageRequest

    val turnUsage = LocalTurnUsageController(
        sessionId = state.sessionId,
        enabled = true,
        revision = usageRevision,
        loadSummaries = loadTurnSummaries,
        loadTurn = loadTurnUsage,
        loadRequest = loadUsageRequest,
    )
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    val rootSurfaceColor = colors.rootSurface()
    // Background is painted once by the app scene, not in a separate header slab.
    val scope = rememberCoroutineScope()
    val appContext = LocalContext.current
    val draftPreferences = remember(appContext) {
        appContext.getSharedPreferences(LocalSessionDraftKeys.PREFERENCES, android.content.Context.MODE_PRIVATE)
    }
    // Global ceiling changes must also refresh the exact per-model persona/Work projection.
    val performanceCeiling = LocalModelPerformanceControls.state.collectAsStateWithLifecycle().value.temperatureCeiling
    var reasoningMode by remember(state.sessionId, state.usageMode) {
        LocalReasoningControls.attach(appContext)
        mutableStateOf(LocalReasoningControls.mode(state.sessionId))
    }
    val temperatureUi = localConversationTemperatureUi(
        activeModelProfile, reasoningMode == LocalReasoningUiMode.FAST, withTools = false,
    )
    val workTemperatureRange = temperatureUi.range
    var workTemperatureLevel by remember(state.sessionId, activeModelProfile?.id, workTemperatureRange, performanceCeiling) {
        LocalWorkTemperatureControls.attach(appContext)
        androidx.compose.runtime.mutableIntStateOf(
            LocalWorkTemperatureControls.level(state.sessionId, workTemperatureRange),
        )
    }
    val drafts = rememberSaveable(
        saver = listSaver(
            save = { cache -> cache.save() },
            restore = { saved -> LocalSessionDraftCache.restore(saved) },
        ),
    ) { LocalSessionDraftCache() }
    val input = drafts[state.sessionId].orEmpty()
    var attachmentError by remember(state.sessionId, state.composerIdentity) { mutableStateOf<String?>(null) }
    var showAttachmentPicker by remember(state.sessionId, state.composerIdentity) { mutableStateOf(false) }
    var showMediaStudio by rememberSaveable(state.sessionId) { mutableStateOf(false) }
    var documentGenerationMessageId by remember(state.sessionId) { mutableStateOf<String?>(null) }
    var mediaRevision by rememberSaveable(state.sessionId) { mutableStateOf<LocalMediaRevisionDraft?>(null) }
    var mediaInitialPrompt by rememberSaveable(state.sessionId) { mutableStateOf("") }
    var mediaSourceMessageId by rememberSaveable(state.sessionId) { mutableStateOf<String?>(null) }
    var mediaInitialKind by rememberSaveable(state.sessionId) {
        mutableStateOf(com.labteto.dshmobile.local.model.LocalMediaKind.IMAGE.name)
    }
    var teamLaunchPending by rememberSaveable(state.sessionId) { mutableStateOf(false) }
    var teamLaunchSawRunning by rememberSaveable(state.sessionId) { mutableStateOf(false) }
    var showTeamPanel by rememberSaveable(state.sessionId) { mutableStateOf(false) }
    var teamCardDismissed by rememberSaveable(state.sessionId) { mutableStateOf(false) }
    var showModelPicker by remember(source) { mutableStateOf(false) }
    val loadedSearchState = rememberV6LoadedConversationSearchState(state.sessionId)
    var showWorkEvidence by remember(source) { mutableStateOf(false) }
    var showSessionSample by remember(source) { mutableStateOf(false) }
    var editingUserMessage by remember(source) { mutableStateOf<LocalHarnessMessage?>(null) }
    var renameSessionOpen by remember(source) { mutableStateOf(false) }
    val attachmentDrafts = rememberSaveable(
        saver = listSaver(
            save = { cache: LocalSessionAttachmentDraftCache -> cache.save() },
            restore = { saved -> LocalSessionAttachmentDraftCache.restore(saved) },
        ),
    ) { LocalSessionAttachmentDraftCache() }
    val attachments = attachmentDrafts.forSession(state.sessionId)
    var draftStorageReady by remember(drafts, attachmentDrafts) { mutableStateOf(false) }
    LaunchedEffect(drafts, attachmentDrafts, draftPreferences, state.sessionId, composerHandoff) {
        attachmentDrafts.attach(draftPreferences)
        val applied = drafts.attachAndApplyHandoff(draftPreferences, state.sessionId, composerHandoff)
        draftStorageReady = true
        if (applied) onConsumeComposerHandoff()
    }
    // Persist changes from the actual mutable attachment list, including page selection,
    // and restore the full set for every session after process death.
    LaunchedEffect(draftStorageReady, state.sessionId, attachments) {
        if (!draftStorageReady) return@LaunchedEffect
        snapshotFlow { attachments.toList() }.distinctUntilChanged().collect {
            attachmentDrafts.persistSession(state.sessionId)
        }
    }
    // Each conversation owns its scroll position. A shared list state can
    // flash the prior session's index before the new tail is positioned.
    val listState = androidx.compose.runtime.key(state.sessionId) { rememberLazyListState() }
    val workTailFollowing = remember(state.sessionId) { mutableStateOf(false) }
    val workReaderPaused = remember(state.sessionId) { mutableStateOf(false) }
    var composerTailViewportAnchor by remember(state.sessionId) { mutableStateOf<Int?>(null) }
    val (scrollHint, scrollConnection) = rememberConversationScrollHint(listState, reverseLayout = false)
    var transcriptInitialPositionReady by rememberSaveable(state.sessionId) { mutableStateOf(false) }
    var questionBusy by remember(state.pendingQuestion?.requestId) { mutableStateOf(false) }
    suspend fun reply(value: String?): Boolean {
        if (questionBusy) return false
        questionBusy = true
        return try {
            withContext(Dispatchers.IO) { onAnswerQuestion(value) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        } finally {
            questionBusy = false
        }
    }
    fun choose(value: String?) {
        if (questionBusy) return
        scope.launch {
            if (!reply(value)) {
                android.widget.Toast.makeText(appContext, R.string.local_question_submit_failed, android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
    val pagedOlderMessages = if (transcriptHistory.sessionId == state.sessionId) {
        transcriptHistory.olderMessages
    } else {
        emptyList()
    }
    // Preserve the initial visible-tail anchor while new streaming rows arrive.
    // The model/runtime can retain a larger hot window without composing it all.
    var visibleTailAnchorId by remember(state.sessionId) { mutableStateOf<String?>(null) }
    LaunchedEffect(state.sessionId, state.messages) {
        if (state.messages.isNotEmpty() &&
            (visibleTailAnchorId == null || state.messages.none { it.id == visibleTailAnchorId })
        ) {
            visibleTailAnchorId = state.messages
                .takeLast(LOCAL_TRANSCRIPT_INITIAL_VISIBLE_DIALOGUE_MESSAGES)
                .first().id
        }
    }
    val visibleLiveMessages = remember(state.messages, visibleTailAnchorId) {
        localTranscriptVisibleLiveWindow(
            state.messages, visibleTailAnchorId,
            LOCAL_TRANSCRIPT_INITIAL_VISIBLE_DIALOGUE_MESSAGES,
        )
    }
    val transcriptMessages = remember(pagedOlderMessages, visibleLiveMessages) {
        mergeLocalTranscriptHistory(pagedOlderMessages, visibleLiveMessages)
    }
    // Cold historical cards are read-only. They are not part of the live Owner snapshot.
    var olderDocumentSnapshots by remember(state.sessionId) {
        mutableStateOf<List<com.labteto.dshmobile.uicontract.UiDocumentSnapshot>>(emptyList())
    }
    LaunchedEffect(state.sessionId, state.usageMode, pagedOlderMessages, nativeDocuments) {
        val ids = pagedOlderMessages.filter { it.role == "assistant" ||
            state.usageMode == LocalUsageMode.WORK && it.role == "user" }.map { it.id }.toSet()
        olderDocumentSnapshots = if (state.usageMode != LocalUsageMode.WORK ||
            nativeDocuments == null || ids.isEmpty()) emptyList()
            else nativeDocuments.olderDocuments(state.sessionId, ids)
    }
    // Media is a persistent chat/Work timeline projection, not an assistant text message.
    val mediaStudioViewModel: LocalMediaStudioViewModel = hiltViewModel()
    var mediaLimit by rememberSaveable(state.sessionId) { mutableStateOf(com.labteto.dshmobile.local.presentation.LocalMediaCreationRuntime.PAGE_SIZE) }
    val mediaFlow = remember(state.sessionId, mediaLimit) { mediaStudioViewModel.sessionPage(state.sessionId, mediaLimit) }
    val mediaPage by mediaFlow.collectAsStateWithLifecycle(initialValue = com.labteto.dshmobile.local.model.LocalMediaPage())
    val generatedMedia = mediaPage.results
    val videoMediaTasks = mediaPage.videos
    val pendingMediaJobs = mediaPage.jobs
    var workToolActivities by remember(state.sessionId) {
        mutableStateOf<List<com.labteto.dshmobile.local.presentation.LocalToolActivityUiItem>>(emptyList())
    }
    var workArtifacts by remember(state.sessionId) {
        mutableStateOf<List<com.labteto.dshmobile.local.presentation.LocalArtifactUiItem>>(emptyList())
    }
    var workArtifactReadFailures by remember(state.sessionId, state.usageMode) { mutableStateOf(0) }
    val timelineLifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(state.sessionId, state.usageMode, workActions, timelineLifecycle) {
        workArtifacts = emptyList()
        if (state.usageMode == LocalUsageMode.WORK && workActions != null) {
            timelineLifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                var lastRevision: com.labteto.dshmobile.local.presentation.LocalWorkHistoryRevision? = null
                val eventUpdates = workActions.eventChanges(state.sessionId).map { Unit }
                val fileUpdates = snapshotFlow {
                    workArtifacts.asSequence()
                        .filter { it.category == "file" }
                        .map { it.reference }.distinct().toList()
                }.distinctUntilChanged().flatMapLatest { paths ->
                    workActions.artifactFileChanges(state.sessionId, paths)
                }
                merge(eventUpdates, fileUpdates).collectLatest {
                    var failures = 0
                    while (true) {
                        try {
                            val (revision, next) = withContext(Dispatchers.IO) {
                                val current = workActions.artifactRevision(state.sessionId)
                                val items = if (current != lastRevision) workActions.artifactsForUi(state.sessionId) else workArtifacts
                                current to workActions.refreshArtifactFiles(state.sessionId, items)
                            }
                            workArtifacts = next
                            workArtifactReadFailures = 0
                            lastRevision = revision
                            break
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            failures++
                            workArtifactReadFailures = failures
                            if (failures == 1 || failures == 3) {
                                com.labteto.dshmobile.observability.AppLog.failure(
                                    "WorkTimeline", "read_artifacts", failure, sessionId = state.sessionId)
                            }
                            delay(workToolReadRetryDelayMs(failures))
                        }
                    }
                }
            }
        }
    }
    var workToolReadFailures by remember(state.sessionId, state.usageMode) { mutableStateOf(0) }
    // Live Work activity is projected only after a commit or lifecycle resume.
    LaunchedEffect(state.sessionId, state.usageMode, state.loading, workActions, timelineLifecycle) {
        workToolReadFailures = 0
        if (!shouldReadWorkToolStatus(state.usageMode, state.loading, state.sessionId) || workActions == null) {
            workToolActivities = emptyList()
        } else timelineLifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val reader = LocalWorkToolActivityReader(
                sequence = { workActions.eventSequenceForUi(state.sessionId) },
                activities = { workActions.toolActivities(state.sessionId) },
            )
            var failures = 0
            observeWorkToolActivityChanges(workActions.eventChanges(state.sessionId), reader) { read ->
                when (read) {
                    is LocalWorkToolActivityRead.Available -> {
                        workToolActivities = read.activities
                        failures = 0
                        workToolReadFailures = 0
                    }
                    is LocalWorkToolActivityRead.Failed -> {
                        workToolActivities = emptyList()
                        failures++
                        workToolReadFailures = failures
                        if (failures == 1 || failures == 3) {
                            com.labteto.dshmobile.observability.AppLog.failure(
                                "WorkTimeline", "read_tool_activity", read.cause, sessionId = state.sessionId)
                        }
                    }
                }
            }
        }
    }
    // Cache each projection stage independently: an active tool tick must not parse the
    // historical transcript or sort the entire media timeline again.
    val baseTranscript = remember(transcriptMessages, state.usageMode) {
        buildLocalTranscript(transcriptMessages, includeWorkProcess = state.usageMode == LocalUsageMode.WORK)
    }
    val mediaTimeline = remember(baseTranscript, state.sessionId, generatedMedia, videoMediaTasks, pendingMediaJobs) {
        mergeLocalMediaTimeline(baseTranscript, state.sessionId, generatedMedia, videoMediaTasks, pendingMediaJobs)
    }
    val withArtifacts = remember(mediaTimeline, state.usageMode, workArtifacts) {
        if (state.usageMode == LocalUsageMode.WORK) appendWorkArtifactsToTranscript(mediaTimeline, workArtifacts)
        else mediaTimeline
    }
    val withActivities = remember(withArtifacts, state.usageMode, workToolActivities, state.running) {
        if (state.usageMode == LocalUsageMode.WORK)
            appendPendingWorkToolActivities(withArtifacts, workToolActivities, state.running)
        else withArtifacts
    }
    // Attach verified files/media to their original receipts before moving the tool rows
    // into one per-turn disclosure. Public progress and final answers stay as separate rows.
    val withReplyAttachments = remember(withActivities) { composeLocalReplyAttachments(withActivities) }
    val transcriptItems = remember(withReplyAttachments, state.usageMode) {
        if (state.usageMode == LocalUsageMode.WORK) foldWorkToolsToTurnStart(withReplyAttachments)
        else withReplyAttachments
    }
    val lastMessageKey = remember(transcriptItems) {
        transcriptItems.lastOrNull { it is LocalTranscriptItem.Message }?.key
    }
    // The running summary follows the current user turn only, not a prior turn's
    // still-cached tool receipts. The tool events remain the single source of truth.
    val currentWorkDisclosure = remember(transcriptItems, transcriptMessages, state.usageMode) {
        val currentUserTurn = transcriptMessages.lastOrNull { it.role == "user" }?.id
        if (state.usageMode == LocalUsageMode.WORK && currentUserTurn != null)
            transcriptItems.filterIsInstance<LocalTranscriptItem.WorkTools>()
                .lastOrNull { it.turnId == currentUserTurn }
        else null
    }
    val currentActiveTool = remember(currentWorkDisclosure?.operations) {
        currentWorkDisclosure?.operations?.let(::latestActiveWorkTool)
    }
    val currentRunningCount = remember(currentWorkDisclosure?.operations) {
        currentWorkDisclosure?.operations?.let(::workToolDisclosureCounts)?.running ?: 0
    }
    val hasOlderTranscript = transcriptHistory.sessionId == state.sessionId &&
        transcriptHistory.hasMore
    val loadingOlderTranscript = transcriptHistory.sessionId == state.sessionId &&
        transcriptHistory.loading
    val transcriptHistoryError = transcriptHistory.error
        ?.takeIf { transcriptHistory.sessionId == state.sessionId }
    val showTranscriptPagingRow = transcriptHistoryError != null || hasOlderTranscript
    val planReview = state.pendingQuestion
        ?.takeIf { state.usageMode == LocalUsageMode.WORK }
        ?.let(::localPlanReviewOf)
    val showEmptyWorkbench = shouldShowEmptyLocalHarness(
        usageMode = state.usageMode,
        transcriptEmpty = transcriptItems.isEmpty(),
    )
    val showStreamingTail = shouldShowWorkStreamingTail(
        running = state.running,
        usageMode = state.usageMode,
        lastItem = localReplyStreamingBoundary(transcriptItems),
    )
    val showConnectGuide = !state.configured && !state.loading && transcriptItems.isEmpty()
    val reviewRequestId = state.pendingQuestion?.takeIf { planReview != null }?.let {
        it.requestId?.takeIf(String::isNotBlank) ?: it.callId
    }
    val reviewOwner = androidx.compose.runtime.key(reviewRequestId) {
        rememberConversationActionOwner(state.sessionId, state.composerIdentity)
    }
    val frame = LocalTranscriptFrame(
        mediaUnavailable = mediaPage.unavailable, olderMedia = mediaPage.hasMore,
        paging = showTranscriptPagingRow, emptyGuide = showEmptyWorkbench || showConnectGuide,
        reviewRequestId = reviewRequestId,
        toolReadError = shouldShowWorkToolReadFailure(workToolReadFailures, state.running || transcriptMessages.isNotEmpty()),
        artifactReadError = state.usageMode == LocalUsageMode.WORK && workArtifactReadFailures > 0,
        streaming = showStreamingTail,
    )
    val transcriptLastListIndex = frame.lastIndex(transcriptItems.size)
    val transcriptTailKey = frame.tailKey(state.sessionId, transcriptItems.lastOrNull()?.key.orEmpty())
    // A search hit may be in cold historical pages. Advance one durable page at a time
    // until the message is present, then scroll to the exact LazyColumn row.
    val locatingSearchResult = transcriptJumpTarget?.sessionId == state.sessionId &&
        !transcriptJumpTarget.messageId.isBlank()
    LaunchedEffect(transcriptJumpTarget, state.sessionId, transcriptItems, frame.firstMessageIndex, hasOlderTranscript,
        loadingOlderTranscript, transcriptHistoryError) {
        val target = transcriptJumpTarget?.takeIf { it.sessionId == state.sessionId }
            ?: return@LaunchedEffect
        if (state.usageMode == LocalUsageMode.WORK) workReaderPaused.value = true
        val messageIndex = transcriptItems.indexOfFirst { item ->
            item is LocalTranscriptItem.Message && item.message.id == target.messageId
        }
        when {
            messageIndex >= 0 -> {
                listState.scrollToItem(frame.firstMessageIndex + messageIndex)
                transcriptInitialPositionReady = true
                if (searchJumpTarget == target) searchJumpTarget = null
            }
            loadingOlderTranscript -> Unit
            hasOlderTranscript && transcriptHistoryError == null -> {
                // Paging changes the keys of this effect. Its own job must finish before
                // the next transcript projection can advance the requested jump.
                scope.launch { onLoadOlderTranscript(state.sessionId) }
            }
            else -> {
                transcriptInitialPositionReady = true
                if (searchJumpTarget == target) {
                    searchJumpTarget = null
                    source.ifCurrent {
                        toastFeedback.second(appContext.getString(if (transcriptHistoryError != null)
                            R.string.journey_message_read_failed else R.string.journey_message_missing))
                    }
                }
            }
        }
    }
    val messageEditingEnabled = true
    val messageActionsEnabled =
        state.configured &&
            !state.loading &&
            !state.running &&
            state.queuedInputCount == 0
    LaunchedEffect(state.sessionId, state.usageMode) {
        showSessionSample = false
        editingUserMessage = null
        teamLaunchPending = false
        teamLaunchSawRunning = false
        showTeamPanel = false
    }

    LaunchedEffect(state.running, state.team.visible, teamLaunchPending) {
        if (!teamLaunchPending) return@LaunchedEffect
        if (state.running) teamLaunchSawRunning = true
        if (state.team.visible || (teamLaunchSawRunning && !state.running)) {
            teamLaunchPending = false
        }
    }

    val imageLimitMessage = stringResource(R.string.local_image_selection_limit, MAX_LOCAL_IMAGE_SELECTION)
    val generatedImageEditPrompt = stringResource(R.string.media_chat_edit_generated_image_prompt)
    val generatedImageMissingMessage = stringResource(R.string.media_chat_edit_generated_image_missing)
    val selection = rememberLocalAttachmentSelection(
        identity = state.composerIdentity?.takeIf { !state.loading && it.sessionId == state.sessionId },
        drafts = attachmentDrafts,
        storageReady = draftStorageReady,
        importAttachment = onImportAttachment,
        onFeedback = { attachmentError = it },
    )

    LaunchedEffect(state.sessionId) {
        transcriptInitialPositionReady = false
        scrollHint.hide()
    }
    LocalTranscriptInitialPositioner(
        sessionId = state.sessionId,
        tailIndex = transcriptLastListIndex,
        tailKey = transcriptTailKey,
        enabled = !transcriptInitialPositionReady && !locatingSearchResult && !workReaderPaused.value,
        onPosition = { index ->
            listState.positionConversationTail(index, startAtTitle = planReview != null)
        },
        onReady = { transcriptInitialPositionReady = true },
    )

    LocalTranscriptAutoPager(
        sessionId = state.sessionId,
        listState = listState,
        enabled = transcriptInitialPositionReady &&
            hasOlderTranscript &&
            !loadingOlderTranscript &&
            transcriptHistoryError == null,
        onLoadOlder = onLoadOlderTranscript,
    )
    val readingElsewhere = planReview != null || locatingSearchResult || workReaderPaused.value
    LaunchedEffect(readingElsewhere) {
        if (readingElsewhere) composerTailViewportAnchor = null
    }
    LocalTranscriptTailFollower(
        listState = listState,
        enabled = transcriptInitialPositionReady && !readingElsewhere && !workTailFollowing.value,
        streaming = showStreamingTail,
        anchoredViewportExtent = composerTailViewportAnchor,
    )
    LocalWorkTimelineAutoScroller(
        listState = listState,
        sessionId = state.sessionId,
        tailIndex = transcriptLastListIndex,
        tailKey = transcriptTailKey,
        startAtTitle = planReview != null,
        isReady = transcriptInitialPositionReady,
        isCatchingUp = workTailFollowing,
        isReaderPaused = workReaderPaused,
    )

    val pageHeader: @Composable () -> Unit = {
        SyMaterialSurface(
            modifier = Modifier.fillMaxWidth()
                .padding(horizontal = SyHostMetrics.screenHorizontal, vertical = SyMetric.gapMd)
                .testTag("sy-global-glass-header"),
            tier = SyMaterialTier.L2_BAR,
            shape = SyShapes.row,
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onOpenDrawer != null) SyIconButton(
                    icon = FeatherIcons.Menu,
                    contentDescription = stringResource(R.string.app_open_navigation),
                    onClick = onOpenDrawer,
                    tint = colors.text,
                    bare = true,
                )
                Column(Modifier.weight(1f)) {
                    WorkSurfaceHeader(
                        sessionId = state.sessionId,
                        sessionBinding = state.composerIdentity,
                        onOpenWorkspaceFiles = onOpenWorkspaceFiles.takeIf {
                            state.sessionId.isNotBlank() && !state.loading
                        },
                        sessionTitle = sessionTitle,
                        statusText = when {
                            state.pendingApproval != null -> "等待工具授权"
                            state.pendingQuestion != null -> "等待确认"
                            workToolReadFailures > 0 -> "执行状态读取异常"
                            state.running && currentActiveTool != null -> {
                                val action = workToolActionLabel(
                                    currentActiveTool.name, currentActiveTool.argumentsPreview,
                                )
                                if (currentActiveTool.phase ==
                                    com.labteto.dshmobile.local.presentation.LocalToolUiPhase.DECLARED
                                ) "等待执行 · $action"
                                else if (currentRunningCount > 1) stringResource(
                                    R.string.work_header_running_count, currentRunningCount, action,
                                ) else stringResource(R.string.work_header_running_action, action)
                            }
                            state.running -> stringResource(R.string.work_header_running)
                            state.loading -> "正在加载"
                            !state.error.isNullOrBlank() -> "执行异常 · " + state.error
                            workToolActivities.lastOrNull()?.phase ==
                                com.labteto.dshmobile.local.presentation.LocalToolUiPhase.FAILED ->
                                    "任务步骤失败 · 可查看工作记录"
                            !state.configured -> "未配置模型"
                            else -> "就绪"
                        },
                        onNewSession = onNewSession,
                        sessionPinned = sessionPinned,
                        onTogglePin = onTogglePinSession,
                        onRenameSession = { renameSessionOpen = true },
                        onDeleteSession = onDeleteSession,
                        onOpenWorkEvidence = workActions?.let { { showWorkEvidence = true } },
                        onOpenDocuments = if (state.sessionId.isNotBlank() && !state.loading) onOpenNativeDocuments else null,
                        onSearchMessages = if (state.sessionId.isNotBlank() && !state.loading) {
                            { loadedSearchState.open = true }
                        } else null,
                        onOpenSample = onSampleSession?.takeIf {
                            state.configured && !state.running && !state.loading && state.messages.isNotEmpty()
                        }?.let { { showSessionSample = true } },
                    )
                }
                // 隐藏大卡片后仍可从顶部直接查看，不占用聊天记录和输入区。
                if (state.usageMode == LocalUsageMode.WORK &&
                    teamCardDismissed && state.team.visible) {
                    SyIconButton(
                        icon = com.labteto.dshmobile.ui.components.SyEntryIcons.GroupChat,
                        contentDescription = stringResource(R.string.local_team_reopen),
                        onClick = { showTeamPanel = true },
                        tint = colors.textSecondary,
                    )
                }
            }
        }
    }
    val pageTranscript: @Composable () -> Unit = {
        Box(Modifier.fillMaxSize().wallpaperReadingBand().nestedScroll(scrollConnection)) {
            val transcriptBody: @Composable () -> Unit = {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = SyMetric.gapLg,
                    end = SyMetric.gapLg,
                    top = SyMetric.gapSection,
                    bottom = SyMetric.gapPage,
                ),
                verticalArrangement = Arrangement.spacedBy(
                    0.dp,
                ),
            ) {
                if (mediaPage.unavailable) {
                    item(key = "media-storage-error") {
                        SyButton(text = stringResource(R.string.media_retry_storage),
                            onClick = { scope.launch { mediaStudioViewModel.retryStorage() } })
                    }
                }
                if (mediaPage.hasMore) {
                    item(key = "older-media-results") {
                        SyButton(text = stringResource(R.string.media_load_older),
                            onClick = { mediaLimit = Math.addExact(mediaLimit, com.labteto.dshmobile.local.presentation.LocalMediaCreationRuntime.PAGE_SIZE) })
                    }
                }
                if (showTranscriptPagingRow) {
                    item(key = "local-transcript-history-status") {
                        LocalTranscriptPagingStatus(
                            loading = loadingOlderTranscript,
                            error = transcriptHistoryError,
                            hasMore = hasOlderTranscript,
                            onRetry = {
                                scope.launch { onLoadOlderTranscript(state.sessionId) }
                            },
                        )
                    }
                }
                if (showConnectGuide) {
                    item(key = "connect-conversation-model") {
                        Column(
                            modifier = Modifier.fillParentMaxSize().padding(horizontal = SyMetric.gapLg),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd, Alignment.CenterVertically),
                        ) {
                            Text(stringResource(R.string.local_work_start_title),
                                style = SyType.large20.withReadingWeight(), color = colors.text,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            Text(stringResource(R.string.local_work_start_connect),
                                style = SyType.small13.withReadingWeight(), color = colors.textSecondary,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                modifier = Modifier.widthIn(max = 280.dp))
                            SyButton(stringResource(R.string.local_model_choose), onClick = {
                                if (state.modelProfiles.isNotEmpty()) showModelPicker = true else onConfigure()
                            })
                        }
                    }
                } else if (showEmptyWorkbench) {
                    item(key = "local-empty-guide") {
                        Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                            EmptyLocalHarness(drafts, draftPreferences, state.sessionId, source)
                        }
                    }
                }
                items(transcriptItems, key = { it.key }) { transcriptItem ->
                    when (transcriptItem) {
                        is LocalTranscriptItem.Message -> Column(
                            modifier = Modifier.padding(vertical = SyMetric.gapMd),
                        ) {
                            LocalMessageRow(
                                message = transcriptItem.message,
                                showCreationShortcut = transcriptItem.key == lastMessageKey,
                                workspacePath = state.workspacePath,
                                onFeedback = toastFeedback.second,
                                skillDisplayNames = skillDisplayNames,
                                canEdit = messageEditingEnabled &&
                                    messageActionsEnabled &&
                                    transcriptItem.message.role == "user",
                                canRegenerate = messageActionsEnabled &&
                                    !transcriptItem.message.proactive &&
                                    state.messages.lastOrNull()?.id == transcriptItem.message.id,
                                onEdit = { message -> editingUserMessage = message },
                                onEditGeneratedImage = { message ->
                                    val generated = editableGeneratedImage(message.visibleBlocks())
                                    val reusable = generated?.let { candidate ->
                                        // Reuse the already saved local attachment; never re-download
                                        // an untrusted URL or copy the image bytes into prompt/history.
                                        val original = resolveLocalTranscriptFile(state.workspacePath, candidate.relativePath)
                                        if (original?.isFile == true && original.length() > 0L) {
                                            LocalImportedAttachment(
                                                name = candidate.name, relativePath = candidate.relativePath,
                                                mediaType = candidate.mediaType, bytes = original.length(),
                                                attachmentId = candidate.attachmentId,
                                                width = candidate.width, height = candidate.height,
                                            )
                                        } else null
                                    }
                                    if (reusable == null) {
                                        attachmentError = generatedImageMissingMessage
                                    } else {
                                        attachmentError = when (localComposerAttachmentDecision(attachments, reusable)) {
                                            LocalComposerAttachmentDecision.ACCEPT -> {
                                                attachments += reusable
                                                val current = drafts[state.sessionId].orEmpty()
                                                drafts.putLocalDraft(state.sessionId,
                                                    listOf(generatedImageEditPrompt, current)
                                                        .filter(String::isNotBlank).joinToString("\n\n"))
                                                null
                                            }
                                            LocalComposerAttachmentDecision.DUPLICATE -> null
                                            LocalComposerAttachmentDecision.IMAGE_LIMIT -> imageLimitMessage
                                        }
                                    }
                                },
                                onCreateMedia = { message, kind ->
                                    mediaRevision = null
                                    mediaSourceMessageId = message.id
                                    mediaInitialPrompt = mediaCreativeDraft(
                                        kind, message.content,
                                        "", "",
                                    )
                                    mediaInitialKind = kind.name
                                    showMediaStudio = true
                                },
                                 onCreateDocument = if (state.usageMode == LocalUsageMode.WORK &&
                                     nativeDocuments != null && messageActionsEnabled &&
                                    transcriptItem.message.role == "assistant" &&
                                    state.messages.any { it.id == transcriptItem.message.id }
                                ) { message -> documentGenerationMessageId = message.id } else null,
                                onLocateSourceMemory = { message -> onLocateMemoryForMessage(message.id) },
                                onRegenerate = onRegenerate,
                            )
                            val isHistoricalDocumentSource = state.messages.none { it.id == transcriptItem.message.id }
                            val inlineDocuments = nativeV6DocumentsForMessage(
                                messageId = transcriptItem.message.id,
                                role = transcriptItem.message.role,
                                workMode = state.usageMode == LocalUsageMode.WORK,
                                snapshots = if (isHistoricalDocumentSource) olderDocumentSnapshots
                                    else nativeDocumentSnapshot.documents,
                            )
                            if (nativeDocuments != null &&
                                (nativeDocumentSnapshot.sessionId == state.sessionId || isHistoricalDocumentSource) &&
                                inlineDocuments.isNotEmpty()) {
                                NativeV6DocumentMessage(
                                    messageId = transcriptItem.message.id,
                                    documents = inlineDocuments,
                                    readOnly = isHistoricalDocumentSource,
                                    controller = nativeDocuments,
                                    onPreparedDraft = {
                                        nativeDocuments.consumePreparedDraft(state.sessionId)?.let { prepared ->
                                            val previous = drafts[state.sessionId].orEmpty()
                                            drafts.putLocalDraft(
                                                state.sessionId,
                                                listOf(prepared, previous).filter(String::isNotBlank).joinToString("\n\n"),
                                            )
                                        }
                                    },
                                )
                            }
                            if (transcriptItem.message.role == "user") {
                                turnUsage.summaries[transcriptItem.message.id]?.let { aggregate ->
                                    LocalTurnUsageButton(aggregate) { turnUsage.open(transcriptItem.message.id) }
                                }
                            }
                        }
                        is LocalTranscriptItem.MediaResult ->
                            if (transcriptItem.groupedResults.size >= 2) {
                                LocalReplyImageGallery(
                                    results = transcriptItem.groupedResults,
                                    viewModel = mediaStudioViewModel,
                                )
                            } else LocalGeneratedMediaResultRow(
                            result = transcriptItem.result,
                            inline = transcriptItem.attachedTo != null,
                            viewModel = mediaStudioViewModel,
                            onRevise = { draft ->
                                mediaRevision = draft
                                mediaInitialPrompt = draft.prompt
                                mediaSourceMessageId = draft.sourceMessageId
                                mediaInitialKind = draft.kind.name
                                showMediaStudio = true
                            },
                            onInsertText = { text ->
                                val previous = drafts[state.sessionId].orEmpty()
                                drafts.putLocalDraft(
                                    state.sessionId,
                                    listOf(previous, text).filter(String::isNotBlank).joinToString("\n\n"),
                                )
                            },
                        )
                        is LocalTranscriptItem.CreationJob -> LocalCreationJobMessageRow(
                            job = transcriptItem.job,
                            inline = transcriptItem.attachedTo != null,
                            viewModel = mediaStudioViewModel,
                        )
                        is LocalTranscriptItem.VideoTask -> LocalGeneratedVideoTaskRow(
                            task = transcriptItem.task,
                            inline = transcriptItem.attachedTo != null,
                            offers = com.labteto.dshmobile.local.model.LocalMediaCatalog.offers(state.modelProfiles),
                            viewModel = mediaStudioViewModel,
                            onRevise = { draft ->
                                mediaRevision = draft
                                mediaInitialPrompt = draft.prompt
                                mediaSourceMessageId = draft.sourceMessageId
                                mediaInitialKind = draft.kind.name
                                showMediaStudio = true
                            },
                        )
                        is LocalTranscriptItem.WorkArtifact -> LocalWorkArtifactMessageRow(
                            artifact = transcriptItem.artifact,
                            inline = transcriptItem.attachedTo != null,
                            workspacePath = state.workspacePath,
                            actions = workActions,
                            onOpen = {
                                onOpenWorkArtifact(workspaceArtifactOrigin(state.sessionId, transcriptItem.artifact))
                            },
                            sessionId = state.sessionId,
                        )
                        is LocalTranscriptItem.Thinking -> ChatThinkingRow(transcriptItem.messages)
                        is LocalTranscriptItem.WorkTools -> Box(
                            modifier = Modifier.fillMaxWidth().animateItem(),
                        ) {
                            LocalWorkToolDisclosureRow(
                                group = transcriptItem,
                                workspacePath = state.workspacePath,
                            )
                        }
                        is LocalTranscriptItem.WorkPendingTool -> Box(
                            modifier = Modifier.fillMaxWidth().animateItem(),
                        ) {
                            WorkPendingToolRow(transcriptItem.activity)
                        }
                        is LocalTranscriptItem.WorkStep -> Box(
                            modifier = Modifier.fillMaxWidth().animateItem(
                                fadeInSpec = tween(durationMillis = com.shenyan.designsystem.foundation.SyMotion.duration(
                                    com.shenyan.designsystem.foundation.SyMotion.pageEnterFadeMs,
                                    com.shenyan.designsystem.foundation.LocalSyReduceMotion.current,
                                    com.shenyan.designsystem.foundation.LocalSyMotionTempo.current,
                                )),
                                placementSpec = tween(durationMillis = com.shenyan.designsystem.foundation.SyMotion.duration(
                                    com.shenyan.designsystem.foundation.SyMotion.toolExpandMs,
                                    com.shenyan.designsystem.foundation.LocalSyReduceMotion.current,
                                    com.shenyan.designsystem.foundation.LocalSyMotionTempo.current,
                                )),
                                fadeOutSpec = null,
                            ),
                        ) {
                            WorkTimelineStepRow(
                                message = transcriptItem.message,
                                workspacePath = state.workspacePath,
                                repeatCount = transcriptItem.repeatCount,
                                activity = transcriptItem.activity,
                                groupedMessages = transcriptItem.groupedMessages,
                                operationGroup = transcriptItem.operationGroup,
                                active = state.running && transcriptItem.message.role != "tool" &&
                                    transcriptItem.key == transcriptItems.lastOrNull()?.key,
                            )
                        }
                    }
                }
                if (frame.toolReadError) {
                    item(key = "work-tool-read-error:${state.sessionId}") {
                        WorkToolStatusNotice()
                    }
                }
                if (frame.artifactReadError) {
                    item(key = "work-artifact-read-error:${state.sessionId}") {
                        WorkToolStatusNotice("成果文件状态读取失败，正在尝试恢复；已保存的成果列表仍可查看")
                    }
                }
                if (showStreamingTail) {
                        item(key = "work-streaming:${state.sessionId}") {
                            LocalStreamingWorkPreview(
                                sessionId = state.sessionId,
                                streamingState = streamingState,
                                waitingForUser = state.pendingApproval != null || state.pendingQuestion != null,
                                lastDurableNarrative = latestDurableWorkNarrativeInCurrentTurn(transcriptMessages),
                            )
                        }
                }
                planReview?.let { review ->
                    item(key = transcriptTailKey) {
                        LocalPlanReviewCard(
                            review = review,
                            busy = questionBusy,
                            onApprove = { reviewOwner.ifCurrent { choose(review.approve) } },
                            onDecline = { reviewOwner.ifCurrent { review.decline?.let { choose(it) } } },
                            onRegenerate = { reviewOwner.ifCurrent { choose(review.regenerate) } },
                        )
                    }
                }
            }
            }
            val shortcutTarget = scrollHint.target ?: ConversationScrollTarget.LATEST.takeIf {
                state.usageMode == LocalUsageMode.WORK && workReaderPaused.value && listState.canScrollForward
            }
            ConversationTranscriptGlass(
                target = shortcutTarget,
                transcript = transcriptBody,
                onClick = { target ->
                    scrollHint.hide()
                    if (state.usageMode == LocalUsageMode.WORK) workReaderPaused.value = true
                    transcriptInitialPositionReady = true
                    scope.launch {
                        val targetIndex = if (target == ConversationScrollTarget.START) 0
                            else listState.layoutInfo.totalItemsCount.dec().coerceAtLeast(0)
                        listState.animateScrollToItem(targetIndex)
                        // A long final reply can fill more than one viewport.
                        if (target == ConversationScrollTarget.LATEST && state.usageMode == LocalUsageMode.WORK) {
                            if (planReview == null) listState.alignWorkTimelineTailAfterScroll(targetIndex)
                            workReaderPaused.value = false
                        }
                    }
                },
            )
        }
    }
    val pageNotices: @Composable () -> Unit = {
        val sendRejectMessage = sendFeedback.rejectReason
            ?.takeIf { sendFeedback.sessionId == state.sessionId }
            ?.let { reason -> localSendRejectMessage(reason, sendFeedback.rejectLimit) }
        val restoreFrame = state.takeIf { draftStorageReady && selection.progress == null && sendRejectMessage == null }
        val currentRestoreFrame by rememberUpdatedState(restoreFrame)
        LocalConversationErrorCard(
            sendRejectMessage = sendRejectMessage,
            showConnectAction = sendFeedback.sessionId == state.sessionId &&
                sendFeedback.rejectReason == LocalSendRejectReason.UNCONFIGURED,
            stateError = state.error,
            restoreRequest = restoreFrame?.restorableText(state, input, attachments.isNotEmpty()),
            onRestoreRequest = {
                val text = currentRestoreFrame?.let { current ->
                    state.restorableText(current, drafts[state.sessionId].orEmpty(), attachments.isNotEmpty())
                }
                if (text != null) drafts.putLocalDraft(state.sessionId, text)
                else toastFeedback.second("会话或草稿已更新，未覆盖当前内容")
            },
            onSwitchModelSource = {
                if (state.modelProfiles.isNotEmpty()) showModelPicker = true else onConfigure()
            },
        )
        attachmentError?.let {
            Text(
                it,
                style = SyType.small13.withReadingWeight(),
                color = colors.dangerInk,
                modifier = Modifier.fillMaxWidth().padding(horizontal = SyMetric.gapLg).composerPoliteFeedback(),
            )
        }

        if (planReview != null && workReaderPaused.value && !locatingSearchResult) {
            SyButton(
                "查看待审方案", variant = SyButtonVariant.Outline,
                modifier = Modifier.fillMaxWidth().padding(horizontal = SyMetric.gapLg),
                onClick = {
                    reviewOwner.ifCurrent {
                        scope.launch {
                            listState.scrollToItem(transcriptLastListIndex)
                            workReaderPaused.value = false
                        }
                    }
                },
            )
        }
        LocalAgentTeamStatusBar(
            team = state.team,
            launchPending = teamLaunchPending,
            dismissed = teamCardDismissed,
            onClick = {
                if (state.team.visible) showTeamPanel = true
            },
            modifier = Modifier.padding(
                horizontal = SyMetric.gapLg,
                vertical = SyMetric.gapSm,
            ),
        )
    }
    Box(Modifier.fillMaxSize()) {
    ConversationPage(
        modifier = Modifier.fillMaxSize().background(rootSurfaceColor).safeDrawingPadding().imePadding(),
        state = state,
        onRevoke = onDisableDeviceTurn,
        onOpenQueue = queuedUserPort?.let { { queuedMessagesOpen = true } },
        header = pageHeader,
        transcript = pageTranscript,
        notices = pageNotices,
    ) {
        LocalConversationComposer(
            state = state,
            composerBound = state.composerIdentity != null,
            skillDisplayNames = skillDisplayNames,
            activeModelProfile = activeModelProfile,
            input = input,
            attachments = attachments,
            attachmentImportProgress = selection.progress?.let { it.index to it.count },
            onCancelAttachmentImport = selection.progress?.cancel,
            onInputChange = { drafts.putLocalDraft(state.sessionId, it) },
            onRemoveAttachment = { index -> attachments.removeAt(index) },
            onSelectPdfPages = { index, pages ->
                attachments.getOrNull(index)?.let { attachment ->
                    attachments[index] = attachment.copy(pdfPages = pages)
                }
            },
            onClearAttachments = attachments::clear,
            onOpenAttachmentPicker = { showAttachmentPicker = true },
            onOpenModelPicker = {
                if (state.modelProfiles.isNotEmpty()) showModelPicker = true else onConfigure()
            },
            onSend = { text, files ->
                withContext(Dispatchers.IO) { onSend(text, files) }
            },
            onSendTask = { text, files ->
                withContext(Dispatchers.IO) { onSendTask(text, files) }
            },
            onSendTeam = { text, files ->
                withContext(Dispatchers.IO) { onSendTeam(text, files) }.also { result ->
                    if (result.accepted) source.ifCurrent {
                        teamLaunchPending = true
                        teamCardDismissed = false
                        teamLaunchSawRunning = false
                    }
                }
            },
            onStop = {
                source.ifCurrent {
                    val receipt = onStop()
                    toastFeedback.second(stopScopeFeedback(receipt, state.queuedInputCount))
                }
            },
            reasoningMode = reasoningMode,
            temperatureLevel = workTemperatureLevel,
            temperatureEnabled = !state.loading && !state.running,
            onTemperatureLevelChange = { level ->
                LocalWorkTemperatureControls.setLevel(state.sessionId, level)
                workTemperatureLevel = LocalWorkTemperatureControls.level(state.sessionId, workTemperatureRange)
            },
            onReasoningModeChange = { mode ->
                LocalReasoningControls.setMode(state.sessionId, mode)
                reasoningMode = LocalReasoningControls.mode(state.sessionId)
            },
            onPlanModeChange = onPlanModeChange,
            onFocusChanged = { focused ->
                composerTailViewportAnchor = if (focused && !readingElsewhere && listState.isConversationTailVisible()) {
                    listState.conversationViewportExtent().takeIf { it > 0 }
                } else {
                    null
                }
            },
        )

    }
    com.labteto.dshmobile.ui.shenyan.SyToastHost(
        toastFeedback,
        modifier = Modifier.align(Alignment.TopCenter).safeDrawingPadding(),
    )
    }

    if (state.usageMode == LocalUsageMode.WORK) {
        documentGenerationMessageId?.let { sourceId ->
            nativeDocuments?.let { documents ->
                NativeV6DocumentGenerationDialog(
                    messageId = sourceId,
                    onDismiss = { documentGenerationMessageId = null },
                    onGenerate = documents::generate,
                )
            }
        }
    }
    V6LoadedConversationSearchHost(
        controller = loadedSearchState,
        transcript = transcriptItems,
        sessionId = state.sessionId,
        search = args.searchTranscript,
        onSelectMessage = { messageId -> searchJumpTarget = LocalTranscriptJumpTarget(state.sessionId, messageId) },
        visible = state.sessionId.isNotBlank(),
        onSearchAll = onOpenGlobalSearch,
    )
    state.pendingApproval
        ?.takeIf { state.usageMode == LocalUsageMode.WORK }
        ?.let { approval ->
        ApprovalDialog(
            approval = approval,
            safeAutoApprovalEnabled = state.safeAutoApprovalEnabled,
            buttons = nativeApprovalButtons(approval, onApprove, onDeny, onAutoApprovePending, onApproveDeviceTurn),
        )
    }
    state.pendingQuestion
        ?.takeIf { state.usageMode == LocalUsageMode.WORK }
        ?.takeUnless { localPlanReviewOf(it) != null }
        ?.let { question ->
        androidx.compose.runtime.key(question.requestId) {
            if (question.mcpFormFields != null || question.mcpUrl != null) {
                McpElicitationDialog(
                    question = question,
                    onAnswer = { reply(it) },
                    onDismiss = { choose(null) },
                )
            } else QuestionDialog(
                question = question.question,
                options = question.options,
                onAnswer = { reply(it) },
                onDismiss = { choose(null) },
                requireConfirmation = workActions != null,
                questionId = question.requestId.orEmpty(),
            )
        }
    }
    if (queuedMessagesOpen && queuedUserPort != null) {
        LocalQueuedUserQueueSheet(
            port = queuedUserPort,
            sessionId = state.sessionId,
            queuedCount = state.queuedInputCount,
            onDismiss = { queuedMessagesOpen = false },
        )
    }

    editingUserMessage?.let { message ->
        LocalEditMessageSheet(
            message = message,
            actionsEnabled = messageActionsEnabled,
            onEditAndResend = onEditAndResend,
            onDismiss = { editingUserMessage = null },
        )
    }

    if (renameSessionOpen) {
        RenameDialog(
            initial = sessionTitle,
            title = stringResource(R.string.chatlist_session_rename),
            onDismiss = { renameSessionOpen = false },
            onConfirm = { title ->
                source.ifCurrent {
                    if (renameSessionOpen && onRenameSession(title)) renameSessionOpen = false
                }
            },
        )
    }

    if (showSessionSample && onSampleSession != null) {
        LocalSessionSampleSheet(
            sessionId = state.sessionId,
            onSample = onSampleSession,
            onDismiss = { showSessionSample = false },
        )
    }
    if (showModelPicker) {
        LocalModelPickerSheet(
            profiles = state.modelProfiles,
            activeProfileId = activeModelProfile?.id,
            onSelect = onSelectModel,
            onConfigure = onConfigure,
            onDismiss = { showModelPicker = false },
        )
    }
    if (showAttachmentPicker) {
        SyResponsiveSheet(
            title = "添加内容",
            onDismiss = { showAttachmentPicker = false },
            showDragHandle = true,
            floating = true,
            scrollable = true,
            seamlessBackground = true,
            dimScrimWhenSeamless = true,
        ) {
            // Four compact icon-and-label actions in one horizontal row.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SyQuickActionTile(
                    icon = FeatherIcons.Camera,
                    label = stringResource(R.string.composer_camera),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        showAttachmentPicker = false
                        if (attachments.count { it.mediaType.startsWith("image/") } >= MAX_LOCAL_IMAGE_SELECTION) {
                            attachmentError = imageLimitMessage
                        } else selection.open(LocalAttachmentSource.CAMERA)
                    },
                )
                SyQuickActionTile(
                    icon = FeatherIcons.Image,
                    label = stringResource(R.string.local_attachment_image),
                    modifier = Modifier.weight(1f),
                    onClick = { showAttachmentPicker = false; selection.open(LocalAttachmentSource.IMAGES) },
                )
                SyQuickActionTile(
                    icon = FeatherIcons.Folder,
                    label = stringResource(R.string.local_attachment_file),
                    modifier = Modifier.weight(1f),
                    onClick = { showAttachmentPicker = false; selection.open(LocalAttachmentSource.FILES) },
                )
                SyQuickActionTile(
                    icon = FeatherIcons.Sparkles,
                    label = stringResource(R.string.media_studio_entry),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        showAttachmentPicker = false
                        mediaRevision = null
                        mediaInitialPrompt = ""
                        mediaSourceMessageId = null
                        mediaInitialKind = com.labteto.dshmobile.local.model.LocalMediaKind.IMAGE.name
                        showMediaStudio = true
                    },
                )
            }
        }
    }

    if (showMediaStudio) {
        SyResponsiveSheet(
            title = stringResource(R.string.media_studio_title),
            onDismiss = { showMediaStudio = false },
            scrollable = true,
            // More room for the editable prompt; other sheets keep their compact height.
            scrollBodyHeightFraction = .85f,
            seamlessBackground = true,
            dimScrimWhenSeamless = true,
        ) {
            LocalMediaStudioSheetContent(
                profiles = state.modelProfiles,
                sessionId = state.sessionId,
                sessionBinding = state.composerIdentity?.takeUnless { state.loading },
                currentPage = mediaPage,
                onOlder = { source.ifCurrent {
                    mediaLimit = Math.addExact(mediaLimit, com.labteto.dshmobile.local.presentation.LocalMediaCreationRuntime.PAGE_SIZE)
                } },
                onLocate = { messageId -> source.ifCurrent {
                    showMediaStudio = false
                    searchJumpTarget = LocalTranscriptJumpTarget(state.sessionId, messageId)
                } },
                onConfigure = { source.ifCurrent { showMediaStudio = false; onConfigure() } },
                viewModel = mediaStudioViewModel,
                onDelivered = { source.ifCurrent { showMediaStudio = false } },
                initialPrompt = mediaInitialPrompt,
                sourceMessageId = mediaSourceMessageId,
                revision = mediaRevision,
                personaVoiceStyle = "",
                initialKind = com.labteto.dshmobile.local.model.LocalMediaKind.valueOf(mediaInitialKind),
                onInsertTranscript = { transcription -> source.ifCurrent {
                    val previous = drafts[state.sessionId].orEmpty()
                    drafts.putLocalDraft(
                        state.sessionId,
                        listOf(previous, transcription).filter(String::isNotBlank).joinToString("\n\n"),
                    )
                    showMediaStudio = false
                } },
            )
        }
    }

    val teamPanelResources = androidx.compose.ui.platform.LocalResources.current
    if (showWorkEvidence && workActions != null && state.usageMode == LocalUsageMode.WORK) {
        LocalWorkEvidenceSheet(state.sessionId, state.workspacePath, workActions,
            onOpenOrigin = { origin -> showWorkEvidence = false; onOpenWorkArtifact(origin) },
            onDismiss = { showWorkEvidence = false })
    }
    if (showTeamPanel && !state.team.visible) {
        LaunchedEffect(state.sessionId) {
            showTeamPanel = false
            toastFeedback.second("团队已结束，已停止读取成员输出。")
        }
    }
    if (showTeamPanel && state.usageMode == LocalUsageMode.WORK && state.team.visible) {
        LocalAgentTeamSheet(
            team = state.team,
            identity = state.composerIdentity,
            onAgentOperation = { agentId, operation, message ->
                requireNotNull(workActions) { "WORK_AGENT_UI_PORT_MISSING" }
                    .agentAction(agentId, operation, message)
            },
            onMemberOutput = onTeamMemberOutput,
            onSendMemberMessage = onSendTeamMemberMessage,
            onStopMember = onStopTeamMember,
            onStopAll = onStopTeam,
            onLeadFollowup = { memberName ->
                val request = teamPanelResources.getString(
                    if (memberName.isBlank()) R.string.local_team_lead_followup_request else R.string.local_team_lead_recover_request,
                    memberName,
                )
                val previous = drafts[state.sessionId].orEmpty()
                drafts.putLocalDraft(state.sessionId, listOf(request, previous).filter(String::isNotBlank).joinToString("\n\n"))
                toastFeedback.second("已放入草稿。需要团队协作时，请从「执行选项」提交。")
                showTeamPanel = false
            },
            onDismiss = {
                teamCardDismissed = true
                showTeamPanel = false
            },
            onCollapse = {
                teamCardDismissed = true
                showTeamPanel = false
            },
        )
    }
}

internal enum class LocalComposerAttachmentDecision {
    ACCEPT,
    DUPLICATE,
    IMAGE_LIMIT,
}

internal fun localComposerAttachmentDecision(
    current: List<LocalImportedAttachment>,
    candidate: LocalImportedAttachment,
    maxImages: Int = MAX_LOCAL_IMAGE_SELECTION,
): LocalComposerAttachmentDecision {
    require(maxImages > 0)
    if (candidate.attachmentId != null && current.any { it.attachmentId == candidate.attachmentId }) {
        return LocalComposerAttachmentDecision.DUPLICATE
    }
    if (
        candidate.mediaType.startsWith("image/") &&
        current.count { it.mediaType.startsWith("image/") } >= maxImages
    ) {
        return LocalComposerAttachmentDecision.IMAGE_LIMIT
    }
    return LocalComposerAttachmentDecision.ACCEPT
}

/** The Work quick-start panel must never enter a Chat conversation, including unbound personas. */
internal fun shouldShowEmptyLocalHarness(
    usageMode: LocalUsageMode,
    transcriptEmpty: Boolean,
): Boolean = usageMode == LocalUsageMode.WORK && transcriptEmpty

@Composable
internal fun EmptyLocalHarness(
    drafts: LocalSessionDraftCache,
    draftPreferences: android.content.SharedPreferences,
    sessionId: String,
    source: ConversationActionOwner,
) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    val filesPrompt = stringResource(R.string.local_prompt_files)
    val researchPrompt = stringResource(R.string.local_prompt_research)
    val tasksPrompt = stringResource(R.string.local_prompt_tasks)
    var suggestionsOpen by remember(source) { mutableStateOf(false) }
    var recentEdit by remember(source) { mutableStateOf<LocalSessionDraftCache.SuggestionEdit?>(null) }
    val onSuggestion: (String) -> Unit = { suggestion ->
        source.ifCurrent {
            recentEdit = drafts.appendSuggestion(draftPreferences, sessionId, suggestion)
        }
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Text(
            stringResource(R.string.local_work_start_title),
            style = SyType.large20.withReadingWeight(),
            color = colors.text,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.widthIn(max = 280.dp),
        )
        Box {
            SyButton(
                text = stringResource(R.string.local_suggestions_title),
                icon = FeatherIcons.Sparkles,
                variant = SyButtonVariant.Outline,
                onClick = { suggestionsOpen = true },
            )
            SyPopupMenu(
                expanded = suggestionsOpen,
                onDismiss = { suggestionsOpen = false },
                seamlessBackground = true,
                items = listOf(
                    SyMenuItem(stringResource(R.string.local_suggestion_files), com.labteto.dshmobile.ui.components.SyEntryIcons.WorkspaceFiles, onClick = { onSuggestion(filesPrompt) }),
                    SyMenuItem(stringResource(R.string.local_suggestion_research), com.labteto.dshmobile.ui.components.SyEntryIcons.Search, onClick = { onSuggestion(researchPrompt) }),
                    SyMenuItem(stringResource(R.string.local_suggestion_tasks), com.labteto.dshmobile.ui.components.SyEntryIcons.Tasks, onClick = { onSuggestion(tasksPrompt) }),
                ),
            )
        }
        recentEdit?.takeIf { drafts[sessionId] == it.updated }?.let { edit ->
            SyButton(
                text = stringResource(R.string.journey_undo_suggestion),
                variant = SyButtonVariant.Ghost,
                onClick = { source.ifCurrent {
                    if (recentEdit === edit) {
                        drafts.undoSuggestion(edit)
                        recentEdit = null
                    }
                } },
            )
        }
    }
}
