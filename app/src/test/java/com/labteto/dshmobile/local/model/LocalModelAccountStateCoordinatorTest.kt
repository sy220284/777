package com.labteto.dshmobile.local.model

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalModelAccountStateCoordinatorTest {
    @Test
    fun failedCatalogWriteReportsTheFailureAndKeepsProcessingInvalidations() = runBlocking {
        val storageFailure = java.io.IOException("catalog write failed")
        val failures = mutableListOf<Exception>()
        val retired = mutableListOf<String>()
        flowOf("first", "second").collectChatGptInvalidations(
            retire = { if (it == "first") throw storageFailure else retired += it },
            onFailure = { failures += it },
        )
        assertSame(storageFailure, failures.single())
        assertEquals(listOf("second"), retired)
    }

    @Test
    fun cancellingTheAccountObserverStopsProcessingWithoutPublishingAnError() {
        val visited = mutableListOf<String>()
        val cancellation = CancellationException("observer stopped")
        val thrown = assertThrows(CancellationException::class.java) {
            runBlocking {
                flowOf("first", "second").collectChatGptInvalidations(
                    retire = { visited += it; throw cancellation },
                    onFailure = { error("Cancellation must not become a user error") },
                )
            }
        }
        assertSame(cancellation, thrown)
        assertEquals(listOf("first"), visited)
    }

    @Test
    fun accountSelectionAdmissionRejectsBusyRuntime() {
        assertFalse(canStartChatGptAccountSelection(isBusy = true))
    }

    @Test
    fun accountSelectionAdmissionAllowsIdleRuntime() {
        assertTrue(canStartChatGptAccountSelection(isBusy = false))
    }

    @Test
    fun backgroundCatalogSyncDefersWhileRuntimeIsBusy() {
        assertTrue(shouldDeferBackgroundChatGptModelSync(selectFirst = false, isBusy = true))
        assertFalse(shouldDeferBackgroundChatGptModelSync(selectFirst = false, isBusy = false))
        assertFalse(shouldDeferBackgroundChatGptModelSync(selectFirst = true, isBusy = true))
    }
}
