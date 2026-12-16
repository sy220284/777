package com.shenyan.designsystem.foundation

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrailTokensTest {
    @Test
    fun everydayInkAndControlsRemainReadableOnEveryReadingSurface() {
        for (dark in listOf(false, true)) {
            val colors = trailColors(dark)
            for (surface in listOf(colors.paper, colors.surface, colors.input, colors.trace)) {
                for (ink in listOf(colors.text, colors.supporting, colors.accent, colors.accentStrong, colors.danger)) {
                    assertTrue("Unreadable text in ${if (dark) "night" else "day"}: $ink on $surface",
                        syInkContrastRatio(ink, surface) >= 4.5f)
                }
                assertTrue(syInkContrastRatio(colors.outline, surface) >= 3f)
                assertTrue(syInkContrastRatio(colors.focus, surface) >= 3f)
            }
            assertTrue(syInkContrastRatio(colors.onAccent, colors.accent) >= 4.5f)
            assertNotEquals(colors.divider, colors.outline)
        }
    }

    @Test
    fun highContrastUsesStrongerInkWithoutRecoloringTheWorkSurface() {
        for (dark in listOf(false, true)) {
            val normal = trailColors(dark)
            val strong = trailColors(dark, highContrast = true)
            assertEquals(normal.paper, strong.paper)
            assertEquals(normal.input, strong.input)
            assertEquals(strong.accent, strong.focus)
            for (surface in listOf(strong.paper, strong.surface, strong.input, strong.trace)) {
                for (ink in listOf(strong.supporting, strong.accent, strong.danger)) {
                    assertTrue(syInkContrastRatio(ink, surface) >= 7f)
                }
                assertTrue(syInkContrastRatio(strong.outline, surface) >= 3f)
            }
        }
    }

    @Test
    fun onlyAReviewReceivesTheAttentionPalette() {
        for (dark in listOf(false, true)) {
            val colors = trailColors(dark)
            assertNotEquals(colors.trace, colors.attention)
            assertNotEquals(colors.accent, colors.attention)
            assertEquals(if (dark) Color(0xFFF4D852) else Color(0xFFFEE376), colors.attention)
            assertTrue(syInkContrastRatio(colors.attentionInk, colors.attention) >= 7f)
        }
    }

    @Test
    fun spaciousLayoutKeepsTheSameTouchContractOnNarrowWindows() {
        assertEquals(16.dp, TrailSpace.pageInset(320))
        assertEquals(16.dp, TrailSpace.pageInset(355))
        assertEquals(20.dp, TrailSpace.pageInset(356))
        assertEquals(20.dp, TrailSpace.pageInset(390))
        assertEquals(48.dp, TrailSpace.hit)
        assertTrue(TrailSpace.rowMin >= 64.dp)
        assertTrue(TrailSpace.primaryHeight >= 50.dp)
    }
}
