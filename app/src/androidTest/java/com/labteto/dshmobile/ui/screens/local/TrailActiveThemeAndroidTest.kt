package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.ui.theme.DshTheme
import com.labteto.dshmobile.ui.theme.ThemePreference
import com.shenyan.designsystem.components.SyFlatSurface
import com.shenyan.designsystem.components.TrailTopBar
import com.shenyan.designsystem.foundation.LocalSyColors
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.syInkContrastRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TrailActiveThemeAndroidTest {
    @get:Rule val compose = createComposeRule()

    @Test fun nativeAndRetainedControlsUseTheSameActualThemeAndSavedAccent() {
        val mode = mutableStateOf(ThemePreference.LIGHT)
        val chosen = mutableStateOf<String?>(null)
        var canvas = Color.Unspecified
        var action = Color.Unspecified
        compose.setContent {
            DshTheme(preference = mode.value, accentKey = chosen.value) {
                val trail = LocalTrailColors.current
                val retained = LocalSyColors.current
                val material = MaterialTheme.colorScheme
                canvas = trail.paper
                action = trail.accent
                assertEquals(action, retained.primary)
                assertEquals(action, material.primary)
                assertEquals(canvas, retained.canvas)
                assertEquals(canvas, material.background)
                assertTrue(syInkContrastRatio(trail.text, canvas) >= 4.5f)
                Column {
                    TrailTopBar("行迹", modifier = Modifier.testTag("trail-active-native"))
                    SyFlatSurface(Modifier.size(94.dp, 60.dp).testTag("trail-active-retained"),
                        color = retained.materialL5) {}
                }
            }
        }
        fun pixelsReadFromTheSameTheme() {
            val expected = compose.runOnIdle { canvas }
            for (tag in listOf("trail-active-native", "trail-active-retained")) {
                val pixels = compose.onNodeWithTag(tag).assertIsDisplayed().captureToImage().toPixelMap()
                assertTrue(tag, syInkContrastRatio(pixels[3, pixels.height / 2], expected) < 1.03f)
            }
        }
        pixelsReadFromTheSameTheme()
        val light = compose.runOnIdle { canvas }
        val defaultAccent = compose.runOnIdle { action }
        compose.runOnIdle { chosen.value = "vermilion" }
        pixelsReadFromTheSameTheme()
        compose.runOnIdle {
            assertEquals(light, canvas)
            assertNotEquals(defaultAccent, action)
            mode.value = ThemePreference.MATTE_BLACK
        }
        pixelsReadFromTheSameTheme()
        compose.runOnIdle { assertNotEquals(light, canvas) }
    }
}
