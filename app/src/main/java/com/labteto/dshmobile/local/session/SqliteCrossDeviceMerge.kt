package com.labteto.dshmobile.local.session

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.labteto.dshmobile.local.model.LocalMediaDatabase
import com.labteto.dshmobile.local.model.LocalMediaStudioBackupSnapshot
import com.labteto.dshmobile.local.persistence.DurableFileCommit
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A deterministic, pre-install admission failure. Never catch general storage errors as conflicts. */
internal class RestoreIdentityConflict : IllegalArgumentException(
    "这份备份的记录编号与已导入的副本冲突，未合并任何记录。请核对本机已有副本。",
)

/** Ordinary Session archives may not open the Studio writer, read payloads or import
 * media, but must reserve the IDs still owning local work. Include deleted/pending
 * records too: they can return to the active collection after the import. */
internal fun reservedStudioSessions(studio: File): Set<String> {
    if (!studio.exists()) return emptySet()
    return SQLiteDatabase.openDatabase(studio.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
        db.rawQuery(
            "SELECT DISTINCT session_id FROM media WHERE session_id IS NOT NULL ORDER BY session_id",
            null,
        ).use { rows ->
            buildSet {
                while (rows.moveToNext()) rows.getString(0).takeIf(String::isNotBlank)?.let(::add)
            }
        }
    }
}

/** Crash-replayable, additive Session + Media Studio merger.
 * Never replace the running databases. A complete pair of merged images is prepared
 * and fsync'd before the first destination is installed at next process startup.
 */
