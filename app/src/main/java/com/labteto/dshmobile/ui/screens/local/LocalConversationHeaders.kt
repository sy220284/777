package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.components.SyEntryIcons
import com.shenyan.designsystem.components.TrailIconAction
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight

/** History is global; the session title is the only entry to its own work record. */
@Composable
internal fun WorkSurfaceHeader(
    sessionTitle: String,
    statusText: String,
    onNewSession: () -> Unit,
    sessionPinned: Boolean,
    onTogglePin: () -> Unit,
    onRenameSession: () -> Unit,
    onDeleteSession: () -> Unit,
    onOpenWorkEvidence: (() -> Unit)? = null,
    onOpenDocuments: (() -> Unit)? = null,
    onOpenSample: (() -> Unit)? = null,
    onSearchMessages: (() -> Unit)? = null,
    sessionId: String = "",
    sessionBinding: com.labteto.dshmobile.uicontract.UiSessionIdentity? = null,
    onOpenWorkspaceFiles: (() -> Unit)? = null,
    onOpenHistory: (() -> Unit)? = null,
    onOpenManage: (() -> Unit)? = null,
    onOpenTeam: (() -> Unit)? = null,
) {
    val palette = LocalTrailColors.current
    val title = sessionTitle.ifBlank { "新会话" }
    val titleStyle = TrailType.topBar.withTrailReadingWeight()
    val metadataStyle = TrailType.metadata.withTrailReadingWeight()
    val measure = rememberTextMeasurer()
    val density = LocalDensity.current
    val records = stringResource(R.string.journey_records_short)
    val inset = (TrailSpace.pageInset(LocalConfiguration.current.screenWidthDp) - 8.dp).coerceAtLeast(0.dp)
    val recordClickLabel = stringResource(R.string.work_open_execution_record)
    val arrow = 16.dp
    Row(
        Modifier.fillMaxWidth().background(palette.paper).heightIn(min = 56.dp)
            .padding(horizontal = inset),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onOpenHistory != null) TrailIconAction(
            FeatherIcons.Menu, stringResource(R.string.app_open_navigation), onOpenHistory,
        )
        BoxWithConstraints(
            Modifier.weight(1f).heightIn(min = TrailSpace.hit)
                .clip(RoundedCornerShape(TrailSpace.radiusControl)).testTag("work-status-summary")
                .then(if (onOpenWorkEvidence != null) Modifier.clickable(
                    role = Role.Button, onClickLabel = recordClickLabel, onClick = onOpenWorkEvidence,
                ) else Modifier)
                .padding(horizontal = 4.dp, vertical = 4.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            val titleWidth = measure.measure(title, style = titleStyle,
                softWrap = false, maxLines = 1).size.width
            val hintWidth = measure.measure(records, style = metadataStyle,
                softWrap = false, maxLines = 1).size.width + with(density) { 4.dp.roundToPx() }
            val chevronWidth = with(density) { (arrow + 4.dp).roundToPx() }
            val showRecords = onOpenWorkEvidence != null &&
                constraints.maxWidth - titleWidth - chevronWidth >= hintWidth
            val fit = conversationHeaderFit(
                available = constraints.maxWidth, mainActions = 0, identityMark = 0,
                disclosure = if (onOpenWorkEvidence == null) 0 else chevronWidth + if (showRecords) hintWidth else 0,
                minTitle = titleWidth, fullTitle = titleWidth,
            )
            Column(Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        title, style = titleStyle, color = palette.text,
                        maxLines = fit.titleLines, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).semantics { heading() },
                    )
                    if (onOpenWorkEvidence != null) {
                        if (showRecords) Text(records, style = metadataStyle, color = palette.supporting,
                            maxLines = 1, softWrap = false)
                        Icon(FeatherIcons.ChevronDown, null, tint = palette.accentStrong,
                            modifier = Modifier.size(arrow))
                    }
                }
                if (statusText.isNotBlank()) {
                    Text(
                        statusText, style = metadataStyle,
                        color = if (statusText.startsWith("执行异常") ||
                            statusText.startsWith("执行状态读取异常") ||
                            statusText.startsWith("任务步骤失败")) palette.danger else palette.supporting,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        TrailIconAction(
            SyEntryIcons.NewSession, stringResource(R.string.chatlist_new_session), onNewSession,
        )
        ConversationActionsMenu(
            sessionId = sessionId,
            sessionBinding = sessionBinding,
            onOpenWorkspaceFiles = onOpenWorkspaceFiles,
            pinned = sessionPinned,
            onTogglePin = onTogglePin,
            onRename = onRenameSession,
            onDelete = onDeleteSession,
            onOpenDocuments = onOpenDocuments,
            onOpenSample = onOpenSample,
            onSearchMessages = onSearchMessages,
            onOpenTeam = onOpenTeam,
        )
        if (onOpenManage != null) TrailIconAction(FeatherIcons.SettingsOutline, "打开管理", onOpenManage)
    }
}
