package com.labteto.dshmobile.local.runtime

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LocalRuntimeKernelAndroidTest {
    // Each JUnit instance has its own file. Never open, clear or restore the app's live preferences.
    private val sandboxName = "kernel-startup-test-" + UUID.randomUUID()
    private val host = InstrumentationRegistry.getInstrumentation().targetContext
    private val preferences = host.getSharedPreferences(sandboxName, Context.MODE_PRIVATE)
    private val context = object : ContextWrapper(host) {
        override fun getApplicationContext(): Context = this

        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            check(name == "local_harness" && mode == Context.MODE_PRIVATE)
            return preferences
        }
    }

    private fun kernel(
        context: Context,
        runtimeStateStore: LocalRuntimeStateStore,
        bootstrap: LocalRuntimeBootstrapPort,
    ) = LocalRuntimeKernel(
        initialIdentity = { runtimeStartupIdentity(context) },
        stateProvider = { runtimeStateStore },
        bootstrapProvider = { bootstrap },
        openStorage = {}, // No app database is needed for these identity / bootstrap assertions.
    )

    @Before
    fun startsWithAnEmptyTestStore() {
        assertTrue(preferences.all.isEmpty())
    }

    @After
    fun removeTestStore() {
        // Wait for the asynchronous identity write before unlinking our own fixture.
        assertTrue(preferences.edit().commit())
        host.deleteSharedPreferences(sandboxName)
    }

    @Test
    fun startIsIdempotentAndPersistsGeneratedSessionIdentity() = runBlocking {
        val bootstrap = RecordingBootstrap()
        val kernel = kernel(
            context = context,
            runtimeStateStore = LocalRuntimeStateStore(),
            bootstrap = bootstrap,
        )

        kernel.start()
        kernel.start()
        withTimeout(5_000L) { bootstrap.restoreStarted.await() }

        assertEquals(1, bootstrap.initializeCalls.get())
        assertEquals(1, bootstrap.restoreCalls.get())
        val sessionId = bootstrap.initializeSessionIds.single()
        assertTrue(sessionId.isNotBlank())
        assertEquals(sessionId, bootstrap.restoreSessionIds.single())
        assertEquals(sessionId, preferences.getString(KEY_SESSION_ID, null))
    }

    @Test
    fun startReusesPersistedSessionIdentity() = runBlocking {
        assertTrue(preferences.edit().putString(KEY_SESSION_ID, "persisted-session").commit())
        val bootstrap = RecordingBootstrap()
        val kernel = kernel(
            context = context,
            runtimeStateStore = LocalRuntimeStateStore(),
            bootstrap = bootstrap,
        )

        kernel.start()
        withTimeout(5_000L) { bootstrap.restoreStarted.await() }

        assertEquals(listOf("persisted-session"), bootstrap.initializeSessionIds)
        assertEquals(listOf("persisted-session"), bootstrap.restoreSessionIds)
    }

    @Test
    fun bootstrapFailureIsProjectedWithoutRestartingKernel() = runBlocking {
        val bootstrap = RecordingBootstrap(restoreFailure = IllegalStateException("boom"))
        val runtimeStateStore = LocalRuntimeStateStore()
        val kernel = kernel(
            context = context,
            runtimeStateStore = runtimeStateStore,
            bootstrap = bootstrap,
        )

        kernel.start()
        kernel.start()
        withTimeout(5_000L) {
            while (runtimeStateStore.state.value.error.isNullOrBlank()) {
                delay(10L)
            }
        }

        assertEquals(1, bootstrap.initializeCalls.get())
        assertEquals(1, bootstrap.restoreCalls.get())
        assertEquals(false, runtimeStateStore.state.value.loading)
        assertEquals("本机会话准备未完成，请重新打开应用。", runtimeStateStore.state.value.error)
        assertTrue(runtimeStateStore.state.value.error.orEmpty().contains("boom").not())
    }

    private class RecordingBootstrap(
        private val restoreFailure: Throwable? = null,
    ) : LocalRuntimeBootstrapPort {
        val initializeCalls = AtomicInteger(0)
        val restoreCalls = AtomicInteger(0)
        val initializeSessionIds = CopyOnWriteArrayList<String>()
        val restoreSessionIds = CopyOnWriteArrayList<String>()
        val restoreStarted = CompletableDeferred<Unit>()

        override fun initialize(scope: CoroutineScope, initialSessionId: String) {
            initializeCalls.incrementAndGet()
            initializeSessionIds += initialSessionId
        }

        override suspend fun prepareAndRestore(scope: CoroutineScope, initialSessionId: String) {
            restoreCalls.incrementAndGet()
            restoreSessionIds += initialSessionId
            restoreStarted.complete(Unit)
            restoreFailure?.let { throw it }
        }
    }
}
