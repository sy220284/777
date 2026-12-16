package com.labteto.dshmobile.ui.screens.settings

import kotlinx.coroutines.ensureActive

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.model.DeepSeekProviderBalance
import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.withReadingWeight
import com.shenyan.designsystem.foundation.LocalSyColors
import com.shenyan.designsystem.foundation.SyMetric
import kotlinx.coroutines.CancellationException

/** Displays verified account API values, independent of locally measured token usage. */
@Composable
internal fun DeepSeekBalanceCard(
    profile: LocalModelProfile,
    queryBalance: suspend (LocalModelProfile) -> DeepSeekProviderBalance,
) {
    val colors = LocalSyColors.current
    var refresh by remember(profile) { mutableIntStateOf(0) }
    var loading by remember(profile) { mutableStateOf(true) }
    var balance by remember(profile) { mutableStateOf<DeepSeekProviderBalance?>(null) }
    var error by remember(profile) { mutableStateOf<String?>(null) }
    LaunchedEffect(profile, refresh) {
        loading = true
        error = null
        try {
            val result = queryBalance(profile)
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            balance = result
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message ?: "当前无法读取余额"
        } finally {
            loading = false
        }
    }

    AppSettingsSection {
        Column(
            modifier = Modifier.fillMaxWidth().padding(SyMetric.gapSection),
            verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
        ) {
            val title = stringResource(R.string.settings_deepseek_balance)
            Text(title, modifier = Modifier.settingsSearchAnchor(title), style = SyType.std14Strong.withReadingWeight(),
                color = colors.text)
            Text("使用已保存的官方 API Key 查询。金额来自服务商账户，不以本机用量推算。",
                style = SyType.caption11.withReadingWeight(), color = colors.textSecondary)
            SyButton(
                text = if (loading) "正在查询余额…" else "刷新真实余额",
                onClick = { if (!loading) refresh++ },
                enabled = !loading,
                variant = SyButtonVariant.Ghost,
                modifier = Modifier.fillMaxWidth(),
            )
            error?.let {
                Text("余额查询失败：$it", style = SyType.small13.withReadingWeight(),
                    color = colors.dangerInk)
            }
            if (balance != null && (loading || error != null)) Text(
                stringResource(R.string.trail_settings_provider_previous_result),
                style = SyType.small13.withReadingWeight(), color = colors.textSecondary,
            )
            balance?.let { latest ->
                Text(
                    if (latest.available) "服务商状态：账户可调用" else "服务商状态：余额不足或不可调用",
                    style = SyType.small13Strong.withReadingWeight(), color = colors.text,
                )
                if (latest.amounts.isEmpty()) {
                    Text("服务商未提供余额币种详情",
                        style = SyType.small13.withReadingWeight(), color = colors.textSecondary)
                }
                latest.amounts.forEach { amount ->
                    Text("${amount.currency} 可用余额：${amount.total}",
                        style = SyType.std14Strong.withReadingWeight(), color = colors.text)
                    Text("赠金 ${amount.granted} · 充值 ${amount.toppedUp}",
                        style = SyType.small13.withReadingWeight(), color = colors.textSecondary)
                }
            }
        }
    }
}
