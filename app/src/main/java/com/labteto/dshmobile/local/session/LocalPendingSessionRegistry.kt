package com.labteto.dshmobile.local.session

import android.content.Context
import android.content.SharedPreferences
import com.labteto.dshmobile.local.LocalUsageMode
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** The preview is not a write token. A discard must match both complete stored values. */
data class LocalPendingDraft internal constructor(
    val sessionId: String,
    val preview: String,
    val hasAttachments: Boolean,
    internal val revision: String,
) {
    override fun toString() = "LocalPendingDraft(hasAttachments=$hasAttachments)"
}

/** Pending editors have stable IDs but are not part of conversation history. */
@Singleton
internal class LocalPendingSessionRegistry internal constructor(
    private val preferences: SharedPreferences,
    private val draftStore: SharedPreferences,
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(
        context.getSharedPreferences("local_pending_session_editors_v1", Context.MODE_PRIVATE),
        context.getSharedPreferences(LocalSessionDraftKeys.PREFERENCES, Context.MODE_PRIVATE),
    )

    @Serializable
    private data class Entry(val id: String, val mode: LocalUsageMode)

    private val lock = Any()
    private val json = Json { ignoreUnknownKeys = true }
    private var encoded: String? = null
    private var cached: Map<String, LocalUsageMode> = emptyMap()

    // Reuse the immutable decoded index until its real SharedPreferences value changes.
    fun entries(): Map<String, LocalUsageMode> = synchronized(lock) {
        val value = preferences.getString("editors", null)
        if (value != encoded) {
            cached = value?.let { json.decodeFromString<List<Entry>>(it) }
                .orEmpty().associate { it.id to it.mode }
            encoded = value
        }
        cached
    }

    fun modeFor(id: String): LocalUsageMode? = entries()[id]

    fun latestFor(mode: LocalUsageMode): String? = localPendingModeTarget(mode, entries())

    private fun write(next: Map<String, LocalUsageMode>, durable: Boolean) {
        val value = json.encodeToString(next.map { Entry(it.key, it.value) })
        val edit = preferences.edit().putString("editors", value)
        if (durable) check(edit.commit()) { "会话编辑记录清理失败" } else edit.apply()
        encoded = value
        cached = next
    }

    fun remember(id: String, mode: LocalUsageMode) = synchronized(lock) {
        require(id.isNotBlank())
        write((entries() - id) + (id to mode), false)
    }

    fun forget(ids: Set<String>, durable: Boolean = false) = synchronized(lock) {
        if (ids.isEmpty()) return@synchronized
        val current = entries()
        val remaining = current - ids
        if (durable || remaining.size != current.size) write(remaining, durable)
    }

    // No destructive inference from an empty preview: unknown encodings and attachment-only drafts
    // keep their entry. Only retire an editor after the successor was actually published.
    fun releaseEmpty(id: String, currentId: String, confirmedBlank: (String) -> Boolean) {
        if (id == currentId || modeFor(id) != LocalUsageMode.WORK || !confirmedBlank(id)) return
        synchronized(LocalSessionDraftKeys) {
            if (draftStore.contains(LocalSessionDraftKeys.TEXT_PREFIX + id) ||
                draftStore.contains(LocalSessionDraftKeys.FILES_PREFIX + id)) return
            if (modeFor(id) == LocalUsageMode.WORK) forget(setOf(id))
        }
    }

    /** Called only on explicit drawer reads, never while emitting foreground state. */
    fun drafts(currentId: String, inHistory: (String) -> Boolean): List<LocalPendingDraft> =
        entries().entries.toList().asReversed().mapNotNull { (id, mode) ->
            if (id == currentId || mode != LocalUsageMode.WORK || LocalSessionDraftKeys.isDeleted(id))
                return@mapNotNull null
            readDraft(id)?.takeUnless { inHistory(id) }
        }

    private fun readDraft(id: String): LocalPendingDraft? {
        val text = draftStore.getString(LocalSessionDraftKeys.TEXT_PREFIX + id, null).orEmpty()
        val files = draftStore.getString(LocalSessionDraftKeys.FILES_PREFIX + id, null).orEmpty()
        val hasAttachments = files.isNotBlank() && files != "[]"
        if (!hasAttachments && text.isBlank()) return null
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(text.length.toString().toByteArray())
        digest.update(':'.code.toByte())
        digest.update(text.toByteArray())
        val revision = digest.digest(files.toByteArray()).toHexString()
        return LocalPendingDraft(id, text.trimStart().take(42).lineSequence().first(), hasAttachments, revision)
    }

    /** Caller serializes this with navigation. No transcript, media file or other ID is deleted. */
    fun discard(expected: LocalPendingDraft, currentId: String, inHistory: (String) -> Boolean): Boolean {
        val id = expected.sessionId
        if (id == currentId || modeFor(id) != LocalUsageMode.WORK || inHistory(id)) return false
        if (!LocalSessionDraftKeys.discardIf(draftStore, id) { readDraft(id) == expected }) return false
        forget(setOf(id))
        return true
    }
}

/** Historical index ordering; no mode selector or fallback to a historical conversation. */
internal fun localPendingModeTarget(
    mode: LocalUsageMode,
    editors: Map<String, LocalUsageMode>,
): String? = editors.entries.lastOrNull { it.value == mode }?.key
