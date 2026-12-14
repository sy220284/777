package com.labteto.dshmobile.local.session

import com.labteto.dshmobile.harness.session.ModelHistoryCheckpointCodec
import com.labteto.dshmobile.local.restoreLocalModelHistory
import com.labteto.dshmobile.local.restorePagedModelHistory
import java.io.File
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalPagedSessionReplayTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun aMalformedVisibleCandidateStopsRestoreBeforePublishingOrMigrating() = runTest {
        val log = LocalSessionEventLog(File(temporary.root, "events.jsonl"), Json)
        val coordinator = LocalSessionCoordinator(
            LocalSessionRepository(temporary.root, Json, backgroundScope, {}, {}), { log }, 3, emptyList(),
        )
        log.append("assistant/message", buildJsonObject {
            put("transcript", buildJsonArray { add(buildJsonObject { put("id", "incomplete") }) })
        })
        log.append("plan/mode", buildJsonObject { put("active", true) })
        val original = log.snapshot()
        for (legacy in listOf(false, true)) {
            val stored = LocalHarnessSession(
                id = "test", transcriptProjectedThroughSequence = -1L,
                messages = if (legacy) listOf(LocalHarnessMessage(
                    id = "old", role = "user", content = "original", createdAt = 1L,
                )) else emptyList(),
            )
            assertThrows(IllegalStateException::class.java) {
                coordinator.restoreTranscript(stored, persistedSnapshotExists = true)
            }
            assertEquals(original, log.snapshot())
        }
    }

    @Test fun aCompleteAssistantToolBatchCanCrossThePageBoundary() {
        val log = LocalSessionEventLog(File(temporary.root, "events.jsonl"), Json)
        val codec = ModelHistoryCheckpointCodec()
        repeat(SESSION_REPLAY_PAGE_SIZE - 1) { row ->
            log.append("user/message", buildJsonObject { put("content", "user-$row") })
        }
        log.append("assistant/message", buildJsonObject {
            put("role", "assistant")
            put("tool_calls", buildJsonArray {
                add(buildJsonObject {
                    put("id", "call"); put("type", "function")
                    put("function", buildJsonObject { put("name", "read"); put("arguments", "{}") })
                })
            })
        })
        log.append("tool/result", buildJsonObject { put("id", "call"); put("content", "ok") })
        val paged = restorePagedModelHistory(log, log.replayHead(), emptyList(), codec)
        assertEquals(restoreLocalModelHistory(log.snapshot(), emptyList(), codec), paged)
        assertEquals(listOf("assistant", "tool"), paged.messages.takeLast(2).map { it.getValue("role").jsonPrimitive.content })
    }

    @Test fun malformedCheckpointMetadataDoesNotHideAnOlderValidWatermark() {
        val codec = ModelHistoryCheckpointCodec()
        val events = listOf(
            LocalSessionEventLog.Event(0L, "user/message", 0L, buildJsonObject { put("content", "one") }),
            LocalSessionEventLog.Event(1L, ModelHistoryCheckpointCodec.EVENT_TYPE, 1L,
                codec.encode(emptyList(), "valid", -1L)),
            LocalSessionEventLog.Event(2L, "user/message", 2L, buildJsonObject { put("content", "two") }),
            LocalSessionEventLog.Event(3L, ModelHistoryCheckpointCodec.EVENT_TYPE, 3L, buildJsonObject {
                put("version", 2); put("messages", JsonArray(emptyList())); put("as_of_sequence", "not a cursor")
            }),
        )
        val restored = restoreLocalModelHistory(events, emptyList(), codec)
        assertEquals(listOf("one", "two"), restored.messages.map { it.getValue("content").jsonPrimitive.content })
        assertTrue(restored.checkpointRecommended)
    }
}
