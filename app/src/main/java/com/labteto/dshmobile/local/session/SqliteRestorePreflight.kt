package com.labteto.dshmobile.local.session

import android.database.sqlite.SQLiteDatabase
import com.labteto.dshmobile.harness.session.SessionMigrationRegistry
import java.io.File

/** One inventory for both admission and the additive installer. Only portable tables need a peer. */
internal object SqliteRestorePreflight {
    const val SNAPSHOT_VERSION = 2
    const val EVENT_VERSION = 7
    const val STUDIO_VERSION = 1
    val snapshots = listOf("session_snapshots", "session_summaries", "session_message_tail")
    val events = listOf(
        "session_event_cursors", "session_events", "session_projection_checkpoints",
        "local_assets", "local_asset_locations", "local_asset_references",
        "local_asset_pending_references", "session_search_blocks", "session_search_coverage",
    )
    val studio = listOf("metadata", "media")
    private val migrationTables = setOf("session_legacy_adoption", "session_legacy_imports")
    private val deviceTables = migrationTables + setOf("session_request_migration", "local_asset_backfill_progress")

    // Missing columns on earlier versions are accepted only when the owner's upgrade supplies them.
    // Unknown JSON properties are opaque data; SQL columns, unlike those properties, must be writable.
    private val fields = mapOf(
        "session_snapshots" to "id format_version updated_at revision payload",
        "session_summaries" to "id title updated_at usage_mode chat_mode group_member_count persona_id gallery_id blank summary_preview project_id lineage_id",
        "session_message_tail" to "session_id ordinal payload",
        "session_event_cursors" to "session_id next_sequence instance",
        "session_events" to "session_id sequence event_type created_at schema_version payload visible_hint",
        "session_projection_checkpoints" to "session_id checkpoint_name version instance through_sequence payload",
        "local_assets" to "asset_id relative_path media_type byte_size storage_kind state created_at",
        "local_asset_locations" to "relative_path asset_id media_type byte_size",
        "local_asset_references" to "session_id message_id asset_id reference_kind",
        "local_asset_pending_references" to "session_id message_id asset_id reference_kind",
        "session_search_blocks" to "session_id gram block",
        "session_search_coverage" to "session_id through_sequence",
        "session_legacy_adoption" to "id",
        "session_legacy_imports" to "session_id imported_sequence",
        "session_request_migration" to "id pending_vacuum",
        "local_asset_backfill_progress" to "id last_session last_sequence",
        "metadata" to "id value",
        "media" to "id session_id timestamp deleted pending payload",
    ).mapValues { it.value.split(' ').toSet() }

    fun tables(db: SQLiteDatabase): Set<String> = db.rawQuery(
        "SELECT name FROM sqlite_master WHERE type='table' AND name NOT GLOB 'sqlite_*'", null,
    ).use { rows -> buildSet { while (rows.moveToNext()) add(rows.getString(0)) } }

    private fun validateSchema(db: SQLiteDatabase, order: List<String>): Set<String> {
        val version = db.version
        val required = when (order) {
            snapshots -> {
                require(version in 1..SNAPSHOT_VERSION) { "会话快照数据库版本不兼容：$version" }
                if (version == 1) snapshots.take(2) else snapshots
            }
            events -> {
                require(version in 1..EVENT_VERSION) { "会话事件数据库版本不兼容：$version" }
                if (version < EVENT_VERSION) events.take(2) else events + listOf(
                    "session_request_migration", "local_asset_backfill_progress",
                )
            }
            studio -> {
                require(version == STUDIO_VERSION) { "媒体数据库版本不兼容：$version" }
                studio
            }
            else -> error("未知备份数据库")
        }
        val present = tables(db) - "android_metadata"
        val supported = if (order == events) order + deviceTables else order
        require(present.containsAll(required) && supported.containsAll(present)) {
            "备份表不兼容：缺少 ${required - present}，未支持 ${present - supported}"
        }
        present.forEach { table ->
            val actual = db.rawQuery("PRAGMA table_info($table)", null).use { rows ->
                buildSet { while (rows.moveToNext()) add(rows.getString(1)) }
            }
            val expected = fields.getValue(table)
            require(actual == expected || (table == "session_events" && version < EVENT_VERSION &&
                actual == expected - "visible_hint")) { "备份字段不兼容：$table" }
        }
        return present.intersect(order.toSet())
    }

    /** No helpers here: opening a SQLiteOpenHelper may create or upgrade a live database. */
    fun validate(source: File, destination: File, order: List<String>) {
        SQLiteDatabase.openDatabase(source.path, null, SQLiteDatabase.OPEN_READONLY).use { incoming ->
            val portable = validateSchema(incoming, order)
            if (order == events && !incoming.hasTranscriptHint()) {
                // Do not admit a legacy document that cannot be indexed at the next boot.
                incoming.rawQuery("SELECT 1 FROM session_events WHERE CASE WHEN json_valid(payload) " +
                    "THEN json_type(payload)!='object' ELSE 1 END LIMIT 1", null).use {
                    require(!it.moveToFirst()) { "旧版备份含无法读取的会话事件，已保留本机数据" }
                }
            }
            incoming.rawQuery("PRAGMA foreign_key_check", null).use {
                require(!it.moveToFirst()) { "备份中的数据引用不完整" }
            }
            if (!destination.exists()) return
            SQLiteDatabase.openDatabase(destination.path, null, SQLiteDatabase.OPEN_READONLY).use { local ->
                val available = validateSchema(local, order)
                require(available.containsAll(portable) && local.version >= incoming.version) {
                    "本机数据库尚未升级，不能合并此备份"
                }
                if (order == events) validateAssetIdentity(incoming, local)
            }
        }
    }

