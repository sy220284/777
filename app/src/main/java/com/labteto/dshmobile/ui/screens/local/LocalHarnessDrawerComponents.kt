package com.labteto.dshmobile.ui.screens.local

import com.shenyan.designsystem.foundation.SyMetric
import com.shenyan.designsystem.foundation.LocalSyMotionTempo
import com.shenyan.designsystem.foundation.LocalSyReduceMotion
import com.shenyan.designsystem.foundation.SyMotion

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.labteto.dshmobile.automation.AutomationTask
import com.labteto.dshmobile.local.tools.LocalWorkspaceFile
import com.labteto.dshmobile.local.session.LocalSessionSummary
import com.shenyan.designsystem.components.SyIconBox
import com.labteto.dshmobile.ui.shenyan.LocalSyPalette
import com.shenyan.designsystem.components.SyCheckboxControl
import com.labteto.dshmobile.ui.shenyan.SyContextActionMenu
import com.labteto.dshmobile.ui.shenyan.SyMenuItem
import com.labteto.dshmobile.ui.shenyan.SyPopupMenu
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.components.SyEntryIcons
import com.labteto.dshmobile.ui.theme.SyShapes
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.withReadingWeight

/** Search the actual scheduler records and only user-visible workspace paths. */
internal fun localDrawerMatchingTasks(tasks: List<AutomationTask>, query: String): List<AutomationTask> {
    val needle = query.trim()
    if (needle.isEmpty()) return emptyList()
    return tasks.filter {
        it.prompt.contains(needle, ignoreCase = true) ||
            it.actorName?.contains(needle, ignoreCase = true) == true ||
            it.id.contains(needle, ignoreCase = true)
    }
}

internal fun localDrawerMatchingFiles(files: List<LocalWorkspaceFile>, query: String): List<LocalWorkspaceFile> {
    val needle = query.trim()
    if (needle.isEmpty()) return emptyList()
    return files.filter { file ->
        isShareableWorkspacePath(file.path) && file.path.contains(needle, ignoreCase = true)
    }.distinctBy(LocalWorkspaceFile::path).sortedBy(LocalWorkspaceFile::path)
}

internal data class LocalDrawerSessionSections(
    val pinned: List<LocalSessionSummary>,
    val recent: List<LocalSessionSummary>,
)

internal fun localDrawerSessionSections(
    sessions: List<LocalSessionSummary>,
    pinnedSessionIds: Set<String>,
    query: String,
    sessionTitleOverrides: Map<String, String>,
    preSortedByUpdatedAt: Boolean = false,
): LocalDrawerSessionSections {
    val normalizedQuery = query.trim()
    val filtered = sessions.asSequence()
        .filter { !it.blank }
        .filter { session ->
            normalizedQuery.isEmpty() ||
                (sessionTitleOverrides[session.id] ?: session.title)
                    .contains(normalizedQuery, ignoreCase = true)
        }
    // Sorting does not depend on typed search text. Callers with a cached ordering
    // avoid sorting all sessions again on every keystroke.
    val visible = if (preSortedByUpdatedAt) filtered.toList()
        else filtered.sortedByDescending(LocalSessionSummary::updatedAt).toList()
    return LocalDrawerSessionSections(
        pinned = visible.filter { it.id in pinnedSessionIds },
        recent = visible.filterNot { it.id in pinnedSessionIds },
    )
}

@Composable
internal fun DrawerQuickActions(
    onHome: () -> Unit,
    onTasks: () -> Unit,
    onWorkspaceFiles: () -> Unit,
    onTools: () -> Unit,
    onSettings: () -> Unit,
    currentPage: LocalFeaturePage = LocalFeaturePage.HOME,
    drawerOpen: Boolean = true,
    docked: Boolean = false,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(SyMetric.gapXs),
    ) {
        DrawerQuickAction(
            FeatherIcons.MessageCircle, stringResource(R.string.drawer_workbench_home), onHome,
            active = currentPage == LocalFeaturePage.HOME,
        )
        DrawerQuickAction(
            SyEntryIcons.WorkspaceFiles, stringResource(R.string.chatlist_workspace_files), onWorkspaceFiles,
            active = currentPage == LocalFeaturePage.WORKSPACE,
        )
        DrawerQuickAction(
            SyEntryIcons.Tasks, stringResource(R.string.tasks_title), onTasks,
            active = currentPage == LocalFeaturePage.TASKS,
        )
        DrawerManagement(currentPage, onTools, onSettings, inlineMenu = !docked, drawerOpen = drawerOpen)
    }
}

