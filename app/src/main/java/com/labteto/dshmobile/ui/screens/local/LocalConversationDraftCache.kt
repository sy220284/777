package com.labteto.dshmobile.ui.screens.local

import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import com.labteto.dshmobile.local.attachment.LocalImportedAttachment
import com.labteto.dshmobile.local.presentation.LocalConversationSurfaceState
import com.labteto.dshmobile.local.session.LocalSessionDraftKeys
import com.labteto.dshmobile.local.session.LocalSessionDraftKeys.FILES_PREFIX
import com.labteto.dshmobile.local.session.LocalSessionDraftKeys.TEXT_PREFIX
import com.labteto.dshmobile.uicontract.UiAttachmentReceipt
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

/** A late composer callback must not recreate a draft after session cleanup. */
private fun SharedPreferences.writeDraft(sessionId: String, prefix: String, value: String?) {
    if (sessionId.isBlank()) return
    synchronized(LocalSessionDraftKeys) {
        if (LocalSessionDraftKeys.isDeleted(sessionId)) return
        val edit = edit()
        if (value == null) edit.remove(prefix + sessionId) else edit.putString(prefix + sessionId, value)
        edit.apply()
    }
}

/**
 * Per-session drafts are stored in the app's private SharedPreferences, not in a
 * twelve-item UI LRU or a potentially oversized saved-instance-state Bundle.
 * Saved state remains a migration path for drafts opened before this storage existed.
 */
internal class LocalSessionDraftCache {
    private val values = mutableStateMapOf<String, String>()
    private var preferences: SharedPreferences? = null

    operator fun get(sessionId: String): String? =
        if (LocalSessionDraftKeys.isDeleted(sessionId)) null else values[sessionId]

    fun attach(store: SharedPreferences) {
        if (preferences === store) return
        val pending = values.toMap()
        store.all.forEach { (key, raw) ->
            if (key.startsWith(TEXT_PREFIX) && raw is String) {
                val id = key.removePrefix(TEXT_PREFIX)
                if (id.isNotBlank() && id !in pending && raw.isNotBlank()) values[id] = raw
            }
        }
        preferences = store
        pending.forEach { (id, text) -> store.writeDraft(id, TEXT_PREFIX, text) }
    }

    /** HOME can be rebuilt with an empty saved state. Read the durable draft before prepending
     * a task/tool prompt, even if this is the very first frame of the returning surface. */
    fun attachAndApplyHandoff(store: SharedPreferences, sessionId: String, handoff: List<String>): Boolean {
        attach(store)
        if (sessionId.isBlank() || handoff.size != 2 || handoff[0] != sessionId || handoff[1].isBlank()) return false
        if (LocalSessionDraftKeys.isDeleted(sessionId)) return false
        val previous = this[sessionId]
        putLocalDraft(sessionId, if (previous == null) handoff[1] else handoff[1] + "\n\n" + previous)
        return true
    }

    /** Read the latest text at tap time, including a not-yet-mounted editor's disk draft. */
    fun appendSuggestion(store: SharedPreferences, sessionId: String, suggestion: String): SuggestionEdit? {
        attach(store)
        if (sessionId.isBlank() || suggestion.isBlank() || LocalSessionDraftKeys.isDeleted(sessionId)) return null
        val original = this[sessionId].orEmpty()
        val updated = if (original.isEmpty()) suggestion else original + "\n\n" + suggestion
        putLocalDraft(sessionId, updated)
        return SuggestionEdit(sessionId, original, updated)
    }

    data class SuggestionEdit(val sessionId: String, val original: String, val updated: String)

    fun undoSuggestion(edit: SuggestionEdit) {
        if (this[edit.sessionId] == edit.updated) putLocalDraft(edit.sessionId, edit.original)
    }

    fun putLocalDraft(sessionId: String, value: String) {
        val text = value.takeIf(String::isNotBlank)
        if (text == null) values.remove(sessionId) else values[sessionId] = text
        preferences?.writeDraft(sessionId, TEXT_PREFIX, text)
    }

    // After persistent storage attaches, keep large drafts out of Android's Bundle.
    fun save(): List<String> = if (preferences != null) emptyList() else
        values.entries.flatMap { (id, text) -> listOf(id, text) }

    companion object {
        fun restore(saved: List<String>): LocalSessionDraftCache =
            LocalSessionDraftCache().apply {
                saved.chunked(2).forEach { pair ->
                    if (pair.size == 2) putLocalDraft(pair[0], pair[1])
                }
            }
    }
}

