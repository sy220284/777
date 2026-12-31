package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.components.TrailRule
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight
import com.labteto.dshmobile.uicontract.InspectUiAttachmentCommand
import com.labteto.dshmobile.uicontract.UiAttachmentInspectionReceipt
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import com.shenyan.designsystem.components.SyTextField
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val LocalAttachmentInspection = staticCompositionLocalOf<
    (suspend (InspectUiAttachmentCommand) -> UiAttachmentInspectionReceipt)?> { null }

@OptIn(ExperimentalLayoutApi::class)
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
            val admitted = if (inspect == null || identity == null) null
                else inspectAttachmentForReading(identity, attachment, workspacePath, inspect)
            if (admitted == null) {
                document = null
                error = "原附件无法核验，请返回并重新选择文件"
                return
            }
            val result = withContext(Dispatchers.IO) { admitted.resource.openPdf() }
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
    val palette = LocalTrailColors.current
    val currentPdf = document
    SyResponsiveSheet(
        title = stringResource(R.string.local_pdf_choose_pages),
        subtitle = attachment.name,
        onDismiss = onDismiss,
        scrollable = true,
        scrollBodyHeightFraction = .76f,
        footer = {
            TrailRule()
            FlowRow(
                modifier = Modifier.fillMaxWidth().testTag("trail-pdf-page-actions"),
                horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8, Alignment.End),
            ) {
                TrailButton("取消", onClick = onDismiss, kind = TrailButtonKind.QUIET)
                if (currentPdf != null) TrailButton(
                    label = stringResource(R.string.local_pdf_apply_pages),
                    enabled = !busy,
                    onClick = {
                        try {
                            val pages = parseComposerPdfPages(draft, currentPdf.count)
                            scope.launch { verify(pages) }
                        } catch (failure: IllegalArgumentException) {
                            error = failure.message
                        }
                    },
                )
            }
        },
    ) {
        if (currentPdf == null) {
            if (busy || error == null) Text(
                "正在核对原文件…", color = palette.supporting,
                style = TrailType.support.withTrailReadingWeight(),
                modifier = Modifier.composerPoliteFeedback(),
            )
            error?.let {
                Text(it, color = palette.danger, style = TrailType.support.withTrailReadingWeight(),
                    modifier = Modifier.composerPoliteFeedback())
                TrailButton("重新读取", onClick = { scope.launch { verify() } },
                    kind = TrailButtonKind.SECONDARY)
            }
        } else {
            Text("发送范围", modifier = Modifier.semantics { heading() },
                style = TrailType.rowTitle.withTrailReadingWeight(), color = palette.text)
            Text("原件共 ${currentPdf.count} 页。留空自动读取，手选最多 6 页。",
                color = palette.supporting, style = TrailType.support.withTrailReadingWeight())
            SyTextField(
                value = draft, onValueChange = { draft = it; error = null },
                label = { Text("要发送的页码，如 2,4-6") },
                modifier = Modifier.fillMaxWidth().testTag("pdf-pages-input"),
                isError = error != null, enabled = !busy, singleLine = true,
            )
            error?.let { Text(it, color = palette.danger, style = TrailType.support.withTrailReadingWeight(),
                modifier = Modifier.composerPoliteFeedback()) }
            if (busy) Text("正在重新核对原件…", modifier = Modifier.composerPoliteFeedback(),
                color = palette.supporting, style = TrailType.support.withTrailReadingWeight())
            Text("只修改本次附件。选页发送需要支持图片理解的模型。",
                color = palette.supporting, style = TrailType.metadata.withTrailReadingWeight())
            TrailRule()
            Text("原页预览", modifier = Modifier.semantics { heading() },
                style = TrailType.rowTitle.withTrailReadingWeight(), color = palette.text)
            ReadOnlyPdfReader(currentPdf, compact = true, startPage = attachment.pdfPages.firstOrNull() ?: 1)
        }
    }
}
