package com.labteto.dshmobile.ui.screens.local

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.labteto.dshmobile.ui.theme.AccentPalettes
import com.labteto.dshmobile.ui.theme.ThemePreference
import com.labteto.dshmobile.ui.theme.controlsAtEmphasis
import com.labteto.dshmobile.ui.theme.resolveV6ThemePalette
import com.labteto.dshmobile.ui.theme.wallpaperReadingPlan
import com.shenyan.designsystem.foundation.SySceneBackdrop
import com.shenyan.designsystem.foundation.syInkContrastRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceApprovalNoticeContrastTest {
    @Test fun titleChevronScopeAndRevokeStayLegibleOnTheTintedBand() {
        for (mode in listOf(ThemePreference.LIGHT, ThemePreference.MATTE_BLACK)) {
            val pixel = if (mode == ThemePreference.LIGHT) Color.Black else Color.White
            for (accent in AccentPalettes.ALL) {
                val theme = resolveV6ThemePalette(mode, accent.key, false)
                for (weight in listOf(0f, .5f, 1f)) {
                    val base = theme.controlsAtEmphasis(weight)
                    for (adaptive in listOf(true, false)) for (transparency in listOf(0f, .5f, 1f)) {
                        val scene = SySceneBackdrop(
                            IntOffset.Zero, IntSize(320, 720), theme.page.bgBase,
                            veil = if (adaptive) theme.page.bgBase.copy(alpha = .14f) else null,
                            regionColors = List(3) { pixel }, regionExtremes = List(3) { listOf(pixel, pixel) },
                            surfaceTransparency = transparency, adaptiveContrast = adaptive,
                        )
                        val plan = wallpaperReadingPlan(base, true, scene)
                        val colors = plan.palette
                        val behind = scene.veil?.compositeOver(pixel) ?: pixel
                        val actual = colors.approvalNoticeTint.compositeOver(plan.fill.compositeOver(behind))
                        val label = "$mode/${accent.key}/$weight/adaptive=$adaptive/$transparency"
                        val warning = syInkContrastRatio(colors.approvalNoticeInk(), actual)
                        val body = syInkContrastRatio(colors.text, actual)
                        assertTrue("$label: title and chevron $warning", warning >= 4.5f)
                        assertTrue("$label: expanded scope and revoke $body", body >= 4.5f)
                    }
                }
            }
        }
    }

    @Test fun plainConversationRetainsTheOriginalWarningColors() {
        for (mode in listOf(ThemePreference.LIGHT, ThemePreference.MATTE_BLACK)) {
            val base = resolveV6ThemePalette(mode, null, false).controlsAtEmphasis(.5f)
            val plan = wallpaperReadingPlan(base, hasImage = false, scene = null)
            assertEquals(Color.Transparent, plan.fill)
            assertEquals(base.warning.copy(alpha = .16f), plan.palette.approvalNoticeTint)
            assertEquals(base.warningInk, plan.palette.approvalNoticeInk())
        }
    }
}
