package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonSize
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.shenyan.SyDialog
import com.labteto.dshmobile.ui.theme.SyType
import com.shenyan.designsystem.foundation.SyMetric
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class Reader { IMAGE, PDF, AUDIO, VIDEO, EXTERNAL, NONE }

private fun readerFor(path: String) = when (path.substringAfterLast('.', "").lowercase()) {
    "png", "jpg", "jpeg", "gif", "webp", "bmp", "heic", "heif" -> Reader.IMAGE
    "pdf" -> Reader.PDF
    "mp3", "wav", "m4a", "flac", "ogg" -> Reader.AUDIO
    "mp4", "mov", "webm", "3gp" -> Reader.VIDEO
    "docx", "xlsx", "pptx", "doc", "xls", "ppt", "odt", "odp", "ods", "epub",
    "zip", "7z", "rar", "gz", "tar" -> Reader.EXTERNAL
    else -> Reader.NONE
}

internal fun offersWorkspaceViewer(path: String): Boolean =
    isShareableWorkspacePath(path) && readerFor(path) != Reader.NONE

@Composable
internal fun WorkspaceReadOnlyPreview(
    resource: ReadOnlyResource,
    onOpenExternal: (() -> Unit)?,
) = key(resource) {
    val name = resource.expected.path.substringAfterLast('/')
    val type = readerFor(name)
    var file by remember { mutableStateOf<File?>(null) }
    var pdf by remember { mutableStateOf<ReadOnlyPdf?>(null) }
    var issue by remember { mutableStateOf<String?>(null) }
    var external by remember { mutableStateOf(false) }
    var enlarge by remember { mutableStateOf(false) }
    LaunchedEffect(resource) {
        if (type == Reader.NONE) return@LaunchedEffect
        try {
            val current = withContext(Dispatchers.IO) { resource.verifiedFile() }
            if (type == Reader.PDF) {
                pdf = withContext(Dispatchers.IO) { resource.openPdf() }
            }
            file = current
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            issue = if (type == Reader.PDF) "PDF 可能已加密、损坏或变化，可尝试其他阅读器。"
            else "文件已变化或暂时无法读取，请返回后重新打开。"
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd)) {
        val current = file
        when {
            type == Reader.NONE -> Text("暂不支持直接预览此格式。可保存到下载后，用合适的应用查看。")
            current == null && issue == null -> Text("正在读取文件…")
            current == null -> Unit
            type == Reader.PDF -> pdf?.let { ReadOnlyPdfReader(it) }
            type == Reader.IMAGE -> {
                MediaInlinePicture(current, null, onOpen = { enlarge = true }, contentDescription = "放大查看 $name")
                if (enlarge) MediaImageDetailDialog(current, null, onDismiss = { enlarge = false }, allowExport = false)
            }
            type == Reader.AUDIO -> InlineSpeechPlayer(current)
            type == Reader.VIDEO -> InlineVideoPlayer(null, current, { issue = "无法播放此视频，可以换用其他应用。" })
            else -> Text("此格式需要其他应用查看，不会修改原文件。")
        }
        issue?.let { Text(it, style = SyType.small13) }
        if (onOpenExternal != null && offersWorkspaceViewer(resource.expected.path)) {
            SyButton("用其他应用打开", onClick = { external = true },
                variant = SyButtonVariant.Outline, size = SyButtonSize.Small)
            if (external) SyDialog("使用其他应用查看？", onDismiss = { external = false }) {
                Text(name)
                Text("所选应用可以读取这份文件的内容。仅开放这个文件，不授予写入权限。")
                SyButton("选择应用", onClick = { external = false; onOpenExternal() })
                SyButton("取消", onClick = { external = false }, variant = SyButtonVariant.Ghost)
            }
        }
    }
}
