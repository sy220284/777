package com.labteto.dshmobile.ui.screens.local


import com.shenyan.designsystem.components.SyActivityIndicator
import androidx.activity.BackEventCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import com.shenyan.designsystem.components.SyFlatSurface
import com.shenyan.designsystem.components.LocalTrailChromeActions
import com.shenyan.designsystem.components.TrailChromeActions
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.labteto.dshmobile.ui.screens.tasks.TasksViewModel
import com.labteto.dshmobile.ui.screens.tasks.TaskBoardSection
import com.labteto.dshmobile.ui.screens.tasks.TaskListReturn
import com.labteto.dshmobile.ui.screens.tasks.TaskReturnLink
import com.labteto.dshmobile.ui.screens.tasks.TaskSessionVisit
import com.labteto.dshmobile.ui.screens.tools.CapabilityDestination
import com.labteto.dshmobile.local.tools.LocalTaskCapabilityKind
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.labteto.dshmobile.R
import com.labteto.dshmobile.automation.AutomationMode
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.attachment.LocalImportedAttachment
import com.labteto.dshmobile.local.feature.LocalFeatureCatalog
import com.labteto.dshmobile.local.model.LocalHarnessStreamingState
import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.presentation.LocalConversationSurfaceState
import com.labteto.dshmobile.local.send.LocalSendFeedbackState
import com.labteto.dshmobile.local.send.LocalSendRejectReason
import com.labteto.dshmobile.local.send.LocalSendResult
import com.labteto.dshmobile.local.session.LocalConversationMode
import com.labteto.dshmobile.local.session.isArchivedRecord
import com.labteto.dshmobile.local.session.LocalHarnessMessage
import com.labteto.dshmobile.ui.components.ConversationScrollShortcut
import com.labteto.dshmobile.ui.components.ConversationScrollTarget
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.components.rememberConversationScrollHint
import com.labteto.dshmobile.local.model.canQueryMiniMaxQuota
import com.labteto.dshmobile.ui.screens.settings.SettingsDestination
import com.labteto.dshmobile.ui.theme.BackgroundRegion
import com.labteto.dshmobile.ui.theme.SyAnimations
import com.shenyan.designsystem.foundation.LocalSyMotionTempo
import com.shenyan.designsystem.foundation.LocalSyReduceMotion
import com.shenyan.designsystem.foundation.TrailMotion
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight
import com.labteto.dshmobile.ui.theme.SyHostTheme
import com.labteto.dshmobile.ui.shenyan.LocalSyPalette
import com.labteto.dshmobile.ui.shenyan.SyDimensions
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.LocalAppBackgroundState
import com.labteto.dshmobile.ui.theme.WallpaperSurfaceLevel
import com.labteto.dshmobile.ui.theme.rootSurface
import com.labteto.dshmobile.ui.theme.wallpaperSurface
import com.labteto.dshmobile.ui.theme.withReadingWeight
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun localSendRejectMessage(reason: LocalSendRejectReason, limit: Int?): String = when (reason) {
    LocalSendRejectReason.EMPTY -> stringResource(R.string.local_send_rejected_empty)
    LocalSendRejectReason.LOADING -> stringResource(R.string.local_send_rejected_loading)
    LocalSendRejectReason.UNCONFIGURED -> stringResource(R.string.local_send_rejected_unconfigured)
    LocalSendRejectReason.SESSION_TRANSITION -> stringResource(R.string.local_send_rejected_session_transition)
    LocalSendRejectReason.QUEUE_FULL -> stringResource(
        R.string.local_send_rejected_queue_full,
        limit ?: 0,
    )
    LocalSendRejectReason.QUEUE_UNAVAILABLE -> stringResource(R.string.local_send_rejected_queue_unavailable)
}

