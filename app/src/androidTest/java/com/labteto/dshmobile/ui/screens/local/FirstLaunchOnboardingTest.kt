package com.labteto.dshmobile.ui.screens.local

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.audit.captureUiAudit
import com.labteto.dshmobile.ui.theme.DshTheme
import com.labteto.dshmobile.ui.theme.ThemePreference
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class FirstLaunchOnboardingTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val calls = mutableListOf<String>()

    private fun launch(dark: Boolean = false) {
        compose.setContent {
            DshTheme(
                preference = if (dark) ThemePreference.MATTE_BLACK else ThemePreference.LIGHT,
                textScale = if (dark) 1.3f else 1f,
            ) {
                FirstLaunchOnboarding(
                    onSkip = { calls += "skip" },
                    onConfigureModel = { calls += "model" },
                    onStart = { calls += "start" },
                )
            }
        }
    }

    private fun click(label: Int) {
        compose.onNodeWithText(context.getString(label)).performScrollTo().assertIsDisplayed().performClick()
    }

    private fun back() {
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
    }

    @Test fun firstPageReachesModelSettingsWithoutChoosingAModeOrRequestingPermissions() {
        launch()
        compose.onNodeWithTag("sy-onboarding-pages").assertIsDisplayed()
        compose.onNodeWithText("选择你的开始方式").assertDoesNotExist()
        compose.onNodeWithText("聊天与人物").assertDoesNotExist()
        compose.onNodeWithText("工作与任务").assertDoesNotExist()
        captureUiAudit(compose, "unified-welcome-light")
        click(R.string.shenyan_onboarding_setup_model)
        compose.onNodeWithTag("permissionSetupFlow").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("model"), calls) }
    }

    @Test fun permissionChoiceIsOptionalAndReturningDoesNotFinishOnboarding() {
        launch(dark = true)
        click(R.string.shenyan_onboarding_permissions)
        captureUiAudit(compose, "unified-welcome-privacy-dark")
        click(R.string.shenyan_onboarding_choose_permissions)
        compose.onNodeWithTag("permissionSetupFlow").assertExists()
        back()
        compose.onNodeWithTag("permissionSetupFlow").assertDoesNotExist()
        compose.runOnIdle { assertEquals(emptyList<String>(), calls) }
        click(R.string.shenyan_onboarding_choose_permissions)
        click(R.string.permission_setup_later)
        compose.runOnIdle { assertEquals(listOf("start"), calls) }
    }

    @Test fun backReturnsToWelcomeAndSkipDoesNotConfigureOrGrantAnything() {
        launch()
        click(R.string.shenyan_onboarding_permissions)
        compose.onNodeWithText(context.getString(R.string.shenyan_onboarding_choose_permissions)).assertExists()
        back()
        click(R.string.shenyan_onboarding_skip)
        compose.onNodeWithTag("permissionSetupFlow").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("skip"), calls) }
    }
}
