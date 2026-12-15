package com.labteto.dshmobile.ui.screens.local

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.local.model.LocalMediaOffer
import com.labteto.dshmobile.local.presentation.RecordingConsent
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import com.shenyan.designsystem.foundation.LocalSyColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Selection reads local display metadata only. No byte stream or provider call before confirmation. */
private suspend fun recordingLabel(resolver: ContentResolver, uri: Uri): String = withContext(Dispatchers.IO) {
    val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
    resolver.query(uri, columns, null, null, null)?.use { cursor ->
        if (!cursor.moveToFirst()) return@use null
        val title = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        val size = cursor.getColumnIndex(OpenableColumns.SIZE)
        val name = if (title >= 0) cursor.getString(title) else null
        val bytes = if (size >= 0 && !cursor.isNull(size)) cursor.getLong(size) else null
        name?.filterNot(Char::isISOControl)?.takeIf { it.isNotBlank() }?.let {
            it + (bytes?.takeIf { n -> n >= 0 }?.let { n -> " · " + localAttachmentDisplaySize(n) } ?: "")
        }
    } ?: error("无法读取录音信息，请重新选择")
}

/** A live owner lookup is required at admission, not merely the last displayed Compose frame. */
internal val LocalResourceOwner = androidx.compose.runtime.staticCompositionLocalOf<() -> UiSessionIdentity?> {
    { null }
}

/** A replacement account, message, session visit or file gets its own activity-result registration. */
@Composable
internal fun RecordingUploadPanel(
    owner: UiSessionIdentity,
    offer: LocalMediaOffer,
    message: String?,
    revision: String?,
    enabled: Boolean,
    prepare: suspend () -> RecordingConsent,
    upload: suspend (RecordingConsent, Uri) -> Unit,
    onBusy: (Boolean) -> Unit,
    onAccepted: () -> Unit,
) = key(owner, offer, message, revision, LocalSessionOverlayEpoch.current) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var ticket by remember { mutableStateOf<RecordingConsent?>(null) }
    var preparing by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val current = ticket
    if (current == null) {
        SyButton(if (preparing) "正在核对账户…" else "选择录音", enabled = enabled && !preparing,
            modifier = Modifier.fillMaxWidth(), onClick = {
                if (!preparing && ticket == null) {
                    preparing = true
                    failure = null
                    scope.launch {
                        try { ticket = prepare() }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { failure = "创作账户暂不可用，请重新选择账户" }
                        finally { preparing = false }
                    }
                }
            })
    } else key(current) {
        var uri by remember { mutableStateOf<Uri?>(null) }
        var label by remember { mutableStateOf<String?>(null) }
        var uploading by remember { mutableStateOf(false) }
        DisposableEffect(current) {
            onDispose {
                current.retire()
                if (uploading) onBusy(false)
            }
        }
        fun clear() {
            current.retire()
            if (ticket === current) ticket = null
        }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { selected ->
            if (ticket === current && uri == null) {
                if (selected != null && current.select(selected.toString())) uri = selected
                else clear()
            }
        }
        LaunchedEffect(current) {
            try { picker.launch(arrayOf("audio/*")) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { clear(); failure = "无法打开系统文件选择器，请重试" }
        }
        val picked = uri
        if (picked != null) {
            LaunchedEffect(picked) {
                try { label = recordingLabel(context.contentResolver, picked) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { clear(); failure = "录音信息不可用，请重新选择文件" }
            }
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label ?: "正在读取录音信息…")
                Text("将上传至 " + offer.provider.name + " · " + offer.label)
                Text("创作账户：" + (offer.profile.displayName?.takeIf(String::isNotBlank) ?: offer.profile.model))
                Text("音频会发送到服务商，可能计费。转写结果仅放入会话，不自动发送。")
                if (label != null) SyButton(if (uploading) "正在提交…" else "上传并转写",
                    modifier = Modifier.fillMaxWidth(), enabled = enabled && !uploading, onClick = {
                        if (!uploading && ticket === current &&
                            current.confirm(owner, offer, message, revision, picked.toString())) {
                            uploading = true
                            onBusy(true)
                            scope.launch {
                                try {
                                    upload(current, picked)
                                    if (ticket === current) onAccepted()
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    failure = "未能确认提交，请先核对会话记录和原账户。应用不会自动重试。"
                                } finally {
                                    uploading = false
                                    onBusy(false)
                                    clear()
                                }
                            }
                        }
                    })
                SyButton("取消", enabled = !uploading, variant = SyButtonVariant.Ghost,
                    onClick = { if (!uploading) clear() })
            }
        }
    }
    failure?.let { Text(it, color = LocalSyColors.current.dangerInk) }
}
