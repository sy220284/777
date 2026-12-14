package com.labteto.dshmobile.local.memory

import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MemoryConflictResolver @Inject constructor() {
    /** A resemblance is not edit authority. Only an unambiguous, typed slot has replacement semantics. */
    fun findReplacement(
        candidate: MemoryCandidate,
        existing: List<MemoryRecord>,
    ): MemoryRecord? {
        val slot = relationshipSlot(candidate.kind, candidate.content) ?: return null
        return existing.singleOrNull {
            it.active &&
                it.scope == candidate.scope &&
                it.kind == candidate.kind &&
                it.subjectKey == candidate.subjectKey &&
                relationshipSlot(it.kind, it.content) == slot
        }
    }

    private fun relationshipSlot(kind: MemoryKind, content: String): String? {
        val slot = content.substringBefore("｜")
        val value = content.substringAfter("｜", "")
        if (value.isBlank() || "｜" in value) return null
        val prefix = when (kind) {
            MemoryKind.RELATIONSHIP_STATE -> {
                if (slot == "当前对话关系状态：我们") return slot
                "关系状态：我和"
            }
            MemoryKind.RELATIONSHIP_FACT -> "关系对象："
            else -> return null
        }
        return slot.takeIf { it.startsWith(prefix) && it.removePrefix(prefix).isNotBlank() }
    }
}
