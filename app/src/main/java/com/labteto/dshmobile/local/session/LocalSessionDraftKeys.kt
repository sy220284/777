package com.labteto.dshmobile.local.session

import android.content.Context

/** Same lock as draft writers: a stale editor must not resurrect a deleted session on dispose. */
internal object LocalSessionDraftKeys {
    const val PREFERENCES = "chat-next-session-drafts"
    const val TEXT_PREFIX = "text:"
    const val FILES_PREFIX = "files:"

    // Session IDs are never reused. In-flight editors cannot survive process death.
    private val deleted = mutableSetOf<String>()

    @Synchronized
    fun isDeleted(sessionId: String): Boolean = sessionId in deleted

    /** Reserve against delayed writes, but never hold the composer monitor across disk I/O. */
    fun discardIf(store: android.content.SharedPreferences, id: String, unchanged: () -> Boolean): Boolean {
        val text = TEXT_PREFIX + id
        val files = FILES_PREFIX + id
        val backup = synchronized(this) {
            if (id in deleted || !unchanged()) return false
            val previous = store.getString(text, null) to store.getString(files, null)
            deleted += id
            previous
        }
        var committed = false
        try {
            committed = store.edit().remove(text).remove(files).commit()
            return committed
        } finally {
            if (!committed) synchronized(this) {
                // Android publishes to memory before reporting a disk failure. Restore that view.
                val edit = store.edit()
                backup.first?.let { edit.putString(text, it) }
                backup.second?.let { edit.putString(files, it) }
                edit.apply()
                deleted -= id
            }
        }
    }

    fun clear(context: Context, sessionId: String) {
        synchronized(this) { deleted += sessionId }
        check(
            context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                .remove(TEXT_PREFIX + sessionId)
                .remove(FILES_PREFIX + sessionId)
                .commit(),
        ) { "会话草稿清理失败" }
    }
}
