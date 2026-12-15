package com.labteto.dshmobile.ui.screens.local

// FEATURE_TREE: {"id":"work.history-evidence-ui","path":"第一层｜产品功能与界面 / 工作与智能体功能 / 会话内工作过程与成果 / 工具调用活动时间线","owner":"WORK","entry":"LocalWorkEvidenceSheet","test":"app/src/androidTest/java/com/labteto/dshmobile/ui/screens/local/LocalWorkEvidenceSheetTest.kt#olderPageIsReachableAndUnknownOutcomeKeepsItsMeaning"}
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.presentation.LocalRequirementUiTarget
import com.labteto.dshmobile.local.presentation.LocalToolActivityUiItem
import com.labteto.dshmobile.local.presentation.LocalToolUiPhase
import com.labteto.dshmobile.ui.agentOperationKind
import com.labteto.dshmobile.ui.agentOperationLabelRes
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonSize
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet
import com.labteto.dshmobile.ui.shenyan.SySegment
import com.labteto.dshmobile.ui.shenyan.SySegmented
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.wallpaperReadingBand
import com.shenyan.designsystem.foundation.LocalSyColors
import com.shenyan.designsystem.foundation.SyMetric
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun workToolPhaseLabel(phase: LocalToolUiPhase): Int = when (phase) {
    LocalToolUiPhase.DECLARED -> R.string.work_tool_declared
    LocalToolUiPhase.RUNNING -> R.string.work_tool_running
    LocalToolUiPhase.COMPLETED -> R.string.work_tool_completed
    LocalToolUiPhase.FAILED -> R.string.work_tool_failed
    LocalToolUiPhase.OUTCOME_UNKNOWN -> R.string.work_tool_unknown
    LocalToolUiPhase.CANCELLED -> R.string.work_tool_cancelled
}

/** A call ID identifies one activity; an execution ID is not a reliable list-row identity. */
internal fun workEvidenceActivityKey(activity: LocalToolActivityUiItem): String = "active:${activity.callId}"

