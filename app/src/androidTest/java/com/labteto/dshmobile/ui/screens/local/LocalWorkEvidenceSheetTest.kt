package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.ui.audit.captureUiAudit
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.platform.app.InstrumentationRegistry
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.presentation.LocalArtifactUiItem
import com.labteto.dshmobile.local.presentation.LocalToolActivityUiItem
import com.labteto.dshmobile.local.presentation.LocalToolUiPhase
import com.labteto.dshmobile.local.presentation.LocalWorkHistoryPageUi
import com.labteto.dshmobile.local.presentation.LocalWorkHistoryCursor
import com.labteto.dshmobile.local.presentation.LocalWorkHistoryRecord
import com.labteto.dshmobile.local.presentation.LocalWorkUiState
import com.labteto.dshmobile.local.work.LocalRequirementEvidenceLink
import com.labteto.dshmobile.local.work.LocalTodoItem
import com.labteto.dshmobile.ui.theme.DshTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/** Open the production header and evidence sheet with realistic event projections. */
class LocalWorkEvidenceSheetTest {
    @get:Rule val compose = createComposeRule()

    @Test fun documentsListRemainsReachableFromSessionMenu() {
        var opened = 0
        compose.setContent {
            DshTheme {
                ConversationActionsMenu(
                    pinned = false, onTogglePin = {}, onRename = {}, onDelete = {},
                    onOpenDocuments = { opened++ },
                )
            }
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        compose.onNodeWithContentDescription(context.getString(R.string.local_session_actions)).performClick()
        compose.onNodeWithTag("sy-action:documents")
            .assertTextContains(context.getString(R.string.local_session_documents))
            .assertIsDisplayed().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }

    @Test fun openingHistoryDoesNotStartHistoricalFilePreviews() {
        val previewReads = AtomicInteger(0)
        val artifact = LocalArtifactUiItem(
            reference = "reports/result.md", category = "file", sourceCallId = "write-1",
            asOfSequence = 101L, currentlyAvailable = true, sourceExecutionId = "run-1",
            versionAtCreation = "a".repeat(64), versionNow = "b".repeat(64),
        )
        val actions = actions(
            records = listOf(LocalWorkHistoryRecord(
                sequence = 101L, type = "tool/result", name = "write",
                content = "完成", callId = "write-1", artifacts = listOf(artifact),
            )),
            previewReads = previewReads,
        )
        var selected: WorkspaceFileOrigin? = null
        openFromTitle(actions) { selected = it }
        compose.onNodeWithTag("work_evidence_records").assertExists()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("reports/result.md").fetchSemanticsNodes().isNotEmpty()
        }
        compose.runOnIdle { assertEquals(0, previewReads.get()) }
        val label = InstrumentationRegistry.getInstrumentation().targetContext
            .getString(R.string.media_chat_view_entire_file)
        compose.onNodeWithTag("work_evidence_records").performScrollToNode(hasText(label))
        compose.onNodeWithText(label).performClick()
        compose.runOnIdle {
            assertEquals(WorkspaceFileOrigin("work-1", "reports/result.md", 101L, "write-1",
                "a".repeat(64), sourceExecutionId = "run-1"), selected)
            assertEquals(0, previewReads.get())
        }
    }

    @Test fun linkedRequirementOpensTheLinkVersionEvenWhenTheFileHasChanged() {
        val expectedVersion = "a".repeat(64)
        val link = LocalRequirementEvidenceLink(
            0, "核对报告", origin.reference, origin.asOfSequence, "write-1",
            expectedVersion, 105L, versionNow = "b".repeat(64),
        )
        var opened: WorkspaceFileOrigin? = null
        var writes = 0
        openFromTitle(evidenceActions().copy(
            requirementEvidence = { listOf(link) },
            linkRequirementEvidence = { _, _, _ -> writes++; true },
        )) { opened = it }
        compose.onNodeWithTag("trail_evidence_requirements").performClick().assertIsSelected()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val changedLabel = context.getString(R.string.work_evidence_changed)
        val openLabel = context.getString(R.string.media_chat_view_entire_file)
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(changedLabel).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("work_evidence_records").performScrollToNode(hasText(openLabel))
        captureUiAudit(compose, "trail-work-record-version", visibleTarget = compose.onNodeWithText(openLabel))
        compose.onNodeWithText(openLabel).performClick()
        compose.runOnIdle {
            assertEquals(WorkspaceFileOrigin("work-1", link.artifactPath, link.artifactSequence,
                "write-1", expectedVersion, linkSequence = link.eventSequence), opened)
            assertEquals(0, writes)
        }
    }

