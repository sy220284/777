package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import com.labteto.dshmobile.ui.components.LocalFeatureBackEnabled
import com.shenyan.designsystem.foundation.LocalSyReduceMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LocalTrailMotionInteractionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun physicalTapsDuringAnInterruptedEntranceBelongToTheLatestPageOnly() {
        val home = localFeatureHome()
        val task = localFeaturePush(home, LocalFeaturePage.TASKS)
        val file = localFeaturePush(home, LocalFeaturePage.WORKSPACE)
        val stack = mutableStateOf(home)
        val hits = mutableListOf<String>()
        compose.setContent {
            LocalFeatureAnimatedHost(stack.value) { route ->
                val canGoBack = LocalFeatureBackEnabled.current
                Box(Modifier.fillMaxSize().clickable { hits += route.name + ":" + canGoBack })
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        try {
            for (destination in listOf(task, file, home, task)) {
                compose.runOnIdle { stack.value = destination }
                compose.mainClock.advanceTimeBy(32)
                compose.onRoot().performTouchInput { click(center) }
            }
            compose.mainClock.advanceTimeBy(500)
            compose.runOnIdle {
                assertEquals(listOf("TASKS:true", "WORKSPACE:true", "HOME:true", "TASKS:true"), hits)
            }
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test fun predictivePreviewReversesAndIsStationaryWithReducedMotionOrDrawer() {
        val stack = localFeaturePush(localFeatureHome(), LocalFeaturePage.WORKSPACE)
        val progress = mutableFloatStateOf(0f)
        val reduced = mutableStateOf(false)
        val covered = mutableStateOf(false)
        var ownsBack = false
        compose.setContent {
            CompositionLocalProvider(LocalSyReduceMotion provides reduced.value) {
                LocalFeatureAnimatedHost(stack, progress.floatValue, covered.value) {
                    val enabled = LocalFeatureBackEnabled.current
                    SideEffect { ownsBack = enabled }
                    Box(Modifier.fillMaxSize().testTag("actual-page"))
                }
            }
        }
        fun left() = compose.onNodeWithTag("actual-page").getUnclippedBoundsInRoot().left.value
        val x = left()
        compose.runOnIdle { progress.floatValue = .75f }
        assertTrue(left() > x + .1f)
        compose.runOnIdle { assertTrue(ownsBack) }
        compose.runOnIdle { progress.floatValue = 0f }
        assertEquals(x, left(), .1f)
        compose.runOnIdle { progress.floatValue = -.75f }
        assertTrue(left() < x - .1f)
        compose.runOnIdle { progress.floatValue = 0f }
        assertEquals(x, left(), .1f)
        compose.runOnIdle { progress.floatValue = -.75f; reduced.value = true }
        assertEquals(x, left(), .1f)
        compose.runOnIdle { reduced.value = false; covered.value = true }
        assertEquals(x, left(), .1f)
        compose.runOnIdle { assertFalse(ownsBack) }
    }
}
