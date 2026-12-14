package com.labteto.dshmobile.ui.screens.local

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.local.attachment.LocalImportedAttachment
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.session.LocalPendingSessionRegistry
import com.labteto.dshmobile.local.session.LocalSessionDraftKeys
import com.labteto.dshmobile.uicontract.UiAttachmentReceipt
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalSessionDraftPersistenceAndroidTest {
    @Test fun returningWithPromptMergesAfterDiskRestoreAndNeverMovesDraftsBetweenSessions() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val suffix = UUID.randomUUID().toString()
        val store = context.getSharedPreferences("draft-prompt-$suffix", Context.MODE_PRIVATE)
        val id = "source-$suffix"
        val other = "other-$suffix"
        val pdf = LocalImportedAttachment("book.pdf", "inputs/book.pdf", "application/pdf", 42L, pdfPages = listOf(3))
        try {
            val old = LocalSessionDraftCache().apply {
                attach(store)
                putLocalDraft(id, "原稿\n  保留格式")
                putLocalDraft(other, "另一份")
            }
            LocalSessionAttachmentDraftCache().apply {
                attach(store)
                forSession(id).add(pdf)
                persistSession(id)
            }
            val saved = old.save()
            assertTrue(saved.isEmpty()) // HOME was disposed; the original lives only on disk.
            val handoff = listOf(id, "创建任务")
            val recreated = LocalSessionDraftCache.restore(saved)
            assertTrue(recreated.attachAndApplyHandoff(store, id, handoff))
            assertFalse(recreated.attachAndApplyHandoff(store, id, emptyList()))
            assertFalse(recreated.attachAndApplyHandoff(store, other, handoff))
            assertEquals("创建任务\n\n原稿\n  保留格式", recreated[id])
            val reopened = LocalSessionDraftCache().apply { attach(store) }
            assertEquals(recreated[id], reopened[id])
            assertEquals("另一份", reopened[other])
            assertEquals(listOf(pdf), LocalSessionAttachmentDraftCache().apply { attach(store) }.forSession(id).toList())

            // Already-mounted edits and a legacy saved editor must still win over disk.
            reopened.putLocalDraft(id, "正在编辑")
            assertTrue(reopened.attachAndApplyHandoff(store, id, listOf(id, "使用工具")))
            assertEquals("使用工具\n\n正在编辑", reopened[id])
            val legacy = LocalSessionDraftCache.restore(listOf(id, "迁移中的原稿"))
            assertTrue(legacy.attachAndApplyHandoff(store, id, handoff))
            assertEquals("创建任务\n\n迁移中的原稿", LocalSessionDraftCache().apply { attach(store) }[id])
        } finally {
            context.deleteSharedPreferences("draft-prompt-$suffix")
        }
    }

    @Test fun oldTextAndAttachmentEditorsAreIndependentAfterReopeningAndConfirmedDiscard() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val suffix = UUID.randomUUID().toString()
        val index = context.getSharedPreferences("draft-index-$suffix", Context.MODE_PRIVATE)
        val store = context.getSharedPreferences("draft-files-$suffix", Context.MODE_PRIVATE)
        val textId = "text-$suffix"
        val fileId = "file-$suffix"
        val emptyId = "blank-$suffix"
        val activeId = "active-$suffix"
        val pdf = LocalImportedAttachment("report.pdf", "inputs/report.pdf", "application/pdf", 50, pdfPages = listOf(2))
        fun owner() = LocalPendingSessionRegistry(index, store)
        try {
            val original = owner()
            listOf(textId, fileId, emptyId, activeId).forEach { original.remember(it, LocalUsageMode.WORK) }
            LocalSessionDraftCache().apply { attach(store); putLocalDraft(textId, "只留文字") }
            val files = LocalSessionAttachmentDraftCache().apply { attach(store) }
            files.forSession(fileId).add(pdf)
            files.persistSession(fileId)
            original.releaseEmpty(emptyId, activeId) { true }
            val recovered = owner().drafts(activeId) { false }
            assertEquals(listOf(fileId, textId), recovered.map { it.sessionId })
            assertEquals(listOf(pdf), LocalSessionAttachmentDraftCache().apply { attach(store) }.forSession(fileId).toList())
            assertTrue(owner().discard(recovered.last(), activeId) { false })
            assertEquals(null, LocalSessionDraftCache().apply { attach(store) }[textId])
            assertEquals(listOf(fileId), owner().drafts(activeId) { false }.map { it.sessionId })
            assertEquals(listOf(pdf), LocalSessionAttachmentDraftCache().apply { attach(store) }.forSession(fileId).toList())
            assertFalse(owner().entries().containsKey(emptyId))
        } finally {
            context.deleteSharedPreferences("draft-index-$suffix")
            context.deleteSharedPreferences("draft-files-$suffix")
        }
    }

    @Test fun acceptedItemPersistsBeforeObserverRunsAndLateReceiptCannotReviseEitherDraft() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("attachment-handoff-test", Context.MODE_PRIVATE)
        val a = UiSessionIdentity("first", "origin", 1, null, null)
        val b = a.copy(sessionId = "second", activationId = "other")
        val file = LocalImportedAttachment("file.pdf", "inputs/file.pdf", "application/pdf", 100)
        val existing = file.copy(relativePath = "inputs/existing.pdf", pdfPages = listOf(2))
        try {
            assertTrue(prefs.edit().clear().commit())
            val cache = LocalSessionAttachmentDraftCache().apply { attach(prefs) }
            cache.forSession(b.sessionId).add(existing)
            cache.persistSession(b.sessionId)
            assertEquals(LocalComposerAttachmentDecision.ACCEPT,
                cache.appendImported(a, UiAttachmentReceipt.Imported(file, a)) { a })
            assertEquals(null, cache.appendImported(a, UiAttachmentReceipt.Imported(existing, a)) { b })
            val reopened = LocalSessionAttachmentDraftCache().apply { attach(prefs) }
            assertEquals(listOf(file), reopened.forSession(a.sessionId).toList())
            assertEquals(listOf(existing), reopened.forSession(b.sessionId).toList())
        } finally {
            prefs.edit().clear().commit()
        }
    }

    @Test fun lateComposerWritesDoNotRestoreDeletedSessionDrafts() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences(LocalSessionDraftKeys.PREFERENCES, Context.MODE_PRIVATE)
        val id = UUID.randomUUID().toString()
        val textKey = LocalSessionDraftKeys.TEXT_PREFIX + id
        val filesKey = LocalSessionDraftKeys.FILES_PREFIX + id
        try {
            val text = LocalSessionDraftCache().apply { attach(prefs) }
            val files = LocalSessionAttachmentDraftCache().apply { attach(prefs) }
            val displayed = files.forSession(id)
            text.putLocalDraft(id, "草稿")
            displayed.add(LocalImportedAttachment("book.pdf", "inputs/book.pdf", "application/pdf", 24L))
            files.persistSession(id)
            assertTrue(prefs.contains(textKey) && prefs.contains(filesKey))
            LocalSessionDraftKeys.clear(context, id)
            displayed[0] = displayed[0].copy(pdfPages = listOf(2))
            files.persistSession(id)
            text.putLocalDraft(id, "迟到的草稿")
            assertFalse(prefs.contains(filesKey))
            assertFalse(prefs.contains(textKey))
            assertTrue(files.forSession(id).isEmpty())
            assertEquals(null, text[id])
        } finally {
            prefs.edit().remove(textKey).remove(filesKey).commit()
        }
    }

    @Test fun activeListObtainedBeforeAttachRestoresInPlaceAndHonorsLaterClear() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("draft-first-compose-test", Context.MODE_PRIVATE)
        val pdf = LocalImportedAttachment(
            "book.pdf", "inputs/book.pdf", "application/pdf", 4242L, pdfPages = listOf(2, 5),
        )
        try {
            assertTrue(prefs.edit().clear().commit())
            val previous = LocalSessionAttachmentDraftCache().apply { attach(prefs) }
            previous.forSession("active").add(pdf)
            previous.persistSession("active")
            previous.forSession("other").add(pdf.copy(pdfPages = listOf(1)))
            previous.persistSession("other")

            // The Surface reads the list in composition, then attaches prefs in LaunchedEffect.
            val recreated = LocalSessionAttachmentDraftCache.restore(previous.save())
            val displayed = recreated.forSession("active")
            recreated.attach(prefs)
            recreated.persistSession("active") // initial snapshotFlow emission
            assertSame(displayed, recreated.forSession("active"))
            assertEquals(listOf(pdf), displayed.toList())
            val reopened = LocalSessionAttachmentDraftCache().apply { attach(prefs) }
            assertEquals(listOf(pdf), reopened.forSession("active").toList())

            displayed.clear()
            recreated.persistSession("active")
            val cleared = LocalSessionAttachmentDraftCache().apply { attach(prefs) }
            assertTrue(cleared.forSession("active").isEmpty())
            assertEquals(listOf(1), cleared.forSession("other").single().pdfPages)
        } finally {
            prefs.edit().clear().commit()
        }
    }

    @Test fun nonEmptySavedStateStillWinsOverAnOlderDiskDraft() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("draft-handoff-test", Context.MODE_PRIVATE)
        val file = LocalImportedAttachment("book.pdf", "inputs/book.pdf", "application/pdf", 120L)
        try {
            assertTrue(prefs.edit().clear().commit())
            val old = LocalSessionAttachmentDraftCache().apply { attach(prefs) }
            old.forSession("work").add(file)
            old.persistSession("work")
            val revised = file.copy(pdfPages = listOf(3))
            val legacy = LocalSessionAttachmentDraftCache().apply { forSession("work").add(revised) }
            val restored = LocalSessionAttachmentDraftCache.restore(legacy.save())
            val displayed = restored.forSession("work")
            restored.attach(prefs)
            assertEquals(listOf(revised), displayed.toList())
            val reopened = LocalSessionAttachmentDraftCache().apply { attach(prefs) }
            assertEquals(listOf(revised), reopened.forSession("work").toList())
        } finally {
            prefs.edit().clear().commit()
        }
    }

    @Test fun textAndFileDraftsSurviveCacheRecreationAcrossTwentySessions() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences(
            "chat-next-draft-test", Context.MODE_PRIVATE)
        try {
            assertTrue(prefs.edit().clear().commit())
            val text = LocalSessionDraftCache()
            val files = LocalSessionAttachmentDraftCache()
            text.attach(prefs)
            files.attach(prefs)
            repeat(20) { i ->
                val id = "session-$i"
                text.putLocalDraft(id, "消息草稿 $i")
                files.forSession(id).add(
                    LocalImportedAttachment("file-$i.txt", "inputs/$i.txt", "text/plain", 42L))
                files.persistSession(id)
            }

            val recreatedText = LocalSessionDraftCache()
            val recreatedFiles = LocalSessionAttachmentDraftCache()
            recreatedText.attach(prefs)
            recreatedFiles.attach(prefs)
            repeat(20) { i ->
                val id = "session-$i"
                assertEquals("消息草稿 $i", recreatedText[id])
                assertEquals("inputs/$i.txt", recreatedFiles.forSession(id).single().relativePath)
            }

            recreatedText.putLocalDraft("session-0", "")
            recreatedFiles.forSession("session-0").clear()
            recreatedFiles.persistSession("session-0")
            val finalText = LocalSessionDraftCache().apply { attach(prefs) }
            val finalFiles = LocalSessionAttachmentDraftCache().apply { attach(prefs) }
            assertEquals(null, finalText["session-0"])
            assertTrue(finalFiles.forSession("session-0").isEmpty())
            assertEquals("消息草稿 19", finalText["session-19"])
        } finally {
            prefs.edit().clear().commit()
        }
    }
}
