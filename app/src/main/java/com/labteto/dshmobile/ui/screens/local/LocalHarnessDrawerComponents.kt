package com.labteto.dshmobile.ui.screens.local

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.labteto.dshmobile.automation.AutomationTask
import com.labteto.dshmobile.local.session.LocalSessionSummary
import com.labteto.dshmobile.local.tools.LocalWorkspaceFile
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.components.SyEntryIcons
import com.labteto.dshmobile.ui.shenyan.LocalSyPalette
import com.labteto.dshmobile.ui.shenyan.SyContextActionMenu
import com.labteto.dshmobile.ui.shenyan.SyMenuItem
import com.labteto.dshmobile.ui.shenyan.SyPopupMenu
import com.labteto.dshmobile.ui.theme.SyShapes
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.withReadingWeight
import com.shenyan.designsystem.components.SyCheckboxControl
import com.shenyan.designsystem.components.SyIconBox
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.components.TrailIconAction
import com.shenyan.designsystem.foundation.LocalSyMotionTempo
import com.shenyan.designsystem.foundation.LocalSyReduceMotion
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.SyMetric
import com.shenyan.designsystem.foundation.SyMotion
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight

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
internal fun DrawerSectionTitle(
    title: String,
    count: Int? = null,
    onCreateSection: (() -> Unit)? = null,
) {
    val colors = LocalTrailColors.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = TrailSpace.gap8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
    ) {
        Row(
            modifier = Modifier.weight(1f)
                .semantics(mergeDescendants = true) { heading() }
                .padding(start = TrailSpace.gap12, top = TrailSpace.gap8, bottom = TrailSpace.gap8),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
        ) {
            Text(
                title,
                style = TrailType.support.withTrailReadingWeight(),
                color = colors.supporting,
                modifier = Modifier.weight(1f, fill = false),
            )
            count?.let {
                Text(it.toString(), style = TrailType.metadata.withTrailReadingWeight(), color = colors.supporting)
            }
        }
        if (onCreateSection != null) {
            TrailButton(
                stringResource(R.string.trail_history_create_section), onCreateSection,
                modifier = Modifier.widthIn(max = 144.dp),
                kind = TrailButtonKind.QUIET,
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
    val colors = LocalTrailColors.current
    val shape = RoundedCornerShape(TrailSpace.radiusControl)
    var menuOpen by remember(session.id, LocalSessionOverlayEpoch.current) { mutableStateOf(false) }
    val pressAnchor = remember(session.id, LocalSessionOverlayEpoch.current) { ContextMenuPressAnchor() }
    var menuAnchor by remember(session.id, LocalSessionOverlayEpoch.current) { mutableStateOf<IntOffset?>(null) }
    val background by animateColorAsState(
        targetValue = when {
            selected -> colors.trace
            current -> colors.input
            else -> colors.paper
        },
        animationSpec = tween(
            SyMotion.duration(
                SyMotion.interactionColorMs,
                LocalSyReduceMotion.current,
                LocalSyMotionTempo.current,
            ),
            easing = SyMotion.ease,
        ),
        label = "sessionRowBackground",
    )
    Box(Modifier.fillMaxWidth().clip(shape)) {
        Row(
            modifier = pressAnchor.observe(Modifier)
                .fillMaxWidth()
                .heightIn(min = TrailSpace.rowMin)
                .background(background)
                .currentSessionMark(current)
                .semantics {
                    if (selectionOpen) toggleableState = ToggleableState(selected)
                    else this.selected = current
                }
                .combinedClickable(
                    role = if (selectionOpen) Role.Checkbox else Role.Button,
                    onLongClickLabel = if (selectionOpen) null else stringResource(R.string.local_session_actions),
                    onClick = onClick,
                    onLongClick = if (selectionOpen) null else ({
                        menuAnchor = pressAnchor.point
                        menuOpen = true
                    }),
                )
                .padding(start = TrailSpace.gap12, end = TrailSpace.gap4, top = TrailSpace.gap8, bottom = TrailSpace.gap8),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
        ) {
            when {
                selectionOpen -> SyCheckboxControl(checked = selected, onCheckedChange = null)
                archived -> Icon(FeatherIcons.Archive, null, Modifier.size(TrailSpace.icon), tint = colors.supporting)
                pinned -> Icon(
                    FeatherIcons.Pin,
                    stringResource(R.string.local_drawer_pinned),
                    Modifier.size(TrailSpace.icon),
                    tint = colors.accentStrong,
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(TrailSpace.gap4),
            ) {
                Text(
                    text = displayTitle,
                    style = (if (current || selected) TrailType.rowTitle else TrailType.body).withTrailReadingWeight(),
                    color = colors.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                DrawerSessionDetail(current, running, archived)
            }
            if (!selectionOpen) {
                TrailIconAction(
                    icon = FeatherIcons.MoreVertical,
                    label = stringResource(R.string.trail_history_more_for, displayTitle),
                    onClick = { menuAnchor = null; menuOpen = true },
                    modifier = Modifier.testTag("trail-history-more:" + session.id),
                )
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