internal class SqliteCrossDeviceMerge(
    private val context: Context, private val json: Json,
) {
    @Serializable private data class Plan(
        val sourceSnapshot: String, val sourceEvents: String, val sourceStudio: String?,
        val beforeSnapshot: String, val beforeEvents: String, val beforeStudio: String?,
        val afterSnapshot: String, val afterEvents: String, val afterStudio: String?,
        val studioNames: Map<String,String>, val importedCount: Int,
    )

    private fun digest(file: File): String {
        if (!Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)) return "absent"
        require(Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            "合并目标文件类型不安全：${file.path}"
        }
        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(32768)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                hash.update(buffer,0,count)
            }
        }
        return hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }
    private fun copyLive(from: File, to: File) {
        require(from.isFile && !to.exists()) { "本地数据库不存在或暂存目标重复" }
        SQLiteDatabase.openDatabase(from.path,null,SQLiteDatabase.OPEN_READWRITE).use {
            it.execSQL("VACUUM INTO ?",arrayOf(to.absolutePath))
        }
        check(to.isFile && to.length() >= 100L) { "本机数据库快照不完整" }
    }
    private fun ids(file: File, table: String, column: String): Set<String> =
        SQLiteDatabase.openDatabase(file.path,null,SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT $column FROM $table",null).use { rows ->
                buildSet { while (rows.moveToNext()) add(rows.getString(0)) }
            }
        }

    private data class Identities(val sessions: Set<String>, val media: Set<String>)

    /** A Studio receipt may outlive its session, and a revision may outlive its parent.
     * Reserve those identities on both devices before assigning any imported ID. No
     * placeholder records are created, and null owners stay in the global archive. */
    private fun identities(snapshot: File, events: File, studio: File?): Identities {
        val sessions = mutableSetOf<String>()
        // A continuation can outlive its parent. Both the live document and the catalog
        // still use that lineage for history access, even if its root row was deleted.
        if (snapshot.exists()) {
            SQLiteDatabase.openDatabase(snapshot.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.rawQuery(
                    "SELECT s.id,json_extract(s.payload,'$.parentSessionId')," +
                        "json_extract(s.payload,'$.lineageId'),c.lineage_id FROM session_snapshots s " +
                        "LEFT JOIN session_summaries c ON c.id=s.id",
                    null,
                ).use { rows ->
                    while (rows.moveToNext()) {
                        for (i in 0..3) rows.getString(i)?.takeIf(String::isNotBlank)?.let(sessions::add)
                    }
                }
            }
        }
        if (events.exists()) sessions += ids(events, "session_event_cursors", "session_id")
        if (studio == null || !studio.exists()) return Identities(sessions, emptySet())
        val media = mutableSetOf<String>()
        SQLiteDatabase.openDatabase(studio.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery(
                "SELECT id,session_id,json_extract(payload,'$.job.revisionOf')," +
                    "json_extract(payload,'$.result.revisionOf'),json_extract(payload,'$.video.revisionOf') FROM media",
                null,
            ).use { rows ->
                while (rows.moveToNext()) {
                    media.add(rows.getString(0))
                    rows.getString(1)?.takeIf(String::isNotBlank)?.let(sessions::add)
                    for (i in 2..4) rows.getString(i)?.takeIf(String::isNotBlank)?.let(media::add)
                }
            }
        }
        return Identities(sessions, media)
    }

    private fun aliases(
        domain: String, source: String, incoming: Set<String>, local: Set<String>,
    ): Map<String, String> {
        val mapped = buildMap {
            for (id in incoming) if (id in local) put(id, newId(domain, source, id))
        }
        if (mapped.values.any { it in local || it in incoming } ||
            mapped.values.size != mapped.values.toSet().size
        ) throw RestoreIdentityConflict()
        return mapped
    }

    // Never silently skip a colliding row: a new backup may carry both previously
    // imported and entirely new owners. Apply the same reservation rule to the whole pair
    // before READY and to old plans at cold start. Only hash archives with overlapping IDs.
    fun checkAliases(
        incomingSnapshot: File, incomingEvents: File, incomingStudio: File?,
        localSnapshot: File, localEvents: File, localStudio: File?, reservedSessions: Set<String>,
    ): Boolean {
        val source = identities(incomingSnapshot, incomingEvents, incomingStudio)
        val local = identities(localSnapshot, localEvents, localStudio)
        val occupied = local.sessions + reservedSessions
        val needsAlias = source.sessions.any(occupied::contains)
        if (needsAlias) {
            aliases("session", digest(incomingSnapshot) + digest(incomingEvents), source.sessions, occupied)
        }
        if (source.media.any(local.media::contains)) {
            aliases("media", digest(requireNotNull(incomingStudio)), source.media, local.media)
        }
        return needsAlias
    }

    private fun newId(domain: String, source: String, id: String) =
        UUID.nameUUIDFromBytes("777-import:$domain:$source:$id".toByteArray()).toString()
    /**
     * Rewrite only owner-declared identity slots. A message, group member, tool result or
     * future extension may have its own “id” even when its value equals the session ID.
     * Do not deserialize history into today's DTOs or recurse into arbitrary user JSON.
     */
    private fun rewriteJson(
        table: String, value: String, sessions: Map<String, String>,
        media: Map<String, String>, files: Map<String, String>,
    ): String {
        if (sessions.isEmpty() && media.isEmpty() && files.isEmpty()) return value
        if (table == "session_message_tail") return value
        val root = json.parseToJsonElement(value) as? JsonObject ?: return value
        fun JsonObject.remap(vararg fields: Pair<String, Map<String, String>>): JsonObject {
            val next = toMutableMap()
            for ((key, aliases) in fields) {
                val old = this[key] as? JsonPrimitive ?: continue
                if (old.isString) aliases[old.content]?.let { next[key] = JsonPrimitive(it) }
            }
            return JsonObject(next)
        }
        val next = when (table) {
            "session_snapshots" -> root.remap(
                "id" to sessions, "parentSessionId" to sessions, "lineageId" to sessions,
            )
            "session_events", "session_projection_checkpoints" -> root.remap(
                "sessionId" to sessions, "session_id" to sessions,
                "sourceSessionId" to sessions, "targetSessionId" to sessions,
                "parentSessionId" to sessions, "parent_session_id" to sessions,
                "lineageId" to sessions, "lineage_id" to sessions,
            )
            "media" -> {
                val record = root.remap("id" to media).toMutableMap()
                for (field in listOf("job", "result", "video")) {
                    val part = root[field] as? JsonObject ?: continue
                    record[field] = part.remap(
                        "id" to media, "sessionId" to sessions, "revisionOf" to media,
                        "fileName" to if (field == "job") emptyMap() else files,
                    )
                }
                JsonObject(record)
            }
            else -> return value
        }
        return if (next == root) value else next.toString()
    }

    /** Each source table is either imported in full or is explicitly device-global. */
    private fun mergeDatabase(
        destination: File, imported: File, order: List<String>,
        sessions: Map<String,String>, media: Map<String,String> = emptyMap(),
        fileNames: Map<String,String> = emptyMap(),
    ) {
        SQLiteDatabase.openDatabase(destination.path,null,SQLiteDatabase.OPEN_READWRITE).use { db ->
            SQLiteDatabase.openDatabase(imported.path,null,SQLiteDatabase.OPEN_READONLY).use { src ->
                val sourceTables = SqliteRestorePreflight.tables(src)
                val targetTables = SqliteRestorePreflight.tables(db)
                check(targetTables.containsAll(sourceTables.intersect(order.toSet()))) {
                    "合并时本地数据表发生变化"
                }
                // Identity maps are scoped by domain and field to preserve user text.
                db.beginTransaction()
                try {
                    order.filter(sourceTables::contains).forEach { table ->
                        // Import into a current image bypasses SQLiteOpenHelper.onUpgrade. Derive
                        // the missing hint on the read side; preserve already indexed rows verbatim.
                        val columns = if (table == "session_events" && !src.hasTranscriptHint() && db.hasTranscriptHint()) {
                            "*, $LEGACY_TRANSCRIPT_HINT_SQL AS visible_hint"
                        } else "*"
                        src.rawQuery("SELECT $columns FROM $table",null).use { rows ->
                            while (rows.moveToNext()) {
                                val values = ContentValues()
                                rows.columnNames.forEachIndexed { i,col ->
                                    when(rows.getType(i)) {
                                        Cursor.FIELD_TYPE_NULL -> values.putNull(col)
                                        Cursor.FIELD_TYPE_INTEGER -> values.put(col,rows.getLong(i))
                                        Cursor.FIELD_TYPE_FLOAT -> values.put(col,rows.getDouble(i))
                                        Cursor.FIELD_TYPE_BLOB -> values.put(col,rows.getBlob(i))
                                        else -> {
                                            val text = rows.getString(i)
                                            val changed = when {
                                                col == "payload" -> rewriteJson(table, text, sessions, media, fileNames)
                                                col == "id" && table in setOf("session_snapshots","session_summaries") ->
                                                    sessions[text] ?: text
                                                col == "id" && table=="media" ->
                                                    media[text] ?: text
                                                col=="session_id" || col=="lineage_id" ->
                                                    sessions[text] ?: text
                                                else -> text
                                            }
                                            values.put(col,changed)
                                        }
                                    }
                                }
                                if (table == "local_assets" || table == "local_asset_locations") {
                                    mergeAsset(db, table, values)
                                    // Pre-location archives only stored a canonical path. Preserve it
                                    // even if this device already has a different name for the same bytes.
                                    if (table == "local_assets" && "local_asset_locations" in targetTables) {
                                        mergeAsset(db, "local_asset_locations", ContentValues().apply {
                                            put("relative_path", values.getAsString("relative_path"))
                                            put("asset_id", values.getAsString("asset_id"))
                                            put("media_type", values.getAsString("media_type"))
                                            put("byte_size", values.getAsLong("byte_size"))
                                        })
                                    }
                                } else {
                                    val inserted = db.insertWithOnConflict(
                                        table, null, values, SQLiteDatabase.CONFLICT_IGNORE,
                                    )
                                    if (inserted < 0L) {
                                        check(table == "metadata" && db.rawQuery(
                                            "SELECT 1 FROM metadata WHERE id=? AND value=?",
                                            arrayOf(values.getAsString("id"), values.getAsString("value")),
                                        ).use { it.moveToFirst() }) { "合并业务记录的唯一键冲突：$table" }
                                    }
                                }
                            }
                        }
                    }
                    if (order.contains("session_event_cursors") &&
                        "local_asset_backfill_progress" in targetTables) {
                        db.execSQL("UPDATE local_asset_backfill_progress SET last_session='',last_sequence=-1 WHERE id=1")
                    }
                    db.setTransactionSuccessful()
                } finally { db.endTransaction() }
                db.rawQuery("PRAGMA quick_check",null).use {
                    check(it.moveToFirst() && it.getString(0)=="ok") { "合并后的数据库完整性检查失败" }
                }
                db.rawQuery("PRAGMA foreign_key_check",null).use {
                    check(!it.moveToFirst()) { "合并后的数据引用不完整" }
                }
            }
        }
    }
    private fun mergeAsset(db: SQLiteDatabase, table: String, values: ContentValues) {
        if (db.insertWithOnConflict(table, null, values, SQLiteDatabase.CONFLICT_IGNORE) >= 0L) return
        val key = if (table == "local_assets") "asset_id" else "relative_path"
        db.rawQuery("SELECT asset_id,byte_size FROM $table WHERE $key=?",
            arrayOf(values.getAsString(key))).use { found ->
            check(found.moveToFirst() && found.getString(0) == values.getAsString("asset_id") &&
                found.getLong(1) == values.getAsLong("byte_size")) { "本机已存在不同内容的相同资源：$table/$key" }
        }
    }

    private fun studioFileNames(source: LocalMediaStudioBackupSnapshot.Prepared): Map<String,String> {
        val target = File(context.filesDir,"media-studio")
        // Reserve every incoming original up front. A generated alias may otherwise
        // consume the name of a later file and silently bind both receipts to one original.
        val occupied = target.listFiles().orEmpty().mapTo(mutableSetOf(), File::getName)
        source.mediaFiles.mapTo(occupied, File::getName)
        return buildMap {
            source.mediaFiles.sortedBy(File::getName).forEach { file ->
                val dst = File(target,file.name)
                if (dst.exists() && digest(dst)!=digest(file)) {
                    val base = file.name.substringBeforeLast('.',file.name).take(120)
                    val ext = file.name.substringAfterLast('.',"").take(20)
                    val fingerprint = digest(file).take(16)
                    var choice = "$base-$fingerprint" + (if(ext.isEmpty()) "" else ".$ext")
                    var ordinal = 1
                    while (choice in occupied) {
                        choice = "$base-$fingerprint-${ordinal++}" +
                            (if(ext.isEmpty()) "" else ".$ext")
                    }
                    put(file.name,choice)
                    occupied += choice
                }
            }
        }
    }
    /** Always merge into a private schema image. Copying an imported half verbatim
     * would bypass the session mapping if the corresponding local DB does not exist. */
    private fun prepareImage(
        live: File, image: File, version: Int, initialize: (SQLiteDatabase) -> Unit,
    ) {
        if (digest(live) != "absent") return copyLive(live, image)
        SQLiteDatabase.openOrCreateDatabase(image, null).use { db ->
            initialize(db)
            db.version = version
        }
    }

    private fun createPlan(
        pending: File, snapshot: File, events: File, studio: File, full: Boolean,
    ): Plan {
        val folder = File(pending,".merge-plan")
        val ready = File(folder,"PREPARED")
        if (ready.isFile) {
            val saved=json.decodeFromString(Plan.serializer(),ready.readText())
            check(digest(File(folder,"snap.sqlite"))==saved.afterSnapshot &&
                digest(File(folder,"events.sqlite"))==saved.afterEvents &&
                digest(File(pending,"snapshot.sqlite"))==saved.sourceSnapshot &&
                digest(File(pending,"events.sqlite"))==saved.sourceEvents &&
                (!full || (saved.sourceStudio==digest(File(pending,"media-studio-stage/media-studio.sqlite")) &&
                    saved.afterStudio==digest(File(folder,"studio.sqlite"))))) {
                "已准备的合并事务字节发生变化，停止安装"
            }
            return saved
        }
        if(folder.exists()) check(folder.deleteRecursively())
        check(folder.mkdirs()) { "无法建立数据库合并暂存目录" }
        try {
            val importedSnap=File(pending,"snapshot.sqlite")
            val importedEvents=File(pending,"events.sqlite")
            val sourceSnapHash=digest(importedSnap)
            val sourceEventHash=digest(importedEvents)
            check(sourceSnapHash!="absent" && sourceEventHash!="absent") { "导入备份缺少 SQLite 文件" }
            val mergedSnap=File(folder,"snap.sqlite")
            val mergedEvents=File(folder,"events.sqlite")
            // VACUUM INTO opens the source with SQLite; closing that connection
            // can checkpoint committed WAL pages into the main DB file.
            // Capture the durable baseline after the snapshot connections close,
            // so the later mutation guard compares the settled bytes.
            prepareImage(snapshot, mergedSnap, SqliteRestorePreflight.SNAPSHOT_VERSION) { db ->
                SqliteSessionSnapshotStore(context, json).use { it.onCreate(db) }
            }
            prepareImage(events, mergedEvents, SqliteRestorePreflight.EVENT_VERSION) { db ->
                SqliteSessionEventDatabase(context, json).use { it.onCreate(db) }
            }
            val snapshotBefore=digest(snapshot)
            val eventsBefore=digest(events)
            val mergedStudio = File(folder, "studio.sqlite")
            val incoming = if (full) {
                val prepared = LocalMediaStudioBackupSnapshot(context, json).validate(
                    File(pending, "media-studio-stage"),
                )
                prepareImage(studio, mergedStudio, SqliteRestorePreflight.STUDIO_VERSION) { db ->
                    LocalMediaDatabase(context, json).use { it.onCreate(db) }
                }
                prepared
            } else null
            val originalStudio = if (full) digest(studio) else null
            val sourceStudio = incoming?.database?.let(::digest)
            val local = identities(mergedSnap, mergedEvents, mergedStudio.takeIf { full })
            val source = identities(importedSnap, importedEvents, incoming?.database)
            val occupied = if (full) local.sessions else local.sessions + reservedStudioSessions(studio)
            val mapping = aliases("session", sourceSnapHash + sourceEventHash, source.sessions, occupied)
            mergeDatabase(mergedSnap, importedSnap, SqliteRestorePreflight.snapshots, mapping)
            mergeDatabase(mergedEvents, importedEvents, SqliteRestorePreflight.events, mapping)
            val fileNames = incoming?.let(::studioFileNames).orEmpty()
            val mergedStudioHash = incoming?.let {
                val media = aliases("media", requireNotNull(sourceStudio), source.media, local.media)
                mergeDatabase(mergedStudio, it.database, SqliteRestorePreflight.studio, mapping, media, fileNames)
                digest(mergedStudio)
            }
            val plan=Plan(sourceSnapHash,sourceEventHash,sourceStudio,snapshotBefore,eventsBefore,
                originalStudio,digest(mergedSnap),digest(mergedEvents),mergedStudioHash,
                fileNames,ids(importedSnap,"session_snapshots","id").size)
            (listOf(mergedSnap,mergedEvents) +
                (if (full) listOf(mergedStudio) else emptyList()))
                .forEach(DurableFileCommit::syncFile)
            DurableFileCommit.syncDirectory(folder)
            DurableFileCommit.replace(ready,json.encodeToString(plan).toByteArray())
            DurableFileCommit.syncDirectory(folder)
            return plan
        } catch(error:Exception) {
            folder.deleteRecursively()
            throw error
        }
    }
    /** No Session owner may be running at this process-start restore boundary.
     * Settle a stopped SQLite WAL before hashing, otherwise the backup might omit
     * committed rows or a stale sidecar might be replayed onto a new main file.
     */
    private fun settleWal(file: File) {
        if (!file.exists()) return
        if (!File(file.path+"-wal").exists() && !File(file.path+"-shm").exists()) return
        SQLiteDatabase.openDatabase(file.path,null,SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)",null).use {
                check(it.moveToFirst() && it.getInt(0)==0) { "本地数据库仍被其他写入者占用" }
            }
            db.rawQuery("PRAGMA journal_mode=DELETE",null).use {
                check(it.moveToFirst() && it.getString(0).equals("delete",true)) {
                    "数据库 WAL 未完成结算"
                }
            }
        }
        check(!File(file.path+"-wal").exists()) { "数据库 WAL 结算后仍存在，暂停合并" }
    }
    private fun verifyDestination(file:File,before:String,after:String) {
        check(digest(file) in setOf(before,after)) {
            "目标数据库在合并准备后发生变化，暂停恢复且保留暂存：${file.name}"
        }
    }
    private fun installDb(source:File,destination:File,expected:String) {
        if(digest(destination)==expected) return
        destination.parentFile?.mkdirs()
        val tmp=File(destination.parentFile,".merge-${UUID.randomUUID()}")
        try {
            source.copyTo(tmp)
            check(digest(tmp)==expected) { "合并临时数据库校验失败" }
            DurableFileCommit.syncFile(tmp)
            Files.move(tmp.toPath(),destination.toPath(),
                StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            DurableFileCommit.syncDirectory(requireNotNull(destination.parentFile))
        } finally { tmp.delete() }
        check(digest(destination)==expected) { "合并后数据库校验失败" }
    }
    private fun installMediaFiles(pending:File,plan:Plan) {
        if(plan.sourceStudio==null) return
        val prepared=LocalMediaStudioBackupSnapshot(context,json).validate(
            File(pending,"media-studio-stage"))
        val root=File(context.filesDir,"media-studio")
        check(!Files.isSymbolicLink(root.toPath()) && (root.isDirectory || root.mkdirs())) {
            "媒体成果目录类型不安全"
        }
        val paths=prepared.mediaFiles.map { file ->
            file to File(root,plan.studioNames[file.name] ?: file.name)
        }
        paths.forEach { (source,target) ->
            if(Files.exists(target.toPath(),LinkOption.NOFOLLOW_LINKS)) {
                check(Files.isRegularFile(target.toPath(),LinkOption.NOFOLLOW_LINKS) &&
                    digest(target)==digest(source)) { "现有同名媒体内容冲突：${target.name}" }
            }
        }
        paths.forEach { (source,target) ->
            if(!target.exists()) {
                val tmp=File(root,".merge-${UUID.randomUUID()}")
                try {
                    source.copyTo(tmp)
                    check(digest(tmp)==digest(source)) { "合并媒体文件校验失败" }
                    DurableFileCommit.syncFile(tmp)
                    Files.move(tmp.toPath(),target.toPath())
                } finally { tmp.delete() }
            }
            DurableFileCommit.syncFile(target)
        }
        DurableFileCommit.syncDirectory(root)
    }
    fun apply(pending:File,snapshot:File,events:File,full:Boolean):Int {
        val studio=context.getDatabasePath("local_media_v1.db")
        // At startup, settle only stopped-process WAL files before any restored
        // database replaces its durable main file.
        settleWal(snapshot)
        settleWal(events)
        if(full) settleWal(studio)
        val plan=createPlan(pending,snapshot,events,studio,full)
        val folder=File(pending,".merge-plan")
        val snapMerged=File(folder,"snap.sqlite")
        val eventsMerged=File(folder,"events.sqlite")
        val studioMerged=File(folder,"studio.sqlite")
        verifyDestination(snapshot,plan.beforeSnapshot,plan.afterSnapshot)
        verifyDestination(events,plan.beforeEvents,plan.afterEvents)
        if(full) {
            verifyDestination(studio,requireNotNull(plan.beforeStudio),requireNotNull(plan.afterStudio))
            SQLiteDatabase.openDatabase(studioMerged.path,null,SQLiteDatabase.OPEN_READONLY).use {
                LocalMediaDatabase.validateBackupStructure(it)
            }
        }
        // The marker is durable before copying the first file; replay is idempotent.
        DurableFileCommit.replace(File(pending,"INSTALLING"),byteArrayOf(1))
        SqliteSessionMediaArchive(context).installStaged(pending)
        installMediaFiles(pending,plan)
        if(full) installDb(studioMerged,studio,requireNotNull(plan.afterStudio))
        installDb(snapMerged,snapshot,plan.afterSnapshot)
        installDb(eventsMerged,events,plan.afterEvents)
        return plan.importedCount
    }
}
