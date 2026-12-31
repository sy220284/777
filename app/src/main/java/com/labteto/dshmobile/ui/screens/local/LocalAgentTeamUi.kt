package com.labteto.dshmobile.ui.screens.local

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.work.LocalAgentChildUiState
import com.labteto.dshmobile.local.work.LocalAgentTeamMemberUiState
import com.labteto.dshmobile.local.work.LocalAgentTeamTaskUiState
import com.labteto.dshmobile.local.work.LocalAgentTeamUiState
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.components.rememberHapticPulse
import com.labteto.dshmobile.ui.shenyan.SyDialog
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet
import com.labteto.dshmobile.ui.shenyan.rememberSyToast
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import com.labteto.dshmobile.uicontract.UiWorkAgentOperation
import com.labteto.dshmobile.uicontract.WorkTeamUiCommand
import com.shenyan.designsystem.components.SyMaterialSurface
import com.shenyan.designsystem.components.SyMaterialTier
import com.shenyan.designsystem.components.SyTextField
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.components.TrailIconAction
import com.shenyan.designsystem.components.TrailRecordRow
import com.shenyan.designsystem.components.TrailRule
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailMotion
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class TeamTone { Neutral, Active, Review, Done, Error }
private data class TeamStatus(val label: String, val tone: TeamTone = TeamTone.Neutral)

@Composable
internal fun LocalAgentTeamStatusBar(
    team: LocalAgentTeamUiState,
    launchPending: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dismissed: Boolean = false,
) {
    val colors = LocalTrailColors.current
    val status = teamStatus(team, launchPending)
    AnimatedVisibility(
        visible = !dismissed && (launchPending || team.visible),
        enter = fadeIn(TrailMotion.tween(TrailMotion.pageMs)) + expandVertically(animationSpec = TrailMotion.tween()),
        exit = fadeOut(TrailMotion.tween(TrailMotion.exitMs)) + shrinkVertically(animationSpec = TrailMotion.tween(TrailMotion.exitMs)),
    ) {
        SyMaterialSurface(
            modifier = modifier.fillMaxWidth(),
            tier = SyMaterialTier.L5_SOLID,
            shape = RectangleShape,
            border = BorderStroke(0.dp, Color.Transparent),
            shadowElevation = 0.dp,
        ) {
            Column(Modifier.fillMaxWidth().background(colors.paper)) {
                TrailRule()
                TrailRecordRow(
                    modifier = Modifier.testTag("trail-team-status"),
                    onClick = onClick.takeIf { team.visible },
                    horizontalInset = TrailSpace.gap12,
                ) {
                    TeamStatusIcon(status.tone, if (onlyStandaloneAgents(team)) FeatherIcons.User else FeatherIcons.Users)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TrailSpace.gap4)) {
                        Text(teamTitle(team), color = colors.text, style = TrailType.rowTitle.withTrailReadingWeight())
                        Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                            TeamStatusText(status)
                        }
                    }
                    if (team.visible) TeamChevron(false)
                }
                TrailRule()
            }
        }
    }
}

