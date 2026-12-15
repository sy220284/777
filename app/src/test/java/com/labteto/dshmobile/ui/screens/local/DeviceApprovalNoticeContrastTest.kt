package com.labteto.dshmobile.ui.screens.local

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.shenyan.designsystem.foundation.syInkContrastRatio
import com.shenyan.designsystem.foundation.trailColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceApprovalNoticeContrastTest {
    @Test fun controlsAndScopeKeepContrastRegardlessOfWallpaper() {
        for (dark in listOf(false, true)) for (highContrast in listOf(false, true)) {
            val colors = trailColors(dark, highContrast)
            val planes = colors.deviceApprovalPlanes()
            for (wallpaper in listOf(Color.White, Color.Black, Color.Yellow, Color.Magenta, Color.Gray)) {
                val header = planes.actionSurface.compositeOver(wallpaper)
                val scope = planes.scopeSurface.compositeOver(wallpaper)
                assertTrue("toggle, chevron and revoke", syInkContrastRatio(planes.actionInk, header) >= 4.5f)
                assertTrue("expanded scope", syInkContrastRatio(planes.scopeInk, scope) >= 4.5f)
                assertEquals(planes.actionSurface, header)
                assertEquals(planes.scopeSurface, scope)
            }
        }
    }

    @Test fun authorizationNeedsAttentionButTheExpandedTextRemainsOnTheReadingPlane() {
        val colors = trailColors(dark = false)
        val planes = colors.deviceApprovalPlanes()
        assertEquals(colors.attention, planes.actionSurface)
        assertEquals(colors.attentionInk, planes.actionInk)
        assertEquals(colors.paper, planes.scopeSurface)
        assertEquals(colors.text, planes.scopeInk)
    }
}
