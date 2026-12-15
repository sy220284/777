package com.labteto.dshmobile.ui.screens.local



import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.withTrailReadingWeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.labteto.dshmobile.R

internal fun isChatGptPlanUsageError(message: String?): Boolean {
    val value = message.orEmpty()
    return value.contains("ChatGPT 套餐用量") ||
        value.contains("ChatGPT 暂时无法确认套餐可用量") ||
        value.contains("CHATGPT_PLAN_LIMIT_REACHED") ||
        value.contains("CHATGPT_PLAN_USAGE_UNAVAILABLE")
}

internal fun isChatGptModelRecoveryError(message: String?): Boolean =
    message.orEmpty().let {
        it.contains("ChatGPT 模型已不可用") ||
            it.contains("ChatGPT 账户授权") ||
            it.contains("ChatGPT 套餐请求未通过身份或授权校验") ||
            it.contains("ChatGPT 套餐请求被权限") ||
            it.contains("当前 ChatGPT 用户、工作区或策略") ||
            it.contains("ChatGPT 订阅者上下文未通过验证") ||
            it.contains("当前 ChatGPT 授权上下文") ||
            it.contains("模型来源与请求不一致")
    }

@Composable
internal fun LocalConversationErrorCard(
    sendRejectMessage: String?,
    stateError: String?,
    restoreRequest: String?,
    onRestoreRequest: (String) -> Unit,
    onSwitchModelSource: () -> Unit,
    showConnectAction: Boolean = false,
) {
    val message = sendRejectMessage ?: stateError ?: return
    val usageError = sendRejectMessage == null && isChatGptPlanUsageError(stateError)
    val modelRecovery = sendRejectMessage == null && isChatGptModelRecoveryError(stateError)
    val palette = LocalTrailColors.current
    val inset = TrailSpace.pageInset(LocalConfiguration.current.screenWidthDp)
    Column(
        verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
        modifier = Modifier.fillMaxWidth().padding(horizontal = inset)
            .clip(RoundedCornerShape(TrailSpace.radiusControl)).background(palette.surface)
            .drawBehind {
                val x = if (layoutDirection == LayoutDirection.Ltr) 1.dp.toPx() else size.width - 1.dp.toPx()
                drawLine(palette.danger, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
            }.padding(TrailSpace.gap12),
    ) {
        Text(message, style = TrailType.support.withTrailReadingWeight(), color = palette.danger,
            modifier = Modifier.composerPoliteFeedback())
        when {
            showConnectAction -> TrailButton(
                label = stringResource(R.string.local_welcome_connect_action),
                onClick = onSwitchModelSource,
            )
            usageError || modelRecovery -> TrailButton(
                label = stringResource(R.string.chatgpt_switch_model_source),
                onClick = onSwitchModelSource, kind = TrailButtonKind.SECONDARY,
            )
            sendRejectMessage == null && !restoreRequest.isNullOrBlank() -> TrailButton(
                label = stringResource(R.string.local_restore_request),
                onClick = { onRestoreRequest(restoreRequest) }, kind = TrailButtonKind.SECONDARY,
            )
        }
    }
}
