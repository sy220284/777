package com.labteto.dshmobile.local.attachment

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LocalPdfPageSelectionTest {
    @Test
    fun consolidatesRangesAndSinglePages() {
        assertEquals(listOf(2, 4, 5, 6), parseLocalPdfPageSelection("6, 2，4-6"))
        assertEquals(emptyList<Int>(), parseLocalPdfPageSelection(" "))
    }

    @Test
    fun aDraftCannotSelectPagesPastTheVerifiedEndOfItsPdf() {
        assertEquals(listOf(1, 2, 3), parseLocalPdfPageSelection("3，1-2", pageCount = 3))
        assertEquals(emptyList<Int>(), parseLocalPdfPageSelection("", pageCount = 3))
        assertThrows(IllegalArgumentException::class.java) { parseLocalPdfPageSelection("2,4", pageCount = 3) }
        assertThrows(IllegalArgumentException::class.java) { parseLocalPdfPageSelection("", pageCount = 0) }
    }

    @Test
    fun refusesInvalidOrOversizedRanges() {
        listOf("0", "6-4", "1-7", "1-3,4-6,9", "2,").forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) { parseLocalPdfPageSelection(invalid) }
        }
    }
}
