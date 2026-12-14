package com.labteto.dshmobile.local.session

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.labteto.dshmobile.local.persistence.DurableFileCommit
import com.labteto.dshmobile.local.model.LocalMediaStudioBackupInstaller
import com.labteto.dshmobile.local.model.LocalMediaStudioBackupSnapshot
import com.labteto.dshmobile.local.model.LocalMediaStudioZipEntries
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

/**
 * New SQLite-only session storage administration. No legacy JSONL/JSON export,
 * restore or compaction path can silently omit the authoritative SQLite events.
 *
 * Both copies are consistent per database (VACUUM INTO). The event archive is the
 * fact authority; session snapshots are reconstructible, so they need not share
 * one cross-database write transaction.
 */
internal class SqliteSessionStorageManager(
    private val context: Context,
    private val snapshots: SqliteSessionSnapshotStore,
    private val events: SqliteSessionEventDatabase,
    private val snapshotDatabaseName: String = "local_session_snapshots_v1.db",
    private val eventDatabaseName: String = "local_session_events_v1.db",
    private val restoreKey: String = "default",
    private val legacyDomainCodecs: List<LocalSessionDomainCodec> = emptyList(),
    private val studioJson: Json = Json,
    private val stageStudioSnapshot: ((File) -> LocalMediaStudioBackupSnapshot.Prepared)? = null,
) {
    private val pendingRoot get() = File(context.filesDir, "local-harness/.sqlite-restore-pending-$restoreKey")
    private val committedRoot get() = File(context.filesDir, "local-harness/.sqlite-restore-committed-$restoreKey")
    private val snapshotFile get() = context.getDatabasePath(snapshotDatabaseName)
    private val eventFile get() = context.getDatabasePath(eventDatabaseName)
    private val mediaBackup get() = SqliteSessionMediaArchive(context)

    fun status(): LocalSessionStorageStatus {
        val files = listOf(snapshotFile, eventFile).flatMap { source ->
            listOf(source, File(source.path + "-wal"), File(source.path + "-shm"))
        }
        return LocalSessionStorageStatus(
            totalBytes = files.sumOf { if (it.isFile) it.length() else 0L } +
                File(context.filesDir, "local-harness/workspace/.dsh/attachments")
                    .listFiles().orEmpty().sumOf { if (it.isFile) it.length() else 0L },
            freeBytes = context.filesDir.usableSpace,
            budgetBytes = LocalSessionStorageStatus.DEFAULT_BUDGET_BYTES,
            sessionCount = snapshots.readSummaries().size,
            rawSegmentCount = 0,
            compressedSegmentCount = 0,
            pendingRestore = File(pendingRoot, "READY").isFile,
            restorePauseReason = LOCAL_CONFLICT.takeIf { File(pendingRoot, PAUSED).isFile },
        )
    }

    /** Shared Session owner supplies environment diagnostics as well as settings. */
    fun diagnosticSummary(): String {
        val core = status()
        val mediaRoot = File(context.filesDir, "local-harness/workspace/.dsh/attachments")
        val mediaBytes = mediaRoot.listFiles().orEmpty()
            .sumOf { if (it.isFile) it.length() else 0L }
        val total = core.totalBytes
        val databaseBytes = core.totalBytes - mediaBytes
        val warning = if (total >= core.budgetBytes || core.lowFreeSpace) "（空间偏紧）" else ""
        val mib = 1024L * 1024L
        return "会话存储：${total / mib} MiB（SQLite及WAL ${databaseBytes / mib} MiB，附件 ${mediaBytes / mib} MiB），" +
            "设备可用 ${core.freeBytes / mib} MiB${warning}"
    }

    suspend fun compactAll() {
        val maintenance = SqliteSessionConsistencyGate.acquireExclusive()
        try {
        listOf(snapshots.writableDatabase, events.writableDatabase).forEach { db ->
            db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { result ->
                if (result.moveToFirst()) {
                    check(result.getInt(0) == 0) { "SQLite WAL 仍被活动读者占用" }
                }
            }
            db.execSQL("VACUUM")
        }
        // The V6 legacy rewrite already committed atomically. Only mark its physical
        // reclaim complete after BOTH databases have passed checkpoint and VACUUM.
        if (events.needsRequestVacuum()) events.finishRequestVacuum()
        } finally { maintenance.unlock() }
    }

    fun exportAll(output: OutputStream, includeMediaStudio: Boolean = false): Long {
        val staging = File(context.cacheDir, "sqlite-session-export-${UUID.randomUUID()}")
        check(staging.mkdirs()) { "无法创建 SQLite 备份工作目录" }
        val snapshotCopy = File(staging, SNAPSHOT_ENTRY)
        val eventCopy = File(staging, EVENT_ENTRY)
        try {
            // Freeze the pair during both SQLite snapshots only. Slow ZIP/USB
            // streaming must not block fresh messages or Work event writes.
            val archiveLease = SqliteSessionConsistencyGate.acquireExclusive()
            try {
                backup(snapshots.readableDatabase, snapshotCopy)
                backup(events.readableDatabase, eventCopy)
            } finally {
                archiveLease.unlock()
            }
            validateSnapshotEventCursors(snapshotCopy, eventCopy)
            // Freeze Media Studio database and its originals through the Studio owner.
            // Complete export must fail rather than silently omit paid media.
            val studio = if (includeMediaStudio) {
                requireNotNull(stageStudioSnapshot) { "当前运行环境未接入媒体工作室备份" }(
                    File(staging, STUDIO_STAGE_DIR),
                )
            } else null
            var written = 0L
            // ZIP bytes stream to the destination; no whole-archive memory buffer.
            ZipOutputStream(output.buffered()).use { zip ->
                listOf(snapshotCopy, eventCopy).forEach { source ->
                    zip.putNextEntry(ZipEntry(source.name))
                    source.inputStream().buffered().use { input ->
                        written += input.copyTo(zip)
                    }
                    zip.closeEntry()
                }
                written += mediaBackup.export(zip, eventCopy)
                if (studio != null) {
                    written += LocalMediaStudioZipEntries(context, studioJson).writeInto(zip, studio)
                }
                zip.putNextEntry(ZipEntry(SCOPE_ENTRY))
                val scopeBytes = (if (studio != null) FULL_SCOPE_PAYLOAD else SCOPE_PAYLOAD)
                    .toByteArray(Charsets.UTF_8)
                zip.write(scopeBytes)
                zip.closeEntry()
                written += scopeBytes.size
                check(written <= MAX_UNPACKED_BYTES) {
                    "SQLite 会话与附件备份解压体积超过当前恢复上限"
                }
            }
            return written
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun backup(db: SQLiteDatabase, destination: File) {
        require(!destination.exists()) { "备份目标已存在" }
        // Android 16+ / SQLite 3.27+: a consistent WAL-aware live snapshot.
        db.execSQL("VACUUM INTO ?", arrayOf(destination.absolutePath))
        validateDatabase(destination)
    }

    /**
     * Explicit legacy v1 ZIP conversion. All old files are first validated by
     * the original legacy archive reader inside a private isolated directory,
     * then upgraded into throwaway SQLite copies. Only the resulting verified
     * SQLite+media ZIP is offered to the normal staging owner.
     *
     * Old ZIP files never contained full original workspace media. Media bytes
     * available in this device's managed attachment directory accompany the
     * converted backup; missing historic attachments are not invented.
     */
    @Synchronized
    fun stageLegacyRestore(archive: InputStream): Int {
        require(!pendingRoot.exists()) { "存在尚未生效的恢复，请先处理" }
        check(isEmptyDatabase(snapshotFile) && isEmptyDatabase(eventFile, allowLocalProgress = true)) {
            "旧版会话 ZIP 只能导入空的 SQLite 会话库，不能覆盖本机资料"
        }
        val key = UUID.randomUUID().toString().replace("-", "")
        val conversionRoot = File(context.cacheDir, "session-legacy-convert-$key")
        val legacyRoot = File(conversionRoot, "sessions")
        val legacySnapshotName = "legacy-converted-snapshot-$key.db"
        val legacyEventName = "legacy-converted-event-$key.db"
        check(legacyRoot.mkdirs()) { "无法创建旧会话隔离转换目录" }
        try {
            // V1 published a 64 MiB maximum; keep the same admission contract.
            val raw = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(32 * 1024)
            archive.use { input ->
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    require(raw.size().toLong() + n <= 64L * 1024L * 1024L) {
                        "旧版 ZIP 超过原格式 64 MiB 上限，禁止截断转换"
                    }
                    raw.write(buffer, 0, n)
                }
            }
            val legacy = LocalSessionStorageManager(legacyRoot, Json)
            val count = legacy.stageRestore(raw.toByteArray())
            require(count > 0 && legacy.applyPendingRestore() > 0) {
                "旧版 ZIP 没有可转换的完整会话"
            }
            SqliteSessionSnapshotStore(context, Json, legacySnapshotName,
                domainCodecs = legacyDomainCodecs).use { targetSnapshots ->
                SqliteSessionEventDatabase(context, Json, legacyEventName).use { targetEvents ->
                    LocalLegacySqliteMigration(conversionRoot, legacyRoot, Json,
                        targetSnapshots, targetEvents).migrate()
                    check(targetSnapshots.readSummaries().size == count) {
                        "旧版会话转换数量不一致，禁止提交"
                    }
                }
            }
            val eventCopy = context.getDatabasePath(legacyEventName)
            val snapshotCopy = context.getDatabasePath(legacySnapshotName)
            val converted = File(conversionRoot, "converted.sqlite.zip")
            ZipOutputStream(converted.outputStream().buffered()).use { zip ->
                for ((source, name) in listOf(
                    snapshotCopy to SNAPSHOT_ENTRY,
                    eventCopy to EVENT_ENTRY,
                )) {
                    check(source.isFile) { "转换后的 SQLite 数据库缺失：$name" }
                    zip.putNextEntry(ZipEntry(name))
                    source.inputStream().buffered().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
                mediaBackup.export(zip, eventCopy)
            }
            return converted.inputStream().buffered().use { input -> stageRestore(input) }
        } finally {
            conversionRoot.deleteRecursively()
            context.deleteDatabase(legacySnapshotName)
            context.deleteDatabase(legacyEventName)
        }
    }

    /** Compatibility entry for existing in-memory tests and callers. */
    fun stageRestore(archive: ByteArray): Int {
        require(archive.isNotEmpty() && archive.size <= MAX_ZIP_BYTES) { "SQLite 备份压缩包为空或超限" }
        return stageRestore(ByteArrayInputStream(archive))
    }

    /** Stage SAF/file backups directly from a stream, independent of ZIP size. */
    @Synchronized
    fun stageRestore(archive: InputStream): Int {
        require(!pendingRoot.exists()) { "已有待恢复数据，请重启应用处理" }
        val staging = File(context.filesDir, "local-harness/.sqlite-restore-${UUID.randomUUID()}")
        check(staging.mkdirs()) { "无法建立 SQLite 恢复隔离目录" }
        try {
            val names = linkedSetOf<String>()
            var studioReceiver: LocalMediaStudioZipEntries.Receiver? = null
            var bytes = 0L
            var lastFreeSpaceCheck = 0L
            ZipInputStream(archive).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.name.startsWith(LocalMediaStudioZipEntries.PREFIX)) {
                        val receiver = studioReceiver ?: LocalMediaStudioZipEntries(context, studioJson)
                            .Receiver(File(staging, STUDIO_STAGE_DIR)).also { studioReceiver = it }
                        receiver.accept(entry, zip)
                        zip.closeEntry()
                        continue
                    }
                    val mediaEntry = entry.name.startsWith(SqliteSessionMediaArchive.MEDIA_PREFIX) &&
                        SqliteSessionMediaArchive.validFilename(
                            entry.name.removePrefix(SqliteSessionMediaArchive.MEDIA_PREFIX))
                    require(!entry.isDirectory &&
                        (entry.name == SNAPSHOT_ENTRY || entry.name == EVENT_ENTRY ||
                            entry.name == SqliteSessionMediaArchive.MANIFEST_ENTRY ||
                            entry.name == SCOPE_ENTRY || mediaEntry) &&
                        names.add(entry.name)) { "SQLite 备份含未知或重复文件" }
                    val target = if (mediaEntry) File(
                        staging, SqliteSessionMediaArchive.STAGED_MEDIA_DIR + "/" +
                            entry.name.removePrefix(SqliteSessionMediaArchive.MEDIA_PREFIX),
                    ) else File(staging, entry.name)
                    target.parentFile?.mkdirs()
                    target.outputStream().buffered().use { out ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            val n = zip.read(buffer)
                            if (n < 0) break
                            bytes += n
                            require(bytes <= MAX_UNPACKED_BYTES) { "SQLite 备份解压数据超限" }
                            // Large stream imports must leave room for SQLite recovery and app activity.
                            if (bytes - lastFreeSpaceCheck >= 8L * 1024L * 1024L) {
                                check(staging.usableSpace > 64L * 1024L * 1024L) {
                                    "本机空闲空间不足，无法安全恢复完整媒体备份"
                                }
                                lastFreeSpaceCheck = bytes
                            }
                            out.write(buffer, 0, n)
                        }
                    }
                    zip.closeEntry()
                    if (entry.name == SNAPSHOT_ENTRY || entry.name == EVENT_ENTRY)
                        validateDatabase(target)
                }
            }
            require(SNAPSHOT_ENTRY in names && EVENT_ENTRY in names) {
                "SQLite 备份缺少快照数据库或事件数据库"
            }
            // The legacy two-DB-only archive is incomplete when it contains
            // image references; never silently treat that as a full media restore.
            require(SqliteSessionMediaArchive.MANIFEST_ENTRY in names) {
                "旧 SQLite 备份不含图片原文件；请导出完整媒体备份"
            }
            val completeStudio = validateArchiveScope(staging, names)
            val mediaDatabase = context.getDatabasePath("local_media_v1.db")
            val reserved = if (completeStudio) emptySet() else reservedStudioSessions(mediaDatabase)
            val baseline = destinationRevision(completeStudio, reserved)
            validateSessionPair(staging, names)
            val merging = !isEmptyDatabase(snapshotFile) || !isEmptyDatabase(eventFile)
            // Media Studio can hold valuable paid records even when the Session
            // editor is empty. Its presence also requires an additive merge.
            val mediaOccupied = if (completeStudio && mediaDatabase.exists()) {
                SQLiteDatabase.openDatabase(mediaDatabase.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                    db.rawQuery("SELECT 1 FROM media LIMIT 1", null).use { it.moveToFirst() }
                }
            } else false
            val mergeExisting = merging || mediaOccupied
            if (completeStudio) {
                requireNotNull(studioReceiver) { "完整备份缺少媒体工作室数据库与文件清单" }
                    .validateStaged()
                validateStudioTables(staging)
                if (!mergeExisting) LocalMediaStudioBackupInstaller(context, studioJson).validateDestination(
                    File(staging, STUDIO_STAGE_DIR),
                )
            } else {
                require(studioReceiver == null) { "会话备份范围声明不包含媒体工作室，但归档含媒体数据" }
            }
            val remapSessions = if (mergeExisting || reserved.isNotEmpty()) {
                SqliteCrossDeviceMerge(context, studioJson).checkAliases(
                    File(staging, SNAPSHOT_ENTRY), File(staging, EVENT_ENTRY),
                    File(staging, "$STUDIO_STAGE_DIR/media-studio.sqlite").takeIf { completeStudio },
                    snapshotFile, eventFile, mediaDatabase.takeIf { completeStudio }, reserved,
                )
            } else false
            val willMerge = mergeExisting || remapSessions
            // Only after all read-only checks pass. A merge imports portable rows only;
            // an empty-device install must also leave device migration progress behind.
            if (!willMerge) SqliteRestorePreflight.clearForeignReceipts(File(staging, EVENT_ENTRY))
            val sessions = countRows(File(staging, SNAPSHOT_ENTRY), "session_snapshots")
            // READY must never outlive the archive bytes it authorizes. Flush the verified
            // tree before exposing the plan; a later status/count read is not its commit.
            staging.walkBottomUp().onFail { _, failure -> throw failure }.forEach { file ->
                if (file.isDirectory) DurableFileCommit.syncDirectory(file)
                else DurableFileCommit.syncFile(file)
            }
            val version = if (completeStudio) "sqlite-v3-studio" else "sqlite-v2-media"
            DurableFileCommit.replace(File(staging, ADMISSION), baseline.toByteArray())
            DurableFileCommit.replace(File(staging, "READY"),
                (if (willMerge) "$version-merge" else version).toByteArray())
            check(staging.renameTo(pendingRoot)) { "SQLite 备份无法提交恢复计划" }
            DurableFileCommit.syncDirectory(requireNotNull(pendingRoot.parentFile))
            return sessions
        } finally {
            if (staging.exists()) staging.deleteRecursively()
        }
    }

    /** A pre-install destination change is recoverable, unlike an interrupted file swap. */
    private class DestinationChanged : IllegalArgumentException(LOCAL_CONFLICT)

    /** Compare durable logical identities, not SQLite/WAL bytes. A checkpoint or VACUUM alone
     * must never invalidate admission. Do not copy event bodies, prompts or attachment bytes. */
    private fun destinationRevision(includeStudio: Boolean, reserved: Set<String>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        fun field(value: String) {
            val bytes = value.toByteArray(Charsets.UTF_8)
            digest.update((bytes.size.toString() + ":").toByteArray(Charsets.UTF_8))
            digest.update(bytes)
        }
        fun scan(file: File, table: String, columns: String, key: String, optional: Boolean = false) {
            field(table)
            if (!file.exists()) return
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                if (optional && table !in SqliteRestorePreflight.tables(db)) return@use
                db.rawQuery("SELECT $columns FROM $table ORDER BY $key", null).use { rows ->
                    val indices = rows.columnNames.indices
                    while (rows.moveToNext()) indices.forEach { field(rows.getString(it)) }
                }
            }
        }
        scan(snapshotFile, "session_snapshots", "id,revision,updated_at", "id")
        scan(eventFile, "session_event_cursors", "session_id,instance,next_sequence", "session_id")
        scan(eventFile, "local_asset_locations", "relative_path,asset_id,byte_size", "relative_path", optional = true)
        if (includeStudio) {
            scan(context.getDatabasePath("local_media_v1.db"), "media", "id,timestamp,pending,deleted", "id")
        } else if (reserved.isNotEmpty()) {
            // The ordered owner set, not Studio content updates, can change a Session alias.
            field("studio-session-owners")
            reserved.forEach(::field)
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    private fun verifiedRestoreVersion(): String {
        val ready = File(pendingRoot, "READY")
        check(ready.isFile && ready.length() in 1L..64L) { "SQLite 恢复计划标记缺失或无效" }
        val version = ready.readText()
        check(version in setOf("sqlite-v2-media", "sqlite-v3-studio",
            "sqlite-v2-media-merge", "sqlite-v3-studio-merge")) { "未知的 SQLite 恢复版本" }
        return version
    }

    /** Never offer cancellation if an older build might have installed one half of the pair. */
    private fun installationMayHaveStarted(version: String): Boolean {
        if (listOf("INSTALLING", "$STUDIO_STAGE_DIR/INSTALLING", ".merge-plan/PREPARED").any {
                Files.exists(File(pendingRoot, it).toPath(), LinkOption.NOFOLLOW_LINKS)
            }) return true
        if (version.endsWith("-merge")) return false
        val originals = listOf(
            File(pendingRoot, SNAPSHOT_ENTRY) to snapshotFile,
            File(pendingRoot, EVENT_ENTRY) to eventFile,
        )
        return originals.any { (staged, installed) ->
            installed.isFile && staged.isFile && sameBytes(staged, installed) && !isEmptyDatabase(installed)
        }
    }

    /** Startup only handles a *known* destination conflict. Unknown markers, malformed inputs or
     * post-install failures must not result in publication of a half-installed database pair. */
    @Synchronized
    fun resolvePendingRestoreAtStartup() {
        try {
            applyPendingRestore()
        } catch (conflict: DestinationChanged) {
            pauseBeforeInstallation()
        } catch (conflict: RestoreIdentityConflict) {
            // Older builds admitted repeated archives. Keep the original files available
            // and allow cancellation, but never publish a partially installed pair.
            pauseBeforeInstallation()
        }
    }

    private fun pauseBeforeInstallation() {
        check(!installationMayHaveStarted(verifiedRestoreVersion())) { "恢复已进入安装阶段，不能暂停" }
        val paused = File(pendingRoot, PAUSED)
        if (!paused.exists()) DurableFileCommit.replace(paused, PAUSE_MARKER.toByteArray())
    }

    /** Cancel only a staged, not-yet-started restore. Once installation begins
     * its original ZIP and verified files must remain for safe idempotent replay.
     */
    @Synchronized
    fun cancelPendingRestore(): Boolean {
        if (!pendingRoot.exists()) return false
        check(!installationMayHaveStarted(verifiedRestoreVersion())) {
            "恢复安装已经开始，必须继续完成；不能撤销部分安装的数据"
        }
        // Commit cancellation atomically. A crash during cleanup can never re-arm this plan.
        check(!committedRoot.exists()) { "上一次恢复尚未完成清理" }
        Files.move(pendingRoot.toPath(), committedRoot.toPath(), StandardCopyOption.ATOMIC_MOVE)
        DurableFileCommit.syncDirectory(requireNotNull(committedRoot.parentFile))
        cleanupCommittedRestore()
        return true
    }

    @Synchronized
    fun applyPendingRestore(): Int {
        // A completed install may have been interrupted during garbage collection.
        // The atomic directory rename is the durable commit boundary; this cleanup
        // never replays a completed install or requires its already-deleted manifest.
        cleanupCommittedRestore()
        if (!pendingRoot.exists()) return 0
        val restoreVersion = verifiedRestoreVersion()
        val completeStudio = restoreVersion.startsWith("sqlite-v3-studio")
        val paused = File(pendingRoot, PAUSED)
        if (paused.exists()) {
            check(paused.isFile && paused.length() == PAUSE_MARKER.length.toLong() &&
                paused.readText() == PAUSE_MARKER && !installationMayHaveStarted(restoreVersion)) {
                "恢复状态无法确认，已保留原始计划"
            }
            throw DestinationChanged()
        }
        val admission = File(pendingRoot, ADMISSION)
        if (!installationMayHaveStarted(restoreVersion)) {
            val reserved = if (completeStudio) emptySet() else {
                reservedStudioSessions(context.getDatabasePath("local_media_v1.db"))
            }
            if (admission.exists()) {
                check(admission.isFile && admission.length() == 64L) { "恢复计划缺少有效的本机版本" }
                val baseline = admission.readText()
                check(baseline.matches(Regex("[a-f0-9]{64}"))) { "恢复计划的本机版本无效" }
                if (baseline != destinationRevision(completeStudio, reserved)) throw DestinationChanged()
            } else if (reserved.isNotEmpty() && !restoreVersion.endsWith("-merge")) {
                // A legacy direct-install plan cannot prove that it reserved these owners.
                throw DestinationChanged()
            }
        }
        // Re-read both the staged files and the live catalogs before any WAL checkpoint,
        // attachment installation or merge. Either could have changed since admission.
        val mediaNames = buildSet {
            add(SNAPSHOT_ENTRY)
            add(EVENT_ENTRY)
            add(SqliteSessionMediaArchive.MANIFEST_ENTRY)
            if (File(pendingRoot, SCOPE_ENTRY).isFile) add(SCOPE_ENTRY)
            File(pendingRoot, SqliteSessionMediaArchive.STAGED_MEDIA_DIR)
                .listFiles().orEmpty().forEach { add(SqliteSessionMediaArchive.MEDIA_PREFIX + it.name) }
        }
        check(validateArchiveScope(pendingRoot, mediaNames) == completeStudio) {
            "SQLite 恢复计划与完整备份范围不一致"
        }
        if (completeStudio) {
            LocalMediaStudioBackupSnapshot(context, studioJson).validate(
                File(pendingRoot, STUDIO_STAGE_DIR),
            )
            validateStudioTables(pendingRoot)
            if (!restoreVersion.endsWith("-merge") && !installationMayHaveStarted(restoreVersion)) {
                LocalMediaStudioBackupInstaller(context, studioJson).validateDestination(
                    File(pendingRoot, STUDIO_STAGE_DIR),
                )
            }
        }
        validateDatabase(File(pendingRoot, SNAPSHOT_ENTRY))
        validateDatabase(File(pendingRoot, EVENT_ENTRY))
        validateSessionPair(pendingRoot, mediaNames)
        if (restoreVersion.endsWith("-merge")) {
            // All original files stay untouched until an immutable merged pair is
            // prepared. Interrupted installs replay from the same verified images.
            val imported = SqliteCrossDeviceMerge(context, studioJson).apply(
                pendingRoot, snapshotFile, eventFile, completeStudio,
            )
            check(!Files.exists(committedRoot.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                "已提交的跨设备恢复目录发生冲突"
            }
            Files.move(pendingRoot.toPath(), committedRoot.toPath(), StandardCopyOption.ATOMIC_MOVE)
            DurableFileCommit.syncDirectory(requireNotNull(committedRoot.parentFile))
            cleanupCommittedRestore()
            return imported
        }
        val sources = listOf(
            File(pendingRoot, SNAPSHOT_ENTRY) to snapshotFile,
            File(pendingRoot, EVENT_ENTRY) to eventFile,
        )
        // Older, already staged ZIPs may still contain foreign process migration rows.
        // Do not edit bytes belonging to a partially installed transaction.
        if (!File(pendingRoot, "INSTALLING").exists()) {
            val eventImage = File(pendingRoot, EVENT_ENTRY)
            SqliteRestorePreflight.clearForeignReceipts(eventImage)
            DurableFileCommit.syncFile(eventImage)
        }
        sources.forEach { (src, dst) ->
            if (dst.exists() && !sameBytes(src, dst) && !isEmptyDatabase(dst)) {
                if (!installationMayHaveStarted(restoreVersion)) throw DestinationChanged()
                error("已有 SQLite 会话数据，恢复拒绝覆盖")
            }
        }
        sources.forEach { (src, dst) ->
            if (dst.exists()) {
                settleStoppedWal(dst)
                require(sameBytes(src, dst) || isEmptyDatabase(dst)) { "已有 SQLite 会话数据，恢复拒绝覆盖" }
            }
        }
        // Durable fence: never allow UI cancellation after any installed media/DB bytes.
        val installing = File(pendingRoot, "INSTALLING")
        DurableFileCommit.replace(installing, byteArrayOf(1))
        // Preserve Studio staging until Session DBs commit. A process death
        // replays only the same verified bytes, with no duplicated side effects.
        if (completeStudio) {
            LocalMediaStudioBackupInstaller(context, studioJson).install(
                File(pendingRoot, STUDIO_STAGE_DIR), retainStaging = true,
            )
        }
        // Install and hash-verify all attachments before committing a SQLite DB
        // that may reference them. Retrying after process death is idempotent.
        mediaBackup.installStaged(pendingRoot)
        sources.forEach { (src, dst) ->
            if (dst.exists() && sameBytes(src, dst)) {
                DurableFileCommit.syncFile(dst)
                DurableFileCommit.syncDirectory(requireNotNull(dst.parentFile))
                return@forEach
            }
            dst.parentFile?.mkdirs()
            val tmp = File(dst.parentFile, dst.name + ".restore-tmp")
            if (tmp.exists()) check(tmp.delete())
            src.copyTo(tmp, overwrite = false)
            DurableFileCommit.syncFile(tmp)
            check(tmp.renameTo(dst)) { "SQLite 备份恢复无法完成：${dst.name}" }
            DurableFileCommit.syncDirectory(requireNotNull(dst.parentFile))
        }
        val count = countRows(File(pendingRoot, SNAPSHOT_ENTRY), "session_snapshots")
        check(!Files.exists(committedRoot.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            "SQLite 恢复已提交目录发生冲突，禁止覆盖"
        }
        Files.move(pendingRoot.toPath(), committedRoot.toPath(), StandardCopyOption.ATOMIC_MOVE)
        DurableFileCommit.syncDirectory(requireNotNull(committedRoot.parentFile))
        cleanupCommittedRestore()
        return count
    }

    /**
     * A backup whose snapshot cursor is ahead of its event authority is unsafe:
     * replay after restore could repeat effects or omit committed messages.
     * Validate user-imported ZIPs as well as locally exported pairs.
     */
    private fun cleanupCommittedRestore() {
        if (!Files.exists(committedRoot.toPath(), LinkOption.NOFOLLOW_LINKS)) return
        check(committedRoot.isDirectory && !Files.isSymbolicLink(committedRoot.toPath())) {
            "SQLite 已提交恢复目录存在不安全的文件类型"
        }
        check(committedRoot.deleteRecursively()) { "SQLite 已成功恢复，但清理已提交暂存文件失败" }
        DurableFileCommit.syncDirectory(requireNotNull(committedRoot.parentFile))
    }

    private fun validateSnapshotEventCursors(snapshotCopy: File, eventCopy: File) {
        SQLiteDatabase.openDatabase(
            snapshotCopy.path, null, SQLiteDatabase.OPEN_READONLY,
        ).use { snapshotsDb ->
            SQLiteDatabase.openDatabase(
                eventCopy.path, null, SQLiteDatabase.OPEN_READONLY,
            ).use { eventsDb ->
                snapshotsDb.rawQuery(
                    "SELECT id,payload FROM session_snapshots", null,
                ).use { rows ->
                    while (rows.moveToNext()) {
                        val id = rows.getString(0)
                        val payload = Json.parseToJsonElement(rows.getString(1)).jsonObject
                        val latest = eventsDb.rawQuery(
                            "SELECT next_sequence FROM session_event_cursors WHERE session_id=?",
                            arrayOf(id),
                        ).use { cursor ->
                            if (cursor.moveToFirst()) cursor.getLong(0) - 1L else -1L
                        }
                        listOf(
                            "transcriptProjectedThroughSequence",
                            "controlProjectedThroughSequence",
                        ).forEach { key ->
                            val value = (payload[key] as? JsonPrimitive)?.longOrNull
                            check(value == null || value in -1L..latest) {
                                "SQLite 备份会话 $id 的 $key 游标越界：$value（日志末尾 $latest）"
                            }
                        }
                    }
                }
            }
        }
    }

    private fun validateDatabase(file: File) {
        require(file.isFile && file.length() >= 100L) { "SQLite 备份数据库损坏" }
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("PRAGMA quick_check", null).use { result ->
                check(result.moveToFirst() && result.getString(0) == "ok") {
                    "SQLite 备份完整性校验失败"
                }
            }
        }
    }

    private fun validateSessionPair(root: File, names: Set<String>) {
        val snapshot = File(root, SNAPSHOT_ENTRY)
        val log = File(root, EVENT_ENTRY)
        mediaBackup.validateStaged(root, names)
        mediaBackup.validateDestination(root)
        SqliteRestorePreflight.validate(snapshot, snapshotFile, SqliteRestorePreflight.snapshots)
        SqliteRestorePreflight.validate(log, eventFile, SqliteRestorePreflight.events)
        validateSnapshotEventCursors(snapshot, log)
    }

    private fun validateStudioTables(root: File) {
        SqliteRestorePreflight.validate(
            File(root, "$STUDIO_STAGE_DIR/media-studio.sqlite"),
            context.getDatabasePath("local_media_v1.db"),
            SqliteRestorePreflight.studio,
        )
    }

    private fun countRows(file: File, table: String): Int =
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT COUNT(*) FROM $table", null).use { rows ->
                if (rows.moveToFirst()) rows.getInt(0) else 0
            }
        }

    private fun hasRegisteredAssets(db: SQLiteDatabase): Boolean {
        val exists = db.rawQuery(
            "SELECT 1 FROM sqlite_master WHERE type='table' AND name='local_assets'", null,
        ).use { it.moveToFirst() }
        if (!exists) return false
        return db.rawQuery("SELECT 1 FROM local_assets LIMIT 1", null).use { it.moveToFirst() }
    }

    private fun settleStoppedWal(file: File) {
        if (!File(file.path + "-wal").exists() && !File(file.path + "-shm").exists()) return
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { result ->
                check(result.moveToFirst() && result.getInt(0) == 0) {
                    "恢复前 SQLite 仍被写入者占用"
                }
            }
            db.rawQuery("PRAGMA journal_mode=DELETE", null).use { result ->
                check(result.moveToFirst() && result.getString(0).equals("delete", true)) {
                    "恢复前 SQLite WAL 未完成安全关闭"
                }
            }
        }
        check(!File(file.path + "-wal").exists()) {
            "SQLite WAL 已结算但仍存在，拒绝覆盖数据库"
        }
    }

    /**
     * A deleted final Session can leave an unstarted editor's model-selection
     * event and orphan asset catalog rows. Those are not conversation facts.
     * Keep every original media file: physical GC remains disabled.
     */
    private fun restorableEmptyEditor(db: SQLiteDatabase): Boolean {
        val onlySelection = db.rawQuery(
            "SELECT 1 FROM session_events WHERE event_type != ? LIMIT 1",
            arrayOf(com.labteto.dshmobile.local.model.LOCAL_SESSION_MODEL_SELECTION_EVENT),
        ).use { !it.moveToFirst() }
        if (!onlySelection) return false
        val referencesPresent = db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type='table' AND name='local_asset_references'",
            null,
        ).use { it.moveToFirst() }
        return !referencesPresent || db.rawQuery(
            "SELECT 1 FROM local_asset_references LIMIT 1", null,
        ).use { !it.moveToFirst() }
    }

    private fun isEmptyDatabase(file: File, allowLocalProgress: Boolean = false): Boolean {
        if (!file.exists()) return true
        // Only a recognized, genuinely empty session database may be replaced.
        // An arbitrary SQLite file with other tables must never count as empty.
        val requiredTable = when (file.name) {
            snapshotDatabaseName -> "session_snapshots"
            eventDatabaseName -> "session_events"
            else -> return false
        }
        return runCatching {
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.rawQuery(
                    "SELECT name FROM sqlite_master WHERE type='table' AND name=?",
                    arrayOf(requiredTable),
                ).use { exists ->
                    if (!exists.moveToFirst()) false
                    else if (requiredTable == "session_events") {
                        restorableEmptyEditor(db) && (allowLocalProgress ||
                            (!hasRegisteredAssets(db) && !SqliteRestorePreflight.ownsMigrationState(db)))
                    } else db.rawQuery("SELECT 1 FROM $requiredTable LIMIT 1", null).use { !it.moveToFirst() }
                }
            }
        }.getOrDefault(false)
    }

    private fun sameBytes(a: File, b: File): Boolean {
        if (a.length() != b.length()) return false
        fun digest(f: File): ByteArray {
            val hash = MessageDigest.getInstance("SHA-256")
            f.inputStream().buffered().use { input ->
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    hash.update(buffer, 0, n)
                }
            }
            return hash.digest()
        }
        return digest(a).contentEquals(digest(b))
    }

    private fun validateArchiveScope(staging: File, names: Set<String>): Boolean {
        if (SCOPE_ENTRY !in names) return false // Pre-scope SQLite v2 remains session-only.
        val scope = File(staging, SCOPE_ENTRY)
        require(scope.isFile && scope.length() <= MAX_SCOPE_BYTES) { "会话备份范围声明缺失或超限" }
        val payload = scope.readText(Charsets.UTF_8)
        require(payload == SCOPE_PAYLOAD || payload == FULL_SCOPE_PAYLOAD) {
            "会话备份范围声明不兼容或损坏，拒绝不明确的数据恢复"
        }
        return payload == FULL_SCOPE_PAYLOAD
    }

    private companion object {
        const val ADMISSION = "DESTINATION"
        const val PAUSED = "PAUSED"
        const val PAUSE_MARKER = "destination-changed-v1"
        const val LOCAL_CONFLICT = "本机记录已变化或与备份的编号冲突，恢复已暂停。请取消本次恢复并核对已有记录。"
        const val SCOPE_ENTRY = "backup.scope.json"
        const val MAX_SCOPE_BYTES = 1024L
        const val STUDIO_STAGE_DIR = "media-studio-stage"
        const val FULL_SCOPE_PAYLOAD = """{"version":2,"scope":"sessions-attachments-and-media-studio","mediaStudio":true}"""
        const val SCOPE_PAYLOAD = """{"version":1,"scope":"sessions-and-attachments","mediaStudio":false}"""
        const val SNAPSHOT_ENTRY = "snapshot.sqlite"
        const val EVENT_ENTRY = "events.sqlite"
        const val MAX_ZIP_BYTES = 128 * 1024 * 1024
        // Bounded for malformed ZIP protection; streaming avoids RAM proportional to archive size.
        const val MAX_UNPACKED_BYTES = 64L * 1024L * 1024L * 1024L
    }
}
