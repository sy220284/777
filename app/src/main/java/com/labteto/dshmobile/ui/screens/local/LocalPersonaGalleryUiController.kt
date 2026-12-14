package com.labteto.dshmobile.ui.screens.local

import android.content.Context
import android.net.Uri
import com.labteto.dshmobile.observability.AppLog
import com.labteto.dshmobile.uicontract.ExportPersonaDocumentCommand
import com.labteto.dshmobile.uicontract.ImportPersonaDocumentCommand
import com.labteto.dshmobile.uicontract.PersonaTransferUiPort
import com.labteto.dshmobile.uicontract.UiPersonaExportReceipt
import com.labteto.dshmobile.uicontract.UiPersonaImportReceipt
import com.labteto.dshmobile.uicontract.PersonaAuthoringUiPort
import com.labteto.dshmobile.uicontract.PersonaPortraitUiCommand
import com.labteto.dshmobile.uicontract.PersonaPortraitUiPort
import com.labteto.dshmobile.uicontract.UiPersonaAuthoringReceipt
import com.labteto.dshmobile.uicontract.UiPersonaInspectionReceipt
import com.labteto.dshmobile.uicontract.UiPersonaPortraitReceipt
import com.labteto.dshmobile.local.chat.ChatCharacterState
import com.labteto.dshmobile.uicontract.UiPersonaSuggestion
import com.labteto.dshmobile.local.chat.PersonaGalleryEntry
import com.labteto.dshmobile.uicontract.UiPersonaInspection
import com.labteto.dshmobile.local.chat.PersonaPreset
import com.labteto.dshmobile.local.presentation.PersonaPresetCatalog
import com.labteto.dshmobile.local.chat.PersonaProfile
import com.labteto.dshmobile.local.chat.PersonaTransferDocument
import com.labteto.dshmobile.local.chat.PersonaTransferFormat
import com.labteto.dshmobile.local.presentation.isMeaningfulGalleryPersona
import com.labteto.dshmobile.local.presentation.LocalChatUiFacade
import com.labteto.dshmobile.local.presentation.LocalUiRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The gallery owns its own edits and never binds a live conversation. */
internal class LocalPersonaGalleryUiController(
    private val runtime: LocalUiRuntime,
    private val chatUi: LocalChatUiFacade,
    private val authoring: PersonaAuthoringUiPort,
    private val identitySnapshot: () -> com.labteto.dshmobile.uicontract.UiSessionIdentity?,
    private val portraits: PersonaPortraitUiPort,
    private val transfer: PersonaTransferUiPort,
    private val appContext: Context,
    private val scope: CoroutineScope,
) {
    private val state = runtime.state
    private val galleryRead = Mutex()
    private val _gallery = MutableStateFlow<List<PersonaGalleryEntry>>(emptyList())
    val gallery: StateFlow<List<PersonaGalleryEntry>> = _gallery.asStateFlow()
    suspend fun galleryHistory(id: String, storyId: String, cursor: String?) = chatUi.galleryHistory(id, storyId, cursor)
    val personaPresets: List<PersonaPreset> = PersonaPresetCatalog.presets
    init {
        scope.launch(Dispatchers.IO) {
            reloadGallery().onFailure { AppLog.failure("PersonaGallery", "initial_gallery_read", it) }
        }
    }

/** A read failure is retryable without replaying the preceding write. */
suspend fun reloadGallery(): Result<Unit> = runSuspendResult {
    galleryRead.withLock {
        _gallery.value = withContext(Dispatchers.IO) { chatUi.galleryEntries() }
    }
}

private suspend fun refreshGalleryAfterCommit() {
    reloadGallery().onFailure { error ->
        AppLog.failure("PersonaGallery", "refresh_after_commit", error)
        withContext(Dispatchers.Main) {
            android.widget.Toast.makeText(appContext,
                "操作已完成，图集列表刷新失败；请点击重新读取图集，无需重复操作",
                android.widget.Toast.LENGTH_LONG).show()
        }
    }
}

private suspend fun notifyDeferred(sync: com.labteto.dshmobile.uicontract.UiStorySessionSync, action: String = "已保存") {
    if (sync == com.labteto.dshmobile.uicontract.UiStorySessionSync.DEFERRED) {
        withContext(Dispatchers.Main) {
            android.widget.Toast.makeText(appContext, "$action，当前会话同步待处理", android.widget.Toast.LENGTH_LONG).show()
        }
    }
}

suspend fun createGalleryPersona(profile: PersonaProfile): Result<PersonaGalleryEntry> = runSuspendResult {
    require(isMeaningfulGalleryPersona(profile)) { "请填写人物名称和至少一项人物设定" }
    val entry = withContext(Dispatchers.IO) {
        chatUi.saveGallery(
            persona = profile,
            sourceSessionId = "",
            history = emptyList(),
            chatState = ChatCharacterState(),
            notes = "",
        ).entry.also { refreshGalleryAfterCommit() }
    }
    entry
}
suspend fun autoFillNewPersona(current: PersonaProfile, description: String): Result<PersonaProfile> = runSuspendResult {
    val snapshot = state.value
    check(!snapshot.loading && !snapshot.kernel.running && snapshot.modelState.configured) { "请先配置模型并等待当前回复结束" }
    chatUi.autoFillPersona(
        model = snapshot.modelState.model, baseUrl = snapshot.modelState.baseUrl,
        profileId = snapshot.modelState.modelSelection.activeProfileId,
        current = current,
        recentMessages = emptyList(),
        description = description,
    )
}

suspend fun inspectGalleryPersona(id: String, storyId: String?): Result<UiPersonaInspection> = runSuspendResult {
    val identity = identitySnapshot() ?: error("请在会话空闲时检查人物")
    check(state.value.modelState.configured) { "请先配置模型" }
    when (val receipt = authoring.inspect(identity, id, storyId)) {
        is UiPersonaInspectionReceipt.Inspected -> receipt.inspection
        UiPersonaInspectionReceipt.Rejected -> error("会话或人物已变化，请重新检查")
        is UiPersonaInspectionReceipt.Failed -> error(receipt.message ?: "检查人物失败")
    }
}

private suspend fun finishAuthoring(receipt: UiPersonaAuthoringReceipt) {
    when (receipt) {
        is UiPersonaAuthoringReceipt.Saved -> refreshGalleryAfterCommit()
        is UiPersonaAuthoringReceipt.Rejected -> {
            reloadGallery()
            error("人物已变化，请重新检查后再保存")
        }
        is UiPersonaAuthoringReceipt.Failed -> error(receipt.message ?: "人物保存失败")
        else -> error("未收到人物保存结果，请重新读取图集")
    }
}

suspend fun applyGallerySuggestions(
    id: String,
    revision: Long,
    suggestions: List<UiPersonaSuggestion>,
): Result<Unit> = runSuspendResult {
    // Only mutate the inspected archive revision, never a newly active conversation.
    finishAuthoring(authoring.applySuggestions(id, revision, suggestions))
}

suspend fun setGalleryPortrait(id: String, uri: Uri): Result<Unit> =
    changePortrait(PersonaPortraitUiCommand.Import(id, uri.toString()))

suspend fun removeGalleryPortrait(id: String): Result<Unit> =
    changePortrait(PersonaPortraitUiCommand.Remove(id))

private suspend fun changePortrait(command: PersonaPortraitUiCommand): Result<Unit> = runSuspendResult {
    when (val receipt = portraits.submit(command)) {
        is UiPersonaPortraitReceipt.Updated -> {
            refreshGalleryAfterCommit()
            receipt.cleanupWarning?.let { warning ->
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(appContext, warning, android.widget.Toast.LENGTH_LONG).show()
                }
            }
            Unit
        }
        UiPersonaPortraitReceipt.Missing -> error("图集条目已不存在")
        is UiPersonaPortraitReceipt.Failed -> {
            reloadGallery()
            error(receipt.message ?: "人物形象图保存失败，请刷新后再试")
        }
    }
}

