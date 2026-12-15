package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.attachment.LocalImportedAttachment
import com.labteto.dshmobile.local.presentation.parseComposerPdfPages
import com.labteto.dshmobile.local.tools.LocalWorkspaceFile
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyDialog
import com.labteto.dshmobile.uicontract.InspectUiAttachmentCommand
import com.labteto.dshmobile.uicontract.UiAttachmentInspectionReceipt
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import com.shenyan.designsystem.components.SyTextField
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val LocalAttachmentInspection = staticCompositionLocalOf<
    (suspend (InspectUiAttachmentCommand) -> UiAttachmentInspectionReceipt)?> { null }

@Composable
internal fun LocalPdfPageSelectionDialog(
    attachment: LocalImportedAttachment,
    workspacePath: String,
    identity: UiSessionIdentity?,
    onDismiss: () -> Unit,
    onConfirm: (List<Int>) -> Unit,
) {
    val inspect = LocalAttachmentInspection.current
    val scope = rememberCoroutineScope()
    var draft by rememberSaveable(attachment, identity) { mutableStateOf(attachment.pdfPages.joinToString(",")) }
    var document by remember(attachment, identity, workspacePath) { mutableStateOf<ReadOnlyPdf?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    suspend fun verify(apply: List<Int>? = null) {
        if (busy) return
        busy = true
        error = null
        try {
            val receipt = inspect?.invoke(InspectUiAttachmentCommand(requireNotNull(identity), attachment))
            if (receipt !is UiAttachmentInspectionReceipt.Ready || !receipt.value.digestVerified) {
                document = null
                error = "原附件无法核验，请返回并重新选择文件"
                return
            }
            val result = withContext(Dispatchers.IO) {
                val file = resolveLocalWorkspaceShareFiles(File(workspacePath), listOf(attachment.relativePath)).single()
                ReadOnlyResource(workspacePath, LocalWorkspaceFile(
                    attachment.relativePath, attachment.bytes, file.lastModified(),
                )).openPdf()
            }
            if (apply == null) document = result
            else if (result == document) onConfirm(apply)
            else {
                document = null
                error = "原文件已变化，请重新选择"
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            document = null
            error = "PDF 无法读取，可能已加密、损坏或移除"
        } finally {
            busy = false
        }
    }
    LaunchedEffect(attachment, identity, workspacePath) { verify() }
    SyDialog(title = stringResource(R.string.local_pdf_choose_pages), onDismiss = onDismiss) {
        Text(attachment.name)
        val pdf = document
        if (pdf != null) {
            Text("共 ${pdf.count} 页 · 最多选 6 页，留空自动读取")
            SyTextField(
                value = draft,
                onValueChange = { draft = it; error = null },
                label = { Text("要发送的页码，如 2,4-6") },
                modifier = Modifier.fillMaxWidth().testTag("pdf-pages-input"),
                isError = error != null, enabled = !busy, singleLine = true,
            )
        }
        error?.let { Text(it, color = com.shenyan.designsystem.foundation.LocalSyColors.current.dangerInk) }
        if (pdf == null) {
            if (busy) Text("正在核对原文件…")
            else SyButton("重新读取", onClick = { scope.launch { verify() } })
        } else {
            SyButton(stringResource(R.string.local_pdf_apply_pages), enabled = !busy, onClick = {
                try {
                    val pages = parseComposerPdfPages(draft, pdf.count)
                    scope.launch { verify(pages) }
                } catch (failure: IllegalArgumentException) {
                    error = failure.message
                }
            })
            Text("只修改本次附件。选页发送需要支持图片理解的模型。")
            ReadOnlyPdfReader(pdf, compact = true, startPage = attachment.pdfPages.firstOrNull() ?: 1)
        }
    }
}
