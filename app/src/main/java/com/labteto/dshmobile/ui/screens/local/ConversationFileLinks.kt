package com.labteto.dshmobile.ui.screens.local

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.labteto.dshmobile.local.presentation.LocalArtifactUiItem
import com.labteto.dshmobile.local.session.LocalConversationFiles
import com.labteto.dshmobile.ui.components.LocalFileOpener
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The production conversation owns link navigation. An old text span never borrows the next visit. */
@Composable
internal fun ConversationFileLinks(
    identity: UiSessionIdentity?,
    workspacePath: String,
    ownsFrame: (UiSessionIdentity?) -> Boolean,
    files: suspend (String) -> LocalConversationFiles,
    receipts: (String) -> List<LocalArtifactUiItem>,
    onOpen: (UiSessionIdentity, ConversationFileTarget) -> Unit,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val epoch = LocalSessionOverlayEpoch.current
    val resolver = remember(identity, workspacePath, epoch) {
        ConversationFileLink(identity?.sessionId.orEmpty(), workspacePath, files) {
            owner -> withContext(Dispatchers.IO) { receipts(owner) }
        }
    }
    DisposableEffect(resolver) { onDispose { resolver.retire() } }
    val open: ((String) -> Unit)? = remember(resolver) {
        var pending: Job? = null
        identity?.let { source ->
            fun denied(reason: String) = Toast.makeText(context, reason, Toast.LENGTH_SHORT).show()
            fun request(link: String) {
                if (!ownsFrame(source)) return
                pending?.cancel()
                pending = scope.launch {
                    try {
                        val target = resolver.resolve(link)
                        if (!ownsFrame(source)) return@launch
                        if (target == null) denied("文件已失效或不属于本次对话")
                        else onOpen(source, target)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        if (ownsFrame(source)) denied("读取失败，请稍后重试或查看本次对话文件")
                    }
                }
            }
            ::request
        }
    }
    CompositionLocalProvider(
        LocalFileOpener provides open,
        LocalAttachmentReaderOwner provides identity,
        content = content,
    )
}