suspend fun editGalleryStoryDetails(id: String, storyId: String, notes: String, storyStage: String): Result<Unit> = runSuspendResult {
    val identity = null
    when (val receipt = runtime.archive.submit(com.labteto.dshmobile.uicontract.PersonaStoryUiCommand.SaveDetails(identity, id, storyId, notes, storyStage))) {
        is com.labteto.dshmobile.uicontract.UiPersonaStoryReceipt.Saved -> {
            notifyDeferred(receipt.sessionSync)
            refreshGalleryAfterCommit()
        }
        com.labteto.dshmobile.uicontract.UiPersonaStoryReceipt.Missing -> error("图集故事已不存在")
        is com.labteto.dshmobile.uicontract.UiPersonaStoryReceipt.Failed -> error(receipt.message ?: "保存失败")
    }
}

suspend fun renameGalleryStory(id: String, storyId: String, title: String): Result<Unit> = runSuspendResult {
    withContext(Dispatchers.IO) {
        check(chatUi.renameStory(id, storyId, title)) { "图集故事已不存在" }
        refreshGalleryAfterCommit()
    }
}

internal suspend fun exportGalleryPersona(
    id: String,
    format: PersonaTransferFormat,
): Result<PersonaTransferDocument> = runSuspendResult {
    when (val receipt = transfer.export(ExportPersonaDocumentCommand(id, format))) {
        is UiPersonaExportReceipt.Ready -> receipt.document
        is UiPersonaExportReceipt.Failed -> error(receipt.message ?: "导出人物档案失败")
    }
}

