package com.labteto.dshmobile.ui.screens.local

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.labteto.dshmobile.local.interaction.LocalApprovalMode
import com.labteto.dshmobile.ui.rememberApprovalPolicyPrompt
import com.labteto.dshmobile.uicontract.ApprovalPolicyUiPort
import com.labteto.dshmobile.uicontract.UiCommandReceipt
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import com.labteto.dshmobile.uicontract.WorkConversationUiCommand
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class LocalNativeApprovalActions(
    val answer: (String, Boolean) -> Unit,
    val review: (String) -> Unit,
    val deviceTurn: (String) -> Unit,
)

@Composable
internal fun nativeApprovalActions(
    identity: UiSessionIdentity?,
    policy: ApprovalPolicyUiPort,
    submit: (WorkConversationUiCommand.AnswerApproval) -> UiCommandReceipt,
): LocalNativeApprovalActions {
    val prompt = rememberApprovalPolicyPrompt(policy)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun expired() = Toast.makeText(context, "审批请求已变化，请查看当前会话。", Toast.LENGTH_LONG).show()
    fun dispatch(block: () -> Boolean) {
        scope.launch {
            try {
                if (!withContext(Dispatchers.IO) { block() }) expired()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Toast.makeText(context, "审批未能提交，请检查当前请求。", Toast.LENGTH_LONG).show()
            }
        }
    }
    return LocalNativeApprovalActions(
        answer = { id, approved ->
            dispatch { submitNativeApproval(identity, id, approved, submit) == UiCommandReceipt.Accepted }
        },
        review = { id ->
            // A missing request must never turn a dialog action into an unbound Settings change.
            val origin = nativeApprovalOrigin(identity, id)
            if (origin == null) expired() else prompt(LocalApprovalMode.AUTO, origin)
        },
        deviceTurn = { id ->
            dispatch { nativeApprovalOrigin(identity, id)?.let(policy::grantDeviceTurn) == true }
        },
    )
}
