package com.labteto.dshmobile.ui.screens.local

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.audit.assertRenderedTextContrast
import com.labteto.dshmobile.ui.audit.captureScrollableUiAudit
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
        compose.onNodeWithTag("trail-intro-model").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.sy_v5_model_unconfigured)).assertIsDisplayed()
        compose.runOnIdle { assertEquals(emptyList<String>(), calls) }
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
        compose.onNodeWithTag("trail-intro-privacy").assertIsDisplayed()
        compose.onNodeWithTag("permissionSetupFlow").assertDoesNotExist()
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

    @Test fun darkPermissionChoicesStepsAndSkippedSummaryKeepTheirTitlesReadable() {
        val frame = "permission-dark-frame"
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                DshTheme(preference = ThemePreference.MATTE_BLACK) {
                    Box(Modifier.width(320.dp).fillMaxHeight().testTag(frame)) {
                        FirstLaunchOnboarding(
                            onSkip = { calls += "skip" },
                            onConfigureModel = { calls += "model" },
                            onStart = { calls += "start" },
                        )
                    }
                }
            }
        }
        fun readable(resource: Int) {
            val title = context.getString(resource)
            compose.onNodeWithText(title, useUnmergedTree = true).performScrollTo()
                .assertRenderedTextContrast(title)
        }
        fun reachable(resource: Int) = compose.onNodeWithText(context.getString(resource))
            .performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)

        readable(R.string.shenyan_onboarding_welcome)
        reachable(R.string.shenyan_onboarding_setup_model)
        reachable(R.string.shenyan_onboarding_skip)
        reachable(R.string.shenyan_onboarding_permissions).performClick()
        readable(R.string.shenyan_onboarding_permission_later)
        reachable(R.string.shenyan_onboarding_choose_permissions)
        compose.onNodeWithTag("permissionSetupFlow").assertDoesNotExist()
        compose.runOnIdle { assertEquals(emptyList<String>(), calls) }
        click(R.string.shenyan_onboarding_choose_permissions)
        compose.onNodeWithTag("permissionSetupFlow").assertIsDisplayed()
        captureScrollableUiAudit(compose, "permission-choose-MATTE_BLACK-2.0-320", frame)
        readable(R.string.permission_setup_choose)
        readable(R.string.permission_setup_screen)
        readable(R.string.permission_setup_task_alerts)
        readable(R.string.permission_setup_read_notifications)
        compose.onNodeWithTag("permissionFeature_NOTIFICATION_READ").performScrollTo()
            .performClick().assertIsOn()
        click(R.string.permission_setup_begin)
        compose.onNodeWithTag("permissionSetupStatus").assertExists()
        captureScrollableUiAudit(compose, "permission-step-MATTE_BLACK-2.0-320", frame)
        readable(R.string.permission_setup_read_notifications)
        click(R.string.permission_setup_skip)
        compose.onNodeWithTag("permissionSummary_NOTIFICATION_READ").assertExists()
        captureScrollableUiAudit(compose, "permission-skipped-MATTE_BLACK-2.0-320", frame)
        readable(R.string.permission_setup_summary)
        readable(R.string.permission_setup_read_notifications)
        compose.onNodeWithText(context.getString(R.string.permission_setup_retry)).assertExists()
        back()
        compose.onNodeWithTag("permissionFeature_NOTIFICATION_READ").assertIsOn()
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
