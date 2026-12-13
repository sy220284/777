package com.labteto.dshmobile.ui.screens.local

import com.shenyan.designsystem.foundation.SyMetric

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.labteto.dshmobile.automation.AutomationTask
import com.labteto.dshmobile.local.tools.LocalWorkspaceFile
import com.labteto.dshmobile.local.chat.PersonaGalleryEntry
import com.labteto.dshmobile.local.session.LocalSessionSummary
import com.shenyan.designsystem.components.SyIconBox
import com.labteto.dshmobile.ui.shenyan.LocalSyPalette
import com.shenyan.designsystem.components.SyCheckboxControl
import com.labteto.dshmobile.ui.shenyan.SyContextActionMenu
import com.labteto.dshmobile.ui.shenyan.SyMenuItem
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.components.SyEntryIcons
import com.labteto.dshmobile.ui.theme.SyShapes
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.withReadingWeight

/** The drawer uses only public persona-card fields; private dialogue/diaries are never searched here. */
internal fun localDrawerMatchingPersonas(
    gallery: List<PersonaGalleryEntry>,
    query: String,
): List<PersonaGalleryEntry> {
    val needle = query.trim()
    if (needle.isEmpty()) return emptyList()
    return gallery.filter { entry ->
        entry.persona.name.contains(needle, ignoreCase = true) ||
            entry.persona.coreIdentity.contains(needle, ignoreCase = true)
    }
}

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
    onOpenPersonaGallery: () -> Unit,
    onOpenDiary: () -> Unit,
    onTasks: () -> Unit,
    onWorkspaceFiles: () -> Unit,
    onTools: () -> Unit,
) {
    val files = stringResource(R.string.chatlist_workspace_files)
    val tasks = stringResource(R.string.tasks_title)
    val tools = stringResource(R.string.tools_title)
    val gallery = stringResource(R.string.persona_gallery_title)
    val diary = stringResource(R.string.chat_diary_title)
    val style = SyType.drawerItem.withReadingWeight()
    val measure = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // The two secondary pairs share a baseline only if every label fits without compression.
        val widest = listOf(tasks, tools, gallery, diary).maxOf {
            measure.measure(it, style = style, softWrap = false, maxLines = 1).size.width
        }
        val pairFits = with(density) {
            constraints.maxWidth >= 2 * (widest + 32.dp.roundToPx() + SyMetric.gapMd.roundToPx() * 3)
        }
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(SyMetric.gapXs),
        ) {
            DrawerQuickAction(SyEntryIcons.WorkspaceFiles, files, onWorkspaceFiles)
            DrawerActionPair(pairFits, SyEntryIcons.Tasks, tasks, onTasks, SyEntryIcons.Tools, tools, onTools)
            DrawerActionPair(pairFits, SyEntryIcons.Gallery, gallery, onOpenPersonaGallery,
                SyEntryIcons.Diary, diary, onOpenDiary)
        }
    }
}

@Composable
private fun DrawerActionPair(
    sideBySide: Boolean,
    firstIcon: ImageVector,
    firstTitle: String,
    onFirst: () -> Unit,
    secondIcon: ImageVector,
    secondTitle: String,
    onSecond: () -> Unit,
) {
    if (sideBySide) {
        Row(Modifier.fillMaxWidth()) {
            DrawerQuickAction(firstIcon, firstTitle, onFirst, Modifier.weight(1f))
            DrawerQuickAction(secondIcon, secondTitle, onSecond, Modifier.weight(1f))
        }
    } else {
        DrawerQuickAction(firstIcon, firstTitle, onFirst)
        DrawerQuickAction(secondIcon, secondTitle, onSecond)
    }
}

@Composable
internal fun DrawerQuickAction(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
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
    var menuOpen by remember(session.id) { mutableStateOf(false) }
    val pressAnchor = remember(session.id) { ContextMenuPressAnchor() }
    var menuAnchor by remember(session.id) { mutableStateOf<IntOffset?>(null) }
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
