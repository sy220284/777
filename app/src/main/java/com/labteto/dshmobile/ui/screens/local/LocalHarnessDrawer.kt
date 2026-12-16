package com.labteto.dshmobile.ui.screens.local

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.labteto.dshmobile.automation.AutomationTask
import com.labteto.dshmobile.local.session.LocalPendingDraft
import com.labteto.dshmobile.local.session.LocalSessionSection
import com.labteto.dshmobile.local.session.LocalSessionSectionSnapshot
import com.labteto.dshmobile.local.session.LocalSessionSummary
import com.labteto.dshmobile.local.session.isArchivedRecord
import com.labteto.dshmobile.local.tools.LocalWorkspaceFile
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.components.SyEntryIcons
import com.labteto.dshmobile.ui.shenyan.SyDialog
import com.labteto.dshmobile.ui.shenyan.SyMenuItem
import com.labteto.dshmobile.ui.shenyan.SyPopupMenu
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet
import com.labteto.dshmobile.ui.theme.SyHostMetrics
import com.shenyan.designsystem.components.LocalSyLiveGlassBacking
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.components.TrailIconAction
import com.shenyan.designsystem.components.TrailListRow
import com.shenyan.designsystem.components.TrailRule
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** The modal panel must remain opaque even above a custom wallpaper or a high-contrast conversation. */
@Composable
internal fun DrawerReadingSurface(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSyLiveGlassBacking provides null) {
        Box(
            Modifier.fillMaxHeight().fillMaxWidth()
                .background(LocalTrailColors.current.paper)
                .testTag("sy-global-glass-drawer"),
        ) { content() }
    }
}

