package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.uicontract.UiDocumentReceipt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeDocumentEditPolicyTest {
    @Test fun noDisplayedTemplateIsPromisedUntilThereIsAnActualReply() {
        assertTrue(documentEmptyHint(false).contains("助手回复"))
        assertTrue(!documentEmptyHint(false).contains("本地模板"))
        assertTrue(documentEmptyHint(true).contains("本地模板"))
    }

    @Test fun allThreeEditorKindsEnforceTheOwnersLimitsWithoutTruncation() {
        val point = NativeDocumentEdit.ChartPoint("chart", 0)
        for (invalid in listOf("NaN", "Infinity", "1e13", "-0.25", "abc", "")) {
            assertNotNull(point.invalidReason(invalid))
        }
        assertNull(point.invalidReason("1.45"))
        assertNull(point.invalidReason("0"))
        assertNull(point.invalidReason("1e12"))
        assertNull(NativeDocumentEdit.TableCell("table", 1, 0).invalidReason("x".repeat(4096)))
        assertNotNull(NativeDocumentEdit.TableCell("table", 1, 0).invalidReason("x".repeat(4097)))
        assertNotNull(NativeDocumentEdit.TextNode("text").invalidReason("x".repeat(16385)))
    }

    @Test fun onlyTheCorrectPublishedDocumentReleasesTheEditBuffer() {
        assertNull(documentEditIssue("a", UiDocumentReceipt.Published("a")))
        assertNotNull(documentEditIssue("a", UiDocumentReceipt.Published("b")))
        assertNotNull(documentEditIssue("a", UiDocumentReceipt.DraftPrepared))
        assertEquals("空间不足", documentEditIssue("a", UiDocumentReceipt.Failed("空间不足")))
    }
}