/** Local Android home and feature host. */
@Composable
fun LocalHarnessScreen(
    requestedSessionId: String? = null,
    requestedReviewReference: String? = null,
    notificationNonce: String? = null,
    onSessionRequestConsumed: () -> Unit = {},
    onCheckUpdate: () -> Unit = {},
    updateStatus: String? = null,
    viewModel: LocalHarnessViewModel = hiltViewModel(),
) {
    val searchTaskViewModel: TasksViewModel = hiltViewModel()
    val searchTaskState by searchTaskViewModel.state.collectAsStateWithLifecycle()
    val shell by viewModel.shellState.collectAsStateWithLifecycle()
    val conversation by viewModel.workSurfaceState.collectAsStateWithLifecycle()
    val activeModelProfile by viewModel.activeModelProfile.collectAsStateWithLifecycle()
    val networkSearchEnabled by viewModel.networkSearchEnabled.collectAsStateWithLifecycle()
    val sendFeedback by viewModel.sendFeedbackState.collectAsStateWithLifecycle()
    val transcriptHistory by viewModel.transcriptHistory.collectAsStateWithLifecycle()
    val pinnedSessionIds by viewModel.pinnedSessionIds.collectAsStateWithLifecycle()
    val sessionTitleOverrides by viewModel.sessionTitleOverrides.collectAsStateWithLifecycle()
    val sectionCatalog by viewModel.sessionSections.collectAsStateWithLifecycle()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    // Native drags remain finger-tracked; short, explicit animations handle
    // toolbar taps, completed navigation and returning from drawer pages.
    val reducedMotion = LocalSyReduceMotion.current
    val motionTempo = LocalSyMotionTempo.current
    val drawerEnter = TrailMotion.spec<Float>(TrailMotion.drawerEnterMs, reducedMotion, motionTempo)
    val drawerExit = TrailMotion.spec<Float>(TrailMotion.drawerExitMs, reducedMotion, motionTempo)
    @Suppress("DEPRECATION")
    suspend fun openDrawerPromptly() {
        drawerState.animateTo(DrawerValue.Open, drawerEnter)
    }
    @Suppress("DEPRECATION")
    suspend fun closeDrawerPromptly() {
        drawerState.animateTo(DrawerValue.Closed, drawerExit)
    }
    var historyOpenRequest by rememberSaveable { mutableIntStateOf(0) }
    var openGlobalSearchRequest by rememberSaveable { mutableIntStateOf(0) }
    var globalSearchSeed by remember { mutableStateOf("") }
    val trailRail = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 840
    val trailColors = LocalTrailColors.current
    val trailImeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val plainShell = if (LocalAppBackgroundState.current.hasImage) Modifier else Modifier.background(trailColors.paper)
    val scope = rememberCoroutineScope()
    fun openHistoryExplicitly() {
        historyOpenRequest++
        scope.launch { openDrawerPromptly() }
    }
    val context = LocalContext.current
    val resources = LocalResources.current
    val onboardingPreferences = remember(context) {
        context.getSharedPreferences("shenyan_first_launch", android.content.Context.MODE_PRIVATE)
    }
    var onboardingDecided by rememberSaveable { mutableStateOf(false) }
    var presentFirstLaunch by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(shell.loading, shell.sessions, activeModelProfile) {
        if (!onboardingDecided && !shell.loading) {
            presentFirstLaunch = shouldPresentFirstLaunch(
                dismissed = onboardingPreferences.getBoolean("completed", false),
                hasUserContent = shell.sessions.any { !it.blank },
                hasConfiguredModel = activeModelProfile != null,
            )
            onboardingDecided = true
        }
    }
    fun finishFirstLaunch() {
        onboardingPreferences.edit().putBoolean("completed", true).apply()
        presentFirstLaunch = false
    }
    val overlays = remember { SessionOverlayOwner() }
    val frameSource = overlays.capture(conversation.composerIdentity?.takeIf {
        !shell.loading && conversation.sessionId == shell.sessionId && it.sessionId == shell.sessionId
    })
    fun ownsSource() = overlays.owns(frameSource, viewModel::isCurrentSource)
    var newSessionRequest by remember { mutableStateOf<NewSessionRequest?>(null) }
    var archiveSessionId by rememberSaveable { mutableStateOf<String?>(null) }
    var featureStack by rememberSaveable { mutableStateOf(localFeatureHome()) }
    var parkedTrailStacks by rememberSaveable { mutableStateOf<Map<String, List<String>>>(emptyMap()) }
    var managementOpen by rememberSaveable { mutableStateOf(false) }
    var managementOrigin by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var settledSessionId by rememberSaveable { mutableStateOf("") }
    // Foreground navigation is visual immediately; the heavy runtime restore may follow.
    // Never render the previously active transcript under the newly chosen session title.
    var pendingDrawer by remember { mutableStateOf<LocalDrawerSessionRequest?>(null) }
    var pendingDrawerPreview by remember(pendingDrawer) {
        mutableStateOf<List<LocalHarnessMessage>>(emptyList())
    }
    LaunchedEffect(pendingDrawer) {
        val request = pendingDrawer ?: return@LaunchedEffect
        request.dismissWhenSettled({ pendingDrawer }) { pendingDrawer = null }
    }
    LaunchedEffect(pendingDrawer) {
        val request = pendingDrawer ?: return@LaunchedEffect
        val preview = runCatching { viewModel.previewSession(request.sessionId) }.getOrDefault(emptyList())
        if (pendingDrawer === request) pendingDrawerPreview = preview
    }
    var drawerFeatureOriginStack by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var conversationOpenedFromDrawer by rememberSaveable { mutableStateOf(false) }
    var filesMode by rememberSaveable { mutableStateOf(LocalFilesMode.WORKSPACE) }
    var projectFilesMode by rememberSaveable { mutableStateOf(LocalFilesMode.WORKSPACE) }
    var linkedFilesMode by rememberSaveable { mutableStateOf(LocalFilesMode.WORKSPACE) }
    var filesEntryRequest by rememberSaveable { mutableIntStateOf(0) }
    var requestedFilePath by rememberSaveable(shell.sessionId) { mutableStateOf<String?>(null) }
    var requestedFileOrigin by rememberSaveable(shell.sessionId, stateSaver = workspaceFileOriginSaver) {
        mutableStateOf<WorkspaceFileOrigin?>(null)
    }
    var settingsDestination by rememberSaveable { mutableStateOf(SettingsDestination.ROOT) }
    var settingsEntryRequest by rememberSaveable { mutableIntStateOf(0) }
    var memorySourceSessionId by rememberSaveable { mutableStateOf<String?>(null) }
    var memorySourceMessageId by rememberSaveable { mutableStateOf<String?>(null) }
    var taskMode by rememberSaveable { mutableStateOf<AutomationMode?>(null) }
    var notificationReview by rememberSaveable { mutableStateOf<String?>(null) }
    var searchedTaskId by rememberSaveable { mutableStateOf<String?>(null) }
    var taskEntryRequest by rememberSaveable { mutableIntStateOf(0) }
    var restoredTaskSection by rememberSaveable { mutableStateOf<TaskBoardSection?>(null) }
    // A process restart or external notification must never invent a return destination.
    var taskReturn by remember { mutableStateOf<TaskReturnLink?>(null) }
    var restoredTaskList by remember { mutableStateOf<TaskListReturn?>(null) }
    var taskFromDrawer by remember { mutableStateOf(false) }
    var composerHandoff by remember(shell.sessionId) { mutableStateOf<List<String>>(emptyList()) }
    var evidenceOwner by remember(shell.sessionId) { mutableStateOf<SessionOverlaySource?>(null) }
    var showNativeDocuments by remember(shell.sessionId) { mutableStateOf(false) }
    var installedSkillDisplayNames by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var capabilityDestination by rememberSaveable { mutableStateOf(CapabilityDestination.OVERVIEW) }
    val featurePage = localFeatureCurrent(featureStack)
    val trailAnchor = localTrailAnchor(featureStack)
    val trailAtRoot = featureStack.size == 1 && featurePage == trailAnchor.page
    val reviewWork by searchTaskViewModel.activeWork.collectAsStateWithLifecycle(initialValue = emptyList())
    val trailHasApproval = reviewWork.any { it.needsUserAction } ||
        (!searchTaskState.loading && !searchTaskState.listLoadFailed &&
            searchTaskState.tasks.any { it.pendingApproval != null })
    LaunchedEffect(featurePage, shell.sessionId) {
        if (featurePage == LocalFeaturePage.HOME) {
            installedSkillDisplayNames = runCatching { viewModel.installedSkillDisplayNames() }
                .getOrDefault(emptyMap())
        }
    }
    val featureStateHolder = rememberSaveableStateHolder()
    val predictiveBackProgress = remember { Animatable(0f) }

    fun pushFeature(page: LocalFeaturePage) {
        if (page == LocalFeaturePage.WORKSPACE) filesEntryRequest++
        // Keep the drawer origin when opening nested feature pages.
        featureStack = localFeaturePush(featureStack, page)
    }

    fun retireOverlays() {
        overlays.invalidate()
        newSessionRequest = null
        archiveSessionId = null
        evidenceOwner = null
        showNativeDocuments = false
        composerHandoff = emptyList()
    }

    fun requestNewSession(fromDrawer: Boolean) {
        val source = frameSource ?: return
        if (!ownsSource() || newSessionRequest != null) return
        newSessionRequest = NewSessionRequest(source, fromDrawer)
        if (fromDrawer) scope.launch { closeDrawerPromptly() }
    }

    fun openConversationFile(owner: String, origin: WorkspaceFileOrigin?, path: String? = origin?.path) {
        if (!ownsSource() || !frameSource.acceptsFile(owner, origin)) return
        if (origin != null && !origin.matches(owner, path)) return
        requestedFilePath = path
        requestedFileOrigin = origin
        filesMode = LocalFilesMode.CONVERSATION
        pushFeature(LocalFeaturePage.WORKSPACE)
    }

    val requestedDocumentRoute by viewModel.documentRoute.collectAsStateWithLifecycle()
    LaunchedEffect(requestedDocumentRoute) {
        val route = requestedDocumentRoute ?: return@LaunchedEffect
        val destination = LocalFeatureCatalog.resolveDocumentScene(route)
        if (destination == null) {
            viewModel.consumeDocumentRoute(route)
            android.widget.Toast.makeText(
                context, R.string.drawer_route_unavailable, android.widget.Toast.LENGTH_SHORT,
            ).show()
            return@LaunchedEffect
        }
        showNativeDocuments = false
        if (destination == LocalFeaturePage.SETTINGS) {
            settingsDestination = SettingsDestination.ROOT
            settingsEntryRequest++
        }
        pushFeature(destination)
        viewModel.consumeDocumentRoute(route)
    }

    fun prepareSettingsEntry(destination: SettingsDestination) {
        memorySourceSessionId = null
        memorySourceMessageId = null
        settingsDestination = destination
        settingsEntryRequest++
    }

    fun openFeatureFromDrawer(page: LocalFeaturePage) {
        taskReturn = null
        if (page == LocalFeaturePage.WORKSPACE) filesEntryRequest++
        conversationOpenedFromDrawer = false
        val navigation = localFeatureOpenFromDrawer(
            stack = featureStack,
            originStack = drawerFeatureOriginStack,
            page = page,
        )
        drawerFeatureOriginStack = navigation.originStack
        featureStack = navigation.stack
    }

    fun selectTrailAnchor(anchor: TrailAnchor) {
        val previousAnchor = localTrailAnchor(featureStack)
        val next = localTrailSwitchAnchor(featureStack, parkedTrailStacks, anchor) ?: return
        if (previousAnchor == TrailAnchor.PROJECTS) projectFilesMode = filesMode
        if (previousAnchor == TrailAnchor.CONVERSATION) linkedFilesMode = filesMode
        if (anchor == TrailAnchor.PROJECTS) filesMode = projectFilesMode
        if (anchor == TrailAnchor.CONVERSATION) filesMode = linkedFilesMode
        // Keep page reads and scroll state, not stale write or approval surfaces.
        retireOverlays()
        pendingDrawer = null
        taskReturn = null
        restoredTaskList = null
        managementOrigin = null
        managementOpen = false
        drawerFeatureOriginStack = null
        conversationOpenedFromDrawer = false
        parkedTrailStacks = next.parked
        featureStack = next.stack
    }

    fun popFeature() {
        val primary = localTrailBackAnchor(featureStack)
        if (primary != null && drawerFeatureOriginStack == null) {
            selectTrailAnchor(primary)
            return
        }
        val back = localFeatureBack(featureStack, drawerFeatureOriginStack)
        featureStack = back.stack
        drawerFeatureOriginStack = back.drawerOriginStack
        if (back.reopenDrawer) scope.launch { openDrawerPromptly() }
        if (featureStack == managementOrigin) {
            managementOrigin = null
            managementOpen = true
        }
    }

    fun reopenDrawerWhenModalReturns(fromDrawer: Boolean) {
        if (fromDrawer) scope.launch { openDrawerPromptly() }
    }

    fun resetFeatureNavigation(source: TaskSessionVisit? = null, sessionId: String = "") {
        taskReturn = if (localFeatureCurrent(featureStack) == LocalFeaturePage.TASKS &&
            source != null && viewModel.isShowingSession(sessionId)) source.arrived(sessionId, taskEntryRequest)
        else null
        taskFromDrawer = taskReturn != null && drawerFeatureOriginStack != null
        restoredTaskSection = null
        restoredTaskList = null
        drawerFeatureOriginStack = null
        managementOrigin = null
        managementOpen = false
        parkedTrailStacks = emptyMap()
        projectFilesMode = LocalFilesMode.WORKSPACE
        linkedFilesMode = LocalFilesMode.WORKSPACE
        LocalFeatureCatalog.routes
            .filterNot { it == LocalFeaturePage.HOME }
            .forEach { featureStateHolder.removeState(it.name) }
        featureStack = localFeatureHome()
    }

    var pendingSource by remember(featurePage) { mutableStateOf<LocalDrawerSessionRequest?>(null) }
    fun unavailableSource() {
        android.widget.Toast.makeText(
            context, R.string.local_session_target_missing, android.widget.Toast.LENGTH_SHORT,
        ).show()
    }
    LaunchedEffect(featurePage, pendingSource) {
        val request = pendingSource ?: return@LaunchedEffect
        request.completeSourceWhenSettled(
            current = { pendingSource.takeIf { localFeatureCurrent(featureStack) == featurePage } },
            visible = viewModel::isShowingSession,
        ) { opened ->
            if (!opened) {
                pendingSource = null
                unavailableSource()
            } else if (request.sessionId == settledSessionId) {
                // A second tap can return to the original session while a different restore was pending.
                pendingSource = null
                resetFeatureNavigation(request.taskVisit, request.sessionId)
            }
            // A different session is committed by the shell observer below. Do not discard
            // its provenance if the asynchronous owner settles one frame before the shell.
        }
    }

    fun switchToSessionAndShowConversation(
        sessionId: String,
        fromDrawer: Boolean = false,
        fromSource: Boolean = false,
        draft: com.labteto.dshmobile.local.session.LocalPendingDraft? = null,
        taskVisit: TaskSessionVisit? = null,
    ): Boolean {
        // A draft is not a historical summary. The lifecycle owner revalidates its ID on IO.
        if (fromDrawer && draft?.sessionId != sessionId && shell.sessions.none { it.id == sessionId }) return false
        // Offering a newer request can synchronously settle the old one.
        pendingSource = null
        if (shell.sessions.firstOrNull { it.id == sessionId }?.isArchivedRecord() == true) {
            if (fromDrawer) taskReturn = null
            retireOverlays()
            archiveSessionId = sessionId
            scope.launch { closeDrawerPromptly() }
            return true
        }
        archiveSessionId = null
        val request = if ((fromDrawer || fromSource) && (sessionId != shell.sessionId || shell.loading)) {
            LocalDrawerSessionRequest(sessionId, taskVisit)
        } else null
        val accepted = viewModel.switchSession(sessionId, request?.settled)
        if (accepted) {
            retireOverlays()
            if (fromSource) pendingSource = request
            conversationOpenedFromDrawer = fromDrawer
        }
        if (accepted && fromDrawer) {
            // Do not delay the drawer animation on Session IO, model-history replay,
            // control projections, or the next queued navigation request.
            pendingDrawer = request
            resetFeatureNavigation()
            scope.launch { closeDrawerPromptly() }
        } else if (accepted && sessionId == shell.sessionId && request == null) {
            // Tapping the current conversation must return to its conversation surface.
            resetFeatureNavigation(taskVisit, sessionId)
            scope.launch { closeDrawerPromptly() }
        }
        return accepted
    }

    // Opening an archive never rebinds or resets the active conversation.
    LaunchedEffect(shell.sessionId, shell.loading) {
        if (!shell.loading && shell.sessionId.isNotBlank()) {
            if (settledSessionId.isNotBlank() && settledSessionId != shell.sessionId) {
                retireOverlays()
                val request = pendingSource?.takeIf { it.sessionId == shell.sessionId }
                pendingSource = null
                resetFeatureNavigation(request?.taskVisit, shell.sessionId)
                memorySourceSessionId = null
                memorySourceMessageId = null
                settingsDestination = SettingsDestination.ROOT
                taskMode = null
                searchedTaskId = null
                notificationReview = null
                requestedFilePath = null
                requestedFileOrigin = null
                filesMode = LocalFilesMode.WORKSPACE
                composerHandoff = emptyList()
                if (drawerState.isOpen) closeDrawerPromptly()
            }
            settledSessionId = shell.sessionId
        }
    }

    suspend fun deleteSessionsAndNavigate(ids: Set<String>): Int {
        val source = frameSource ?: return 0
        if (!ownsSource()) return 0
        val currentId = source.identity.sessionId
        return try {
            val deleted = viewModel.deleteSessions(ids)
            if (source.epoch != overlays.epoch) return deleted.size
            if (currentId in deleted) {
                retireOverlays()
                resetFeatureNavigation()
                memorySourceSessionId = null
                memorySourceMessageId = null
                settingsDestination = SettingsDestination.ROOT
                taskMode = null
                filesMode = LocalFilesMode.WORKSPACE
                requestedFilePath = null
                requestedFileOrigin = null
                composerHandoff = emptyList()
                closeDrawerPromptly()
            } else if (deleted.isEmpty() && ownsSource()) {
                android.widget.Toast.makeText(
                    context, R.string.local_delete_session_failed, android.widget.Toast.LENGTH_SHORT,
                ).show()
            }
            deleted.size
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (!ownsSource()) return 0
            android.widget.Toast.makeText(
                context, R.string.local_delete_session_failed, android.widget.Toast.LENGTH_SHORT,
            ).show()
            0
        }
    }

    fun useCapabilityInConversation(prompt: String) {
        val source = frameSource ?: return
        if (!ownsSource()) return
        composerHandoff = listOf(source.identity.sessionId, prompt)
        taskMode = null
        capabilityDestination = CapabilityDestination.OVERVIEW
        resetFeatureNavigation()
    }

    val shellActions = LocalShellFeatureUiActions(
        streamingState = viewModel.streamingState,
        queuedUserPort = viewModel.queuedUserPort,
        selectModel = viewModel::selectModel,
        send = viewModel::send,
        sendWithTeam = viewModel::sendWithTeam,
        teamMemberOutput = viewModel::teamMemberOutput,
        sendTeamMemberMessage = viewModel::sendTeamMemberMessage,
        stopTeamMember = viewModel::stopTeamMember,
        stopTeam = viewModel::stopTeam,
        editAndResend = viewModel::editAndResendUserMessage,
        regenerate = viewModel::regenerateReply,
        sampleSession = viewModel::sampleSession,
        searchTranscript = viewModel::searchTranscript,
        loadOlderTranscript = viewModel::loadOlderTranscript,
        importAttachment = viewModel::importAttachment,
        stop = viewModel::stop,
        toggleSessionPinned = viewModel::toggleSessionPinned,
        renameSession = viewModel::renameSession,
        deleteSessions = ::deleteSessionsAndNavigate,
        setPlanMode = viewModel::setPlanMode,
        answerApproval = viewModel::answerApproval,
        approvalPolicy = viewModel.approvalPolicy,
        setNetworkSearchEnabled = viewModel::setNetworkSearchEnabled,
        disableDeviceApprovalLease = viewModel::disableDeviceApprovalLease,
        answerQuestion = viewModel::answerQuestion,
        usageRevision = viewModel.usageRevision,
        turnUsageSummaries = viewModel::turnUsageSummaries,
        turnUsage = viewModel::turnUsage,
        requestUsage = viewModel::requestUsage,
    )
    val workspaceOwner = shell.sessionId
    val workActions = LocalWorkFeatureUiActions(
        workState = viewModel.workState,
        agentAction = viewModel::controlAgent,
        projectActions = viewModel.projectActions,
        queuedUserPort = viewModel.queuedUserPort,
        workspaceFiles = viewModel::workspaceFiles,
        saveWorkspaceFileToDownloads = { path ->
            viewModel.saveWorkspaceFileToDownloadsForSession(workspaceOwner, path)
        },
        importWorkspaceFile = viewModel::importWorkspaceFile,
        exportWorkspaceArchive = viewModel::exportWorkspaceArchive,
        publishedWorkspaceFile = { path ->
            viewModel.publishedWorkspaceFileForSession(workspaceOwner, path)
        },
        workspaceDirectory = viewModel::workspaceDirectory,
        workspaceDirectoryPage = viewModel::workspaceDirectoryPage,
        searchWorkspaceFiles = viewModel::searchWorkspaceFiles,
        searchWorkspacePage = viewModel::searchWorkspacePage,
        stopWorkspaceSearch = viewModel::stopWorkspaceSearch,
        observeWorkspaceFiles = viewModel::observeWorkspaceFiles,
        remoteGitBranches = viewModel::remoteGitBranchesForUi,
        compareLocalGit = viewModel::compareLocalGitForUi,
        compareRemoteGit = viewModel::compareRemoteGitForUi,
        compareCommitGit = viewModel::compareCommitGitForUi,
        findIndependentCodeReview = viewModel::findIndependentCodeReviewForUi,
        runIndependentCodeReview = viewModel::runIndependentCodeReviewForUi,
        acceptIndependentCodeReview = viewModel::acceptIndependentCodeReviewForUi,
        findIndependentSecurityReview = viewModel::findIndependentSecurityReviewForUi,
        runIndependentSecurityReview = viewModel::runIndependentSecurityReviewForUi,
        approveIndependentSecurityReview = viewModel::approveIndependentSecurityReviewForUi,
        conversationFiles = viewModel::conversationFiles,
        previewWorkspaceFile = { path -> viewModel.previewWorkspaceFileForSession(workspaceOwner, path) },
        previewWorkspaceFilePage = { path, offset ->
            viewModel.previewWorkspaceFilePageForSession(workspaceOwner, path, offset)
        },
        artifactsForUi = viewModel::artifactsForUi,
        eventSequenceForUi = viewModel::eventSequenceForUi,
        eventChanges = viewModel::workEventChangesForUi,
        artifactFileChanges = viewModel::workArtifactFileChangesForUi,
        artifactRevision = viewModel::artifactRevisionForUi,
        refreshArtifactFiles = viewModel::refreshArtifactFilesForUi,
        inspectArtifact = viewModel::inspectArtifactForUi,
        historyPage = viewModel::historyPageForUi,
        toolActivities = viewModel::toolActivitiesForUi,
        toolEvidence = viewModel::toolEvidenceForUi,
        requirementEvidence = viewModel::requirementEvidenceForUi,
        linkRequirementEvidence = viewModel::linkRequirementEvidenceForUi,
        relocatedReadPath = { owner, path ->
            if (owner == workspaceOwner && owner.isNotBlank()) viewModel.relocatedWorkspaceReadPath(owner, path)
            else null
        },
    )
    val automationActions = LocalAutomationFeatureUiActions(
        switchSession = { id, source ->
            if (localFeatureCurrent(featureStack) != LocalFeaturePage.TASKS ||
                !source.canOpen(id, taskEntryRequest)) false
            else switchToSessionAndShowConversation(id, fromSource = true, taskVisit = source)
                .also { accepted -> if (!accepted) unavailableSource() }
        },
    )
    val activeConversationState = viewModel.workSurfaceState

    val featureContributions = listOf(
        localShellFeatureUiContribution(
            shell = shell,
            state = activeConversationState,
            activeModelProfile = activeModelProfile,
            sendFeedback = sendFeedback,
            transcriptHistory = transcriptHistory,
            pinnedSessionIds = pinnedSessionIds,
            sessionTitleOverrides = sessionTitleOverrides,
            actions = shellActions,
            workActions = workActions,
            nativeDocuments = viewModel.nativeDocuments,
            ownsFrame = { it != null && it == frameSource?.identity && ownsSource() },
            onOpenLinkedFile = { identity, target ->
                if (identity == frameSource?.identity) openConversationFile(identity.sessionId, target.origin, target.path)
            },
            onOpenWorkArtifact = { identity, origin ->
                if (identity != null) openConversationFile(identity.sessionId, origin)
            },
            onConfigureModel = { openLocalModelSettings(::prepareSettingsEntry, ::pushFeature) },
            onNewSession = { requestNewSession(fromDrawer = false) },
            onOpenDrawer = ::openHistoryExplicitly,
            onOpenGlobalSearch = { query ->
                globalSearchSeed = query
                openGlobalSearchRequest++
                scope.launch { openDrawerPromptly() }
            },
            onOpenNativeDocuments = { showNativeDocuments = true },
            onOpenWorkspaceFiles = { identity ->
                if (identity != null) openConversationFile(identity.sessionId, null)
            },
            onLocateMemoryForMessage = { messageId ->
                memorySourceSessionId = workspaceOwner
                memorySourceMessageId = messageId
                settingsDestination = SettingsDestination.MEMORY_MANAGEMENT
                settingsEntryRequest++
                pushFeature(LocalFeaturePage.SETTINGS)
            },
            composerHandoff = composerHandoff,
            skillDisplayNames = installedSkillDisplayNames,
            onConsumeComposerHandoff = { composerHandoff = emptyList() },
        ),
        localWorkFeatureUiContribution(
            filesMode = filesMode,
            requestedFilePath = requestedFilePath,
            requestedFileOrigin = requestedFileOrigin,
            entryRequest = filesEntryRequest,
            onRequestedFilePathChange = { requestedFileOrigin = null; requestedFilePath = it },
            onRequestedFilePathConsumed = { path ->
                if (requestedFilePath == path) requestedFilePath = null
            },
            shell = shell,
            actions = workActions,
            onFilesModeChange = { filesMode = it },
            onPopFeature = {
                memorySourceSessionId = null
                memorySourceMessageId = null
                popFeature()
            },
            onOpenFromDrawer = ::openFeatureFromDrawer,
            onCloseDrawer = { scope.launch { closeDrawerPromptly() } },
        ),
        localAutomationFeatureUiContribution(
            taskMode = taskMode,
            initialSection = restoredTaskSection,
            listReturn = restoredTaskList?.takeIf { it.entry == taskEntryRequest },
            onListReturnConsumed = { if (restoredTaskList === it) restoredTaskList = null },
            searchedTaskId = searchedTaskId,
            initialReviewReference = notificationReview,
            entryRequest = taskEntryRequest,
            sessions = shell.sessions,
            titleOverrides = sessionTitleOverrides,
            projectActions = viewModel.projectActions,
            onOpenEvidence = if (frameSource == null) null else {
                { if (ownsSource() && featurePage == LocalFeaturePage.TASKS) evidenceOwner = frameSource }
            },
            onCreateViaChat = ::useCapabilityInConversation,
            actions = automationActions,
            onTaskModeChange = { taskMode = it },
            onPopFeature = ::popFeature,
            onOpenFromDrawer = ::openFeatureFromDrawer,
            onCloseDrawer = { scope.launch { closeDrawerPromptly() } },
        ),
        localToolsFeatureUiContribution(
            destination = capabilityDestination,
            onUseCapability = ::useCapabilityInConversation,
            onSettingsDestinationChange = ::prepareSettingsEntry,
            onPushFeature = ::pushFeature,
            onPopFeature = { capabilityDestination = CapabilityDestination.OVERVIEW; popFeature() },
            onOpenFromDrawer = ::openFeatureFromDrawer,
            onCloseDrawer = { scope.launch { closeDrawerPromptly() } },
        ),
        localSettingsFeatureUiContribution(
            settingsDestination = settingsDestination,
            settingsEntryRequest = settingsEntryRequest,
            memorySourceSessionId = memorySourceSessionId,
            memorySourceMessageId = memorySourceMessageId,
            updateStatus = updateStatus,
            onCheckUpdate = onCheckUpdate,
            onSettingsDestinationChange = ::prepareSettingsEntry,
            onPopFeature = ::popFeature,
            onOpenFromDrawer = ::openFeatureFromDrawer,
            onCloseDrawer = { scope.launch { closeDrawerPromptly() } },
        ),
    )

    fun openDrawerEntry(entry: LocalFeatureDrawerEntry) {
        if (entry == LocalFeatureDrawerEntry.TASKS) {
            pendingSource = null
            restoredTaskSection = null
            searchedTaskId = null
            notificationReview = null
            taskEntryRequest++
        }
        val action = localFeatureDrawerAction(entry, featureContributions)
            ?: error("Missing Feature drawer contribution: $entry")
        action()
    }

    LaunchedEffect(
        featureStack,
        drawerFeatureOriginStack,
        featureContributions.map(LocalFeatureUiContribution::moduleId),
    ) {
        val restoredStack = localFeatureRestoreStack(featureStack, featureContributions)
        val restoredOrigin = drawerFeatureOriginStack?.let {
            localFeatureRestoreStack(it, featureContributions)
        }
        if (restoredStack != featureStack) featureStack = restoredStack
        if (restoredOrigin != drawerFeatureOriginStack) drawerFeatureOriginStack = restoredOrigin
    }

    LaunchedEffect(shell.sessionId) {
        viewModel.prepareTranscriptHistory(shell.sessionId)
    }

    // During either direction of the slide, the modal drawer still covers the feature.
    val drawerVisible = drawerState.targetValue == DrawerValue.Open || drawerState.isOpen
    val coveredByDrawer = drawerVisible

    LaunchedEffect(notificationNonce, requestedSessionId, requestedReviewReference, shell.loading, shell.sessionId) {
        val target = requestedSessionId?.takeIf(String::isNotBlank) ?: return@LaunchedEffect
        taskReturn = null
        retireOverlays()
        pendingDrawer = null
        pendingSource = null
        conversationOpenedFromDrawer = false
        if (shell.loading || shell.sessionId.isBlank()) return@LaunchedEffect
        val epoch = overlays.epoch
        if (requestedReviewReference != null) {
            val taskId = searchTaskViewModel.findReview(target, requestedReviewReference)
            if (epoch != overlays.epoch) {
                onSessionRequestConsumed()
                return@LaunchedEffect
            }
            if (taskId != null) {
                onSessionRequestConsumed()
                resetFeatureNavigation()
                notificationReview = requestedReviewReference
                searchedTaskId = taskId
                taskMode = AutomationMode.WORK
                taskEntryRequest++
                pushFeature(LocalFeaturePage.TASKS)
                if (drawerVisible) scope.launch { closeDrawerPromptly() }
                return@LaunchedEffect
            }
            // Expired approvals are context links, not permission to act on a replacement.
        }
        val accepted = acceptLocalSessionNavigation(
            currentSessionId = shell.sessionId,
            targetSessionId = target,
            sessions = shell.sessions,
            onShowCurrent = {
                archiveSessionId = null
                resetFeatureNavigation()
                if (drawerState.isOpen) scope.launch { closeDrawerPromptly() }
            },
            onConsumed = onSessionRequestConsumed,
            resolveUnlistedSource = true,
            switchSession = { switchToSessionAndShowConversation(it, fromSource = true) },
        )
        if (!accepted) {
            android.widget.Toast.makeText(
                context, R.string.local_session_target_missing, android.widget.Toast.LENGTH_SHORT,
            ).show()
        }
    }

    // Child dialogs and the IME close first. Returning creates a fresh read-only navigation
    // selection, never an editor, old confirmation or an approval from a notification.
    val taskReturnEnabled = featurePage == LocalFeaturePage.HOME && !shell.loading && !coveredByDrawer && !managementOpen &&
        newSessionRequest == null && archiveSessionId == null && !showNativeDocuments && evidenceOwner == null &&
        taskReturn?.matches(shell.sessionId, taskEntryRequest) == true &&
        WindowInsets.ime.getBottom(LocalDensity.current) == 0
    BackHandler(enabled = taskReturnEnabled) {
        val current = searchTaskViewModel.state.value
        val destination = taskReturn?.consume(shell.sessionId, taskEntryRequest,
            current.tasks.takeUnless { current.loading || current.listLoadFailed }.orEmpty())
        if (destination != null) {
            taskReturn = null
            taskMode = null
            notificationReview = null
            searchedTaskId = destination.taskId
            restoredTaskSection = destination.section
            taskEntryRequest++
            restoredTaskList = destination.listOrigin?.let { TaskListReturn(taskEntryRequest, it) }
            drawerFeatureOriginStack = localFeatureHome().takeIf { taskFromDrawer }
            pushFeature(LocalFeaturePage.TASKS)
        }
    }
    BackHandler(enabled = coveredByDrawer) {
        scope.launch { closeDrawerPromptly() }
    }
    BackHandler(
        enabled = localConversationShouldReturnToDrawer(
            featurePage, drawerVisible || managementOpen, false, conversationOpenedFromDrawer,
        ),
    ) {
        conversationOpenedFromDrawer = false
        scope.launch { openDrawerPromptly() }
    }

    val reduceMotionForBackGesture = com.shenyan.designsystem.foundation.LocalSyReduceMotion.current
    PredictiveBackHandler(
        enabled = !coveredByDrawer && !managementOpen && featurePage != LocalFeaturePage.HOME,
    ) { progress ->
        var swipeEdge: Int? = null
        try {
            progress.collect { event ->
                val edge = swipeEdge ?: event.swipeEdge.also { swipeEdge = it }
                when (localFeatureOwnedBackAction(featurePage, edge, featureContributions)) {
                    LocalFeatureBackAction.POP_FEATURE -> {
                        // The system owns commit/cancel. Keep the physical edge fixed for this gesture only.
                        val direction = when (edge) {
                            BackEventCompat.EDGE_LEFT -> 1f
                            BackEventCompat.EDGE_RIGHT -> -1f
                            else -> 0f
                        }
                        predictiveBackProgress.snapTo(event.progress.coerceIn(0f, 1f) * direction)
                    }

                    null ->
                        if (predictiveBackProgress.value != 0f) predictiveBackProgress.snapTo(0f)
                }
            }

            when (localFeatureOwnedBackAction(featurePage, swipeEdge, featureContributions)) {
                LocalFeatureBackAction.POP_FEATURE -> {
                    popFeature()
                    predictiveBackProgress.snapTo(0f)
                }

                null -> predictiveBackProgress.snapTo(0f)
            }
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                if (reduceMotionForBackGesture) {
                    predictiveBackProgress.snapTo(0f)
                } else {
                    predictiveBackProgress.animateTo(
                        targetValue = 0f,
                        animationSpec = SyAnimations.predictiveBackSettle,
                    )
                }
            }
            throw cancelled
        }
    }

    // History is modal at every width; the wide primary rail is not a second history list.
    val syDrawerContent: @Composable () -> Unit = {
        CompositionLocalProvider(LocalSessionOverlayEpoch provides overlays.epoch) {
            LocalSessionDrawer(
                currentSessionId = shell.sessionId,
                sessions = shell.sessions,
                drawerOpen = drawerVisible,
                globalSearchOpenRequest = openGlobalSearchRequest,
                globalSearchSeed = globalSearchSeed,
                onDismissHistory = { scope.launch { closeDrawerPromptly() } },
                historyOpenRequest = historyOpenRequest,
                pinnedSessionIds = pinnedSessionIds,
                sessionTitleOverrides = sessionTitleOverrides,
                sectionCatalog = sectionCatalog,
                onCreateSection = viewModel::createSessionSection,
                onRenameSection = viewModel::renameSessionSection,
                onDeleteSection = viewModel::deleteSessionSection,
                onMoveSection = viewModel::moveSessionSection,
                onAssignSessionSection = viewModel::assignSessionSection,
                running = shell.running,
                onNewSession = { requestNewSession(fromDrawer = true) },
                onSwitchSession = { sessionId ->
                    switchToSessionAndShowConversation(sessionId, fromDrawer = true)
                },
                readDrafts = viewModel::pendingDrafts,
                onOpenDraft = { draft ->
                    switchToSessionAndShowConversation(draft.sessionId, fromDrawer = true, draft = draft)
                },
                onDiscardDraft = { ownsSource() && viewModel.discardDraft(it) },
                onDeleteSessions = ::deleteSessionsAndNavigate,
                onRenameSession = { id, title -> ownsSource() && viewModel.renameSession(id, title) },
                onTogglePinSession = { if (ownsSource()) viewModel.toggleSessionPinned(it) },
                onWorkspaceFiles = { openDrawerEntry(LocalFeatureDrawerEntry.WORKSPACE) },
                searchTasks = searchTaskState.tasks,
                searchWorkspaceFiles = viewModel::searchSidebarWorkspacePage,
                onSearchTask = { task ->
                    openDrawerEntry(LocalFeatureDrawerEntry.TASKS)
                    taskMode = task.mode
                    searchedTaskId = task.id
                },
                onSearchFile = { path ->
                    // The ordinary drawer action clears pending file selection. Set the exact
                    // search target AFTER that action so the workspace preview opens it.
                    openDrawerEntry(LocalFeatureDrawerEntry.WORKSPACE)
                    filesMode = LocalFilesMode.WORKSPACE
                    requestedFileOrigin = null
                    requestedFilePath = path
                },
                currentPage = featurePage,
                onHome = {
                    pendingDrawer = null
                    pendingSource = null
                    resetFeatureNavigation()
                    conversationOpenedFromDrawer = true
                    scope.launch { closeDrawerPromptly() }
                },
                onTasks = { openDrawerEntry(LocalFeatureDrawerEntry.TASKS) },
                onTools = {
                    capabilityDestination = CapabilityDestination.OVERVIEW
                    openDrawerEntry(LocalFeatureDrawerEntry.TOOLS)
                },
                onSettings = { openDrawerEntry(LocalFeatureDrawerEntry.SETTINGS) },
            )
        }
    }
    val sySceneContent: @Composable () -> Unit = {
        val waitingForSession = pendingDrawer?.sessionId?.takeIf {
            featurePage == LocalFeaturePage.HOME &&
                (shell.sessionId != it || shell.loading)
        }
        if (waitingForSession != null) {
            // Cheap, read-only rendering of the selected session's SQLite tail.
            // This page is never connected to the outgoing Chat/Work send handlers.
            SyFlatSurface(modifier = Modifier.fillMaxSize(), color = trailColors.paper) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Text(
                        text = shell.sessions.firstOrNull { it.id == waitingForSession }?.title
                            ?.ifBlank { "会话" } ?: "会话",
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        style = TrailType.topBar.withTrailReadingWeight(),
                        color = trailColors.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val previewItems = pendingDrawerPreview
                        .filter { it.role == "user" || it.role == "assistant" }
                        .takeLast(12)
                    val previewScroll = rememberLazyListState()
                    LaunchedEffect(waitingForSession, previewItems.lastOrNull()?.id) {
                        if (previewItems.isNotEmpty()) {
                            previewScroll.scrollToItem(previewItems.lastIndex)
                        }
                    }
                    LazyColumn(
                        state = previewScroll,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (previewItems.isEmpty()) {
                            item(key = "loading-conversation") {
                                Text("正在读取最近消息…", color = trailColors.supporting,
                                    style = TrailType.support.withTrailReadingWeight())
                            }
                        }
                        items(previewItems, key = { it.id }) { message ->
                            val fromUser = message.role == "user"
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = if (fromUser)
                                    Arrangement.End else Arrangement.Start,
                            ) {
                                SyFlatSurface(
                                    modifier = Modifier.fillMaxWidth(0.92f),
                                    shape = RoundedCornerShape(12.dp),
                                    tonalElevation = if (fromUser) 2.dp else 0.dp,
                                ) {
                                    Text(
                                        text = message.content.take(1_500),
                                        modifier = Modifier.padding(12.dp),
                                        style = TrailType.body.withTrailReadingWeight(),
                                        color = trailColors.text,
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        text = "正在恢复会话运行状态…",
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        style = SyType.std14,
                    )
                }
            }
        } else {
            LocalFeatureAnimatedHost(
                stack = featureStack,
                predictiveBackProgress = predictiveBackProgress.value,
                coveredByDrawer = coveredByDrawer || managementOpen,
                modifier = Modifier.fillMaxSize(),
            ) { renderedPage ->
                featureStateHolder.SaveableStateProvider(renderedPage.name) {
                    val interactiveRoot = renderedPage == featurePage && trailAtRoot
                    val backLabel = stringResource(R.string.common_back)
                    CompositionLocalProvider(
                        LocalTrailChromeActions provides TrailChromeActions(
                            onHistory = if (interactiveRoot) ::openHistoryExplicitly else null,
                            onSearch = if (interactiveRoot) ({
                                globalSearchSeed = ""
                                openGlobalSearchRequest++
                                scope.launch { openDrawerPromptly() }
                            }) else null,
                            onManage = if (interactiveRoot) ({ managementOpen = true }) else null,
                            backLabel = backLabel,
                            isAnchorRoot = interactiveRoot,
                        ),
                        LocalSessionOverlayEpoch provides overlays.epoch,
                        LocalAttachmentInspection provides viewModel::inspectAttachment,
                        LocalResourceOwner provides viewModel::documentIdentity,
                    ) {
                        LocalFeaturePageContent(renderedPage, featureContributions)
                    }
                }
            }
        }
    }
    // The first-launch decision is made after persisted sessions and models load.
    // Keep the conversation shell out of the hierarchy until that decision is
    // settled; otherwise the sidebar becomes interactive before onboarding appears.
    if (!onboardingDecided) {
        SyFlatSurface(
            modifier = Modifier.fillMaxSize(),
            color = trailColors.paper,
        ) {
            Box(contentAlignment = Alignment.Center) {
                SyActivityIndicator()
            }
        }
    } else if (presentFirstLaunch) {
        FirstLaunchOnboarding(
            onSkip = ::finishFirstLaunch,
            onStart = { finishFirstLaunch() },
            onConfigureModel = {
                finishFirstLaunch()
                openLocalModelSettings(::prepareSettingsEntry, ::pushFeature)
            },
        )
    } else {
        ModalNavigationDrawer(
            drawerState = drawerState,
            modifier = Modifier.semantics { testTagsAsResourceId = true },
            drawerContent = syDrawerContent,
            scrimColor = trailColors.scrim,
        ) {
            val showAnchors = trailAtRoot && !trailImeVisible
            if (trailRail && showAnchors) {
                Row(Modifier.fillMaxSize().then(plainShell)) {
                    TrailAnchors(trailAnchor, trailHasApproval, ::selectTrailAnchor, rail = true)
                    Box(Modifier.weight(1f)) { sySceneContent() }
                }
            } else {
                Column(Modifier.fillMaxSize().then(plainShell)) {
                    val insetOwner = if (showAnchors) Modifier.consumeWindowInsets(WindowInsets.navigationBars)
                        else Modifier
                    Box(Modifier.weight(1f).then(insetOwner)) { sySceneContent() }
                    if (showAnchors) TrailAnchors(trailAnchor, trailHasApproval, ::selectTrailAnchor, rail = false)
                }
            }
        }
        if (managementOpen) {
            fun openManagementPage(page: LocalFeaturePage) {
                if (!managementOpen) return
                managementOrigin = featureStack.toList()
                managementOpen = false
                if (page == LocalFeaturePage.TOOLS) capabilityDestination = CapabilityDestination.OVERVIEW
                if (page == LocalFeaturePage.SETTINGS) prepareSettingsEntry(SettingsDestination.ROOT)
                pushFeature(page)
            }
            TrailManagement(
                close = { managementOpen = false },
                showCapabilities = { openManagementPage(LocalFeaturePage.TOOLS) },
                showSettings = { openManagementPage(LocalFeaturePage.SETTINGS) },
            )
        }
    }

    archiveSessionId?.let { id ->
        fun closeArchive() {
            if (archiveSessionId != id || overlays.epoch != frameSource?.epoch) return
            archiveSessionId = null
        }
        val record = shell.sessions.firstOrNull { it.id == id && it.isArchivedRecord() }
        if (record != null) {
            ArchivedSessionSheet(
                sessionId = id,
                title = sessionTitleOverrides[id] ?: record.title,
                read = viewModel::archivedPage,
                onDismiss = ::closeArchive,
                onNewSession = {
                    if (archiveSessionId == id && ownsSource() &&
                        viewModel.createSession(LocalConversationMode.INDEPENDENT)) {
                        retireOverlays()
                        resetFeatureNavigation()
                    }
                },
            )
        } else if (!shell.loading) {
            LaunchedEffect(id) {
                closeArchive()
            }
        }
    }
    newSessionRequest?.let { request ->
        fun active() = newSessionRequest === request && overlays.owns(request.source, viewModel::isCurrentSource)
        if (request.source != frameSource) {
            LaunchedEffect(request) { if (newSessionRequest === request) newSessionRequest = null }
        } else {
            NewSessionModeDialog(
                onDismiss = {
                    if (active()) {
                        newSessionRequest = null
                        reopenDrawerWhenModalReturns(request.fromDrawer)
                    }
                },
                onSelect = { mode ->
                    if (active() && viewModel.createSession(mode)) {
                        retireOverlays()
                        conversationOpenedFromDrawer = request.fromDrawer
                    }
                },
            )
        }
    }

    evidenceOwner?.takeIf { source ->
        featurePage == LocalFeaturePage.TASKS && source == frameSource && ownsSource()
    }?.let { source ->
        LocalWorkEvidenceSheet(
            sessionId = source.identity.sessionId,
            workspacePath = shell.workspacePath,
            actions = workActions,
            onOpenOrigin = { origin ->
                if (source == evidenceOwner && ownsSource() && source.acceptsFile(source.identity.sessionId, origin)) {
                    evidenceOwner = null
                    openConversationFile(source.identity.sessionId, origin)
                }
            },
            onDismiss = { if (evidenceOwner == source) evidenceOwner = null },
        )
    }

    if (showNativeDocuments && shell.usageMode == LocalUsageMode.WORK && shell.sessionId.isNotBlank()) {
        NativeV6DocumentsSheet(
            port = viewModel.interactiveDocuments,
            forms = viewModel.documentForms,
            media = viewModel.nativeDocuments.media,
            identity = viewModel::documentIdentity,
            currentMessageId = viewModel::activeDocumentMessageId,
            workMode = shell.usageMode == LocalUsageMode.WORK,
            onPreparedDraft = {
                if (!ownsSource()) return@NativeV6DocumentsSheet
                viewModel.consumePreparedDocumentDraft(workspaceOwner)?.let { text ->
                    composerHandoff = listOf(workspaceOwner, text)
                }
                showNativeDocuments = false
            },
            onDismiss = { if (ownsSource()) showNativeDocuments = false },
        )
    }

}