@Composable
internal fun LocalAgentTeamSheet(
    team: LocalAgentTeamUiState,
    identity: UiSessionIdentity?,
    onMemberOutput: TeamOutputReader,
    onSendMemberMessage: suspend (String, String) -> LocalWorkUiActionResult,
    onStopMember: suspend (String) -> LocalWorkUiActionResult,
    onStopAll: suspend (WorkTeamUiCommand.StopTeam) -> LocalWorkUiActionResult,
    onAgentOperation: suspend (String, UiWorkAgentOperation, String?) -> LocalWorkUiActionResult,
    onLeadFollowup: (String) -> Unit,
    onDismiss: () -> Unit,
    onCollapse: () -> Unit = onDismiss,
) {
    val scope = rememberCoroutineScope()
    val toast = rememberSyToast()
    var selectedMemberId by rememberSaveable(identity?.activationId) { mutableStateOf<String?>(null) }
    var selectedJobId by rememberSaveable(identity?.activationId) { mutableStateOf<String?>(null) }
    val stopCandidate = remember(identity, team.rebuilding, team.members) { team.reviewableStop(identity) }
    val stopOwner = remember(stopCandidate, LocalSessionOverlayEpoch.current) { ConversationActionOwner() }
    val stopFeedbackOwner = rememberConversationActionOwner(identity?.sessionId.orEmpty(), identity)
    var pendingStop by remember { mutableStateOf<TeamStopReview?>(null) }
    var stopAllBusy by remember { mutableStateOf(false) }
    DisposableEffect(stopOwner) { onDispose { stopOwner.retire() } }
    val changedStopText = stringResource(R.string.trail_team_stop_changed)
    LaunchedEffect(stopOwner) {
        if (pendingStop?.owner?.let { it !== stopOwner } == true) {
            pendingStop = null
            toast.second(changedStopText)
        }
    }
    LaunchedEffect(team.rebuilding, team.members.map { it.id to it.jobId }, selectedMemberId, selectedJobId) {
        if (!team.rebuilding && selectedMemberId != null &&
            team.members.none { it.id == selectedMemberId && it.jobId == selectedJobId }
        ) {
            selectedMemberId = null
            selectedJobId = null
            toast.second("助手已移除或任务已更换，已停止读取原任务输出。")
        }
    }
    val actionFailedText = stringResource(R.string.local_team_action_failed)
    val hasTeam = team.members.isNotEmpty() || team.tasks.isNotEmpty()
    SyResponsiveSheet(
        title = teamTitle(team),
        onDismiss = { pendingStop = null; onDismiss() },
        scrollable = true,
        showDragHandle = false,
        surfaceTier = SyMaterialTier.L5_SOLID,
        seamlessBackground = false,
        footer = {
            val receipt = toast.first.value
            if (!receipt.isNullOrBlank()) {
                TeamNote(receipt, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }, maxLines = 3)
            }
            if (!team.rebuilding) {
                TrailRule()
                TrailButton(
                    stringResource(R.string.trail_team_return), { pendingStop = null; onCollapse() },
                    modifier = Modifier.fillMaxWidth(), kind = TrailButtonKind.QUIET,
                )
            }
        },
    ) {
        if (team.rebuilding) {
            TeamNote(stringResource(R.string.local_team_rebuilding), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            return@SyResponsiveSheet
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(TrailSpace.gap24)) {
            Column(verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8)) {
                TeamHeading(stringResource(R.string.trail_team_overview))
                if (hasTeam) TeamProgressBlock(team) else TeamStatusText(teamStatus(team, launchPending = false))
                team.failure?.takeIf(String::isNotBlank)?.let {
                    TeamNote(stringResource(R.string.local_team_failure, it), TeamTone.Error)
                }
                if (team.pendingMessageCount > 0) {
                    TeamNote(stringResource(R.string.local_team_pending_messages, team.pendingMessageCount))
                }
                if (hasTeam) {
                    TeamActions {
                        if (team.runningMemberCount > 0) {
                            TrailButton(
                                label = stringResource(R.string.trail_team_stop_current),
                                onClick = {
                                    stopOwner.ifCurrent {
                                        if (!stopAllBusy && stopCandidate != null) pendingStop = TeamStopReview(stopOwner, stopCandidate)
                                    }
                                },
                                modifier = Modifier.testTag("trail-team-stop"),
                                enabled = !stopAllBusy && stopCandidate != null, kind = TrailButtonKind.DANGER,
                            )
                        }
                        TrailButton(
                            stringResource(R.string.local_team_lead_followup), { onLeadFollowup("") },
                            kind = TrailButtonKind.QUIET,
                        )
                    }
                }
            }
            if (team.members.isNotEmpty() || team.provisioningMemberCount > 0) {
                Column {
                    TeamHeading(stringResource(if (team.provisioningMemberCount > 0)
                        R.string.local_team_recruit_title else R.string.local_team_assistants))
                    TeamNote(stringResource(R.string.local_team_readonly_hint), modifier = Modifier.padding(vertical = TrailSpace.gap8))
                    team.members.sortedBy(::teamMemberPriority).forEach { member ->
                        key(member.id, member.jobId) {
                            val selected = member.id == selectedMemberId && member.jobId == selectedJobId
                            TeamMemberRow(member, selected) {
                                selectedMemberId = if (selected) null else member.id
                                selectedJobId = if (selected) null else member.jobId
                            }
                            AnimatedVisibility(
                                visible = selected,
                                enter = fadeIn(TrailMotion.tween(TrailMotion.pageMs)) +
                                    expandVertically(animationSpec = TrailMotion.tween()),
                                exit = fadeOut(TrailMotion.tween(TrailMotion.exitMs)) +
                                    shrinkVertically(animationSpec = TrailMotion.tween(TrailMotion.exitMs)),
                            ) {
                                TeamMemberDetail(
                                    member, selected, TeamOutputKey(identity, member.id, member.jobId),
                                    onMemberOutput, onSendMemberMessage, onStopMember, toast.second, onLeadFollowup,
                                )
                            }
                            TrailRule()
                        }
                    }
                }
            }
            if (team.standaloneAgents.isNotEmpty()) {
                Column {
                    TeamHeading(stringResource(R.string.trail_team_standalone_title))
                    team.standaloneAgents.forEach { agent ->
                        key(agent.id) {
                            StandaloneAgentRow(agent, onAgentOperation, toast.second)
                            TrailRule()
                        }
                    }
                }
            }
            if (team.tasks.isNotEmpty()) {
                Column {
                    TeamHeading(stringResource(R.string.local_team_tasks))
                    team.tasks.forEach { task ->
                        key(task.id) {
                            TeamTaskRow(task)
                            TrailRule()
                        }
                    }
                }
            }
            TeamActivityFeed(team)
        }
    }
    pendingStop?.takeIf { it.owner === stopOwner }?.let { review ->
        fun discard() { if (pendingStop === review) pendingStop = null }
        SyDialog(
            title = stringResource(R.string.trail_team_stop_title),
            onDismiss = ::discard,
        ) {
            TeamNote(stringResource(R.string.trail_team_stop_reviewed, review.command.expectedRunningActivations.size))
            TeamActions(end = true) {
                TrailButton(
                    stringResource(R.string.common_cancel), ::discard,
                    modifier = Modifier.testTag("trail-team-stop-cancel"), kind = TrailButtonKind.QUIET,
                )
                TrailButton(
                    label = stringResource(R.string.trail_team_stop_current),
                    onClick = {
                        review.owner.ifCurrent {
                            if (pendingStop === review && !stopAllBusy) {
                                // Consume this review before dispatch. A retained or repeated click cannot reuse it.
                                pendingStop = null
                                stopAllBusy = true
                                scope.launch {
                                    val result = try {
                                        onStopAll(review.command)
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        LocalWorkUiActionResult(false, actionFailedText)
                                    } finally {
                                        stopAllBusy = false
                                    }
                                    stopFeedbackOwner.ifCurrent { toast.second(result.message) }
                                }
                            }
                        }
                    },
                    modifier = Modifier.testTag("trail-team-stop-confirm"),
                    kind = TrailButtonKind.DANGER,
                )
            }
        }
    }
}

