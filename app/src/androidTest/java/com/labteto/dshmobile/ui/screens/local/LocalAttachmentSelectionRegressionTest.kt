package com.labteto.dshmobile.ui.screens.local

import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.labteto.dshmobile.uicontract.UiAttachmentInspection
import com.labteto.dshmobile.uicontract.UiAttachmentInspectionReceipt
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.local.model.LocalMediaKind
import com.labteto.dshmobile.local.model.LocalMediaOffer
import com.labteto.dshmobile.local.model.LocalMediaProvider
import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.presentation.RecordingConsent
import com.labteto.dshmobile.ui.theme.DshTheme
import java.io.File
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.app.ActivityOptionsCompat
import com.labteto.dshmobile.local.attachment.LocalImportedAttachment
import com.labteto.dshmobile.uicontract.UiAttachmentReceipt
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Only the platform chooser is substituted. Compose owns registration, rebind and disposal. */
class LocalAttachmentSelectionRegressionTest {
    @get:Rule val compose = createComposeRule()
    private val launches = mutableListOf<Int>()
    private val owner = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?,
            ) { launches.add(requestCode) }
        }
    }
    private val draft = LocalSessionAttachmentDraftCache()
    private val a = UiSessionIdentity("a", "launch", 1L, null, null)
    private val active = mutableStateOf(a)
    private val calls = mutableListOf<UiSessionIdentity>()
    private val errors = mutableListOf<String>()
    private lateinit var selection: LocalAttachmentSelection

    private fun open(): StateRestorationTester {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                selection = rememberLocalAttachmentSelection(active.value, draft, true, { command ->
                    calls.add(command.identity)
                    val file = LocalImportedAttachment("test", "inputs/test", "text/plain", 3)
                    UiAttachmentReceipt.Imported(file, command.identity)
                }) { if (it != null) errors.add(it) }
            }
        }
        compose.runOnIdle { selection.open(LocalAttachmentSource.FILES) }
        compose.runOnIdle { assertEquals(1, launches.size) }
        return restoration
    }

    @Test fun rotationKeepsOriginalLauncherAndProcessesOneSuccessfulResultExactlyOnce() {
        val restored = open()
        restored.emulateSavedInstanceStateRestore()
        compose.runOnIdle {
            assertEquals(1, launches.size)
            owner.activityResultRegistry.dispatchResult(launches.single(), listOf(Uri.parse("content://test/one")))
        }
        compose.runOnIdle {
            assertEquals(listOf(a), calls)
            assertEquals("test", draft.forSession("a").single().name)
            assertTrue(errors.isEmpty())
        }
    }

    @Test fun returningToTheSameSessionCannotDeliverAnOldResultToTheNewPicker() {
        open()
        compose.runOnIdle { active.value = a.copy(sessionId = "b", activationId = "second") }
        compose.runOnIdle { active.value = a.copy(activationId = "returned") }
        compose.runOnIdle { selection.open(LocalAttachmentSource.IMAGES) }
        compose.runOnIdle {
            assertEquals(2, launches.size)
            owner.activityResultRegistry.dispatchResult(launches.first(), listOf(Uri.parse("content://test/old")))
            owner.activityResultRegistry.dispatchResult(launches.last(), emptyList<Uri>())
        }
        compose.runOnIdle {
            assertTrue(calls.isEmpty())
            assertTrue(errors.isEmpty())
            assertTrue(draft.forSession("a").isEmpty())
            assertTrue(draft.forSession("b").isEmpty())
        }
    }

    @Test fun recordingPickerReviewsOneFileAndNeverUploadsWhenCancelledOrRebound() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = File(context.cacheDir, "minimax-media").apply { mkdirs() }
        val file = File.createTempFile("review-", ".m4a", folder).apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val offer = mutableStateOf(LocalMediaOffer(
            LocalModelProfile("one", "ASR", "https://example.invalid", displayName = "工作账户"),
            LocalMediaProvider.OPENAI, LocalMediaKind.TRANSCRIBE, "transcribe", "转写测试模型"))
        val submitted = java.util.concurrent.atomic.AtomicInteger()
        try {
            compose.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                    DshTheme {
                        val route = offer.value
                        val identity = active.value
                        com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet(
                            title = "多模态创作", onDismiss = {}, scrollable = true,
                        ) {
                            RecordingUploadPanel(
                                identity, route, "message", null, enabled = true,
                                prepare = { RecordingConsent(identity, route, "message", null, "test") { active.value } },
                                upload = { review, selected ->
                                    assertEquals(uri, selected)
                                    assertTrue(review.claim(route, selected.toString(), "test"))
                                    submitted.incrementAndGet()
                                },
                                onBusy = {}, onAccepted = {},
                            )
                        }
                    }
                }
            }
            fun pick() {
                val before = launches.size
                compose.onNodeWithText("选择录音").performClick()
                compose.waitUntil(5_000) { launches.size == before + 1 }
                compose.runOnIdle { owner.activityResultRegistry.dispatchResult(launches.last(), uri) }
                compose.waitUntil(5_000) {
                    compose.onAllNodesWithText("上传并转写").fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithText(file.name, substring = true).assertIsDisplayed()
                compose.onNodeWithText("可能计费", substring = true).assertIsDisplayed()
                compose.runOnIdle { assertEquals(0, submitted.get()) }
            }
            pick()
            compose.onNodeWithText("上传并转写").assertIsDisplayed()
            com.labteto.dshmobile.ui.audit.captureUiAudit(
                compose, "warm-recording-review", visibleTarget = compose.onNodeWithText("上传并转写"),
            )
            compose.onNodeWithText("取消").assertIsDisplayed().performClick()
            pick()
            compose.runOnIdle { active.value = a.copy(activationId = "again") }
            compose.onNodeWithText("上传并转写").assertDoesNotExist()
            pick()
            compose.runOnIdle { offer.value = offer.value.copy(profile = offer.value.profile.copy(credentialBinding = "updated")) }
            compose.onNodeWithText("上传并转写").assertDoesNotExist()
            pick()
            compose.onNodeWithText("上传并转写").performClick()
            compose.waitUntil(5_000) { submitted.get() == 1 }
            compose.runOnIdle { assertEquals(1, submitted.get()) }
        } finally { file.delete() }
    }

    @Test fun pdfSelectionChecksRealPageCountAndPreservesInvalidInput() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("pages-", ".pdf", context.cacheDir)
        val selected = mutableListOf<List<Int>>()
        val reads = java.util.concurrent.atomic.AtomicInteger()
        try {
            val doc = PdfDocument()
            try {
                repeat(3) { index ->
                    val page = doc.startPage(PdfDocument.PageInfo.Builder(220, 320, index + 1).create())
                    val paint = android.graphics.Paint().apply { textSize = 19f }
                    page.canvas.drawText("Review • ${index + 1}", 28f, 60f, paint)
                    doc.finishPage(page)
                }
                file.outputStream().use { doc.writeTo(it) }
            } finally { doc.close() }
            val item = LocalImportedAttachment("三页提案.pdf", file.name, "application/pdf", file.length())
            // Only the owner receipt is substituted. The native page count and renderer read a real PDF.
            compose.setContent {
                CompositionLocalProvider(LocalAttachmentInspection provides { request ->
                    assertEquals(a, request.identity)
                    assertEquals(item, request.attachment)
                    reads.incrementAndGet()
                    UiAttachmentInspectionReceipt.Ready(UiAttachmentInspection(
                        item.name, item.mediaType, item.bytes, true, null, false,
                    ))
                }) {
                    DshTheme {
                        LocalPdfPageSelectionDialog(item, context.cacheDir.path, a, {}) { selected.add(it) }
                    }
                }
            }
            // Verify the actual rendered Image, not a page counter, before and after navigation.
            fun checkRenderedPage(number: Int) {
                compose.waitUntil(8_000) {
                    compose.onAllNodesWithTag("pdf-displayed-page", useUnmergedTree = true)
                        .fetchSemanticsNodes().size == 1
                }
                compose.onNodeWithTag("pdf-displayed-page", useUnmergedTree = true)
                    .assertContentDescriptionEquals("第 $number 页，共 3 页").assertIsDisplayed()
            }
            checkRenderedPage(1)
            compose.onNodeWithTag("trail-pdf-page-actions").assertIsDisplayed()
            compose.onNodeWithText("发送范围").assertExists()
            compose.onNodeWithText("原页预览").assertExists()
            compose.onNodeWithText("下一页").apply { if (!isDisplayed()) performScrollTo() }
                .assertIsDisplayed().performClick()
            compose.onNodeWithText("2 / 3", useUnmergedTree = true).assertIsDisplayed()
            checkRenderedPage(2)
            compose.onNodeWithTag("trail-pdf-page-actions").assertIsDisplayed()
            compose.onNodeWithTag("pdf-pages-input").apply { if (!isDisplayed()) performScrollTo() }
                .assertIsDisplayed().performTextReplacement("2,4")
            compose.onNodeWithText("应用").performClick()
            compose.onNodeWithText("只有 3 页，请修改超出的页码", useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithTag("pdf-pages-input").assertTextContains("2,4")
            compose.runOnIdle { assertTrue(selected.isEmpty()); assertEquals(1, reads.get()) }
            com.labteto.dshmobile.ui.audit.captureUiAudit(
                compose, "warm-pdf-selection", visibleTarget = compose.onNodeWithText("只有 3 页，请修改超出的页码", useUnmergedTree = true),
            )
            compose.onNodeWithTag("pdf-pages-input").assertTextContains("2,4").performTextReplacement("1,3")
            compose.onNodeWithText("应用").performClick()
            compose.waitUntil(8_000) { reads.get() == 2 }
            compose.waitUntil(8_000) { selected.isNotEmpty() }
            compose.runOnIdle { assertEquals(listOf(listOf(1, 3)), selected) }
        } finally { file.delete() }
    }
}