@Composable
internal fun LocalSessionDrawer(
    currentSessionId: String,
    sessions: List<LocalSessionSummary>,
    drawerOpen: Boolean,
    pinnedSessionIds: Set<String>,
    sessionTitleOverrides: Map<String, String>,
    sectionCatalog: LocalSessionSectionSnapshot,
    onCreateSection: (String) -> Boolean,
    onRenameSection: (String, String) -> Boolean,
    onDeleteSection: (String) -> Boolean,
    onMoveSection: (String, Int) -> Boolean,
    onAssignSessionSection: (Set<String>, String?) -> Boolean,
    running: Boolean,
    onNewSession: () -> Unit,
    onSwitchSession: (String) -> Unit,
    readDrafts: suspend () -> List<LocalPendingDraft>,
    onOpenDraft: (LocalPendingDraft) -> Unit,
    onDiscardDraft: suspend (LocalPendingDraft) -> Boolean,
    onDeleteSessions: suspend (Set<String>) -> Int,
    onRenameSession: (String, String) -> Boolean,
    onTogglePinSession: (String) -> Unit,
    onWorkspaceFiles: () -> Unit,
    searchTasks: List<AutomationTask>,
    searchWorkspaceFiles: suspend (String, Int) -> com.labteto.dshmobile.local.files.LocalWorkspaceSearchPage,
    onSearchTask: (AutomationTask) -> Unit,
    onSearchFile: (String) -> Unit,
    onHome: () -> Unit,
    onTasks: () -> Unit,
    currentPage: LocalFeaturePage = LocalFeaturePage.HOME,
    onTools: () -> Unit,
    onSettings: () -> Unit,
    globalSearchOpenRequest: Int = 0,
    globalSearchSeed: String = "",
    onDismissHistory: (() -> Unit)? = null,
    historyOpenRequest: Int = 0,
) {
    val colors = LocalTrailColors.current
    val overlayEpoch = LocalSessionOverlayEpoch.current
    var selectionOpen by remember(currentSessionId, overlayEpoch) { mutableStateOf(false) }
    val selectedIds = remember(currentSessionId, overlayEpoch) { mutableStateListOf<String>() }
    var historyQuery by rememberSaveable { mutableStateOf("") }
    var presentation by rememberSaveable { mutableStateOf(TrailHistoryPresentation.HISTORY) }
    var handledSearchRequest by rememberSaveable { mutableStateOf(0) }
    var handledHistoryRequest by rememberSaveable { mutableStateOf(0) }
    val searchOpen = presentation != TrailHistoryPresentation.HISTORY
    val globalMode = presentation == TrailHistoryPresentation.GLOBAL_SEARCH
    fun endSelection() {
        selectionOpen = false
        selectedIds.clear()
    }
    fun endSearch() {
        historyQuery = ""
        presentation = TrailHistoryPresentation.HISTORY
    }

    // Explicit opening requests are edge-triggered. Returning from a file or task doesn't
    // send a new request and must not turn the user's last search into a blank history panel.
    LaunchedEffect(globalSearchOpenRequest, historyOpenRequest) {
        val showHistory = historyOpenRequest > 0 && historyOpenRequest != handledHistoryRequest
        val showGlobal = globalSearchOpenRequest > 0 && globalSearchOpenRequest != handledSearchRequest
        handledHistoryRequest = historyOpenRequest
        handledSearchRequest = globalSearchOpenRequest
        if (showHistory || showGlobal) endSelection()
        if (showHistory) {
            endSearch()
        } else if (showGlobal) {
            historyQuery = globalSearchSeed
            presentation = TrailHistoryPresentation.GLOBAL_SEARCH
        }
    }
    // Never save a private preview to a Bundle, or scan the draft store on every model delta.
    var drafts by remember(drawerOpen, currentSessionId) { mutableStateOf(emptyList<LocalPendingDraft>()) }
    var draftToDiscard by remember(drawerOpen, currentSessionId, overlayEpoch) { mutableStateOf<LocalPendingDraft?>(null) }
    var draftError by remember(currentSessionId, overlayEpoch) { mutableStateOf(false) }
    var draftBusy by remember(currentSessionId, overlayEpoch) { mutableStateOf(false) }
    var draftReload by remember { mutableStateOf(0) }
    var draftLoading by remember(drawerOpen, currentSessionId, draftReload) { mutableStateOf(drawerOpen) }
    var draftReadFailed by remember(drawerOpen, currentSessionId, draftReload) { mutableStateOf(false) }
    LaunchedEffect(drawerOpen, currentSessionId, draftReload) {
        if (drawerOpen) {
            try {
                drafts = readDrafts()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                drafts = emptyList()
                draftReadFailed = true
            } finally {
                draftLoading = false
            }
        }
    }
    var renameTargetId by remember(currentSessionId, overlayEpoch) { mutableStateOf<String?>(null) }
    var createSectionDialog by remember(currentSessionId, overlayEpoch) { mutableStateOf(false) }
    var renameSectionId by remember(currentSessionId, overlayEpoch) { mutableStateOf<String?>(null) }
    var deleteSectionId by remember(currentSessionId, overlayEpoch) { mutableStateOf<String?>(null) }
    var moveSelectedDialog by remember(currentSessionId, overlayEpoch) { mutableStateOf(false) }
    var sectionError by remember(currentSessionId, overlayEpoch) { mutableStateOf<String?>(null) }
    var deleteCandidateIds by remember(currentSessionId, overlayEpoch) { mutableStateOf<Set<String>>(emptySet()) }
    val keyboardController = LocalSoftwareKeyboardController.current

    val focusManager = LocalFocusManager.current
    var searchFocused by remember { mutableStateOf(false) }
    // Only dismiss the previous editor here. The search field owns its own focus request
    // so replacing it with a selection toolbar cannot address an unattached node.
    val editingSearch = searchOpen && !selectionOpen
    LaunchedEffect(drawerOpen, editingSearch) {
        if ((drawerOpen && !editingSearch) || (!drawerOpen && searchFocused)) {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
    }

    val deleteScope = rememberCoroutineScope()
    var deleteInFlight by remember(currentSessionId, overlayEpoch) { mutableStateOf(false) }
    fun requestDelete(ids: Set<String>) {
        if (deleteInFlight || ids.isEmpty()) return
        deleteInFlight = true
        deleteScope.launch {
            try {
                if (onDeleteSessions(ids) == ids.size) {
                    selectedIds.removeAll(ids)
                    if (selectedIds.isEmpty()) selectionOpen = false
                }
            } finally {
                deleteInFlight = false
            }
        }
    }
    LaunchedEffect(sessions) {
        val availableIds = sessions.mapTo(hashSetOf()) { it.id }
        selectedIds.removeAll { it !in availableIds }
        if (renameTargetId != null && renameTargetId !in availableIds) renameTargetId = null
        if (deleteCandidateIds.any { it !in availableIds }) deleteCandidateIds = emptySet()
        if (selectedIds.isEmpty()) {
            selectionOpen = false
            moveSelectedDialog = false
        }
    }

    BackHandler(enabled = drawerOpen && (selectionOpen || searchOpen)) {
        if (selectionOpen) endSelection() else endSearch()
    }

    val requestPending = historyOpenRequest != handledHistoryRequest || globalSearchOpenRequest != handledSearchRequest
    val fileQuery = if (requestPending) "" else presentation.globalNeedle(historyQuery)
    val globalSearch = fileQuery.isNotEmpty()
    var matchedFiles by remember(fileQuery, handledSearchRequest) {
        mutableStateOf(emptyList<LocalWorkspaceFile>())
    }
    var nextFilePage by remember(fileQuery, handledSearchRequest) { mutableStateOf<Int?>(null) }
    var filePageRequest by remember(fileQuery, handledSearchRequest) { mutableStateOf(0) }
    var completedRequest by remember(fileQuery, handledSearchRequest) { mutableStateOf(-1) }
    var fileSearchLoading by remember(fileQuery, handledSearchRequest) { mutableStateOf(globalSearch) }
    var fileSearchFailed by remember(fileQuery, handledSearchRequest) { mutableStateOf(false) }
    val fileQueryTooLong = fileQuery.length > 128
    LaunchedEffect(fileQuery, handledSearchRequest, drawerOpen, filePageRequest) {
        if (!globalSearch || !drawerOpen || fileQueryTooLong) {
            fileSearchLoading = false
            return@LaunchedEffect
        }
        if (completedRequest == filePageRequest) return@LaunchedEffect
        fileSearchLoading = true
        fileSearchFailed = false
        if (filePageRequest == 0) delay(300)
        // Preserve earlier pages and the last successful cursor on retry or return from preview.
        val offset = nextFilePage ?: 0
        try {
            val page = searchWorkspaceFiles(fileQuery, offset)
            currentCoroutineContext().ensureActive()
            val visibleFiles = page.files.filter { isShareableWorkspacePath(it.path) }
            matchedFiles = ((if (offset == 0) emptyList() else matchedFiles) + visibleFiles)
                .distinctBy(LocalWorkspaceFile::path)
            nextFilePage = page.nextOffset
            completedRequest = filePageRequest
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            fileSearchFailed = true
            completedRequest = filePageRequest
        } finally {
            fileSearchLoading = false
        }
    }
    val matchedTasks = remember(searchTasks, fileQuery) {
        if (globalSearch) localDrawerMatchingTasks(searchTasks, fileQuery) else emptyList()
    }
    val sortedSessions = remember(sessions) {
        sessions.sortedByDescending(LocalSessionSummary::updatedAt)
    }
    val sessionSections = remember(
        sortedSessions,
        pinnedSessionIds,
        historyQuery,
        sessionTitleOverrides,
    ) {
        localDrawerSessionSections(
            sessions = sortedSessions,
            pinnedSessionIds = pinnedSessionIds,
            query = historyQuery,
            sessionTitleOverrides = sessionTitleOverrides,
            preSortedByUpdatedAt = true,
        )
    }
    val groupedHistory = remember(sectionCatalog, sessionSections, searchOpen, historyQuery) {
        localDrawerGroupSessions(
            unpinnedRecent = sessionSections.recent,
            catalog = sectionCatalog,
            includeEmptyGroups = !searchOpen || historyQuery.isBlank(),
        )
    }
    val visibleSectionGroups = groupedHistory.groups
    val ungroupedRecent = groupedHistory.ungrouped
    val historyState = rememberLazyListState()
    val listState = if (searchOpen) key(presentation, handledSearchRequest, historyQuery) {
        rememberLazyListState()
    } else historyState
    val sessionRow: @Composable (LocalSessionSummary, Boolean) -> Unit = { session, pinned ->
        LocalSessionDrawerRow(
            session = session,
            displayTitle = sessionTitleOverrides[session.id] ?: session.title,
            archived = session.isArchivedRecord(),
            current = session.id == currentSessionId,
            pinned = pinned,
            running = running && session.id == currentSessionId,
            selected = session.id in selectedIds,
            selectionOpen = selectionOpen,
            onClick = {
                if (!selectionOpen) onSwitchSession(session.id)
                else if (!selectedIds.remove(session.id)) selectedIds.add(session.id)
            },
            onSelectMultiple = {
                if (session.id !in selectedIds) selectedIds.add(session.id)
                selectionOpen = true
            },
            onRename = { renameTargetId = session.id },
            onTogglePinned = { onTogglePinSession(session.id) },
            onDelete = { deleteCandidateIds = setOf(session.id) },
        )
    }
    val createSection: (() -> Unit)? = if (searchOpen || selectionOpen) null else ({ createSectionDialog = true })
    val noGroups = visibleSectionGroups.isEmpty()
    val noHistory = sessionSections.pinned.isEmpty() && sessionSections.recent.isEmpty()
    val width = (LocalConfiguration.current.screenWidthDp.dp * SyHostMetrics.drawerWidthFraction).coerceAtMost(384.dp)
    ModalDrawerSheet(
        drawerShape = RectangleShape,
        drawerContainerColor = colors.paper,
        windowInsets = WindowInsets(0, 0, 0, 0),
        modifier = Modifier.fillMaxHeight().width(width),
    ) {
        DrawerReadingSurface {
            Column(Modifier.fillMaxHeight().safeDrawingPadding()) {
                Box(Modifier.fillMaxWidth().padding(horizontal = TrailSpace.gap12, vertical = TrailSpace.gap8)) {
                    when {
                        selectionOpen -> TrailHistorySelection(
                            count = selectedIds.size,
                            busy = deleteInFlight,
                            onBack = ::endSelection,
                            onMove = { moveSelectedDialog = true },
                            onDelete = { deleteCandidateIds = selectedIds.toSet() },
                        )
                        searchOpen -> TrailHistorySearch(
                            global = globalMode,
                            query = historyQuery,
                            onQueryChange = { historyQuery = it },
                            onBack = ::endSearch,
                            requestFocus = drawerOpen && !requestPending,
                            onFocused = { searchFocused = it },
                        )
                        else -> TrailHistoryHeader(
                            drawerOpen = drawerOpen,
                            onFilter = { presentation = TrailHistoryPresentation.SESSION_SEARCH },
                            onNew = onNewSession,
                            onClose = onDismissHistory,
                        )
                    }
                }
                TrailRule()
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = TrailSpace.gap8),
                    contentPadding = PaddingValues(bottom = TrailSpace.gap24),
                ) {
                    if (searchOpen && !selectionOpen) item(key = "drawer-search-scope") {
                        Text(
                            stringResource(if (globalMode) R.string.journey_search_scope else R.string.trail_history_filter_scope),
                            modifier = Modifier.padding(TrailSpace.gap12),
                            style = TrailType.metadata.withTrailReadingWeight(),
                            color = colors.supporting,
                        )
                    }
                    if (!searchOpen && !selectionOpen && draftReadFailed) item(key = "drawer-draft-failure") {
                        Text(
                            stringResource(R.string.trail_history_draft_failed),
                            modifier = Modifier.padding(TrailSpace.gap12).semantics { liveRegion = LiveRegionMode.Polite },
                            style = TrailType.support.withTrailReadingWeight(),
                            color = colors.danger,
                        )
                        TrailButton(
                            stringResource(R.string.common_retry), { draftReload++ },
                            kind = TrailButtonKind.QUIET,
                        )
                    }
                    if (!searchOpen && !selectionOpen && drafts.isNotEmpty()) {
                        item(key = "drawer-draft-heading") {
                            DrawerSectionTitle(stringResource(R.string.local_draft_heading), drafts.size)
                        }
                        itemsIndexed(drafts, key = { _, draft -> "draft:" + draft.sessionId }) { index, draft ->
                            LocalPendingDraftRow(
                                draft, index + 1,
                                onOpen = { if (!draftBusy) onOpenDraft(draft) },
                                onDiscard = { if (!draftBusy) draftToDiscard = draft },
                            )
                        }
                    }
                    if (!selectionOpen && matchedTasks.isNotEmpty()) {
                        item(key = "drawer-task-search-heading") {
                            DrawerSectionTitle(stringResource(R.string.tasks_title), matchedTasks.size)
                        }
                        items(matchedTasks, key = { "task-search:" + it.id }) { task ->
                            TrailListRow(
                                title = task.prompt,
                                supporting = if (task.isReadOnlyArchive) stringResource(R.string.tasks_archive_read_only)
                                    else task.actorName ?: task.id,
                                modifier = Modifier.padding(horizontal = TrailSpace.gap12),
                                leading = { Icon(SyEntryIcons.Tasks, null, Modifier.size(TrailSpace.icon), tint = colors.accent) },
                                onClick = { onSearchTask(task) },
                            )
                        }
                    }
                    if (!selectionOpen && matchedFiles.isNotEmpty()) {
                        item(key = "drawer-file-search-heading") {
                            DrawerSectionTitle(stringResource(R.string.chatlist_workspace_files), matchedFiles.size)
                        }
                        items(matchedFiles, key = { "file-search:" + it.path }) { file ->
                            TrailListRow(
                                title = file.path.substringAfterLast('/'),
                                supporting = file.path,
                                modifier = Modifier.padding(horizontal = TrailSpace.gap12),
                                leading = { Icon(FeatherIcons.FileText, null, Modifier.size(TrailSpace.icon), tint = colors.accent) },
                                onClick = { onSearchFile(file.path) },
                            )
                        }
                    }
                    if (!selectionOpen && globalSearch &&
                        (fileSearchLoading || fileSearchFailed || fileQueryTooLong || nextFilePage != null)
                    ) {
                        item(key = "drawer-file-search-status") {
                            val status = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                            if (fileSearchLoading || fileQueryTooLong) {
                                Text(
                                    stringResource(if (fileQueryTooLong) R.string.sidebar_file_search_query_limit else R.string.common_loading),
                                    modifier = status.padding(TrailSpace.gap12),
                                    color = if (fileQueryTooLong) colors.danger else colors.supporting,
                                    style = TrailType.support.withTrailReadingWeight(),
                                )
                            } else {
                                TrailButton(
                                    label = stringResource(
                                        if (fileSearchFailed) R.string.sidebar_file_search_retry else R.string.sidebar_file_search_more,
                                    ),
                                    modifier = status,
                                    onClick = { filePageRequest++ },
                                    kind = TrailButtonKind.QUIET,
                                )
                            }
                        }
                    }
                    if (sessionSections.pinned.isNotEmpty()) {
                        item(key = "drawer-pinned-heading") {
                            DrawerSectionTitle(stringResource(R.string.local_drawer_pinned), sessionSections.pinned.size)
                        }
                        items(sessionSections.pinned, key = { "pinned:" + it.id }) { session -> sessionRow(session, true) }
                    }
                    if (createSection != null && (!noGroups || ungroupedRecent.isEmpty())) {
                        item(key = "section-create-action") {
                            DrawerSectionTitle(stringResource(R.string.trail_history_sections), onCreateSection = createSection)
                        }
                    }
                    visibleSectionGroups.forEach { (section, grouped) ->
                        item(key = "section-title:" + section.id) {
                            var menuOpen by remember(section.id, overlayEpoch, selectionOpen) { mutableStateOf(false) }
                            val sectionIndex = sectionCatalog.sections.indexOfFirst { it.id == section.id }
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(start = TrailSpace.gap12, end = TrailSpace.gap4),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
                            ) {
                                Text(
                                    section.title,
                                    style = TrailType.rowTitle.withTrailReadingWeight(),
                                    color = colors.text,
                                    modifier = Modifier.weight(1f).semantics { heading() },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    grouped.size.toString(),
                                    style = TrailType.metadata.withTrailReadingWeight(),
                                    color = colors.supporting,
                                )
                                if (!selectionOpen && !searchOpen) {
                                    TrailIconAction(
                                        FeatherIcons.MoreVertical,
                                        stringResource(R.string.drawer_manage_section),
                                        onClick = { menuOpen = true },
                                        modifier = Modifier.testTag("trail-history-section:" + section.id),
                                    )
                                }
                                SyPopupMenu(
                                    expanded = menuOpen,
                                    onDismiss = { menuOpen = false },
                                    containerColor = colors.paper,
                                    seamlessBackground = false,
                                    items = listOfNotNull(
                                        SyMenuItem(
                                            text = "重命名分区",
                                            icon = FeatherIcons.Edit3,
                                            onClick = { menuOpen = false; renameSectionId = section.id },
                                        ),
                                        if (sectionIndex > 0) SyMenuItem(
                                            text = "向上移动",
                                            icon = FeatherIcons.ArrowUp,
                                            onClick = {
                                                menuOpen = false
                                                try {
                                                    onMoveSection(section.id, sectionIndex - 1)
                                                    sectionError = null
                                                } catch (failure: Exception) {
                                                    sectionError = failure.message ?: "分区移动失败"
                                                }
                                            },
                                        ) else null,
                                        if (sectionIndex < sectionCatalog.sections.lastIndex) SyMenuItem(
                                            text = "向下移动",
                                            icon = FeatherIcons.ArrowDown,
                                            onClick = {
                                                menuOpen = false
                                                try {
                                                    onMoveSection(section.id, sectionIndex + 1)
                                                    sectionError = null
                                                } catch (failure: Exception) {
                                                    sectionError = failure.message ?: "分区移动失败"
                                                }
                                            },
                                        ) else null,
                                        SyMenuItem(
                                            text = stringResource(R.string.trail_history_remove_section),
                                            icon = FeatherIcons.Trash2,
                                            danger = true,
                                            onClick = { menuOpen = false; deleteSectionId = section.id },
                                        ),
                                    ),
                                )
                            }
                        }
                        items(grouped, key = { "section:" + section.id + ":" + it.id }) { session -> sessionRow(session, false) }
                    }
                    if (ungroupedRecent.isNotEmpty()) {
                        item(key = "drawer-recent-heading") {
                            DrawerSectionTitle(
                                title = stringResource(R.string.local_drawer_recent),
                                count = ungroupedRecent.size,
                                onCreateSection = if (noGroups) createSection else null,
                            )
                        }
                        items(ungroupedRecent, key = { "recent:" + it.id }) { session -> sessionRow(session, false) }
                    }
                    if (searchOpen && historyQuery.isNotBlank() && noHistory &&
                        matchedTasks.isEmpty() && matchedFiles.isEmpty() && nextFilePage == null &&
                        !fileSearchLoading && !fileSearchFailed && !fileQueryTooLong
                    ) {
                        item(key = "drawer-no-sessions") {
                            Text(
                                stringResource(
                                    if (globalMode) R.string.local_drawer_search_empty_both else R.string.trail_history_search_empty,
                                ),
                                style = TrailType.support.withTrailReadingWeight(),
                                color = colors.supporting,
                                modifier = Modifier.padding(TrailSpace.gap12).semantics { liveRegion = LiveRegionMode.Polite },
                            )
                        }
                    } else if (!searchOpen && drawerOpen && noHistory && noGroups &&
                        drafts.isEmpty() && !draftLoading && !draftReadFailed
                    ) {
                        item(key = "trail-history-empty") {
                            TrailListRow(
                                title = stringResource(R.string.trail_history_empty),
                                supporting = stringResource(R.string.trail_history_empty_hint),
                                modifier = Modifier.padding(horizontal = TrailSpace.gap12, vertical = TrailSpace.gap24),
                            )
                        }
                    }
                }
            }
        }
        draftToDiscard?.let { draft ->
            ConfirmDialog(
                title = stringResource(R.string.local_draft_discard),
                body = stringResource(R.string.local_draft_discard_message),
                confirmLabel = stringResource(R.string.local_draft_discard),
                onDismiss = { draftToDiscard = null },
                onConfirm = {
                    draftToDiscard = null
                    draftBusy = true
                    deleteScope.launch {
                        try {
                            if (!onDiscardDraft(draft)) draftError = true
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            draftError = true
                        } finally {
                            draftBusy = false
                            draftReload++
                        }
                    }
                },
            )
        }
        if (draftError) {
            SyDialog(
                title = stringResource(R.string.local_draft_error),
                onDismiss = { draftError = false },
            ) {
                TrailButton(
                    label = stringResource(R.string.common_retry),
                    onClick = { draftError = false; draftReload++ },
                )
            }
        }
        if (sectionError != null) {
            SyDialog(
                title = "分区操作未完成",
                onDismiss = { sectionError = null },
            ) {
                Text(sectionError.orEmpty(), style = TrailType.support.withTrailReadingWeight())
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TrailButton(
                        label = stringResource(R.string.common_ok),
                        onClick = { sectionError = null },
                    )
                }
            }
        }
        if (createSectionDialog) {
            RenameDialog(
                initial = "",
                title = stringResource(R.string.trail_history_create_section),
                onDismiss = { createSectionDialog = false },
                onConfirm = { name ->
                    try {
                        if (onCreateSection(name)) {
                            createSectionDialog = false
                            sectionError = null
                        }
                    } catch (failure: Exception) {
                        sectionError = failure.message ?: "分区保存失败"
                    }
                },
            )
        }
        renameSectionId?.let { id ->
            val section = sectionCatalog.sections.firstOrNull { it.id == id }
            if (section != null) {
                RenameDialog(
                    initial = section.title,
                    title = "重命名分区",
                    onDismiss = { renameSectionId = null },
                    onConfirm = { name ->
                        try {
                            if (onRenameSection(id, name) || section.title == name.trim()) {
                                renameSectionId = null
                                sectionError = null
                            }
                        } catch (failure: Exception) {
                            sectionError = failure.message ?: "分区重命名失败"
                        }
                    },
                )
            }
        }
        deleteSectionId?.let { id ->
            val target = sectionCatalog.sections.firstOrNull { it.id == id }?.title?.takeIf { it.isNotBlank() }
            val warning = stringResource(R.string.trail_history_remove_section_body)
            ConfirmDialog(
                title = stringResource(R.string.trail_history_remove_section),
                body = if (target == null) warning else stringResource(R.string.trail_history_confirm_target, target, warning),
                confirmLabel = stringResource(R.string.trail_history_remove_section),
                onDismiss = { deleteSectionId = null },
                onConfirm = {
                    try {
                        if (onDeleteSection(id)) {
                            deleteSectionId = null
                            sectionError = null
                        }
                    } catch (failure: Exception) {
                        sectionError = failure.message ?: "删除分区失败"
                    }
                },
            )
        }
        if (moveSelectedDialog) {
            val selected = selectedIds.toSet()
            fun commitMove(targetId: String?) {
                try {
                    if (onAssignSessionSection(selected, targetId)) {
                        moveSelectedDialog = false
                        selectedIds.clear()
                        selectionOpen = false
                        sectionError = null
                    } else {
                        sectionError = "选择的会话已变化或无需移动，请刷新后重试"
                    }
                } catch (failure: Exception) {
                    sectionError = failure.message ?: "会话分区移动失败"
                }
            }
            SyResponsiveSheet(
                title = stringResource(R.string.trail_history_move_count, selected.size),
                onDismiss = { moveSelectedDialog = false },
                seamlessBackground = false,
                footer = {
                    TrailButton(
                        label = stringResource(R.string.common_cancel),
                        onClick = { moveSelectedDialog = false },
                        modifier = Modifier.fillMaxWidth(),
                        kind = TrailButtonKind.QUIET,
                    )
                },
            ) {
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                    item(key = "none") {
                        TrailListRow(
                            title = stringResource(R.string.trail_history_unassign),
                            onClick = { commitMove(null) },
                        )
                    }
                    items(sectionCatalog.sections, key = LocalSessionSection::id) { section ->
                        TrailListRow(title = section.title, onClick = { commitMove(section.id) })
                    }
                }
            }
        }
        renameTargetId?.let { id ->
            RenameDialog(
                initial = sessionTitleOverrides[id]
                    ?: sessions.firstOrNull { it.id == id }?.title.orEmpty(),
                title = stringResource(R.string.chatlist_session_rename),
                onDismiss = { renameTargetId = null },
                onConfirm = { title ->
                    if (onRenameSession(id, title)) renameTargetId = null
                },
            )
        }
        if (deleteCandidateIds.isNotEmpty()) {
            val ids = deleteCandidateIds
            val target = historyDeleteTitle(ids, sessions, sessionTitleOverrides)
            val warning = stringResource(R.string.local_delete_session_confirm_message)
            ConfirmDialog(
                title = stringResource(R.string.local_delete_session),
                body = when {
                    ids.size > 1 -> stringResource(R.string.local_delete_sessions_confirm_multiple, ids.size)
                    target != null -> stringResource(R.string.trail_history_confirm_target, target, warning)
                    else -> warning
                },
                confirmLabel = stringResource(R.string.local_delete_session),
                onDismiss = { deleteCandidateIds = emptySet() },
                onConfirm = {
                    deleteCandidateIds = emptySet()
                    requestDelete(ids)
                },
            )
        }

    }
}

@Composable
internal fun LocalPendingDraftRow(
    draft: LocalPendingDraft,
    position: Int,
    onOpen: () -> Unit,
    onDiscard: () -> Unit,
) {
    val title = draft.preview.ifBlank { stringResource(R.string.local_draft_attachments, position) }
    TrailListRow(
        title = title,
        supporting = if (draft.hasAttachments) stringResource(R.string.local_draft_files) else null,
        modifier = Modifier.padding(start = TrailSpace.gap12, end = TrailSpace.gap4),
        onClick = onOpen,
        leading = {
            Icon(FeatherIcons.Edit3, null, Modifier.size(TrailSpace.icon), tint = LocalTrailColors.current.accent)
        },
        trailing = {
            TrailIconAction(
                icon = FeatherIcons.Trash2,
                label = stringResource(R.string.local_draft_discard_label, title),
                onClick = onDiscard,
            )
        },
    )
}
