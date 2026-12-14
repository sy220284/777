package com.labteto.dshmobile.local.session

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.harness.session.ModelHistoryCheckpointCodec
import com.labteto.dshmobile.local.restoreForegroundProjections
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SqliteSessionReplayPagingAndroidTest {
    @Test fun pageOneThousandEvents() = verify(1_000)
    @Test fun pageTenThousandEvents() = verify(10_000)
    @Test fun pageFiftyThousandEvents() = verify(50_000)

    private fun verify(size: Int) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "replay-${UUID.randomUUID()}.db"
        val root = File(context.cacheDir, name).apply { check(mkdirs()) }
        val scope = CoroutineScope(Dispatchers.Default)
        try {
            SqliteSessionEventDatabase(context, Json, name).use { events ->
                seed(events, size)
                val log = LocalSessionEventLog(File(root, "events"), Json, sessionId = "fixture", sqlite = events)
                val coordinator = LocalSessionCoordinator(
                    LocalSessionRepository(root, Json, scope, {}, {}), { log }, 40, emptyList(),
                )
                val initial = LocalHarnessSession(id = "fixture", controlProjectedThroughSequence = -1L,
                    transcriptProjectedThroughSequence = -1L)
                val codec = ModelHistoryCheckpointCodec()
                val start = System.nanoTime()
                val cold = restoreForegroundProjections(coordinator, log, initial, true, -1L, codec)
                val coldMs = (System.nanoTime() - start) / 1_000_000L
                // Independent oracle: only the rewrite and subsequent user/assistant rows survive.
                val expected = (size / 2 until size).filter { it == size / 2 || it % 4 == 1 || it % 4 == 2 }
                val visible = expected.takeLast(40).map { "m-$it" }
                assertEquals(visible, cold.transcript.messages.map { it.id })
                assertEquals(expected.size.toLong(), cold.transcript.index.totalMessageCount)
                assertEquals("m-${size - 2}", cold.transcript.index.latestMessageId)
                assertEquals(size - 1L, cold.transcript.projectedThroughSequence)
                assertEquals(listOf("rewritten"), cold.controls.plan)
                assertFalse(cold.controls.planMode)
                assertTrue(cold.history.checkpointRecommended)
                assertEquals(expected.map { "v-$it" }, cold.history.messages.map { it.getValue("content").jsonPrimitive.content })

                val head = cold.transcript.replayHead
                var peak = 0
                var seen = 0
                log.withReplayPages(head, -1L, types = null) { pages ->
                    pages.forEach { page -> peak = maxOf(peak, page.size); seen += page.size }
                }
                assertEquals(size / 2 + 1, seen)
                assertEquals(minOf(SESSION_REPLAY_PAGE_SIZE, seen), peak)

                // A queued fact between the materialization watermark and the checkpoint
                // event must be replayed exactly once. The checkpoint is intentionally late.
                val after = size + 1L
                log.append("plan/mode", buildJsonObject { put("active", true) })
                log.append("user/message", buildJsonObject {
                    put("content", "later")
                    put("transcript", encodeTranscriptMessages(listOf(
                        LocalHarnessMessage("later", "user", "later", createdAt = after),
                    )))
                })
                log.append(ModelHistoryCheckpointCodec.EVENT_TYPE,
                    codec.encode(cold.history.messages, "resume", head.through))
                val saved = initial.copy(
                    plan = cold.controls.plan, planMode = cold.controls.planMode,
                    controlProjectedThroughSequence = head.through, transcriptProjectedThroughSequence = head.through,
                    transcriptWindow = cold.transcript.messages, transcriptIndex = cold.transcript.index,
                )
                val warmStart = System.nanoTime()
                val warm = restoreForegroundProjections(coordinator, log, saved, true, head.through, codec)
                val warmMs = (System.nanoTime() - warmStart) / 1_000_000L
                assertEquals(visible.drop(1) + "later", warm.transcript.messages.map { it.id })
                assertEquals(expected.size + 1L, warm.transcript.index.totalMessageCount)
                assertTrue(warm.controls.planMode)
                assertEquals(cold.history.messages, warm.history.messages.dropLast(1))
                assertEquals("later", warm.history.messages.last().getValue("content").jsonPrimitive.content)
                assertEquals(size + 2L, warm.transcript.projectedThroughSequence)
                println("replay n=$size visible=$seen peakRows=$peak history=${cold.history.messages.size} " +
                    "first=${visible.first()} last=${visible.last()} coldMs=$coldMs warmMs=$warmMs")
            }
        } finally {
            scope.cancel()
            context.deleteDatabase(name)
            root.deleteRecursively()
        }
    }

    /** A synthetic archive; bulk generation keeps fixture setup out of the restore measurement. */
    private fun seed(store: SqliteSessionEventDatabase, count: Int) {
        val db = store.writableDatabase
        db.execSQL("INSERT INTO session_event_cursors VALUES ('fixture', ?, 'generation')", arrayOf(count))
        db.execSQL(
            """
            WITH RECURSIVE ids(n) AS (SELECT 0 UNION ALL SELECT n+1 FROM ids WHERE n+1 < $count)
            INSERT INTO session_events(session_id,sequence,event_type,created_at,schema_version,payload,visible_hint)
            SELECT 'fixture',n,
              CASE WHEN n=$count/2 THEN 'work/active-transcript'
                   WHEN n IN ($count/2+3,$count-1) THEN 'local/model-history-checkpoint'
                   WHEN n%4=0 THEN 'plan/mode' WHEN n%4=1 THEN 'user/message'
                   WHEN n%4=2 THEN 'assistant/message' ELSE 'step/end' END,
              n,1,
              CASE WHEN n=$count/2 THEN replace(
                '{"plan":["rewritten"],"model_history":[{"role":"user","content":"v-N"}],"transcript":[{"id":"m-N","role":"user","content":"v-N","created_at":N}]}','N',n)
                   WHEN n=$count/2+3 THEN '{"version":2,"messages":[],"as_of_sequence":-1}'
                   WHEN n=$count-1 THEN '{"version":2,"messages":[],"as_of_sequence":$count}'
                   WHEN n%4=0 THEN CASE WHEN n%8=0 THEN '{"active":true}' ELSE '{"active":false}' END
                   WHEN n%4 IN (1,2) THEN replace(replace(
                '{"role":"ROLE","content":"v-N","transcript":[{"id":"m-N","role":"ROLE","content":"v-N","created_at":N}]}',
                'ROLE',CASE WHEN n%4=1 THEN 'user' ELSE 'assistant' END),'N',n)
                   ELSE '{}' END,
              CASE WHEN n=$count/2 OR n%4 IN (1,2) THEN 1 ELSE 0 END
            FROM ids
            """.trimIndent(),
        )
    }
}