    @Test fun concurrentCallsWithSharedExecutionIdHaveDistinctRows() {
        val activities = listOf(
            LocalToolActivityUiItem("call-a", "read", LocalToolUiPhase.RUNNING, executionId = "run-1"),
            LocalToolActivityUiItem("call-b", "write", LocalToolUiPhase.RUNNING, executionId = "run-1"),
        )
        // The execution may be shared across calls, but the call ID must remain
        // the identity of the Compose lazy-list row.
        assertEquals("active:call-a", workEvidenceActivityKey(activities[0]))
        assertEquals("active:call-b", workEvidenceActivityKey(activities[1]))
        openFromTitle(actions(activities = activities))
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("work_evidence_active_call-a").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithTag("work_evidence_active_call-b").fetchSemanticsNodes().isNotEmpty()
        }
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        compose.onNodeWithText(ctx.getString(R.string.work_evidence_empty)).assertDoesNotExist()
    }

    @Test fun olderPageIsReachableAndUnknownOutcomeKeepsItsMeaning() {
        val older = LocalWorkHistoryCursor("archive-identity", 1L, 90L)
        val current = LocalWorkHistoryRecord(
            sequence = 90L, type = "tool/result", name = "read",
            content = "副作用结果未知", callId = "unknown-90", artifacts = emptyList(),
            phase = LocalToolUiPhase.OUTCOME_UNKNOWN,
        )
        val historical = LocalWorkHistoryRecord(
            sequence = 20L, type = "tool/result", name = "write",
            content = "更早的结果未知", callId = "unknown-20", artifacts = emptyList(),
            phase = LocalToolUiPhase.OUTCOME_UNKNOWN,
        )
        val pages = AtomicInteger(0)
        openFromTitle(actions(historyPages = { cursor ->
            pages.incrementAndGet()
            if (cursor == null) LocalWorkHistoryPageUi(listOf(current), older)
            else {
                assertEquals(older, cursor)
                LocalWorkHistoryPageUi(listOf(historical), null)
            }
        }))
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("work_evidence_older").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("work_evidence_older").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("#20 · write").fetchSemanticsNodes().isNotEmpty()
        }
        compose.runOnIdle { assertEquals(2, pages.get()) }
        val unknown = InstrumentationRegistry.getInstrumentation().targetContext
            .getString(R.string.work_tool_unknown)
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(unknown).fetchSemanticsNodes().isNotEmpty()
        }
    }


    @Test fun modelSecurityVerdictAndUserApprovalAreSeparateVisibleRows() {
        val records = listOf(
            LocalWorkHistoryRecord(12, "work/security-review-result", "work/security-review-result",
                "安全审查模型结论：阻止，需修复风险后重新审查", "review-1", emptyList()),
            LocalWorkHistoryRecord(11, "work/code-review-accepted", "work/code-review-accepted",
                "用户已接纳该版本的代码审查结果", "review-2", emptyList()),
        )
        openFromTitle(actions(records = records))
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("安全审查模型结论：阻止，需修复风险后重新审查")
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("用户已接纳该版本的代码审查结果").assertExists()
        compose.onNodeWithText("独立安全审查").assertExists()
        compose.onNodeWithText("独立代码审查").assertExists()
    }

    @Test fun firstVerificationFailureKeepsTheSourceAndRetryOnlyReads() {
        val inspections = AtomicInteger()
        val writes = AtomicInteger()
        val actions = evidenceActions().copy(
            inspectArtifact = { session, item ->
                assertEquals("work-1", session)
                assertEquals(origin, item)
                if (inspections.incrementAndGet() == 1) null else item.copy(versionNow = "b".repeat(64))
            },
            linkRequirementEvidence = { _, _, _ -> writes.incrementAndGet(); true },
        )
        openFromTitle(actions)
        selectVersion()
        waitForTag("work_evidence_retry_inspection")
        compose.onNodeWithText("#101 · reports/result.md").assertExists()
        compose.onNodeWithText("未能核验文件版本，尚未发起关联。").assertExists()
        compose.onNodeWithTag("work_evidence_link_0").assertDoesNotExist()
        compose.onNodeWithTag("work_evidence_retry_inspection").performClick()
        waitForTag("work_evidence_link_0")
        compose.onNodeWithTag("work_evidence_retry_inspection").assertDoesNotExist()
        compose.onNodeWithText("b".repeat(64)).assertExists()
        compose.runOnIdle {
            assertEquals(2, inspections.get())
            assertEquals(0, writes.get())
        }
    }

    @Test fun acceptedLinkReadRetryDoesNotWriteAgain() {
        val writes = AtomicInteger()
        val receipts = AtomicInteger()
        val initialRead = CompletableDeferred<Unit>()
        val actions = evidenceActions().copy(
            inspectArtifact = { _, item -> item.copy(versionNow = "b".repeat(64)) },
            linkRequirementEvidence = { _, target, item ->
                assertEquals("核对报告", target.content)
                assertEquals("b".repeat(64), item.versionNow)
                writes.incrementAndGet()
                true
            },
            requirementEvidence = {
                if (writes.get() == 0) {
                    initialRead.complete(Unit)
                    emptyList()
                } else {
                    if (receipts.incrementAndGet() == 1) error("receipt offline")
                    listOf(LocalRequirementEvidenceLink(0, "核对报告", origin.reference,
                        origin.asOfSequence, "write-1", "b".repeat(64), 105L))
                }
            },
        )
        openFromTitle(actions)
        compose.waitUntil(5_000) { initialRead.isCompleted }
        selectVersion()
        waitForTag("work_evidence_link_0")
        compose.onNodeWithTag("work_evidence_link_0").performClick()
        waitForTag("work_evidence_retry_receipt")
        compose.onNodeWithTag("work_evidence_link_0").assertDoesNotExist()
        compose.onNodeWithTag("work_evidence_retry_receipt").performClick()
        val linked = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.work_evidence_linked)
        compose.waitUntil(5_000) {
            receipts.get() == 2 && compose.onAllNodesWithText(linked).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("work_evidence_retry_receipt").assertDoesNotExist()
        compose.onNodeWithTag("work_evidence_link_0").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, writes.get()) }
    }

    @Test fun aLateFailureCannotFollowTheSameSessionIntoANewOverlayEpoch() {
        val overlays = SessionOverlayOwner()
        val pages = AtomicInteger()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val returned = CompletableDeferred<Unit>()
        val base = evidenceActions()
        val actions = base.copy(
            historyPage = { session, cursor ->
                pages.incrementAndGet()
                base.historyPage(session, cursor)
            },
            inspectArtifact = { _, item ->
                if (started.complete(Unit)) {
                    try { runBlocking { release.await() }; error("retired source") }
                    finally { returned.complete(Unit) }
                }
                item.copy(versionNow = "b".repeat(64))
            },
            linkRequirementEvidence = { _, _, _ -> error("no write from a read") },
        )
        compose.setContent {
            DshTheme {
                CompositionLocalProvider(LocalSessionOverlayEpoch provides overlays.epoch) {
                    LocalWorkEvidenceSheet("work-1", "/tmp/work-1", actions, onOpenOrigin = {}, onDismiss = {})
                }
            }
        }
        try {
            selectVersion()
            compose.waitUntil(5_000) { started.isCompleted }
            compose.runOnIdle { overlays.invalidate() }
            compose.waitUntil(5_000) { pages.get() == 2 }
            selectVersion()
            waitForTag("work_evidence_link_0")
            release.complete(Unit)
            compose.waitUntil(5_000) { returned.isCompleted }
            compose.onNodeWithTag("work_evidence_retry_inspection").assertDoesNotExist()
            compose.onNodeWithTag("work_evidence_link_0").assertExists()
        } finally { release.complete(Unit) }
    }

    private val origin = LocalArtifactUiItem("reports/result.md", "file", "write-1", 101L,
        currentlyAvailable = true, versionAtCreation = "a".repeat(64))

    private fun evidenceActions() = actions(records = listOf(
        LocalWorkHistoryRecord(101L, "tool/result", "write", "完成", "write-1", listOf(origin)),
    )).copy(workState = MutableStateFlow(LocalWorkUiState(sessionId = "work-1",
        todos = listOf(LocalTodoItem("核对报告", "pending")))))

    private fun selectVersion() {
        val label = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.work_evidence_current_version)
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(origin.reference).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("work_evidence_records").performScrollToNode(hasText(label))
        compose.onNodeWithText(label).performClick()
    }

    private fun waitForTag(tag: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun openFromTitle(
        actions: LocalWorkFeatureUiActions,
        onOpenOrigin: (WorkspaceFileOrigin) -> Unit = {},
    ) {
        val opened = mutableStateOf(false)
        compose.setContent {
            DshTheme {
                WorkSurfaceHeader(
                    sessionTitle = "核对交付", statusText = "就绪", sessionId = "work-1",
                    onNewSession = {}, sessionPinned = false, onTogglePin = {},
                    onRenameSession = {}, onDeleteSession = {},
                    onOpenWorkEvidence = { opened.value = true },
                )
                if (opened.value) {
                    LocalWorkEvidenceSheet(
                        sessionId = "work-1", workspacePath = "/tmp/work-1",
                        actions = actions, onOpenOrigin = onOpenOrigin,
                        onDismiss = { opened.value = false },
                    )
                }
            }
        }
        compose.onNodeWithTag("work-status-summary")
            .assertTextContains("核对交付")
            .assertIsDisplayed().assertIsEnabled().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("work_evidence_records").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun actions(
        records: List<LocalWorkHistoryRecord> = emptyList(),
        activities: List<LocalToolActivityUiItem> = emptyList(),
        previewReads: AtomicInteger = AtomicInteger(),
        historyPages: (LocalWorkHistoryCursor?) -> LocalWorkHistoryPageUi = {
            LocalWorkHistoryPageUi(records, null)
        },
    ) = LocalWorkFeatureUiActions(
        workState = MutableStateFlow(LocalWorkUiState(sessionId = "work-1")),
        agentAction = { _, _, _ -> error("证据清单展示不应触发智能体操作") },
        workspaceFiles = { emptyList() },
        saveWorkspaceFileToDownloads = { error("Evidence-only test cannot publish workspace files") },
        publishedWorkspaceFile = { error("Evidence-only test cannot query published files") },
        workspaceDirectory = { error("Evidence-only test cannot browse directories") },
        workspaceDirectoryPage = { _, _ -> error("Evidence-only test cannot page directories") },
        searchWorkspaceFiles = { error("Evidence-only test cannot search files") },
        searchWorkspacePage = { _, _ -> error("Evidence-only test cannot page searches") },
        stopWorkspaceSearch = { error("Evidence-only test cannot cancel searches") },
        observeWorkspaceFiles = { error("Evidence-only test cannot subscribe to workspace changes") },
        conversationFiles = { error("not used by evidence sheet") },
        previewWorkspaceFile = { previewReads.incrementAndGet(); error("history opened file preview") },
        previewWorkspaceFilePage = { _, _ ->
            previewReads.incrementAndGet()
            error("Evidence-only test opened paginated workspace preview")
        },
        artifactsForUi = { emptyList() },
        eventSequenceForUi = { 0L },
        artifactRevision = { null },
        refreshArtifactFiles = { _, files -> files },
        inspectArtifact = { _, artifact -> artifact },
        historyPage = { _, cursor -> historyPages(cursor) },
        toolActivities = { activities },
        toolEvidence = { _, _, _ -> null },
        requirementEvidence = { emptyList() },
        linkRequirementEvidence = { _, _, _ -> true },
        eventChanges = { MutableStateFlow(0L) },
        artifactFileChanges = { _, _ -> kotlinx.coroutines.flow.emptyFlow() },
    )
}
