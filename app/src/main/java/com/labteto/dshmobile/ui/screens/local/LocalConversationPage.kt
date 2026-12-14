package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.presentation.LocalConversationSurfaceState
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonSize
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.shenyan.SyDialog
import com.labteto.dshmobile.ui.theme.SyShapes
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.wallpaperReadingBand
import com.labteto.dshmobile.ui.theme.withReadingWeight
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import com.shenyan.designsystem.components.SyFlatSurface
import com.shenyan.designsystem.foundation.LocalSyColors
import com.shenyan.designsystem.foundation.SyColors
import com.shenyan.designsystem.foundation.SyMetric
import com.shenyan.designsystem.foundation.syReadableInk

@Composable
internal fun rememberConversationActionOwner(
    sessionId: String,
    binding: UiSessionIdentity? = null,
    enabled: Boolean = true,
    queued: Int = 0,
): ConversationActionOwner {
    val epoch = LocalSessionOverlayEpoch.current
    val owner = remember(sessionId, binding, enabled, queued, epoch) { ConversationActionOwner() }
    DisposableEffect(owner) { onDispose { owner.retire() } }
    return owner
}

/** Use actual post-IME space; measure stop and revoke before the scrollable part of the page. */
@Composable
internal fun ConversationPage(
    modifier: Modifier,
    state: LocalConversationSurfaceState,
    onRevoke: () -> Unit,
    onOpenQueue: (() -> Unit)?,
    header: @Composable () -> Unit,
    transcript: @Composable () -> Unit,
    notices: @Composable () -> Unit,
    composer: @Composable () -> Unit,
) {
    val granted = state.usageMode == LocalUsageMode.WORK && state.deviceApprovalLease
    val owner = rememberConversationActionOwner(state.sessionId, state.composerIdentity, granted)
    var expanded by remember(owner) { mutableStateOf(false) }
    BoxWithConstraints(modifier) {
        val budget = conversationPageBudget(maxHeight.value, granted, expanded)
        Column(Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val readingHeight = maxHeight
                val compact = readingHeight < 240.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.75f)
                val pageScroll = key(state.sessionId) { rememberScrollState() }
                val noticeScroll = key(state.sessionId) { rememberScrollState() }
                // A lazy transcript needs finite bounds even inside the compact page scroll.
                Column(Modifier.fillMaxSize().then(
                    if (compact) Modifier.verticalScroll(pageScroll, reverseScrolling = true) else Modifier,
                )) {
                    header()
                    Box(Modifier.fillMaxWidth().then(
                        if (compact) Modifier.height(readingHeight.coerceAtLeast(96.dp)) else Modifier.weight(1f),
                    )) { transcript() }
                    Column(Modifier.fillMaxWidth().then(
                        if (compact) Modifier else Modifier.heightIn(max = readingHeight * .35f)
                            .verticalScroll(noticeScroll, reverseScrolling = true),
                    )) {
                        notices()
                        if (state.queuedInputCount > 0 && onOpenQueue != null) {
                            SyButton(
                                text = "待发项 · " + state.queuedInputCount,
                                onClick = { owner.ifCurrent(onOpenQueue) },
                                modifier = Modifier.align(Alignment.End).padding(horizontal = SyMetric.gapLg)
                                    .testTag("conversation-queue"),
                                size = SyButtonSize.Small, variant = SyButtonVariant.Outline,
                            )
                        }
                    }
                }
            }
            if (granted) {
                DeviceApprovalNotice(
                    modifier = Modifier.fillMaxWidth().heightIn(max = budget.grant.dp),
                    compact = budget.grant < 76f, expanded = expanded,
                    onToggle = { expanded = !expanded },
                    onRevoke = { owner.ifCurrent(onRevoke) },
                )
            }
            Box(Modifier.fillMaxWidth().heightIn(max = budget.composer.dp)) { composer() }
        }
    }
}

internal val SyColors.approvalNoticeTint: Color get() = warning.copy(alpha = .16f)

internal fun SyColors.approvalNoticeInk(): Color {
    // The warm wash sits above the reading band, so its final colour matters for small text.
    val backing = readingBackdrop ?: return warningInk
    return syReadableInk(warningInk, approvalNoticeTint.compositeOver(backing), minimumRatio = 4.6f)
}

@Composable
private fun DeviceApprovalNotice(
    modifier: Modifier,
    compact: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    onRevoke: () -> Unit,
) {
    val colors = LocalSyColors.current
    val noticeInk = remember(colors) { colors.approvalNoticeInk() }
    val title = stringResource(R.string.local_device_approval_on)
    val scope = stringResource(R.string.local_device_approval_scope)
    val disclosure = stringResource(if (expanded) R.string.local_approval_scope_hide else R.string.local_approval_scope_show)
    SyFlatSurface(
        color = colors.approvalNoticeTint, shape = SyShapes.block,
        modifier = modifier.padding(horizontal = SyMetric.gapLg).clip(SyShapes.block).wallpaperReadingBand(),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().height(SyMetric.touch), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).height(SyMetric.touch).testTag("conversation-approval-toggle")
                        .clickable(role = Role.Button, onClickLabel = disclosure, onClick = onToggle)
                        .semantics { contentDescription = title; stateDescription = disclosure }
                        .padding(start = SyMetric.gapMd),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(SyMetric.gapXs),
                ) {
                    Text(
                        if (LocalDensity.current.fontScale > 1.3f) "已授权" else title,
                        style = SyType.small13Strong.withReadingWeight(), color = noticeInk,
                    )
                    Icon(FeatherIcons.ChevronDown, null, tint = noticeInk,
                        modifier = Modifier.size(16.dp).rotate(if (expanded) 180f else 0f))
                }
                SyButton(
                    "撤销授权", onClick = onRevoke,
                    modifier = Modifier.testTag("conversation-revoke"),
                    variant = SyButtonVariant.Ghost, size = SyButtonSize.Small,
                )
            }
            if (expanded && !compact) {
                Text(
                    scope, style = SyType.small13.withReadingWeight(), color = colors.text,
                    modifier = Modifier.fillMaxWidth().testTag("conversation-approval-scope")
                        .verticalScroll(rememberScrollState())
                        .padding(start = SyMetric.gapMd, end = SyMetric.gapMd, bottom = SyMetric.gapSm),
                )
            }
        }
    }
    // If not even one line fits beneath the actions, move the explanation into a scrollable dialog.
    if (expanded && compact) {
        SyDialog(title = title, onDismiss = onToggle) {
            Text(scope, style = SyType.small13.withReadingWeight(), color = colors.text)
            SyButton("撤销授权", onClick = onRevoke, modifier = Modifier.fillMaxWidth())
            SyButton("收起说明", onClick = onToggle, variant = SyButtonVariant.Ghost)
        }
    }
}

/** Only draft controls scroll. The stop button remains a sibling of this viewport. */
@Composable
internal fun ComposerDraftViewport(sessionId: String, content: @Composable (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val lineHeight = with(LocalDensity.current) { MaterialTheme.typography.bodyMedium.lineHeight.toDp().value }
        val maxLines = localComposerMaxLines(maxHeight.value, lineHeight)
        val scroll = key(sessionId) { rememberScrollState() }
        Column(
            Modifier.fillMaxWidth().verticalScroll(scroll, reverseScrolling = true),
            verticalArrangement = Arrangement.spacedBy(SyMetric.gapSm),
        ) { content(maxLines) }
    }
}
