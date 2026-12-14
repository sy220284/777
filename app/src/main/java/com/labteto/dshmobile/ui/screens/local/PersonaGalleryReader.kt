package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.chat.PersonaGalleryEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal enum class GalleryReadStatus { LOADING, READY, FAILED }

internal data class PersonaGalleryUiState(
    val entries: List<PersonaGalleryEntry> = emptyList(),
    val status: GalleryReadStatus = GalleryReadStatus.LOADING,
    // copy(status = ...) retains the last good snapshot, including a confirmed empty list.
    // It is safe to keep an open editor mounted, not to claim that a pending read is empty.
    val hasSnapshot: Boolean = status == GalleryReadStatus.READY || entries.isNotEmpty(),
) {
    // Only a successful read can establish that the library is empty. The overview also
    // reconciles saved order and pins, so mounting it with a placeholder would erase them.
    val hasContentOrConfirmedEmpty: Boolean
        get() = entries.isNotEmpty() || status == GalleryReadStatus.READY
}

/** One ordered read projection shared by the gallery, diary and sidebar search.
 * Retry never resubmits the edit that triggered a refresh.
 */
internal class PersonaGalleryReader(private val read: suspend () -> List<PersonaGalleryEntry>) {
    private val mutex = Mutex()
    private val snapshot = MutableStateFlow(PersonaGalleryUiState())
    val state = snapshot.asStateFlow()

    suspend fun reload(): Result<Unit> = mutex.withLock {
        val previous = snapshot.value
        snapshot.value = previous.copy(status = GalleryReadStatus.LOADING)
        try {
            val entries = read()
            currentCoroutineContext().ensureActive()
            snapshot.value = PersonaGalleryUiState(entries, GalleryReadStatus.READY)
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            snapshot.value = previous
            throw cancelled
        } catch (error: Exception) {
            snapshot.value = previous.copy(status = GalleryReadStatus.FAILED)
            Result.failure(error)
        }
    }
}
