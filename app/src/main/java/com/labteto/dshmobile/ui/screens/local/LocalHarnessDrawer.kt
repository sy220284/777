package com.labteto.dshmobile.ui.screens.local

import com.shenyan.designsystem.foundation.SyMetric




import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalConfiguration
import com.labteto.dshmobile.ui.theme.SyHostMetrics
import com.labteto.dshmobile.ui.shenyan.LocalSyPalette
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import com.shenyan.designsystem.components.SyMaterialTier
import com.shenyan.designsystem.components.syMaterialColor
import com.shenyan.designsystem.foundation.LocalSySceneBackdrop
import androidx.compose.ui.graphics.compositeOver
import com.labteto.dshmobile.ui.shenyan.SyDimensions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.labteto.dshmobile.R
import com.shenyan.designsystem.components.SyTextField
import com.shenyan.designsystem.components.SySceneBackgroundSurface
import com.shenyan.designsystem.components.SyMaterialSurface
import com.labteto.dshmobile.local.session.LocalPendingDraft
import com.labteto.dshmobile.local.session.isArchivedRecord
import com.labteto.dshmobile.automation.AutomationTask
import com.labteto.dshmobile.local.tools.LocalWorkspaceFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import com.labteto.dshmobile.local.session.LocalSessionSummary
import com.labteto.dshmobile.local.session.LocalSessionSectionSnapshot
import com.labteto.dshmobile.local.session.LocalSessionSection
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonSize
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.shenyan.designsystem.components.SyIconButton
import com.shenyan.designsystem.components.SyCategoryRow
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.components.SyEntryIcons
import com.labteto.dshmobile.ui.sidebar.SidebarAvatarPicker
import com.labteto.dshmobile.ui.theme.SyShapes
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.withReadingWeight
import kotlinx.coroutines.launch

/** Reuse the existing touch target but replace its fixed icon tile with wallpaper-aware material. */
@Composable
private fun DrawerAdaptiveIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    tint: Color,
) {
    val material = syMaterialColor(SyMaterialTier.L3_CARD)
    SyIconButton(
        icon = icon,
        iconPainter = rememberVectorPainter(icon),
        contentDescription = contentDescription,
        onClick = onClick,
        tint = tint,
        containerColor = material.copy(alpha = material.alpha.coerceAtLeast(.68f)),
        shadowElevation = 0.dp,
    )
}

