package com.labteto.dshmobile.ui.screens.local

import android.content.Context
import android.net.Uri
import com.labteto.dshmobile.observability.AppLog
import com.labteto.dshmobile.uicontract.UiPersonaGallerySaveReceipt
import com.labteto.dshmobile.uicontract.PersonaAuthoringUiPort
import com.labteto.dshmobile.uicontract.PersonaPortraitUiCommand
import com.labteto.dshmobile.uicontract.PersonaPortraitUiPort
import com.labteto.dshmobile.uicontract.UiPersonaAuthoringReceipt
import com.labteto.dshmobile.uicontract.UiPersonaInspectionReceipt
import com.labteto.dshmobile.uicontract.UiPersonaPortraitReceipt
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.chat.ChatCharacterState
import com.labteto.dshmobile.uicontract.UiPersonaSuggestion
import com.labteto.dshmobile.local.chat.PersonaGalleryEntry
import com.labteto.dshmobile.uicontract.UiPersonaInspection
import com.labteto.dshmobile.local.chat.PersonaPreset
import com.labteto.dshmobile.local.presentation.PersonaPresetCatalog
import com.labteto.dshmobile.local.chat.PersonaProfile
import com.labteto.dshmobile.local.chat.PersonaTransferDocument
import com.labteto.dshmobile.local.chat.PersonaTransferFormat
import com.labteto.dshmobile.local.presentation.galleryEntryHasUnsavedChanges
import com.labteto.dshmobile.local.presentation.isMeaningfulGalleryPersona
import com.labteto.dshmobile.local.presentation.samePersonaIdentity
import com.labteto.dshmobile.local.presentation.LocalChatUiFacade
import com.labteto.dshmobile.local.presentation.LocalUiRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Projects gallery state; authoring and portrait mutations belong to their Chat owners. */
internal class LocalPersonaGalleryUiController(
    private val runtime: LocalUiRuntime,
    private val chatUi: LocalChatUiFacade,
    private val authoring: PersonaAuthoringUiPort,
    private val portraits: PersonaPortraitUiPort,
    private val appContext: Context,
    private val scope: CoroutineScope,
) {
    private val state = runtime.state
    private val galleryRead = Mutex()
    private val _gallery = MutableStateFlow<List<PersonaGalleryEntry>>(emptyList())
    private val transfer = LocalPersonaTransferCoordinator(runtime, chatUi)
    val gallery: StateFlow<List<PersonaGalleryEntry>> = _gallery.asStateFlow()
    suspend fun galleryHistory(id: String, storyId: String, cursor: String?) = chatUi.galleryHistory(id, storyId, cursor)
    val personaPresets: List<PersonaPreset> = PersonaPresetCatalog.presets
    suspend fun configureChatPersona(profile: PersonaProfile): Result<Unit> = runSuspendResult {
        runtime.chat.configureChatPersona(profile).getOrThrow()
        refreshGalleryAfterCommit()
    }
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

suspend fun saveCurrentToGallery(
    notes: String,
    existingId: String? = null,
    existingStoryId: String? = null,
    forceNewStory: Boolean = false,
): Result<UiPersonaGallerySaveReceipt.Saved> = runSuspendResult {
    val identity = runtime.chat.snapshot().identity ?: error("当前会话不可用，请重试")
    when (val receipt = runtime.chat.save(com.labteto.dshmobile.uicontract.SavePersonaGalleryCommand(
        identity, notes, existingId, existingStoryId, forceNewStory))) {
        is com.labteto.dshmobile.uicontract.UiPersonaGallerySaveReceipt.Saved -> {
            notifyDeferred(receipt.sessionSync)
            refreshGalleryAfterCommit()
            receipt
        }
        com.labteto.dshmobile.uicontract.UiPersonaGallerySaveReceipt.Rejected -> error("会话已变化或正在使用，请重试")
        is com.labteto.dshmobile.uicontract.UiPersonaGallerySaveReceipt.Failed -> error(receipt.message ?: "保存失败")
    }
}

private suspend fun notifyDeferred(sync: com.labteto.dshmobile.uicontract.UiStorySessionSync, action: String = "已保存") {
    if (sync == com.labteto.dshmobile.uicontract.UiStorySessionSync.DEFERRED) {
        withContext(Dispatchers.Main) {
            android.widget.Toast.makeText(appContext, "$action，当前会话同步待处理", android.widget.Toast.LENGTH_LONG).show()
        }
    }
}

fun hasUnsavedCurrentPersona(): Boolean {
    val snapshot = state.value
    if (
        snapshot.loading ||
        snapshot.kernel.running ||
        snapshot.usageMode != LocalUsageMode.CHAT ||
        snapshot.chat.groupChat.enabled
    ) return false
    val persona = snapshot.chat.chatPersona
    if (!isMeaningfulGalleryPersona(persona)) return false

    val latestDialogueAt = snapshot.transcriptIndex.latestDialogueCreatedAt
    val suppressedThrough = snapshot.chat.gallerySaveSuppressedThrough
    val hasDialogueAfterSuppression =
        snapshot.transcriptIndex.hasDialogue && latestDialogueAt > suppressedThrough

    if (suppressedThrough > 0L && !hasDialogueAfterSuppression) return false

    val bound = snapshot.chat.galleryId?.let { id -> gallery.value.firstOrNull { it.id == id } }
    if (snapshot.chat.galleryId != null) {
        if (bound == null) return true
        val story = bound.story(snapshot.chat.galleryStoryId)
        val archivedThrough = story?.history
            ?.asReversed()
            ?.firstOrNull { message -> message.role == "user" || message.role == "assistant" }
            ?.createdAt
            ?: 0L
        val hasNewDialogue = hasDialogueAfterSuppression && latestDialogueAt > archivedThrough
        return hasNewDialogue || galleryEntryHasUnsavedChanges(
            entry = bound,
            storyId = snapshot.chat.galleryStoryId,
            persona = persona,
            history = emptyList(),
            chatState = snapshot.chat.chatState,
        )
    }

    if (hasDialogueAfterSuppression) return true
    return gallery.value.none { samePersonaIdentity(it.persona, persona) }
}

fun currentGalleryNeedsUpdate(): Boolean =
    !state.value.chat.groupChat.enabled && state.value.chat.galleryId != null

fun currentGalleryHasUnsavedChanges(): Boolean = hasUnsavedCurrentPersona()

fun selectGalleryPersonaForCurrentChat(id: String): Boolean {
    val snapshot = state.value
    if (
        snapshot.loading ||
        snapshot.kernel.running ||
        snapshot.usageMode != LocalUsageMode.CHAT ||
        snapshot.transcriptIndex.hasDialogue
    ) return false
    val entry = gallery.value.firstOrNull { it.id == id } ?: return false
    runtime.chat.selectChatPersona(entry.persona, galleryId = entry.id)
    return true
}

suspend fun createGalleryPersona(profile: PersonaProfile): Result<PersonaGalleryEntry> = runSuspendResult {
    check(!state.value.loading && !state.value.kernel.running) { "请在聊天空闲时新建人物" }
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
    // Preserve the old create-and-use flow for an empty one-to-one chat.
    // In an existing conversation or a group, creating a gallery card must not replace the cast.
    if (!state.value.chat.groupChat.enabled) selectGalleryPersonaForCurrentChat(entry.id)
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
    val identity = runtime.chat.snapshot().identity ?: error("请在聊天空闲时检查人物")
    check(state.value.modelState.configured) { "请先配置聊天模型" }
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
    val identity = runtime.chat.snapshot().identity
    when (val receipt = runtime.chat.submit(com.labteto.dshmobile.uicontract.PersonaStoryUiCommand.SaveDetails(identity, id, storyId, notes, storyStage))) {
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
): Result<PersonaTransferDocument> = runSuspendResult { transfer.export(id, format) }

internal suspend fun importGalleryPersona(
    bytes: ByteArray,
    fileName: String?,
    mimeType: String?,
): Result<PersonaGalleryEntry> = runSuspendResult {
    transfer.import(bytes, fileName, mimeType).also {
        refreshGalleryAfterCommit()
    }
}

suspend fun installPersonaPreset(id: String): Result<Unit> = runSuspendResult {
    finishAuthoring(authoring.installPreset(id))
}

suspend fun deleteGalleryEntry(id: String): Result<Unit> = runSuspendResult {
    val identity = runtime.chat.snapshot().identity
    when (val receipt = runtime.chat.delete(com.labteto.dshmobile.uicontract.DeletePersonaGalleryCommand(identity, id))) {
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
    val identity = runtime.chat.snapshot().identity
    when (val receipt = runtime.chat.submit(com.labteto.dshmobile.uicontract.PersonaStoryUiCommand.Delete(identity, id, storyId))) {
        is com.labteto.dshmobile.uicontract.UiPersonaStoryReceipt.Saved -> {
            notifyDeferred(receipt.sessionSync, "已删除")
            refreshGalleryAfterCommit()
        }
        com.labteto.dshmobile.uicontract.UiPersonaStoryReceipt.Missing -> error("图集故事已不存在")
        is com.labteto.dshmobile.uicontract.UiPersonaStoryReceipt.Failed -> error(receipt.message ?: "删除失败")
    }
}

suspend fun deleteGalleryHistoryMessage(
    id: String,
    storyId: String,
    messageKey: String,
): Result<Unit> = runSuspendResult {
    withContext(Dispatchers.IO) {
        check(chatUi.deleteHistoryMessage(id, storyId, messageKey)) { "gallery_archive_missing" }
        refreshGalleryAfterCommit()
    }
}

fun startFromGallery(
    id: String,
    storyId: String?,
    freshStory: Boolean,
): Boolean {
    val snapshot = state.value
    if (snapshot.loading || snapshot.kernel.running || snapshot.usageMode != LocalUsageMode.CHAT) return false
    val entry = gallery.value.firstOrNull { it.id == id } ?: return false
    return runtime.chat.startSessionFromGallery(
        entry = entry,
        storyId = storyId,
        freshStory = freshStory,
    )
}


}
