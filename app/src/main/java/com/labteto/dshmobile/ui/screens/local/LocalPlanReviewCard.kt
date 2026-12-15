package com.labteto.dshmobile.ui.screens.local





import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.components.TrailRule
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.interaction.LocalQuestion
import com.labteto.dshmobile.ui.components.FeatherIcons

private const val PLAN_REVIEW_PREFIX = "Harness 已完成计划，是否批准并进入执行模式？"

internal data class LocalPlanReview(
    val plan: String,
    val approve: String,
    val decline: String?,
    val regenerate: String,
)

internal fun localPlanReviewOf(question: LocalQuestion): LocalPlanReview? {
    if (!question.question.startsWith(PLAN_REVIEW_PREFIX)) return null
    val plan = question.question.substringAfter("\n\n", "").trim()
    if (plan.isBlank()) return null
    val approve = question.options.firstOrNull()?.takeIf(String::isNotBlank) ?: return null
    return LocalPlanReview(
        plan = plan,
        approve = approve,
        decline = question.options.getOrNull(1)?.takeIf(String::isNotBlank),
        // Existing saved reviews may predate the explicit third option.
        regenerate = question.options.getOrNull(2)?.takeIf(String::isNotBlank) ?: "重新生成方案",
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LocalPlanReviewCard(
    review: LocalPlanReview,
    busy: Boolean,
    onApprove: () -> Unit,
    onDecline: () -> Unit,
    onRegenerate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalTrailColors.current
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val copiedMessage = stringResource(R.string.chat_copy_success)

    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(TrailSpace.radiusMedia))
            .background(palette.surface).padding(TrailSpace.gap12),
        verticalArrangement = Arrangement.spacedBy(TrailSpace.gap12),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TrailSpace.gap4)) {
                Text(
                    if (busy) "正在提交决定…" else "等待你确认",
                    color = palette.attentionInk, style = TrailType.metadata.withTrailReadingWeight(),
                    modifier = Modifier.clip(RoundedCornerShape(TrailSpace.gap8))
                        .background(palette.attention)
                        .padding(horizontal = TrailSpace.gap8, vertical = TrailSpace.gap4)
                        .composerPoliteFeedback(),
                )
                Text(
                    stringResource(R.string.plan_review_title),
                    modifier = Modifier.semantics { heading() },
                    style = TrailType.title.withTrailReadingWeight(), color = palette.text,
                )
            }
            CompactMessageAction(
                icon = FeatherIcons.Copy,
                contentDescription = stringResource(R.string.local_plan_review_copy),
                onClick = {
                    clipboard.setText(AnnotatedString(review.plan))
                    Toast.makeText(context, copiedMessage, Toast.LENGTH_SHORT).show()
                },
                enabled = !busy,
            )
        }
        TrailConversationMarkdown(review.plan)
        TrailRule()
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
            verticalArrangement = Arrangement.spacedBy(TrailSpace.gap4),
        ) {
            review.decline?.let {
                TrailButton(
                    label = stringResource(R.string.local_plan_review_decline), onClick = onDecline,
                    enabled = !busy, kind = TrailButtonKind.SECONDARY,
                )
            }
            CompactMessageAction(
                icon = FeatherIcons.RefreshCw,
                contentDescription = stringResource(R.string.local_plan_review_regenerate),
                onClick = onRegenerate, enabled = !busy,
            )
            TrailButton(
                label = stringResource(R.string.local_plan_review_confirm),
                onClick = onApprove, enabled = !busy,
            )
        }
    }
}
