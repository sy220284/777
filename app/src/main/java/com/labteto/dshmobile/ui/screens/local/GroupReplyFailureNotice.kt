package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.chat.LocalGroupChatState
import com.labteto.dshmobile.local.presentation.LocalConversationSurfaceState
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonSize
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.withReadingWeight
import com.shenyan.designsystem.components.SyBannerKind
import com.shenyan.designsystem.components.SyInlineBanner
import com.shenyan.designsystem.foundation.LocalSyColors
import com.shenyan.designsystem.foundation.SyMetric

/** A delivered reply can still have an unfinished background character update. */
@Composable
internal fun GroupChatRecoveryNotices(
    state: LocalConversationSurfaceState,
    onRetryFailedGroupReply: (String) -> Boolean,
    onResumeGroupPending: () -> Boolean,
    onFeedback: (String) -> Unit,
) {
    val group = state.groupChat
    if (state.usageMode != LocalUsageMode.CHAT || !group.enabled || state.loading) return
    if (group.failedReplyMemberIds.isNotEmpty()) {
        GroupReplyFailureNotice(
            group, state.running,
            retry = { memberId -> onRetryFailedGroupReply(memberId) },
            latestUserMessageId = state.messages.lastOrNull { it.role == "user" }?.id,
        )
    }
    if (!state.running && state.configured &&
        group.context.pendingThroughSequence > group.context.processedThroughSequence
    ) {
        val requested = stringResource(R.string.group_context_requested)
        val rejected = stringResource(R.string.group_context_rejected)
        Row(
            Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SyMetric.gapSm),
        ) {
            Text(
                stringResource(R.string.group_context_pending),
                style = SyType.small13.withReadingWeight(),
                color = LocalSyColors.current.textSecondary, modifier = Modifier.weight(1f),
            )
            SyButton(
                stringResource(R.string.group_context_resume),
                onClick = { onFeedback(if (onResumeGroupPending()) requested else rejected) },
                variant = SyButtonVariant.Ghost, size = SyButtonSize.Small,
            )
        }
    }
}

@Composable
private fun GroupReplyFailureNotice(
    group: LocalGroupChatState,
    running: Boolean,
    retry: (String) -> Unit,
    latestUserMessageId: String? = null,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(SyMetric.gapSm)) {
        SyInlineBanner(stringResource(R.string.audit_group_partial), SyBannerKind.WARNING)
        group.members.filter { it.galleryId in group.failedReplyMemberIds }.forEach { member ->
            val source = group.failedReplySources[member.galleryId]
            val canRetry = source != null && (latestUserMessageId == null ||
                source.sourceMessageId == latestUserMessageId)
            if (!canRetry) Text("原请求已不在当前最新回合中，请从历史记录查看这次失败。",
                style = SyType.small13,
                color = LocalSyColors.current.textSecondary)
            group.failedReplySources[member.galleryId]?.partialContent
                ?.takeIf(String::isNotBlank)?.let { partial ->
                    Text("未完成的回复：" + partial.take(240),
                        style = SyType.small13,
                        color = LocalSyColors.current.textSecondary)
                }
            SyButton(
                text = stringResource(R.string.audit_group_retry_member, member.displayName),
                onClick = { retry(member.galleryId) },
                enabled = !running && canRetry,
                variant = SyButtonVariant.Ghost,
            )
        }
    }
}
