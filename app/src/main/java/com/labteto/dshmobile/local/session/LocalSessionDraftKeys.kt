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
