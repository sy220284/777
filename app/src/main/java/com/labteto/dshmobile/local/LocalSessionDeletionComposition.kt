package com.labteto.dshmobile.local

import android.content.Context
import com.labteto.dshmobile.local.chat.ChatDiaryStore
import com.labteto.dshmobile.local.chat.LocalChatPersistence
import com.labteto.dshmobile.local.memory.MemoryStore
import com.labteto.dshmobile.local.persistence.LocalHarnessPreferences
import com.labteto.dshmobile.local.presentation.LocalConversationUiStateStore
import com.labteto.dshmobile.local.runtime.LocalRuntimeStateStore
import com.labteto.dshmobile.local.runtime.LocalSessionStorageRuntime
import com.labteto.dshmobile.local.session.LocalPendingSessionRegistry
import com.labteto.dshmobile.local.session.LocalSessionDeletionCleanup
import com.labteto.dshmobile.local.session.LocalSessionDraftKeys
import com.labteto.dshmobile.local.session.LocalSessionSectionStore
import com.labteto.dshmobile.local.work.LocalWorkProjectStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/** Normal deletion and cold-start replay must acknowledge exactly the same set of side effects. */
@Singleton
internal class LocalSessionDeletionComposition @Inject constructor(
    @ApplicationContext context: Context,
    storage: LocalSessionStorageRuntime,
    runtime: LocalRuntimeStateStore,
    tools: LocalToolCompositionRoot,
    pending: LocalPendingSessionRegistry,
    memory: MemoryStore,
    chat: LocalChatPersistence,
    sections: Provider<LocalSessionSectionStore>,
    projects: Provider<LocalWorkProjectStore>,
    presentation: Provider<LocalConversationUiStateStore>,
) {
    val cleanup = LocalSessionDeletionCleanup(
        sessionsRoot = File(context.filesDir, "local-harness/sessions"),
        clearJobs = runtime.jobManager::removeStoppedOwned,
        clearEvents = storage.eventLogs::clearAndEvict,
        clearToolOutputs = tools.toolOutputStore::deleteSession,
        persistedSnapshotExists = storage.coordinator::hasDurableSnapshot,
        clearReferenceBatch = { ids ->
            storage.files.coordinator.invalidate(ids)
            val ui = presentation.get()
            ids.forEach { id ->
                LocalSessionDraftKeys.clear(context, id)
                ui.forgetDeletedSession(id)
            }
            pending.forget(ids, durable = true)
            sections.get().forgetDeletedSessions(ids)
            projects.get().forgetDeletedSessions(ids)
            // Finish the derived consumer before acknowledging its memory outbox references.
            detachDeletedSessionSources(ids, memory, chat.diaryStore)
            // Process death between cleanup and activating the replacement must not reuse this ID.
            val prefs = LocalHarnessPreferences.from(context)
            val key = LocalSessionLifecycleCoordinator.SESSION_ID_PREFERENCE
            if (prefs.getString(key, null) in ids) {
                check(prefs.edit().remove(key).commit()) { "已删除会话的启动记录清理失败" }
            }
        },
    )
}

internal fun detachDeletedSessionSources(ids: Set<String>, memory: MemoryStore, diary: ChatDiaryStore) {
    diary.detachSourceSessions(ids)
    memory.detachSourceSessions(ids)
}
