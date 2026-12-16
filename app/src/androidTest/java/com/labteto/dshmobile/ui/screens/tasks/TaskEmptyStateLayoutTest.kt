package com.labteto.dshmobile.ui.screens.tasks

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.theme.DshTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TaskEmptyStateLayoutTest {
    @get:Rule val compose = createComposeRule()

    private fun text(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    @Test fun narrowPhoneKeepsOneCreateControlAndBothWaysToCreate() = verifyCreate(320, 1.3f)
    @Test fun standardPhoneKeepsOneCreateControlAndBothWaysToCreate() = verifyCreate(390, 1.3f)
    @Test fun narrowLargeTextKeepsOneCreateControlAndBothWaysToCreate() = verifyCreate(320, 2f)

    private fun verifyCreate(width: Int, scale: Float) {
        val clicked = mutableListOf<String>()
        compose.setContent {
            DshTheme {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val density = minOf(LocalDensity.current.density, constraints.maxWidth.toFloat() / width)
                    CompositionLocalProvider(LocalDensity provides Density(density, scale)) {
                        Column(Modifier.width(width.dp).height(220.dp).verticalScroll(rememberScrollState())) {
                            TaskEmptyState(
                                onManualCreate = { clicked += "manual" },
                                onCreateViaChat = { clicked += "conversation" },
                            )
                        }
                    }
                }
            }
        }
        fun node(id: Int) = compose.onNodeWithText(text(id))
        compose.onAllNodesWithContentDescription(text(R.string.tasks_new)).assertCountEquals(1)
        node(R.string.tasks_create_manual).assertDoesNotExist()
        node(R.string.tasks_create_via_chat).assertDoesNotExist()
        val create = compose.onNodeWithTag("trail_task_create")
        val bounds = listOf(node(R.string.tasks_empty_title), node(R.string.tasks_empty_subtitle), create)
            .map { it.getUnclippedBoundsInRoot() }
        for ((above, below) in bounds.zipWithNext()) {
            assertTrue("Overlapping content at ${width}dp: $bounds", above.bottom <= below.top)
        }
        for (id in listOf(R.string.tasks_create_manual, R.string.tasks_create_via_chat)) {
            create.performScrollTo().assertIsDisplayed().performClick()
            compose.onNodeWithTag("menu-item:${text(id)}").assertIsDisplayed().performClick()
        }
        compose.runOnIdle { assertEquals(listOf("manual", "conversation"), clicked) }
    }

    @Test fun narrowLargeTextShowsFourSectionsInTwoRowsAndRemainsSelectable() {
        val section = mutableStateOf(TaskBoardSection.PENDING)
        compose.setContent {
            DshTheme {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val density = minOf(LocalDensity.current.density, constraints.maxWidth.toFloat() / 320)
                    CompositionLocalProvider(LocalDensity provides Density(density, 2f)) {
                        Column(Modifier.width(320.dp)) {
                            TaskBoardTabs(section.value) { section.value = it }
                        }
                    }
                }
            }
        }
        val allControls = TaskBoardSection.entries.map { compose.onNodeWithTag("trail_task_section:" + it.name) }
        val bounds = allControls.map { it.assertIsDisplayed().getUnclippedBoundsInRoot() }
        assertTrue("Expected two tab rows: $bounds", bounds[0].bottom <= bounds[2].top)
        assertTrue("Tabs touch targets are too small: $bounds", bounds.all { it.bottom - it.top >= 48.dp })
        allControls.forEach { it.performClick().assertIsSelected() }
    }
}
