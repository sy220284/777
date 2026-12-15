package com.labteto.dshmobile.local.session

import android.content.Context
import android.content.ContextWrapper
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.harness.session.SessionMigrationRegistry
import com.labteto.dshmobile.local.model.LocalMediaDatabase
import com.labteto.dshmobile.local.runtime.LocalSessionStorageStartup
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Synthetic archives only. The source, destination, databases and every file live in one test sandbox. */
@RunWith(AndroidJUnit4::class)
class SqliteRestoreCompatibilityAndroidTest {
    private val base get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun devices(test: (Device, Device) -> Unit) {
        val root = Files.createTempDirectory(base.cacheDir.toPath(), "restore-compat-").toFile()
        try {
            test(Device(base, root.resolve("source")), Device(base, root.resolve("target")))
        } finally {
            root.deleteRecursively()
        }
    }

    private class Device(base: Context, private val root: File) : ContextWrapper(base) {
        init { check(root.mkdirs()) }
        override fun getFilesDir() = root
        override fun getCacheDir() = root
        override fun getDatabasePath(name: String) = root.resolve(name)
        override fun openOrCreateDatabase(name: String, mode: Int, f: SQLiteDatabase.CursorFactory?) =
            openOrCreateDatabase(name, mode, f, null)
        override fun openOrCreateDatabase(name: String, mode: Int, f: SQLiteDatabase.CursorFactory?,
            handler: DatabaseErrorHandler?): SQLiteDatabase =
            SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name).path, f, handler)

        val pending get() = root.resolve("local-harness/.sqlite-restore-pending-test")
        val attachments get() = root.resolve("local-harness/workspace/.dsh/attachments")
        val startupPending get() = root.resolve("local-harness/.sqlite-restore-pending-default")
        val activeSnapshots get() = getDatabasePath("local_session_snapshots_v1.db")
        val activeEvents get() = getDatabasePath("local_session_events_v1.db")
        fun stageDefault(archive: ByteArray) {
            SqliteSessionSnapshotStore(this, Json).use { snapshots ->
                SqliteSessionEventDatabase(this, Json).use { events ->
                    assertEquals(1, SqliteSessionStorageManager(this, snapshots, events).stageRestore(archive))
                }
            }
        }
        fun liveSession() {
            populate("local")
            receipts("mine")
            snap.copyTo(activeSnapshots)
            log.copyTo(activeEvents)
        }
        fun restart(block: (LocalSessionStorageStartup) -> Unit) {
            val startup = LocalSessionStorageStartup(this, Json, emptySet()) { error("Premature Studio open") }
            try {
                block(startup)
            } finally {
                startup.events.close()
                startup.snapshots.close()
            }
        }

        val snap get() = getDatabasePath("snap.db")
        val log get() = getDatabasePath("log.db")
        fun <T> manage(block: (SqliteSessionStorageManager) -> T): T =
            SqliteSessionSnapshotStore(this, Json, snap.name).use { snapshots ->
                SqliteSessionEventDatabase(this, Json, log.name).use { events ->
                    block(SqliteSessionStorageManager(this, snapshots, events, snap.name, log.name, "test"))
                }
            }

        fun populate(title: String, old: Boolean = false) {
            SQLiteDatabase.openOrCreateDatabase(snap, null).use { db ->
                SqliteSessionSnapshotStore(this, Json, snap.name).use { it.onCreate(db) }
                db.version = 2
                val mode = if (old) "CHAT" else "WORK"
                val payload = """{"id":"same","usageMode":"$mode","title":"$title","groupChat":{"id":"same","mode":"GROUP"},"unknown":{"id":"same","sessionId":"same","literal":"same"}}"""
                db.execSQL("INSERT INTO session_snapshots VALUES(?,?,?,?,?)",
                    arrayOf<Any>("same", SessionMigrationRegistry.CURRENT_FORMAT_VERSION, 23, 1, payload))
                db.execSQL("INSERT INTO session_summaries(id,title,updated_at,usage_mode,chat_mode,group_member_count,blank) VALUES(?,?,?,?,?,?,?)",
                    arrayOf<Any>("same", title, 23, mode, if (old) "GROUP" else "", if (old) 2 else 0, 0))
            }
            SQLiteDatabase.openOrCreateDatabase(log, null).use { db ->
                SqliteSessionEventDatabase(this, Json, log.name).use { it.onCreate(db) }
                db.version = 7
                db.execSQL("INSERT INTO session_event_cursors VALUES('same',1,'instance')")
                db.execSQL("INSERT INTO session_events(session_id,sequence,event_type,created_at,schema_version,payload) VALUES('same',0,'user/message',23,1,?)",
                    arrayOf<Any>("""{"id":"same","content":"$title","extra":{"session_id":"same"}}"""))
            }
        }

        fun receipts(id: String) = writeLog { db ->
            db.execSQL("CREATE TABLE session_legacy_adoption(id INTEGER PRIMARY KEY)")
            db.execSQL("INSERT INTO session_legacy_adoption VALUES(1)")
            db.execSQL("CREATE TABLE session_legacy_imports(session_id TEXT PRIMARY KEY,imported_sequence INTEGER NOT NULL)")
            db.execSQL("INSERT INTO session_legacy_imports VALUES(?,0)", arrayOf<Any>(id))
            db.execSQL("UPDATE session_request_migration SET pending_vacuum=1")
            db.execSQL("UPDATE local_asset_backfill_progress SET last_session='same',last_sequence=0")
        }

        fun asset(name: String, content: String) {
            attachments.mkdirs()
            val file = attachments.resolve(name).apply { writeText(content) }
            val hash = SqliteSessionMediaArchive.hash(file)
            val path = ".dsh/attachments/$name"
            val mime = "text/" + name.substringAfterLast('.')
            writeLog { db ->
                db.execSQL("INSERT INTO local_assets VALUES(?,?,?,?,'file','present',23)",
                    arrayOf<Any>(hash, path, mime, file.length()))
                db.execSQL("INSERT INTO local_asset_locations VALUES(?,?,?,?)",
                    arrayOf<Any>(path, hash, mime, file.length()))
            }
        }

        fun writeLog(op: (SQLiteDatabase) -> Unit) =
            SQLiteDatabase.openDatabase(log.path, null, SQLiteDatabase.OPEN_READWRITE).use(op)

        val studio get() = getDatabasePath("local_media_v1.db")
        fun studioReceipt() {
            SQLiteDatabase.openOrCreateDatabase(studio, null).use { db ->
                LocalMediaDatabase(this, Json).use { it.onCreate(db) }
                db.version = 1
                db.execSQL("INSERT INTO metadata VALUES('migrated','1')")
                // Media and session IDs can be equal without sharing an identity domain.
                val receipt = """{"id":"same","result":{"id":"same","sessionId":"same","kind":"text","createdAtMillis":1,"provider":"test","model":"test","textOutput":"same"}}"""
                db.execSQL("INSERT INTO media VALUES('same','same',1,0,0,?)", arrayOf(receipt))
            }
        }

        val studioFiles get() = root.resolve("media-studio")

        fun addOriginal(name: String, content: String): File {
            studioFiles.mkdirs()
            val file = studioFiles.resolve(name).apply { writeText(content) }
            val row = """{"id":"$name","result":{"id":"$name","fileName":"$name","kind":"image","createdAtMillis":1,"provider":"test","model":"test"}}"""
            SQLiteDatabase.openDatabase(studio.path, null, SQLiteDatabase.OPEN_READWRITE).use {
                it.execSQL("INSERT INTO media VALUES(?,NULL,1,0,0,?)", arrayOf(name, row))
            }
            return file
        }

        fun zip(): ByteArray = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zip ->
                fun put(name: String, file: File) {
                    zip.putNextEntry(ZipEntry(name))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
                put("snapshot.sqlite", snap)
                put("events.sqlite", log)
                val manifest = StringBuilder()
                attachments.listFiles().orEmpty().forEach { file ->
                    put("attachments/${file.name}", file)
                    manifest.append("${file.name}\t${file.length()}\t${SqliteSessionMediaArchive.hash(file)}\n")
                }
                zip.putNextEntry(ZipEntry("attachments.manifest"))
                zip.write(manifest.toString().toByteArray())
                zip.closeEntry()
                if (studio.isFile) {
                    put("media-studio/media-studio.sqlite", studio)
                    val studioManifest = StringBuilder("media-studio-v1\ndatabase\t${studio.length()}\t" +
                        "${SqliteSessionMediaArchive.hash(studio)}\n")
                    studioFiles.listFiles().orEmpty().forEach { file ->
                        put("media-studio/media/${file.name}", file)
                        studioManifest.append("${file.name}\t${file.length()}\t${SqliteSessionMediaArchive.hash(file)}\n")
                    }
                    zip.putNextEntry(ZipEntry("media-studio/media-studio.manifest"))
                    zip.write(studioManifest.toString().toByteArray())
                    zip.closeEntry()
                    zip.putNextEntry(ZipEntry("backup.scope.json"))
                    zip.write("""{"version":2,"scope":"sessions-attachments-and-media-studio","mediaStudio":true}""".toByteArray())
                    zip.closeEntry()
                }
            }
        }.toByteArray()

        fun read(file: File, sql: String): List<String> =
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.rawQuery(sql, null).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
            }
        fun restore(source: Device) {
            assertEquals(1, manage { it.stageRestore(source.zip()) })
            assertEquals(1, manage { it.applyPendingRestore() })
            assertEquals(0, manage { it.applyPendingRestore() })
        }
    }

    @Test fun admissionRequiresContiguousEventsEvenIfTheSnapshotCursorIsInRange() = devices { source, target ->
        source.populate("incoming")
        target.populate("local")
        val original = listOf(target.log, target.snap).map(SqliteSessionMediaArchive::hash)
        source.writeLog { db ->
            db.execSQL("INSERT INTO session_events(session_id,sequence,event_type,created_at,schema_version,payload) " +
                "VALUES('same',2,'future/event',24,1,'{}')")
            db.execSQL("UPDATE session_event_cursors SET next_sequence=3")
        }
        assertTrue(runCatching { target.manage { it.stageRestore(source.zip()) } }.isFailure)
        assertFalse(target.pending.exists())
        assertEquals(original, listOf(target.log, target.snap).map(SqliteSessionMediaArchive::hash))

        // Repair the gap but keep an unknown event type. Its envelope is still supported.
        source.writeLog { db ->
            db.execSQL("INSERT INTO session_events(session_id,sequence,event_type,created_at,schema_version,payload) " +
                "VALUES('same',1,'future/event',24,1,'{}')")
            db.execSQL("INSERT INTO session_event_cursors VALUES('empty',0,'empty-instance')")
        }
        target.restore(source)
        assertEquals(listOf("2"), target.read(target.log,
            "SELECT count(*) FROM session_events WHERE event_type='future/event'"))
    }

    @Test fun aFutureEventVersionOrMismatchedSnapshotCannotReplaceAnEmptyStore() = devices { source, target ->
        source.populate("incoming")
        source.writeLog { it.execSQL("UPDATE session_events SET schema_version=2") }
        assertTrue(runCatching { target.manage { it.stageRestore(source.zip()) } }.isFailure)
        source.writeLog { it.execSQL("UPDATE session_events SET schema_version=1") }
        SQLiteDatabase.openDatabase(source.snap.path, null, SQLiteDatabase.OPEN_READWRITE).use {
            it.execSQL("UPDATE session_snapshots SET payload=json_set(payload,'$.id','different')")
        }
        assertTrue(runCatching { target.manage { it.stageRestore(source.zip()) } }.isFailure)
        assertFalse(target.pending.exists())
        assertFalse(target.snap.exists())
        assertFalse(target.log.exists())
    }

    @Test fun twoSurvivingBranchesDoNotShareTheirDeletedParentAcrossDevices() = devices { source, target ->
        source.populate("incoming")
        target.populate("local")
        for (device in listOf(source, target)) {
            SQLiteDatabase.openDatabase(device.snap.path, null, SQLiteDatabase.OPEN_READWRITE).use {
                it.execSQL("UPDATE session_snapshots SET payload=json_set(payload," +
                    "'$.parentSessionId','removed-root','$.lineageId','removed-root')")
                it.execSQL("UPDATE session_summaries SET lineage_id='removed-root'")
            }
        }
        target.restore(source)
        val imported = target.read(target.snap,
            "SELECT lineage_id FROM session_summaries WHERE title='incoming'").single()
        assertNotEquals("removed-root", imported)
        assertEquals(listOf("removed-root"), target.read(target.snap,
            "SELECT lineage_id FROM session_summaries WHERE title='local'"))
        for (key in listOf("parentSessionId", "lineageId")) {
            assertEquals(listOf(imported), target.read(target.snap,
                "SELECT json_extract(payload,'$.$key') FROM session_snapshots WHERE id!='same'"))
        }
    }

    @Test fun generatedMediaAliasesNeverOccupyAnotherOriginalsName() = devices { source, target ->
        source.populate("incoming")
        source.studioReceipt()
        val first = source.addOriginal("photo", "first")
        val reserved = "photo-" + SqliteSessionMediaArchive.hash(first).take(16)
        source.addOriginal(reserved, "second")
        target.populate("local")
        target.studioFiles.mkdirs()
        target.studioFiles.resolve("photo").writeText("local")
        target.restore(source)
        val names = target.read(target.studio,
            "SELECT json_extract(payload,'$.result.fileName') FROM media WHERE session_id IS NULL ORDER BY id")
        assertEquals(2, names.distinct().size)
        assertEquals(listOf("first", "second"), names.map { target.studioFiles.resolve(it).readText() })
        assertEquals("local", target.studioFiles.resolve("photo").readText())
    }

    @Test fun unsupportedTableIsRejectedBeforeReadyWithoutOpeningDestinationHelpers() = devices { source, target ->
        source.populate("old")
        source.writeLog { it.execSQL("CREATE TABLE not_yet_supported(id TEXT)") }
        assertTrue(runCatching { target.manage { it.stageRestore(source.zip()) } }.isFailure)
        assertFalse(target.pending.exists())
        assertFalse(target.snap.exists())
        assertFalse(target.log.exists())
    }

    @Test fun sourceCatalogAndDestinationPathConflictLeaveDatabasesAndPendingUntouched() = devices { source, target ->
        source.populate("old")
        target.populate("local")
        source.asset("same.txt", "incoming")
        target.asset("same.txt", "existing")
        check(target.attachments.resolve("same.txt").delete()) // incomplete local catalog, still owns its path
        val before = listOf(target.snap, target.log).map(SqliteSessionMediaArchive::hash)
        assertTrue(runCatching { target.manage { it.stageRestore(source.zip()) } }.isFailure)
        assertFalse(target.pending.exists())
        assertEquals(before, listOf(target.snap, target.log).map(SqliteSessionMediaArchive::hash))
        assertFalse(target.attachments.resolve("same.txt").exists())
    }

    @Test fun importedLegacyCursorsAreNotLocalMigrationReceipts() = devices { source, target ->
        source.populate("imported", old = true)
        source.receipts("foreign")
        target.restore(source)
        assertEquals(emptyList<String>(), target.read(target.log, "SELECT session_id FROM session_legacy_imports"))
        assertEquals(emptyList<String>(), target.read(target.log, "SELECT id FROM session_legacy_adoption"))
        assertEquals(listOf("0"), target.read(target.log, "SELECT pending_vacuum FROM session_request_migration"))
        assertEquals(listOf("-1"), target.read(target.log, "SELECT last_sequence FROM local_asset_backfill_progress"))
        assertEquals(listOf("CHAT:GROUP"), target.read(target.snap, "SELECT usage_mode||':'||chat_mode FROM session_summaries"))
    }

    @Test fun additiveMergeKeepsLocalReceiptsAndBothAliasesOfTheSameContent() = devices { source, target ->
        source.populate("imported", old = true)
        source.receipts("foreign")
        source.asset("incoming.csv", "same bytes")
        target.populate("local")
        target.receipts("mine")
        target.asset("existing.txt", "same bytes")
        target.restore(source)
        assertEquals(listOf("mine"), target.read(target.log, "SELECT session_id FROM session_legacy_imports"))
        assertEquals(listOf("1"), target.read(target.log, "SELECT pending_vacuum FROM session_request_migration"))
        assertEquals(listOf(".dsh/attachments/existing.txt"),
            target.read(target.log, "SELECT relative_path FROM local_assets"))
        assertEquals(listOf(".dsh/attachments/existing.txt", ".dsh/attachments/incoming.csv"),
            target.read(target.log, "SELECT relative_path FROM local_asset_locations ORDER BY relative_path"))
        assertEquals("same bytes", target.attachments.resolve("incoming.csv").readText())
    }

    @Test fun aVerifiedAliasDoesNotConcealAMissingCanonicalAttachment() = devices { source, target ->
        source.populate("imported")
        source.asset("actual.txt", "one")
        source.writeLog { it.execSQL("UPDATE local_assets SET relative_path='.dsh/attachments/absent.txt'") }
        assertTrue(runCatching { target.manage { it.stageRestore(source.zip()) } }.isFailure)
        assertFalse(target.pending.exists())
        assertFalse(target.log.exists())
    }

    @Test fun aChangedDestinationCatalogIsCheckedAgainBeforeRestartInstallation() = devices { source, target ->
        source.populate("imported")
        source.asset("name.txt", "incoming")
        target.populate("local")
        assertEquals(1, target.manage { it.stageRestore(source.zip()) })
        target.asset("name.txt", "new local content")
        check(target.attachments.resolve("name.txt").delete())
        val before = listOf(target.snap, target.log).map(SqliteSessionMediaArchive::hash)
        assertTrue(runCatching { target.manage { it.applyPendingRestore() } }.isFailure)
        assertEquals(before, listOf(target.snap, target.log).map(SqliteSessionMediaArchive::hash))
        assertFalse(target.pending.resolve("INSTALLING").exists())
        assertFalse(target.pending.resolve(".merge-plan").exists())
        assertTrue(target.manage { it.cancelPendingRestore() })
    }

    @Test fun priorCatalogWithoutLocationRowsAddsItsCanonicalNameToTheSharedContent() = devices { source, target ->
        source.populate("imported")
        source.asset("older.csv", "bytes")
        source.writeLog {
            it.execSQL("DROP TABLE local_asset_locations")
            it.version = 3
        }
        target.populate("local")
        target.asset("kept.txt", "bytes")
        target.restore(source)
        assertEquals(listOf(".dsh/attachments/kept.txt", ".dsh/attachments/older.csv"),
            target.read(target.log, "SELECT relative_path FROM local_asset_locations ORDER BY relative_path"))
        assertEquals("bytes", target.attachments.resolve("older.csv").readText())
    }

    @Test fun missingSnapshotHalfDoesNotHideExistingEventIdentity() = devices { source, target ->
        source.populate("imported")
        target.populate("local")
        check(target.snap.delete())
        target.restore(source)
        val sibling = target.read(target.snap, "SELECT id FROM session_snapshots").single()
        assertNotEquals("same", sibling)
        assertEquals(setOf("same", sibling), target.read(target.log,
            "SELECT session_id FROM session_event_cursors").toSet())
    }

    @Test fun sessionOnlyArchiveNeverReusesALocalStudioOwnerAfterItsSessionWasRemoved() = devices { source, target ->
        source.populate("incoming")
        target.studioReceipt()
        val before = SqliteSessionMediaArchive.hash(target.studio)
        assertFalse(target.snap.exists())
        assertFalse(target.log.exists())

        target.restore(source)

        val imported = target.read(target.snap, "SELECT id FROM session_snapshots").single()
        assertNotEquals("same", imported)
        assertEquals(listOf(imported), target.read(target.log, "SELECT session_id FROM session_event_cursors"))
        assertEquals(listOf(imported), target.read(target.log, "SELECT session_id FROM session_events"))
        assertEquals(listOf("same"), target.read(target.studio, "SELECT session_id FROM media"))
        assertEquals(before, SqliteSessionMediaArchive.hash(target.studio))
    }

    @Test fun unrelatedAndGlobalStudioRecordsDoNotRenameOrdinaryImports() = devices { source, target ->
        source.populate("incoming")
        target.studioReceipt()
        SQLiteDatabase.openDatabase(target.studio.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("UPDATE media SET session_id='unrelated',payload=replace(payload,'\"sessionId\":\"same\"','\"sessionId\":\"unrelated\"')")
            db.execSQL("INSERT INTO media VALUES('global',NULL,2,0,0,?)",
                arrayOf("""{"id":"global","result":{"id":"global","kind":"text","createdAtMillis":2,"provider":"test","model":"test","textOutput":"same"}}"""))
        }
        val before = SqliteSessionMediaArchive.hash(target.studio)
        target.restore(source)
        assertEquals(listOf("same"), target.read(target.snap, "SELECT id FROM session_snapshots"))
        assertEquals(before, SqliteSessionMediaArchive.hash(target.studio))
    }

    @Test fun aNewStudioOwnerAfterOrdinaryAdmissionPausesBeforeTheFirstWrite() = devices { source, target ->
        source.populate("incoming")
        target.stageDefault(source.zip())
        target.studioReceipt()
        val before = SqliteSessionMediaArchive.hash(target.studio)
        target.restart { startup ->
            assertTrue(startup.manager.status().restorePauseReason != null)
            assertFalse(target.startupPending.resolve("INSTALLING").exists())
            assertNull(startup.snapshots.read("same"))
            assertTrue(startup.manager.cancelPendingRestore())
        }
        assertEquals(before, SqliteSessionMediaArchive.hash(target.studio))
    }

    @Test fun aNewStudioDatabaseMustLinkItsReceiptsToTheImportedSibling() = devices { source, target ->
        source.populate("imported", old = true)
        source.studioReceipt()
        target.populate("local")
        assertFalse(target.studio.exists())
        target.restore(source)
        val sibling = target.read(target.snap,
            "SELECT id FROM session_summaries WHERE title='imported'").single()
        assertNotEquals("same", sibling)
        assertEquals(listOf(sibling), target.read(target.studio, "SELECT session_id FROM media"))
        val receipt = Json.parseToJsonElement(target.read(target.studio,
            "SELECT payload FROM media").single()).jsonObject
        val result = receipt.getValue("result").jsonObject
        assertEquals(sibling, result.getValue("sessionId").jsonPrimitive.content)
        assertEquals("same", receipt.getValue("id").jsonPrimitive.content)
        assertEquals("same", result.getValue("id").jsonPrimitive.content)
        assertEquals("same", result.getValue("textOutput").jsonPrimitive.content)
    }

    @Test fun missingLegacyHintsMatchNativeWritesInBothDirectionsAndKeepInternalEventsHidden() = devices { source, target ->
        source.populate("archived", old = true)
        target.populate("local")
        val entries = buildList {
            add("session/transcript-migration-baseline" to "{}")
            repeat(140) { index ->
                add("user/message" to """{"transcript" : [{"id":"u$index","role":"user","content":"正文$index","created_at":$index}]}""")
                add("tool/result" to """{"internal":{"transcript":[]},"note":"not a visible message"}""")
            }
            add("agent/inbox/spliced" to
                """{"action":"queued-user-timeline","transcript_delta":{"operation":"remove","message_id":"u1"}}""")
            add("agent/inbox/spliced" to """{"action":"other","transcript_delta":{}}""")
            add("assistant/message" to """{"replaces":"prior"}""")
            add("request" to """{"messages":[{"role":"user","content":"internal"}]}""")
        }
        // Construct the actual old shape, not a v7 database with only its version changed.
        val oldDb = source.getDatabasePath("legacy-v2.db")
        SQLiteDatabase.openOrCreateDatabase(oldDb, null).use { db ->
            db.execSQL("CREATE TABLE session_event_cursors (session_id TEXT PRIMARY KEY, next_sequence INTEGER, instance TEXT)")
            db.execSQL("CREATE TABLE session_events (session_id TEXT, sequence INTEGER, event_type TEXT, " +
                "created_at INTEGER, schema_version INTEGER, payload TEXT, PRIMARY KEY(session_id,sequence))")
            db.execSQL("INSERT INTO session_event_cursors VALUES ('same',?,'legacy')", arrayOf<Any>(entries.size))
            db.beginTransaction()
            try {
                entries.forEachIndexed { seq, (type, payload) ->
                    db.execSQL("INSERT INTO session_events VALUES ('same',?,?,1,1,?)", arrayOf<Any>(seq, type, payload))
                }
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
            db.version = 2
        }
        oldDb.copyTo(source.log, overwrite = true)
        target.restore(source)
        val imported = target.read(target.snap, "SELECT id FROM session_summaries WHERE id!='same'").single()
        val expected = listOf(0L) + (1L..279L step 2) + listOf(281L, 283L)
        fun visible(db: SqliteSessionEventDatabase, id: String): List<Long> {
            val head = db.replayHead(id)
            val forward = mutableListOf<Long>()
            var after = -1L
            while (after < head.through) {
                val rows = db.replayPage(id, after, head.through, null)
                if (rows.isEmpty()) break
                forward.addAll(rows.map { it.sequence })
                after = rows.last().sequence
            }
            val reverse = mutableListOf<Long>()
            var before = Long.MAX_VALUE
            while (true) {
                val rows = db.pageVisibleBeforeNewestFirst(id, before, limit = 17)
                if (rows.isEmpty()) break
                reverse.addAll(rows.map { it.sequence })
                before = rows.last().sequence
            }
            assertEquals(forward, reverse.asReversed())
            return forward
        }
        SqliteSessionEventDatabase(target, Json, target.log.name).use { db ->
            assertEquals(expected, visible(db, imported))
            assertEquals(entries.size.toLong() - 1L, db.latestSequence(imported))
            assertEquals(entries.size.toString(), target.read(target.log,
                "SELECT count(*) FROM session_events WHERE session_id!='same'").single())
            val log = LocalSessionEventLog(File(target.cacheDir, "read"), Json, sessionId = imported, sqlite = db)
            try {
                assertEquals((0 until 140).filterNot { it == 1 }.map { "u$it" },
                    LocalSessionTranscriptPager(log).all(pageSize = 19).map { it.id })
            } finally { log.close() }
            for (batch in entries.chunked(100)) {
                db.appendBatch("written", batch.map { (type, payload) -> type to Json.parseToJsonElement(payload).jsonObject })
            }
            assertEquals(expected, visible(db, "written"))
        }
        SqliteSessionEventDatabase(source, Json, oldDb.name).use { upgraded ->
            assertEquals(expected, visible(upgraded, "same"))
        }
    }

    @Test fun sameArchiveWithAnExistingSiblingIsRejectedBeforeReadyWithoutPartialImports() = devices { source, target ->
        source.populate("incoming")
        source.writeLog { db ->
            db.execSQL("INSERT INTO session_event_cursors VALUES('additional',1,'other')")
            db.execSQL("INSERT INTO session_events(session_id,sequence,event_type,created_at,schema_version,payload) " +
                "VALUES('additional',0,'user/message',29,1,'{}')")
        }
        target.populate("local")
        val archive = source.zip()
        assertEquals(1, target.manage { it.stageRestore(archive) })
        assertEquals(1, target.manage { it.applyPendingRestore() })
        assertThrows(RestoreIdentityConflict::class.java) {
            target.manage { it.stageRestore(archive) }
        }
        assertFalse(target.pending.exists())
        // One incoming identity now collides with a previous sibling. The other is absent.
        target.writeLog { db ->
            db.execSQL("DELETE FROM session_events WHERE session_id='additional'")
            db.execSQL("DELETE FROM session_event_cursors WHERE session_id='additional'")
        }
        val before = listOf(target.snap, target.log).map(SqliteSessionMediaArchive::hash)
        assertThrows(RestoreIdentityConflict::class.java) {
            target.manage { it.stageRestore(archive) }
        }
        assertFalse(target.pending.exists())
        assertEquals(before, listOf(target.snap, target.log).map(SqliteSessionMediaArchive::hash))
        assertEquals(listOf("incoming", "local"), target.read(target.snap,
            "SELECT title FROM session_summaries ORDER BY title"))
        assertTrue(target.read(target.log,
            "SELECT session_id FROM session_event_cursors WHERE session_id='additional'").isEmpty())
    }

    @Test fun earlierReadyWithRepeatedAliasesCanPauseTwiceAndCancelBeforeAnyInstall() = devices { source, target ->
        source.populate("incoming")
        target.liveSession()
        val archive = source.zip()
        target.stageDefault(archive)
        val oldPlan = target.filesDir.resolve("saved-plan")
        assertTrue(target.startupPending.copyRecursively(oldPlan))
        target.restart { assertEquals(2, it.snapshots.ids().size) }
        // A previous app version allowed this second READY. Remove only the synthetic
        // admission stamp so this test exercises the alias guard, not a changed revision.
        assertTrue(oldPlan.resolve("DESTINATION").delete())
        assertTrue(oldPlan.renameTo(target.startupPending))
        repeat(2) { index ->
            target.restart { startup ->
                assertEquals(2, startup.snapshots.ids().size)
                assertTrue(startup.manager.status().restorePauseReason.orEmpty().contains("恢复已暂停"))
                assertFalse(target.startupPending.resolve("INSTALLING").exists())
                assertFalse(target.startupPending.resolve(".merge-plan/PREPARED").exists())
                if (index == 1) assertTrue(startup.manager.cancelPendingRestore())
            }
        }
        assertFalse(target.startupPending.exists())
        assertEquals(listOf("incoming", "local"), target.read(target.activeSnapshots,
            "SELECT title FROM session_summaries ORDER BY title"))
    }

    @Test fun duplicateSessionIdMapsOnlyAuthoritativeKeysAndKeepsGroupHistoryAndOpaqueFields() = devices { source, target ->
        source.populate("imported", old = true)
        source.receipts("foreign")
        target.populate("local")
        target.restore(source)
        assertEquals(listOf("local"), target.read(target.snap, "SELECT title FROM session_summaries WHERE id='same'"))
        val sibling = target.read(target.snap,
            "SELECT id FROM session_summaries WHERE usage_mode='CHAT' AND chat_mode='GROUP'").single()
        assertNotEquals("same", sibling)
        val payload = Json.parseToJsonElement(target.read(target.snap,
            "SELECT payload FROM session_snapshots WHERE id!='same'").single()).jsonObject
        assertEquals(sibling, payload.getValue("id").jsonPrimitive.content)
        assertEquals("same", payload.getValue("groupChat").jsonObject.getValue("id").jsonPrimitive.content)
        assertEquals("""{"id":"same","sessionId":"same","literal":"same"}""", payload.getValue("unknown").toString())
        assertEquals(listOf("""{"id":"same","content":"imported","extra":{"session_id":"same"}}"""),
            target.read(target.log, "SELECT payload FROM session_events WHERE session_id!='same'"))
    }

    @Test fun coldStartSharesTheInstalledEventInstanceAndDefersMediaUntilAfterMigration() = devices { source, target ->
        source.populate("restored", old = true)
        source.receipts("foreign")
        SqliteSessionSnapshotStore(target, Json).use { snapshots ->
            SqliteSessionEventDatabase(target, Json).use { events ->
                assertEquals(1, SqliteSessionStorageManager(target, snapshots, events).stageRestore(source.zip()))
            }
        }
        var mediaRequested = false
        val startup = LocalSessionStorageStartup(target, Json, emptySet()) {
            mediaRequested = true
            error("Media must remain lazy")
        }
        try {
            val registry = LocalSessionEventLogRegistry(startup)
            assertSame(startup.events, registry.sqliteDatabase)
            assertTrue(startup.events.legacyAdoptionFinished())
            assertFalse(startup.events.legacyImportCommitted("foreign"))
            assertEquals(0L, startup.events.latestSequence("same"))
            assertEquals("restored", startup.snapshots.read("same")?.document?.payload?.get("title")?.jsonPrimitive?.content)
            assertFalse(mediaRequested)
            assertFalse(target.attachments.exists())
        } finally {
            startup.events.close()
            startup.snapshots.close()
        }
    }

    @Test fun aNewLocalSessionPausesOnTwoColdStartsAndTheExistingSettingsActionCanCancel() = devices { source, target ->
        source.populate("incoming")
        target.stageDefault(source.zip())
        target.liveSession()
        repeat(2) { launch ->
            target.restart { startup ->
                assertEquals("local", startup.snapshots.read("same")?.document?.payload?.get("title")?.jsonPrimitive?.content)
                assertTrue(startup.events.legacyImportCommitted("mine"))
                assertTrue(startup.manager.status().pendingRestore)
                assertTrue(startup.manager.status().restorePauseReason.orEmpty().contains("恢复已暂停"))
                assertFalse(target.startupPending.resolve("INSTALLING").exists())
                if (launch == 1) {
                    assertTrue(startup.manager.cancelPendingRestore())
                    assertFalse(startup.manager.status().pendingRestore)
                    assertNull(startup.manager.status().restorePauseReason)
                }
            }
        }
        assertFalse(target.startupPending.exists())
        assertEquals(listOf("local"), target.read(target.activeSnapshots, "SELECT title FROM session_summaries"))
    }

    @Test fun newEventAfterMergeAdmissionCannotSilentlyChangeTheApprovedDestination() = devices { source, target ->
        source.populate("incoming")
        target.liveSession()
        target.stageDefault(source.zip())
        SQLiteDatabase.openDatabase(target.activeEvents.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("INSERT INTO session_events(session_id,sequence,event_type,created_at,schema_version,payload) " +
                "VALUES('same',1,'user/message',29,1,'{}')")
            db.execSQL("UPDATE session_event_cursors SET next_sequence=2 WHERE session_id='same'")
        }
        target.restart { startup ->
            assertEquals(1L, startup.events.latestSequence("same"))
            assertEquals(listOf("same"), startup.snapshots.ids())
            assertFalse(target.startupPending.resolve(".merge-plan").exists())
            assertTrue(startup.manager.cancelPendingRestore())
        }
    }

    @Test fun partialInstallationIsNeverPublishedAsACancellableConflict() = devices { source, target ->
        source.populate("incoming")
        target.stageDefault(source.zip())
        target.liveSession()
        target.startupPending.resolve("INSTALLING").writeBytes(byteArrayOf(1))
        assertThrows(IllegalStateException::class.java) {
            target.restart { fail("Partial installation must not publish any owner") }
        }
        assertTrue(target.startupPending.resolve("READY").isFile)
        assertFalse(target.startupPending.resolve("PAUSED").exists())
        assertEquals(listOf("local"), target.read(target.activeSnapshots, "SELECT title FROM session_summaries"))
    }

    @Test fun coldStartFinishesAnInterruptedInstallInsteadOfOpeningThePreviousEventDatabase() = devices { source, target ->
        source.populate("incoming")
        target.stageDefault(source.zip())
        target.startupPending.resolve("INSTALLING").writeBytes(byteArrayOf(1))
        target.startupPending.resolve("snapshot.sqlite").copyTo(target.activeSnapshots)
        target.restart { startup ->
            assertEquals("incoming", startup.snapshots.read("same")?.document?.payload?.get("title")?.jsonPrimitive?.content)
            assertEquals(0L, startup.events.latestSequence("same"))
            assertFalse(target.startupPending.exists())
        }
    }
}
