package com.labteto.dshmobile.ui.screens.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.performScrollTo
import com.labteto.dshmobile.local.interaction.LocalApprovalMode
import org.junit.Assert.assertEquals
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.labteto.dshmobile.ui.components.rememberNavigationEntryState
import com.labteto.dshmobile.ui.shenyan.SyHierarchyPage
import com.labteto.dshmobile.ui.theme.DshTheme
import org.junit.Rule
import org.junit.Test

class SettingsNavigationStateRestorationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun rotationRetainsTheActualCrossLinkSourceAndBackOrder() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent { DshTheme {
            var stack by rememberNavigationEntryState(listOf(SettingsDestination.USAGE), 1)
            Column {
                Button(onClick = { stack = settingsNavigationPush(stack, SettingsDestination.PRICING) }) { Text("pricing") }
                Button(onClick = { settingsNavigationPop(stack)?.let { stack = it } }) { Text("back") }
                SyHierarchyPage(page = stack, pageKey = { it.last().name }, depth = { it.size }) {
                    Text(it.last().name)
                }
            }
        } }
        compose.onNodeWithText("pricing").performClick()
        compose.onNodeWithText(SettingsDestination.PRICING.name).assertIsDisplayed()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText(SettingsDestination.PRICING.name).assertIsDisplayed()
        compose.onNodeWithText("back").performClick()
        compose.onNodeWithText(SettingsDestination.USAGE.name).assertIsDisplayed()
        compose.onNodeWithText(SettingsDestination.ROOT.name).assertDoesNotExist()
    }

    @Test fun requestingApprovalReviewDoesNotSelectTheModeBeforeThePolicyUpdates() {
        var active by androidx.compose.runtime.mutableStateOf(LocalApprovalMode.MANUAL)
        val reviews = mutableListOf<LocalApprovalMode>()
        compose.setContent { DshTheme {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ApprovalModeEditor(active) { reviews += it }
            }
        } }
        compose.onNodeWithText("手动批准").assertIsSelected()
        compose.onNodeWithText("默认").assertIsNotSelected()
        compose.onNodeWithText("全自动").assertIsNotSelected().performScrollTo().performClick()
        compose.onNodeWithText("手动批准").assertIsSelected()
        compose.onNodeWithText("全自动").assertIsNotSelected()
        compose.runOnIdle {
            assertEquals(listOf(LocalApprovalMode.AUTO), reviews)
            active = LocalApprovalMode.AUTO
        }
        compose.onNodeWithText("全自动").assertIsSelected()
        compose.onNodeWithText("手动批准").assertIsNotSelected()
    }
}
