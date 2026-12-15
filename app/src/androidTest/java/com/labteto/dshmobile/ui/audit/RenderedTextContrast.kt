package com.labteto.dshmobile.ui.audit

import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import org.junit.Assert.assertTrue

/** Sample just an unmerged Text node so a bright adjacent control cannot mask dark-on-dark text. */
internal fun SemanticsNodeInteraction.assertRenderedTextContrast(label: String) {
    val pixels = assertIsDisplayed().captureToImage().toPixelMap()
    var dark = 1f
    var light = 0f
    for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
        val luminance = pixels[x, y].luminance()
        dark = minOf(dark, luminance)
        light = maxOf(light, luminance)
    }
    val ratio = (light + .05f) / (dark + .05f)
    assertTrue("$label: rendered text only reaches $ratio:1", ratio >= 4.5f)
}
