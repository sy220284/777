package com.labteto.dshmobile.ui.theme

import androidx.compose.ui.graphics.Color
import com.shenyan.designsystem.foundation.syInkContrastRatio
import com.shenyan.designsystem.foundation.trailColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrailActiveThemeTest {
    @Test fun defaultNativeAndRetainedControlsUseTheSameOpaqueSemanticPlanes() {
        for (dark in listOf(false, true)) for (high in listOf(false, true)) {
            val p = resolveActiveTrailTheme(ThemePreference.SYSTEM, null, dark, high)
            val expected = trailColors(dark, high)
            assertEquals(expected, p.trail)
            assertEquals(expected.paper, p.page.bgBase)
            assertEquals(expected.paper, p.controls.canvas)
            assertEquals(expected.accent, p.controls.primary)
            assertEquals(expected.accent, p.page.accent)
            assertEquals(Color.Transparent, p.controls.materialSheen)
            assertTrue(listOf(p.controls.materialL1, p.controls.materialL2, p.controls.materialL3,
                p.controls.materialL4, p.controls.materialL5).all { it.alpha == 1f })
            assertTrue(syInkContrastRatio(expected.attentionInk, expected.attention) >= 4.5f)
        }
    }

    @Test fun savedAccentFamiliesKeepReadingPlanesAndKeyboardFocusReadable() {
        for (dark in listOf(false, true)) for (high in listOf(false, true)) {
            val base = resolveActiveTrailTheme(ThemePreference.SYSTEM, null, dark, high)
            for (accent in AccentPalettes.ALL.drop(1)) {
                val p = resolveActiveTrailTheme(ThemePreference.SYSTEM, accent.key, dark, high)
                assertEquals(base.trail.paper,p.trail.paper)
                assertEquals(base.trail.surface,p.trail.surface)
                assertEquals(base.trail.input,p.trail.input)
                assertEquals(base.trail.attention,p.trail.attention)
                assertNotEquals(base.trail.accent,p.trail.accent)
                assertEquals(p.trail.accent,p.controls.actionFill)
                assertTrue(accent.key + " focus", syInkContrastRatio(p.trail.focus,p.trail.surface) >= 3f)
                assertTrue(accent.key + " action", syInkContrastRatio(p.controls.actionInk,p.controls.actionFill) >= 4.5f)
                assertTrue(accent.key + " pressed", syInkContrastRatio(p.controls.actionInk,p.controls.primaryPressed) >= 4.5f)
                assertTrue(accent.key + " reading", syInkContrastRatio(p.trail.supporting,p.trail.input) >= 4.5f)
            }
        }
    }

    @Test fun modeAndEmphasisChangeOnlyTheirOwnVisualRoles() {
        val light = resolveActiveTrailTheme(ThemePreference.LIGHT, "forest", true,false,0f)
        val lightEmphasis = resolveActiveTrailTheme(ThemePreference.LIGHT,"forest", true,false,1f)
        val dark = resolveActiveTrailTheme(ThemePreference.MATTE_BLACK,"forest",false,false,0f)
        assertEquals(light.trail,lightEmphasis.trail)
        assertEquals(light.controls.canvas,lightEmphasis.controls.canvas)
        assertNotEquals(light.controls.selected,lightEmphasis.controls.selected)
        assertTrue(!light.dark && dark.dark)
        assertNotEquals(light.trail.paper, dark.trail.paper)
    }
}
