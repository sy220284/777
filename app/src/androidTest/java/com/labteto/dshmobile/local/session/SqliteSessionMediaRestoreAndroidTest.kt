package com.labteto.dshmobile.local.session

import android.content.Context
import android.content.ContextWrapper
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import com.labteto.dshmobile.local.model.LocalMediaCreationJob
import com.labteto.dshmobile.local.model.LocalMediaCreationPhase
import com.labteto.dshmobile.local.model.LocalMediaDatabase
import com.labteto.dshmobile.local.model.LocalMediaRecord
import com.labteto.dshmobile.local.model.LocalMediaResult
import com.labteto.dshmobile.local.model.LocalMediaStore
import com.labteto.dshmobile.local.model.LocalMediaStudioBackupInstaller
import com.labteto.dshmobile.local.model.LocalMediaStudioBackupSnapshot
import com.labteto.dshmobile.local.model.LocalMediaVideoPhase
import com.labteto.dshmobile.local.model.LocalMediaVideoTask
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.local.attachment.LocalImportedAttachment
import com.labteto.dshmobile.local.attachment.SqliteLocalAssetCatalog
import java.io.ByteArrayOutputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Full archive round-trip on Android, including original media after process-style reopen. */
@RunWith(AndroidJUnit4::class)
class SqliteSessionMediaRestoreAndroidTest {
    @Test fun restorePlanCanBeCancelledBeforeInstallButNotAfterInstallationStarts() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val unique = UUID.randomUUID().toString().replace("-", "")
        val sourceSnap = "cancel-source-snap-$unique.db"
        val sourceEvents = "cancel-source-event-$unique.db"
        val targetSnap = "cancel-target-snap-$unique.db"
        val targetEvents = "cancel-target-event-$unique.db"
        val pending = File(context.filesDir, "local-harness/.sqlite-restore-pending-$unique")
        try {
            val output = ByteArrayOutputStream()
            SqliteSessionSnapshotStore(context, Json, sourceSnap).use { ss ->
                SqliteSessionEventDatabase(context, Json, sourceEvents).use { ev ->
                    SqliteSessionStorageManager(context, ss, ev,
                        sourceSnap, sourceEvents, unique).exportAll(output)
                }
            }
            SqliteSessionSnapshotStore(context, Json, targetSnap).use { ss ->
                SqliteSessionEventDatabase(context, Json, targetEvents).use { ev ->
                    val manager = SqliteSessionStorageManager(context, ss, ev,
                        targetSnap, targetEvents, unique)
                    assertEquals(0, manager.stageRestore(ByteArrayInputStream(output.toByteArray())))
                    assertTrue(manager.status().pendingRestore)
                    assertTrue(manager.cancelPendingRestore())
                    assertTrue(!manager.status().pendingRestore)
                    assertTrue(!pending.exists())
                    manager.stageRestore(ByteArrayInputStream(output.toByteArray()))
                    File(pending, "INSTALLING").writeText("1")
                    org.junit.Assert.assertThrows(IllegalStateException::class.java) {
                        manager.cancelPendingRestore()
                    }
                    assertTrue(pending.exists())
                }
            }
        } finally {
            pending.deleteRecursively()
            listOf(sourceSnap, sourceEvents, targetSnap, targetEvents).forEach(context::deleteDatabase)
        }
    }

    @Test fun backupRejectsAnExistingDifferentAttachmentBeforeCreatingRestorePlan() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(base.cacheDir, "backup-conflict-" + UUID.randomUUID()).apply { mkdirs() }
        try {
            val source = isolatedContext(base, File(root, "source").apply { mkdirs() })
            val destination = isolatedContext(base, File(root, "destination").apply { mkdirs() })
            val relative = "local-harness/workspace/.dsh/attachments/shared.png"
            val incoming = File(source.filesDir, relative).apply {
                check(parentFile!!.mkdirs())
                writeText("backup contents")
            }
            val existing = File(destination.filesDir, relative).apply {
                check(parentFile!!.mkdirs())
                writeText("local contents")
            }
            val archive = ByteArrayOutputStream()
            SqliteSessionSnapshotStore(source, Json).use { snapshots ->
                SqliteSessionEventDatabase(source, Json).use { events ->
                    SqliteSessionStorageManager(source, snapshots, events).exportAll(archive)
                }
            }
            SqliteSessionSnapshotStore(destination, Json).use { snapshots ->
                SqliteSessionEventDatabase(destination, Json).use { events ->
                    val manager = SqliteSessionStorageManager(destination, snapshots, events)
                    val failure = org.junit.Assert.assertThrows(IllegalStateException::class.java) {
                        manager.stageRestore(archive.toByteArray())
                    }
                    assertTrue(failure.message.orEmpty().contains("shared.png"))
                    assertTrue(!manager.status().pendingRestore)
                    assertEquals("local contents", existing.readText())

                    existing.writeBytes(incoming.readBytes())
                    assertEquals(0, manager.stageRestore(archive.toByteArray()))
                    assertTrue(manager.status().pendingRestore)
                }
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun backupStagesAndRestoresBothDatabasesAndOriginalImage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val unique = UUID.randomUUID().toString().replace("-", "")
        val sourceSnap = "media-source-snap-$unique.db"
        val sourceEvents = "media-source-events-$unique.db"
        val targetSnap = "media-target-snap-$unique.db"
        val targetEvents = "media-target-events-$unique.db"
        val root = File(context.filesDir, "local-harness/workspace/.dsh/attachments")
        val bytes = byteArrayOf(3, 1, 4, 1, 5, 9, 2, 6)
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val image = File(root, "$digest.png")
        val pending = File(
            context.filesDir, "local-harness/.sqlite-restore-pending-$unique",
        )
        var archive = byteArrayOf()
        try {
            root.mkdirs()
            check(!image.exists()) { "测试图片资源哈希碰撞" }
            image.writeBytes(bytes)
            SqliteSessionSnapshotStore(context, Json, sourceSnap).use { snapshots ->
                SqliteSessionEventDatabase(context, Json, sourceEvents).use { events ->
                    val asset = SqliteLocalAssetCatalog(events)
                    asset.register(LocalImportedAttachment(
                        name = "test.png", relativePath = ".dsh/attachments/$digest.png",
                        mediaType = "image/png", bytes = bytes.size.toLong(), attachmentId = digest,
                    ))
                    events.append("media-session", "user/message", buildJsonObject {})
                    val manager = SqliteSessionStorageManager(
                        context, snapshots, events, sourceSnap, sourceEvents, unique,
                    )
                    val output = ByteArrayOutputStream()
                    manager.exportAll(output)
                    archive = output.toByteArray()
                }
            }
            val names = linkedSetOf<String>()
            ZipInputStream(ByteArrayInputStream(archive)).use { zip ->
                while (true) {
                    val member = zip.nextEntry ?: break
                    names.add(member.name)
                    zip.closeEntry()
                }
            }
            assertTrue("snapshot.sqlite" in names)
            assertTrue("events.sqlite" in names)
            assertTrue("attachments.manifest" in names)
            assertTrue("attachments/$digest.png" in names)

            SqliteSessionSnapshotStore(context, Json, targetSnap).use { snapshots ->
                SqliteSessionEventDatabase(context, Json, targetEvents).use { events ->
                    val destination = SqliteSessionStorageManager(
                        context, snapshots, events, targetSnap, targetEvents, unique,
                    )
                    // Deleted last Session can leave a new empty editor model selection
                    // and globally indexed, unreferenced media. Neither is a live chat.
                    events.append("empty-editor", "session/model-selection",
                        buildJsonObject { put("profile_id", "test-profile") })
                    val catalog = SqliteLocalAssetCatalog(events)
                    catalog.register(LocalImportedAttachment(
                        name = "test.png", relativePath = ".dsh/attachments/$digest.png",
                        mediaType = "image/png", bytes = bytes.size.toLong(), attachmentId = digest,
                    ))
                    assertEquals(0, destination.stageRestore(ByteArrayInputStream(archive)))
                    assertTrue(File(pending, "READY").isFile)
                }
            }
            // Simulate loss of local media after export. The staged copy must
            // supply the original content before imported DB rows become live.
            assertTrue(image.delete())
            val reopened = SqliteSessionStorageManager(
                context,
                SqliteSessionSnapshotStore(context, Json, targetSnap),
                SqliteSessionEventDatabase(context, Json, targetEvents),
                targetSnap, targetEvents, unique,
            )
            assertEquals(0, reopened.applyPendingRestore())
            assertTrue(image.exists())
            assertEquals(bytes.toList(), image.readBytes().toList())
            assertTrue(!pending.exists())
            SqliteSessionEventDatabase(context, Json, targetEvents).use { db ->
                assertEquals(bytes.size.toLong(), SqliteLocalAssetCatalog(db).asset(digest)?.bytes)
                assertEquals(0L, db.latestSequence("media-session"))
            }
        } finally {
            image.delete()
            pending.deleteRecursively()
            listOf(sourceSnap, sourceEvents, targetSnap, targetEvents).forEach(context::deleteDatabase)
        }
    }

    /** Distinct app-private roots simulate moving a full archive to another device. */
    private fun isolatedContext(base: Context, root: File): Context = object : ContextWrapper(base) {
        override fun getFilesDir(): File = root
        override fun getDatabasePath(name: String): File =
            File(root, "databases/$name").also { check(it.parentFile!!.isDirectory || it.parentFile!!.mkdirs()) }
        override fun openOrCreateDatabase(
            name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?,
        ): SQLiteDatabase = openOrCreateDatabase(name, mode, factory, null)
        override fun openOrCreateDatabase(
            name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?,
            handler: DatabaseErrorHandler?,
        ): SQLiteDatabase {
            val file = getDatabasePath(name)
            return SQLiteDatabase.openOrCreateDatabase(file.path, factory, handler)
        }
    }

    @Test fun completeBackupRestoresStudioDatabaseAndPaidOriginalAlongsideSessionFacts() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(base.cacheDir, "complete-backup-" + UUID.randomUUID()).apply { mkdirs() }
        try {
            val source = isolatedContext(base, File(root, "source").apply { mkdirs() })
            val destination = isolatedContext(base, File(root, "destination").apply { mkdirs() })
            val original = byteArrayOf(2, 7, 1, 8, 2, 8)
            val media = File(source.filesDir, "media-studio/paid.png")
            assertTrue(media.parentFile!!.mkdirs())
            media.writeBytes(original)
            LocalMediaDatabase(source, Json).use { db ->
                db.migrate(listOf(LocalMediaRecord(
                    id = "paid-result",
                    result = LocalMediaResult("paid-result", "test-model", "test", "IMAGE", 1L,
                        fileName = "paid.png", sessionId = "full-chat"),
                )))
            }
            val archive = ByteArrayOutputStream()
            val sessionOnly = ByteArrayOutputStream()
            SqliteSessionSnapshotStore(source, Json).use { snapshots ->
                SqliteSessionEventDatabase(source, Json).use { events ->
                    events.append("full-chat", "user/message", buildJsonObject { put("message", "hello") })
                    val manager = SqliteSessionStorageManager(
                        source, snapshots, events, studioJson = Json,
                        stageStudioSnapshot = { target ->
                            LocalMediaStore(source, Json).stageMediaStudioBackup(target)
                        },
                    )
                    manager.exportAll(sessionOnly)
                    manager.exportAll(archive, includeMediaStudio = true)
                }
            }
            fun zipNames(bytes: ByteArray): Set<String> = buildSet {
                ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        add(entry.name)
                        zip.closeEntry()
                    }
                }
            }
            assertTrue(zipNames(sessionOnly.toByteArray()).none { it.startsWith("media-studio/") })
            assertTrue("media-studio/media-studio.sqlite" in zipNames(archive.toByteArray()))
            assertTrue("media-studio/media/paid.png" in zipNames(archive.toByteArray()))

            val pending = File(destination.filesDir, "local-harness/.sqlite-restore-pending-default")
            SqliteSessionSnapshotStore(destination, Json).use { snapshots ->
                SqliteSessionEventDatabase(destination, Json).use { events ->
                    val manager = SqliteSessionStorageManager(destination, snapshots, events,
                        studioJson = Json)
                    assertEquals(0, manager.stageRestore(ByteArrayInputStream(archive.toByteArray())))
                    assertEquals("sqlite-v3-studio", File(pending, "READY").readText())
                }
            }
            // A real restart closes all SQLite owners before startup installation.
            // Installing while test-owned connections remain open leaves a live WAL
            // reader and correctly triggers SQLITE_BUSY during checkpoint.
            assertEquals(1, LocalMediaStudioBackupInstaller(destination, Json).install(
                File(pending, "media-studio-stage"), retainStaging = true,
            ))
            assertTrue(pending.isDirectory)
            SqliteSessionSnapshotStore(destination, Json).use { snapshots ->
                SqliteSessionEventDatabase(destination, Json).use { events ->
                    val restarted = SqliteSessionStorageManager(destination, snapshots, events,
                        studioJson = Json)
                    assertEquals(0, restarted.applyPendingRestore())
                }
            }
            assertTrue(!pending.exists())
            LocalMediaDatabase(destination, Json).use { db ->
                assertEquals("paid.png", db.get("paid-result")?.result?.fileName)
            }
            assertEquals(original.toList(),
                File(destination.filesDir, "media-studio/paid.png").readBytes().toList())
            SqliteSessionEventDatabase(destination, Json).use { db ->
                assertEquals(0L, db.latestSequence("full-chat"))
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun completeBackupWithMissingStudioSectionCannotCreateRestorePlan() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(base.cacheDir, "complete-backup-invalid-" + UUID.randomUUID()).apply { mkdirs() }
        try {
            val source = isolatedContext(base, File(root, "source").apply { mkdirs() })
            val destination = isolatedContext(base, File(root, "destination").apply { mkdirs() })
            val fullArchive = ByteArrayOutputStream()
            SqliteSessionSnapshotStore(source, Json).use { snapshots ->
                SqliteSessionEventDatabase(source, Json).use { events ->
                    LocalMediaDatabase(source, Json).use { it.migrate(emptyList()) }
                    SqliteSessionStorageManager(source, snapshots, events,
                        studioJson = Json,
                        stageStudioSnapshot = { LocalMediaStore(source, Json).stageMediaStudioBackup(it) },
                    ).exportAll(fullArchive, includeMediaStudio = true)
                }
            }
            val truncated = ByteArrayOutputStream()
            ZipInputStream(ByteArrayInputStream(fullArchive.toByteArray())).use { input ->
                java.util.zip.ZipOutputStream(truncated).use { output ->
                    while (true) {
                        val entry = input.nextEntry ?: break
                        if (!entry.name.startsWith("media-studio/")) {
                            output.putNextEntry(java.util.zip.ZipEntry(entry.name))
                            input.copyTo(output)
                            output.closeEntry()
                        }
                        input.closeEntry()
                    }
                }
            }
            SqliteSessionSnapshotStore(destination, Json).use { snapshots ->
                SqliteSessionEventDatabase(destination, Json).use { events ->
                    val manager = SqliteSessionStorageManager(destination, snapshots, events,
                        studioJson = Json)
                    org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                        manager.stageRestore(ByteArrayInputStream(truncated.toByteArray()))
                    }
                    assertTrue(!manager.status().pendingRestore)
                    assertTrue(!destination.getDatabasePath("local_media_v1.db").exists())
                }
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun completeBackupRestoresOntoInitializedEmptyStudioWithoutErasingReceipts() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(base.cacheDir, "complete-empty-studio-" + UUID.randomUUID()).apply { mkdirs() }
        try {
            val source = isolatedContext(base, File(root, "source").apply { mkdirs() })
            val destination = isolatedContext(base, File(root, "destination").apply { mkdirs() })
            val bytes = byteArrayOf(5, 8, 13, 21)
            val paid = File(source.filesDir, "media-studio/paid.png")
            check(paid.parentFile!!.mkdirs())
            paid.writeBytes(bytes)
            LocalMediaDatabase(source, Json).use { db ->
                db.migrate(listOf(LocalMediaRecord(id = "paid",
                    result = LocalMediaResult("paid", "test", "test", "IMAGE", 1L,
                        fileName = "paid.png", sessionId = "archived"))))
            }
            val archive = ByteArrayOutputStream()
            SqliteSessionSnapshotStore(source, Json).use { snapshots ->
                SqliteSessionEventDatabase(source, Json).use { events ->
                    events.append("archived", "user/message", buildJsonObject { put("content", "archived") })
                    SqliteSessionStorageManager(source, snapshots, events,
                        studioJson = Json,
                        stageStudioSnapshot = { LocalMediaStore(source, Json).stageMediaStudioBackup(it) },
                    ).exportAll(archive, includeMediaStudio = true)
                }
            }
            LocalMediaDatabase(destination, Json).use { db ->
                db.migrate(emptyList())
                assertEquals(null, db.get("paid"))
            }
            SqliteSessionSnapshotStore(destination, Json).use { snapshots ->
                SqliteSessionEventDatabase(destination, Json).use { events ->
                    val manager = SqliteSessionStorageManager(destination, snapshots, events,
                        studioJson = Json)
                    manager.stageRestore(ByteArrayInputStream(archive.toByteArray()))
                    assertTrue(manager.status().pendingRestore)
                }
            }
            SqliteSessionSnapshotStore(destination, Json).use { snapshots ->
                SqliteSessionEventDatabase(destination, Json).use { events ->
                    val restarted = SqliteSessionStorageManager(destination, snapshots, events,
                        studioJson = Json)
                    assertEquals(0, restarted.applyPendingRestore())
                }
            }
            LocalMediaDatabase(destination, Json).use { db ->
                assertEquals("paid.png", db.get("paid")?.result?.fileName)
            }
            assertEquals(bytes.toList(),
                File(destination.filesDir, "media-studio/paid.png").readBytes().toList())
            SqliteSessionEventDatabase(destination, Json).use { events ->
                assertEquals(0L, events.latestSequence("archived"))
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun stagedPristineStudioRestoreRefusesReceiptsCreatedBeforeInstallation() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(base.cacheDir, "late-media-conflict-" + UUID.randomUUID()).apply { mkdirs() }
        try {
            val source = isolatedContext(base, File(root, "source").apply { mkdirs() })
            val destination = isolatedContext(base, File(root, "destination").apply { mkdirs() })
            LocalMediaDatabase(source, Json).use { db ->
                db.migrate(listOf(LocalMediaRecord(id = "backed-up",
                    result = LocalMediaResult("backed-up", "test", "test", "TRANSCRIBE", 1L,
                        textOutput = "from backup", sessionId = "archived"))))
            }
            val stage = File(root, "staged")
            LocalMediaStore(source, Json).stageMediaStudioBackup(stage)
            LocalMediaDatabase(destination, Json).use { it.migrate(emptyList()) }
            val installer = LocalMediaStudioBackupInstaller(destination, Json)
            installer.validateDestination(stage)
            // A receipt added after staging is not disposable or authorized to overwrite.
            LocalMediaDatabase(destination, Json).use { db ->
                db.put(LocalMediaRecord(id = "created-later",
                    result = LocalMediaResult("created-later", "test", "test",
                        "TRANSCRIBE", 2L, textOutput = "must survive", sessionId = "current")))
            }
            org.junit.Assert.assertThrows(IllegalStateException::class.java) {
                installer.install(stage)
            }
            LocalMediaDatabase(destination, Json).use { db ->
                assertEquals("must survive", db.get("created-later")?.result?.textOutput)
                assertEquals(null, db.get("backed-up"))
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun completeBackupMergesExistingStudioAndRenamesConflictingPaidOriginal() {
        val base=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(base.cacheDir,"complete-merge-"+UUID.randomUUID()).apply { mkdirs() }
        try {
            val source=isolatedContext(base,File(root,"source").apply { mkdirs() })
            val destination=isolatedContext(base,File(root,"destination").apply { mkdirs() })
            val incoming=File(source.filesDir,"media-studio/original.png")
            check(incoming.parentFile!!.mkdirs())
            incoming.writeBytes(byteArrayOf(1,2,3))
            LocalMediaDatabase(source,Json).use { db ->
                db.migrate(listOf(LocalMediaRecord(id="original",
                    result=LocalMediaResult("original","test","test","IMAGE",1L,
                        fileName="original.png",sessionId="external-chat"))))
            }
            val archive=ByteArrayOutputStream()
            SqliteSessionSnapshotStore(source,Json).use { snapshots ->
                SqliteSessionEventDatabase(source,Json).use { events ->
                    events.append("external-chat","user/message",buildJsonObject { put("content","source") })
                    SqliteSessionStorageManager(source,snapshots,events,studioJson=Json,
                        stageStudioSnapshot = {
                            LocalMediaStore(source,Json).stageMediaStudioBackup(it)
                        }).exportAll(archive,includeMediaStudio=true)
                }
            }
            val local=File(destination.filesDir,"media-studio/original.png")
            check(local.parentFile!!.mkdirs())
            local.writeBytes(byteArrayOf(4,5,6))
            LocalMediaDatabase(destination,Json).use { db ->
                db.migrate(listOf(
                    LocalMediaRecord(id="existing",
                        result=LocalMediaResult("existing","test","test","IMAGE",1L,
                            fileName="original.png",sessionId="local-chat")),
                    LocalMediaRecord(id="local-text",
                        result=LocalMediaResult("local-text","test","test","TRANSCRIBE",2L,
                            textOutput="本机原始成果必须保留",sessionId="local-chat")),
                ))
            }
            val pending=File(destination.filesDir,"local-harness/.sqlite-restore-pending-default")
            SqliteSessionSnapshotStore(destination,Json).use { snapshots ->
                SqliteSessionEventDatabase(destination,Json).use { events ->
                    events.append("local-chat","user/message",buildJsonObject { put("content","local") })
                    val manager=SqliteSessionStorageManager(destination,snapshots,events,studioJson=Json)
                    assertEquals(0,manager.stageRestore(ByteArrayInputStream(archive.toByteArray())))
                    assertEquals("sqlite-v3-studio-merge",File(pending,"READY").readText())
                }
            }
            SqliteSessionSnapshotStore(destination,Json).use { snapshots ->
                SqliteSessionEventDatabase(destination,Json).use { events ->
                    val manager=SqliteSessionStorageManager(destination,snapshots,events,studioJson=Json)
                    assertEquals(0,manager.applyPendingRestore())
                    assertEquals(0,manager.applyPendingRestore())
                }
            }
            LocalMediaDatabase(destination,Json).use { db ->
                assertEquals("本机原始成果必须保留",db.get("local-text")?.result?.textOutput)
                assertEquals("original.png",db.get("existing")?.result?.fileName)
                val imported=requireNotNull(db.get("original")?.result?.fileName)
                assertTrue(imported!="original.png")
                assertEquals(byteArrayOf(1,2,3).toList(),
                    File(destination.filesDir,"media-studio/$imported").readBytes().toList())
            }
            assertEquals(byteArrayOf(4,5,6).toList(),local.readBytes().toList())
            SqliteSessionEventDatabase(destination,Json).use { events ->
                assertEquals("local",events.pageAfter("local-chat",-1L).single().data["content"]?.toString()?.trim('"'))
                assertEquals("source",events.pageAfter("external-chat",-1L).single().data["content"]?.toString()?.trim('"'))
            }
            assertTrue(!pending.exists())
        } finally { root.deleteRecursively() }
    }

    private fun studioDevices(block: (Context, Context) -> Unit) {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(base.cacheDir, "studio-identities-" + UUID.randomUUID()).apply { check(mkdirs()) }
        val privateBase = object : ContextWrapper(base) {
            override fun getSharedPreferences(name: String, mode: Int) =
                base.getSharedPreferences(root.name + name, mode)
        }
        try {
            block(
                isolatedContext(privateBase, root.resolve("source").apply { check(mkdirs()) }),
                isolatedContext(privateBase, root.resolve("target").apply { check(mkdirs()) }),
            )
        } finally {
            base.deleteSharedPreferences(root.name + "local_media_migration")
            root.deleteRecursively()
        }
    }

    private fun Context.seedStudio(session: String, title: String, records: List<LocalMediaRecord>) {
        SqliteSessionSnapshotStore(this, Json).use { snapshots ->
            val parent = "root-$session"
            snapshots.write(parent, buildJsonObject {
                put("id", parent); put("title", "$title-parent")
            }, 9L)
            snapshots.write(session, buildJsonObject {
                put("id", session); put("title", title)
                put("parentSessionId", parent); put("lineageId", parent)
            }, 10L)
        }
        SqliteSessionEventDatabase(this, Json).use { events ->
            events.append(session, "user/message", buildJsonObject {
                put("sessionId", session); put("content", session)
            })
        }
        LocalMediaDatabase(this, Json).use { it.migrate(records) }
    }

    private fun Context.restoreStudioFrom(source: Context): String {
        fun Context.manage(action: (SqliteSessionStorageManager) -> Unit) {
            SqliteSessionSnapshotStore(this, Json).use { snapshots ->
                SqliteSessionEventDatabase(this, Json).use { events ->
                    action(SqliteSessionStorageManager(this, snapshots, events, studioJson = Json,
                        stageStudioSnapshot = { directory ->
                            LocalMediaDatabase(this, Json).use {
                                LocalMediaStudioBackupSnapshot(this, Json).prepare(it, directory)
                            }
                        }))
                }
            }
        }
        val archive = ByteArrayOutputStream()
        source.manage { it.exportAll(archive, includeMediaStudio = true) }
        manage { assertEquals(2, it.stageRestore(archive.toByteArray())) }
        // New owners for installation, replay and the first indexed read.
        manage { assertEquals(2, it.applyPendingRestore()) }
        manage { assertEquals(0, it.applyPendingRestore()) }
        return SqliteSessionSnapshotStore(this, Json).use { snapshots ->
            val summaries = snapshots.readSummaries()
            assertEquals(4, summaries.size)
            val sibling = summaries.single { it.title == "incoming" }
            val parent = summaries.single { it.title == "incoming-parent" }
            assertNotEquals(summaries.single { it.title == "local-parent" }.id, parent.id)
            assertEquals(parent.id, sibling.lineageId)
            val snapshot = requireNotNull(snapshots.read(sibling.id)).document.payload
            assertEquals(JsonPrimitive(parent.id), snapshot["parentSessionId"])
            assertEquals(JsonPrimitive(parent.id), snapshot["lineageId"])
            sibling.id
        }
    }

    private fun receipt(id: String, session: String?, revision: String? = null) =
        LocalMediaRecord(id, result = LocalMediaResult(id, "model", "provider", "TRANSCRIBE", 1L,
            sessionId = session, revisionOf = revision, textOutput = "same", sourceMessageId = "child"))

    @Test fun studioMergeKeepsBothCollidingRevisionFamiliesIndependentlyOperable() = studioDevices { source, target ->
        fun family(): List<LocalMediaRecord> {
            fun video(id: String, previous: String?) = LocalMediaRecord(id, video = LocalMediaVideoTask(
                id, "offer", "route", "provider", "model", "profile", 2L, 3L, LocalMediaVideoPhase.FAILED,
                sessionId = "same", revisionOf = previous, providerTaskId = "same",
            ))
            return listOf(
                receipt("same", "same"),
                receipt("child", "same", "same").copy(job = LocalMediaCreationJob(
                    "child", "same", "TRANSCRIBE", "provider", "model", "same", 1L,
                    LocalMediaCreationPhase.SUCCEEDED, revisionOf = "same",
                )),
                receipt("leaf", "same", "child"), video("clip", null), video("edit", "clip"),
            )
        }
        val local = family()
        source.seedStudio("same", "incoming", family())
        target.seedStudio("same", "local", local)
        val imported = target.restoreStudioFrom(source)
        assertNotEquals("same", imported)
        SqliteSessionEventDatabase(target, Json).use { events ->
            val event = events.pageAfter(imported, -1L).single().data
            assertEquals(JsonPrimitive(imported), event["sessionId"])
            assertEquals(JsonPrimitive("same"), event["content"])
        }
        val leafId = LocalMediaDatabase(target, Json).use { db ->
            assertEquals(local.toSet(), db.activeForSession("same").toSet())
            val rows = db.activeForSession(imported)
            assertEquals(5, rows.size)
            val ids = rows.map { it.id }.toSet()
            assertTrue(ids.intersect(local.map { it.id }.toSet() + imported).isEmpty())
            for (row in rows) {
                assertEquals(row, db.get(row.id))
                assertEquals(imported, row.sessionId)
                row.result?.let {
                    assertEquals(row.id, it.id)
                    assertEquals(imported, it.sessionId)
                    assertEquals("same", it.textOutput)
                    assertEquals("child", it.sourceMessageId)
                }
            }
            val parent = rows.mapNotNull { it.result }.single { it.revisionOf == null }
            val child = rows.single { it.job != null }
            assertEquals(parent.id, child.result?.revisionOf)
            assertEquals(parent.id, child.job?.revisionOf)
            assertEquals(child.id, child.job?.id)
            assertEquals("same", child.job?.prompt)
            val edit = rows.single { it.video?.revisionOf != null }
            assertEquals(edit.id, edit.video?.id)
            assertEquals("same", edit.video?.providerTaskId)
            val original = rows.mapNotNull { it.video }.single { it.revisionOf == null }
            assertEquals(original.id, edit.video?.revisionOf)
            rows.single { it.result?.revisionOf == child.id }.id
        }
        val store = LocalMediaStore(target, Json)
        store.removeRevisionFamily(leafId)
        assertTrue(store.page(imported).results.isEmpty())
        assertTrue(store.page(imported).jobs.isEmpty())
        assertEquals(2, store.page(imported).videos.size)
        assertEquals(local.mapNotNull { it.result }.toSet(), store.page("same").results.toSet())
        store.removeRevisionFamily("clip")
        assertTrue(store.page("same").videos.isEmpty())
        assertEquals(2, store.page(imported).videos.size)
    }

    @Test fun studioMergeAlsoReservesSessionOwnersThatOnlySurviveInStudio() = studioDevices { source, target ->
        source.seedStudio("source", "incoming", listOf(
            receipt("live", "source"), receipt("detached", "target"), receipt("legacy", null),
        ))
        target.seedStudio("target", "local", listOf(receipt("original", "source")))
        val imported = target.restoreStudioFrom(source)
        assertNotEquals("source", imported)
        LocalMediaDatabase(target, Json).use { db ->
            assertEquals("original", db.activeForSession("source").single().id)
            assertEquals("live", db.activeForSession(imported).single().id)
            assertTrue(db.activeForSession("target").isEmpty())
            val owner = requireNotNull(db.get("detached")?.sessionId)
            assertNotEquals(imported, owner)
            assertEquals("detached", db.activeForSession(owner).single().id)
            assertEquals(receipt("legacy", null), db.get("legacy"))
        }
    }

    @Test fun studioMergeKeepsMissingParentsUnresolvedOnBothDevices() = studioDevices { source, target ->
        source.seedStudio("source", "incoming", listOf(
            receipt("child", "source", "absent"), receipt("local-gap", "source"),
        ))
        target.seedStudio("target", "local", listOf(
            receipt("absent", "target"), receipt("local-child", "target", "local-gap"),
        ))
        assertEquals("source", target.restoreStudioFrom(source))
        LocalMediaDatabase(target, Json).use { db ->
            val previous = requireNotNull(db.get("child")?.result?.revisionOf)
            assertEquals(null, db.get(previous))
            assertEquals(null, db.get("local-gap"))
            assertEquals(receipt("absent", "target"), db.get("absent"))
            assertEquals(receipt("local-child", "target", "local-gap"), db.get("local-child"))
            assertEquals(2, db.activeForSession("source").size)
        }
    }

    @Test fun initializedEmptyStudioIndexesReceiptsUnderImportedSibling() = studioDevices { source, target ->
        source.seedStudio("same", "incoming", listOf(receipt("same", "same")))
        target.seedStudio("same", "local", emptyList())
        val imported = target.restoreStudioFrom(source)
        assertNotEquals("same", imported)
        LocalMediaDatabase(target, Json).use { db ->
            assertTrue(db.activeForSession("same").isEmpty())
            assertEquals(receipt("same", imported), db.activeForSession(imported).single())
        }
    }

    @Test fun interruptedCleanupOfCommittedRestoreNeverReplaysInstalledDatabases() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(base.cacheDir, "committed-cleanup-" + UUID.randomUUID()).apply { mkdirs() }
        try {
            val context = isolatedContext(base, File(root, "destination").apply { mkdirs() })
            val committed = File(context.filesDir, "local-harness/.sqlite-restore-committed-default")
            check(committed.mkdirs())
            File(committed, "READY").writeText("sqlite-v3-studio")
            File(committed, "incomplete-garbage").writeText("already-installed")
            SqliteSessionSnapshotStore(context, Json).use { snapshots ->
                SqliteSessionEventDatabase(context, Json).use { events ->
                    events.append("preserve", "user/message", buildJsonObject { put("value", "existing") })
                    val manager = SqliteSessionStorageManager(context, snapshots, events)
                    assertEquals(0, manager.applyPendingRestore())
                    assertTrue(!committed.exists())
                    assertEquals(0L, events.latestSequence("preserve"))
                    assertTrue(!manager.status().pendingRestore)
                }
            }
        } finally { root.deleteRecursively() }
    }
}