private class TeamStopReview(val owner: ConversationActionOwner, val command: WorkTeamUiCommand.StopTeam)

private fun LocalAgentTeamUiState.reviewableStop(identity: UiSessionIdentity?): WorkTeamUiCommand.StopTeam? {
    if (identity == null || rebuilding) return null
    val running = members.filter { it.phase == "active" && it.activity == "running" }
    if (running.isEmpty() || running.any { (it.runtimeActivation ?: 0) <= 0 }) return null
    return WorkTeamUiCommand.StopTeam(
        identity,
        members.mapTo(linkedSetOf(), LocalAgentTeamMemberUiState::jobId),
        running.associate { it.jobId to requireNotNull(it.runtimeActivation) },
    )
}

@Composable
private fun TeamProgressBlock(team: LocalAgentTeamUiState) {
    val colors = LocalTrailColors.current
    Column(verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8)) {
        if (team.tasks.isNotEmpty()) {
            val count = team.completedTaskCount
            val total = team.tasks.size
            val ratio = count.toFloat() / total
            val fill by animateFloatAsState(ratio, TrailMotion.tween(TrailMotion.progressMs), label = "teamTaskReceipts")
            val trackLabel = stringResource(R.string.trail_team_task_receipts)
            Text(stringResource(R.string.local_team_progress_count, count, total),
                color = colors.text, style = TrailType.title.withTrailReadingWeight())
            Box(
                Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                    .background(colors.traceRule).progressSemantics(ratio)
                    .semantics { contentDescription = trackLabel },
            ) {
                Box(Modifier.fillMaxWidth(fill).height(4.dp).background(colors.accent))
            }
        } else if (team.returnedMemberCount == 0) {
            TeamStatusText(teamStatus(team, launchPending = false))
        }
        if (team.returnedMemberCount > 0) {
            TeamStatusText(TeamStatus(stringResource(R.string.local_team_results_pending, team.returnedMemberCount), TeamTone.Review))
        }
        if (team.blockedTaskCount > 0) TeamNote(stringResource(R.string.local_team_blocked_count, team.blockedTaskCount))
    }
}

@Composable
private fun TeamMemberRow(member: LocalAgentTeamMemberUiState, selected: Boolean, onClick: () -> Unit) {
    val pulse = rememberHapticPulse()
    val summary = member.currentTask ?: member.description.takeIf(String::isNotBlank)
        ?: stringResource(R.string.local_team_waiting_task)
    TeamDisclosureRow(
        title = member.friendlyName,
        supporting = summary,
        status = TeamStatus(memberStatusLabel(member), memberTone(member)),
        expanded = selected,
        icon = FeatherIcons.User,
        onClick = { pulse(); onClick() },
    )
}

