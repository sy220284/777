package com.labteto.dshmobile.ui.screens.local

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.session.LocalConversationFiles
import com.labteto.dshmobile.local.tools.LocalWorkspaceFile
import com.labteto.dshmobile.local.tools.LocalWorkspaceFilePreview
import com.labteto.dshmobile.ui.theme.DshTheme
import com.labteto.dshmobile.ui.theme.LocalWallpaperReadingFill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** A sentinel fill distinguishes the actual reading layer from tinted controls and the root. */
class WorkspaceReadingBandUiTest {
    @get:Rule val compose = createComposeRule()

    private fun markerFraction(node: SemanticsNodeInteraction): Float {
        val pixels = node.assertIsDisplayed().captureToImage().toPixelMap()
        var marked = 0
        var total = 0
        for (y in 0 until pixels.height step 3) for (x in 0 until pixels.width step 3) {
            val pixel = pixels[x, y]
            if (pixel.red > .94f && pixel.blue > .94f && pixel.green < .06f) marked++
            total++
        }
        assertTrue(total > 0)
        return marked.toFloat() / total
    }

    @Test fun retryAndVersionNoticesFollowTheReadingFillWithoutCoveringTheWorkspace() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = LocalWorkspaceFile("项目/原稿.md", 8, 1)
        val failure = "本地文件读取失败，请重试。"
        val fill = mutableStateOf(Color.Magenta)
        var reads = 0
        compose.setContent {
            DshTheme {
                CompositionLocalProvider(LocalWallpaperReadingFill provides fill.value) {
                    LocalWorkspaceFilesDialog(
                        mode = LocalFilesMode.CONVERSATION, sessionId = "sample",
                        workspacePath = context.filesDir.absolutePath, initialFilePath = file.path,
                        loadWorkspace = { error("no scan") },
                        loadConversation = { LocalConversationFiles(
                            artifacts = listOf(file), versionsAtCreation = mapOf(file.path to "a".repeat(64)),
                        ) },
                        loadPreview = {
                            if (++reads == 1) error(failure)
                            LocalWorkspaceFilePreview(file, "新内容")
                        },
                        onDismiss = {},
                    )
                }
            }
        }
        fun waitFor(text: String) = compose.waitUntil(5_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
        waitFor(failure)
        assertTrue(markerFraction(compose.onNodeWithText(failure)) > .35f)
        assertTrue(markerFraction(compose.onRoot()) < .7f)
        compose.onNodeWithText(context.getString(R.string.common_retry)).performScrollTo().performClick()
        waitFor("新内容")
        val path = compose.onNodeWithTag("workspace_preview_full_path")
        val version = compose.onNodeWithTag("workspace_preview_created_version")
        assertTrue(markerFraction(path) > .35f)
        assertTrue(markerFraction(version) > .35f)
        assertTrue(markerFraction(compose.onRoot()) < .5f)
        compose.runOnIdle { fill.value = Color.Transparent }
        assertTrue(markerFraction(path) < .01f)
        assertTrue(markerFraction(version) < .01f)
        compose.runOnIdle { assertEquals(2, reads) }
    }
}
