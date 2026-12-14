package com.labteto.dshmobile.ui.screens.local

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.labteto.dshmobile.uicontract.ImportUiAttachmentCommand
import com.labteto.dshmobile.uicontract.UiAttachmentReceipt
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal class LocalAttachmentSelection(
    val progress: LocalAttachmentProgress?,
    val open: (LocalAttachmentSource) -> Unit,
)

/** A launcher registration belongs to one saved operation, not to the latest selection callback.
 * The original binding is used at launch, after return, for every URI and when updating the draft. */
@Composable
internal fun rememberLocalAttachmentSelection(
    identity: UiSessionIdentity?,
    drafts: LocalSessionAttachmentDraftCache,
    storageReady: Boolean,
    importAttachment: suspend (ImportUiAttachmentCommand) -> UiAttachmentReceipt,
    onFeedback: (String?) -> Unit,
): LocalAttachmentSelection {
    val current by rememberUpdatedState(identity)
    val ready by rememberUpdatedState(storageReady)
    val scope = key(identity) { rememberCoroutineScope() }
    var progress by remember(identity) { mutableStateOf<LocalAttachmentProgress?>(null) }
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var importing by rememberSaveable { mutableStateOf<String?>(null) }
    val restoredImport = remember { importing }
    // An external selection can survive a rotation; an in-process stream cannot be replayed
    // without its grant. Keep accepted files, ask for reselection once, and never save the URIs.
    LaunchedEffect(identity, storageReady) {
        if (storageReady && identity != null && restoredImport != null && importing == restoredImport) {
            importing = null
            if (runCatching { Json.decodeFromString<LocalAttachmentRequest>(restoredImport).identity }.getOrNull() == identity) {
                onFeedback("附件导入已中断，已添加的附件仍保留。请重新选择其余附件")
            }
        }
    }
    val token = pending
    if (token != null) key(token) {
        val request = remember(token) { Json.decodeFromString<LocalAttachmentRequest>(token) }
        fun matches() = pending == token && current == request.identity
        fun close(failed: Boolean) {
            if (pending != token) return
            pending = null
            if (failed && current == request.identity) {
                onFeedback(if (request.source == LocalAttachmentSource.CAMERA) "拍照失败，请重试" else "无法选择附件，请重试")
            }
        }
        fun accept(uris: List<String>, release: () -> Unit) {
            if (!matches() || uris.isEmpty()) {
                release()
                close(false)
                return
            }
            pending = null
            importing = token
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    snapshotFlow { ready }.first { it }
                    val failure = request.importInto(drafts, uris, { current }, importAttachment) { progress = it }
                    if (current == request.identity && importing == token) onFeedback(failure)
                } finally {
                    release()
                    if (importing == token) importing = null
                    progress = null
                }
            }
        }
        if (request.identity != identity) {
            LaunchedEffect(token, identity) { close(false) }
        }
        if (request.source == LocalAttachmentSource.CAMERA) {
            LocalCameraCapture(request, ::matches, { uri, release -> accept(listOf(uri), release) }, ::close)
        } else if (identity == request.identity) {
            var issued by rememberSaveable { mutableStateOf(false) }
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
                accept(uris.map { it.toString() }) {}
            }
            LaunchedEffect(token) {
                if (!issued && matches()) {
                    issued = true
                    try {
                        picker.launch(arrayOf(if (request.source == LocalAttachmentSource.IMAGES) "image/*" else "*/*"))
                    } catch (_: Exception) {
                        close(true)
                    }
                }
            }
        }
    }
    return LocalAttachmentSelection(progress) { source ->
        if (identity != null && current == identity && pending == null && importing == null) {
            onFeedback(null)
            pending = Json.encodeToString(LocalAttachmentRequest(identity, source))
        }
    }
}
