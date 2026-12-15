package com.labteto.dshmobile.ui.screens.tools

import com.labteto.dshmobile.uicontract.UiMcpServerSnapshot
import com.labteto.dshmobile.uicontract.UiSkillRequirement
import com.labteto.dshmobile.uicontract.UiToolConnection
import com.labteto.dshmobile.uicontract.UiToolRegistration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionMarketplaceSemanticsTest {
    @Test fun anUncheckedRegistrationDoesNotProveToolsWereDiscoveredOrThatHealthPassed() {
        val status = connectorMarketState(UiToolRegistration.REGISTERED, UiToolConnection.HEALTH_UNCHECKED)
        assertTrue(status.label.contains("待验证"))
        assertTrue(!status.label.contains("已连接"))
        assertTrue(!status.advice.contains("已发现"))
    }

    @Test fun validHttpsMcpEndpointStillSupportsExplicitAuthorization() {
        assertEquals("https://api.githubcopilot.com/mcp/", skillMcpHttpsEndpoint(
            UiSkillRequirement("mcp", "github", transport = "http", url = "https://api.githubcopilot.com/mcp/")))
    }

    @Test fun insecureOrLocalEndpointsCannotBePrefilled() {
        assertEquals(null, skillMcpHttpsEndpoint(UiSkillRequirement("mcp", "unsafe",
            transport = "http", url = "http://localhost:8080/")))
        assertEquals(null, skillMcpHttpsEndpoint(UiSkillRequirement("mcp", "unsafe",
            transport = "stdio", url = "https://example.com/")))
    }

    @Test fun missingDependencyRemainsVisibleAfterInstallation() {
        assertEquals(ExtensionMarketStatus.NEEDS_SETUP, installedSkillMarketState(true, null,
            skillDependencyPlan(
                listOf(UiSkillRequirement("mcp", "github", registered = false)), emptyList(), true,
            )).status)
    }

    @Test fun installedAndConnectedAreDistinctFromRunAuthorization() {
        val state = installedSkillMarketState(true, null, emptyList())
        assertEquals(ExtensionMarketStatus.INSTALLED, state.status)
        assertTrue(state.advice.contains("授权"))
        assertEquals(ExtensionMarketStatus.REGISTERED,
            connectorMarketState(UiToolRegistration.REGISTERED, UiToolConnection.HEALTH_UNCHECKED).status)
    }

    private val absent = UiSkillRequirement("mcp", "alpha", url = "https://alpha.example.com/mcp")
    private val known = UiSkillRequirement("mcp", "beta", url = "https://beta.example.com/mcp")
    private val server = UiMcpServerSnapshot("beta", "http", requireNotNull(known.url), emptyList())

    @Test fun mixedDependenciesUseOneNamedActionInDeclarationOrder() {
        val calls = mutableListOf<String>()
        fun invokeFirst(requirements: List<UiSkillRequirement>): String {
            val plan = skillDependencyPlan(requirements, listOf(server), true)
            val action = plan.firstNotNullOf { it.action }
            action.perform(
                connect = { id, endpoint -> calls += "login:$id:$endpoint" },
                inspect = { calls += "inspect:${it.id}" },
                review = { calls += "review" },
            )
            return action.label
        }
        assertEquals("连接并授权 · alpha", invokeFirst(listOf(absent, known)))
        assertEquals("检查连接 · beta", invokeFirst(listOf(known, absent)))
        assertEquals("查看待处理依赖", invokeFirst(listOf(UiSkillRequirement("env", "required"), absent)))
        assertEquals(listOf("login:alpha:${absent.url}", "inspect:beta", "review"), calls)
    }

    @Test fun ambiguousTargetsCannotBorrowRegistrationOrAuthorizeAnotherService() {
        val stale = known.copy(registered = true)
        val changed = server.copy(target = "https://other.example.com/mcp", tools = listOf("read"))
        val tenant = stale.copy(url = "${known.url}?tenant=private")
        val sameId = absent.copy(url = "https://second.example.com/mcp")
        fun review(requirements: List<UiSkillRequirement>, services: List<UiMcpServerSnapshot>) {
            val step = skillDependencyPlan(requirements, services, true).single()
            assertTrue(step.action is DependencyAction.Review)
            assertTrue(!requireNotNull(step.action).label.contains("private"))
            assertEquals(ExtensionMarketStatus.NEEDS_SETUP, installedSkillMarketState(true, null, listOf(step)).status)
        }
        review(listOf(stale), listOf(changed))
        review(listOf(tenant), listOf(server.copy(tools = listOf("read"))))
        review(listOf(absent, sameId), emptyList())
        review(listOf(known), listOf(server, changed))
        review(listOf(absent.copy(url = "http://127.0.0.1")), emptyList())
        val single = skillDependencyPlan(listOf(absent, absent), emptyList(), true).single()
        assertTrue(single.action is DependencyAction.Connect)
        assertTrue(skillDependencyPlan(listOf(absent), emptyList(), false).single().action is DependencyAction.Review)
    }

    @Test fun registrationHasNoHealthOrToolGrantAndCannotFollowATargetSwap() {
        val discovered = server.copy(tools = listOf("read"))
        val dependency = skillDependencyPlan(listOf(known.copy(registered = true)), listOf(discovered), true).single()
        assertEquals(null, dependency.action)
        assertEquals("已登记 · 待验证", dependency.label)
        assertEquals(discovered, server.resolveIn(listOf(discovered)))
        assertEquals(null, server.resolveIn(listOf(server.copy(transport = "stdio"))))
        assertEquals(null, server.resolveIn(listOf(server.copy(target = "https://other.example.com/mcp"))))
        assertEquals(null, server.resolveIn(emptyList()))
        assertEquals(null, server.resolveIn(listOf(server, discovered)))
    }

    @Test fun defaultAddedIncludesOwnedKindsAndOmitsUninstalledOptions() {
        assertTrue(marketplaceTabAllows(true, true, false, false, false))
        assertTrue(marketplaceTabAllows(true, false, true, false, false))
        assertTrue(marketplaceTabAllows(true, false, false, true, false))
        assertTrue(marketplaceTabAllows(true, false, false, false, true))
        assertTrue(!marketplaceTabAllows(true, false, false, false, false))
    }

    @Test fun discoverShowsOnlyUnownedEntriesByDefault() {
        assertTrue(marketplaceTabAllows(false, false, false, false, false))
        assertTrue(!marketplaceTabAllows(false, true, false, false, false))
        assertTrue(!marketplaceTabAllows(false, false, true, false, false))
        assertTrue(!marketplaceTabAllows(false, false, false, true, false))
        assertTrue(!marketplaceTabAllows(false, false, false, false, true))
    }
}
