package com.labteto.dshmobile.local.session

import android.content.Context
import android.content.ContextWrapper
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.harness.session.SessionMigrationRegistry
import com.labteto.dshmobile.local.model.LocalMediaDatabase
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
                    zip.putNextEntry(ZipEntry("media-studio/media-studio.manifest"))
                    zip.write(("media-studio-v1\ndatabase\t${studio.length()}\t" +
                        "${SqliteSessionMediaArchive.hash(studio)}\n").toByteArray())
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
}