@Composable
internal fun LocalSessionDrawer(
    currentSessionId: String,
    sessions: List<LocalSessionSummary>,
    gallery: PersonaGalleryUiState,
    onReloadGallery: suspend () -> Result<Unit>,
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
    onOpenPersonaGallery: () -> Unit,
    onOpenPersonaSearchResult: (String) -> Unit,
    onOpenDiary: () -> Unit,
    onTasks: () -> Unit,
    onTools: () -> Unit,
    onSettings: () -> Unit,
    globalSearchOpenRequest: Int = 0,
) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    val sy = LocalSyPalette.current
    // The entire drawer is one adaptive optical layer; nested rows inherit its depth.
    val expandLabel = stringResource(R.string.sy_v5_nav_expand)
    val collapseLabel = stringResource(R.string.sy_v5_nav_collapse)
    val docked = LocalConfiguration.current.screenWidthDp >= 1024
    var syRailCollapsed by rememberSaveable { mutableStateOf(false) }
    var historyQuery by rememberSaveable { mutableStateOf("") }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var handledSearchRequest by rememberSaveable { mutableStateOf(0) }
    LaunchedEffect(globalSearchOpenRequest) {
        if (globalSearchOpenRequest > 0 && globalSearchOpenRequest != handledSearchRequest) {
            handledSearchRequest = globalSearchOpenRequest
            syRailCollapsed = false
            searchOpen = true
        }
    }
    if (docked && syRailCollapsed) {
        // Compact rail shares the exact scene without drawing a solid vertical strip.
        SySceneBackgroundSurface(
            modifier = Modifier.width(SyDimensions.navigationCollapsed).fillMaxHeight(),
            shape = androidx.compose.ui.graphics.RectangleShape,
        ) {
        Column(
            Modifier.fillMaxHeight().safeDrawingPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SyIconButton(
                icon = FeatherIcons.ChevronRight,
                contentDescription = expandLabel,
                onClick = { syRailCollapsed = false }, tint = sy.text,
            )
            DrawerAdaptiveIconButton(icon = SyEntryIcons.NewSession, contentDescription = stringResource(R.string.sy_v5_new_session),
                onClick = onNewSession, tint = sy.text)
            DrawerAdaptiveIconButton(icon = SyEntryIcons.Persona, contentDescription = stringResource(R.string.persona_gallery_title),
                onClick = onOpenPersonaGallery, tint = sy.text)
            DrawerAdaptiveIconButton(icon = SyEntryIcons.WorkspaceFiles, contentDescription = stringResource(R.string.chatlist_workspace_files),
                onClick = onWorkspaceFiles, tint = sy.text)
            DrawerAdaptiveIconButton(icon = SyEntryIcons.Tasks, contentDescription = stringResource(R.string.tasks_title),
                onClick = onTasks, tint = sy.text)
            DrawerAdaptiveIconButton(icon = SyEntryIcons.Settings, contentDescription = stringResource(R.string.sy_v5_settings),
                onClick = onSettings, tint = sy.text)
        }
        }
        return
    }
    var selectionOpen by remember { mutableStateOf(false) }
    // Never save a private preview to a Bundle, or scan the draft store on every model delta.
    var drafts by remember(drawerOpen, currentSessionId) { mutableStateOf(emptyList<LocalPendingDraft>()) }
    var draftToDiscard by remember(drawerOpen, currentSessionId) { mutableStateOf<LocalPendingDraft?>(null) }
    var draftError by remember { mutableStateOf(false) }
    var draftBusy by remember { mutableStateOf(false) }
    var draftReload by remember { mutableStateOf(0) }
    LaunchedEffect(drawerOpen, currentSessionId, draftReload) {
        if (drawerOpen) {
            try {
                drafts = readDrafts()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                drafts = emptyList()
                draftError = true
            }
        }
    }
    var renameTargetId by remember { mutableStateOf<String?>(null) }
    var createSectionDialog by remember { mutableStateOf(false) }
    var renameSectionId by remember { mutableStateOf<String?>(null) }
    var deleteSectionId by remember { mutableStateOf<String?>(null) }
    var moveSelectedDialog by remember { mutableStateOf(false) }
    var sectionError by remember { mutableStateOf<String?>(null) }
    var deleteCandidateIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val searchFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    val focusManager = LocalFocusManager.current
    var searchFocused by remember { mutableStateOf(false) }
    // One owner hands focus from the composer to search. A second host effect at
    // the end of the drawer animation must not hide the newly opened keyboard.
    LaunchedEffect(drawerOpen, searchOpen, handledSearchRequest) {
        if (drawerOpen && searchOpen) {
            searchFocusRequester.requestFocus()
            keyboardController?.show()
        } else if (searchFocused || (drawerOpen && !docked)) {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
    }

    val selectedIds = remember { mutableStateListOf<String>() }
    val deleteScope = rememberCoroutineScope()
    var deleteInFlight by remember { mutableStateOf(false) }
    fun requestDelete(ids: Set<String>) {
        if (deleteInFlight || ids.isEmpty()) return
        deleteInFlight = true
        deleteScope.launch {
            try {
                if (onDeleteSessions(ids) > 0) {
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
        if (selectedIds.isEmpty()) selectionOpen = false
    }

    BackHandler(enabled = drawerOpen && (selectionOpen || searchOpen)) {
        when {
            selectionOpen -> {
                selectionOpen = false
                selectedIds.clear()
            }
            searchOpen -> {
                searchOpen = false
                historyQuery = ""
                keyboardController?.hide()
            }
        }
    }

    val globalSearch = searchOpen && historyQuery.isNotBlank()
    val fileQuery = historyQuery.trim()
    var matchedFiles by remember(fileQuery, globalSearch, drawerOpen) {
        mutableStateOf(emptyList<LocalWorkspaceFile>())
    }
    var nextFilePage by remember(fileQuery, globalSearch, drawerOpen) { mutableStateOf<Int?>(null) }
    var filePageRequest by remember(fileQuery, globalSearch, drawerOpen) { mutableStateOf(0) }
    var fileSearchLoading by remember(fileQuery, globalSearch, drawerOpen) {
        mutableStateOf(globalSearch && drawerOpen)
    }
    var fileSearchFailed by remember(fileQuery, globalSearch, drawerOpen) { mutableStateOf(false) }
    val fileQueryTooLong = fileQuery.length > 128
    LaunchedEffect(fileQuery, globalSearch, drawerOpen, filePageRequest) {
        if (!globalSearch || !drawerOpen || fileQueryTooLong) {
            fileSearchLoading = false
            return@LaunchedEffect
        }
        if (filePageRequest == 0) delay(300)
        fileSearchLoading = true
        // The cursor advances only on success; retry must not discard earlier pages.
        val offset = nextFilePage ?: 0
        fileSearchFailed = false
        try {
            val page = searchWorkspaceFiles(fileQuery, offset)
            val visibleFiles = page.files.filter { isShareableWorkspacePath(it.path) }
            matchedFiles = ((if (offset == 0) emptyList() else matchedFiles) + visibleFiles)
                .distinctBy(LocalWorkspaceFile::path)
            nextFilePage = page.nextOffset
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            fileSearchFailed = true
        } finally {
            fileSearchLoading = false
        }
    }
    val matchedTasks = remember(searchTasks, historyQuery, globalSearch) {
        if (globalSearch) localDrawerMatchingTasks(searchTasks, historyQuery) else emptyList()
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
    val matchedPersonas = remember(gallery.entries, historyQuery, globalSearch) {
        if (globalSearch) localDrawerMatchingPersonas(gallery.entries, historyQuery) else emptyList()
    }
    ModalDrawerSheet(
        drawerShape = androidx.compose.ui.graphics.RectangleShape,
        drawerContainerColor = androidx.compose.ui.graphics.Color.Transparent,
        windowInsets = WindowInsets(0, 0, 0, 0), // Edge-to-edge backdrop, inset content only.
        modifier = Modifier.fillMaxHeight().width(
            if (docked) SyDimensions.navigationExpanded
            else LocalConfiguration.current.screenWidthDp.dp * SyHostMetrics.drawerWidthFraction
        ),
    ) {
        // The glass panel samples the shared scene for either palette and every wallpaper.
        SyMaterialSurface(
            modifier = Modifier.fillMaxHeight().testTag("sy-global-glass-drawer"),
            tier = SyMaterialTier.L4_OVERLAY,
            shape = androidx.compose.ui.graphics.RectangleShape,
        ) {
        Column(
            Modifier.fillMaxHeight().safeDrawingPadding()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = SyMetric.gapLg, end = SyMetric.gapLg, top = SyMetric.gapLg),
                verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (docked) {
                        SyIconButton(
                            icon = FeatherIcons.ChevronLeft,
                            contentDescription = collapseLabel,
                            onClick = { syRailCollapsed = true }, tint = sy.text,
                        )
                    }
                    SidebarAvatarPicker(drawerOpen = drawerOpen)
                    Spacer(Modifier.width(SyMetric.gapMd))
                    Text(
                        stringResource(R.string.app_name),
                        style = SyType.title22.withReadingWeight(),
                        color = colors.text,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    DrawerAdaptiveIconButton(
                        icon = SyEntryIcons.Search,
                        contentDescription = stringResource(R.string.common_search),
                        onClick = {
                            searchOpen = !searchOpen
                            if (!searchOpen) {
                                historyQuery = ""
                                keyboardController?.hide()
                            }
                        },
                        tint = sy.text,
                    )
                    DrawerAdaptiveIconButton(
                        icon = SyEntryIcons.NewSession,
                        contentDescription = stringResource(R.string.chatlist_new_session),
                        onClick = onNewSession,
                        tint = sy.text,
                    )

                }

                if (searchOpen) {
                    SyTextField(
                        value = historyQuery,
                        onValueChange = { historyQuery = it },
                        modifier = Modifier.fillMaxWidth().focusRequester(searchFocusRequester)
                            .onFocusChanged { searchFocused = it.hasFocus },
                        placeholder = { Text(stringResource(R.string.local_drawer_search_people_sessions)) },
                        leadingIcon = {
                            Icon(SyEntryIcons.Search, contentDescription = null, tint = colors.textTertiary)
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { keyboardController?.hide() }),
                        shape = SyShapes.pillFull,
                        flat = true,
                    )
                }





            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = SyMetric.gapLg),
                contentPadding = PaddingValues(bottom = SyMetric.gapLg),
                verticalArrangement = Arrangement.spacedBy(SyMetric.gapSm),
            ) {
                if (!searchOpen || historyQuery.isBlank()) item(key = "drawer-feature-actions") {
                    Column(
                        modifier = Modifier.padding(top = SyMetric.gapLg),
                        verticalArrangement = Arrangement.spacedBy(SyMetric.gapXs),
                    ) {
                        DrawerQuickActions(
                            onOpenPersonaGallery = onOpenPersonaGallery,
                            onOpenDiary = onOpenDiary,
                            onTasks = onTasks,
                            onWorkspaceFiles = onWorkspaceFiles,
                            onTools = onTools,
                        )
                    }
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
                if (globalSearch && gallery.status != GalleryReadStatus.READY) {
                    item(key = "drawer-persona-read-status") {
                        GalleryReadFeedback(gallery, onReloadGallery)
                    }
                }
                if (matchedPersonas.isNotEmpty()) {
                    item(key = "drawer-persona-heading") {
                        DrawerSectionTitle(
                            title = stringResource(R.string.local_drawer_search_people_heading),
                            count = matchedPersonas.size,
                        )
                    }
                    items(matchedPersonas, key = { "persona:" + it.id }) { entry ->
                        SyCategoryRow(
                            icon = SyEntryIcons.Persona,
                            title = entry.persona.name,
                            subtitle = entry.persona.coreIdentity.ifBlank {
                                stringResource(R.string.local_drawer_search_open_gallery)
                            },
                            value = stringResource(R.string.local_drawer_search_open_gallery),
                            onClick = { onOpenPersonaSearchResult(entry.id) },
                        )
                    }
                }

                if (matchedTasks.isNotEmpty()) {
                    item(key = "drawer-task-search-heading") {
                        DrawerSectionTitle(stringResource(R.string.tasks_title), matchedTasks.size)
                    }
                    items(matchedTasks, key = { "task-search:" + it.id }) { task ->
                        SyCategoryRow(
                            icon = SyEntryIcons.Tasks,
                            title = task.prompt,
                            subtitle = if (task.isReadOnlyArchive) stringResource(R.string.tasks_archive_read_only)
                                else task.actorName ?: task.id,
                            onClick = { onSearchTask(task) },
                        )
                    }
                }
                if (matchedFiles.isNotEmpty()) {
                    item(key = "drawer-file-search-heading") {
                        DrawerSectionTitle(stringResource(R.string.chatlist_workspace_files), matchedFiles.size)
                    }
                    items(matchedFiles, key = { "file-search:" + it.path }) { file ->
                        SyCategoryRow(
                            icon = SyEntryIcons.WorkspaceFiles,
                            title = file.path.substringAfterLast('/'),
                            subtitle = file.path,
                            onClick = { onSearchFile(file.path) },
                        )
                    }
                }
                if (globalSearch && (fileSearchLoading || fileSearchFailed || fileQueryTooLong || nextFilePage != null)) {
                    item(key = "drawer-file-search-status") {
                        when {
                            fileSearchLoading -> Text(stringResource(R.string.common_loading))
                            fileQueryTooLong -> Text(stringResource(R.string.sidebar_file_search_query_limit))
                            else -> SyButton(
                                text = stringResource(if (fileSearchFailed) R.string.sidebar_file_search_retry else R.string.sidebar_file_search_more),
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                onClick = { filePageRequest++ },
                                variant = SyButtonVariant.Ghost,
                                size = SyButtonSize.Small,
                            )
                        }
                    }
                }

                if (sessionSections.pinned.isNotEmpty()) {
                    item(key = "drawer-pinned-heading") {
                        DrawerSectionTitle(
                            title = stringResource(R.string.local_drawer_pinned),
                            count = sessionSections.pinned.size,
                        )
                    }
                    itemsIndexed(sessionSections.pinned, key = { _, item -> "pinned:" + item.id }) { _, session ->
                        LocalSessionDrawerRow(
                            session = session,
                            displayTitle = sessionTitleOverrides[session.id] ?: session.title,
                            archived = session.isArchivedRecord(),
                            current = session.id == currentSessionId,
                            pinned = true,
                            running = running && session.id == currentSessionId,
                            selected = session.id in selectedIds,
                            selectionOpen = selectionOpen,
                            onClick = {
                                if (selectionOpen) {
                                    if (session.id in selectedIds) selectedIds.remove(session.id)
                                    else selectedIds.add(session.id)
                                } else {
                                    onSwitchSession(session.id)
                                }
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
                }

                if (!searchOpen || historyQuery.isBlank()) {
                    item(key = "section-create-action") {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = SyMetric.gapSm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "会话分区",
                                style = SyType.drawerSection.withReadingWeight(),
                                color = colors.textSecondary,
                                modifier = Modifier.weight(1f),
                            )
                            SyButton("新建分区", onClick = { createSectionDialog = true }, variant = SyButtonVariant.Ghost)
                        }
                    }
                }
                visibleSectionGroups.forEach { (section, grouped) ->
                    item(key = "section-title:" + section.id) {
                        var menuOpen by remember(section.id) { mutableStateOf(false) }
                        val sectionIndex = sectionCatalog.sections.indexOfFirst { it.id == section.id }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                section.title,
                                style = SyType.drawerSection.withReadingWeight(),
                                color = colors.textSecondary,
                                modifier = Modifier.weight(1f).padding(start = SyMetric.gapMd),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                grouped.size.toString(),
                                style = SyType.navigationSupporting.withReadingWeight(),
                                color = colors.textTertiary,
                            )
                            SyButton("管理", onClick = { menuOpen = true }, variant = SyButtonVariant.Ghost)
                            com.labteto.dshmobile.ui.shenyan.SyPopupMenu(
                                expanded = menuOpen,
                                onDismiss = { menuOpen = false },
                                items = listOfNotNull(
                                    com.labteto.dshmobile.ui.shenyan.SyMenuItem(
                                        text = "重命名分区",
                                        icon = FeatherIcons.Edit3,
                                        onClick = { menuOpen = false; renameSectionId = section.id },
                                    ),
                                    if (sectionIndex > 0) com.labteto.dshmobile.ui.shenyan.SyMenuItem(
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
                                    if (sectionIndex < sectionCatalog.sections.lastIndex) com.labteto.dshmobile.ui.shenyan.SyMenuItem(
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
                                    com.labteto.dshmobile.ui.shenyan.SyMenuItem(
                                        text = "删除分区",
                                        icon = FeatherIcons.Trash2,
                                        danger = true,
                                        onClick = { menuOpen = false; deleteSectionId = section.id },
                                    ),
                                ),
                            )
                        }
                    }
                    itemsIndexed(grouped, key = { _, item -> "section:" + section.id + ":" + item.id }) { _, session ->
                        LocalSessionDrawerRow(
                            session = session,
                            displayTitle = sessionTitleOverrides[session.id] ?: session.title,
                            archived = session.isArchivedRecord(),
                            current = session.id == currentSessionId,
                            pinned = false,
                            running = running && session.id == currentSessionId,
                            selected = session.id in selectedIds,
                            selectionOpen = selectionOpen,
                            onClick = {
                                if (selectionOpen) {
                                    if (session.id in selectedIds) selectedIds.remove(session.id)
                                    else selectedIds.add(session.id)
                                } else {
                                    onSwitchSession(session.id)
                                }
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
                }

                if (ungroupedRecent.isNotEmpty()) {
                    item(key = "drawer-recent-heading") {
                        DrawerSectionTitle(
                            title = stringResource(R.string.local_drawer_recent),
                            count = ungroupedRecent.size,
                        )
                    }
                    itemsIndexed(ungroupedRecent, key = { _, item -> "recent:" + item.id }) { _, session ->
                        LocalSessionDrawerRow(
                            session = session,
                            displayTitle = sessionTitleOverrides[session.id] ?: session.title,
                            archived = session.isArchivedRecord(),
                            current = session.id == currentSessionId,
                            pinned = false,
                            running = running && session.id == currentSessionId,
                            selected = session.id in selectedIds,
                            selectionOpen = selectionOpen,
                            onClick = {
                                if (selectionOpen) {
                                    if (session.id in selectedIds) selectedIds.remove(session.id)
                                    else selectedIds.add(session.id)
                                } else {
                                    onSwitchSession(session.id)
                                }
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
                }

                if (globalSearch && matchedPersonas.isEmpty() && matchedTasks.isEmpty() &&
                    matchedFiles.isEmpty() && !fileSearchLoading && nextFilePage == null && !fileSearchFailed &&
                    sessionSections.pinned.isEmpty() && ungroupedRecent.isEmpty() &&
                    visibleSectionGroups.all { it.second.isEmpty() } &&
                    !fileQueryTooLong && gallery.status == GalleryReadStatus.READY) {
                    item(key = "drawer-no-sessions") {
                        Text(
                            stringResource(R.string.local_drawer_search_empty_both),
                            style = SyType.navigationSupporting.withReadingWeight(),
                            color = colors.textTertiary,
                            modifier = Modifier.padding(
                                horizontal = SyMetric.gapMd,
                                vertical = SyMetric.gapLg,
                            ).semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                }


            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = SyMetric.gapLg, vertical = SyMetric.gapMd),
                verticalArrangement = Arrangement.spacedBy(SyMetric.gapSm),
            ) {
                if (selectionOpen) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = SyMetric.gapLg, vertical = SyMetric.gapMd),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
                        ) {
                            Text(
                                stringResource(R.string.local_selected_count, selectedIds.size),
                                style = SyType.navigationSupporting.withReadingWeight(),
                                color = colors.text,
                                modifier = Modifier.weight(1f),
                            )
                            SyButton(
                                text = "移动到分区",
                                onClick = { moveSelectedDialog = true },
                                enabled = selectedIds.isNotEmpty() && !deleteInFlight,
                                variant = SyButtonVariant.Outline,
                                size = SyButtonSize.Small,
                            )
                            SyButton(
                                text = stringResource(R.string.local_delete_session),
                                onClick = { deleteCandidateIds = selectedIds.toSet() },
                                enabled = selectedIds.isNotEmpty() && !deleteInFlight,
                                variant = SyButtonVariant.Danger,
                                size = SyButtonSize.Small,
                            )
                            SyIconButton(
                                icon = FeatherIcons.X,
                                contentDescription = stringResource(R.string.common_close),
                                onClick = {
                                    selectionOpen = false
                                    selectedIds.clear()
                                },
                                tint = colors.textSecondary,
                            )
                        }
                    }
                } else {
                    DrawerQuickAction(
                        icon = SyEntryIcons.Settings,
                        title = stringResource(R.string.settings_title),
                        onClick = onSettings,
                    )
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
            com.labteto.dshmobile.ui.shenyan.SyDialog(
                title = stringResource(R.string.local_draft_error),
                onDismiss = { draftError = false },
            ) {
                SyButton(
                    text = stringResource(R.string.common_retry),
                    onClick = { draftError = false; draftReload++ },
                    variant = SyButtonVariant.Primary,
                )
            }
        }
        if (sectionError != null) {
            com.labteto.dshmobile.ui.shenyan.SyDialog(
                title = "分区操作未完成",
                onDismiss = { sectionError = null },
            ) {
                Text(sectionError.orEmpty(), style = SyType.std14.withReadingWeight())
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    SyButton(
                        text = "确定",
                        onClick = { sectionError = null },
                        variant = SyButtonVariant.Primary,
                    )
                }
            }
        }
        if (createSectionDialog) {
            RenameDialog(
                initial = "",
                title = "新建分区",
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
            ConfirmDialog(
                title = "删除分区",
                body = "分区内的会话会移回最近记录，会话内容不会删除。",
                confirmLabel = "删除分区",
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
            com.labteto.dshmobile.ui.shenyan.SyDialog(
                title = "移动 ${selected.size} 个会话",
                onDismiss = { moveSelectedDialog = false },
            ) {
                LazyColumn(modifier = Modifier.height(320.dp)) {
                    item(key = "none") {
                        SyButton("移出分区（最近记录）", onClick = { commitMove(null) }, variant = SyButtonVariant.Ghost)
                    }
                    items(sectionCatalog.sections, key = LocalSessionSection::id) { section ->
                        SyButton(
                            text = section.title, onClick = { commitMove(section.id) },
                            modifier = Modifier.fillMaxWidth(), variant = SyButtonVariant.Ghost,
                        )
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    SyButton(
                        text = "取消",
                        onClick = { moveSelectedDialog = false },
                        variant = SyButtonVariant.Ghost,
                    )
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
            ConfirmDialog(
                title = stringResource(R.string.local_delete_session),
                body = if (ids.size > 1) {
                    stringResource(R.string.local_delete_sessions_confirm_multiple, ids.size)
                } else stringResource(R.string.local_delete_session_confirm_message),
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
    SyCategoryRow(
        icon = FeatherIcons.Edit3,
        title = title,
        subtitle = if (draft.hasAttachments) stringResource(R.string.local_draft_files) else null,
        onClick = onOpen,
        trailing = {
            SyIconButton(
                icon = FeatherIcons.Trash2,
                contentDescription = stringResource(R.string.local_draft_discard_label, title),
                onClick = onDiscard,
            )
        },
    )
}
