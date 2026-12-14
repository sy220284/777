package com.labteto.dshmobile.local.runtime

import com.labteto.dshmobile.local.LocalStartupPhase
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalRuntimeStartupGateTest {
    @Test fun slowStorageDoesNotBlockCallerAndAllReadersSeeOneCompletedBinding() = runBlocking {
        val caller = Thread.currentThread()
        val ioThread = CompletableDeferred<Thread>()
        val release = CountDownLatch(1)
        val calls = CopyOnWriteArrayList<String>()
        val owner = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val gate = LocalRuntimeStartupGate(owner, openStorage = {
            calls += "restore"
            ioThread.complete(Thread.currentThread())
            check(release.await(10, TimeUnit.SECONDS))
            calls += "migration"
        }, bindRuntime = { calls += "bind" })
        try {
            val firstWorker = async(start = CoroutineStart.UNDISPATCHED) { gate.awaitReady(10_000) }
            gate.start()
            assertNotSame(caller, withTimeout(10_000) { ioThread.await() })
            val readers = List(16) { async(Dispatchers.Default) {
                gate.start()
                gate.retryStorage()
                gate.awaitReady(10_000)
            } }
            val cancelled = async(start = CoroutineStart.UNDISPATCHED) { gate.awaitReady(10_000) }
            cancelled.cancelAndJoin()
            assertFalse(gate.awaitReady(5))
            assertEquals(LocalStartupPhase.OPENING_STORAGE, gate.state.value)
            assertFalse(firstWorker.isCompleted)
            assertEquals(listOf("restore"), calls.toList())
            release.countDown()
            assertTrue(firstWorker.await())
            assertTrue(readers.awaitAll().all { it })
            assertEquals(listOf("restore", "migration", "bind"), calls.toList())
            assertEquals(LocalStartupPhase.READY, gate.state.value)
        } finally {
            release.countDown()
            owner.cancel()
        }
    }

    @Test fun failedStorageBlocksReadersUntilOneExplicitRetryWins() = runBlocking {
        val opens = AtomicInteger()
        val bindings = AtomicInteger()
        val owner = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val gate = LocalRuntimeStartupGate(owner,
            openStorage = { if (opens.incrementAndGet() == 1) error("private path must not reach UI") },
            bindRuntime = { bindings.incrementAndGet() },
        )
        try {
            gate.start()
            assertFalse(gate.awaitReady(10_000))
            assertEquals(LocalStartupPhase.STORAGE_FAILED, gate.state.value)
            gate.start()
            assertEquals(0, bindings.get())
            coroutineScope { List(16) { async(Dispatchers.Default) { gate.retryStorage() } }.awaitAll() }
            assertTrue(gate.awaitReady(10_000))
            gate.retryStorage()
            assertEquals(2, opens.get())
            assertEquals(1, bindings.get())
        } finally {
            owner.cancel()
        }
    }

    @Test fun failureAfterOpeningCannotReopenOrAttachADuplicateRuntime() = runBlocking {
        val attempts = AtomicInteger()
        val owner = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val gate = LocalRuntimeStartupGate(owner,
            openStorage = { attempts.incrementAndGet() },
            bindRuntime = { error("partial runtime") },
        )
        try {
            gate.start()
            assertFalse(gate.awaitReady(10_000))
            gate.retryStorage()
            gate.start()
            assertFalse(gate.awaitReady(10_000))
            assertEquals(1, attempts.get())
            assertEquals(LocalStartupPhase.BINDING_FAILED, gate.state.value)
        } finally {
            owner.cancel()
        }
    }

    @Test fun kernelDoesNotResolveItsGraphOrAllocateSessionIdentityBeforeStorageIsReady() = runBlocking {
        val opened = AtomicInteger()
        val binds = CopyOnWriteArrayList<String>()
        val restored = CompletableDeferred<String>()
        val kernel = LocalRuntimeKernel(
            openStorage = {
                if (opened.incrementAndGet() == 1) error("synthetic unavailable store")
                binds += "storage"
            },
            initialIdentity = { binds += "identity"; "selected" },
            stateProvider = { error("no failure projection expected") },
            bootstrapProvider = {
                binds += "graph"
                object : LocalRuntimeBootstrapPort {
                    override fun initialize(scope: CoroutineScope, initialSessionId: String) {
                        binds += "bound:$initialSessionId"
                    }
                    override suspend fun prepareAndRestore(scope: CoroutineScope, initialSessionId: String) {
                        restored.complete(initialSessionId)
                    }
                }
            },
        )
        assertTrue(binds.isEmpty())
        withTimeout(10_000) {
            kernel.start()
            assertFalse(kernel.awaitStorageReady())
            assertEquals(LocalStartupPhase.STORAGE_FAILED, kernel.startup.value)
            assertTrue(binds.isEmpty())
            kernel.retryStorage()
            assertTrue(kernel.awaitStorageReady())
            assertEquals("selected", restored.await())
        }
        kernel.start()
        kernel.retryStorage()
        assertEquals(2, opened.get())
        assertEquals(listOf("storage", "graph", "identity", "bound:selected"), binds.toList())
    }

    @Test fun lateStartupFailureDoesNotExposePrivateDetailsOrAllowAnotherBinding() = runBlocking {
        val store = LocalRuntimeStateStore()
        val binds = AtomicInteger()
        val kernel = LocalRuntimeKernel(
            openStorage = {},
            initialIdentity = { "session" },
            stateProvider = { store },
            bootstrapProvider = {
                object : LocalRuntimeBootstrapPort {
                    override fun initialize(scope: CoroutineScope, initialSessionId: String) {
                        binds.incrementAndGet()
                        store.initialize(com.labteto.dshmobile.local.LocalHarnessState(sessionId = initialSessionId))
                    }
                    override suspend fun prepareAndRestore(scope: CoroutineScope, initialSessionId: String) {
                        error("synthetic/private/location")
                    }
                }
            },
        )
        kernel.start()
        val failed = withTimeout(10_000) { store.state.first { it.error != null && !it.loading } }
        assertFalse(failed.error.orEmpty().contains("synthetic"))
        assertTrue(!failed.error.isNullOrBlank())
        kernel.retryStorage()
        kernel.start()
        assertEquals(1, binds.get())
    }
}