@Composable
private fun TeamMemberDetail(
    member: LocalAgentTeamMemberUiState,
    selected: Boolean,
    outputKey: TeamOutputKey,
    onMemberOutput: TeamOutputReader,
    onSendMemberMessage: suspend (String, String) -> LocalWorkUiActionResult,
    onStopMember: suspend (String) -> LocalWorkUiActionResult,
    onFeedback: (String) -> Unit,
    onLeadFollowup: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val actionFailedText = stringResource(R.string.local_team_action_failed)
    var draft by rememberSaveable(member.id) { mutableStateOf("") }
    var sending by remember(member.id) { mutableStateOf(false) }
    var stopping by remember(member.id) { mutableStateOf(false) }
    var output by remember(outputKey) { mutableStateOf(TeamOutputState(outputKey)) }
    var outputReadOnce by remember(outputKey) { mutableStateOf(false) }
    var outputRetry by remember(outputKey) { mutableStateOf(0) }

    // Cancellation stops a hidden row, even while its exit animation is still mounted.
    LaunchedEffect(selected, outputKey, member.activity, outputRetry) {
        if (!selected) return@LaunchedEffect
        do {
            try {
                val next = withContext(Dispatchers.IO) { onMemberOutput(outputKey) }
                output = output.receive(outputKey, next)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                output = output.copy(failed = true)
            }
            outputReadOnce = true
            if (member.activity != "running" && member.activity != "stopping") break
            delay(900)
        } while (true)
    }
    TeamDetailRail {
        Column(verticalArrangement = Arrangement.spacedBy(TrailSpace.gap4)) {
            TeamHeading(stringResource(R.string.trail_team_permissions))
            member.description.takeIf(String::isNotBlank)?.let {
                TeamNote(stringResource(R.string.local_team_role_description, it))
            }
            TeamNote(stringResource(
                if (member.mutableToolsEnabled) R.string.local_team_permission_full else R.string.local_team_permission_limited,
            ))
            if (member.grantedExtensions.isNotEmpty()) TeamNote(stringResource(
                R.string.local_team_permission_grants, member.grantedExtensions.sorted().joinToString("、"),
            ))
        }

        TeamHeading(stringResource(R.string.trail_team_output))
        if (output.body.isNotBlank()) {
            TeamMemberWorksite(member, output.body)
        } else if (!output.failed) {
            TeamNote(stringResource(if (outputReadOnce) R.string.trail_team_no_output else R.string.common_loading))
        }
        if (output.failed) {
            TeamNote(stringResource(R.string.local_team_output_read_failed), TeamTone.Error)
            TrailButton(stringResource(R.string.common_retry), { outputRetry += 1 }, kind = TrailButtonKind.SECONDARY)
        }

        TeamHeading(stringResource(R.string.local_team_messages))
        Row(
            Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
        ) {
            TeamMessageField(draft, { draft = it }, stringResource(R.string.local_team_message_hint),
                enabled = selected && member.canReceiveMessage && !sending, modifier = Modifier.weight(1f))
            TrailIconAction(
                FeatherIcons.ArrowUp, stringResource(R.string.local_team_send_message),
                enabled = selected && member.canReceiveMessage && draft.isNotBlank() && !sending,
                onClick = {
                    val text = draft.trim()
                    if (!selected || !member.canReceiveMessage || text.isEmpty() || sending) return@TrailIconAction
                    sending = true
                    scope.launch {
                        val result = try {
                            onSendMemberMessage(member.id, text)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            LocalWorkUiActionResult(false, actionFailedText)
                        } finally {
                            sending = false
                        }
                        onFeedback(result.message)
                        if (result.accepted && draft.trim() == text) draft = ""
                    }
                },
            )
        }

        if (!member.canReceiveMessage) TeamNote(stringResource(R.string.local_team_message_unavailable))
        if (member.pendingMessageCount > 0) TeamNote(stringResource(
            R.string.local_team_member_pending_messages, member.pendingMessageCount,
        ))
        member.error?.takeIf(String::isNotBlank)?.let { TeamNote(it, TeamTone.Error) }
        val failed = member.phase == "failed" ||
            member.activity in setOf("failed", "interrupted", "cancelled", "killed", "disabled", "dismissed")
        if (failed || member.activity == "running") {
            TeamActions {
                if (failed) TrailButton(
                    stringResource(R.string.local_team_lead_recover), { onLeadFollowup(member.name) },
                    enabled = selected, kind = TrailButtonKind.QUIET,
                )
                if (member.activity == "running") TrailButton(
                    label = stringResource(if (stopping) R.string.local_team_state_stopping else R.string.local_team_stop_member),
                    onClick = {
                        if (!selected || stopping) return@TrailButton
                        stopping = true
                        scope.launch {
                            val result = try {
                                onStopMember(member.id)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                LocalWorkUiActionResult(false, actionFailedText)
                            } finally {
                                stopping = false
                            }
                            onFeedback(result.message)
                        }
                    },
                    enabled = selected && !stopping, kind = TrailButtonKind.DANGER,
                )
            }
        }
    }
}

