package com.labteto.dshmobile.ui.screens.settings

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.labteto.dshmobile.ui.theme.DshTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** The real first-run/Settings permission screen; no system permission is granted by tests. */
class PermissionSetupFlowAndroidTest {
    @get:Rule val compose = createComposeRule()

    @Test fun taskAlertRowDistinguishesANotificationGrantFromItsChannel() {
        val probe = mutableStateOf(DeviceCapabilitiesState(postingNotifications = true, taskAlertsEnabled = false))
        var channelSettings = 0
        var permissionRequests = 0
        compose.setContent {
            DshTheme {
                TaskNotificationPermissionRow(
                    state = probe.value,
                    onRequestPostingPermission = { permissionRequests++ },
                    onOpenTaskNotificationSettings = { channelSettings++ },
                )
            }
        }
        compose.onNodeWithText("可用").assertDoesNotExist()
        compose.onNodeWithText("允许通知").assertDoesNotExist()
        compose.onNodeWithText("打开通知设置").performClick()
        compose.runOnIdle {
            assertEquals(1, channelSettings)
            assertEquals(0, permissionRequests)
            probe.value = probe.value.copy(postingNotifications = false)
        }
        compose.onNodeWithText("打开通知设置").assertDoesNotExist()
        compose.onNodeWithText("允许通知").performClick()
        compose.runOnIdle {
            assertEquals(1, permissionRequests)
            assertEquals(1, channelSettings)
            probe.value = DeviceCapabilitiesState(postingNotifications = true, taskAlertsEnabled = true)
        }
        compose.onNodeWithText("可用").assertExists()
        compose.onNodeWithText("允许通知").assertDoesNotExist()
        compose.onNodeWithText("打开通知设置").assertDoesNotExist()
        compose.runOnIdle { probe.value = probe.value.copy(taskAlertsEnabled = null) }
        compose.onNodeWithText("可用").assertDoesNotExist()
        compose.onNodeWithText("正在检查设备能力").assertExists()
    }

    @Test fun skippedPermissionReopensFromSummary() {
        compose.setContent { DshTheme { PermissionSetupFlow(onFinished = {}, onBack = {}) } }
        compose.onNodeWithTag("permissionFeature_NOTIFICATION_READ").performScrollTo().performClick()
        compose.onNodeWithText("逐项开启").performScrollTo().performClick()
        compose.onNodeWithText("跳过这一项").performScrollTo().performClick()
        compose.onNodeWithTag("permissionSummary_NOTIFICATION_READ").performScrollTo().performClick()
        compose.onNodeWithTag("permissionSetupStatus").assertExists()
    }

    @Test fun retryAllRevisitsSkippedPermissions() {
        compose.setContent { DshTheme { PermissionSetupFlow(onFinished = {}, onBack = {}) } }
        compose.onNodeWithTag("permissionFeature_NOTIFICATION_READ").performScrollTo().performClick()
        compose.onNodeWithText("逐项开启").performScrollTo().performClick()
        compose.onNodeWithText("跳过这一项").performScrollTo().performClick()
        compose.onNodeWithText("继续处理未完成项目").performScrollTo().performClick()
        compose.onNodeWithTag("permissionSetupStatus").assertExists()
    }

    @Test fun firstLaunchCanSkipWithoutOpeningSystemSettings() {
        var finished = 0
        compose.setContent {
            DshTheme { PermissionSetupFlow(onFinished = { finished++ }, onBack = {}) }
        }
        compose.onNodeWithTag("permissionSetupFlow").assertExists()
        compose.onNodeWithText("稍后再说").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, finished) }
    }

    @Test fun selectedPermissionHasExplicitSkipAndAnIncompleteSummary() {
        var finished = 0
        compose.setContent {
            DshTheme { PermissionSetupFlow(onFinished = { finished++ }, onBack = {}) }
        }
        compose.onNodeWithTag("permissionFeature_NOTIFICATION_READ").performScrollTo().performClick()
        compose.onNodeWithText("逐项开启").performScrollTo().performClick()
        compose.onNodeWithTag("permissionSetupStatus").assertExists()
        compose.onNodeWithText("跳过这一项").performScrollTo().performClick()
        compose.onNodeWithText("权限设置结果").assertExists()
        compose.onNodeWithText("完成").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, finished) }
    }
}
