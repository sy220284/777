package com.labteto.dshmobile.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.shenyan.designsystem.components.SyMaterialTier
import com.shenyan.designsystem.components.choiceValueInk
import com.shenyan.designsystem.components.syResolveMaterialFill
import com.shenyan.designsystem.foundation.SySceneBackdrop
import com.shenyan.designsystem.foundation.ShenyanPalettes
import org.junit.Assert.assertEquals
import com.shenyan.designsystem.foundation.syInkContrastRatio
import com.shenyan.designsystem.foundation.syReadableInk
import org.junit.Assert.assertTrue
import org.junit.Test

class ShenyanReadableInkTest {
    @Test fun allThemeReadingInksMeetNormalTextContrast() {
        listOf(ShenyanPalettes.light, ShenyanPalettes.matte).forEach { palette ->
            assertTrue("link ink", syInkContrastRatio(palette.linkInk, palette.materialL5) >= 4.5f)
            assertTrue("persona ink", syInkContrastRatio(palette.personaInk, palette.materialL5) >= 4.5f)
        }
    }

    @Test fun everySelectedAccentKeepsButtonTextReadableAcrossThemesAndStates() {
        val themes = listOf(
            SyHostThemeTokens.light to false,
            SyHostThemeTokens.matteBlack to true,
        )
        for (palette in AccentPalettes.ALL) {
            for ((base, dark) in themes) {
                val colors = base.withAccent(palette, dark)
                val fills = listOf(
                    colors.accent,
                    colors.brandPrimary,
                    colors.accentHover.compositeOver(colors.bgLayer2),
                    colors.accentHover.compositeOver(colors.bgLayer3),
                )
                fills.forEachIndexed { index, fill ->
                    assertTrue("${palette.key}/${if (dark) "dark" else "light"}/$index",
                        syInkContrastRatio(colors.onAccent, fill) >= 4.5f)
                    assertTrue("legacy/canonical foreground must match",
                        com.shenyan.designsystem.foundation.ShenyanPalettes.light
                            .withV6Accent(colors).onPrimary == colors.onAccent)
                }
            }
        }
    }

    @Test fun selectedDecorativeAccentsAreReadableWhenUsedAsText() {
        val surfaces = listOf(
            Color(0xFFF1E8DC), Color(0xFF35312D), Color(0xFF29292B),
            Color(0xFF777777), Color(0xFF999999), Color(0xFFB0B0B0),
        )
        AccentPalettes.ALL.forEach { accent ->
            surfaces.forEach { surface ->
                val text = syReadableInk(accent.lightAccent, surface)
                assertTrue(accent.cnName, syInkContrastRatio(text, surface) >= 4.5f)
            }
        }
    }

    @Test fun choiceValueUsesTheFinalSelectionWithoutRecoloringDisabledOrPlainRows() {
        for (accent in AccentPalettes.ALL) {
            for (mode in listOf(ThemePreference.LIGHT, ThemePreference.MATTE_BLACK)) {
                val projection = resolveV6ThemePalette(mode, accent.key, false)
                for (weight in listOf(0f, .5f, 1f)) {
                    val p = projection.controlsAtEmphasis(weight)
                    val selected = p.selected.compositeOver(p.materialL5)
                    val ink = p.choiceValueInk(selected = true, enabled = true)
                    val contrast = syInkContrastRatio(ink, selected)
                    assertTrue("${accent.key}/$mode/$weight: $contrast", contrast >= 4.5f)
                    if (syInkContrastRatio(p.textTertiary, selected) >= 4.5f) {
                        assertEquals(p.textTertiary, ink)
                    }
                    assertEquals(p.textTertiary, p.choiceValueInk(selected = false, enabled = true))
                    assertEquals(p.textTertiary, p.choiceValueInk(selected = true, enabled = false))
                }
            }
        }
    }

    @Test fun adaptiveReadingInkSurvivesTheFinalTranslucentLayerOverMixedWallpaper() {
        val backgrounds = listOf(Color.Black, Color.White, Color(0xFF632045), Color(0xFFFCB642))
        for (mode in listOf(ThemePreference.LIGHT, ThemePreference.MATTE_BLACK)) {
            for (accent in AccentPalettes.ALL) {
                val palette = resolveV6ThemePalette(mode, accent.key, false).controls
                val scene = SySceneBackdrop(
                    IntOffset.Zero, IntSize(320, 720), palette.canvas,
                    veil = palette.canvas.copy(alpha = .14f),
                    regionColors = List(3) { Color.Gray }, regionExtremes = List(3) { backgrounds },
                    surfaceTransparency = 1f,
                )
                for (tier in SyMaterialTier.entries) {
                    val fill = syResolveMaterialFill(palette, tier, scene)
                    for (behind in backgrounds) {
                        val actual = fill.compositeOver(requireNotNull(scene.veil).compositeOver(behind))
                        val inks = with(palette) { listOf(text, textSecondary, textTertiary, linkInk,
                            personaInk, successInk, warningInk, dangerInk) }
                        inks.forEach { ink ->
                            val ratio = syInkContrastRatio(ink, actual)
                            assertTrue("$mode/$tier/$ink on $actual: $ratio", ratio >= 4.5f)
                        }
                        assertTrue(syInkContrastRatio(palette.controlInk, actual) >= 3f)
                    }
                }
            }
        }
    }

    @Test fun manualTransparencyDoesNotGetOverriddenByAutomaticContrast() {
        val p = ShenyanPalettes.light
        val manual = SySceneBackdrop(
            IntOffset.Zero, IntSize(320, 720), p.canvas,
            regionColors = List(3) { Color.Black }, adaptiveContrast = false,
        )
        val translucent = syResolveMaterialFill(p, SyMaterialTier.L1_SECTION, manual.copy(surfaceTransparency = 1f))
        val dense = syResolveMaterialFill(p, SyMaterialTier.L1_SECTION, manual.copy(surfaceTransparency = 0f))
        assertTrue(translucent.alpha < dense.alpha)
        assertTrue(dense.alpha < 1f)
        assertEquals(p.materialL1, syResolveMaterialFill(p, SyMaterialTier.L1_SECTION, null))
    }

    @Test fun controlAndReadingRolesRemainDistinctOnPlainAndSelectedSurfaces() {
        for (mode in listOf(ThemePreference.LIGHT, ThemePreference.MATTE_BLACK)) {
            for (accent in AccentPalettes.ALL) {
                val projection = resolveV6ThemePalette(mode, accent.key, false)
                for (weight in listOf(0f, .5f, 1f)) {
                    val p = projection.controlsAtEmphasis(weight)
                    for (surface in listOf(p.canvas, p.materialL5, p.selected)) {
                        assertTrue(syInkContrastRatio(p.controlInk, surface) >= 3f)
                        listOf(p.linkInk, p.personaInk, p.warningInk, p.successInk, p.dangerInk).forEach {
                            assertTrue(syInkContrastRatio(it, surface) >= 4.5f)
                        }
                    }
                }
            }
        }
    }
}
