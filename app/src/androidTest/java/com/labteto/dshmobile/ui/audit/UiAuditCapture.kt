package com.labteto.dshmobile.ui.audit

import android.graphics.Bitmap
import android.os.Bundle
import android.view.WindowInsets
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/** Real rendered pixels kept with device results, including a failing layout assertion. */
fun captureUiAudit(
    compose: ComposeContentTestRule,
    name: String,
    tag: String? = null,
    visibleTarget: SemanticsNodeInteraction? = null,
    expectedIme: Boolean? = null,
) {
    compose.waitForIdle()
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val context = instrumentation.targetContext
    require(expectedIme == null || visibleTarget != null)
    var imeHeight: Int? = null
    var capturedRoot: ViewRootForTest? = null
    // A sheet can be in its own window. Waiting for the activity decor would then
    // prove only that the obscured activity, not the requested action, has drawn.
    if (visibleTarget != null) {
        require(tag == null)
        val root = requireNotNull(visibleTarget.assertIsDisplayed().fetchSemanticsNode().root as? ViewRootForTest)
        capturedRoot = root
        if (expectedIme != null) {
            compose.waitUntil(10_000) {
                compose.runOnUiThread { imeBottom(root, expectedIme) != null }
            }
        }
        val presented = AtomicBoolean(false)
        compose.runOnUiThread {
            val view = root.view.rootView
            check(view.isAttachedToWindow && view.isShown)
            val submitted = Runnable { view.postOnAnimation { presented.set(true) } }
            if (view.isHardwareAccelerated) {
                view.viewTreeObserver.registerFrameCommitCallback(submitted)
            } else {
                view.postOnAnimation(submitted)
            }
            view.invalidate()
        }
        compose.waitUntil(10_000) { presented.get() }
        visibleTarget.assertIsDisplayed()
        check(visibleTarget.fetchSemanticsNode().root === root) { "Target window changed before $name" }
        if (expectedIme != null) {
            imeHeight = compose.runOnUiThread { requireNotNull(imeBottom(root, expectedIme)) }
        }
    }
    val directory = File(context.getExternalFilesDir(null), "ui-audit").apply { mkdirs() }
    val file = File(directory, "$name.png")
    file.outputStream().use { stream ->
        val bitmap = if (tag == null) {
            requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        } else compose.onNodeWithTag(tag, useUnmergedTree = true).captureToImage().asAndroidBitmap()
        try {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
        } finally {
            if (tag == null) bitmap.recycle()
        }
    }
    if (visibleTarget != null) {
        val target = visibleTarget.assertIsDisplayed().fetchSemanticsNode().root
        check(target === capturedRoot) { "Target window changed during $name" }
        if (expectedIme != null) {
            val height = compose.runOnUiThread { imeBottom(requireNotNull(capturedRoot), expectedIme) }
            check(imeHeight == height) { "Keyboard insets changed during $name" }
        }
    }
    val sha256 = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).toHexString()
    instrumentation.sendStatus(2, Bundle().apply {
        putString("ui_frame", file.name + " " + sha256)
        if (expectedIme != null) putString("ui_ime", if (expectedIme) "visible:$imeHeight" else "hidden:0")
    })
}

// Focus and entered text alone do not establish that a soft keyboard was on screen.
private fun imeBottom(root: ViewRootForTest, visible: Boolean): Int? {
    val insets = root.view.rootView.rootWindowInsets ?: return null
    val type = WindowInsets.Type.ime()
    val bottom = insets.getInsets(type).bottom
    return bottom.takeIf { insets.isVisible(type) == visible && (it > 0) == visible }
}

/** Keep the lower portions too: a first-viewport screenshot cannot audit a long settings page. */
fun captureScrollableUiAudit(compose: ComposeContentTestRule, name: String, tag: String? = null) {
    captureUiAudit(compose, name, tag)
    val scrollables = compose.onAllNodes(hasScrollAction())
    val count = scrollables.fetchSemanticsNodes().size
    for (index in 0 until count) {
        val node = scrollables[index]
        var page = 0
        while (true) {
            val before = node.fetchSemanticsNode().config
                .getOrNull(SemanticsProperties.VerticalScrollAxisRange) ?: break
            val start = before.value()
            if (start >= before.maxValue()) break
            val viewport = node.fetchSemanticsNode().boundsInRoot.height
            node.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, viewport * 0.8f) }
            compose.waitForIdle()
            val after = node.fetchSemanticsNode().config
                .getOrNull(SemanticsProperties.VerticalScrollAxisRange) ?: break
            if (after.value() <= start) break
            captureUiAudit(compose, "$name-scroll$index-${++page}", tag)
        }
    }
}
