package com.labteto.dshmobile.ui.screens.tasks

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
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

/** In a scroll container, sibling center and bottom overlays used to cover the explanatory copy. */
class TaskEmptyStateLayoutTest {
    @get:Rule val compose = createComposeRule()

    @Test fun narrowPhoneKeepsBothActionsBelowTheDescription() = verify(320)
    @Test fun standardPhoneKeepsBothActionsBelowTheDescription() = verify(390)

    private fun verify(width: Int) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val clicked = mutableListOf<String>()
        compose.setContent {
            DshTheme(textScale = 1.3f) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val scale = minOf(LocalDensity.current.density, constraints.maxWidth.toFloat() / width)
                    CompositionLocalProvider(LocalDensity provides Density(scale, 1.3f)) {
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
        fun node(id: Int) = compose.onNodeWithText(context.getString(id))
        val readingOrder = listOf(R.string.tasks_empty_title, R.string.tasks_empty_subtitle,
            R.string.tasks_create_manual, R.string.tasks_create_via_chat)
        val bounds = readingOrder.map { node(it).getUnclippedBoundsInRoot() }
        for ((above, below) in bounds.zipWithNext()) {
            assertTrue("Overlapping content at ${width}dp: $bounds", above.bottom <= below.top)
        }
        for (id in readingOrder.takeLast(2)) {
            node(id).performScrollTo().assertIsDisplayed().performClick()
        }
        compose.runOnIdle { assertEquals(listOf("manual", "conversation"), clicked) }
    }
}
