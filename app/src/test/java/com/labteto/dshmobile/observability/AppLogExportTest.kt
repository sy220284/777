package com.labteto.dshmobile.observability

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLogExportTest {
    private fun rows(count: Int, vararg anchors: Int): List<AppLogEntry> = (1..count).map { index ->
        AppLogEntry(
            timestampMillis = index.toLong(),
            level = if (index in anchors) "E" else "I",
            tag = "sample",
            message = "operation=sample_$index",
            eventId = "e:$index",
        )
    }

    private fun assertRows(expected: List<AppLogEntry>, actual: List<AppLogEntry>) {
        assertEquals(expected.size, actual.size)
        expected.indices.forEach { index -> assertEquals("row=$index", expected[index], actual[index]) }
    }

    @Test fun boundariesKeepEveryAvailableSlotEvenWhenTheTailIsAnAnchor() {
        for (size in 1_999..2_001) {
            val source = rows(size, size)
            val export = AppLog.exportLogRows(null, source + source.takeLast(2))
            assertRows(source.takeLast(2_000), export.entries)
            assertEquals((size - 2_000).coerceAtLeast(0), export.omittedRows)
            assertEquals(size > 2_000, export.truncated)
            if (size <= 2_000) assertEquals("正常", export.integrity)
            else assertTrue(export.integrity.contains("省略=1条"))
        }
    }

    @Test fun earlyAndLateAnchorsReserveOnlyTheirDistinctSlots() {
        val source = rows(2_001, 1, 2_001)
        val export = AppLog.exportLogRows(null, source + source.first() + source.last())
        assertRows(listOf(source.first()) + source.takeLast(1_999), export.entries)
        assertTrue(export.integrity.contains("省略=1条"))
    }

    @Test fun duplicateDiskRowsAndLegacyEntriesDoNotManufactureTruncation() {
        val source = rows(2_000, 2_000).mapIndexed { i, e -> if (i < 2) e.copy(eventId = null) else e }
        val file = kotlin.io.path.createTempFile("synthetic-export", ".tsv").toFile()
        try {
            val disk = source + source.takeLast(100)
            val original = disk.joinToString("\n") { entry ->
                val encoded = AppLog.encodeEntry(entry)
                if (entry.eventId == null) encoded.split('\t').take(6).joinToString("\t") else encoded
            }
            file.writeText(original)
            val export = AppLog.exportLogRows(file, source.take(2) + source.takeLast(100))
            assertRows(source, export.entries)
            assertEquals("正常", export.integrity)
            assertEquals(original, file.readText())
        } finally { file.delete() }
    }

    @Test fun unorderedSourcesAgreeWithAnUnboundedChronologicalSelection() {
        val source = rows(8_137).mapIndexed { i, entry ->
            if (i % 71 == 0) entry.copy(level = "E", message = "operation=group_${i % 48}") else entry
        }
        val anchors = source.filter { it.level == "E" }.distinctBy { it.message }.take(32)
        val newestOthers = source.filterNot { it in anchors }.takeLast(2_000 - anchors.size)
        val combined = (source + source.takeLast(20)).shuffled(kotlin.random.Random(43))
        val export = AppLog.exportLogRows(null, combined)
        assertRows((anchors + newestOthers).sortedBy { it.timestampMillis }, export.entries)
        assertEquals(6_137, export.omittedRows)
    }

    @Test fun malformedRowsRemainVisibleWithoutBeingCountedAsOmitted() {
        val file = kotlin.io.path.createTempFile("synthetic-export", ".tsv").toFile()
        try {
            file.writeText("synthetic-bad-row")
            val export = AppLog.exportLogRows(file, rows(1))
            assertEquals(0, export.omittedRows)
            assertEquals("损坏行=1", export.integrity)
        } finally { file.delete() }
    }

    @Test fun visibleCountIncludesRowsOlderThanTheEntireExportWindow() {
        val source = rows(4_013, 1, 4_013)
        val file = kotlin.io.path.createTempFile("synthetic-export", ".tsv").toFile()
        try {
            file.writeText((source + source.takeLast(3)).joinToString("\n", transform = AppLog::encodeEntry))
            val export = AppLog.exportLogRows(file, source.take(1) + source.takeLast(100))
            assertRows(listOf(source.first()) + source.takeLast(1_999), export.entries)
            val report = DiagnosticReport.build(export.entries, "sample", androidApi = 36, logIntegrity = export.integrity)
            assertTrue(report.contains("省略=2013条"))
        } finally { file.delete() }
    }
}
