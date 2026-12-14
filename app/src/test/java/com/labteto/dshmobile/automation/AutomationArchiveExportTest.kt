package com.labteto.dshmobile.automation

import java.nio.file.Files
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class AutomationArchiveExportTest {
    private val documentJson = Json { ignoreUnknownKeys = true }

    @Test fun singleRecordExportPreservesOriginalDefinitionAndReceiptsWithoutPublishingOtherTasks() {
        val dir = Files.createTempDirectory("automation-history-export").toFile()
        try {
            val file = dir.resolve("automations.json")
            val history = AutomationTask(
                id = "interaction", prompt = "原始定义\n第二行", createdAt = 1, nextRunAt = 70,
                mode = AutomationMode.CHAT, targetSessionId = "old-room", actorName = "原角色",
                notify = false, scheduleType = AutomationScheduleType.SILENCE, silenceMinutes = 360L,
                status = AutomationStatus.WAITING_USER, quietHoursEnabled = true, scheduleGeneration = 6,
                runReceipts = listOf(AutomationRunReceipt(1, 2, AutomationStatus.COMPLETED, "old-room", "回执")),
            )
            val active = AutomationTask("active", "另一条任务", 1, 2)
            file.writeText(Json.encodeToString(AutomationDocument.serializer(),
                AutomationDocument(tasks = listOf(active, history))))
            val before = file.readBytes()
            val store = AutomationStore(file, Json)
            val exported = store.exportArchive(history.id).decodeToString()
            assertEquals("true", Json.parseToJsonElement(exported).jsonObject.getValue("readOnly").toString())
            val document = documentJson.decodeFromString(AutomationDocument.serializer(), exported)
            assertEquals(listOf(history), document.tasks)
            assertTrue(document.tasks.single().isReadOnlyArchive)
            assertFalse(exported.contains("另一条任务"))
            assertArrayEquals(before, file.readBytes())
            assertThrows(IllegalArgumentException::class.java) { store.exportArchive(active.id) }
            assertThrows(IllegalArgumentException::class.java) { store.exportArchive("missing") }
        } finally { dir.deleteRecursively() }
    }
}