@Composable
internal fun DrawerManagement(
    currentPage: LocalFeaturePage,
    onTools: () -> Unit,
    onSettings: () -> Unit,
    compact: Boolean = false,
    inlineMenu: Boolean = false,
    drawerOpen: Boolean = true,
) {
    val label = stringResource(R.string.drawer_management)
    var expanded by remember(currentPage, LocalSessionOverlayEpoch.current, drawerOpen, inlineMenu) {
        mutableStateOf(false)
    }
    val active = currentPage == LocalFeaturePage.TOOLS || currentPage == LocalFeaturePage.SETTINGS
    val tools = stringResource(R.string.tools_title)
    val settings = stringResource(R.string.settings_title)
    if (inlineMenu) {
        // A floating menu obscures the section header directly below Management on phones.
        // Keep the two routes in this scroll item; the permanent rail retains its own popup.
        val anchor = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        val state = stringResource(if (expanded) R.string.common_state_expanded else R.string.common_state_collapsed)
        val duration = SyMotion.duration(SyMotion.toolExpandMs, LocalSyReduceMotion.current, LocalSyMotionTempo.current)
        val motion = if (duration == 0) Modifier else Modifier.animateContentSize(tween(duration, easing = SyMotion.ease))
        BackHandler(enabled = drawerOpen && expanded) {
            expanded = false
            anchor.requestFocus()
        }
        Column(Modifier.fillMaxWidth().then(motion)) {
            DrawerQuickAction(
                SyEntryIcons.Settings, label, {
                    if (!expanded) keyboard?.hide()
                    expanded = !expanded
                },
                modifier = Modifier.focusRequester(anchor).semantics { stateDescription = state },
                active = active && !expanded, expandable = true, expanded = expanded,
            )
            if (expanded) {
                Column(Modifier.fillMaxWidth().padding(start = SyMetric.gapLg)) {
                    DrawerQuickAction(SyEntryIcons.Tools, tools, { expanded = false; onTools() },
                        modifier = Modifier.testTag("menu-item:$tools"), active = currentPage == LocalFeaturePage.TOOLS)
                    DrawerQuickAction(SyEntryIcons.Settings, settings, { expanded = false; onSettings() },
                        modifier = Modifier.testTag("menu-item:$settings"), active = currentPage == LocalFeaturePage.SETTINGS)
                }
            }
        }
        return
    }
    Box {
        if (compact) {
            DrawerAdaptiveIconButton(SyEntryIcons.Settings, label, { expanded = true }, LocalSyPalette.current.text)
        } else {
            DrawerQuickAction(
                SyEntryIcons.Settings, label, { expanded = true },
                active = active,
                expandable = true,
            )
        }
        SyPopupMenu(
            expanded = expanded,
            onDismiss = { expanded = false },
            items = listOf(
                SyMenuItem(tools, SyEntryIcons.Tools, onClick = onTools),
                SyMenuItem(settings, SyEntryIcons.Settings, onClick = onSettings),
            ),
        )
    }
}

@Composable
internal fun DrawerQuickAction(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    expandable: Boolean = false,
    expanded: Boolean = false,
) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    val sy = LocalSyPalette.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val feedbackColor by animateColorAsState(
        targetValue = when {
            pressed -> sy.peach.copy(alpha = 0.17f)
            hovered -> sy.l3
            active -> sy.peach.copy(alpha = .10f)
            else -> Color.Transparent
        },
        animationSpec = tween(
                            com.shenyan.designsystem.foundation.SyMotion.duration(
                                com.shenyan.designsystem.foundation.SyMotion.interactionColorMs,
                                com.shenyan.designsystem.foundation.LocalSyReduceMotion.current,
                                com.shenyan.designsystem.foundation.LocalSyMotionTempo.current,
                            ), easing = com.shenyan.designsystem.foundation.SyMotion.ease,
                        ),
        label = "drawerQuickActionFeedback",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = SyMetric.touch)
            .clip(SyShapes.row)
            .background(feedbackColor)
            .semantics { selected = active }
            .hoverable(interaction)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = SyMetric.gapMd),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
    ) {
        SyIconBox(icon = icon, adaptivePlate = true)
        Text(
            title,
            style = SyType.drawerItem.withReadingWeight(),
            color = colors.text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (expandable) {
            val angle by animateFloatAsState(if (expanded) 90f else 0f,
                tween(SyMotion.duration(SyMotion.chevronMs, LocalSyReduceMotion.current, LocalSyMotionTempo.current),
                    easing = SyMotion.ease), label = "drawerManagementChevron")
            Icon(FeatherIcons.ChevronRight, contentDescription = null, tint = colors.textSecondary,
                modifier = Modifier.rotate(angle))
        }
    }
}

