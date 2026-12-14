package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.chat.PersonaTransferDocument
import com.labteto.dshmobile.local.chat.PersonaTransferFormat
import com.labteto.dshmobile.uicontract.ExportPersonaDocumentCommand
import com.labteto.dshmobile.uicontract.ImportPersonaDocumentCommand
import com.labteto.dshmobile.uicontract.PersonaTransferUiPort
import com.labteto.dshmobile.uicontract.UiPersonaImportReceipt
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonaTransferReceiptTest {
    private val command = ImportPersonaDocumentCommand(byteArrayOf(1), "profile.json", "application/json")
    private class Port(val answer: () -> UiPersonaImportReceipt) : PersonaTransferUiPort {
        var writes = 0
        override val maxImportBytes = 10
        override suspend fun export(command: ExportPersonaDocumentCommand) = error("no export expected")
        override suspend fun import(command: ImportPersonaDocumentCommand): UiPersonaImportReceipt {
            writes++
            return answer()
        }
    }

    @Test fun receiptSelectsOnlyTheCommittedIdAndRefreshesWithoutReplayingTheWrite() = runBlocking {
        val owner = Port { UiPersonaImportReceipt.Imported("exact-id") }
        val refresh = mutableListOf<Boolean>()
        val result = owner.importGalleryDocument(command) { refresh.add(it) }
        assertEquals("exact-id", result.getOrThrow())
        assertEquals(listOf(true), refresh)
        assertEquals(1, owner.writes)
    }

    @Test fun uncertainFailureAndCancellationReconcileByReadingNeverByResubmitting() = runBlocking {
        for (cancelled in listOf(false, true)) {
            val owner = Port {
                if (cancelled) throw CancellationException()
                UiPersonaImportReceipt.Failed("读取失败")
            }
            val refresh = mutableListOf<Boolean>()
            val result = runCatching { owner.importGalleryDocument(command) { refresh.add(it) } }
            if (cancelled) assertTrue(result.exceptionOrNull() is CancellationException)
            else assertTrue(result.getOrThrow().isFailure)
            assertEquals(listOf(false), refresh)
            assertEquals(1, owner.writes)
        }
    }

    @Test fun exportClosesExactlyOneDestinationAndNeverFallsBackToAnotherTarget() = runBlocking {
        val document = PersonaTransferDocument(PersonaTransferFormat.JSON, "example".toByteArray())
        var opens = 0
        var closes = 0
        val output = object : ByteArrayOutputStream() {
            override fun close() { closes++; super.close() }
        }
        document.writeExportTarget { opens++; output }
        assertEquals("example", output.toString())
        assertEquals(1, opens)
        assertEquals(1, closes)
        assertTrue(runCatching { document.writeExportTarget { opens++; null } }.isFailure)
        assertEquals(2, opens)
        assertEquals(1, closes)
    }
}
