package com.labteto.dshmobile.local.memory

// FEATURE_TREE: {"id":"settings.memory.management-query","path":"第一层｜产品功能与界面 / 设置与个人配置 / 记忆管理 / 记忆记录查看和维护","owner":"SETTINGS","entry":"managementPage","test":"app/src/test/java/com/labteto/dshmobile/local/memory/MemoryManagementQueryTest.kt#searchFindsOldestBeyond100AndStoreCanCorrectItAfterRestart"}
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.Json

@Singleton
class MemoryStore internal constructor(
    root: File,
    json: Json,
) {
    @Inject constructor(@ApplicationContext context: Context, json: Json) :
        this(File(context.filesDir, "local-harness/memory"), json)

    private val documents = MemoryDocumentStore(root, json)
    private var lastConsolidatedAt: Long = 0L

    /** Monotonic memory revision, independent of wall-clock corrections. */
    private fun nextUpdatedAt(records: List<MemoryRecord>): Long =
        nextUpdatedAt(records.maxOfOrNull(MemoryRecord::updatedAt) ?: 0L)

    private fun nextUpdatedAt(latest: Long): Long = maxOf(System.currentTimeMillis(), latest + 1L)

    @Synchronized
    fun remember(
        content: String,
        scope: MemoryScope,
        kind: MemoryKind = MemoryKind.FACT,
        projectId: String? = null,
        lineageId: String? = null,
        sourceSessionId: String? = null,
        sourceMessageId: String? = null,
        subjectKey: String? = null,
        disclosure: MemoryDisclosure = MemoryDisclosure.SHAREABLE,
        disclosureExplicit: Boolean = false,
        importance: Int = 50,
        pinned: Boolean = false,
        replaceIds: Set<String> = emptySet(),
    ): MemoryRecord {
        val clean = content.trim()
        require(clean.length <= MAX_MEMORY_CONTENT_CHARS) { "记忆正文超过单条存储安全上限，请拆分保存；原始内容未被截断" }
        require(clean.isNotEmpty()) { "记忆内容不能为空" }
        require(scope != MemoryScope.PROJECT || !projectId.isNullOrBlank()) { "项目记忆缺少项目编号" }
        require(scope != MemoryScope.LINEAGE || !lineageId.isNullOrBlank()) { "对话链记忆缺少对话链编号" }

        val records = documents.read().records.toMutableList()
        val now = nextUpdatedAt(records)
        val duplicateIndex = records.indexOfFirst {
            it.active &&
                it.scope == scope &&
                it.kind == kind &&
                it.projectId == projectId &&
                it.lineageId == lineageId &&
                it.subjectKey == subjectKey &&
                it.content == clean
        }
        if (duplicateIndex >= 0) {
            val incomingSource = memorySourceRef(sourceSessionId, sourceMessageId)
            val mergedSources = mergeMemorySourceMessages(
                records[duplicateIndex].sourceMessages,
                incomingSource,
            )
            val existing = records[duplicateIndex]
            val refreshed = existing.copy(
                kind = kind,
                importance = importance.coerceIn(0, 100),
                pinned = pinned || records[duplicateIndex].pinned,
                sourceSessionId = sourceSessionId ?: records[duplicateIndex].sourceSessionId,
                sourceMessages = mergedSources.sources,
                hasUnboundSource = records[duplicateIndex].hasUnboundSource ||
                    incomingSource == null ||
                    mergedSources.truncated,
                subjectKey = subjectKey ?: existing.subjectKey,
                disclosure = if (disclosureExplicit) disclosure else existing.disclosure,
                disclosureExplicit = if (disclosureExplicit) true else existing.disclosureExplicit,
                updatedAt = now,
            )
            records[duplicateIndex] = refreshed
            replaceIds.asSequence()
                .filter { it != refreshed.id }
                .forEach { replacedId ->
                    val index = records.indexOfFirst { it.id == replacedId && it.active }
                    if (index >= 0) {
                        records[index] = records[index].copy(
                            active = false,
                            supersededBy = refreshed.id,
                            updatedAt = now,
                        )
                    }
                }
            documents.write(MemoryDocument(records = records))
            return refreshed
        }

        val record = MemoryRecord(
            id = UUID.randomUUID().toString(),
            scope = scope,
            kind = kind,
            content = clean,
            projectId = projectId,
            lineageId = lineageId,
            sourceSessionId = sourceSessionId,
            sourceMessages = memorySourceRef(sourceSessionId, sourceMessageId)?.let(::listOf).orEmpty(),
            hasUnboundSource = sourceMessageId.isNullOrBlank(),
            subjectKey = subjectKey,
            disclosure = disclosure,
            disclosureExplicit = disclosureExplicit,
            importance = importance.coerceIn(0, 100),
            pinned = pinned,
            createdAt = now,
            updatedAt = now,
        )
        replaceIds.forEach { replacedId ->
            val index = records.indexOfFirst { it.id == replacedId && it.active }
            if (index >= 0) {
                records[index] = records[index].copy(
                    active = false,
                    supersededBy = record.id,
                    updatedAt = now,
                )
            }
        }
        records += record
        documents.write(
            MemoryDocument(
                records = compactMemoryRecords(
                    records = records,
                    maxRecords = MAX_RECORDS,
                    protectedIds = setOf(record.id),
                ),
            ),
        )
        return record
    }

    @Synchronized
    fun update(
        id: String,
        content: String? = null,
        kind: MemoryKind? = null,
        importance: Int? = null,
        pinned: Boolean? = null,
        expectedUpdatedAt: Long? = null,
    ): MemoryRecord {
        val records = documents.read().records.toMutableList()
        val index = records.indexOfFirst { it.id == id && it.active }
        require(index >= 0) { "长期记忆不存在或已停用：$id" }
        val current = records[index]
        require(expectedUpdatedAt == null || current.updatedAt == expectedUpdatedAt) {
            "记忆已被其他操作更新，请刷新后重试"
        }
        val clean = content?.trim() ?: current.content
        require(clean.length <= MAX_MEMORY_CONTENT_CHARS) { "记忆正文超过单条存储安全上限，原记录已保留；请拆分保存" }
        require(clean.isNotEmpty()) { "记忆内容不能为空" }
        val nextKind = kind ?: current.kind
        val nextImportance = (importance ?: current.importance).coerceIn(0, 100)
        val nextPinned = pinned ?: current.pinned
        val changed = clean != current.content || nextKind != current.kind ||
            nextImportance != current.importance || nextPinned != current.pinned
        val updated = current.copy(
            content = clean,
            pendingSourceInvalidations = if (clean != current.content) {
                (current.pendingSourceInvalidations + current.sourceMessages).distinct()
            } else current.pendingSourceInvalidations,
            kind = nextKind,
            importance = nextImportance,
            pinned = nextPinned,
            previousManualRevision = if (changed) current.manualSnapshot() else current.previousManualRevision,
            updatedAt = nextUpdatedAt(records),
        )
        records[index] = updated
        documents.write(MemoryDocument(records = records))
        return updated
    }

    private fun MemoryRecord.manualSnapshot() = MemoryManualRevision(
        content = content, kind = kind, importance = importance, pinned = pinned,
    )

    /**
     * Explicit one-step user rollback. The expected revision rejects stale UI state.
     * Source refs remain attached; restoring content queues the same derived-source
     * invalidation obligation as an ordinary manual edit.
     */
    @Synchronized
    fun restoreManualEdit(id: String, expectedUpdatedAt: Long): MemoryRecord {
        val records = documents.read().records.toMutableList()
        val index = records.indexOfFirst { it.id == id && it.active }
        require(index >= 0) { "长期记忆不存在或已停用" }
        val current = records[index]
        require(current.updatedAt == expectedUpdatedAt) { "记忆已被其他操作更新，请刷新后重试" }
        val previous = requireNotNull(current.previousManualRevision) { "没有可恢复的手动修改版本" }
        require(previous.content.isNotBlank() && previous.content.length <= MAX_MEMORY_CONTENT_CHARS) {
            "上一版本内容无效"
        }
        val restored = current.copy(
            content = previous.content,
            kind = previous.kind,
            importance = previous.importance,
            pinned = previous.pinned,
            previousManualRevision = current.manualSnapshot(),
            pendingSourceInvalidations = if (previous.content != current.content) {
                (current.pendingSourceInvalidations + current.sourceMessages).distinct()
            } else current.pendingSourceInvalidations,
            updatedAt = nextUpdatedAt(records),
        )
        records[index] = restored
        documents.write(MemoryDocument(records = records))
        return restored
    }

    @Synchronized
    fun forget(id: String, expectedUpdatedAt: Long? = null): Boolean {
        val records = documents.read().records.toMutableList()
        val index = records.indexOfFirst { it.id == id && it.active }
        if (index < 0) return false
        val current = records[index]
        require(expectedUpdatedAt == null || current.updatedAt == expectedUpdatedAt) {
            "记忆已被其他操作更新，请刷新后重试"
        }
        records[index] = current.copy(
            active = false,
            pendingSourceInvalidations =
                (current.pendingSourceInvalidations + current.sourceMessages).distinct(),
            supersededBy = null,
            updatedAt = nextUpdatedAt(records),
        )
        documents.write(MemoryDocument(records = records))
        return true
    }

    @Synchronized
    internal fun pendingSourceInvalidations(): List<MemoryRecord> =
        documents.read().records.filter { it.pendingSourceInvalidations.isNotEmpty() }

    /** A concurrent correction must keep its newer cleanup obligation. */
    @Synchronized
    internal fun acknowledgeSourceInvalidation(expected: MemoryRecord): Boolean {
        val document = documents.read()
        val index = document.records.indexOfFirst { it.id == expected.id }
        if (index < 0) return false
        val current = document.records[index]
        if (current.updatedAt != expected.updatedAt ||
            current.pendingSourceInvalidations != expected.pendingSourceInvalidations
        ) return false
        val records = document.records.toMutableList()
        records[index] = current.copy(pendingSourceInvalidations = emptyList())
        documents.write(document.copy(records = records))
        return true
    }

    /**
     * Roll back memories created by the discarded suffix of one chat timeline.
     *
     * A replacement memory may have superseded an older valid record. When the replacement belongs
     * to the discarded suffix, reactivate the predecessor instead of leaving a ghost tombstone.
     */
    @Synchronized
    fun rollbackSourceSessionFrom(
        sourceSessionId: String,
        createdAtInclusive: Long,
        discardedMessageIds: Set<String> = emptySet(),
    ): Int {
        if (sourceSessionId.isBlank()) return 0
        val records = documents.read().records.toMutableList()
        val invalidIds = linkedSetOf<String>()
        val now = nextUpdatedAt(records)
        var changed = false

        records.indices.forEach { index ->
            val current = records[index]
            if (current.sourceMessages.isNotEmpty() && discardedMessageIds.isNotEmpty()) {
                val remaining = current.sourceMessages.filterNot { source ->
                    source.sessionId == sourceSessionId && source.messageId in discardedMessageIds
                }
                if (remaining.size != current.sourceMessages.size) {
                    if (remaining.isEmpty() && !current.hasUnboundSource) {
                        invalidIds += current.id
                    } else {
                        records[index] = current.copy(
                            sourceMessages = remaining,
                            sourceSessionId = if (
                                current.sourceSessionId == sourceSessionId &&
                                remaining.isNotEmpty()
                            ) {
                                remaining.last().sessionId
                            } else {
                                current.sourceSessionId
                            },
                            updatedAt = now,
                        )
                        changed = true
                    }
                }
            } else if (
                current.sourceSessionId == sourceSessionId &&
                current.createdAt >= createdAtInclusive
            ) {
                // Backward compatibility for memories written before message-level provenance.
                invalidIds += current.id
            }
        }
        if (invalidIds.isEmpty()) {
            if (changed) documents.write(MemoryDocument(records = records))
            return 0
        }

        records.indices.forEach { index ->
            val current = records[index]
            when {
                current.id in invalidIds -> {
                    if (current.active || current.supersededBy != null) {
                        records[index] = current.copy(
                            active = false,
                            supersededBy = null,
                            sourceMessages = emptyList(),
                            updatedAt = now,
                        )
                        changed = true
                    }
                }
                current.supersededBy in invalidIds -> {
                    records[index] = current.copy(
                        active = true,
                        supersededBy = null,
                        updatedAt = now,
                    )
                    changed = true
                }
            }
        }
        if (changed) documents.write(MemoryDocument(records = records))
        return invalidIds.size
    }

    /**
     * A deleted conversation must not remain as a dangling provenance pointer. The memory itself
     * is intentionally preserved because global/project/lineage memories are designed to outlive
     * one transcript; only the deleted source reference is detached.
     */
    @Synchronized
    fun detachSourceSessions(sessionIds: Set<String>): Int {
        if (sessionIds.isEmpty()) return 0
        val document = documents.read()
        val changed = mutableListOf<Int>()
        var latest = 0L
        // One source-index pass per batch; derive the monotonic revision in the same pass.
        val records = document.records.mapIndexedTo(ArrayList(document.records.size)) { index, record ->
            latest = maxOf(latest, record.updatedAt)
            if (record.sourceSessionId in sessionIds ||
                record.sourceMessages.any { it.sessionId in sessionIds } ||
                record.pendingSourceInvalidations.any { it.sessionId in sessionIds }
            ) changed += index
            record
        }
        if (changed.isEmpty()) return 0
        val now = nextUpdatedAt(latest)
        changed.forEach { index ->
            val current = records[index]
            records[index] = current.copy(
                sourceSessionId = current.sourceSessionId.takeUnless { it in sessionIds },
                sourceMessages = current.sourceMessages.filterNot { it.sessionId in sessionIds },
                // The caller commits diary detachment first. Keep every other pending correction.
                pendingSourceInvalidations = current.pendingSourceInvalidations.filterNot { it.sessionId in sessionIds },
                updatedAt = now,
            )
        }
        documents.write(document.copy(records = records))
        return changed.size
    }

    @Synchronized
    fun search(
        query: String,
        allowedScopes: Set<MemoryScope>,
        projectId: String?,
        lineageId: String?,
        allowedKinds: Set<MemoryKind> = MemoryKind.values().toSet(),
        maxItems: Int = DEFAULT_MAX_ITEMS,
        maxChars: Int = DEFAULT_MAX_CHARS,
        additionalLineageIds: Set<String> = emptySet(),
        recordFilter: (MemoryRecord) -> Boolean = { true },
    ): List<MemoryRecord> {
        val boundedItems = maxItems.coerceIn(1, 20)
        val boundedChars = maxChars.coerceIn(256, 12_000)
        val queryTerms = terms(query)
        val broadRecall = BROAD_RECALL_HINT.containsMatchIn(query)
        val candidateLimit = if (broadRecall) {
            MAX_RECALL_CANDIDATES
        } else {
            maxOf(MIN_RECALL_CANDIDATES, boundedItems * 4).coerceAtMost(MAX_RECALL_CANDIDATES)
        }

        // Stage 1: cheap lexical/scope filtering. Explicit recall questions keep a bounded fallback
        // set so "第一次/上次那件事" can still reach a memory whose wording is very different.
        val coarse = visibleRecords(allowedScopes, projectId, lineageId, allowedKinds, additionalLineageIds)
            .filter(recordFilter)
            .map { record ->
                val lexical = lexicalScore(record, queryTerms)
                Triple(record, lexical, coarseScore(record, lexical))
            }
            .filter { (record, lexical, _) -> lexical > 0 || record.pinned || broadRecall }
            .sortedWith(
                compareByDescending<Triple<MemoryRecord, Int, Int>> { it.third }
                    .thenByDescending { it.first.updatedAt },
            )
            .take(candidateLimit)
            .toList()

        // Stage 2: rerank only the small candidate set using phrase overlap and query intent.
        val reranked = coarse.asSequence()
            .map { (record, lexical, coarseValue) ->
                record to fineRecallScore(
                    record = record,
                    query = query,
                    lexical = lexical,
                    coarse = coarseValue,
                )
            }
            .sortedWith(
                compareByDescending<Pair<MemoryRecord, Int>> { it.second }
                    .thenByDescending { it.first.updatedAt },
            )
            .map(Pair<MemoryRecord, Int>::first)
            .toList()

        var used = 0
        val selected = mutableListOf<MemoryRecord>()
        for (record in reranked) {
            if (selected.size >= boundedItems) break
            val remaining = boundedChars - used - 32
            if (remaining <= 0) break
            // A long memory must not crowd out later relevant facts. The original record stays
            // durable and unchanged; only this search result's prompt-facing copy is excerpted.
            val projected = if (record.content.length <= remaining) record else {
                val excerptLimit = minOf(remaining, maxOf(96, boundedChars / minOf(boundedItems, 3)))
                if (excerptLimit < 48) continue
                val phrase = queryTerms.asSequence().map { record.content.indexOf(it, ignoreCase = true) }
                    .firstOrNull { it >= 0 } ?: 0
                val length = excerptLimit - 2
                val start = (phrase - length / 3).coerceIn(0, record.content.length - length)
                val end = start + length
                record.copy(content = (if (start > 0) "…" else "") +
                    record.content.substring(start, end) +
                    (if (end < record.content.length) "…" else ""))
            }
            selected += projected
            used += projected.content.length + 32
        }
        return selected
    }

    /**
     * Low-frequency maintenance for long-lived memory stores.
     * Called after durable writes; the in-process interval avoids turning every memory capture into
     * another full scan.
     */
    @Synchronized
    fun consolidateIfDue(
        now: Long = System.currentTimeMillis(),
        force: Boolean = false,
    ): Int {
        if (!force && lastConsolidatedAt > 0L && now - lastConsolidatedAt < CONSOLIDATION_INTERVAL_MILLIS) {
            return 0
        }
        val current = documents.read().records
        val consolidated = consolidateMemoryRecords(current, MAX_SOURCE_MESSAGES)
        val compacted = compactMemoryRecords(consolidated.records, MAX_RECORDS)
        if (consolidated.mergedCount > 0 || compacted.size != current.size) {
            documents.write(MemoryDocument(records = compacted))
        }
        lastConsolidatedAt = now
        return consolidated.mergedCount
    }

    @Synchronized
    fun managementPage(query: MemoryManagementQuery): MemoryManagementPage =
        queryManagedMemories(documents.read().records, query)

    /** Common visibility boundary. No presentation limit is applied to identity resolution. */
    private fun visibleRecords(
        allowedScopes: Set<MemoryScope>,
        projectId: String?,
        lineageId: String?,
        allowedKinds: Set<MemoryKind>,
        additionalLineageIds: Set<String> = emptySet(),
    ): Sequence<MemoryRecord> = documents.read().records.asSequence()
        .filter { it.active && it.scope in allowedScopes && it.kind in allowedKinds }
        .filter {
            when (it.scope) {
                MemoryScope.GLOBAL -> true
                MemoryScope.PROJECT -> projectId != null && it.projectId == projectId
                MemoryScope.LINEAGE -> (lineageId != null && it.lineageId == lineageId) ||
                    (it.lineageId != null && it.lineageId in additionalLineageIds)
            }
        }

    @Synchronized
    internal fun resolveActiveId(
        rawId: String,
        allowedScopes: Set<MemoryScope>,
        projectId: String?,
        lineageId: String?,
        allowedKinds: Set<MemoryKind>,
    ): MemoryRecord? {
        require(rawId.isNotBlank()) { "记忆编号不能为空" }
        val matches = visibleRecords(allowedScopes, projectId, lineageId, allowedKinds)
            .filter { it.id.startsWith(rawId) }
            .toList()
        val exact = matches.filter { it.id == rawId }
        val candidates = exact.ifEmpty { matches }
        require(candidates.size <= 1) { "记忆编号前缀不唯一，请提供更完整的 id" }
        return candidates.singleOrNull()
    }

    @Synchronized
    fun listActive(
        allowedScopes: Set<MemoryScope>,
        projectId: String?,
        lineageId: String?,
        limit: Int = 50,
        allowedKinds: Set<MemoryKind> = MemoryKind.entries.toSet(),
    ): List<MemoryRecord> = visibleRecords(allowedScopes, projectId, lineageId, allowedKinds)
        .sortedByDescending(MemoryRecord::updatedAt)
        .take(limit.coerceIn(1, MAX_RECORDS))
        .toList()

    /**
     * Source lookup for an explicitly selected user message. This exact identity can cross
     * scopes without exposing another session's or character's unrelated memories.
     * Older unbound records must not be guessed as originating from this message.
     */
    @Synchronized
    fun listActiveFromMessage(
        sourceSessionId: String,
        sourceMessageId: String,
        limit: Int = 100,
    ): List<MemoryRecord> {
        if (sourceSessionId.isBlank() || sourceMessageId.isBlank()) return emptyList()
        return documents.read().records.asSequence()
            .filter { it.active && it.sourceMessages.any { source ->
                source.sessionId == sourceSessionId && source.messageId == sourceMessageId
            } }
            .sortedByDescending(MemoryRecord::updatedAt)
            .take(limit.coerceIn(1, MAX_RECORDS))
            .toList()
    }

    private fun lexicalScore(record: MemoryRecord, queryTerms: Set<String>): Int {
        if (queryTerms.isEmpty()) return 0
        val contentTerms = terms(record.content)
        val overlap = queryTerms.count(contentTerms::contains)
        val direct = if (queryTerms.any { record.content.contains(it, ignoreCase = true) }) 8 else 0
        return overlap * 12 + direct
    }

    private fun coarseScore(record: MemoryRecord, lexical: Int): Int =
        lexical + (if (record.pinned) 12 else 0) + record.importance / 10

    private fun fineRecallScore(
        record: MemoryRecord,
        query: String,
        lexical: Int,
        coarse: Int,
    ): Int {
        val queryCore = looseSearchText(query)
        val contentCore = looseSearchText(record.content)
        val phrase = phraseOverlapScore(queryCore, contentCore)
        val kindBoost = when {
            RELATIONSHIP_STATUS_QUERY.containsMatchIn(query) &&
                record.kind == MemoryKind.RELATIONSHIP_STATE -> 50
            EPISODIC_RECALL_QUERY.containsMatchIn(query) &&
                record.kind == MemoryKind.RELATIONSHIP_FACT -> 35
            PREFERENCE_RECALL_QUERY.containsMatchIn(query) &&
                record.kind == MemoryKind.RELATIONSHIP_PREFERENCE -> 30
            else -> 0
        }
        return coarse * 10 + lexical * 8 + phrase + kindBoost
    }

    /** Search hints only. Never use this punctuation-insensitive form to choose a write target. */
    private fun looseSearchText(text: String): String = text.lowercase().replace(SEARCH_SEPARATORS, "")

    private fun phraseOverlapScore(left: String, right: String): Int {
        if (left.length < 2 || right.length < 2) return 0
        if (left.contains(right) || right.contains(left)) return 80
        val a = (0 until left.length - 1).mapTo(linkedSetOf()) { left.substring(it, it + 2) }
        val b = (0 until right.length - 1).mapTo(linkedSetOf()) { right.substring(it, it + 2) }
        if (a.isEmpty() || b.isEmpty()) return 0
        val shared = a.count(b::contains)
        return (shared * 60) / minOf(a.size, b.size)
    }

    private fun terms(text: String): Set<String> {
        val normalized = text.lowercase().take(4_000)
        val words = Regex("[\\p{L}\\p{N}_-]{2,}")
            .findAll(normalized)
            .map { it.value }
            .take(64)
            .toMutableSet()
        Regex("[\\u4e00-\\u9fff]{2,}").findAll(normalized).forEach { match ->
            match.value.windowed(2).take(32).forEach(words::add)
        }
        return words
    }


    private companion object {
        val SEARCH_SEPARATORS = Regex("""[\s，。！？；：、,.!?;:'"“”‘’()（）\[\]【】|｜=_-]+""")
        const val MAX_MEMORY_CONTENT_CHARS = 32_000
        const val MAX_RECORDS = 2_000
        const val DEFAULT_MAX_ITEMS = 6
        const val DEFAULT_MAX_CHARS = 3_500
        const val MAX_SOURCE_MESSAGES = 16
        const val MIN_RECALL_CANDIDATES = 12
        const val MAX_RECALL_CANDIDATES = 48
        const val CONSOLIDATION_INTERVAL_MILLIS = 6L * 60L * 60L * 1_000L

        val BROAD_RECALL_HINT = Regex(
            """(?i)(?:还记得|你记得|记不记得|第一次|上次|以前|之前|当时|remember|last\s+time|before)""",
        )
        val EPISODIC_RECALL_QUERY = Regex(
            """(?:还记得|你记得|记不记得|第一次|上次|以前|之前|当时|那天|那次)""",
        )
        val RELATIONSHIP_STATUS_QUERY = Regex(
            """(?:什么关系|算什么关系|喜欢我|爱我|讨厌我|在一起|分手|复合|对象|女朋友|男朋友|老婆|老公)""",
        )
        val PREFERENCE_RECALL_QUERY = Regex(
            """(?:喜欢|不喜欢|讨厌|介意|希望|习惯|偏好)""",
        )
    }
}