@Composable
internal fun DrawerSectionTitle(
    title: String,
    count: Int? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { heading() }
            .padding(start = SyMetric.gapMd, end = SyMetric.gapMd, top = SyMetric.gapLg, bottom = SyMetric.gapXs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = SyType.drawerSection.withReadingWeight(),
            color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
            modifier = Modifier.weight(1f),
        )
        count?.let {
            Text(
                it.toString(),
                style = SyType.navigationSupporting.withReadingWeight(),
                color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
            )
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun LocalSessionDrawerRow(
    session: LocalSessionSummary,
    displayTitle: String,
    current: Boolean,
    pinned: Boolean,
    running: Boolean,
    selected: Boolean,
    selectionOpen: Boolean,
    onClick: () -> Unit,
    onSelectMultiple: () -> Unit,
    onRename: () -> Unit,
    onTogglePinned: () -> Unit,
    onDelete: () -> Unit,
    archived: Boolean = false,
) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    var menuOpen by remember(session.id, LocalSessionOverlayEpoch.current) { mutableStateOf(false) }
    val pressAnchor = remember(session.id, LocalSessionOverlayEpoch.current) { ContextMenuPressAnchor() }
    var menuAnchor by remember(session.id, LocalSessionOverlayEpoch.current) { mutableStateOf<IntOffset?>(null) }
    Box(Modifier.fillMaxWidth().clip(SyShapes.row)) {
        Row(
            modifier = pressAnchor.observe(Modifier)
                .semantics { if (!selectionOpen) this.selected = current }
                .combinedClickable(
                    role = Role.Button,
                    onLongClickLabel = stringResource(R.string.local_session_actions),
                    onClick = onClick,
                    onLongClick = { menuAnchor = pressAnchor.point; menuOpen = true },
                )
                .fillMaxWidth()
                .heightIn(min = SyMetric.touch)
                .clip(SyShapes.row)
                .background(
                    animateColorAsState(
                        targetValue = when {
                            selected -> colors.selected
                            current -> colors.selected.copy(alpha = .72f)
                            else -> Color.Transparent
                        },
                        animationSpec = tween(
                            com.shenyan.designsystem.foundation.SyMotion.duration(
                                com.shenyan.designsystem.foundation.SyMotion.interactionColorMs,
                                com.shenyan.designsystem.foundation.LocalSyReduceMotion.current,
                                com.shenyan.designsystem.foundation.LocalSyMotionTempo.current,
                            ), easing = com.shenyan.designsystem.foundation.SyMotion.ease,
                        ),
                        label = "sessionRowBackground",
                    ).value,
                )
                .currentSessionMark(current)
                .padding(horizontal = SyMetric.gapMd, vertical = SyMetric.gapSm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selectionOpen) {
                SyCheckboxControl(checked = selected, onCheckedChange = { onClick() })
            } else {
                Icon(
                    if (archived) FeatherIcons.Archive else FeatherIcons.MessageCircle,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(SyMetric.gapMd))
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(SyMetric.gapSm),
                ) {
                    Text(
                        displayTitle,
                        style = (if (current) SyType.std14Strong else SyType.drawerSession).withReadingWeight(),
                        color = colors.text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (pinned) {
                        Icon(
                            FeatherIcons.Pin,
                            contentDescription = stringResource(R.string.local_drawer_pinned),
                            tint = colors.textSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                DrawerSessionDetail(current, running, archived)
            }
        }
        SyContextActionMenu(
            expanded = menuOpen,
            touchAnchor = menuAnchor,
            stayWithinAnchor = true,
            onDismiss = { menuOpen = false },
            items = listOf(
                SyMenuItem(
                    text = stringResource(R.string.common_rename),
                    icon = FeatherIcons.Edit3,
                    onClick = onRename,
                ),
                SyMenuItem(
                    text = stringResource(R.string.local_drawer_multi_select),
                    icon = FeatherIcons.List,
                    onClick = onSelectMultiple,
                ),
                SyMenuItem(
                    text = stringResource(if (pinned) R.string.local_unpin_session else R.string.advanced_pin),
                    icon = FeatherIcons.Pin,
                    onClick = onTogglePinned,
                ),
                SyMenuItem(
                    text = stringResource(R.string.local_delete_session),
                    icon = FeatherIcons.Trash2,
                    danger = true,
                    onClick = onDelete,
                ),
            ),
        )
    }
}
