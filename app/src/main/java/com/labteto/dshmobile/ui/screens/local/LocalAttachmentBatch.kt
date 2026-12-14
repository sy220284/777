package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.uicontract.ImportUiAttachmentCommand
import com.labteto.dshmobile.uicontract.UiAttachmentReceipt
import com.labteto.dshmobile.uicontract.UiCommandRejection
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.supervisorScope
import kotlinx.serialization.Serializable

@Serializable
internal enum class LocalAttachmentSource { IMAGES, FILES, CAMERA }

/** Saved across platform recreation. Never save a picker URI, provider grant or camera path. */
@Serializable
internal data class LocalAttachmentRequest(
    val identity: UiSessionIdentity,
    val source: LocalAttachmentSource,
    val id: String = UUID.randomUUID().toString(),
)

internal data class LocalAttachmentProgress(val index: Int, val count: Int, val cancel: () -> Unit)

/** The callback closes over one child only. Cancelling it neither clears prior items nor redirects
 * the next one. Parent cancellation (navigation/disposal) always terminates the entire batch. */
internal suspend fun LocalAttachmentRequest.importInto(
    drafts: LocalSessionAttachmentDraftCache,
    uris: List<String>,
    current: () -> UiSessionIdentity?,
    import: suspend (ImportUiAttachmentCommand) -> UiAttachmentReceipt,
    onProgress: (LocalAttachmentProgress) -> Unit,
): String? = supervisorScope {
    val unique = uris.distinct()
    var failed = 0
    var firstError: String? = null
    fun recordFailure(message: String, count: Int = 1) {
        failed += count
        if (firstError == null) firstError = message
    }
    val limit = "最多可添加 $MAX_LOCAL_IMAGE_SELECTION 张图片"
    for ((index, uri) in unique.withIndex()) {
        currentCoroutineContext().ensureActive()
        if (current() != identity) return@supervisorScope null
        if (source != LocalAttachmentSource.FILES &&
            drafts.forSession(identity.sessionId).count { it.mediaType.startsWith("image/") } >= MAX_LOCAL_IMAGE_SELECTION
        ) {
            recordFailure(limit, unique.size - index)
            break
        }
        var skipped = false
        val item = async(start = CoroutineStart.LAZY) {
            if (current() != identity) null else import(ImportUiAttachmentCommand(identity, uri))
        }
        onProgress(LocalAttachmentProgress(index + 1, unique.size) {
            if (!item.isCompleted) {
                skipped = true
                item.cancel()
            }
        })
        val receipt = try {
            item.await()
        } catch (cancelled: CancellationException) {
            currentCoroutineContext().ensureActive()
            if (!skipped) throw cancelled
            continue
        } catch (_: Exception) {
            // Provider errors may contain private paths. Only show our own user-facing wording.
            UiAttachmentReceipt.Failed(null)
        }
        currentCoroutineContext().ensureActive()
        if (current() != identity || receipt == null) return@supervisorScope null
        when (receipt) {
            is UiAttachmentReceipt.Imported -> when (drafts.appendImported(identity, receipt, current)) {
                null -> return@supervisorScope null
                LocalComposerAttachmentDecision.IMAGE_LIMIT -> recordFailure(limit)
                LocalComposerAttachmentDecision.ACCEPT, LocalComposerAttachmentDecision.DUPLICATE -> Unit
            }
            is UiAttachmentReceipt.Rejected -> when (receipt.reason) {
                UiCommandRejection.STALE_IDENTITY, UiCommandRejection.SESSION_TRANSITION ->
                    return@supervisorScope "会话已变更，请重新选择附件"
                else -> recordFailure("不支持此附件，请重新选择")
            }
            UiAttachmentReceipt.GrantRevoked -> recordFailure("文件访问权限已失效，请重新选择附件")
            is UiAttachmentReceipt.Failed -> recordFailure("无法读取附件，请重新选择")
        }
    }
    if (current() != identity || failed == 0) null else "有 $failed 个附件未能添加：$firstError"
}
