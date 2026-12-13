package com.labteto.dshmobile.local.chat

import javax.inject.Inject
import javax.inject.Singleton
import com.labteto.dshmobile.uicontract.PersonaStoryUiPort
import com.labteto.dshmobile.uicontract.PersonaGalleryDeletionUiPort
import com.labteto.dshmobile.uicontract.UiStorySessionSync
import com.labteto.dshmobile.uicontract.DeletePersonaGalleryCommand
import com.labteto.dshmobile.uicontract.UiPersonaGalleryDeletionReceipt
import com.labteto.dshmobile.uicontract.PersonaStoryUiCommand
import com.labteto.dshmobile.uicontract.UiPersonaStoryReceipt
import kotlinx.coroutines.CancellationException

/**
 * Archive operations only. A gallery or diary edit has no live conversation to rebind or restart.
 * Historical events and transcript identities are not rewritten when an archive entry changes.
 */
@Singleton
class LocalPersonaArchiveOwner @Inject internal constructor(
    private val persistence: LocalChatPersistence,
    private val gallery: ChatPersonaGalleryStore,
) : PersonaStoryUiPort, PersonaGalleryDeletionUiPort {
    override suspend fun delete(command: DeletePersonaGalleryCommand): UiPersonaGalleryDeletionReceipt =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val deleted = gallery.deleteEntryForUi(command.galleryId) ?: return@withContext UiPersonaGalleryDeletionReceipt.Missing
                val portraitWarning = try { gallery.cleanupDeletedPortrait(deleted.portraitPath); null }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { failure.message ?: "旧立绘清理未完成" }
                UiPersonaGalleryDeletionReceipt.Deleted(UiStorySessionSync.NOT_BOUND, portraitWarning)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { UiPersonaGalleryDeletionReceipt.Failed(failure.message) }
        }

    override suspend fun submit(command: PersonaStoryUiCommand): UiPersonaStoryReceipt =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val changed = when (command) {
                    is PersonaStoryUiCommand.SaveDetails -> gallery.updateStoryDetails(command.galleryId, command.storyId, command.notes, command.storyStage)
                    is PersonaStoryUiCommand.Delete -> gallery.deleteStory(command.galleryId, command.storyId)
                }
                if (!changed) return@withContext UiPersonaStoryReceipt.Missing
                UiPersonaStoryReceipt.Saved(UiStorySessionSync.NOT_BOUND)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { UiPersonaStoryReceipt.Failed(failure.message) }
        }

    internal fun diaryEntries(subjectKey: String, limit: Int = MAX_CHAT_DIARY_ENTRIES) = persistence.diaryStore.listActive(subjectKey, limit)
    internal fun correctDiaryEntry(subjectKey: String, id: String, revision: Long, correction: ChatDiaryDelta): Boolean =
        persistence.diaryStore.correctEntry(subjectKey, id, revision, correction)

    internal fun deactivateDiaryEntry(subjectKey: String, id: String, revision: Long): Boolean =
        persistence.diaryStore.deactivateEntry(subjectKey, id, revision)

    internal fun diaryEntriesForTransfer(subjectKey: String) = persistence.diaryStore.listForTransfer(subjectKey)
    internal fun <T> importDiaryEntriesForTransfer(subjectKey: String, personaName: String, entries: List<ChatDiaryEntry>, commit: () -> T): T = persistence.diaryStore.importForTransfer(subjectKey, personaName, entries, commit)
}
