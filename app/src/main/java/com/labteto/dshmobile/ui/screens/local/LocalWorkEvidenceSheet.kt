package com.labteto.dshmobile.ui.screens.local

// FEATURE_TREE: {"id":"work.history-evidence-ui","path":"第一层｜产品功能与界面 / 工作与智能体功能 / 会话内工作过程与成果 / 工具调用活动时间线","owner":"WORK","entry":"LocalWorkEvidenceSheet","test":"app/src/androidTest/java/com/labteto/dshmobile/ui/screens/local/LocalWorkEvidenceSheetTest.kt#olderPageIsReachableAndUnknownOutcomeKeepsItsMeaning"}
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.presentation.LocalRequirementUiTarget
import com.labteto.dshmobile.local.presentation.LocalToolActivityUiItem
import com.labteto.dshmobile.local.presentation.LocalToolUiPhase
import com.labteto.dshmobile.ui.agentOperationKind
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.components.TrailIconAction
import com.shenyan.designsystem.components.TrailListRow
import com.shenyan.designsystem.components.TrailRecordRow
import com.shenyan.designsystem.components.TrailRule
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight
import com.labteto.dshmobile.ui.agentOperationLabelRes
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet
import com.labteto.dshmobile.ui.theme.wallpaperReadingBand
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
    var started by remember(controller) { mutableStateOf(false) }
    LaunchedEffect(controller) {
        if (currentWork != null) {
            controller.refresh()
            started = true
        }
    }
    val state = androidx.compose.runtime.key(controller) { controller.state.collectAsStateWithLifecycle().value }
    val reading = currentWork != null && (!started || state.loading)
    var tab by rememberSaveable(sessionId) { mutableStateOf("history") }
    val lanes = androidx.compose.runtime.key(sessionId) { rememberSaveableStateHolder() }
    var evidenceRequest by remember(controller) { mutableStateOf<Pair<String, Long>?>(null) }
    val colors = LocalTrailColors.current
    val evidenceNote = Modifier.fillMaxWidth().wallpaperReadingBand().padding(vertical = TrailSpace.gap4)
    val maxHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() * .60f }
    val active = remember(state.activities) {
        state.activities.filter { it.phase == LocalToolUiPhase.DECLARED || it.phase == LocalToolUiPhase.RUNNING }
    }
    val requirementLinks = remember(state.links) { state.links.groupBy { it.requirementIndex to it.requirement } }

    SyResponsiveSheet(
        stringResource(R.string.work_evidence_title),
        onDismiss = onDismiss,
        seamlessBackground = false,
        trailing = {
            TrailIconAction(
                FeatherIcons.RefreshCw, stringResource(R.string.work_evidence_refresh),
                onClick = controller::refresh,
                enabled = currentWork != null && !reading && !state.linking,
            )
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
        ) {
            for ((key, label) in listOf("history" to R.string.work_evidence_history,
                "requirements" to R.string.work_evidence_requirements)) {
                val chosen = tab == key
                TrailButton(
                    label = stringResource(label),
                    onClick = { tab = key },
                    modifier = Modifier.weight(1f).semantics { selected = chosen }.testTag("trail_evidence_$key"),
                    kind = if (chosen) TrailButtonKind.SECONDARY else TrailButtonKind.QUIET,
                )
            }
        }
        TrailRule()
        lanes.SaveableStateProvider(tab) {
            LazyColumn(
                Modifier.fillMaxWidth().heightIn(max = maxHeight).testTag("work_evidence_records"),
                verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
            ) {
                if (reading) item("loading") {
                    Text(stringResource(R.string.common_loading), color = colors.supporting,
                        style = TrailType.support.withTrailReadingWeight(),
                        modifier = evidenceNote.semantics { liveRegion = LiveRegionMode.Polite })
                }
                if (state.failed) item("failure") {
                    Text(stringResource(R.string.work_evidence_failed), modifier = evidenceNote,
                        color = colors.danger, style = TrailType.support.withTrailReadingWeight())
                    TrailButton(stringResource(R.string.common_retry), onClick = controller::retry, kind = TrailButtonKind.SECONDARY)
                }
                if (state.linksFailed && state.inspectionSource == null) item("links-error") {
                    Text(stringResource(R.string.work_evidence_link_error), modifier = evidenceNote,
                        color = colors.danger, style = TrailType.support.withTrailReadingWeight())
                }
                if (state.invalidated || currentWork == null) item("invalidated") {
                    Text(stringResource(R.string.work_evidence_invalidated), modifier = evidenceNote,
                        color = colors.danger, style = TrailType.support.withTrailReadingWeight())
                }
                if (tab == "requirements") {
                    currentWork?.goal?.let { goal -> item("goal") {
                        TrailListRow(
                            title = goal.description,
                            supporting = listOfNotNull(localGoalStatusLabel(goal.status), goal.note).joinToString("\n"),
                            modifier = Modifier.semantics { heading() },
                        )
                        TrailRule()
                    } }
                    if (currentWork != null && currentWork.todos.isEmpty() && !reading && !state.invalidated && !state.failed) item("no-requirements") {
                        Text(stringResource(R.string.work_evidence_no_requirements), modifier = evidenceNote,
                            color = colors.supporting, style = TrailType.body.withTrailReadingWeight())
                    }
                    itemsIndexed(currentWork?.todos.orEmpty()) { index, todo ->
                        Column(verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8)) {
                            TrailListRow(title = "${index + 1}. ${todo.content}")
                            requirementLinks[index to todo.content].orEmpty().forEach { link ->
                                Column(Modifier.padding(start = TrailSpace.gap12)) {
                                    EvidenceFileSource(
                                        path = link.artifactPath,
                                        observation = if (link.versionNow == link.versionAtLink) link.versionAtLink
                                            else stringResource(R.string.work_evidence_changed),
                                        onOpen = { onOpenOrigin(workspaceEvidenceOrigin(sessionId, link)) },
                                    )
                                }
                            }
                            TrailRule()
                        }
                    }
                    item("reference-note") {
                        Text(stringResource(R.string.work_evidence_reference_only), modifier = evidenceNote,
                            style = TrailType.support.withTrailReadingWeight(), color = colors.supporting)
                    }
                } else {
                    item("receipt-note") {
                        Text(
                            "模型审查、人工确认、实际工具执行分别留有独立回执；完成状态以当前目标和真实执行记录为准。",
                            modifier = evidenceNote, style = TrailType.metadata.withTrailReadingWeight(),
                            color = colors.supporting,
                        )
                    }
                    if ((currentWork?.activeVirtualDisplays ?: 0) > 0) item("displays") {
                        Text(
                            "设备操作状态：当前设备共有 ${currentWork!!.activeVirtualDisplays} 个虚拟屏资源正在使用；下方工具记录显示每次操作的实际结果。",
                            style = TrailType.support.withTrailReadingWeight(), color = colors.supporting,
                            modifier = evidenceNote.testTag("work_device_active_displays"),
                        )
                    }
                    // Declared/running calls do not yet have completed transcript rows.
                    items(active, key = ::workEvidenceActivityKey) { activity ->
                        EvidenceEventTitle(
                            title = stringResource(agentOperationLabelRes(agentOperationKind(activity.name))),
                            phase = activity.phase,
                            modifier = Modifier.testTag("work_evidence_active_${activity.callId}"),
                        )
                        TrailRule()
                    }
                    if (state.records.isEmpty() && active.isEmpty() && !reading && !state.failed &&
                        !state.invalidated && currentWork != null) item("empty") {
                        Text(stringResource(R.string.work_evidence_empty), modifier = evidenceNote,
                            color = colors.supporting, style = TrailType.body.withTrailReadingWeight())
                    }
                    items(state.records, key = { "event:${it.sequence}" }) { record ->
                        val reviewRecord = record.type.startsWith("work/code-review-") ||
                            record.type.startsWith("work/security-review-")
                        Column(verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8)) {
                            EvidenceEventTitle(
                                title = when {
                                    !reviewRecord -> stringResource(agentOperationLabelRes(agentOperationKind(record.name)))
                                    record.type.startsWith("work/code-review-") -> "独立代码审查"
                                    else -> "独立安全审查"
                                },
                                phase = record.phase.takeUnless { reviewRecord },
                                recordRef = "#${record.sequence} · ${record.name}",
                                text = record.content.takeIf { reviewRecord },
                                onDetails = record.callId?.takeUnless { reviewRecord }?.let { callId ->
                                    { evidenceRequest = callId to record.sequence }
                                },
                            )
                            record.artifacts.forEach { artifact ->
                                if (artifact.category == "file") {
                                    // Keep historical file metadata cheap; open only on explicit request.
                                    Column(Modifier.padding(start = TrailSpace.gap12)) {
                                        EvidenceFileSource(
                                            path = artifact.reference,
                                            observation = stringResource(
                                                if (artifact.currentlyAvailable == false) R.string.media_chat_work_file_missing
                                                else R.string.media_chat_work_output_here,
                                            ),
                                            onOpen = { onOpenOrigin(workspaceArtifactOrigin(sessionId, artifact)) },
                                        )
                                        if (artifact.currentlyAvailable == true) TrailButton(
                                            stringResource(R.string.work_evidence_current_version),
                                            onClick = { controller.inspect(artifact) },
                                            enabled = currentWork != null && !state.loading && !state.linking && !state.invalidated,
                                            kind = TrailButtonKind.QUIET,
                                        )
                                    }
                                } else {
                                    LocalWorkArtifactMessageRow(artifact, workspacePath, actions,
                                        onOpen = { onOpenOrigin(workspaceArtifactOrigin(sessionId, artifact)) })
                                }
                            }
                            TrailRule()
                        }
                    }
                    if (state.older != null) item("older") {
                        TrailButton(
                            stringResource(R.string.work_evidence_older), onClick = controller::older,
                            enabled = !state.loading && !state.linking,
                            kind = TrailButtonKind.SECONDARY,
                            modifier = Modifier.fillMaxWidth().testTag("work_evidence_older"),
                        )
                    }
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
            dismissEnabled = !state.linking, scrollable = true, seamlessBackground = false) {
            Column(modifier = evidenceNote, verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8)) {
                Text("#${source.asOfSequence} · ${source.reference}", style = TrailType.rowTitle.withTrailReadingWeight(), color = colors.text)
                if (artifact != null) {
                    Text(artifact.versionNow.orEmpty(), style = TrailType.support.withTrailReadingWeight(), color = colors.supporting)
                    Text(stringResource(R.string.work_evidence_reference_only), style = TrailType.support.withTrailReadingWeight(), color = colors.supporting)
                }
            }
            when {
                state.linking -> Text(stringResource(R.string.common_loading), color = colors.supporting)
                artifact == null -> {
                    Text("未能核验文件版本，尚未发起关联。", modifier = evidenceNote, color = colors.danger)
                    TrailButton("重新核验文件版本", onClick = { controller.retryInspection(source) },
                        modifier = Modifier.testTag("work_evidence_retry_inspection"))
                }
                target == null -> {
                    currentWork?.todos?.forEachIndexed { index, todo ->
                        TrailButton(todo.content, onClick = {
                            controller.link(LocalRequirementUiTarget(index, todo.content, currentWork.goal?.id), artifact)
                        }, kind = TrailButtonKind.QUIET, modifier = Modifier.testTag("work_evidence_link_$index"))
                    }
                    if (currentWork?.todos.isNullOrEmpty()) Text(stringResource(R.string.work_evidence_no_requirements),
                        modifier = evidenceNote, color = colors.supporting)
                }
                else -> {
                    Text(target.content, style = TrailType.rowTitle.withTrailReadingWeight(), color = colors.text)
                    val message = when {
                        state.linkAccepted == true && state.receiptFound == false -> "已提交关联，当前未读到这份文件版本的关联记录。"
                        state.linkAccepted == true -> stringResource(R.string.work_evidence_linked)
                        state.receiptFound == true -> "已读到这份文件版本的关联记录。"
                        state.receiptFound == false -> "当前未读到这份文件版本的关联记录。"
                        state.linkAccepted == false -> stringResource(R.string.work_evidence_link_failed)
                        else -> "尚未确认关联结果，请重新读取关联记录。"
                    }
                    Text(message, modifier = evidenceNote,
                        color = if (state.linkAccepted == true || state.receiptFound == true) colors.supporting else colors.danger)
                    if (state.linksFailed) Text(stringResource(R.string.work_evidence_link_error),
                        modifier = evidenceNote, color = colors.danger)
                    if (state.linksFailed || state.linkAccepted != true || state.receiptFound == false) {
                        TrailButton("重新读取关联记录", onClick = { controller.retryReceipt(target) },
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
        SyResponsiveSheet(stringResource(R.string.work_tool_details), onDismiss = { evidenceRequest = null }, scrollable = true, seamlessBackground = false) {
            SelectionContainer { Text(detail?.take(32_000) ?: stringResource(if (finished) R.string.work_tool_detail_missing else R.string.common_loading),
                modifier = evidenceNote, style = TrailType.support.withTrailReadingWeight(), color = colors.text) }
            if ((detail?.length ?: 0) > 32_000) Text(stringResource(R.string.work_evidence_preview_limited), modifier = evidenceNote, color = colors.supporting)
        }
    }
}

/** The source action preserves the original event/call/version regardless of a later file change. */
@Composable
private fun EvidenceFileSource(path: String, observation: String, onOpen: () -> Unit) {
    val colors = LocalTrailColors.current
    TrailRecordRow(onClick = onOpen, verticalAlignment = Alignment.Top) {
        Icon(FeatherIcons.FileText, contentDescription = null, tint = colors.accent,
            modifier = Modifier.size(TrailSpace.icon))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TrailSpace.gap4)) {
            Text(path, style = TrailType.rowTitle.withTrailReadingWeight(), color = colors.text)
            Text(observation, style = TrailType.metadata.withTrailReadingWeight(), color = colors.supporting)
            Text(stringResource(R.string.media_chat_view_entire_file), style = TrailType.support.withTrailReadingWeight(),
                color = colors.accentStrong)
        }
        Icon(FeatherIcons.ChevronRight, contentDescription = null, tint = colors.supporting,
            modifier = Modifier.size(TrailSpace.icon))
    }
}

@Composable
private fun EvidenceEventTitle(
    title: String,
    phase: LocalToolUiPhase?,
    modifier: Modifier = Modifier,
    recordRef: String? = null,
    text: String? = null,
    onDetails: (() -> Unit)? = null,
) {
    val colors = LocalTrailColors.current
    val phaseInk = when (phase) {
        LocalToolUiPhase.RUNNING, LocalToolUiPhase.DECLARED -> colors.accentStrong
        LocalToolUiPhase.FAILED -> colors.danger
        else -> colors.supporting
    }
    TrailRecordRow(onClick = onDetails, verticalAlignment = Alignment.Top) {
        Box(Modifier.width(2.dp).height(TrailSpace.gap24).background(
            if (phase == LocalToolUiPhase.RUNNING || phase == LocalToolUiPhase.DECLARED) colors.accent else colors.divider,
        ))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TrailSpace.gap4)) {
            Text(title, modifier = modifier, color = colors.text, style = TrailType.rowTitle.withTrailReadingWeight())
            if (phase != null) Text(stringResource(workToolPhaseLabel(phase)), color = phaseInk,
                style = TrailType.support.withTrailReadingWeight())
            if (text != null) Text(text, color = colors.supporting, style = TrailType.body.withTrailReadingWeight())
            if (recordRef != null) Text(recordRef, color = colors.supporting,
                style = TrailType.metadata.withTrailReadingWeight())
            if (onDetails != null) Text(stringResource(R.string.work_tool_details), color = colors.accentStrong,
                style = TrailType.support.withTrailReadingWeight())
        }
    }
}