    /**
     * quick_check and foreign_key_check cannot detect an interrupted logical history. The event
     * owner writes a unique, zero-based sequence; both empty cursors and event-only sessions are
     * legal. Check the actual rows before trusting next_sequence, on export as well as admission.
     */
    fun validateHistory(snapshot: File, events: File) {
        SQLiteDatabase.openDatabase(events.path, null, SQLiteDatabase.OPEN_READONLY).use { log ->
            log.rawQuery(
                "SELECT 1 FROM session_events e LEFT JOIN session_event_cursors c ON c.session_id=e.session_id " +
                    "WHERE c.session_id IS NULL OR e.schema_version IS NOT $EVENT_SCHEMA_VERSION " +
                    "OR typeof(e.sequence)!='integer' OR e.sequence<0 OR e.sequence>=c.next_sequence LIMIT 1",
                null,
            ).use { check(!it.moveToFirst()) { "SQLite 备份的事件版本或序号不兼容" } }
            log.rawQuery(
                "SELECT 1 FROM session_event_cursors c WHERE c.next_sequence IS NOT " +
                    "(SELECT COUNT(*) FROM session_events e WHERE e.session_id=c.session_id) LIMIT 1",
                null,
            ).use { check(!it.moveToFirst()) { "SQLite 备份的会话事件不连续" } }

            SQLiteDatabase.openDatabase(snapshot.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                // Keep potentially large message windows in SQLite. Only owner fields are needed.
                db.rawQuery(
                    "SELECT id, format_version, json_extract(payload,'$.id'), " +
                        "json_extract(payload,'$.transcriptProjectedThroughSequence'), " +
                        "json_extract(payload,'$.controlProjectedThroughSequence') FROM session_snapshots",
                    null,
                ).use { rows ->
                    while (rows.moveToNext()) {
                        val id = rows.getString(0)
                        check(rows.getInt(1) == SessionMigrationRegistry.CURRENT_FORMAT_VERSION &&
                            rows.getString(2) == id) { "SQLite 备份的会话版本或身份不兼容：$id" }
                        val latest = log.rawQuery(
                            "SELECT next_sequence FROM session_event_cursors WHERE session_id=?", arrayOf(id),
                        ).use { if (it.moveToFirst()) it.getLong(0) - 1L else -1L }
                        for (column in 3..4) {
                            if (rows.isNull(column)) continue
                            val value = rows.getString(column).toLongOrNull()
                            check(value != null && value in -1L..latest) {
                                "SQLite 备份会话 $id 的投影游标无效（日志末尾 $latest）"
                            }
                        }
                    }
                }
            }
        }
    }

    private fun validateAssetIdentity(incoming: SQLiteDatabase, local: SQLiteDatabase) {
        // A verified location owns its MIME and path, not the content hash. Compare the
        // canonical and alias catalogs even when a destination file has been removed.
        val byPath = mutableMapOf<String, String>()
        val byId = mutableMapOf<String, Long>()
        fun scan(db: SQLiteDatabase, collect: Boolean) {
            val present = tables(db)
            for (table in listOf("local_assets", "local_asset_locations").filter(present::contains)) {
                db.rawQuery("SELECT relative_path,asset_id,byte_size FROM $table", null).use { rows ->
                    while (rows.moveToNext()) {
                        val path = rows.getString(0)
                        val id = rows.getString(1)
                        val size = rows.getLong(2)
                        require((byPath[path] ?: id) == id && (byId[id] ?: size) == size) {
                            "附件目录中存在路径或内容身份冲突：$path"
                        }
                        if (collect) {
                            byPath[path] = id
                            byId[id] = size
                        }
                    }
                }
            }
        }
        scan(incoming, true)
        if (byPath.isNotEmpty()) scan(local, false)
    }

    fun ownsMigrationState(db: SQLiteDatabase): Boolean {
        val present = tables(db)
        return migrationTables.any { table ->
            table in present && db.rawQuery("SELECT 1 FROM $table LIMIT 1", null).use { it.moveToFirst() }
        } || ("session_request_migration" in present && db.rawQuery(
            "SELECT 1 FROM session_request_migration WHERE pending_vacuum!=0 LIMIT 1", null,
        ).use { it.moveToFirst() })
    }

    /** Called only on a private disposable image, never the input archive or a destination. */
    fun clearForeignReceipts(image: File) {
        SQLiteDatabase.openDatabase(image.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            if (!ownsMigrationState(db) && ("local_asset_backfill_progress" !in tables(db) ||
                !db.rawQuery("SELECT 1 FROM local_asset_backfill_progress " +
                    "WHERE last_session!='' OR last_sequence!=-1 LIMIT 1", null).use { it.moveToFirst() })) return
        }
        SQLiteDatabase.openDatabase(image.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.rawQuery("PRAGMA journal_mode=DELETE", null).use {
                check(it.moveToFirst() && it.getString(0).equals("delete", true))
            }
            val present = tables(db)
            db.beginTransaction()
            try {
                migrationTables.filter(present::contains).forEach { db.execSQL("DELETE FROM $it") }
                if ("session_request_migration" in present) {
                    db.execSQL("UPDATE session_request_migration SET pending_vacuum=0 WHERE pending_vacuum!=0")
                }
                if ("local_asset_backfill_progress" in present) {
                    db.execSQL("UPDATE local_asset_backfill_progress SET last_session='',last_sequence=-1 " +
                        "WHERE last_session!='' OR last_sequence!=-1")
                }
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        }
    }
}
