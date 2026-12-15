package com.labteto.dshmobile.ui.screens.local

import android.content.Intent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import com.labteto.dshmobile.local.attachment.LocalImportedAttachment
import com.labteto.dshmobile.local.session.LocalMessageBlock
import com.labteto.dshmobile.local.session.LocalMessageMediaSource
import com.labteto.dshmobile.local.tools.LocalWorkspaceFile
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet
import com.labteto.dshmobile.uicontract.InspectUiAttachmentCommand
import com.labteto.dshmobile.uicontract.UiAttachmentInspection
import com.labteto.dshmobile.uicontract.UiAttachmentInspectionReceipt
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import com.shenyan.designsystem.foundation.LocalSyColors
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val LocalAttachmentReaderOwner = staticCompositionLocalOf<UiSessionIdentity?> { null }

internal data class InspectedAttachment(val resource: ReadOnlyResource, val info: UiAttachmentInspection)

internal fun LocalMessageBlock.File.importedAttachment(): LocalImportedAttachment? {
    if (source != LocalMessageMediaSource.USER || !relativePath.startsWith(".dsh/attachments/")) return null
    return LocalImportedAttachment(name, relativePath, mediaType, bytes, attachmentId, pdfPages = pdfPages)
}

/** The import Owner validates SHA-256 and ownership. Neither caller may substitute a display name for a path. */
internal suspend fun inspectAttachmentForReading(
    owner: UiSessionIdentity,
    attachment: LocalImportedAttachment,
    workspace: String,
    inspect: suspend (InspectUiAttachmentCommand) -> UiAttachmentInspectionReceipt,
): InspectedAttachment? {
    val receipt = inspect(InspectUiAttachmentCommand(owner, attachment)) as? UiAttachmentInspectionReceipt.Ready
        ?: return null
    val info = receipt.value
    if (!info.digestVerified || info.bytes != attachment.bytes || workspace.isBlank()) return null
    return withContext(Dispatchers.IO) {
        val file = resolveLocalWorkspaceShareFiles(File(workspace), listOf(attachment.relativePath)).single()
        require(file.length() == attachment.bytes)
        val expected = LocalWorkspaceFile(attachment.relativePath, attachment.bytes, file.lastModified())
        InspectedAttachment(ReadOnlyResource(workspace, expected), info)
    }
}

@Composable
internal fun TranscriptAttachmentReader(
    owner: UiSessionIdentity,
    item: LocalImportedAttachment,
    workspacePath: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val inspect = LocalAttachmentInspection.current
    val activeOwner = LocalResourceOwner.current
    // The sheet opens in a separate window. Start inspection only once its body is composed;
    // the same window observes the result and cancels both reads when it leaves.
    SyResponsiveSheet(item.name, onDismiss = onDismiss, scrollable = true, scrollBodyHeightFraction = .82f) {
        val scope = rememberCoroutineScope()
        var content by remember(owner, item, workspacePath) { mutableStateOf<InspectedAttachment?>(null) }
        var warning by remember { mutableStateOf<String?>(null) }
        var opening by remember { mutableStateOf(false) }
        var retry by remember { mutableStateOf(0) }
        suspend fun load(): InspectedAttachment? {
            if (inspect == null || activeOwner() != owner) return null
            return inspectAttachmentForReading(owner, item, workspacePath, inspect)?.takeIf { activeOwner() == owner }
        }
        LaunchedEffect(owner, item, workspacePath, retry) {
            warning = null
            content = try { load() } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { null }
            if (content == null) warning = "原附件无法核验，请重新读取或重新选择附件。"
        }
        val view = content
        warning?.let { Text(it, color = LocalSyColors.current.dangerInk) }
        if (view == null) {
            if (warning == null) Text("正在核对附件…")
            else SyButton("重新读取", onClick = { retry++ })
        } else {
            Text("只读 · " + localAttachmentDisplaySize(view.info.bytes))
            if (item.pdfPages.isNotEmpty()) Text("发送时选择：第 " + item.pdfPages.joinToString("、") + " 页")
            val open: () -> Unit = {
                if (!opening) {
                    opening = true
                    scope.launch {
                        try {
                            if (load() != view) {
                                content = null
                                warning = "原附件已变化，未交给其他应用。"
                                return@launch
                            }
                            val intent = withContext(Dispatchers.IO) { workspaceViewIntent(context, view.resource) }
                            if (activeOwner() == owner && content === view) {
                                context.startActivity(Intent.createChooser(intent, "选择查看应用"))
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            warning = "无法打开查看应用，请检查附件是否仍然可用。"
                        } finally { opening = false }
                    }
                }
            }
            WorkspaceReadOnlyPreview(
                view.resource, if (opening) null else open, name = item.name,
                startPage = item.pdfPages.firstOrNull() ?: 1,
                text = view.info.preview, truncated = view.info.truncated,
            )
        }
    }
}
