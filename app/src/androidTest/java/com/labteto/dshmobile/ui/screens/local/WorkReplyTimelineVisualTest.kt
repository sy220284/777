package com.labteto.dshmobile.ui.screens.local

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.labteto.dshmobile.R
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.local.LocalUsageMode
import com.labteto.dshmobile.local.interaction.LocalQuestion
import com.labteto.dshmobile.local.presentation.LocalConversationSurfaceState
import com.labteto.dshmobile.local.presentation.LocalToolActivityUiItem
import com.labteto.dshmobile.local.presentation.LocalToolUiPhase
import com.labteto.dshmobile.local.session.LocalHarnessMessage
import com.labteto.dshmobile.ui.components.LocalFileOpener
import com.labteto.dshmobile.ui.components.MarkdownText
import com.labteto.dshmobile.ui.theme.DshTheme
import com.labteto.dshmobile.ui.theme.LocalWallpaperReadingFill
import com.labteto.dshmobile.ui.theme.ThemePreference
import com.labteto.dshmobile.ui.theme.controlsAtEmphasis
import com.labteto.dshmobile.ui.theme.resolveV6ThemePalette
import com.labteto.dshmobile.ui.theme.wallpaperReadingPlan
import com.shenyan.designsystem.foundation.LocalSyColors
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.trailColors
import com.shenyan.designsystem.foundation.syInkContrastRatio
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class WorkReplyTimelineVisualTest {
    @Test fun waitingForNextModelStepRemainsVisibleAfterToolProgress() {
        compose.setContent { DshTheme { LocalStreamingWorkPreview(
            sessionId = "work",
            streamingState = kotlinx.coroutines.flow.MutableStateFlow(
                com.labteto.dshmobile.local.model.LocalHarnessStreamingState()),
        ) } }
        compose.onNodeWithText("正在准备下一步…").assertIsDisplayed()
    }
    @get:Rule val compose = createComposeRule()

    private val result = LocalHarnessMessage("result", "tool", "文件内容已读取：发现两处配置差异。",
        "mcp__github__fetch_file", 2L, toolCallId = "read-1", toolIsError = false)

    @Composable private fun Timeline() {
        Column(Modifier.width(320.dp).background(LocalSyColors.current.canvas).padding(16.dp)) {
            WorkTimelineStepRow(LocalHarnessMessage("note", "progress",
                "## 核查结果\n\n已找到 **两处配置差异**，正在继续验证。\n\n- 保留现有文件\n- 核对修改内容",
                createdAt = 1L))
            WorkTimelineStepRow(result)
            WorkTimelineStepRow(result.copy(id = "failed", toolCallId = "failed-1",
                toolName = "bash", toolIsError = true, toolErrorCode = "NETWORK_ERROR"))
            WorkTimelineStepRow(result.copy(id = "unknown", toolCallId = "unknown-1",
                toolName = "write", toolIsError = true, toolErrorCode = "TOOL_OUTCOME_UNKNOWN"))
            WorkPendingToolRow(LocalToolActivityUiItem("pending", "mcp__github__get_pr_info", LocalToolUiPhase.RUNNING))
        }
    }

    @Test fun narrowTimelineKeepsMarkdownStatusAndOnDemandDetails() {
        compose.setContent { DshTheme(preference = ThemePreference.LIGHT) { Timeline() } }
        compose.onNodeWithText("核查结果").assertIsDisplayed()
        compose.onNodeWithText("## 核查结果", substring = true).assertDoesNotExist()
        compose.onNodeWithText("已返回").assertIsDisplayed()
        compose.onNodeWithText(result.content).assertDoesNotExist()
        saveScreenshot("light-320dp")
        compose.onNodeWithTag("work-tool:read-1").performClick()
        compose.onNodeWithText(result.content).assertIsDisplayed()
        compose.onNodeWithText("关闭").performClick()
        compose.onNodeWithText(result.content).assertDoesNotExist()
    }

    @Test fun commandToolShowsNaturalActionWithReceiptAvailable() {
        val activity = LocalToolActivityUiItem(
            "check-curl", "bash", LocalToolUiPhase.COMPLETED,
            argumentsPreview = """{"command":"command -v curl"}""",
        )
        val command = result.copy(id = "check-curl", toolCallId = "check-curl",
            toolName = "bash", content = "curl 可用")
        compose.setContent {
            DshTheme(preference = ThemePreference.LIGHT) {
                Column(Modifier.width(320.dp)) {
                    WorkTimelineStepRow(command, activity = activity)
                }
            }
        }
        compose.onNodeWithText("检查 curl 是否可用").assertIsDisplayed()
        compose.onNodeWithText("执行命令").assertDoesNotExist()
        compose.onNodeWithTag("work-tool:check-curl").performClick()
        compose.onNodeWithText("curl 可用").assertIsDisplayed()
    }

    @Test fun chatStyleTimelineSeparatesNarrationAndSemanticActions() {
        val search = LocalToolActivityUiItem(
            "find-skill", "mcp__GitHub__search", LocalToolUiPhase.COMPLETED,
            argumentsPreview = """{"query":"aesthetic-ui design skills"}""",
        )
        val change = LocalToolActivityUiItem(
            "edit-ui", "mcp__GitHub__update_file", LocalToolUiPhase.RUNNING,
            argumentsPreview = """{"path":"app/src/ui/screens/Message.kt"}""",
        )
        compose.setContent {
            DshTheme(preference = ThemePreference.LIGHT) {
                Column(Modifier.width(320.dp)
                    .background(LocalSyColors.current.canvas).padding(16.dp)) {
                    WorkTimelineStepRow(LocalHarnessMessage(
                        "intro", "progress", "我先核对现有界面与设计规范。", createdAt = 1L))
                    WorkTimelineStepRow(LocalHarnessMessage(
                        "authored", "progress", "检索技能配置与仓库测试文件", createdAt = 1L))
                    WorkTimelineStepRow(LocalHarnessMessage("step1", "tool", "搜索完成",
                        "mcp__GitHub__search", createdAt = 2L,
                        toolCallId = "find-skill", toolIsError = false), activity = search)
                    WorkTimelineStepRow(LocalHarnessMessage(
                        "detail", "progress", "## 核查结果\n\n已经定位需要调整的步骤区域。",
                        createdAt = 3L))
                    WorkPendingToolRow(change)
                }
            }
        }
        compose.onNodeWithText("检索视觉与 UI 设计技能").assertIsDisplayed()
        compose.onNodeWithText("检索技能配置与仓库测试文件").assertIsDisplayed()
        compose.onNodeWithText("修改界面代码", substring = true).assertIsDisplayed()
        compose.onNodeWithText("核查结果").assertIsDisplayed()
        compose.onNodeWithText("mcp__GitHub__search", substring = true).assertDoesNotExist()
        saveScreenshot("chat-style-semantic-work-320dp")
    }

    @Test fun groupedActionsShowOneReadableRowWithEveryOriginalReceiptInDetails() {
        val first = result.copy(id = "scan-1", toolCallId = "scan-1", content = "读取配置 A")
        val second = result.copy(id = "scan-2", toolCallId = "scan-2", content = "读取配置 B")
        val third = result.copy(id = "scan-3", toolCallId = "scan-3", content = "比对完成")
        compose.setContent {
            DshTheme(preference = ThemePreference.LIGHT) {
                Column(Modifier.width(320.dp)) {
                    WorkTimelineStepRow(first, repeatCount = 3, groupedMessages = listOf(second, third),
                        operationGroup = true)
                }
            }
        }
        compose.onNodeWithText("已完成 3 项", substring = true).assertIsDisplayed()
        compose.onNodeWithText("读取配置 B").assertDoesNotExist()
        compose.onNodeWithTag("work-tool:scan-1").performClick()
        compose.onNodeWithText("读取配置 A").assertIsDisplayed()
        compose.onNodeWithText("读取配置 B").assertIsDisplayed()
        compose.onNodeWithText("比对完成").assertIsDisplayed()
    }

    @Test fun darkLargeTextKeepsFailureAndRunningStatusReadable() {
        compose.setContent { DshTheme(preference = ThemePreference.SYSTEM, textScale = 1.3f) { Timeline() } }
        compose.onNodeWithText("结果待确认").assertIsDisplayed()
        compose.onNodeWithText("执行中").assertIsDisplayed()
        saveScreenshot("dark-320dp-large-text")
    }

    @Test fun artifactReadFailureClearlyExplainsRestorationWithoutHidingOldResults() {
        compose.setContent {
            DshTheme {
                WorkToolStatusNotice("成果文件状态读取失败，正在尝试恢复；已保存的成果列表仍可查看")
            }
        }
        compose.onNodeWithText("成果文件状态读取失败，正在尝试恢复；已保存的成果列表仍可查看")
            .assertIsDisplayed()
    }

    @Test fun statusFailureExplainsAutomaticRecoveryWithoutManualAction() {
        compose.setContent { DshTheme { WorkToolStatusNotice() } }
        compose.onNodeWithText("工具状态同步暂不可用，正在自动恢复；已保存的回复仍可查看").assertIsDisplayed()
        compose.onNodeWithText("重试状态读取").assertDoesNotExist()
    }

    private fun saveScreenshot(name: String) {
        val directory = File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), "work-timeline-review")
        check(directory.exists() || directory.mkdirs())
        File(directory, "$name.png").outputStream().use {
            check(compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    @Test fun approvalBandProtectsTheExpandedScopeAndLeavesRevokeReachable() {
        val granted = mutableStateOf(true)
        val dark = ThemePreference.MATTE_BLACK
        val base = resolveV6ThemePalette(dark, null, false).controlsAtEmphasis(.5f)
        val plan = wallpaperReadingPlan(base, hasImage = true, scene = null)
        val trail = trailColors(dark = true)
        val planes = trail.deviceApprovalPlanes()
        compose.setContent {
            DshTheme(preference = dark, backgroundAdaptiveContrast = false) {
                CompositionLocalProvider(
                    LocalWallpaperReadingFill provides plan.fill,
                    LocalSyColors provides plan.palette,
                    LocalTrailColors provides trail,
                ) {
                    ConversationPage(
                        modifier = Modifier.size(320.dp, 480.dp).background(Color.White),
                        state = LocalConversationSurfaceState(
                            loading = false, configured = true, sessionId = "approval",
                            usageMode = LocalUsageMode.WORK, deviceApprovalLease = granted.value,
                        ),
                        onRevoke = { granted.value = false }, onOpenQueue = null,
                        header = {}, transcript = {}, notices = {}, composer = {},
                    )
                }
            }
        }
        // Sample the empty start padding, not a glyph or the disclosure's pressed state.
        fun verifyBackdrop(tag: String, ink: Color) {
            val pixels = compose.onNodeWithTag(tag).assertIsDisplayed().captureToImage().toPixelMap()
            val contrast = syInkContrastRatio(ink, pixels[2, pixels.height / 2])
            assertTrue("$tag contrast: $contrast", contrast >= 4.5f)
        }
        verifyBackdrop("conversation-approval-toggle", planes.actionInk)
        compose.onNodeWithTag("conversation-approval-toggle").performClick()
        verifyBackdrop("conversation-approval-scope", planes.scopeInk)
        compose.onNodeWithTag("conversation-revoke").assertIsDisplayed().assertWidthIsAtLeast(48.dp).performClick()
        compose.onNodeWithTag("conversation-approval-scope").assertDoesNotExist()
        compose.onNodeWithTag("conversation-revoke").assertDoesNotExist()
    }

    @Test fun longPlanOpensAtItsTitleAndBothDecisionsStayReachableAt320Dp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val decisions = mutableListOf<String>()
        val review = requireNotNull(localPlanReviewOf(LocalQuestion(
            callId = "plan", requestId = "review-7",
            question = "Harness 已完成计划，是否批准并进入执行模式？\n\n" +
                (1..24).joinToString("\n\n") { "步骤 $it：检查原始资料，记录需要核实的内容。" },
            options = listOf("批准并进入执行模式", "继续规划", "重新生成方案"),
        )))
        val frame = LocalTranscriptFrame(reviewRequestId = "review-7")
        val key = frame.tailKey("session", "history")
        compose.setContent {
            DshTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                    val list = rememberLazyListState()
                    LocalTranscriptInitialPositioner(
                        "session", frame.lastIndex(72), key, true,
                        onPosition = { index -> list.positionConversationTail(index, frame.reviewRequestId != null) },
                        onReady = {},
                    )
                    LazyColumn(modifier = Modifier.size(320.dp, 340.dp), state = list) {
                        items(72) { androidx.compose.material3.Text("历史内容 $it", Modifier.height(48.dp)) }
                        item(key = key) {
                            LocalPlanReviewCard(
                                review, busy = false, onApprove = { decisions += review.approve },
                                onDecline = { decisions += requireNotNull(review.decline) },
                                onRegenerate = { decisions += review.regenerate },
                            )
                        }
                    }
                }
            }
        }
        compose.onNodeWithText(context.getString(R.string.plan_review_title)).assertIsDisplayed()
        compose.onNodeWithText("等待你确认").assertIsDisplayed()
        compose.onNodeWithContentDescription(context.getString(R.string.local_plan_review_copy)).assertIsDisplayed()
        assertEquals("退回继续规划", context.getString(R.string.local_plan_review_decline))
        compose.onNodeWithText("退回继续规划")
            .performScrollTo().assertIsDisplayed().assertWidthIsAtLeast(48.dp).performClick()
        compose.onNodeWithContentDescription(context.getString(R.string.local_plan_review_regenerate))
            .performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText(context.getString(R.string.local_plan_review_confirm))
            .performScrollTo().assertIsDisplayed().assertWidthIsAtLeast(48.dp).performClick()
        compose.runOnIdle { assertEquals(listOf("继续规划", "重新生成方案", "批准并进入执行模式"), decisions) }
    }

    @Test fun waitingForUserDoesNotAnnounceAnIndeterminateOperation() {
        compose.setContent {
            DshTheme {
                LocalStreamingWorkPreview(
                    sessionId = "waiting", waitingForUser = true,
                    streamingState = kotlinx.coroutines.flow.MutableStateFlow(
                        com.labteto.dshmobile.local.model.LocalHarnessStreamingState()),
                )
            }
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        compose.onNodeWithText(context.getString(R.string.local_work_waiting_for_user)).assertIsDisplayed()
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(
            androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo,
        )).assertCountEquals(0)
    }

    @Test fun markdownOffersHeadingAndIndividualLinkWithoutMakingPlainProseClickable() {
        val opened = mutableListOf<String>()
        compose.setContent {
            DshTheme {
                CompositionLocalProvider(
                    LocalFileOpener provides { path -> opened += path },
                    LocalDensity provides Density(LocalDensity.current.density, 2f),
                ) {
                    MarkdownText(
                        "## 核查结果\n\n普通段落\n\n[查看资料](report.md#part) 和 [说明](custom:opaque)",
                        modifier = Modifier.width(320.dp),
                    )
                }
            }
        }
        compose.onNodeWithText("核查结果").assert(SemanticsMatcher.keyIsDefined(
            androidx.compose.ui.semantics.SemanticsProperties.Heading,
        ))
        compose.onNodeWithText("普通段落").assertHasNoClickAction()
        compose.onNodeWithText("查看资料 和 说明").performFirstLinkClick()
        compose.runOnIdle { org.junit.Assert.assertEquals(listOf("report.md"), opened) }
    }

    @Test fun historicalReplyKeepsImageCreationInOverflowUsingOnlyTheVisibleAnswer() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val created = mutableListOf<String>()
        compose.setContent {
            DshTheme {
                LocalMessageRow(
                    message = LocalHarnessMessage("historical", "assistant", "旧投影", createdAt = 1L,
                        blocks = listOf(com.labteto.dshmobile.local.session.LocalMessageBlock.Text(
                            "<think>不显示</think>## 公开标题\n\n正文",
                        ))),
                    canEdit = false, canRegenerate = false, onEdit = {}, onRegenerate = { false },
                    onCreateMedia = { source, kind -> created += "${kind.name}:${source.content}" },
                    showCreationShortcut = false,
                )
            }
        }
        compose.onNodeWithTag("messageActionSurface:historical").assertHasNoClickAction()
        compose.onNodeWithText("公开标题").assert(SemanticsMatcher.keyIsDefined(
            androidx.compose.ui.semantics.SemanticsProperties.Heading,
        ))
        compose.onNodeWithTag("messageCreate:historical").assertDoesNotExist()
        compose.onNodeWithContentDescription(context.getString(R.string.chat_copy_answer)).assertIsDisplayed()
        compose.onNodeWithContentDescription(context.getString(R.string.fluid_message_actions)).performClick()
        compose.onNodeWithText(context.getString(R.string.fluid_message_media_image)).performClick()
        compose.runOnIdle { org.junit.Assert.assertEquals(listOf("IMAGE:## 公开标题\n\n正文"), created) }
    }
}
