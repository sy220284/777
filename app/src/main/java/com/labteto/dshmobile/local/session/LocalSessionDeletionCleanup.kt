package com.labteto.dshmobile.local.session

import com.labteto.dshmobile.local.persistence.DurableFileCommit
import java.io.File
import java.nio.file.Files

/**
 * Keep the original one-marker-per-session journal. The marker proves intent, not deletion;
 * only the durable snapshot owner can confirm deletion. Acknowledgement comes last.
 */
internal class LocalSessionDeletionCleanup(
    private val sessionsRoot: File,
    private val clearEvents: (Set<String>) -> Unit,
    private val clearToolOutputs: (String) -> Unit,
    // Production MUST supply SQLite authority; old JSON files are only a JVM test adapter.
    private val persistedSnapshotExists: (String) -> Boolean = { id ->
        File(sessionsRoot, "$id.json").exists() ||
            File(sessionsRoot, "$id.backup.json").exists()
    },
    clearReferences: (String) -> Unit = {},
    private val clearJobs: (Set<String>) -> Unit = {},
    private val clearReferenceBatch: (Set<String>) -> Unit = { ids -> ids.forEach(clearReferences) },
) {
    private val journal = File(sessionsRoot, ".pending-deletions")
    private fun marker(id: String) = File(journal, "$id.pending")

    fun markIntent(id: String) {
        require(VALID_ID.matches(id)) { "非法会话编号：$id" }
        if (!journal.isDirectory) {
            check(journal.mkdirs() || journal.isDirectory) { "无法创建会话删除记录目录" }
            DurableFileCommit.syncDirectory(sessionsRoot)
        }
        DurableFileCommit.replace(marker(id), byteArrayOf())
    }

    fun cleanupCommitted(id: String) = cleanupCommittedBatch(setOf(id))

    fun cleanupCommittedBatch(ids: Set<String>) {
        val failures = finish(ids, replay = false)
        if (failures.isNotEmpty()) {
            val error = IllegalStateException("会话关联数据清理未完成：" + failures.size, failures.first().second)
            failures.map { it.second }.distinct().drop(1).forEach(error::addSuppressed)
            throw error
        }
    }

    fun recoverPending(): List<Pair<String, Throwable>> {
        if (Files.notExists(journal.toPath())) return emptyList()
        val entries = checkNotNull(journal.listFiles()) { "无法读取会话删除记录" }
        val ids = entries.mapNotNull { entry ->
            if (!entry.name.endsWith(".pending")) return@mapNotNull null
            entry.name.removeSuffix(".pending").takeIf(VALID_ID::matches)
        }
        return finish(ids, replay = true)
    }

    private fun finish(ids: Collection<String>, replay: Boolean): List<Pair<String, Throwable>> {
        val failures = mutableListOf<Pair<String, Throwable>>()
        val committed = linkedSetOf<String>()
        for (id in ids) {
            try {
                require(VALID_ID.matches(id)) { "非法会话编号：$id" }
                if (Files.notExists(marker(id).toPath())) continue // already acknowledged
                check(marker(id).isFile) { "无法确认会话删除记录：$id" }
                if (persistedSnapshotExists(id)) {
                    if (replay) continue // an interrupted primary deletion must preserve its owner
                    error("会话快照仍存在，禁止清除关联数据：$id")
                }
                committed += id
            } catch (failure: Exception) {
                failures += id to failure
                continue
            }
            if (committed.size == MAX_BATCH) {
                cleanupBatch(committed.toSet(), failures)
                committed.clear()
            }
        }
        if (committed.isNotEmpty()) cleanupBatch(committed, failures)
        return failures
    }

    private fun cleanupBatch(ids: Set<String>, failures: MutableList<Pair<String, Throwable>>) {
        val sidecars: Map<String, List<File>>
        try {
            // On cold start forget stopped tasks before the resumable-job scheduler can run.
            clearJobs(ids)
            clearEvents(ids)
            // Enumerate the legacy root once per confirmed batch, never twice per session.
            sidecars = checkNotNull(sessionsRoot.listFiles()) { "无法读取会话历史副本目录" }
                .mapNotNull { entry ->
                    val id = sidecarOwner(entry.name) ?: return@mapNotNull null
                    if (id in ids) id to entry else null
                }.groupBy({ it.first }, { it.second })
        } catch (failure: Exception) {
            ids.forEach { failures += it to failure }
            return
        }

        val summaries = File(sessionsRoot, ".summaries")
        val ready = linkedSetOf<String>()
        for (id in ids) {
            try {
                clearToolOutputs(id)
                sidecars[id].orEmpty().forEach { entry -> Files.deleteIfExists(entry.toPath()) }
                Files.deleteIfExists(File(summaries, "$id.summary").toPath())
                Files.deleteIfExists(File(summaries, "$id.summary.tmp").toPath())
                ready += id
            } catch (failure: Exception) {
                failures += id to failure
            }
        }
        if (ready.isEmpty()) return
        try {
            DurableFileCommit.syncDirectory(sessionsRoot)
            if (summaries.isDirectory) DurableFileCommit.syncDirectory(summaries)
            clearReferenceBatch(ready)
        } catch (failure: Exception) {
            ready.forEach { failures += it to failure }
            return
        }
        for (id in ready) {
            try {
                DurableFileCommit.delete(marker(id))
            } catch (failure: Exception) {
                failures += id to failure
            }
        }
    }

    private companion object {
        const val MAX_BATCH = 32
        val VALID_ID = Regex("[A-Za-z0-9._-]{1,128}")
        // Match whole suffixes: 'a.checkpoint-v1.events.jsonl' belongs to the dotted ID,
        // not to session 'a'. Legacy event projections may themselves contain dots.
        val EVENT = Regex("""(.+)\.events\.jsonl(?:\.writer\.lock|\.(?:part|projection)-.+)?""")
        val HISTORY = Regex("""(.+?)\.(?:checkpoint-v[0-9]+\.json(?:\.tmp)?|(?:backup\.)?json\.tmp|(?:(?:backup\.)?json\.)?corrupt-.+)""")
        fun sidecarOwner(name: String): String? =
            (EVENT.matchEntire(name) ?: HISTORY.matchEntire(name))?.groupValues?.get(1)
    }
}
