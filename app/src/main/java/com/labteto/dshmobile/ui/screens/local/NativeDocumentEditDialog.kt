package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.shenyan.SyDialog
import com.labteto.dshmobile.uicontract.UiDocumentReceipt
import com.shenyan.designsystem.components.SyTextField
import com.shenyan.designsystem.foundation.LocalSyColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** No edit buffer is released on a parse error or a rejected/stale owner receipt. */
@Composable
internal fun NativeDocumentEditDialog(
    documentId: String,
    target: NativeDocumentEdit,
    original: String,
    current: Boolean,
    onClose: () -> Unit,
    onSave: suspend (String) -> UiDocumentReceipt,
) {
    val scope = rememberCoroutineScope()
    var value by remember(documentId, target) { mutableStateOf(original) }
    var issue by remember(documentId, target) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    SyDialog("修改文档显示内容", onDismiss = { if (!busy) onClose() }, dismissOnScrimTap = !busy) {
        SyTextField(
            value = value,
            onValueChange = { value = it; issue = null },
            modifier = Modifier.fillMaxWidth().testTag("document-edit-value"),
            label = { Text(when (target) {
                is NativeDocumentEdit.ChartPoint -> "图表数值"
                is NativeDocumentEdit.TableCell -> "第 ${target.row + 1} 行，第 ${target.column + 1} 列"
                is NativeDocumentEdit.TextNode -> "正文"
            }) },
            enabled = !busy, isError = issue != null, maxLines = 5,
        )
        val warning = if (current || busy) issue else "文档或会话已变化，请复制内容后重新打开文档。"
        warning?.let { Text(it, color = LocalSyColors.current.dangerInk) }
        SyButton("保存修改", enabled = current && !busy, loading = busy, modifier = Modifier.fillMaxWidth(),
            onClick = {
                if (busy || !current) return@SyButton
                val submitted = value
                issue = target.invalidReason(submitted)
                if (issue != null) return@SyButton
                busy = true
                scope.launch {
                    try {
                        issue = documentEditIssue(documentId, onSave(submitted))
                        if (issue == null) onClose()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        issue = "未确认保存成功，请先核对原文档。"
                    } finally {
                        busy = false
                    }
                }
            })
        SyButton("取消", onClick = onClose, enabled = !busy,
            modifier = Modifier.fillMaxWidth(), variant = SyButtonVariant.Ghost)
    }
}
