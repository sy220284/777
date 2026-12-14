package com.labteto.dshmobile.local.runtime

import com.labteto.dshmobile.local.persistence.LocalHarnessPreferences
import android.content.Context
import com.labteto.dshmobile.observability.AppLog
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Thin process-level Runtime Kernel.
 *
 * It owns process start-once semantics, lifecycle scope and failure projection. Concrete Feature,
 * provider and startup construction stays behind [LocalRuntimeBootstrapPort] in the app composition
 * root, keeping Shared Runtime independent from product semantics.
 */
@Singleton
class LocalRuntimeKernel internal constructor(
    private val initialIdentity: () -> String,
    private val stateProvider: Provider<LocalRuntimeStateStore>,
    private val bootstrapProvider: Provider<LocalRuntimeBootstrapPort>,
    openStorage: () -> Unit,
) {
    @Inject
    internal constructor(
        @ApplicationContext context: Context,
        stateProvider: Provider<LocalRuntimeStateStore>,
        bootstrapProvider: Provider<LocalRuntimeBootstrapPort>,
        storageProvider: Provider<LocalSessionStorageStartup>,
    ) : this(
        initialIdentity = { runtimeStartupIdentity(context) },
        stateProvider = stateProvider,
        bootstrapProvider = bootstrapProvider,
        // Same Hilt singleton as Files, Studio, snapshots and the event log. No second database.
        openStorage = { storageProvider.get() },
    )

    private val runtimeStateStore by lazy { stateProvider.get() }
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO +
            CoroutineExceptionHandler { _, throwable ->
                AppLog.error("LocalRuntimeKernel", "runtime coroutine failure cause_type=${throwable.javaClass.simpleName}")
                runtimeStateStore.projection.publishError("本机后台任务未完成，请稍后重试。")
            },
    )

    private val gate = LocalRuntimeStartupGate(scope, openStorage, ::bindRuntime)
    val startup = gate.state

    fun start() = gate.start()
    fun retryStorage() = gate.retryStorage()
    internal suspend fun awaitStorageReady() = gate.awaitReady(timeoutMillis = 60_000L)

    private fun bindRuntime() {
        val bootstrap = bootstrapProvider.get()
        val initialSessionId = initialIdentity()
        bootstrap.initialize(scope, initialSessionId)
        scope.launch {
            try {
                bootstrap.prepareAndRestore(scope, initialSessionId)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                AppLog.error("LocalRuntimeKernel", "runtime bootstrap failed cause_type=${error.javaClass.simpleName}")
                runtimeStateStore.projection.update {
                    it.copy(
                        loading = false,
                        error = "本机会话准备未完成，请重新打开应用。",
                    )
                }
            }
        }
    }
}

internal fun runtimeStartupIdentity(context: Context): String {
    val preferences = LocalHarnessPreferences.from(context)
    val initialSessionId = preferences.getString(KEY_SESSION_ID, null)
        ?.takeIf(String::isNotBlank)
        ?: UUID.randomUUID().toString()
    preferences.edit().putString(KEY_SESSION_ID, initialSessionId).apply()
    return initialSessionId
}