/** Low-frequency evidence is reachable from the Work conversation, without another product route. */
@Composable
internal fun LocalWorkEvidenceSheet(
    sessionId: String,
    workspacePath: String,
    actions: LocalWorkFeatureUiActions,
    onOpenOrigin: (WorkspaceFileOrigin) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val work by actions.workState.collectAsStateWithLifecycle()
    val currentWork = work.takeIf { it.sessionId == sessionId }
    val controller = remember(sessionId, workspacePath, actions, LocalSessionOverlayEpoch.current,
        currentWork?.evidenceOwner()) { LocalWorkEvidenceController(scope, sessionId, actions) }
    DisposableEffect(controller) { onDispose { controller.close() } }
    LaunchedEffect(controller) { if (currentWork != null) controller.refresh() }
    val state = androidx.compose.runtime.key(controller) { controller.state.collectAsStateWithLifecycle().value }
    var tab by remember(sessionId) { mutableStateOf("history") }
    var evidenceRequest by remember(sessionId) { mutableStateOf<Pair<String, Long>?>(null) }
    val colors = LocalSyColors.current
    val evidenceNote = Modifier.fillMaxWidth().wallpaperReadingBand().padding(vertical = SyMetric.gapXs)
    val maxHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() * .60f }
    SyResponsiveSheet(stringResource(R.string.work_evidence_title), onDismiss = onDismiss) {
        SySegmented(
            segments = listOf(SySegment("history", stringResource(R.string.work_evidence_history)),
                SySegment("requirements", stringResource(R.string.work_evidence_requirements))),
            selectedKey = tab, onSelect = { tab = it }, stretch = true, modifier = Modifier.fillMaxWidth(),
        )
        SyButton(stringResource(R.string.work_evidence_refresh), onClick = controller::refresh,
            enabled = !state.loading && !state.linking, variant = SyButtonVariant.Ghost)
        if (state.linksFailed && state.inspectionSource == null) {
            Text(stringResource(R.string.work_evidence_link_error), modifier = evidenceNote, color = colors.dangerInk)
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = maxHeight).testTag("work_evidence_records"),
            verticalArrangement = Arrangement.spacedBy(SyMetric.gapLg)) {
            if (state.loading) item { Text(stringResource(R.string.common_loading), color = colors.textSecondary) }
            if (state.failed) item {
                Text(stringResource(R.string.work_evidence_failed), modifier = evidenceNote, color = colors.dangerInk)
                SyButton(stringResource(R.string.common_retry), onClick = controller::retry)
            }
            if (state.invalidated || currentWork == null) item {
                Text(stringResource(R.string.work_evidence_invalidated), modifier = evidenceNote, color = colors.dangerInk)
            }
            if (tab == "requirements") {
                currentWork?.goal?.let { goal -> item {
                    Text(goal.description, style = SyType.std14Strong, color = colors.text)
                    Text(localGoalStatusLabel(goal.status), style = SyType.small13, color = colors.textSecondary)
                    goal.note?.let { Text(it, color = colors.textSecondary) }
                } }
                if (currentWork?.todos.isNullOrEmpty()) item {
                    Text(stringResource(R.string.work_evidence_no_requirements), modifier = evidenceNote, color = colors.textSecondary)
                }
                itemsIndexed(currentWork?.todos.orEmpty()) { index, todo ->
                    Column(verticalArrangement = Arrangement.spacedBy(SyMetric.gapSm)) {
                        Text("${index + 1}. ${todo.content}", style = SyType.std14Strong, color = colors.text)
                        state.links.filter { it.requirementIndex == index && it.requirement == todo.content }.forEach { link ->
                            Text(link.artifactPath, style = SyType.small13, color = colors.text)
                            Text(if (link.versionNow == link.versionAtLink) link.versionAtLink
                                else stringResource(R.string.work_evidence_changed), style = SyType.caption11,
                                color = colors.textSecondary)
                            SyButton(stringResource(R.string.media_chat_view_entire_file), onClick = { onOpenOrigin(workspaceEvidenceOrigin(sessionId, link)) },
                                size = SyButtonSize.Small, variant = SyButtonVariant.Ghost)
                        }
                    }
                }
                item {
                    Text(stringResource(R.string.work_evidence_reference_only), modifier = evidenceNote,
                        style = SyType.small13, color = colors.textSecondary)
                }
            } else {
                item {
                    Text(
                        "模型审查、人工确认、实际工具执行分别留有独立回执；完成状态以当前目标和真实执行记录为准。",
                        modifier = evidenceNote,
                        style = SyType.caption11,
                        color = colors.textSecondary,
                    )
                }
                if ((currentWork?.activeVirtualDisplays ?: 0) > 0) {
                    item {
                        Text(
                            "设备操作状态：当前设备共有 ${currentWork!!.activeVirtualDisplays} 个虚拟屏资源正在使用；下方工具记录显示每次操作的实际结果。",
                            style = SyType.small13,
                            color = colors.textSecondary,
                            modifier = evidenceNote.testTag("work_device_active_displays"),
                        )
                    }
                }
                // Running/declared calls have no completed transcript row. Preserve their real phases.
                items(state.activities.filter { it.phase in setOf(LocalToolUiPhase.DECLARED, LocalToolUiPhase.RUNNING) },
                    key = ::workEvidenceActivityKey) { activity ->
                    Text(stringResource(agentOperationLabelRes(agentOperationKind(activity.name))),
                        modifier = Modifier.testTag("work_evidence_active_${activity.callId}"), color = colors.text)
                    Text(stringResource(workToolPhaseLabel(activity.phase)), color = colors.textSecondary)
                }
                if (state.records.isEmpty() && !state.loading && !state.failed && !state.invalidated) item {
                    Text(stringResource(R.string.work_evidence_empty), modifier = evidenceNote, color = colors.textSecondary)
                }
                items(state.records, key = { "event:${it.sequence}" }) { record ->
                    Column(verticalArrangement = Arrangement.spacedBy(SyMetric.gapSm)) {
                        val reviewRecord = record.type.startsWith("work/code-review-") ||
                            record.type.startsWith("work/security-review-")
                        if (reviewRecord) {
                            Text(
                                if (record.type.startsWith("work/code-review-")) "独立代码审查" else "独立安全审查",
                                style = SyType.std14Strong, color = colors.text,
                            )
                            Text(record.content, style = SyType.small13,
                                color = if (record.content.contains("阻止")) colors.dangerInk else colors.textSecondary)
                        } else {
                            Text(stringResource(agentOperationLabelRes(agentOperationKind(record.name))), style = SyType.std14Strong, color = colors.text)
                            record.phase?.let { Text(stringResource(workToolPhaseLabel(it)), color = colors.textSecondary) }
                        }
                        Text("#${record.sequence} · ${record.name}", style = SyType.caption11, color = colors.textSecondary)
                        if (!reviewRecord) record.callId?.let { callId ->
                            SyButton(stringResource(R.string.work_tool_details), onClick = { evidenceRequest = callId to record.sequence },
                                variant = SyButtonVariant.Ghost, size = SyButtonSize.Small)
                        }
                        record.artifacts.forEach { artifact ->
                            if (artifact.category == "file") {
                                // History is a ledger, not the live transcript: rendering every
                                // full media card starts file previews/image decoding as soon as
                                // the sheet opens. Show the existing reference and explicit actions.
                                Text(artifact.reference, style = SyType.small13, color = colors.text)
                                Text(stringResource(
                                    if (artifact.currentlyAvailable == false) R.string.media_chat_work_file_missing
                                    else R.string.media_chat_work_output_here,
                                ), style = SyType.caption11, color = colors.textSecondary)
                                SyButton(stringResource(R.string.media_chat_view_entire_file),
                                    onClick = { onOpenOrigin(workspaceArtifactOrigin(sessionId, artifact)) },
                                    size = SyButtonSize.Small, variant = SyButtonVariant.Ghost)
                            } else {
                                LocalWorkArtifactMessageRow(artifact, workspacePath, actions,
                                    onOpen = { onOpenOrigin(workspaceArtifactOrigin(sessionId, artifact)) })
                            }
                            if (artifact.category == "file" && artifact.currentlyAvailable == true) {
                                SyButton(stringResource(R.string.work_evidence_current_version),
                                    onClick = { controller.inspect(artifact) },
                                    enabled = currentWork != null && !state.loading && !state.linking && !state.invalidated,
                                    variant = SyButtonVariant.Ghost, size = SyButtonSize.Small)
                            }
                        }
                    }
                }
                if (state.older != null) item {
                    SyButton(stringResource(R.string.work_evidence_older), onClick = controller::older,
                        enabled = !state.loading && !state.linking, modifier = Modifier.testTag("work_evidence_older"))
                }
            }
        }
    }
    state.inspectionSource?.let { source ->
        val artifact = state.inspected
        val target = state.submitted
        val title = when {
            artifact == null -> R.string.work_evidence_current_version
            target != null -> R.string.work_evidence_requirements
            else -> R.string.work_evidence_choose_requirement
        }
        SyResponsiveSheet(stringResource(title), onDismiss = controller::dismissInspection,
            dismissEnabled = !state.linking, scrollable = true) {
            Column(modifier = evidenceNote, verticalArrangement = Arrangement.spacedBy(SyMetric.gapSm)) {
                Text("#${source.asOfSequence} · ${source.reference}", style = SyType.std14Strong, color = colors.text)
                if (artifact != null) {
                    Text(artifact.versionNow.orEmpty(), style = SyType.small13, color = colors.textSecondary)
                    Text(stringResource(R.string.work_evidence_reference_only), style = SyType.small13, color = colors.textSecondary)
                }
            }
            when {
                state.linking -> Text(stringResource(R.string.common_loading), color = colors.textSecondary)
                artifact == null -> {
                    Text("未能核验文件版本，尚未发起关联。", modifier = evidenceNote, color = colors.dangerInk)
                    SyButton("重新核验文件版本", onClick = { controller.retryInspection(source) },
                        modifier = Modifier.testTag("work_evidence_retry_inspection"))
                }
                target == null -> {
                    currentWork?.todos?.forEachIndexed { index, todo ->
                        SyButton(todo.content, onClick = {
                            controller.link(LocalRequirementUiTarget(index, todo.content, currentWork.goal?.id), artifact)
                        }, variant = SyButtonVariant.Ghost, modifier = Modifier.testTag("work_evidence_link_$index"))
                    }
                    if (currentWork?.todos.isNullOrEmpty()) Text(stringResource(R.string.work_evidence_no_requirements),
                        modifier = evidenceNote, color = colors.textSecondary)
                }
                else -> {
                    Text(target.content, style = SyType.std14Strong, color = colors.text)
                    val message = when {
                        state.linkAccepted == true && state.receiptFound == false -> "已提交关联，当前未读到这份文件版本的关联记录。"
                        state.linkAccepted == true -> stringResource(R.string.work_evidence_linked)
                        state.receiptFound == true -> "已读到这份文件版本的关联记录。"
                        state.receiptFound == false -> "当前未读到这份文件版本的关联记录。"
                        state.linkAccepted == false -> stringResource(R.string.work_evidence_link_failed)
                        else -> "尚未确认关联结果，请重新读取关联记录。"
                    }
                    Text(message, modifier = evidenceNote,
                        color = if (state.linkAccepted == true || state.receiptFound == true) colors.textSecondary else colors.dangerInk)
                    if (state.linksFailed) Text(stringResource(R.string.work_evidence_link_error),
                        modifier = evidenceNote, color = colors.dangerInk)
                    if (state.linksFailed || state.linkAccepted != true || state.receiptFound == false) {
                        SyButton("重新读取关联记录", onClick = { controller.retryReceipt(target) },
                            modifier = Modifier.testTag("work_evidence_retry_receipt"))
                    }
                }
            }
        }
    }
    evidenceRequest?.let { request ->
        var detail by remember(request) { mutableStateOf<String?>(null) }
        var finished by remember(request) { mutableStateOf(false) }
        LaunchedEffect(request) {
            try { detail = withContext(Dispatchers.IO) { actions.toolEvidence(sessionId, request.first, request.second) } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { detail = null }
            finally { finished = true }
        }
        SyResponsiveSheet(stringResource(R.string.work_tool_details), onDismiss = { evidenceRequest = null }, scrollable = true) {
            SelectionContainer { Text(detail?.take(32_000) ?: stringResource(if (finished) R.string.work_tool_detail_missing else R.string.common_loading),
                modifier = evidenceNote, style = SyType.small13, color = colors.text) }
            if ((detail?.length ?: 0) > 32_000) Text(stringResource(R.string.work_evidence_preview_limited), modifier = evidenceNote, color = colors.textSecondary)
        }
    }
}
