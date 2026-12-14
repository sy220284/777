package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.attachment.LocalImportedAttachment
import com.labteto.dshmobile.uicontract.UiAttachmentReceipt
import com.labteto.dshmobile.uicontract.UiCommandRejection
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.Assert.*
import org.junit.Test

class LocalAttachmentBatchTest {
    private val original = UiSessionIdentity("draft-A", "activation-1", 0L, "model-A", "project")
    private val other = original.copy(sessionId = "draft-B", activationId = "activation-2")
    private val request = LocalAttachmentRequest(original, LocalAttachmentSource.FILES)
    private val drafts = LocalSessionAttachmentDraftCache()
    private fun file(id: String, image: Boolean = false) = LocalImportedAttachment(
        "$id.txt", "inputs/$id.txt", if (image) "image/jpeg" else "text/plain", 100, id,
    )
    private fun imported(id: String, image: Boolean = false) =
        UiAttachmentReceipt.Imported(file(id, image), original)
    private fun names() = drafts.forSession(original.sessionId).map { it.name }

    @get:Rule val temp = TemporaryFolder()

    @Test fun cameraCancelAndTransferOnlyReleaseTheOwnedCaptureOnce() {
        val cache = temp.newFolder()
        val originalFile = cache.resolve("photo.jpg").apply { writeText("original") }
        val first = LocalCameraTemp(cache, request.id)
        val otherId = request.copy(id = java.util.UUID.randomUUID().toString()).id
        val neighbour = LocalCameraTemp(cache, otherId)
        val otherFile = neighbour.create()
        val mine = first.create().apply { writeText("capture") }
        val collision = LocalCameraTemp(cache, request.id)
        assertTrue(runCatching { collision.create() }.isFailure)
        collision.discard()
        assertEquals("capture", mine.readText())
        val release = LocalCameraTemp(cache, request.id, first.owned).let { restored ->
            val finishImport = restored.transfer()
            restored.discard()
            finishImport
        }
        assertTrue(mine.exists())
        release()
        assertFalse(mine.exists())
        mine.writeText("not ours now")
        release()
        assertEquals("not ours now", mine.readText())
        assertTrue(otherFile.exists())
        neighbour.discard()
        assertFalse(otherFile.exists())
        assertTrue(runCatching { LocalCameraTemp(cache, "../photo.jpg").create() }.isFailure)
        assertEquals("original", originalFile.readText())
    }

    @Test fun restoredLaunchRejectsMissingChangedAndReactivatedOriginsBeforeReading() = runBlocking {
        val saved = Json.encodeToString(request)
        val restored = Json.decodeFromString<LocalAttachmentRequest>(saved)
        assertEquals(request, restored)
        assertFalse(saved.contains("content://"))
        for (active in listOf(null, other, original.copy(activationId = "new"),
            original.copy(contextGeneration = 2L), original.copy(profileId = "new"), original.copy(projectId = null))) {
            assertNull(restored.importInto(drafts, listOf("a"), { active }, { error("stale") }) { fail() })
        }
        assertTrue(names().isEmpty())
    }

    @Test fun sameBindingKeepsSuccessfulItemsDespiteUriAndDigestDuplicatesAndDeniedItem() = runBlocking {
        val requests = mutableListOf<String>()
        val failure = request.importInto(drafts, listOf("one", "one", "bad", "same", "two"), { original }, {
            assertEquals(original, it.identity)
            requests += it.contentUri
            when (it.contentUri) {
                "bad" -> UiAttachmentReceipt.GrantRevoked
                "same" -> imported("one")
                else -> imported(it.contentUri)
            }
        }) {}
        assertEquals(listOf("one", "bad", "same", "two"), requests)
        assertEquals(listOf("one.txt", "two.txt"), names())
        assertTrue(failure.orEmpty().contains("重新选择"))
    }

    @Test fun changingBindingsWhileAnItemIsSuspendedStopsBatchAndDoesNotPublishOldFeedback() = runBlocking {
        for (receipt in listOf(imported("late"), UiAttachmentReceipt.Failed("old"))) {
            val cache = LocalSessionAttachmentDraftCache()
            cache.forSession("draft-A").add(file("existing"))
            cache.forSession("draft-B").add(file("other"))
            var active = original
            val started = CompletableDeferred<Unit>()
            val finish = CompletableDeferred<Unit>()
            val calls = mutableListOf<String>()
            val task = async {
                request.importInto(cache, listOf("one", "late", "never"), { active }, {
                    calls += it.contentUri
                    if (it.contentUri == "one") imported("one")
                    else {
                        started.complete(Unit)
                        finish.await()
                        receipt
                    }
                }) {}
            }
            started.await()
            active = other
            finish.complete(Unit)
            assertNull(task.await())
            assertEquals(listOf("one", "late"), calls)
            val restored = LocalSessionAttachmentDraftCache.restore(cache.save())
            assertEquals(listOf(file("existing"), file("one")), restored.forSession("draft-A").toList())
            assertEquals(listOf(file("other")), restored.forSession("draft-B").toList())
        }
    }

    @Test fun staleOwnerAndMismatchedReceiptTerminateEvenIfRendererHasNotChangedYet() = runBlocking {
        for (receipt in listOf(UiAttachmentReceipt.Rejected(UiCommandRejection.STALE_IDENTITY),
            UiAttachmentReceipt.Imported(file("late"), other))) {
            var calls = 0
            request.importInto(drafts, listOf("first", "never"), { original }, { calls++; receipt }) {}
            assertEquals(1, calls)
            assertTrue(names().isEmpty())
        }
    }

    @Test fun cancelIsBoundToOneItemAndARepeatedClickCannotCancelItsSuccessor() = runBlocking {
        val started = CompletableDeferred<Unit>()
        var skip: (() -> Unit)? = null
        val task = async {
            request.importInto(drafts, listOf("skip", "keep"), { original }, {
                if (it.contentUri == "skip") {
                    started.complete(Unit)
                    awaitCancellation()
                }
                skip?.invoke()
                imported("keep")
            }) { if (it.index == 1) skip = it.cancel }
        }
        started.await()
        requireNotNull(skip).invoke()
        task.await()
        assertEquals(listOf("keep.txt"), names())
    }

    @Test fun cancellationOfTheParentNeverStartsAnotherItem() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val task = async {
            request.importInto(drafts, listOf("first", "never"), { original }, {
                assertEquals("first", it.contentUri)
                started.complete(Unit)
                awaitCancellation()
            }) {}
        }
        started.await()
        task.cancelAndJoin()
        assertTrue(task.isCancelled)
        assertTrue(names().isEmpty())
    }

    @Test fun imageLimitDoesNotCountRejectedFilesAndAFullGalleryStillAcceptsDocuments() = runBlocking {
        repeat(MAX_LOCAL_IMAGE_SELECTION - 1) { drafts.forSession("draft-A").add(file("before$it", true)) }
        request.copy(source = LocalAttachmentSource.IMAGES).importInto(
            drafts, listOf("failed", "ok", "overflow"), { original }, {
                when (it.contentUri) {
                    "failed" -> UiAttachmentReceipt.Failed("bad")
                    "ok" -> imported("ok", true)
                    else -> error("must not copy excess images")
                }
            },
        ) {}
        request.importInto(drafts, listOf("overflow", "doc"), { original }, {
            imported(it.contentUri, it.contentUri == "overflow")
        }) {}
        assertEquals(listOf("ok.txt", "doc.txt"), names().takeLast(2))
        assertEquals(MAX_LOCAL_IMAGE_SELECTION + 1, names().size)
    }
}
