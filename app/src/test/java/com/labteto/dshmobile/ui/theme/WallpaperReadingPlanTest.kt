package com.labteto.dshmobile.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.shenyan.designsystem.components.SyMaterialTier
import com.shenyan.designsystem.components.protectReadingFill
import com.shenyan.designsystem.components.syLiquidTint
import com.shenyan.designsystem.components.syResolveMaterialFill
import com.shenyan.designsystem.foundation.SyColors
import com.shenyan.designsystem.foundation.SySceneBackdrop
import com.shenyan.designsystem.foundation.syInkContrastRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperReadingPlanTest {
    private val blackAndWhite = listOf(Color.Black, Color.White)
    private val mixed = blackAndWhite + listOf(
        Color(0xFF632045), Color(0xFFFCB642), Color(0xFF07152A), Color(0xFFFAFAFA),
    )

    private fun eachPalette(verify: (SyColors, String) -> Unit) {
        assertEquals(9, AccentPalettes.ALL.size)
        for (mode in listOf(ThemePreference.LIGHT, ThemePreference.MATTE_BLACK)) {
            for (accent in AccentPalettes.ALL) {
                val projection = resolveV6ThemePalette(mode, accent.key, false)
                for (weight in listOf(0f, .5f, 1f)) {
                    verify(projection.controlsAtEmphasis(weight), "$mode/${accent.key}/$weight")
                }
            }
        }
    }

    private fun scene(p: SyColors, pixels: List<Color>, adaptive: Boolean) = SySceneBackdrop(
        IntOffset.Zero, IntSize(320, 720), p.canvas,
        veil = if (adaptive) p.canvas.copy(alpha = .14f) else null,
        regionColors = List(3) { if (pixels.distinct().size == 1) pixels.first() else Color.Gray },
        regionExtremes = List(3) { pixels },
        surfaceTransparency = 1f, adaptiveContrast = adaptive,
    )

    private fun verifyInks(p: SyColors, actual: Color, label: String) {
        with(p) {
            for (role in listOf(text, textSecondary, textTertiary, linkInk, personaInk,
                successInk, warningInk, dangerInk)) {
                val contrast = syInkContrastRatio(role, actual)
                assertTrue("$label: $role on $actual: $contrast", contrast >= 4.5f)
            }
            assertTrue("$label icon", syInkContrastRatio(controlInk, actual) >= 3f)
        }
    }

    @Test fun preservesThePageAndLeavesReadablePicturesUnpainted() = eachPalette { p, label ->
        val clear = wallpaperReadingPlan(p, hasImage = false, scene = null)
        assertSame(p, clear.palette)
        assertEquals(Color.Transparent, clear.fill)
        val safe = if (p.text == Color.Black) Color.White else Color.Black
        val plan = wallpaperReadingPlan(p, true, scene(p, listOf(safe, safe), true))
        assertEquals(label, 0f, plan.fill.alpha, 0f)
        assertEquals(Color.Transparent, fluidSurfaceColor(p.canvas, WallpaperSurfaceLevel.PAGE, safe == Color.Black))
    }

    @Test fun protectsTextAndSemanticColorsOnTheFinalCompositedPixels() = eachPalette { p, label ->
        for (pixels in listOf(List(2) { Color.White }, List(2) { Color.Black }, mixed)) {
            for (adaptive in listOf(true, false)) {
                val backdrop = scene(p, pixels, adaptive)
                val plan = wallpaperReadingPlan(p, true, backdrop)
                assertTrue("$label retained wallpaper", plan.fill.alpha < 1f)
                for (pixel in pixels) {
                    val backing = backdrop.veil?.compositeOver(pixel) ?: pixel
                    verifyInks(plan.palette, plan.fill.compositeOver(backing), label)
                }
            }
        }
    }

    @Test fun firstFrameAndCropsGuardBothDarkAndLightExtremes() = eachPalette { p, label ->
        val plan = wallpaperReadingPlan(p, true, null)
        assertTrue("$label local only", plan.fill.alpha > 0f && plan.fill.alpha < 1f)
        for (pixel in mixed) verifyInks(plan.palette, plan.fill.compositeOver(pixel), label)
        val split = scene(p, mixed, true).copy(
            regionExtremes = listOf(List(2) { Color.White }, List(2) { Color.Gray }, List(2) { Color.Black }),
        )
        val protected = wallpaperReadingPlan(p, true, split)
        for (pixel in blackAndWhite) {
            val actual = protected.fill.compositeOver(requireNotNull(split.veil).compositeOver(pixel))
            verifyInks(protected.palette, actual, label)
        }
    }

    private fun verifyComposer(p: SyColors, actual: Color, label: String) {
        verifyInks(p, actual, "$label composer")
        for (alpha in listOf(.18f, .26f)) {
            val button = p.primary.copy(alpha = alpha).compositeOver(actual)
            val ratio = syInkContrastRatio(p.linkInk, button)
            assertTrue("$label composer/$alpha: $ratio", ratio >= 3f)
        }
    }

    @Test fun planningAndSkillGlyphsRemainVisibleOverTheFinalComposer() = eachPalette { base, label ->
        for (samples in listOf(mixed, List(2) { Color.Black }, List(2) { Color.White })) {
            for (adaptive in listOf(true, false)) {
                for (transparency in listOf(0f, .5f, 1f)) {
                    val scene = scene(base, samples, adaptive).copy(surfaceTransparency = transparency)
                    val p = wallpaperReadingPlan(base, true, scene).palette
                    val bar = syResolveMaterialFill(p, SyMaterialTier.L2_BAR, scene, .95f)
                    // Wallpaper INPUT contributes at most 6% of the L5 tint in SyChatComposer.
                    val tint = p.materialL5.copy(alpha = .06f)
                    for (paint in listOf(tint.compositeOver(bar), syLiquidTint(bar, tint))) {
                        val final = scene.protectReadingFill(p, paint, 2, protectTextEntry = true)
                        if (!adaptive) assertEquals(paint, scene.protectReadingFill(p, paint, 2))
                        for (pixel in samples) {
                            val behind = scene.veil?.compositeOver(pixel) ?: pixel
                            verifyComposer(p, final.compositeOver(behind), "$label/$pixel")
                        }
                    }
                }
            }
        }
    }

    @Test fun ordinaryComposerUsesTheChosenPaletteWithoutAWallpaperBand() = eachPalette { p, label ->
        val dark = p.text != Color.Black
        val glows = listOf(
            p.primary.copy(alpha = if (dark) p.primary.alpha else .16f),
            p.mint.copy(alpha = if (dark) p.mint.alpha else .10f),
            p.lilac.copy(alpha = if (dark) .18f else .08f),
        )
        for (transparency in listOf(0f, .5f, 1f)) {
            for (glow in listOf(0f, 1f)) {
                val scene = SySceneBackdrop(
                    IntOffset.Zero, IntSize(320, 720), p.canvas, glowColors = glows, dark = dark,
                    ambientGlow = glow, surfaceTransparency = transparency,
                )
                val plan = wallpaperReadingPlan(p, false, scene)
                assertEquals(Color.Transparent, plan.fill)
                assertSame(p, plan.palette)
                val bar = syResolveMaterialFill(p, SyMaterialTier.L2_BAR, scene, .95f)
                val tint = p.materialL2.copy(alpha = .06f)
                // Sample the bare canvas and each field at its centre (including the bottom lens).
                val opacity = (if (dark) .10f else .38f) * glow * 2f
                val backings = listOf(p.canvas) + glows.mapIndexed { index, color ->
                    val scale = if (index == 2) .45f else 1f
                    color.copy(alpha = color.alpha * opacity * scale).compositeOver(p.canvas)
                }
                for (paint in listOf(tint.compositeOver(bar), syLiquidTint(bar, tint))) {
                    val final = scene.protectReadingFill(p, paint, 2, protectTextEntry = true)
                    for (behind in backings) verifyComposer(p, final.compositeOver(behind), label)
                }
            }
        }
    }
}
