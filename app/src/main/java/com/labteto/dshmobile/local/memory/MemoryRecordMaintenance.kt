package com.labteto.dshmobile.local.memory

internal fun compactMemoryRecords(
    records: List<MemoryRecord>,
    maxRecords: Int,
    protectedIds: Set<String> = emptySet(),
): List<MemoryRecord> {
    if (maxRecords <= 0 || records.isEmpty()) return emptyList()
    if (records.size <= maxRecords) return records

    val predecessors = records
        .asSequence()
        .filter { !it.supersededBy.isNullOrBlank() }
        .groupBy { it.supersededBy!! }
        .mapValues { (_, values) -> values.sortedByDescending(MemoryRecord::updatedAt) }
    val activeRoots = records
        .filter(MemoryRecord::active)
        .sortedWith(
            compareByDescending<MemoryRecord> { if (it.id in protectedIds) 1 else 0 }
                .thenByDescending { if (it.pinned) 1 else 0 }
                .thenByDescending(MemoryRecord::importance)
                .thenByDescending(MemoryRecord::updatedAt),
        )

    // Pending cleanup survives pruning even when the fact itself has been disabled.
    val selected = records.filter { it.pendingSourceInvalidations.isNotEmpty() || it.id in protectedIds }
        .mapTo(linkedSetOf(), MemoryRecord::id)
    val selectedRoots = mutableListOf<String>()
    activeRoots.forEach { root ->
        val nearestPredecessor = predecessors[root.id].orEmpty().firstOrNull()
        val required = (if (root.id in selected) 0 else 1) + if (nearestPredecessor != null && nearestPredecessor.id !in selected) 1 else 0
        if (selected.size + required > maxRecords) return@forEach
        selected += root.id
        selectedRoots += root.id
        nearestPredecessor?.let { selected += it.id }
    }
    if (selected.isEmpty()) {
        activeRoots.firstOrNull()?.let { selected += it.id }
    }

    var frontier = (selectedRoots + selected).distinct()
    val traversed = mutableSetOf<String>()
    while (frontier.isNotEmpty() && selected.size < maxRecords) {
        val nextFrontier = mutableListOf<String>()
        frontier.forEach { successorId ->
            if (!traversed.add(successorId)) return@forEach
            predecessors[successorId].orEmpty().forEach { predecessor ->
                if (selected.size >= maxRecords) return@forEach
                if (selected.add(predecessor.id)) {
                    nextFrontier += predecessor.id
                } else if (predecessor.id !in traversed) {
                    nextFrontier += predecessor.id
                }
            }
        }
        frontier = nextFrontier
    }
    return records.filter { it.id in selected }
}

internal data class MemoryConsolidationResult(
    val records: List<MemoryRecord>,
    val mergedCount: Int,
)

internal fun consolidateMemoryRecords(
    records: List<MemoryRecord>,
    maxSourceMessages: Int = 16,
): MemoryConsolidationResult {
    if (records.size < 2) return MemoryConsolidationResult(records, 0)

    data class Key(
        val scope: MemoryScope,
        val projectId: String?,
        val lineageId: String?,
        val subjectKey: String?,
        val kind: MemoryKind,
        val disclosure: MemoryDisclosure,
        val disclosureExplicit: Boolean,
        val content: String,
    )

    // Never transfer a rollback edge or erase an outstanding edit. Without complete
    // provenance we cannot undo just one source, so leave those records independent.
    val linked = records.mapNotNullTo(hashSetOf(), MemoryRecord::supersededBy)
    val duplicateGroups = records.asSequence()
        .filter {
            it.active && it.supersededBy == null && it.id !in linked &&
                it.previousManualRevision == null && it.pendingSourceInvalidations.isEmpty() &&
                !it.hasUnboundSource && it.sourceMessages.isNotEmpty() &&
                it.sourceMessages.all { ref -> ref.sessionId.isNotBlank() && ref.messageId.isNotBlank() } &&
                it.content.isNotBlank()
        }
        .groupBy { record ->
            Key(
                scope = record.scope,
                projectId = record.projectId,
                lineageId = record.lineageId,
                subjectKey = record.subjectKey,
                kind = record.kind,
                disclosure = record.disclosure,
                disclosureExplicit = record.disclosureExplicit,
                content = equivalentProse(record.content),
            )
        }
        .values
        .filter { it.size > 1 }
    val latest = records.maxOf(MemoryRecord::updatedAt)
    if (duplicateGroups.isEmpty() || latest == Long.MAX_VALUE) return MemoryConsolidationResult(records, 0)

    val removed = hashSetOf<String>()
    val mergedWinners = mutableMapOf<String, MemoryRecord>()
    duplicateGroups.forEach { group ->
        val mergedSources = group.flatMap { it.sourceMessages }.distinct()
        if (mergedSources.size > maxSourceMessages) return@forEach
        val winner = group.maxWith(
            compareBy<MemoryRecord> { it.updatedAt }
                .thenBy { it.createdAt }
                .thenBy { it.id },
        )
        group.filter { it.id != winner.id }.mapTo(removed, MemoryRecord::id)
        mergedWinners[winner.id] = winner.copy(
            sourceMessages = mergedSources,
            importance = group.maxOf(MemoryRecord::importance),
            pinned = group.any(MemoryRecord::pinned),
            createdAt = group.minOf(MemoryRecord::createdAt),
            updatedAt = latest + 1L,
        )
    }
    if (removed.isEmpty()) return MemoryConsolidationResult(records, 0)
    val merged = records.mapNotNull { record ->
        if (record.id in removed) null else mergedWinners[record.id] ?: record
    }
    return MemoryConsolidationResult(merged, removed.size)
}

// Only a terminal Chinese full stop on plain Chinese prose is optional. Identifiers,
// number signs, decimals, whitespace, casing and all internal punctuation are literal.
private val terminatedProse = Regex("""[\u4e00-\u9fff]+。""")
private fun equivalentProse(content: String): String =
    if (terminatedProse.matches(content)) content.dropLast(1) else content
