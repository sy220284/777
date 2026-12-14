package com.labteto.dshmobile.local.session

import android.content.SharedPreferences
import com.labteto.dshmobile.local.LocalUsageMode
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test

class LocalPendingDraftTest {
    private class Store {
        val values = mutableMapOf<String, String>()
        var failCommit = false
        val prefs = Proxy.newProxyInstance(SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java)) { _, method, args ->
            when (method.name) {
                "getString" -> values[args[0]] ?: args[1]
                "contains" -> args[0] in values
                "edit" -> editor()
                else -> error(method.name)
            }
        } as SharedPreferences
        private fun editor(): SharedPreferences.Editor {
            val writes = mutableMapOf<String, String?>()
            return Proxy.newProxyInstance(SharedPreferences.Editor::class.java.classLoader,
                arrayOf(SharedPreferences.Editor::class.java)) { editor, method, args ->
                when (method.name) {
                    "putString" -> { writes[args[0] as String] = args[1] as String; editor }
                    "remove" -> { writes[args[0] as String] = null; editor }
                    "apply", "commit" -> {
                        writes.forEach { (k, v) -> if (v != null) values[k] = v else values.remove(k) }
                        !failCommit
                    }
                    else -> error(method.name)
                }
            } as SharedPreferences.Editor
        }
    }
    private val ids = Store()
    private val drafts = Store()
    private fun reopen() = LocalPendingSessionRegistry(ids.prefs, drafts.prefs)

    @Test fun oldIndexOpensEveryUnsentWorkDraftIncludingFilesWithoutLeakingTheActiveOrArchivedEditor() {
        ids.values["editors"] = """[{"id":"one","mode":"WORK"},{"id":"two","mode":"WORK"},{"id":"old","mode":"CHAT"},{"id":"durable","mode":"WORK"},{"id":"active","mode":"WORK"}]"""
        drafts.values.putAll(mapOf("text:one" to "first\nsecret tail", "files:two" to "[{}]",
            "text:old" to "archived", "text:durable" to "history", "text:active" to "typing"))
        val list = reopen().drafts("active") { it == "durable" }
        assertEquals(listOf("two", "one"), list.map { it.sessionId })
        assertTrue(list.first().hasAttachments)
        assertEquals("first", list.last().preview)
        assertFalse(list.last().toString().contains("secret tail"))
        assertEquals(list, reopen().drafts("active") { it == "durable" })
        assertEquals(LocalUsageMode.CHAT, reopen().modeFor("old"))
    }

    @Test fun retiringOnlyVerifiedEmptyEditorsBoundsTheIndexAndSeesAnotherOwnersChanges() {
        val root = reopen()
        root.remember("current", LocalUsageMode.WORK)
        repeat(100) { index ->
            val id = "empty-$index"
            root.remember(id, LocalUsageMode.WORK)
            root.releaseEmpty(id, "current") { true }
        }
        assertEquals(setOf("current"), root.entries().keys)
        val other = reopen()
        listOf("text", "file", "unknown", "work").forEach { other.remember(it, LocalUsageMode.WORK) }
        other.remember("old", LocalUsageMode.CHAT)
        drafts.values["text:text"] = "new"
        drafts.values["files:file"] = "[{}]"
        drafts.values["files:unknown"] = "{not yet understood}"
        for (id in root.entries().keys) root.releaseEmpty(id, "current") { it != "work" }
        assertEquals(setOf("current", "old", "text", "file", "unknown", "work"), reopen().entries().keys)
    }

    @Test fun confirmedDiscardCannotClearAnEditedOrNowActiveOrDurableDraft() {
        val id = "revised"
        val owner = reopen()
        owner.remember(id, LocalUsageMode.WORK)
        drafts.values["text:$id"] = "a".repeat(100)
        val first = owner.drafts("active") { false }.single()
        drafts.values["text:$id"] += "change beyond preview"
        assertFalse(owner.discard(first, "active") { false })
        val second = owner.drafts("active") { false }.single()
        assertFalse(owner.discard(second, id) { false })
        assertFalse(owner.discard(second, "active") { true })
        assertTrue(drafts.values.containsKey("text:$id"))
        assertTrue(owner.discard(second, "active") { false })
        assertTrue(LocalSessionDraftKeys.isDeleted(id))
        assertNull(reopen().modeFor(id))
        assertFalse(drafts.values.containsKey("text:$id"))
    }

    @Test fun failedDraftCommitKeepsFilesAndEditorRecoverable() {
        val id = "unsaved"
        val owner = reopen()
        owner.remember(id, LocalUsageMode.WORK)
        drafts.values["files:$id"] = "[{}]"
        val entry = owner.drafts("active") { false }.single()
        drafts.failCommit = true
        assertFalse(owner.discard(entry, "active") { false })
        assertFalse(LocalSessionDraftKeys.isDeleted(id))
        assertEquals(entry, reopen().drafts("active") { false }.single())
    }
}