@Composable
private fun TeamTaskRow(task: LocalAgentTeamTaskUiState) {
    var expanded by rememberSaveable(task.id) { mutableStateOf(false) }
    val pulse = rememberHapticPulse()
    val details = buildList {
        task.ownerName?.let { add(stringResource(R.string.local_team_owner, it)) }
        if (task.blockedByTitles.isNotEmpty()) add(stringResource(R.string.local_team_blocked_by, task.blockedByTitles.joinToString("、")))
        if (task.writeConflict) add(stringResource(R.string.local_team_write_conflict))
        if (task.description.isNotBlank()) add(task.description)
    }
    val tone = when (task.status) {
        "completed" -> TeamTone.Done
        "in_progress" -> TeamTone.Active
        else -> TeamTone.Neutral
    }
    TeamDisclosureRow(
        title = task.subject,
        supporting = details.firstOrNull().takeUnless { expanded },
        status = TeamStatus(taskStatusLabel(task), tone),
        expanded = expanded,
        icon = FeatherIcons.CheckSquare,
        onClick = if (details.isEmpty()) null else ({ pulse(); expanded = !expanded }),
    )
    if (expanded && details.isNotEmpty()) TeamDetailRail {
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(TrailSpace.gap4)) {
                details.forEach { TeamNote(it) }
            }
        }
    }
}

private fun onlyStandaloneAgents(team: LocalAgentTeamUiState): Boolean =
    team.members.isEmpty() && team.tasks.isEmpty() && team.failure == null && team.standaloneAgents.isNotEmpty()

@Composable
private fun teamTitle(team: LocalAgentTeamUiState): String =
    stringResource(if (onlyStandaloneAgents(team)) R.string.local_agent_children_title else R.string.local_team_title)

@Composable
private fun teamStatus(team: LocalAgentTeamUiState, launchPending: Boolean): TeamStatus = when {
    team.rebuilding -> TeamStatus(stringResource(R.string.local_team_rebuilding))
    launchPending && !team.visible ->
        TeamStatus(stringResource(R.string.local_team_assigning_tasks), TeamTone.Active)
    team.failure != null -> TeamStatus(stringResource(R.string.local_team_state_failed), TeamTone.Error)
    team.failedMemberCount > 0 ->
        TeamStatus(stringResource(R.string.local_team_failed_count, team.failedMemberCount), TeamTone.Error)
    team.provisioningMemberCount > 0 ->
        TeamStatus(stringResource(R.string.local_team_recruiting), TeamTone.Active)
    team.runningMemberCount > 0 ->
        TeamStatus(stringResource(R.string.local_team_running_count, team.runningMemberCount), TeamTone.Active)
    team.stoppingMemberCount > 0 ->
        TeamStatus(stringResource(R.string.local_team_stopping_count, team.stoppingMemberCount), TeamTone.Active)
    team.returnedMemberCount > 0 ->
        TeamStatus(stringResource(R.string.trail_team_review_count, team.returnedMemberCount), TeamTone.Review)
    team.members.isNotEmpty() && team.tasks.isEmpty() ->
        TeamStatus(stringResource(R.string.local_team_recruited_count, team.members.size))
    team.tasks.any { it.status == "pending" && it.ready && it.ownerName == null } ->
        TeamStatus(stringResource(R.string.local_team_assigning_members), TeamTone.Active)
    team.blockedTaskCount > 0 ->
        TeamStatus(stringResource(R.string.local_team_blocked_count, team.blockedTaskCount))
    team.tasks.isNotEmpty() && team.completedTaskCount == team.tasks.size ->
        TeamStatus(stringResource(R.string.local_team_all_completed), TeamTone.Done)
    team.members.isNotEmpty() ->
        TeamStatus(stringResource(R.string.local_team_waiting_task))
    team.standaloneAgents.isNotEmpty() -> {
        val tone = when {
            team.standaloneAgents.any { it.status == "failed" } -> TeamTone.Error
            team.standaloneAgents.any { it.status == "running" || it.status == "stopping" } -> TeamTone.Active
            team.standaloneAgents.all { it.status == "completed" } -> TeamTone.Done
            else -> TeamTone.Neutral
        }
        TeamStatus(stringResource(R.string.local_agent_children_count, team.standaloneAgents.size), tone)
    }
    else -> TeamStatus(stringResource(R.string.local_team_matching_members))
}

private fun teamMemberPriority(member: LocalAgentTeamMemberUiState): Int = when {
    member.phase == "disabled" || member.phase == "dismissed" -> 4
    member.awaitingReview -> 2
    member.activity == "running" || member.activity == "stopping" -> 0
    member.phase == "provisioning" -> 1
    member.activity == "idle" || member.activity == "dormant" || member.activity == "waiting" || member.activity == "active" -> 2
    member.activity == "completed" -> 3
    member.activity == "killed" || member.activity == "cancelled" || member.activity == "interrupted" -> 4
    member.phase == "failed" || member.activity == "failed" -> 5
    else -> 2
}

private fun memberTone(member: LocalAgentTeamMemberUiState): TeamTone = when {
    member.phase in setOf("disabled", "dismissed") -> TeamTone.Neutral
    member.phase == "failed" || member.activity == "failed" -> TeamTone.Error
    member.awaitingReview -> TeamTone.Review
    member.phase == "provisioning" || member.activity in setOf("running", "stopping") -> TeamTone.Active
    member.activity == "completed" -> TeamTone.Done
    else -> TeamTone.Neutral
}

