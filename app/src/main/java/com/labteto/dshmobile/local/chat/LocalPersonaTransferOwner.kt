package com.labteto.dshmobile.local.chat

import com.labteto.dshmobile.uicontract.ExportPersonaDocumentCommand
import com.labteto.dshmobile.uicontract.ImportPersonaDocumentCommand
import com.labteto.dshmobile.uicontract.PersonaTransferUiPort
import com.labteto.dshmobile.uicontract.UiPersonaExportReceipt
import com.labteto.dshmobile.uicontract.UiPersonaImportReceipt
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One transfer queue, using exactly the existing diary and gallery stores. No session binding. */
@Singleton
class LocalPersonaTransferOwner internal constructor(
    private val diary: ChatDiaryStore,
    private val gallery: ChatPersonaGalleryStore,
) : PersonaTransferUiPort {
    @Inject constructor(persistence: LocalChatPersistence) : this(persistence.diaryStore, persistence.galleryStore)

    private val transfers = Mutex()
    override val maxImportBytes: Int get() = MAX_PERSONA_TRANSFER_BYTES

    override suspend fun export(command: ExportPersonaDocumentCommand): UiPersonaExportReceipt = withContext(Dispatchers.IO) {
        try {
            transfers.withLock {
                val entries = diary.listForTransfer("gallery:" + command.galleryId)
                ensureActive()
                UiPersonaExportReceipt.Ready(gallery.exportPersonaDocument(command.galleryId, command.format, entries))
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { UiPersonaExportReceipt.Failed(failure.message) }
    }

    override suspend fun import(command: ImportPersonaDocumentCommand): UiPersonaImportReceipt = withContext(Dispatchers.IO) {
        try {
            transfers.withLock {
                val prepared = gallery.preparePersonaDocumentImport(command.bytes, command.fileName, command.mimeType)
                ensureActive()
                val entry = when (prepared) {
                    is PersonaGalleryPreparedImport.Share -> gallery.commitPersonaDocumentImport(prepared)
                    is PersonaGalleryPreparedImport.Archive -> diary.importForTransfer(
                        "gallery:" + prepared.entry.id, prepared.entry.persona.name, prepared.diaryEntries,
                    ) {
                        // Still inside the diary rollback window. Once started, the gallery write is atomic.
                        ensureActive()
                        gallery.commitPersonaDocumentImport(prepared)
                    }
                }
                UiPersonaImportReceipt.Imported(entry.id)
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { UiPersonaImportReceipt.Failed(failure.message) }
    }
}
