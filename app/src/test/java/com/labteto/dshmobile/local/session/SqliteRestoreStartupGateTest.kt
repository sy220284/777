package com.labteto.dshmobile.local.session

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class SqliteRestoreStartupGateTest {
    @Test fun restorationAndMigrationExcludeConcurrentMutationsButAllowNestedMigrationReceipts() {
        val worker = Executors.newSingleThreadExecutor()
        val attempted = CountDownLatch(1)
        val acquired = CountDownLatch(1)
        val order = mutableListOf<String>()
        try {
            SqliteSessionConsistencyGate.initializeStorage(
                restore = {
                    order += "restore"
                    worker.submit {
                        attempted.countDown()
                        val lease = SqliteSessionConsistencyGate.acquireMutation()
                        try { acquired.countDown() } finally { lease.unlock() }
                    }
                    assertTrue(attempted.await(5, TimeUnit.SECONDS))
                    assertFalse(acquired.await(50, TimeUnit.MILLISECONDS))
                },
                migrate = {
                    val receipt = SqliteSessionConsistencyGate.acquireMutation()
                    try { order += "migrate" } finally { receipt.unlock() }
                    assertFalse(acquired.await(50, TimeUnit.MILLISECONDS))
                },
            )
            assertEquals(listOf("restore", "migrate"), order)
            assertTrue(acquired.await(5, TimeUnit.SECONDS))
        } finally { worker.shutdownNow() }
    }

    @Test fun failedInstallNeverMigratesAndNeverLeaksTheLease() {
        var migrated = false
        assertThrows(IllegalStateException::class.java) {
            SqliteSessionConsistencyGate.initializeStorage(
                restore = { error("installation interrupted") },
                migrate = { migrated = true },
            )
        }
        assertFalse(migrated)
        val worker = Executors.newSingleThreadExecutor()
        try {
            worker.submit {
                SqliteSessionConsistencyGate.initializeStorage({}, { migrated = true })
            }.get(5, TimeUnit.SECONDS)
            assertTrue(migrated)
        } finally { worker.shutdownNow() }
    }
}
