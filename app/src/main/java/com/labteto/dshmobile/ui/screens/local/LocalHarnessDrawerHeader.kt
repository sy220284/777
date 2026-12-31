package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.components.SyEntryIcons
import com.labteto.dshmobile.ui.shenyan.SyMenuItem
import com.labteto.dshmobile.ui.shenyan.SyPopupMenu
import com.labteto.dshmobile.ui.sidebar.SidebarAvatarPicker
import com.shenyan.designsystem.components.SyTextField
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.components.TrailIconAction
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight

/** The history panel owns conversation actions; navigation belongs to the main anchors. */
@Composable
internal fun TrailHistoryHeader(
    drawerOpen: Boolean,
    onFilter: () -> Unit,
    onNew: () -> Unit,
    onClose: (() -> Unit)?,
) {
    val colors = LocalTrailColors.current
    val filter = stringResource(R.string.trail_history_filter)
    BoxWithConstraints(Modifier.fillMaxWidth().background(colors.paper)) {
        val titleWidth = with(LocalDensity.current) { TrailType.topBar.fontSize.toDp() * 2.2f }
        val controlsWidth = TrailSpace.hit * (if (onClose == null) 3 else 4) + TrailSpace.gap8
        val wrapSearch = maxWidth < controlsWidth + titleWidth
        val wrapNew = maxWidth < controlsWidth + titleWidth - TrailSpace.hit
        val newButton: @Composable () -> Unit = {
            TrailIconAction(
                SyEntryIcons.NewSession, stringResource(R.string.chatlist_new_session), onNew,
                modifier = Modifier.testTag("trail-history-new"),
            )
        }
        Column {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SidebarAvatarPicker(drawerOpen = drawerOpen)
                Text(
                    stringResource(R.string.trail_history_title),
                    modifier = Modifier.weight(1f).padding(start = TrailSpace.gap8).semantics { heading() },
                    style = TrailType.topBar.withTrailReadingWeight(),
                    color = colors.text,
                )
                if (!wrapSearch) {
                    TrailIconAction(
                        SyEntryIcons.Search, filter, onFilter,
                        modifier = Modifier.testTag("trail-history-search"),
                    )
                }
                if (!wrapNew) newButton()
                if (onClose != null) {
                    TrailIconAction(
                        FeatherIcons.X, stringResource(R.string.trail_history_close), onClose,
                        modifier = Modifier.testTag("trail-history-close"),
                    )
                }
            }
            if (wrapSearch) {
                Row(
                    Modifier.fillMaxWidth().padding(top = TrailSpace.gap8),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
                ) {
                    TrailButton(
                        filter, onFilter,
                        modifier = Modifier.weight(1f).testTag("trail-history-search"),
                        kind = TrailButtonKind.SECONDARY,
                    )
                    if (wrapNew) newButton()
                }
            }
        }
    }
}

@Composable
internal fun TrailHistorySearch(
    global: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onBack: () -> Unit,
    requestFocus: Boolean,
    onFocused: (Boolean) -> Unit,
) {
    val colors = LocalTrailColors.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(requestFocus, global) {
        if (requestFocus && focusRequester.requestFocus()) keyboard?.show()
    }
    val hint = stringResource(if (global) R.string.local_drawer_search_hint else R.string.trail_history_filter_hint)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TrailIconAction(FeatherIcons.ArrowLeft, stringResource(R.string.common_back), onBack)
        SyTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.weight(1f)
                .focusRequester(focusRequester)
                .onFocusChanged { onFocused(it.hasFocus) }
                .testTag(if (global) "trail-global-search-field" else "trail-history-filter-field")
                .semantics { contentDescription = hint },
            placeholder = { Text(hint, style = TrailType.support.withTrailReadingWeight(), color = colors.supporting) },
            trailingIcon = if (query.isEmpty()) null else ({
                TrailIconAction(FeatherIcons.X, stringResource(R.string.trail_history_clear), { onQueryChange("") })
            }),
            textStyle = TrailType.body.withTrailReadingWeight(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
            shape = RoundedCornerShape(TrailSpace.radiusControl),
            colors = OutlinedTextFieldDefaults.colors(
                cursorColor = colors.accent,
                focusedContainerColor = colors.surface,
                unfocusedContainerColor = colors.surface,
                focusedBorderColor = colors.focus,
                unfocusedBorderColor = colors.outline,
            ),
            flat = true,
        )
    }
}

@Composable
internal fun TrailHistorySelection(
    count: Int,
    busy: Boolean,
    onBack: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalTrailColors.current
    var open by remember(count, busy, LocalSessionOverlayEpoch.current) { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrailIconAction(FeatherIcons.X, stringResource(R.string.common_close), onBack)
        Text(
            stringResource(R.string.local_selected_count, count),
            modifier = Modifier.weight(1f).semantics { heading() },
            style = TrailType.topBar.withTrailReadingWeight(),
            color = colors.text,
        )
        Box {
            TrailIconAction(
                FeatherIcons.MoreVertical, stringResource(R.string.trail_history_selection_actions),
                onClick = { open = true }, enabled = count > 0 && !busy,
                modifier = Modifier.testTag("trail-history-selection-actions"),
            )
            SyPopupMenu(
                expanded = open,
                onDismiss = { open = false },
                items = listOf(
                    SyMenuItem(stringResource(R.string.trail_history_move), FeatherIcons.Folder, onClick = onMove),
                    SyMenuItem(
                        stringResource(R.string.local_delete_session), FeatherIcons.Trash2,
                        danger = true, onClick = onDelete,
                    ),
                ),
                seamlessBackground = false,
                containerColor = colors.paper,
            )
        }
    }
}
