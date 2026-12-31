package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.theme.DshTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TrailShellChromeAndroidTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun narrowDoubleTextKeepsThreeDistinctReachableAnchorsAndAReadableReviewStatus() {
        val selection = mutableStateOf(TrailAnchor.CONVERSATION)
        val requiresReview = mutableStateOf(true)
        val visits = mutableListOf<TrailAnchor>()
        compose.setContent {
            DshTheme {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val density = minOf(LocalDensity.current.density, constraints.maxWidth / 320f)
                    CompositionLocalProvider(LocalDensity provides Density(density, 2f)) {
                        TrailAnchors(selection.value, requiresReview.value, {
                            visits += it
                            selection.value = it
                        }, rail = false, modifier = Modifier.width(320.dp))
                    }
                }
            }
        }
        val conversation = compose.onNodeWithTag("trail-anchor-conversation")
        val project = compose.onNodeWithTag("trail-anchor-projects")
        val tasks = compose.onNodeWithTag("trail-anchor-tasks")
        val bounds = listOf(conversation, project, tasks).map { node ->
            node.assertIsDisplayed().getUnclippedBoundsInRoot()
        }
        assertTrue(bounds.all { it.right - it.left >= 48.dp && it.bottom - it.top >= 48.dp })
        assertTrue(bounds.zipWithNext().all { (left, right) -> left.right <= right.left })
        val label = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.trail_navigation_pending)
        tasks.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, label))
        project.performClick().assertIsSelected()
        tasks.performClick().assertIsSelected()
        conversation.performClick().assertIsSelected()
        tasks.assertIsNotSelected()
        compose.runOnIdle {
            requiresReview.value = false
            assertEquals(listOf(TrailAnchor.PROJECTS, TrailAnchor.TASKS, TrailAnchor.CONVERSATION), visits)
        }
        tasks.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
        compose.onNodeWithTag("trail-primary-rail").assertDoesNotExist()
    }

    @Test
    fun managementBackCancelsTheNativeOverlayWithoutSelectingEitherDestination() {
        val open = mutableStateOf(true)
        val chosen = mutableListOf<String>()
        compose.setContent {
            DshTheme {
                if (open.value) TrailManagement(
                    close = { open.value = false },
                    showCapabilities = { chosen += "capabilities"; open.value = false },
                    showSettings = { chosen += "settings"; open.value = false },
                )
            }
        }
        compose.onNodeWithTag("trail-management-tools").assertIsDisplayed()
        compose.onNodeWithTag("trail-management-settings").assertIsDisplayed()
        Espresso.pressBack()
        compose.onNodeWithTag("trail-management").assertDoesNotExist()
        compose.runOnIdle {
            assertTrue(chosen.isEmpty())
            open.value = true
        }
        compose.onNodeWithTag("trail-management-settings").performClick()
        compose.onNodeWithTag("trail-management").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("settings"), chosen) }
    }
}