@Composable
private fun memberStatusLabel(member: LocalAgentTeamMemberUiState): String = stringResource(
    when {
        member.phase == "disabled" -> R.string.local_team_state_disabled
        member.phase == "dismissed" -> R.string.local_team_state_dismissed
        member.phase == "failed" || member.activity == "failed" -> R.string.local_team_state_failed
        member.awaitingReview -> R.string.local_team_state_awaiting_review
        member.phase == "provisioning" -> R.string.local_team_state_booting
        member.activity == "stopping" -> R.string.local_team_state_stopping
        member.activity == "running" -> R.string.local_team_state_thinking
        member.activity == "completed" -> R.string.local_team_state_task_done
        member.activity == "killed" -> R.string.local_team_state_dismissed
        member.activity == "cancelled" || member.activity == "interrupted" -> R.string.local_team_state_stopped
        member.activity == "idle" || member.activity == "dormant" -> R.string.local_team_state_offwork
        else -> R.string.local_team_state_waiting
    },
)

@Composable
private fun taskStatusLabel(task: LocalAgentTeamTaskUiState): String = stringResource(
    when {
        task.status == "completed" -> R.string.local_team_task_completed
        task.status == "in_progress" -> R.string.local_team_task_running
        !task.ready && task.blockedByTitles.isNotEmpty() -> R.string.local_team_task_blocked
        else -> R.string.local_team_task_pending
    },
)

@Composable
private fun TeamActivityFeed(team: LocalAgentTeamUiState) {
    if (team.activities.isEmpty()) return
    val colors = LocalTrailColors.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    val label = stringResource(if (expanded) R.string.local_team_expanded else R.string.local_team_collapsed)
    Column {
        TrailRecordRow(onClick = { expanded = !expanded }, modifier = Modifier.semantics { stateDescription = label }) {
            Text(stringResource(R.string.app_team_activity_feed), Modifier.weight(1f).semantics { heading() },
                color = colors.text, style = TrailType.topBar.withTrailReadingWeight())
            TeamChevron(expanded)
        }
        team.activities.takeLast(if (expanded) 12 else 3).forEach { activity ->
            val status = when (activity.status) {
                "provisioning" -> R.string.local_team_recruiting
                "active" -> R.string.app_team_started
                "failed" -> R.string.app_team_failed
                "in_progress" -> R.string.app_team_task_started
                "completed" -> R.string.local_team_task_completed
                "deleted" -> R.string.app_team_task_removed
                "updated" -> R.string.app_team_task_updated
                "queued" -> R.string.app_team_message_queued
                "delivered" -> R.string.app_team_message_delivered
                else -> R.string.app_team_task_created
            }
            val tone = when (activity.status) {
                "failed" -> TeamTone.Error
                "provisioning", "in_progress" -> TeamTone.Active
                "completed" -> TeamTone.Done
                else -> TeamTone.Neutral
            }
            key(activity.sequence) {
                TrailRecordRow {
                    TeamStatusIcon(tone, FeatherIcons.Activity)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TrailSpace.gap4)) {
                        Text(
                            listOfNotNull(activity.memberName?.let { name ->
                                team.members.firstOrNull { it.name == name }?.friendlyName ?: name
                            }, stringResource(status)).joinToString(" · "),
                            style = TrailType.rowTitle.withTrailReadingWeight(), color = colors.text,
                        )
                        if (activity.title.isNotBlank()) TeamNote(
                            activity.title, maxLines = if (expanded) Int.MAX_VALUE else 2,
                        )
                    }
                }
                TrailRule()
            }
        }
    }
}

@Composable
private fun TeamMemberWorksite(member: LocalAgentTeamMemberUiState, output: String) {
    val colors = LocalTrailColors.current
    val clipboard = LocalClipboardManager.current
    var expanded by rememberSaveable(member.id, member.jobId) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8)) {
        SelectionContainer {
            Text(
                if (expanded) output else output.takeLast(1600),
                style = TrailType.body.withTrailReadingWeight(), color = colors.text,
                maxLines = if (expanded) Int.MAX_VALUE else 14, overflow = TextOverflow.Ellipsis,
            )
        }
        TeamActions {
            TrailButton(stringResource(if (expanded) R.string.local_team_collapse_output else R.string.local_team_expand_output),
                { expanded = !expanded }, kind = TrailButtonKind.SECONDARY)
            TrailButton(stringResource(R.string.common_copy), { clipboard.setText(AnnotatedString(output)) },
                kind = TrailButtonKind.QUIET)
        }
        TeamNote(stringResource(R.string.local_team_output_scope))
    }
}

