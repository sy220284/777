package com.labteto.dshmobile.local.session

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.labteto.dshmobile.harness.session.SessionEvent
import com.labteto.dshmobile.local.attachment.SqliteAssetEventIndex
import com.labteto.dshmobile.local.model.LocalRequestMessageSurfaceState
import com.labteto.dshmobile.local.model.encodeLocalRequestMessageSurface
import com.labteto.dshmobile.local.model.stableJsonSha256
import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** Persistent row format, independent of SQLiteOpenHelper database migrations. */
internal const val EVENT_SCHEMA_VERSION = 1

/** SQL counterpart of isVisibleTranscriptCandidate for old stores without the derived column.
 * Inspect top-level fields only: nested tool/request data is not a transcript event. */
internal const val LEGACY_TRANSCRIPT_HINT_SQL = """
    CASE WHEN event_type IN ('chat/active-transcript','work/active-transcript',
        'session/transcript-projection-baseline','session/transcript-migration-baseline') THEN 1
    WHEN json_type(payload, '$.transcript') IS NOT NULL THEN 1
    WHEN event_type='assistant/message' AND json_type(payload, '$.replaces') IS NOT NULL THEN 1
    WHEN event_type='$LOCAL_AGENT_INBOX_EVENT_TYPE' AND json_extract(payload, '$.action')='$LOCAL_QUEUED_USER_TIMELINE_ACTION'
        AND json_type(payload, '$.transcript_delta') IS NOT NULL THEN 1
    ELSE 0 END
"""

internal fun SQLiteDatabase.hasTranscriptHint(): Boolean =
    rawQuery("PRAGMA table_info(session_events)", null).use { rows ->
        while (rows.moveToNext()) if (rows.getString(1) == "visible_hint") return@use true
        false
    }

/**
 * SQLite implementation of the append-only Session Event persistence primitive.
 *
 * The row and sequence cursor commit in one WAL transaction. This is intentionally
 * independent of the existing JSONL adapter until its repair, export and projection
 * consumers can all be cut over together; an incomplete dual-write is not safe.
 */
