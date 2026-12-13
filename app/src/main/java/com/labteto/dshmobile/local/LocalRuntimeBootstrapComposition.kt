package com.labteto.dshmobile.local

import com.labteto.dshmobile.local.model.DeepSeekUsageTracker
import com.labteto.dshmobile.local.runtime.LocalBundledRuntimeManager
import com.labteto.dshmobile.local.runtime.LocalRuntimeBootstrapPort
import com.labteto.dshmobile.local.runtime.LocalRuntimeStateStore
import com.labteto.dshmobile.local.runtime.LocalSessionStorageRuntime
import com.labteto.dshmobile.local.runtime.prepareLocalHarnessStartup
import com.labteto.dshmobile.local.session.LocalSessionDraftKeys
import com.labteto.dshmobile.local.session.LocalPendingSessionRegistry
import com.labteto.dshmobile.local.chat.LocalChatStyleGuardSettingsPort
import com.labteto.dshmobile.local.chat.LocalChatIntimacySettingsPort
import com.labteto.dshmobile.local.work.LocalWorkComposition
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/** App-level construction root for Runtime startup contributors. */
@Singleton
internal class LocalRuntimeBootstrapComposition @Inject constructor(
    private val usageTracker: DeepSeekUsageTracker,
    private val bundledRuntimeManager: LocalBundledRuntimeManager,
    private val runtimeStateStore: LocalRuntimeStateStore,
    private val sessionStorage: LocalSessionStorageRuntime,
    private val pendingSessions: LocalPendingSessionRegistry,
    private val deletions: LocalSessionDeletionComposition,
    private val tools: LocalToolCompositionRoot,
    private val skillManager: com.labteto.dshmobile.local.tools.LocalSkillManager,
    private val work: LocalWorkComposition,
    private val foregroundWake: LocalForegroundTurnWakeCoordinator,
    private val foregroundSessionLoader: LocalForegroundSessionLoader,
    private val chatStyleGuardSettings: LocalChatStyleGuardSettingsPort,
    private val chatIntimacySettings: LocalChatIntimacySettingsPort,
    private val chatMemoryProjection: com.labteto.dshmobile.local.chat.LocalChatMemoryProjectionPort,
) : LocalRuntimeBootstrapPort {
    private val workspace get() = sessionStorage.files.workspace

    override fun initialize(scope: CoroutineScope, initialSessionId: String) {
        val chatGuard = chatStyleGuardSettings.initialSettings()
        runtimeStateStore.initialize(
            LocalHarnessState(
                workspacePath = workspace.path,
                // A failed boot must never allow a blank editor to persist over the failed target.
                sessionId = UUID.randomUUID().toString(),
                usage = usageTracker.state.value,
                chat = com.labteto.dshmobile.local.chat.LocalChatState(
                    chatStyleGuardEnabled = chatGuard.enabled,
                    chatIntimacyModeEnabled = chatIntimacySettings.initialEnabled(),
                    chatStyleGuardCustomPhrases = chatGuard.customPhrases,
                ),
            ),
        )
        scope.launch {
            usageTracker.state.collect { usage ->
                runtimeStateStore.projection.update { it.copy(usage = usage) }
            }
        }
        // Do not block Application startup with legacy SQLite migration. Foreground usage
        // writes perform the same idempotent adoption synchronously before their first append.
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { usageTracker.reconcileLegacyUsage() }.onFailure {
                com.labteto.dshmobile.observability.AppLog.error(
                    "UsageMigration", "legacy usage reconciliation failed", it,
                )
            }
        }
    }

    override suspend fun prepareAndRestore(scope: CoroutineScope, initialSessionId: String) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { skillManager.initializeDefaults() }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { chatMemoryProjection.recoverPendingDiaryInvalidations() }.onFailure {
                com.labteto.dshmobile.observability.AppLog.warn("MemoryDiaryRecovery", "关联日记清理待恢复：${it.message}")
            }
        }
        // Resolve durable deletion intents BEFORE any foreground Chat/Work restore.
        // A deleted snapshot's leftover events must never be repaired or admitted as
        // a new active conversation on the same startup.
        val deletionFailures = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            deletions.cleanup.recoverPending()
        }
        deletionFailures.forEach { (id, failure) ->
            com.labteto.dshmobile.observability.AppLog.warn(
                "SessionDeletion", "会话关联数据清理待重试 session=$id", failure,
            )
        }
        check(deletionFailures.none { it.first == initialSessionId }) {
            "当前会话仍有未完成的删除清理；已停止恢复以避免重放已删除事件"
        }
        val target = if (LocalSessionDraftKeys.isDeleted(initialSessionId)) {
            UUID.randomUUID().toString()
        } else initialSessionId
        if (sessionStorage.coordinator.read(target) == null && pendingSessions.modeFor(target) == null) {
            pendingSessions.remember(target, runtimeStateStore.state.value.usageMode)
        }
        prepareLocalHarnessStartup(
            prepareRuntime = bundledRuntimeManager::prepare,
            installPlugins = { tools.plugins.installStartup() },
            restoreSession = { foregroundSessionLoader.loadStartup(target, deferReady = true) },
        )
        runtimeStateStore.projection.update { current ->
            if (current.loading) current.copy(loading = false) else current
        }
        foregroundWake.startNextIfIdle()?.start()
        work.schedulePersistentRecovery()
        // Destructive image GC stays disabled until all persisted media formats,
        // in-flight drafts and concurrent attachment writers share a complete
        // authoritative liveness barrier. A stale reference scan must never delete
        // user images. Image import, load and manual export remain available.
    }

}