/** Standalone controls use the same existing Job/Agent command owner. */
@Composable
private fun StandaloneAgentRow(
    agent: LocalAgentChildUiState,
    onOperation: suspend (String, UiWorkAgentOperation, String?) -> LocalWorkUiActionResult,
    onFeedback: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val failureLabel = stringResource(R.string.trail_team_child_failed)
    val closeFailure = stringResource(R.string.trail_team_child_close_failed)
    var expanded by rememberSaveable(agent.id) { mutableStateOf(false) }
    var draft by rememberSaveable(agent.id) { mutableStateOf("") }
    var detail by remember(agent.id) { mutableStateOf("") }
    var busy by remember(agent.id) { mutableStateOf(false) }
    var confirmClose by remember(agent.id) { mutableStateOf(false) }
    val tone = when (agent.status) {
        "running", "stopping" -> TeamTone.Active
        "completed" -> TeamTone.Done
        "failed" -> TeamTone.Error
        else -> TeamTone.Neutral
    }
    TeamDisclosureRow(
        title = agent.label, status = TeamStatus(standaloneAgentStatusLabel(agent.status), tone),
        icon = FeatherIcons.User, expanded = expanded, onClick = { expanded = !expanded },
    )
    if (expanded) TeamDetailRail {
        fun perform(operation: UiWorkAgentOperation, message: String? = null) {
            if (busy) return
            busy = true
            scope.launch {
                try {
                    val result = onOperation(agent.id, operation, message)
                    detail = result.message
                    if (result.accepted) onFeedback(result.message)
                    else onFeedback("操作未完成：" + result.message)
                    if (result.accepted && operation == UiWorkAgentOperation.SEND_MESSAGE) draft = ""
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    detail = failure.message ?: failureLabel
                    onFeedback("操作未完成：" + detail)
                } finally { busy = false }
            }
        }
        TeamActions {
            TrailButton(stringResource(R.string.trail_team_child_inspect), { perform(UiWorkAgentOperation.INSPECT) },
                enabled = !busy, kind = TrailButtonKind.SECONDARY)
            if (agent.status == "running") {
                TrailButton(stringResource(R.string.trail_team_child_pause), { perform(UiWorkAgentOperation.INTERRUPT) },
                    enabled = !busy && agent.continuable, kind = TrailButtonKind.QUIET)
            } else if (agent.canResume) {
                TrailButton(stringResource(R.string.trail_team_child_resume), { perform(UiWorkAgentOperation.RESUME) },
                    enabled = !busy, kind = TrailButtonKind.QUIET)
            }
            TrailButton(stringResource(R.string.common_close), { confirmClose = true },
                enabled = !busy, kind = TrailButtonKind.DANGER)
        }
        TeamMessageField(draft, { draft = it }, stringResource(R.string.trail_team_child_message), !busy && agent.canMessage)
        TrailButton(stringResource(R.string.trail_team_child_send),
            { perform(UiWorkAgentOperation.SEND_MESSAGE, draft) }, enabled = draft.isNotBlank() && !busy && agent.canMessage)
        if (detail.isNotBlank()) SelectionContainer { TeamNote(detail) }
    }
    if (confirmClose) {
        SyDialog(title = stringResource(R.string.trail_team_child_close_title), onDismiss = { if (!busy) confirmClose = false }) {
            TeamNote(stringResource(R.string.trail_team_child_close_body, agent.label))
            TeamActions(end = true) {
                TrailButton(stringResource(R.string.common_cancel), { confirmClose = false }, kind = TrailButtonKind.QUIET)
                TrailButton(stringResource(R.string.trail_team_child_close_confirm), onClick = {
                    confirmClose = false
                    if (!busy) {
                        busy = true
                        scope.launch {
                            try {
                                val result = onOperation(agent.id, UiWorkAgentOperation.CLOSE, null)
                                detail = result.message
                                onFeedback(if (result.accepted) result.message else "操作未完成：" + result.message)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                detail = failure.message ?: closeFailure
                                onFeedback("操作未完成：" + detail)
                            } finally { busy = false }
                        }
                    }
                }, kind = TrailButtonKind.DANGER)
            }
        }
    }
}

@Composable
private fun standaloneAgentStatusLabel(status: String): String = stringResource(
    when (status) {
        "running" -> R.string.local_team_state_thinking
        "stopping" -> R.string.local_team_state_stopping
        "waiting_slice", "waiting" -> R.string.local_team_state_waiting
        "dormant", "idle" -> R.string.local_team_state_offwork
        "interrupted", "cancelled" -> R.string.local_team_state_stopped
        "completed" -> R.string.local_team_state_task_done
        "failed" -> R.string.local_team_state_failed
        "killed" -> R.string.local_team_state_dismissed
        else -> R.string.local_team_state_waiting
    },
)

