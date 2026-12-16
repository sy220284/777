package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.labteto.dshmobile.local.work.LocalAgentTeamMemberUiState
import com.labteto.dshmobile.local.work.LocalAgentTeamTaskUiState
import com.labteto.dshmobile.local.work.LocalAgentTeamUiState
import com.labteto.dshmobile.local.work.LocalAgentChildUiState
import com.labteto.dshmobile.uicontract.UiCommandReceipt
import com.labteto.dshmobile.uicontract.UiCommandRejection
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import com.labteto.dshmobile.uicontract.UiWorkTeamResult
import com.labteto.dshmobile.uicontract.WorkTeamUiCommand
import com.labteto.dshmobile.uicontract.UiWorkAgentOperation
import com.labteto.dshmobile.ui.audit.captureUiAudit
import com.labteto.dshmobile.ui.theme.DshTheme
import com.labteto.dshmobile.ui.theme.ThemePreference
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LocalAgentTeamUiRegressionTest {
    @get:Rule val compose = createComposeRule()
    private val identity = UiSessionIdentity("session", "activation", 0, null, null)
    private fun output(text: String) = UiWorkTeamResult(UiCommandReceipt.Accepted, text)

    @Test
    fun standaloneChildUsesTheExistingCollaborationSheetAndUnifiedCommand() {
        var lastOperation: UiWorkAgentOperation? = null
        compose.setContent {
            DshTheme {
                LocalAgentTeamSheet(
                    identity = identity,
                    team = LocalAgentTeamUiState(standaloneAgents = listOf(
                        LocalAgentChildUiState("child-1", "检索助手", "running", true, canMessage = true),
                    )),
                    onMemberOutput = { output("") },
                    onSendMemberMessage = { _, _ -> LocalWorkUiActionResult(true, "已发送") },
                    onStopMember = { LocalWorkUiActionResult(true, "已停止") },
                    onStopAll = { LocalWorkUiActionResult(true, "已停止") },
                    onAgentOperation = { _, op, _ ->
                        lastOperation = op
                        LocalWorkUiActionResult(true, "已接纳")
                    },
                    onLeadFollowup = {}, onDismiss = {},
                )
            }
        }
        compose.onNodeWithText("1 个独立子智能体").assertIsDisplayed()
        compose.onNodeWithText("检索助手").performScrollTo().performClick()
        compose.onNodeWithText("暂停").performScrollTo().performClick()
        compose.waitUntil(5_000) { lastOperation == UiWorkAgentOperation.INTERRUPT }
        compose.onNodeWithText("让主智能体处理异常…").assertDoesNotExist()
    }

    @Test
    fun dormantStandaloneWithoutPendingInputDoesNotOfferInvalidResume() {
        setSheet(LocalAgentTeamUiState(standaloneAgents = listOf(
            LocalAgentChildUiState("child-2", "资料助手", "dormant", true, pendingMessageCount = 0),
        )))
        compose.onNodeWithText("资料助手").performScrollTo().performClick()
        compose.onNodeWithText("继续").assertDoesNotExist()
        compose.onNodeWithText("发送").assertIsNotEnabled()
    }

    @Test
    fun rebuildingPreservesExpandedMemberUntilASettledRemoval() {
        val initial = LocalAgentTeamUiState(members = listOf(member()))
        val team = mutableStateOf(initial)
        compose.setContent {
            DshTheme {
                LocalAgentTeamSheet(
                    identity = identity,
                    team = team.value, onMemberOutput = { output("") },
                    onSendMemberMessage = { _, _ -> LocalWorkUiActionResult(true, "已投递") },
                    onStopMember = { LocalWorkUiActionResult(true, "已停止") },
                    onStopAll = { LocalWorkUiActionResult(true, "已停止") },
                    onAgentOperation = { _, _, _ -> LocalWorkUiActionResult(true, "已执行") },
                    onLeadFollowup = {}, onDismiss = {},
                )
            }
        }
        compose.onNodeWithText("核验助手").performScrollTo().performClick()
        compose.onNodeWithText("给助手发消息…").assertExists()
        compose.runOnIdle { team.value = LocalAgentTeamUiState(rebuilding = true) }
        compose.waitForIdle()
        compose.runOnIdle { team.value = initial }
        compose.onNodeWithText("给助手发消息…").assertExists()
        compose.runOnIdle { team.value = LocalAgentTeamUiState() }
        compose.waitForIdle()
        compose.runOnIdle { team.value = initial }
        compose.onNodeWithText("给助手发消息…").assertDoesNotExist()
    }

    @Test
    fun rebuildingStatusDoesNotPretendToRecruitMembers() {
        compose.setContent {
            DshTheme {
                LocalAgentTeamStatusBar(LocalAgentTeamUiState(rebuilding = true), false, {})
            }
        }
        compose.onNodeWithText("正在恢复团队状态").assertExists()
        compose.onNodeWithText("正在匹配人员中").assertDoesNotExist()
    }

    @Test
    fun dismissedTeamCardIsNotRenderedInChat() {
        compose.setContent {
            DshTheme {
                LocalAgentTeamStatusBar(
                    team = LocalAgentTeamUiState(members = listOf(member())),
                    launchPending = false,
                    onClick = {},
                    dismissed = true,
                )
            }
        }
        compose.onNodeWithTag("trail-team-status").assertDoesNotExist()
    }

    @Test
    fun reviewedTeamSheetCanCollapseWithoutStoppingTheTeam() {
        var collapseCount = 0
        compose.setContent {
            DshTheme {
                LocalAgentTeamSheet(
                    identity = identity,
                    team = LocalAgentTeamUiState(members = listOf(member())),
                    onMemberOutput = { output("") },
                    onSendMemberMessage = { _, _ -> LocalWorkUiActionResult(true, "已发送") },
                    onStopMember = { LocalWorkUiActionResult(true, "已停止") },
                    onStopAll = { LocalWorkUiActionResult(true, "已停止") },
                    onAgentOperation = { _, _, _ -> LocalWorkUiActionResult(true, "已执行") },
                    onLeadFollowup = {},
                    onDismiss = {},
                    onCollapse = { collapseCount++ },
                )
            }
        }
        compose.onNodeWithText("收起并返回会话").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, collapseCount) }
    }

    @Test
    fun inactiveMemberDisablesSendingAndOffersLeadHandoff() {
        var handedToLead: String? = null
        setSheet(
            LocalAgentTeamUiState(members = listOf(member().copy(phase = "disabled", activity = "disabled"))),
            onLeadFollowup = { handedToLead = it },
        )
        compose.onNodeWithText("核验助手").performScrollTo().performClick()
        compose.onAllNodesWithText("已停用")[0].assertExists()
        compose.onNodeWithContentDescription("发送给助手").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("给助手发消息…").assertIsNotEnabled()
        compose.onNodeWithText("让主智能体处理异常…").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("核验助手", handedToLead) }
    }

    @Test
    fun stoppingStatusDoesNotPretendToWaitForWork() {
        compose.setContent {
            DshTheme {
                LocalAgentTeamStatusBar(LocalAgentTeamUiState(members = listOf(member().copy(activity = "stopping"))), false, {})
            }
        }
        compose.onNodeWithText("1 个助手正在停止").assertExists()
        compose.onNodeWithText("等待任务").assertDoesNotExist()
    }

    @Test
    fun memberOutputFailureShowsRetryAndKeepsThePanelAvailable() {
        val attempts = java.util.concurrent.atomic.AtomicInteger()
        setSheet(
            team = LocalAgentTeamUiState(members = listOf(member())),
            readOutput = {
                if (attempts.incrementAndGet() == 1) error("private-path")
                output("恢复后的输出")
            },
        )
        compose.onNodeWithText("核验助手", substring = false).performScrollTo().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("暂时无法读取助手输出，已保留上次成功内容。请重试。")
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("重试").performScrollTo().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("恢复后的输出").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun completedMemberRetriesTypedFailuresWithoutShowingAnErrorAsOutput() {
        val attempts = java.util.concurrent.atomic.AtomicInteger()
        setSheet(
            team = LocalAgentTeamUiState(members = listOf(member())),
            readOutput = { key ->
                assertEquals(TeamOutputKey(identity, "member", "job"), key)
                when (attempts.incrementAndGet()) {
                    1 -> UiWorkTeamResult(UiCommandReceipt.Failed("unavailable"), "not-output")
                    2 -> UiWorkTeamResult(UiCommandReceipt.Rejected(UiCommandRejection.STALE_IDENTITY), "not-output")
                    else -> output("重试成功")
                }
            },
        )
        compose.onNodeWithText("核验助手").performScrollTo().performClick()
        repeat(2) { index ->
            compose.waitUntil(5_000) {
                attempts.get() >= index + 1 && compose.onAllNodesWithText("重试").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("not-output").assertDoesNotExist()
            compose.onNodeWithText("重试").performScrollTo().performClick()
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("重试成功").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("重试").assertDoesNotExist()
    }

    @Test
    fun expandingOutputAndTaskDetailsRevealsHiddenContent() {
        val output = "开头核验证据" + "中间资料".repeat(450) + "末尾结论"
        setSheet(
            LocalAgentTeamUiState(
                members = listOf(member()),
                tasks = listOf(LocalAgentTeamTaskUiState(
                    id = "task", subject = "核查引用", description = "完整任务说明",
                    status = "pending", ownerName = "核验助手", blockedByTitles = listOf("先收集资料"), writeConflict = true,
                )),
            ),
            output = output,
        )
        compose.onNodeWithText("核验助手", substring = false).performScrollTo().performClick()
        compose.onNodeWithText("展开当前输出").performScrollTo().performClick()
        compose.onNodeWithText(output).assertExists()
        compose.onNodeWithText("收起输出").performScrollTo().performClick()
        compose.onNodeWithText(output).assertDoesNotExist()
        compose.onNodeWithText("核查引用").performScrollTo().performClick()
        compose.onNodeWithText("完整任务说明").assertExists()
        compose.onNodeWithText("负责人：核验助手").assertExists()
        compose.onNodeWithText("等待：先收集资料").assertExists()
        compose.onNodeWithText("存在并发写入范围冲突").assertExists()
    }

    @Test
    fun doubleTextSeparatesActualTaskCompletionFromAnUnverifiedMemberResult() {
        val open = mutableStateOf(false)
        val team = LocalAgentTeamUiState(
            members = listOf(member().copy(
                displayName = "跨项目资料核验助手",
                currentTask = "核验项目文件的出处、版本和引用范围",
                hasCurrentTaskResult = true,
            )),
            tasks = listOf(LocalAgentTeamTaskUiState("review", "核验出处", "", "completed")),
        )
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                DshTheme(preference = ThemePreference.MATTE_BLACK) {
                    Box(Modifier.width(320.dp)) {
                        LocalAgentTeamStatusBar(team, false, { open.value = true })
                        if (open.value) {
                            LocalAgentTeamSheet(
                                team, identity, { output("已返回的原始结果") },
                                { _, _ -> LocalWorkUiActionResult(true, "已投递") },
                                { LocalWorkUiActionResult(true, "已停止") },
                                { LocalWorkUiActionResult(true, "已停止") },
                                { _, _, _ -> LocalWorkUiActionResult(true, "已执行") },
                                onLeadFollowup = {}, onDismiss = { open.value = false },
                            )
                        }
                    }
                }
            }
        }
        val status = compose.onNodeWithTag("trail-team-status")
        compose.onNodeWithText("1 位助手的结果待核验").assertIsDisplayed()
        compose.onNodeWithText("所有协作任务已完成").assertDoesNotExist()
        captureUiAudit(compose, "trail-team-summary-dark-large", visibleTarget = status)
        status.assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("已完成 1 / 1").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("跨项目资料核验助手").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("结果待核验").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("给助手发消息…").assertIsNotFocused()
        compose.onNodeWithText("成员权限").performScrollTo().assertIsDisplayed()
        captureUiAudit(compose, "trail-team-member-detail-dark-large",
            visibleTarget = compose.onNodeWithText("成员权限"))
        compose.onNodeWithContentDescription("发送给助手").performScrollTo().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("核验出处").performScrollTo().assertIsDisplayed().assertHasNoClickAction()
        compose.onNodeWithText("收起并返回会话").assertIsDisplayed().performClick()
        compose.onNodeWithTag("trail-team-status").assertIsDisplayed()
    }

    @Test
    fun stopCurrentRunUsesConfirmationAndNeverCallsTheBackendOnDismiss() {
        val stops = java.util.concurrent.atomic.AtomicInteger()
        compose.setContent {
            DshTheme {
                LocalAgentTeamSheet(
                    LocalAgentTeamUiState(members = listOf(member().copy(activity = "running", runtimeActivation = 1))),
                    identity, { output("") },
                    { _, _ -> LocalWorkUiActionResult(true, "已投递") },
                    { LocalWorkUiActionResult(true, "已停止") },
                    { stops.incrementAndGet(); LocalWorkUiActionResult(true, "已停止") },
                    { _, _, _ -> LocalWorkUiActionResult(true, "已执行") },
                    onLeadFollowup = {}, onDismiss = {},
                )
            }
        }
        val entry = compose.onNodeWithTag("trail-team-stop")
        entry.performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithTag("trail-team-stop-cancel").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(0, stops.get()) }
        entry.performScrollTo().performClick()
        compose.onNodeWithTag("trail-team-stop-confirm").performScrollTo().performClick()
        compose.waitUntil(5_000) { stops.get() == 1 }
    }

    @Test
    fun teamStopConfirmationCannotMigrateAcrossSessionsOrJobActivations() {
        val session = mutableStateOf(identity)
        val initial = member().copy(activity = "running", runtimeActivation = 1)
        val team = mutableStateOf(LocalAgentTeamUiState(members = listOf(initial)))
        val calls = java.util.concurrent.CopyOnWriteArrayList<WorkTeamUiCommand.StopTeam>()
        compose.setContent {
            DshTheme {
                LocalAgentTeamSheet(
                    team.value, session.value, { output("") },
                    { _, _ -> LocalWorkUiActionResult(true, "已投递") },
                    { LocalWorkUiActionResult(true, "已停止") },
                    { target -> calls += target; LocalWorkUiActionResult(true, "已停止") },
                    { _, _, _ -> LocalWorkUiActionResult(true, "已执行") },
                    onLeadFollowup = {}, onDismiss = {},
                )
            }
        }
        val entry = compose.onNodeWithTag("trail-team-stop")
        val confirm = compose.onNodeWithTag("trail-team-stop-confirm")
        fun open(): () -> Unit {
            entry.performScrollTo().performClick()
            return compose.captureAttachedClick(confirm.performScrollTo())
        }
        fun noOldAction(old: () -> Unit) {
            confirm.assertDoesNotExist()
            compose.runOnIdle { old(); assertEquals(emptyList<WorkTeamUiCommand.StopTeam>(), calls) }
        }

        val beforeSwitch = open()
        compose.runOnIdle { session.value = UiSessionIdentity("B", "B-activation", 0, null, null) }
        noOldAction(beforeSwitch)
        compose.runOnIdle { session.value = identity.copy(activationId = "A-new-activation") }
        noOldAction(beforeSwitch)

        val beforePeerStarts = open()
        val peer = initial.copy(id = "peer", jobId = "peer-job", activity = "idle", runtimeActivation = null)
        compose.runOnIdle { team.value = team.value.copy(members = listOf(initial, peer)) }
        noOldAction(beforePeerStarts)
        val beforeSecondRun = open()
        compose.runOnIdle { team.value = team.value.copy(members = listOf(initial, peer.copy(activity = "running", runtimeActivation = 1))) }
        noOldAction(beforeSecondRun)
        val beforeReplacement = open()
        val current = initial.copy(runtimeActivation = 2)
        compose.runOnIdle { team.value = LocalAgentTeamUiState(members = listOf(current)) }
        noOldAction(beforeReplacement)
        compose.runOnIdle { team.value = LocalAgentTeamUiState(members = listOf(current.copy(runtimeActivation = 0))) }
        entry.performScrollTo().assertIsNotEnabled()
        compose.runOnIdle { team.value = LocalAgentTeamUiState(members = listOf(current.copy(runtimeActivation = null))) }
        entry.performScrollTo().assertIsNotEnabled()
        compose.runOnIdle { team.value = LocalAgentTeamUiState(members = listOf(current)) }

        val dismissed = open()
        compose.onNodeWithTag("trail-team-stop-cancel").performScrollTo().performClick()
        val upToDate = open()
        compose.runOnIdle { dismissed(); upToDate(); upToDate() }
        compose.waitUntil(5_000) { calls.size == 1 }
        compose.runOnIdle {
            assertEquals(WorkTeamUiCommand.StopTeam(session.value, setOf("job"), mapOf("job" to 2L)), calls.single())
        }
    }

    private fun setSheet(
        team: LocalAgentTeamUiState,
        output: String = "",
        onLeadFollowup: (String) -> Unit = {},
        readOutput: TeamOutputReader = { output(output) },
    ) {
        compose.setContent {
            DshTheme {
                LocalAgentTeamSheet(
                    identity = identity,
                    team = team, onMemberOutput = readOutput,
                    onSendMemberMessage = { _, _ -> LocalWorkUiActionResult(true, "已投递") },
                    onStopMember = { LocalWorkUiActionResult(true, "已停止") },
                    onStopAll = { LocalWorkUiActionResult(true, "已停止") },
                    onAgentOperation = { _, _, _ -> LocalWorkUiActionResult(true, "已执行") },
                    onLeadFollowup = onLeadFollowup, onDismiss = {},
                )
            }
        }
    }

    private fun member() = LocalAgentTeamMemberUiState(
        id = "member", jobId = "job", name = "核验助手", description = "核验资料",
        phase = "active", activity = "completed",
    )
}
