package com.labteto.dshmobile.ui.screens.local

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.labteto.dshmobile.R
import com.shenyan.designsystem.components.SyActionEntry
import com.shenyan.designsystem.components.SyActionSheet
import com.shenyan.designsystem.components.TrailIconAction
import com.labteto.dshmobile.ui.components.SyEntryIcons
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.components.ConversationMenuIcons

/** Real conversation actions use the same bottom-sheet geometry as other action surfaces. */
@Composable
internal fun ConversationActionsMenu(
    pinned: Boolean,
    onTogglePin: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onOpenDocuments: (() -> Unit)? = null,
    onOpenSample: (() -> Unit)? = null,
    onSearchMessages: (() -> Unit)? = null,
    sessionId: String = "",
    sessionBinding: com.labteto.dshmobile.uicontract.UiSessionIdentity? = null,
    onOpenWorkspaceFiles: (() -> Unit)? = null,
    onOpenTeam: (() -> Unit)? = null,
) {
    val source = rememberConversationActionOwner(sessionId, sessionBinding)
    var expanded by remember(source) { mutableStateOf(false) }
    var deleting by remember(source) { mutableStateOf(false) }
    TrailIconAction(
        icon = FeatherIcons.MoreVertical,
        label = stringResource(R.string.local_session_actions),
        onClick = { source.ifCurrent { expanded = true } },
    )
    if (expanded) {
        val browse = stringResource(R.string.journey_browse_group)
        val manage = stringResource(R.string.journey_session_group)
        val entries = buildList {
            if (onSearchMessages != null) add(SyActionEntry("search",
                stringResource(R.string.sy_v6_search_messages), icon = FeatherIcons.Search, section = browse))
            // WorkSurfaceHeader owns the single entry to records, even if files are unavailable.
            if (onOpenWorkspaceFiles != null) add(SyActionEntry("files",
                stringResource(R.string.local_files_conversation_title), icon = FeatherIcons.Folder, section = browse))
            if (onOpenDocuments != null) add(SyActionEntry("documents",
                stringResource(R.string.local_session_documents), icon = ConversationMenuIcons.InteractiveDocument,
                section = browse))
            if (onOpenTeam != null) add(SyActionEntry("team",
                stringResource(R.string.local_team_reopen), icon = SyEntryIcons.GroupChat, section = browse))
            val sessionGroup = manage.takeIf { isNotEmpty() }
            if (onOpenSample != null) add(SyActionEntry("sample",
                stringResource(R.string.local_session_sample_title), icon = FeatherIcons.Sparkles,
                subtitle = stringResource(R.string.journey_sample_usage), section = sessionGroup))
            add(SyActionEntry("rename", stringResource(R.string.common_rename),
                icon = ConversationMenuIcons.Rename, section = sessionGroup))
            add(SyActionEntry("pin", stringResource(
                if (pinned) R.string.local_unpin_session else R.string.advanced_pin),
                icon = ConversationMenuIcons.Pin, section = sessionGroup))
            add(SyActionEntry("delete", stringResource(R.string.local_delete_session),
                icon = ConversationMenuIcons.Delete, destructive = true, section = sessionGroup))
        }
        SyActionSheet(
            title = stringResource(R.string.local_session_actions),
            entries = entries,
            onDismiss = { expanded = false },
            confirmDestructive = false,
            onChoose = { id -> source.ifCurrent { when (id) {
                "search" -> onSearchMessages?.invoke()
                "files" -> onOpenWorkspaceFiles?.invoke()
                "documents" -> onOpenDocuments?.invoke()
                "team" -> onOpenTeam?.invoke()
                "sample" -> onOpenSample?.invoke()
                "rename" -> onRename()
                "pin" -> onTogglePin()
                "delete" -> deleting = true
            } } },
        )
    }
    if (deleting) {
        ConfirmDialog(
            title = stringResource(R.string.local_delete_session),
            body = stringResource(R.string.local_delete_session_confirm_message),
            confirmLabel = stringResource(R.string.local_delete_session),
            onDismiss = { deleting = false },
            onConfirm = {
                source.ifCurrent {
                    if (deleting) {
                        deleting = false
                        onDelete()
                    }
                }
            },
        )
    }
}