@Composable
private fun TeamDisclosureRow(
    title: String,
    status: TeamStatus,
    icon: ImageVector,
    expanded: Boolean,
    onClick: (() -> Unit)?,
    supporting: String? = null,
) {
    val colors = LocalTrailColors.current
    val state = stringResource(if (expanded) R.string.local_team_expanded else R.string.local_team_collapsed)
    val disclosure = if (onClick == null) Modifier else Modifier.semantics { stateDescription = state }
    TrailRecordRow(modifier = disclosure, onClick = onClick) {
        TeamStatusIcon(status.tone, icon)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TrailSpace.gap4)) {
            Text(title, color = colors.text, style = TrailType.rowTitle.withTrailReadingWeight())
            TeamStatusText(status)
            if (supporting != null) TeamNote(supporting, maxLines = if (expanded) Int.MAX_VALUE else 2)
        }
        if (onClick != null) TeamChevron(expanded)
    }
}

@Composable
private fun TeamDetailRail(content: @Composable () -> Unit) {
    val colors = LocalTrailColors.current
    Column(
        Modifier.fillMaxWidth().background(colors.surface)
            .drawBehind {
                val stroke = 2.dp.toPx()
                val inlineStart = if (layoutDirection == LayoutDirection.Ltr) stroke / 2 else size.width - stroke / 2
                drawLine(colors.traceRule, Offset(inlineStart, 0f), Offset(inlineStart, size.height), stroke)
            }
            .padding(horizontal = TrailSpace.gap12, vertical = TrailSpace.gap16),
        verticalArrangement = Arrangement.spacedBy(TrailSpace.gap12),
    ) { content() }
}

@Composable
private fun TeamHeading(text: String) {
    Text(text, modifier = Modifier.semantics { heading() },
        style = TrailType.topBar.withTrailReadingWeight(), color = LocalTrailColors.current.text)
}

@Composable
private fun TeamNote(text: String, tone: TeamTone = TeamTone.Neutral, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    val colors = LocalTrailColors.current
    Text(text, modifier, color = if (tone == TeamTone.Error) colors.danger else colors.supporting,
        style = TrailType.support.withTrailReadingWeight(), maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun TeamStatusText(status: TeamStatus) {
    val colors = LocalTrailColors.current
    val badge = if (status.tone == TeamTone.Review) {
        Modifier.clip(RoundedCornerShape(6.dp)).background(colors.attention)
            .padding(horizontal = TrailSpace.gap8, vertical = TrailSpace.gap4)
    } else Modifier
    val ink = when (status.tone) {
        TeamTone.Active, TeamTone.Done -> colors.accentStrong
        TeamTone.Review -> colors.attentionInk
        TeamTone.Error -> colors.danger
        TeamTone.Neutral -> colors.supporting
    }
    Text(status.label, badge, color = ink, style = TrailType.support.withTrailReadingWeight())
}

@Composable
private fun TeamStatusIcon(tone: TeamTone, neutral: ImageVector) {
    val colors = LocalTrailColors.current
    val icon = when (tone) {
        TeamTone.Review -> FeatherIcons.Clock
        TeamTone.Active -> FeatherIcons.Activity
        TeamTone.Error -> FeatherIcons.AlertTriangle
        TeamTone.Done -> FeatherIcons.Check
        TeamTone.Neutral -> neutral
    }
    val tint = when (tone) {
        TeamTone.Error -> colors.danger
        TeamTone.Neutral, TeamTone.Review -> colors.supporting
        else -> colors.accent
    }
    Icon(icon, contentDescription = null, Modifier.size(TrailSpace.icon), tint = tint)
}

@Composable
private fun TeamChevron(expanded: Boolean) {
    Icon(if (expanded) FeatherIcons.ChevronDown else FeatherIcons.ChevronRight,
        contentDescription = null, Modifier.size(TrailSpace.icon), tint = LocalTrailColors.current.supporting)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TeamActions(end: Boolean = false, content: @Composable RowScope.() -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8, if (end) Alignment.End else Alignment.Start),
        verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
    ) { content() }
}

@Composable
private fun TeamMessageField(
    value: String, onChange: (String) -> Unit, hint: String, enabled: Boolean, modifier: Modifier = Modifier,
) {
    val colors = LocalTrailColors.current
    SyTextField(
        value, onChange, modifier = modifier.fillMaxWidth().semantics { contentDescription = hint },
        enabled = enabled, singleLine = true,
        textStyle = TrailType.body.withTrailReadingWeight(),
        placeholder = { Text(hint, style = TrailType.support.withTrailReadingWeight(), color = colors.supporting) },
        shape = RoundedCornerShape(TrailSpace.radiusControl),
        colors = OutlinedTextFieldDefaults.colors(
            cursorColor = colors.accent,
            focusedContainerColor = colors.paper,
            unfocusedContainerColor = colors.paper,
            disabledContainerColor = colors.surface,
            focusedBorderColor = colors.focus,
            unfocusedBorderColor = colors.outline,
            disabledBorderColor = colors.divider,
        ),
        flat = true,
    )
}
