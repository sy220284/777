package com.labteto.dshmobile.ui.screens.local

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.labteto.dshmobile.ui.theme.SyHostMetrics
import com.labteto.dshmobile.ui.theme.SyShapes
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.withReadingWeight
import com.shenyan.designsystem.components.SyIconButton
import com.shenyan.designsystem.foundation.LocalSyColors
import com.shenyan.designsystem.foundation.LocalSyMotionTempo
import com.shenyan.designsystem.foundation.LocalSyReduceMotion
import com.shenyan.designsystem.foundation.SyMetric
import com.shenyan.designsystem.foundation.SyMotion

/** Single active conversation header. Read-only records open in their own reader. */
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
) {
    val colors = LocalSyColors.current
    val title = sessionTitle.ifBlank { "新会话" }
    val titleStyle = SyType.headline17.withReadingWeight()
    val measure = rememberTextMeasurer()
    val density = LocalDensity.current
    val mark = 20.dp
    val arrow = 16.dp
    val records = stringResource(R.string.journey_records_short)
    val recordsStyle = SyType.small13.withReadingWeight()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // The surrounding host already reserved its drawer button, team controls and insets.
        val actions = with(density) { SyMetric.touch.roundToPx() * 2 }
        val chevron = with(density) { arrow.roundToPx() + SyMetric.gapXs.roundToPx() }
        val headingWidth = measure.measure(title, style = titleStyle, softWrap = false, maxLines = 1).size.width
        val hintWidth = measure.measure(records, style = recordsStyle, softWrap = false, maxLines = 1).size.width +
            with(density) { SyMetric.gapXs.roundToPx() }
        val minTitle = with(density) { kotlin.math.ceil(titleStyle.fontSize.toPx() * 6).toInt() }
        val showHint = onOpenWorkEvidence != null &&
            constraints.maxWidth - actions - chevron - hintWidth >= minOf(minTitle, headingWidth)
        val fit = with(density) {
            conversationHeaderFit(
                available = constraints.maxWidth,
                mainActions = actions,
                identityMark = mark.roundToPx() + SyMetric.gapMd.roundToPx(),
                disclosure = if (onOpenWorkEvidence == null) 0 else chevron + if (showHint) hintWidth else 0,
                minTitle = minTitle,
                fullTitle = headingWidth,
            )
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = SyHostMetrics.topBarHeight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f).heightIn(min = SyMetric.touch)
                    .clip(SyShapes.row).testTag("work-status-summary")
                    .then(if (onOpenWorkEvidence != null) Modifier.clickable(
                        role = Role.Button,
                        onClickLabel = stringResource(R.string.work_open_execution_record),
                        onClick = onOpenWorkEvidence,
                    ) else Modifier),
                horizontalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (fit.showIdentityMark) {
                    Icon(
                        FeatherIcons.MessageCircle,
                        contentDescription = null,
                        modifier = Modifier.size(mark),
                        tint = colors.textSecondary,
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(SyMetric.gapXs)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(SyMetric.gapXs),
                    ) {
                        Text(
                            title, style = titleStyle, color = colors.text,
                            maxLines = fit.titleLines, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false).semantics { heading() },
                        )
                        if (onOpenWorkEvidence != null) {
                            if (showHint) Text(records, style = recordsStyle, color = colors.textSecondary,
                                maxLines = 1, softWrap = false)
                            Icon(
                                FeatherIcons.ChevronRight, contentDescription = null,
                                tint = colors.textSecondary, modifier = Modifier.size(arrow),
                            )
                        }
                    }
                    if (statusText.isNotBlank()) {
                        Crossfade(
                            targetState = statusText,
                            animationSpec = tween(
                                SyMotion.duration(SyMotion.composerFadeMs, LocalSyReduceMotion.current,
                                    LocalSyMotionTempo.current), easing = SyMotion.ease,
                            ),
                            label = "conversationStatus",
                        ) { status ->
                            Text(
                                status, style = SyType.small13.withReadingWeight(),
                                color = if (status.startsWith("执行异常") ||
                                    status.startsWith("执行状态读取异常") ||
                                    status.startsWith("任务步骤失败")) colors.dangerInk else colors.textSecondary,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            SyIconButton(
                icon = SyEntryIcons.NewSession,
                contentDescription = stringResource(R.string.chatlist_new_session),
                onClick = onNewSession, tint = colors.text, bare = true,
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
            )
        }
    }
}
