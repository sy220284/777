package com.labteto.dshmobile.ui

import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.interaction.LocalApprovalMode
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.uicontract.ApprovalPolicyUiPort
import com.labteto.dshmobile.uicontract.UiApprovalChange
import com.labteto.dshmobile.uicontract.UiApprovalOrigin
import com.labteto.dshmobile.uicontract.UiApprovalReview
import com.labteto.dshmobile.uicontract.UiApprovalScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One review and scope choice for Settings, Tools and the pending-request dialog. */
@Composable
internal fun rememberApprovalPolicyPrompt(port: ApprovalPolicyUiPort): (LocalApprovalMode, UiApprovalOrigin?) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var review by remember(port) { mutableStateOf<UiApprovalReview?>(null) }
    var busy by remember(port) { mutableStateOf(false) }
    fun notify(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    fun perform(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                review = null
                notify("无法核实审批状态，请重新打开确认。")
            } finally {
                busy = false
            }
        }
    }
    review?.let { displayed ->
        fun save(choice: UiApprovalScope) = perform {
            val result = withContext(Dispatchers.IO) { port.confirm(displayed, choice) }
            review = null
            when (result) {
                UiApprovalChange.Expired -> notify("审批请求或设置已变化，请重新确认。")
                UiApprovalChange.SaveFailed -> notify("设置未保存，当前保持手动审批，未批准任何请求。")
                is UiApprovalChange.Applied -> notify(
                    if (choice == UiApprovalScope.FUTURE_ONLY) "设置已保存，仅对后续请求生效。"
                    else "设置已保存，已批准 ${result.approvedRequests} 项等待请求。",
                )
            }
        }
        val label = stringResource(when (displayed.mode) {
            LocalApprovalMode.AUTO -> R.string.settings_approval_mode_auto
            LocalApprovalMode.DEFAULT -> R.string.settings_approval_mode_default
            LocalApprovalMode.MANUAL -> R.string.settings_approval_mode_manual
        })
        SyResponsiveSheet(
            title = if (displayed.mode == LocalApprovalMode.AUTO)
                stringResource(R.string.cap_center_auto_approval_confirm_title) else "更改设备审批策略：$label",
            onDismiss = { if (!busy) review = null },
            dismissEnabled = !busy, scrollable = true, seamlessBackground = false,
        ) {
            Text("所有会话共用，重启后继续生效。普通回复仍不会调用工具，系统权限和本轮设备授权不变。")
            Text(stringResource(when (displayed.mode) {
                LocalApprovalMode.AUTO -> R.string.cap_center_auto_approval_confirm_body
                LocalApprovalMode.DEFAULT -> R.string.settings_approval_default_hint
                LocalApprovalMode.MANUAL -> R.string.settings_approval_manual_hint
            }))
            Text("当前等待 ${displayed.pending.size} 项，符合新策略 ${displayed.eligibleCount} 项。", style = SyType.base16Strong)
            displayed.pending.forEach { pending ->
                val operation = stringResource(agentOperationLabelRes(pending.toolName))
                val state = if (pending.eligible) "可一并批准" else "需单独确认"
                Text("$operation · ${pending.target} · $state", style = SyType.small13)
            }
            val future = if (displayed.mode == LocalApprovalMode.AUTO)
                stringResource(R.string.cap_center_auto_approval_confirm_action) else "仅对后续请求生效"
            SyButton(future, { save(UiApprovalScope.FUTURE_ONLY) },
                modifier = Modifier.fillMaxWidth(), enabled = !busy, variant = SyButtonVariant.Outline)
            if (displayed.eligibleCount > 0) {
                SyButton("同时批准以上 ${displayed.eligibleCount} 项", { save(UiApprovalScope.INCLUDE_LISTED) },
                    modifier = Modifier.fillMaxWidth(), enabled = !busy, variant = SyButtonVariant.Danger)
            }
            SyButton(stringResource(R.string.common_cancel), { review = null },
                modifier = Modifier.fillMaxWidth(), enabled = !busy, variant = SyButtonVariant.Ghost)
        }
    }
    return { mode, origin ->
        if (review == null) perform {
            review = withContext(Dispatchers.IO) { port.review(mode, origin) }
            if (review == null) notify("审批请求已失效，请查看当前会话。")
        }
    }
}
