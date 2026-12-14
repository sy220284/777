package com.labteto.dshmobile.local.memory

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MemoryFactConsolidationTest {
    @get:Rule val temporary = TemporaryFolder()
    private fun open() = MemoryStore(temporary.root, Json)
    private fun active() = open().listActive(setOf(MemoryScope.GLOBAL), null, null)
    private fun manager(store: MemoryStore) = MemoryManager(store, MemoryPolicy(), MemoryConflictResolver())
    private fun MemoryStore.write(text: String, source: String) =
        remember(text, MemoryScope.GLOBAL, sourceSessionId = source, sourceMessageId = "msg")

    @Test fun identifierPunctuationCaseAndNumberBoundariesSurviveRestartAndSingleSourceWithdrawal() {
        val facts = listOf("A-B", "AB", "A_B", "aB", "A B", "1.20", "120", "-120", "12.0", "1=20")
        val store = open()
        val written = facts.mapIndexed { i, token -> store.write("编号是$token", "source-$i") }
        assertEquals(0, store.consolidateIfDue(force = true))
        assertEquals(written.toSet(), active().toSet())
        assertEquals(1, open().rollbackSourceSessionFrom("source-1", Long.MIN_VALUE, setOf("msg")))
        assertEquals(written.filterNot { it.id == written[1].id }.toSet(), active().toSet())
    }

    @Test fun ordinarySimilarStatementsCannotAutomaticallySupersedeANumberOrANegation() {
        val store = open()
        val manager = manager(store)
        val facts = listOf(
            "本项目所有文档的默认保存期限为三十天",
            "本项目所有文档的默认保存期限为九十天",
            "本项目所有文档必须默认启用自动同步",
            "本项目所有文档必须默认不启用自动同步",
            "本项目所有文档必须默认保留版本1.2",
            "本项目所有文档必须默认保留版本12",
        )
        facts.forEachIndexed { i, text ->
            manager.remember(text, MemoryScope.GLOBAL, MemoryKind.RULE, null, null,
                "session-$i", 75, sourceMessageId = "m")
        }
        assertEquals(facts.toSet(), active().map { it.content }.toSet())
        assertEquals(0, store.consolidateIfDue(force = true))
        assertEquals(facts.toSet(), active().map { it.content }.toSet())
    }

    @Test fun equivalentBoundProseAdvancesRevisionAndRetainsBothIndependentSources() {
        val store = open()
        store.write("偏好简洁回复", "a")
        val oldWinner = store.write("偏好简洁回复。", "b")
        assertEquals(1, store.consolidateIfDue(force = true))
        val merged = active().single()
        assertEquals(oldWinner.id, merged.id)
        assertTrue(merged.updatedAt > oldWinner.updatedAt)
        assertThrows(IllegalArgumentException::class.java) { store.forget(oldWinner.id, oldWinner.updatedAt) }
        assertEquals(0, open().rollbackSourceSessionFrom("b", Long.MIN_VALUE, setOf("msg")))
        assertEquals(listOf(MemorySourceRef("a", "msg")), active().single().sourceMessages)
        assertEquals(1, open().rollbackSourceSessionFrom("a", Long.MIN_VALUE, setOf("msg")))
        assertTrue(active().isEmpty())
    }

    @Test fun unboundSourcesManualRollbackAndSourceOverflowAreNotDiscardedToConsolidate() {
        val store = open()
        store.remember("来源未绑定", MemoryScope.GLOBAL, sourceSessionId = "s")
        store.write("来源未绑定。", "other")
        val original = store.write("保留编辑历史", "a")
        val edited = store.update(original.id, pinned = true)
        val duplicate = store.write("保留编辑历史。", "b")
        assertEquals(0, store.consolidateIfDue(force = true))
        assertEquals(4, active().size)
        assertEquals(original.pinned, open().restoreManualEdit(edited.id, edited.updatedAt).pinned)
        val plain = edited.copy(previousManualRevision = null)
        assertEquals(0, consolidateMemoryRecords(listOf(plain, duplicate), maxSourceMessages = 1).mergedCount)
    }

    @Test fun anExactConfirmationKeepsTheManualRevisionAndAllBoundSources() {
        val store = open()
        val first = store.write("保留手动回退", "first")
        store.update(first.id, pinned = true)
        val confirmed = store.write(first.content, "second")
        assertEquals(first.id, confirmed.id)
        assertEquals(setOf("first", "second"), confirmed.sourceMessages.map { it.sessionId }.toSet())
        val restored = open().restoreManualEdit(first.id, confirmed.updatedAt)
        assertFalse(restored.pinned)
        assertEquals(confirmed.sourceMessages, restored.sourceMessages)
    }

    @Test fun replacementChainsAreNeverMovedToAnotherEquivalentFact() {
        val store = open()
        val before = store.write("原始事实", "old")
        store.remember("更新事实", MemoryScope.GLOBAL, sourceSessionId = "new", sourceMessageId = "msg",
            replaceIds = setOf(before.id))
        val independent = store.write("更新事实。", "independent")
        assertEquals(0, store.consolidateIfDue(force = true))
        assertEquals(1, open().rollbackSourceSessionFrom("new", Long.MIN_VALUE, setOf("msg")))
        assertEquals(setOf(before.id, independent.id), active().map { it.id }.toSet())
    }

    @Test fun onlyAnExplicitMatchingRelationshipSlotSupersedesAndRollbackRestoresItsPredecessor() {
        val store = open()
        val manager = manager(store)
        fun save(slot: String, value: String, owner: String, session: String) = manager.remember(
            "关系状态：我和$slot｜$value", MemoryScope.GLOBAL, MemoryKind.RELATIONSHIP_STATE,
            null, null, session, 86, subjectKey = owner, sourceMessageId = "msg",
        )
        val first = save("A", "在一起", "owner", "original")
        val other = save("A", "分手", "other", "different-owner")
        val differentSlot = save("a", "在一起", "owner", "different-slot")
        val changed = save("A", "分手", "owner", "changed")
        assertEquals(setOf(changed.id, other.id, differentSlot.id), active().map { it.id }.toSet())
        assertEquals(1, open().rollbackSourceSessionFrom("changed", Long.MIN_VALUE, setOf("msg")))
        assertEquals(setOf(first.id, other.id, differentSlot.id), active().map { it.id }.toSet())
    }
}
