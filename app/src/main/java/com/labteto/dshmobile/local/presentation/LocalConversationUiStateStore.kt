package com.labteto.dshmobile.local.presentation

import android.content.Context
import com.labteto.dshmobile.local.session.LocalSessionDraftKeys
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Owns local-only conversation presentation preferences so the screen ViewModel stays focused on
 * orchestration instead of persistence details.
 */
@Singleton
class LocalConversationUiStateStore @Inject constructor(@ApplicationContext context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val _pinnedSessionIds = MutableStateFlow(
        preferences.getStringSet(PINNED_SESSION_IDS, emptySet()).orEmpty().toSet(),
    )
    val pinnedSessionIds = _pinnedSessionIds.asStateFlow()

    private val _sessionTitleOverrides = MutableStateFlow(
        preferences.all.mapNotNull { (key, value) ->
            if (!key.startsWith(SESSION_TITLE_PREFIX)) return@mapNotNull null
            val title = value as? String ?: return@mapNotNull null
            key.removePrefix(SESSION_TITLE_PREFIX) to title
        }.toMap(),
    )
    val sessionTitleOverrides = _sessionTitleOverrides.asStateFlow()

    @Synchronized
    fun toggleSessionPinned(sessionId: String) {
        if (LocalSessionDraftKeys.isDeleted(sessionId)) return
        val updated = _pinnedSessionIds.value.toMutableSet().apply {
            if (!add(sessionId)) remove(sessionId)
        }.toSet()
        _pinnedSessionIds.value = updated
        preferences.edit().putStringSet(PINNED_SESSION_IDS, updated).apply()
    }

    @Synchronized
    fun renameSession(sessionId: String, title: String): Boolean {
        if (LocalSessionDraftKeys.isDeleted(sessionId)) return false
        val normalized = title.trim().take(80)
        if (normalized.isBlank()) return false
        _sessionTitleOverrides.value = _sessionTitleOverrides.value + (sessionId to normalized)
        preferences.edit().putString(SESSION_TITLE_PREFIX + sessionId, normalized).apply()
        return true
    }

    @Synchronized
    internal fun forgetDeletedSession(id: String) {
        val pinned = _pinnedSessionIds.value - id
        check(
            preferences.edit().putStringSet(PINNED_SESSION_IDS, pinned)
                .remove(SESSION_TITLE_PREFIX + id).commit(),
        ) { "会话标题和置顶清理失败" }
        _pinnedSessionIds.value = pinned
        _sessionTitleOverrides.value = _sessionTitleOverrides.value - id
    }

    private companion object {
        const val PREFERENCES_NAME = "local_conversation_ui"
        const val PINNED_SESSION_IDS = "pinned_session_ids"
        const val SESSION_TITLE_PREFIX = "session_title:"
    }
}