/** The click can outlive the rendered error or race a keystroke before recomposition. */
internal fun LocalConversationSurfaceState.restorableText(
    current: LocalConversationSurfaceState,
    draft: String,
    hasAttachments: Boolean,
): String? {
    val offered = failedRequest ?: return null
    val identity = composerIdentity ?: return null
    if (identity.sessionId != sessionId || identity != current.composerIdentity || sessionId != current.sessionId ||
        offered.sessionId != sessionId || offered != current.failedRequest || offered.terminal.content != current.error ||
        current.running || current.loading || draft.isNotEmpty() || hasAttachments ||
        LocalSessionDraftKeys.isDeleted(sessionId)) return null
    return offered.source.content.takeIf { it.isNotBlank() }
}

/** Session-scoped references. File contents remain in the existing local attachment store. */
internal class LocalSessionAttachmentDraftCache {
    private val values = mutableStateMapOf<String, SnapshotStateList<LocalImportedAttachment>>()
    private var preferences: SharedPreferences? = null

    fun attach(store: SharedPreferences) {
        if (preferences === store) return
        // Composition obtains a list before LaunchedEffect attaches storage. The empty
        // placeholder is a read, not a request to delete the persisted draft. Nonempty
        // legacy saved-state drafts still take priority and migrate to preferences.
        val pending = values.filterValues { it.isNotEmpty() }
        store.all.forEach { (key, raw) ->
            if (key.startsWith(FILES_PREFIX) && raw is String) {
                val id = key.removePrefix(FILES_PREFIX)
                if (id.isNotBlank() && id !in pending) {
                    decodeValid(raw).takeIf { it.isNotEmpty() }?.let { files ->
                        // Keep the reference already held by the composer and snapshotFlow.
                        forSession(id).addAll(files)
                    }
                }
            }
        }
        preferences = store
        pending.keys.forEach(::persistSession)
    }

    fun forSession(sessionId: String): SnapshotStateList<LocalImportedAttachment> =
        if (LocalSessionDraftKeys.isDeleted(sessionId)) mutableStateListOf()
        else values.getOrPut(sessionId) { mutableStateListOf() }

    /** Publish on the main thread before yielding. The active-list observer can already be gone
     * when a navigation arrives, so every accepted item persists against the launching ID here. */
    fun appendImported(
        origin: UiSessionIdentity,
        receipt: UiAttachmentReceipt.Imported,
        current: () -> UiSessionIdentity?,
    ): LocalComposerAttachmentDecision? = synchronized(LocalSessionDraftKeys) {
        if (origin != receipt.identity || current() != origin || LocalSessionDraftKeys.isDeleted(origin.sessionId)) {
            return@synchronized null
        }
        val files = forSession(origin.sessionId)
        val file = receipt.attachment
        if (files.any { it.relativePath == file.relativePath }) {
            return@synchronized LocalComposerAttachmentDecision.DUPLICATE
        }
        val decision = localComposerAttachmentDecision(files, file)
        if (decision == LocalComposerAttachmentDecision.ACCEPT) {
            files.add(file)
            persistSession(origin.sessionId)
        }
        decision
    }

    /** Called from snapshotFlow for the current session after actual attachment mutations. */
    fun persistSession(sessionId: String) {
        if (sessionId.isBlank()) return
        val store = preferences ?: return
        val files = values[sessionId]?.toList() ?: return
        store.writeDraft(sessionId, FILES_PREFIX, if (files.isEmpty()) null else Json.encodeToString(files))
    }

    fun save(): List<String> = if (preferences != null) emptyList() else
        values.entries.flatMap { (id, files) ->
            if (files.isEmpty()) emptyList() else listOf(id, Json.encodeToString(files.toList()))
        }

    companion object {
        private fun decodeValid(raw: String): List<LocalImportedAttachment> {
            val parsed = runCatching {
                Json.decodeFromString<List<LocalImportedAttachment>>(raw)
            }.getOrNull().orEmpty()
            return parsed.filter { entry ->
                val path = entry.relativePath
                path.length in 1..2048 && !path.startsWith('/') &&
                    !path.contains('\\') && !path.contains(':') &&
                    path.none { it.code == 0 } &&
                    path.split('/').all { it.isNotBlank() && it != "." && it != ".." } &&
                    entry.bytes >= 0L && entry.name.isNotBlank() &&
                    entry.mediaType.isNotBlank()
            }.distinctBy { it.relativePath }
        }

        fun restore(saved: List<String>): LocalSessionAttachmentDraftCache =
            LocalSessionAttachmentDraftCache().apply {
                saved.chunked(2).forEach { pair ->
                    if (pair.size == 2 && pair[0].isNotBlank()) {
                        forSession(pair[0]).addAll(decodeValid(pair[1]))
                    }
                }
            }
    }
}