class SqliteSessionEventDatabase(
    context: Context,
    private val json: Json,
    name: String = "local_session_events_v1.db",
    private val clock: () -> Long = System::currentTimeMillis,
) : SQLiteOpenHelper(context, name, null, 7) {
    private val searchBlockIndex = SqliteSessionSearchBlockIndex(json)
    init { setWriteAheadLoggingEnabled(true) }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE session_event_cursors (" +
                "session_id TEXT PRIMARY KEY NOT NULL, " +
                "next_sequence INTEGER NOT NULL, " +
                "instance TEXT NOT NULL)"
        )
        db.execSQL(
            "CREATE TABLE session_events (" +
                "session_id TEXT NOT NULL REFERENCES session_event_cursors(session_id) ON DELETE CASCADE, " +
                "sequence INTEGER NOT NULL, event_type TEXT NOT NULL, " +
                "created_at INTEGER NOT NULL, schema_version INTEGER NOT NULL, " +
                "payload TEXT NOT NULL, visible_hint INTEGER NOT NULL DEFAULT 0, " +
                "PRIMARY KEY(session_id, sequence))"
        )
        db.execSQL(
            "CREATE INDEX session_event_type_latest " +
                "ON session_events(session_id, event_type, sequence DESC)"
        )
        createCheckpointTable(db)
        createVisibleEventIndex(db)
        SqliteAssetEventIndex.createSchema(db)
        searchBlockIndex.createSchema(db)
        createRequestMigrationMarker(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        require(oldVersion in 1..6 && newVersion == 7) {
            "不支持的会话事件数据库版本：$oldVersion -> $newVersion"
        }
        // Idempotent even if an older pilot schema omitted this table.
        createCheckpointTable(db)

        // Two unmerged draft schemas used version=3: one added visible_hint,
        // the other introduced assets. Detect actual column presence instead
        // of assuming the version number uniquely identifies those drafts.
        if (!db.hasTranscriptHint()) {
            db.execSQL("ALTER TABLE session_events ADD COLUMN visible_hint INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE session_events SET visible_hint=1 WHERE $LEGACY_TRANSCRIPT_HINT_SQL")
        }
        createVisibleEventIndex(db)
        SqliteAssetEventIndex.createSchema(db)
        searchBlockIndex.createSchema(db)
        createRequestMigrationMarker(db)
        // V6 already stores validated request/message-surface deltas with base_surface_seq.
        // Re-running the V5 full-message migration would reject valid V6 data and
        // prevent opening the Session database. V7 only adds asset projections.
        if (oldVersion <= 5) migrateLegacyRequestMessages(db)
    }

    /**
     * One transactional V5 -> V6 rewrite: preserve event identity, sequence, payload digest
     * and every header/attempt reference. Only repeated message-array bytes are removed.
     * On process death SQLite rolls the entire upgrade back to V5 automatically.
     *
     * The derivative search postings must be regenerated from the new smaller payloads.
     * Reindexing remains lazy so startup does not synchronously rebuild every n-gram.
     */
    private fun migrateLegacyRequestMessages(db: SQLiteDatabase) {
        var previousSession: String? = null
        var previous: LocalRequestMessageSurfaceState? = null
        var changed = 0
        db.rawQuery(
            "SELECT session_id,sequence,payload FROM session_events " +
                "WHERE event_type='request/message-surface' ORDER BY session_id,sequence",
            null,
        ).use { rows ->
            while (rows.moveToNext()) {
                val session = rows.getString(0)
                val sequence = rows.getLong(1)
                if (session != previousSession) {
                    previousSession = session
                    previous = null
                }
                val original = json.parseToJsonElement(rows.getString(2)).jsonObject
                val (encoded, state) = compactLegacyMessageSurface(
                    session, sequence, original, previous,
                )
                if (encoded != original) {
                    db.execSQL(
                        "UPDATE session_events SET payload=? WHERE session_id=? AND sequence=?",
                        arrayOf<Any>(encoded.toString(), session, sequence),
                    )
                    changed++
                }
                previous = state
            }
        }
        if (changed > 0) {
            db.delete("session_search_blocks", null, null)
            db.delete("session_search_coverage", null, null)
            db.execSQL("UPDATE session_request_migration SET pending_vacuum=1 WHERE id=1")
        }
    }

    private fun compactLegacyMessageSurface(
        sessionId: String,
        sequence: Long,
        source: JsonObject,
        previous: LocalRequestMessageSurfaceState?,
    ): Pair<JsonObject, LocalRequestMessageSurfaceState> {
        val array = source["messages"] as? JsonArray
            ?: error("旧请求消息面缺少 messages：$sessionId/$sequence")
        val messages = array.map { element ->
            element as? JsonObject
                ?: error("旧请求消息面包含非法对象：$sessionId/$sequence")
        }
        val digest = (source["digest"] as? JsonPrimitive)?.contentOrNull
            ?: error("旧请求消息面缺少摘要：$sessionId/$sequence")
        check(stableJsonSha256(JsonArray(messages)) == digest) {
            "旧请求消息摘要不匹配，停止迁移：$sessionId/$sequence"
        }
        val redacted = (source["redacted"] as? JsonPrimitive)?.booleanOrNull ?: false
        val encoded = encodeLocalRequestMessageSurface(
            messages, digest, redacted, previous,
        )
        return (if (encoded.bytesSaved > 0) encoded.payload else source) to
            LocalRequestMessageSurfaceState(sequence, messages, digest, encoded.depth, redacted)
    }

    private fun createRequestMigrationMarker(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS session_request_migration (" +
            "id INTEGER PRIMARY KEY NOT NULL CHECK(id=1), " +
            "pending_vacuum INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("INSERT OR IGNORE INTO session_request_migration(id,pending_vacuum) VALUES(1,0)")
    }

    /** Called by one-time startup storage maintenance after V6 upgrade commits. */
    internal fun needsRequestVacuum(): Boolean = readableDatabase.rawQuery(
        "SELECT pending_vacuum FROM session_request_migration WHERE id=1", null,
    ).use { it.moveToFirst() && it.getInt(0) == 1 }

    internal fun finishRequestVacuum() {
        writableDatabase.execSQL("UPDATE session_request_migration SET pending_vacuum=0 WHERE id=1")
    }

    private fun createVisibleEventIndex(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS session_events_visible_recent " +
                "ON session_events(session_id,visible_hint,sequence DESC)"
        )
    }

    private fun isVisibleTranscriptCandidate(type: String, data: JsonObject): Boolean =
        "transcript" in data ||
            (type == LOCAL_AGENT_INBOX_EVENT_TYPE &&
                (data["action"] as? JsonPrimitive)?.contentOrNull ==
                    LOCAL_QUEUED_USER_TIMELINE_ACTION &&
                "transcript_delta" in data) ||
            (type == "assistant/message" && "replaces" in data) ||
            type == "chat/active-transcript" || type == "work/active-transcript" ||
            type == "session/transcript-projection-baseline" ||
            type == "session/transcript-migration-baseline"

    private fun createCheckpointTable(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS session_projection_checkpoints (" +
                "session_id TEXT NOT NULL REFERENCES session_event_cursors(session_id) ON DELETE CASCADE, " +
                "checkpoint_name TEXT NOT NULL, version INTEGER NOT NULL, " +
                "instance TEXT NOT NULL, through_sequence INTEGER NOT NULL, " +
                "payload TEXT NOT NULL, PRIMARY KEY(session_id, checkpoint_name))"
        )
    }

    fun append(sessionId: String, type: String, data: JsonObject): SessionEvent =
        appendBatch(sessionId, listOf(type to data)).single()

    /**
     * Atomic bounded append. One SQLite WAL transaction reserves the whole contiguous
     * sequence range, then commits every event (or none). Independent readers can
     * continue reading the previous WAL snapshot while this writer commits.
     */
    fun appendBatch(
        sessionId: String,
        entries: List<Pair<String, JsonObject>>,
    ): List<SessionEvent> {
        validateSessionId(sessionId)
        require(entries.size in 1..MAX_BATCH) { "事件批量写入数量越界" }
        require(entries.all { (type, _) -> type.isNotBlank() && type.length <= MAX_TYPE_LENGTH }) {
            "事件类型不合法"
        }
        val mutation = SqliteSessionConsistencyGate.acquireMutation()
        try {
        val database = writableDatabase
        database.beginTransactionNonExclusive()
        try {
            database.insertWithOnConflict(
                "session_event_cursors", null, ContentValues().apply {
                    put("session_id", sessionId)
                    put("next_sequence", 0L)
                    put("instance", UUID.randomUUID().toString())
                }, SQLiteDatabase.CONFLICT_IGNORE,
            )
            val startSequence = database.rawQuery(
                "SELECT next_sequence FROM session_event_cursors WHERE session_id=?",
                arrayOf(sessionId),
            ).use { rows ->
                check(rows.moveToFirst()) { "缺少会话事件游标：$sessionId" }
                rows.getLong(0)
            }
            check(startSequence >= 0L && startSequence <= Long.MAX_VALUE - entries.size) {
                "会话事件序号已耗尽"
            }
            val nextSequence = startSequence + entries.size
            check(database.update(
                "session_event_cursors",
                ContentValues().apply { put("next_sequence", nextSequence) },
                "session_id=?", arrayOf(sessionId),
            ) == 1) { "事件序号更新失败：$sessionId" }
            val written = entries.mapIndexed { index, (type, payload) ->
                val sequence = startSequence + index
                val createdAt = clock()
                database.insertOrThrow("session_events", null, ContentValues().apply {
                    put("session_id", sessionId)
                    put("sequence", sequence)
                    put("event_type", type)
                    put("created_at", createdAt)
                    put("schema_version", EVENT_SCHEMA_VERSION)
                    put("payload", payload.toString())
                    put("visible_hint", if (isVisibleTranscriptCandidate(type, payload)) 1 else 0)
                })
                SqliteAssetEventIndex.indexCommittedMessageAssets(
                    database, sessionId, sequence, type, payload,
                )
                SessionEvent(sequence, type, createdAt, payload)
            }
            // The block index is derived and commits with its EventLog sequence.
            // A killed process can never publish indexed content without its facts.
            searchBlockIndex.appended(database, sessionId, startSequence, written)
            database.setTransactionSuccessful()
            return written
        } finally {
            database.endTransaction()
        }
        } finally { mutation.unlock() }
    }

    /**
     * Completion is stored in the Event database, not a detached preference file.
     * Deleted sessions must never be resurrected from retained legacy source files,
     * and a lost/recreated SQLite database must not inherit a stale migration marker.
     */
    internal fun legacyAdoptionFinished(): Boolean {
        val db = readableDatabase
        val table = db.rawQuery(
            "SELECT 1 FROM sqlite_master WHERE type='table' AND name='session_legacy_adoption'",
            null,
        ).use { it.moveToFirst() }
        if (!table) return false
        return db.rawQuery("SELECT 1 FROM session_legacy_adoption WHERE id=1", null)
            .use { it.moveToFirst() }
    }

    internal fun finishLegacyAdoption() {
        val mutation = SqliteSessionConsistencyGate.acquireMutation()
        try {
            val db = writableDatabase
            db.beginTransactionNonExclusive()
            try {
                db.execSQL("CREATE TABLE IF NOT EXISTS session_legacy_adoption (" +
                    "id INTEGER PRIMARY KEY NOT NULL CHECK(id=1))")
                db.execSQL("INSERT OR IGNORE INTO session_legacy_adoption(id) VALUES (1)")
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        } finally { mutation.unlock() }
    }

    internal fun legacyImportCommitted(sessionId: String): Boolean {
        validateSessionId(sessionId)
        val db = readableDatabase
        val table = db.rawQuery(
            "SELECT 1 FROM sqlite_master WHERE type='table' AND name='session_legacy_imports'",
            null,
        ).use { it.moveToFirst() }
        if (!table) return false
        return db.rawQuery(
            "SELECT 1 FROM session_legacy_imports WHERE session_id=?",
            arrayOf(sessionId),
        ).use { it.moveToFirst() }
    }

    internal fun importLegacyEvents(sessionId: String, legacy: LocalSessionEventLog) {
        validateSessionId(sessionId)
        val mutation = SqliteSessionConsistencyGate.acquireMutation()
        try {
            val db = writableDatabase
            db.beginTransactionNonExclusive()
            try {
                db.execSQL("CREATE TABLE IF NOT EXISTS session_legacy_imports (" +
                    "session_id TEXT PRIMARY KEY NOT NULL, imported_sequence INTEGER NOT NULL)")
                val imported = db.rawQuery(
                    "SELECT imported_sequence FROM session_legacy_imports WHERE session_id=?",
                    arrayOf(sessionId),
                ).use { rows -> if (rows.moveToFirst()) rows.getLong(0) else null }
                val historicalLatest = legacy.latestSequence()
                if (imported != null) {
                    check(imported == historicalLatest && latestSequence(sessionId) >= imported) {
                        "旧会话 $sessionId 已迁移后源文件发生变化；保留双份数据并停止启动"
                    }
                    db.setTransactionSuccessful()
                    return
                }
                val occupied = db.rawQuery(
                    "SELECT 1 FROM session_event_cursors WHERE session_id=?",
                    arrayOf(sessionId),
                ).use { it.moveToFirst() }
                check(!occupied) {
                    "会话 $sessionId 同时存在旧文件和未登记的 SQLite 事件；禁止自动覆盖或合并"
                }
                db.insertOrThrow("session_event_cursors", null, ContentValues().apply {
                    put("session_id", sessionId)
                    put("next_sequence", 0L)
                    put("instance", UUID.randomUUID().toString())
                })
                var expected = 0L
                var previousRequest: LocalRequestMessageSurfaceState? = null
                legacy.forEachAfter(-1L) { event ->
                    check(event.sequence == expected) {
                        "旧事件序号不连续，停止迁移 $sessionId：预期 $expected，实际 ${event.sequence}"
                    }
                    val payload = if (event.type == "request/message-surface") {
                        val (encoded, state) = compactLegacyMessageSurface(
                            sessionId, event.sequence, event.data, previousRequest,
                        )
                        previousRequest = state
                        encoded
                    } else event.data
                    db.insertOrThrow("session_events", null, ContentValues().apply {
                        put("session_id", sessionId)
                        put("sequence", event.sequence)
                        put("event_type", event.type)
                        put("created_at", event.createdAt)
                        put("schema_version", EVENT_SCHEMA_VERSION)
                        put("payload", payload.toString())
                        put("visible_hint", if (isVisibleTranscriptCandidate(event.type, event.data)) 1 else 0)
                    })
                    // Legacy sessions may be imported after the ordered historical
                    // backfill cursor passed their IDs. Index their references
                    // in this same migration transaction so they cannot be lost.
                    SqliteAssetEventIndex.indexCommittedMessageAssets(
                        db, sessionId, event.sequence, event.type, payload,
                    )
                    expected++
                }
                check(expected - 1L == historicalLatest) {
                    "旧会话 $sessionId 事件不完整，迁移事务已撤销"
                }
                db.update("session_event_cursors", ContentValues().apply {
                    put("next_sequence", expected)
                }, "session_id=?", arrayOf(sessionId))
                db.insertOrThrow("session_legacy_imports", null, ContentValues().apply {
                    put("session_id", sessionId)
                    put("imported_sequence", historicalLatest)
                })
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        } finally { mutation.unlock() }
    }

    /** Source generations allow derived Work reports to detect deletion/recreation and append. */
    internal fun historicalSources(): List<LocalHistoricalSessionSource> =
        readableDatabase.rawQuery(
            "SELECT session_id,instance,next_sequence FROM session_event_cursors ORDER BY session_id",
            null,
        ).use { rows ->
            buildList {
                while (rows.moveToNext()) {
                    val next = rows.getLong(2)
                    add(LocalHistoricalSessionSource(
                        id = rows.getString(0), identity = rows.getString(1),
                        size = next, modifiedAt = next,
                    ))
                }
            }
        }

    fun sessionCount(): Int = readableDatabase.rawQuery(
        "SELECT COUNT(*) FROM session_event_cursors", null,
    ).use { cursor -> if (cursor.moveToFirst()) cursor.getInt(0) else 0 }

    fun latestSequence(sessionId: String): Long =
        nextSequence(sessionId)?.minus(1L) ?: -1L

    fun instance(sessionId: String): String? {
        validateSessionId(sessionId)
        return readableDatabase.rawQuery(
            "SELECT instance FROM session_event_cursors WHERE session_id=?",
            arrayOf(sessionId),
        ).use { rows -> if (rows.moveToFirst()) rows.getString(0) else null }
    }

    private fun nextSequence(sessionId: String): Long? {
        validateSessionId(sessionId)
        return readableDatabase.rawQuery(
            "SELECT next_sequence FROM session_event_cursors WHERE session_id=?",
            arrayOf(sessionId),
        ).use { rows -> if (rows.moveToFirst()) rows.getLong(0) else null }
    }

    fun latest(
        sessionId: String,
        type: String,
        beforeSequenceExclusive: Long = Long.MAX_VALUE,
    ): SessionEvent? {
        validateSessionId(sessionId)
        return readableDatabase.rawQuery(
            "SELECT sequence,event_type,created_at,schema_version,payload " +
                "FROM session_events WHERE session_id=? AND event_type=? " +
                "AND sequence<? ORDER BY sequence DESC LIMIT 1",
            arrayOf(sessionId, type, beforeSequenceExclusive.toString()),
        ).use { rows -> if (rows.moveToFirst()) readEvent(rows) else null }
    }

    fun pageBeforeNewestFirst(
        sessionId: String, beforeSequenceExclusive: Long = Long.MAX_VALUE, limit: Int = 80,
    ): List<SessionEvent> {
        validateSessionId(sessionId)
        require(limit in 1..MAX_PAGE) { "事件分页大小不合法" }
        return queryPage(
            "SELECT sequence,event_type,created_at,schema_version,payload " +
                "FROM session_events WHERE session_id=? AND sequence<? " +
                "ORDER BY sequence DESC LIMIT ?",
            arrayOf(sessionId, beforeSequenceExclusive.toString(), limit.toString()),
        )
    }

    /**
     * Indexed transcript paging skips irrelevant tool, model and Work ledger
     * rows without decoding them. Rewrite boundaries and replacement markers
     * remain visible even with empty transcript payloads.
     */
    fun pageVisibleBeforeNewestFirst(
        sessionId: String, beforeSequenceExclusive: Long = Long.MAX_VALUE, limit: Int = 80,
    ): List<SessionEvent> {
        validateSessionId(sessionId)
        require(limit in 1..MAX_PAGE) { "事件分页大小不合法" }
        return queryPage(
            "SELECT sequence,event_type,created_at,schema_version,payload " +
                "FROM session_events WHERE session_id=? AND visible_hint=1 AND sequence<? " +
                "ORDER BY sequence DESC LIMIT ?",
            arrayOf(sessionId, beforeSequenceExclusive.toString(), limit.toString()),
        )
    }

    /** Read the cursor and generation atomically, never from two different incarnations. */
    internal fun replayHead(sessionId: String): LocalSessionReplayHead {
        validateSessionId(sessionId)
        return readableDatabase.rawQuery(
            "SELECT next_sequence,instance FROM session_event_cursors WHERE session_id=?",
            arrayOf(sessionId),
        ).use { rows ->
            if (!rows.moveToFirst()) LocalSessionReplayHead(-1L, null)
            else LocalSessionReplayHead(rows.getLong(0) - 1L, rows.getString(1))
        }
    }

    /** Keyset paging; null types selects the native visibility index, not the full archive. */
    internal fun replayPage(
        sessionId: String,
        after: Long,
        through: Long,
        types: Set<String>?,
    ): List<SessionEvent> {
        validateSessionId(sessionId)
        require(after >= -1L && through >= after)
        val filter = if (types == null) {
            "visible_hint=1"
        } else {
            require(types.size in 1..32)
            "event_type IN (" + types.joinToString(",") { "?" } + ")"
        }
        return queryPage(
            "SELECT sequence,event_type,created_at,schema_version,payload FROM session_events " +
                "WHERE session_id=? AND sequence>? AND sequence<=? AND $filter " +
                "ORDER BY sequence ASC LIMIT $SESSION_REPLAY_PAGE_SIZE",
            arrayOf(sessionId, after.toString(), through.toString(), *types.orEmpty().toTypedArray()),
        )
    }

    /** Work/tool projections legitimately read up to 4096 events; ordinary UI pages stay at 200. */
    fun pageBeforeChronological(
        sessionId: String, beforeSequenceExclusive: Long = Long.MAX_VALUE, limit: Int = 80,
    ): List<SessionEvent> {
        validateSessionId(sessionId)
        require(limit in 1..LOCAL_SESSION_PROJECTION_WINDOW_MAX) { "工作状态投影读取数量越界" }
        return queryPage(
            "SELECT sequence,event_type,created_at,schema_version,payload FROM (" +
                "SELECT sequence,event_type,created_at,schema_version,payload " +
                "FROM session_events WHERE session_id=? AND sequence<? " +
                "ORDER BY sequence DESC LIMIT ?) ORDER BY sequence ASC",
            arrayOf(sessionId, beforeSequenceExclusive.toString(), limit.toString()),
        )
    }

    fun pageAfter(
        sessionId: String, sequenceExclusive: Long, limit: Int = 80,
    ): List<SessionEvent> {
        validateSessionId(sessionId)
        require(limit in 1..MAX_PAGE) { "事件分页大小不合法" }
        return queryPage(
            "SELECT sequence,event_type,created_at,schema_version,payload " +
                "FROM session_events WHERE session_id=? AND sequence>? " +
                "ORDER BY sequence ASC LIMIT ?",
            arrayOf(sessionId, sequenceExclusive.toString(), limit.toString()),
        )
    }

    /** Only replay event kinds interpreted by Chat/Work control reducers.
     * SQL uses (session_id,event_type,sequence) and preserves global event order.
     */
    fun selectTypesAfter(
        sessionId: String, sequenceExclusive: Long, types: Set<String>,
    ): List<SessionEvent> {
        validateSessionId(sessionId)
        require(types.isNotEmpty() && types.size <= 32) { "控制事件类型集合不合法" }
        val columns = List(types.size) { "?" }.joinToString(",")
        return queryPage(
            "SELECT sequence,event_type,created_at,schema_version,payload " +
                "FROM session_events WHERE session_id=? AND event_type IN ($columns) " +
                "AND sequence>? ORDER BY sequence ASC",
            arrayOf(sessionId, *types.toTypedArray(), sequenceExclusive.toString()),
        )
    }

    internal fun forEachOfTypesAfter(
        sessionId: String, sequenceExclusive: Long, types: Set<String>, visitor: (SessionEvent) -> Unit,
    ) {
        validateSessionId(sessionId)
        require(types.isNotEmpty() && types.size <= 32) { "控制事件类型集合不合法" }
        val columns = List(types.size) { "?" }.joinToString(",")
        readableDatabase.rawQuery(
            "SELECT sequence,event_type,created_at,schema_version,payload FROM session_events " +
                "WHERE session_id=? AND event_type IN ($columns) AND sequence>? ORDER BY sequence ASC",
            arrayOf(sessionId, *types.toTypedArray(), sequenceExclusive.toString()),
        ).use { rows -> while (rows.moveToNext()) visitor(readEvent(rows)) }
    }

    /**
     * Stream without loading the complete event archive into a Kotlin collection.
     * The SQLite cursor is read-only and remains valid alongside one WAL writer.
     */
    fun forEachAfter(
        sessionId: String, sequenceExclusive: Long, visit: (SessionEvent) -> Unit,
    ) {
        validateSessionId(sessionId)
        readableDatabase.rawQuery(
            "SELECT sequence,event_type,created_at,schema_version,payload " +
                "FROM session_events WHERE session_id=? AND sequence>? ORDER BY sequence ASC",
            arrayOf(sessionId, sequenceExclusive.toString()),
        ).use { rows ->
            while (rows.moveToNext()) visit(readEvent(rows))
        }
    }

    /**
     * A derived checkpoint must belong to this exact durable event generation.
     * Deleting/resetting a session invalidates its old checkpoint automatically via
     * the FK and the random instance token, including delete-then-recreate races.
     */
    internal fun readProjectionCheckpoint(
        sessionId: String, name: String, version: Int,
    ): LocalSessionProjectionCheckpoint? {
        validateSessionId(sessionId)
        validateCheckpointName(name)
        return readableDatabase.rawQuery(
            "SELECT c.version,c.instance,c.through_sequence,c.payload " +
                "FROM session_projection_checkpoints c " +
                "JOIN session_event_cursors e ON e.session_id=c.session_id " +
                "WHERE c.session_id=? AND c.checkpoint_name=? AND c.version=? " +
                "AND c.instance=e.instance AND c.through_sequence<e.next_sequence",
            arrayOf(sessionId, name, version.toString()),
        ).use { rows ->
            if (rows.moveToFirst()) LocalSessionProjectionCheckpoint(
                version = rows.getInt(0),
                identity = rows.getString(1),
                throughSequence = rows.getLong(2),
                payload = rows.getString(3),
            ) else null
        }
    }

    internal fun writeProjectionCheckpoint(
        sessionId: String, name: String, checkpoint: LocalSessionProjectionCheckpoint,
    ): Boolean {
        validateSessionId(sessionId)
        validateCheckpointName(name)
        require(checkpoint.payload.toByteArray(Charsets.UTF_8).size <= MAX_CHECKPOINT_BYTES) {
            "投影检查点超过 8 MiB 上限"
        }
        val mutation = SqliteSessionConsistencyGate.acquireMutation()
        try {
        val db = writableDatabase
        db.beginTransactionNonExclusive()
        try {
            val identity = db.rawQuery(
                "SELECT instance,next_sequence FROM session_event_cursors WHERE session_id=?",
                arrayOf(sessionId),
            ).use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) to cursor.getLong(1) else null
            } ?: return false
            if (checkpoint.identity != identity.first ||
                checkpoint.throughSequence < -1L ||
                checkpoint.throughSequence >= identity.second
            ) return false
            val previousSequence = db.rawQuery(
                "SELECT version,instance,through_sequence FROM session_projection_checkpoints " +
                    "WHERE session_id=? AND checkpoint_name=?",
                arrayOf(sessionId, name),
            ).use { cursor ->
                if (cursor.moveToFirst()) Triple(
                    cursor.getInt(0), cursor.getString(1), cursor.getLong(2),
                ) else null
            }
            if (previousSequence != null &&
                previousSequence.first == checkpoint.version &&
                previousSequence.second == checkpoint.identity &&
                previousSequence.third > checkpoint.throughSequence
            ) return false
            val values = ContentValues().apply {
                put("session_id", sessionId)
                put("checkpoint_name", name)
                put("version", checkpoint.version)
                put("instance", checkpoint.identity)
                put("through_sequence", checkpoint.throughSequence)
                put("payload", checkpoint.payload)
            }
            val updated = db.update(
                "session_projection_checkpoints", values,
                "session_id=? AND checkpoint_name=?", arrayOf(sessionId, name),
            )
            if (updated == 0) db.insertOrThrow("session_projection_checkpoints", null, values)
            db.setTransactionSuccessful()
            return true
        } finally {
            db.endTransaction()
        }
        } finally { mutation.unlock() }
    }

    /** Cross-process writer lease for process-loss repair and semantic rewrite. */
    fun <T> withWriterLease(block: () -> T): T {
        val mutation = SqliteSessionConsistencyGate.acquireMutation()
        try {
            val db = writableDatabase
            db.beginTransactionNonExclusive()
            try {
                val result = block()
                db.setTransactionSuccessful()
                return result
            } finally { db.endTransaction() }
        } finally { mutation.unlock() }
    }

    /** The cursor is valid only for the duration of the consumer callback. */
    fun <T> withEvents(sessionId: String, block: (Sequence<SessionEvent>) -> T): T {
        validateSessionId(sessionId)
        return readableDatabase.rawQuery(
            "SELECT sequence,event_type,created_at,schema_version,payload " +
                "FROM session_events WHERE session_id=? ORDER BY sequence ASC",
            arrayOf(sessionId),
        ).use { cursor ->
            block(sequence {
                while (cursor.moveToNext()) yield(readEvent(cursor))
            })
        }
    }

    fun latestMatching(
        sessionId: String,
        types: Set<String>,
        beforeSequenceExclusive: Long = Long.MAX_VALUE,
        predicate: (JsonObject) -> Boolean,
    ): SessionEvent? {
        validateSessionId(sessionId)
        require(types.isNotEmpty()) { "事件类型集合不能为空" }
        var before = beforeSequenceExclusive
        while (true) {
            val page = typedPageBefore(sessionId, types, before, MAX_PAGE)
            if (page.isEmpty()) return null
            page.firstOrNull { predicate(it.data) }?.let { return it }
            before = page.last().sequence
        }
    }

    fun <K> latestMatchingByKey(
        sessionId: String,
        types: Set<String>,
        requiredKeys: Set<K>,
        keyOf: (SessionEvent) -> K?,
    ): Map<K, SessionEvent> {
        if (requiredKeys.isEmpty()) return emptyMap()
        require(types.isNotEmpty()) { "事件类型集合不能为空" }
        val remaining = requiredKeys.toMutableSet()
        val found = linkedMapOf<K, SessionEvent>()
        var before = Long.MAX_VALUE
        while (remaining.isNotEmpty()) {
            val page = typedPageBefore(sessionId, types, before, MAX_PAGE)
            if (page.isEmpty()) break
            page.forEach { event ->
                val key = keyOf(event)
                if (key != null && remaining.remove(key)) found[key] = event
            }
            before = page.last().sequence
        }
        return found
    }

    private fun typedPageBefore(
        sessionId: String, types: Set<String>, before: Long, limit: Int,
    ): List<SessionEvent> {
        validateSessionId(sessionId)
        require(types.isNotEmpty()) { "事件类型集合不能为空" }
        val placeholders = List(types.size) { "?" }.joinToString(",")
        return queryPage(
            "SELECT sequence,event_type,created_at,schema_version,payload " +
                "FROM session_events WHERE session_id=? AND event_type IN ($placeholders) " +
                "AND sequence<? ORDER BY sequence DESC LIMIT ?",
            arrayOf(sessionId, *types.toTypedArray(), before.toString(), limit.toString()),
        )
    }

    fun search(sessionId: String, query: String, limit: Int, afterSequence: Long): String {
        require(query.isNotBlank()) { "搜索内容不能为空" }
        validateSessionId(sessionId)
        // Historical v4 events are indexed once on demand; new writes index in
        // the EventLog transaction. This index can be discarded and rebuilt.
        val mutation = SqliteSessionConsistencyGate.acquireMutation()
        try {
            searchBlockIndex.ensureIndexed(writableDatabase, sessionId)
        } finally { mutation.unlock() }
        val fallback = {
            readableDatabase.rawQuery(
                "SELECT sequence,event_type,created_at,schema_version,payload " +
                    "FROM session_events WHERE session_id=? AND sequence>? ORDER BY sequence ASC",
                arrayOf(sessionId, afterSequence.toString()),
            )
        }
        val matches = mutableListOf<String>()
        val budget = 32 * 1024
        var used = 0
        var lastSequence = afterSequence
        var more = false
        (searchBlockIndex.candidates(readableDatabase, sessionId, query, afterSequence)
            ?: fallback()).use { rows ->
            while (rows.moveToNext()) {
                val event = readEvent(rows)
                val encoded = json.encodeToString(SessionEvent.serializer(), event)
                // Grams are only an accelerator. Verify the exact existing
                // substring semantics, including case-folding and JSON escaping.
                if (!encoded.contains(query, ignoreCase = true)) continue
                if (matches.size >= limit.coerceIn(1, 200) || used >= budget) {
                    more = true
                    break
                }
                val line = "${event.sequence}: " + encoded.take(2048)
                if (used + line.length < budget) {
                    matches += line
                    used += line.length + 1
                    lastSequence = event.sequence
                } else {
                    more = true
                    break
                }
            }
        }
        if (matches.isEmpty()) return "未找到会话事件"
        return matches.joinToString("\n") +
            if (more) "\n[结果已分页；继续调用 session_event_search，并传 after_sequence=$lastSequence]" else ""
    }

    /** Maintenance-only: discard and rebuild the derivative, never touch facts. */
    internal fun rebuildSearchIndex(sessionId: String) {
        validateSessionId(sessionId)
        val mutation = SqliteSessionConsistencyGate.acquireMutation()
        try { searchBlockIndex.rebuild(writableDatabase, sessionId) }
        finally { mutation.unlock() }
    }

    fun tail(sessionId: String, limit: Int): String {
        val items = pageBeforeNewestFirst(sessionId, limit = limit.coerceIn(1, 200))
        if (items.isEmpty()) return "会话事件日志为空"
        return items.asReversed().joinToString("\n") {
            json.encodeToString(SessionEvent.serializer(), it).take(2048)
        }
    }

    fun read(sessionId: String, sequence: Long, before: Int, after: Int, offsetChars: Int): String {
        val start = (sequence - before.coerceIn(0, 100)).coerceAtLeast(0L)
        val end = (sequence + after.coerceIn(0, 100)).coerceAtLeast(sequence)
        val out = mutableListOf<String>()
        readableDatabase.rawQuery(
            "SELECT sequence,event_type,created_at,schema_version,payload " +
                "FROM session_events WHERE session_id=? AND sequence>=? AND sequence<=? " +
                "ORDER BY sequence ASC",
            arrayOf(sessionId, start.toString(), end.toString()),
        ).use { rows ->
            while (rows.moveToNext()) {
                out += json.encodeToString(SessionEvent.serializer(), readEvent(rows))
            }
        }
        if (out.isEmpty()) return "事件不存在：$sequence"
        val payload = out.joinToString("\n")
        val offset = offsetChars.coerceAtLeast(0)
        if (offset >= payload.length) return "事件读取游标超出范围：$offsetChars（总字符数 ${payload.length}）"
        val page = payload.substring(offset, minOf(payload.length, offset + 30_000))
        val next = offset + page.length
        return page + if (next < payload.length) "\n[结果已分页；继续调用 session_event_read，并传 offset_chars=$next]" else ""
    }

    fun clearSession(sessionId: String) {
        validateSessionId(sessionId)
        val mutation = SqliteSessionConsistencyGate.acquireMutation()
        try { writableDatabase.delete("session_event_cursors", "session_id=?", arrayOf(sessionId)) }
        finally { mutation.unlock() }
    }

    private fun validateCheckpointName(name: String) {
        require(CHECKPOINT_PATTERN.matches(name)) { "检查点名称不合法" }
    }

    private fun queryPage(query: String, args: Array<String>): List<SessionEvent> =
        readableDatabase.rawQuery(query, args).use { rows ->
            buildList { while (rows.moveToNext()) add(readEvent(rows)) }
        }

    private fun readEvent(rows: android.database.Cursor): SessionEvent {
        val schemaVersion = rows.getInt(3)
        check(schemaVersion == EVENT_SCHEMA_VERSION) {
            "会话事件格式版本不受支持：$schemaVersion"
        }
        return SessionEvent(
            sequence = rows.getLong(0),
            type = rows.getString(1),
            createdAt = rows.getLong(2),
            data = json.parseToJsonElement(rows.getString(4)).jsonObject,
            schemaVersion = schemaVersion,
        )
    }

    private fun validateSessionId(value: String) {
        require(ID_PATTERN.matches(value)) { "会话编号不合法" }
    }

    private companion object {
        val ID_PATTERN = Regex("[A-Za-z0-9._-]{1,128}")
        val CHECKPOINT_PATTERN = Regex("[a-z0-9.-]{1,64}")
        const val MAX_TYPE_LENGTH = 256
        const val MAX_PAGE = 200
        const val MAX_BATCH = 256
        const val MAX_CHECKPOINT_BYTES = 8 * 1024 * 1024
    }
}
