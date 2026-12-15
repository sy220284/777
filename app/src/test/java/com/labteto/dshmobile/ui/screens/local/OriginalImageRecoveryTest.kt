package com.labteto.dshmobile.ui.screens.local

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class OriginalImageRecoveryTest {
    @Test fun reopensOnlyTheRequestedAssetAfterTheOriginalDownload() = runBlocking {
        val attempts = mutableListOf<String>()
        val file = File.createTempFile("recovered", ".png")
        try {
            val recovered = recoverOriginalImage("i", "s",
                retry = { id, session -> attempts.add("$session/$id"); true },
                localFile = { id, session -> file.takeIf { id == "i" && session == "s" } })
            assertEquals(file, recovered)
            assertEquals(listOf("s/i"), attempts)
        } finally { file.delete() }
        Unit
    }

    @Test fun failureDoesNotRetryOrUseADifferentCopy() = runBlocking {
        var attempts = 0
        assertNull(recoverOriginalImage("i", "s",
            retry = { _, _ -> attempts++; false }, localFile = { _, _ -> error("no fallback") }))
        assertNull(recoverOriginalImage("i", "",
            retry = { _, _ -> error("missing session") }, localFile = { _, _ -> error("no fallback") }))
        assertEquals(1, attempts)
    }

    @Test fun zoomKeepsAllFourEdgesReachableAtDifferentDensities() {
        assertEquals(2160f, imagePanBound(1080, 1080, 5f), .01f)
        assertEquals(0f, imagePanBound(440, 2400, 4f), .01f)
        assertEquals(0f, imagePanBound(2400, 2400, 1f), .01f)
    }
}
