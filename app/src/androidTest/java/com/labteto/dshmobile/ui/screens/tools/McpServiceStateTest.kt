package com.labteto.dshmobile.ui.screens.tools

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.assertCountEquals
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.audit.captureUiAudit
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet
import com.labteto.dshmobile.ui.theme.DshTheme
import com.labteto.dshmobile.uicontract.UiMcpServerSnapshot
import com.labteto.dshmobile.uicontract.UiSkillRequirement
import com.labteto.dshmobile.uicontract.UiSkillSnapshot
import com.labteto.dshmobile.uicontract.UiToolConnection
import com.labteto.dshmobile.uicontract.UiToolRegistration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class McpServiceStateTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val absent = UiSkillRequirement("mcp", "alpha", "资料服务", url = "https://alpha.example.com/mcp")
    private val known = UiSkillRequirement("mcp", "beta", "检索服务", url = "https://beta.example.com/mcp")
    private val service = UiMcpServerSnapshot("beta", "http", requireNotNull(known.url), emptyList())

    @Test fun registrationAndToolCountsNeverImplyHealth() {
        var snapshot by mutableStateOf(service)
        compose.setContent {
            DshTheme {
                PluginInventoryBrowser(
                    localIds = emptyList(), connectedServices = listOf(snapshot),
                    onBack = {}, onManageConnections = {}, onReturnToChat = {},
                )
            }
        }
        val status = compose.onNodeWithTag("plugin-inventory-status-service:beta", useUnmergedTree = true)
        val detail = compose.onNodeWithTag("plugin-inventory-detail-service:beta", useUnmergedTree = true)
        status.assertIsDisplayed().assertTextEquals("已登记 · 待验证")
        detail.assertTextEquals("HTTP · 0 项工具")
        compose.runOnIdle { snapshot = snapshot.copy(tools = listOf("read", "list")) }
        status.assertTextEquals("已登记 · 待验证")
        detail.assertTextEquals("HTTP · 2 项工具")
        compose.onNodeWithText("已连接", substring = true).assertDoesNotExist()
        compose.runOnIdle { snapshot = snapshot.copy(connection = UiToolConnection.RECONNECTING) }
        status.assertTextEquals("连接中")
        compose.runOnIdle { snapshot = snapshot.copy(registration = UiToolRegistration.FAILED) }
        status.assertTextEquals("连接异常")
        compose.onNodeWithText("已连接", substring = true).assertDoesNotExist()
    }

    @Test fun mixedDependenciesRouteOnlyTheNamedFirstTarget() {
        val other = service.copy(id = "other", target = "https://other.example.com/mcp", tools = listOf("read"))
        var servers by mutableStateOf(listOf(other, service))
        var declarations by mutableStateOf(listOf(absent, known, absent))
        var focused by mutableStateOf<UiMcpServerSnapshot?>(null)
        val opens = mutableListOf<UiMcpServerSnapshot?>()
        val authorizations = mutableListOf<Pair<String, String>>()
        compose.setContent {
            DshTheme {
                PluginInventoryBrowser(
                    localIds = emptyList(), connectedServices = servers,
                    skills = listOf(UiSkillSnapshot("report", "资料汇总", true, requirements = declarations)),
                    onBack = {}, onReturnToChat = {},
                    onManageConnections = { target -> opens += target; focused = target },
                    onConnectSkillMcp = { id, url -> authorizations += id to url },
                )
                focused?.let { original ->
                    SyResponsiveSheet(
                        title = "外部工具服务", onDismiss = { focused = null }, scrollable = true,
                    ) {
                        McpServiceInventory(servers, original, busy = false, onDisconnect = { error("unexpected disconnect") })
                    }
                }
            }
        }
        val skill = compose.onNodeWithTag("plugin-inventory-card-skill:report")
        skill.performClick()
        compose.onNodeWithTag("skill-dependency-summary").performClick()
        compose.onAllNodesWithText("连接并授权 · alpha").assertCountEquals(1)
        val primary = compose.onNodeWithTag("plugin-detail-primary-action")
        primary.assertIsDisplayed().assertTextEquals("连接并授权 · alpha")
        captureUiAudit(
            compose, "warm-mcp-mixed", visibleTarget = compose.onNodeWithTag("plugin-detail-primary-action"),
        )
        val click = requireNotNull(primary.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
        compose.runOnIdle { click(); click() }
        compose.runOnIdle {
            assertEquals(listOf("alpha" to requireNotNull(absent.url)), authorizations)
            assertTrue(opens.isEmpty())
            declarations = listOf(known, absent)
        }
        skill.performClick()
        primary.assertTextEquals("检查连接 · beta").performClick()
        compose.onNodeWithTag("mcp-service-name").assertIsDisplayed().assertTextEquals("当前服务：beta")
        compose.onNodeWithText("已登记 · 待验证 · HTTP · 0 项工具").assertIsDisplayed()
        compose.onNodeWithText("https://", substring = true).assertDoesNotExist()
        compose.onNodeWithText("已登记 · 待验证 · HTTP · 1 项工具").assertDoesNotExist()
        captureUiAudit(
            compose, "warm-mcp-target", visibleTarget = compose.onNodeWithTag("mcp-service-name"),
        )
        compose.runOnIdle {
            assertEquals(listOf(service), opens)
            assertEquals(1, authorizations.size)
            servers = listOf(other, service.copy(target = "https://other.example.com/mcp"))
        }
        compose.onNodeWithText(context.getString(R.string.mcp_inventory_changed)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.tools_disconnect)).assertDoesNotExist()
    }

    @Test fun delayedConsentCannotSurviveFailedReadsOrAReusedServiceId() {
        var state by mutableStateOf(ToolsUiState(servers = listOf(service)))
        val replies = mutableListOf<() -> Unit>()
        val calls = mutableListOf<String>()
        compose.setContent {
            DshTheme {
                McpCredentialButton(
                    McpCredentialAction.REVOKE, service.id, service.target, state,
                    permissionPending = false,
                    withNetworkPermission = { _, reply -> replies += reply },
                    onRevoke = { id, _ -> calls += id },
                    onClear = { calls += "clear" },
                )
            }
        }
        val revoke = compose.onNodeWithText("撤销授权")
        val confirm = compose.onNodeWithText("确认撤销")
        revoke.performClick()
        confirm.assertIsDisplayed()
        compose.runOnIdle { state = state.copy(loadFailed = true) }
        confirm.assertDoesNotExist()
        revoke.assertIsNotEnabled()
        compose.runOnIdle {
            assertTrue(replies.isEmpty())
            state = state.copy(loadFailed = false)
        }
        revoke.performClick()
        confirm.performClick()
        val old = compose.runOnIdle {
            state = state.copy(servers = listOf(service.copy(target = "https://other.example.com/mcp")))
            replies.single()
        }
        compose.waitForIdle()
        compose.runOnIdle { state = state.copy(servers = listOf(service)) }
        compose.waitForIdle()
        compose.runOnIdle { old(); old(); assertTrue(calls.isEmpty()) }
        revoke.performClick()
        confirm.performClick()
        compose.runOnIdle {
            assertEquals(2, replies.size)
            replies.last().invoke()
            replies.last().invoke()
            assertEquals(listOf(service.id), calls)
        }
    }

    @Test fun replacedRegistrationAndAmbiguousDeclarationsCannotRetargetActions() {
        val attempts = mutableListOf<String>()
        var services by mutableStateOf(listOf(service))
        compose.setContent {
            DshTheme {
                PluginInventoryBrowser(
                    localIds = emptyList(), connectedServices = services,
                    skills = listOf(
                        UiSkillSnapshot(
                            "conflict", "待核对", true,
                            requirements = listOf(absent, absent.copy(url = "https://other.example.com/mcp")),
                        ),
                    ),
                    onBack = {}, onReturnToChat = {},
                    onManageConnections = { attempts += "manage" },
                    onConnectSkillMcp = { _, _ -> attempts += "oauth" },
                )
            }
        }
        compose.onNodeWithTag("plugin-inventory-card-service:beta").performScrollTo().performClick()
        val action = compose.onNodeWithTag("plugin-detail-primary-action")
        action.assertTextEquals("管理连接 · beta")
        compose.runOnIdle { services = listOf(service.copy(target = "https://other.example.com/mcp")) }
        action.assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.mcp_inventory_changed)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.common_back)).performClick()
        compose.onNodeWithTag("plugin-inventory-card-skill:conflict").performClick()
        action.assertTextEquals("核对依赖 · alpha").performClick()
        compose.onNodeWithText("同名服务的目标不唯一", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("连接并授权", substring = true).assertDoesNotExist()
        compose.runOnIdle { assertTrue(attempts.isEmpty()) }
    }
}