internal suspend fun importGalleryPersona(
    bytes: ByteArray,
    fileName: String?,
    mimeType: String?,
): Result<String> = transfer.importGalleryDocument(ImportPersonaDocumentCommand(bytes, fileName, mimeType)) { committed ->
    if (committed) refreshGalleryAfterCommit() else reloadGallery()
}

suspend fun installPersonaPreset(id: String): Result<Unit> = runSuspendResult {
    finishAuthoring(authoring.installPreset(id))
}

suspend fun deleteGalleryEntry(id: String): Result<Unit> = runSuspendResult {
    val identity = null
    when (val receipt = runtime.archive.delete(com.labteto.dshmobile.uicontract.DeletePersonaGalleryCommand(identity, id))) {
        is com.labteto.dshmobile.uicontract.UiPersonaGalleryDeletionReceipt.Deleted -> {
            notifyDeferred(receipt.sessionSync, "已删除")
            refreshGalleryAfterCommit()
            receipt.portraitCleanupWarning?.let { warning -> withContext(Dispatchers.Main) { android.widget.Toast.makeText(appContext, warning, android.widget.Toast.LENGTH_LONG).show() } }
        }
        com.labteto.dshmobile.uicontract.UiPersonaGalleryDeletionReceipt.Missing -> error("图集条目已不存在")
        is com.labteto.dshmobile.uicontract.UiPersonaGalleryDeletionReceipt.Failed -> error(receipt.message ?: "删除失败")
    }
}

suspend fun deleteGalleryStory(id: String, storyId: String): Result<Unit> = runSuspendResult {
    val identity = null
    when (val receipt = runtime.archive.submit(com.labteto.dshmobile.uicontract.PersonaStoryUiCommand.Delete(identity, id, storyId))) {
        is com.labteto.dshmobile.uicontract.UiPersonaStoryReceipt.Saved -> {
            notifyDeferred(receipt.sessionSync, "已删除")
            refreshGalleryAfterCommit()
        }
        com.labteto.dshmobile.uicontract.UiPersonaStoryReceipt.Missing -> error("图集故事已不存在")
        is com.labteto.dshmobile.uicontract.UiPersonaStoryReceipt.Failed -> error(receipt.message ?: "删除失败")
    }
}

}

/** Map one receipt to one read. Never resubmit a transfer to recover a failed gallery refresh.
 * If cancellation crosses an atomic file commit, reconcile the list without selecting an entry. */
internal suspend fun PersonaTransferUiPort.importGalleryDocument(
    command: ImportPersonaDocumentCommand,
    refresh: suspend (committed: Boolean) -> Unit,
): Result<String> = runSuspendResult {
    val receipt = try {
        import(command)
    } catch (cancelled: CancellationException) {
        withContext(NonCancellable) { refresh(false) }
        throw cancelled
    }
    withContext(NonCancellable) { refresh(receipt is UiPersonaImportReceipt.Imported) }
    when (receipt) {
        is UiPersonaImportReceipt.Imported -> receipt.galleryId
        is UiPersonaImportReceipt.Failed -> error(receipt.message ?: "导入人物档案失败，请先刷新图集")
    }
}
