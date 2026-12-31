package com.labteto.dshmobile.ui.screens.local

import kotlinx.coroutines.delay
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Rect
import androidx.compose.foundation.rememberScrollState
import kotlin.math.abs
import com.shenyan.designsystem.components.SyFlatSurface
import com.labteto.dshmobile.ui.components.FeatherIcons
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Alignment
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.style.TextOverflow
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.components.TrailRule
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.labteto.dshmobile.uicontract.UiCommandReceipt
import com.labteto.dshmobile.uicontract.UiQueuedUserCommand
import com.labteto.dshmobile.uicontract.UiQueuedUserPort
import com.labteto.dshmobile.uicontract.UiQueuedUserSnapshot
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet
import com.shenyan.designsystem.components.SyTextField
import com.shenyan.designsystem.foundation.SyMetric
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Reorder only the snapshot that the owner showed when the gesture started. */
internal fun reorderedQueueIds(ids: List<String>, fromId: String, toId: String): List<String>? {
    val from = ids.indexOf(fromId)
    val to = ids.indexOf(toId)
    if (from < 0 || to < 0 || from == to) return null
    return ids.toMutableList().apply { add(to, removeAt(from)) }
}

/** Read-only queue view with exact session identity passed back to each owner mutation. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LocalQueuedUserQueueSheet(
    port: UiQueuedUserPort,
    sessionId: String,
    queuedCount: Int,
    onDismiss: () -> Unit,
) {
    var snapshot by remember(port, sessionId) {
        mutableStateOf(UiQueuedUserSnapshot(null, emptyList()))
    }
    var busy by remember(port, sessionId) { mutableStateOf(false) }
    var error by remember(port, sessionId) { mutableStateOf<String?>(null) }
    var confirmRemoval by rememberSaveable(sessionId) { mutableStateOf<String?>(null) }
    var editing by remember(port, sessionId) { mutableStateOf<UiQueuedUserCommand.Edit?>(null) }
    var editingText by remember(port, sessionId) { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val palette = LocalTrailColors.current

    suspend fun refresh() {
        val updated = withContext(Dispatchers.IO) { port.snapshot() }
        if (updated.identity?.sessionId == sessionId) {
            snapshot = updated
        } else {
            snapshot = UiQueuedUserSnapshot(null, emptyList())
            error = "会话已切换，请关闭此队列面板"
        }
    }

    LaunchedEffect(port, sessionId, queuedCount) { refresh() }

    fun change(action: (com.labteto.dshmobile.uicontract.UiSessionIdentity) -> UiCommandReceipt) {
        val identity = snapshot.identity ?: return
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { action(identity) }
                when (result) {
                    UiCommandReceipt.Accepted -> {
                        confirmRemoval = null
                        refresh()
                    }
                    is UiCommandReceipt.Rejected -> error = "会话或任务状态已变化，请重新打开队列"
                    is UiCommandReceipt.Failed -> error = result.message
                    else -> error = "此操作未被接纳，请刷新队列后重试"
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: "排队操作失败"
            } finally {
                busy = false
            }
        }
    }

    // Keep the editor outside the row's lifetime: the queue can advance while the user types.
    @Composable
    fun QueueEditor(original: UiQueuedUserCommand.Edit) {
        TrailRule()
        Text("编辑待发消息", style = TrailType.rowTitle.withTrailReadingWeight(), color = palette.text,
            modifier = Modifier.semantics { heading() })
        val stale = snapshot.identity != original.identity || snapshot.inputs.none {
            it.id == original.messageId && it.editRevision == original.expectedRevision
        }
        if (stale) {
            Text("消息已变更或不再排队。修改没有提交，可复制后取消编辑。",
                style = TrailType.support.withTrailReadingWeight(), color = palette.danger)
        }
        SyTextField(
            value = editingText,
            onValueChange = { editingText = it },
            modifier = Modifier.fillMaxWidth().testTag("queue-edit-text"),
            minLines = 2,
            maxLines = 6,
            enabled = !busy,
        )
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(TrailSpace.gap4),
        ) {
            TrailButton(
                label = "取消编辑",
                onClick = { editing = null; editingText = ""; error = null },
                enabled = !busy,
                kind = TrailButtonKind.QUIET,
            )
            TrailButton(
                label = "保存到队列",
                onClick = {
                    if (busy || stale || editing !== original) return@TrailButton
                    val nextText = editingText
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            val result = withContext(Dispatchers.IO) { port.edit(original.copy(text = nextText)) }
                            when (result) {
                                UiCommandReceipt.Accepted, UiCommandReceipt.OutcomeUnknown -> {
                                    editing = null
                                    editingText = ""
                                    refresh()
                                    if (result == UiCommandReceipt.OutcomeUnknown) {
                                        error = "修改已持久保存，请核对恢复后的会话状态"
                                    }
                                }
                                is UiCommandReceipt.Failed -> error = result.message
                                else -> {
                                    refresh()
                                    if (snapshot.inputs.any { it.editRevision == original.expectedRevision }) {
                                        error = "当前无法保存这条消息，请稍后重试"
                                    }
                                }
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            error = failure.message ?: "保存排队消息失败"
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = !busy && !stale && editingText.isNotBlank() && editingText.trim() != original.text.trim(),
            )
        }
    }

    val bodyScroll = rememberScrollState()
    var viewport by remember { mutableStateOf(Rect.Zero) }
    var pointerY by remember { mutableStateOf(0f) }
    val edge = with(LocalDensity.current) { 38.dp.toPx() }
    val step = with(LocalDensity.current) { 9.dp.toPx() }
    val itemCenters = remember(port, sessionId) { mutableStateMapOf<String, Float>() }
    val ids = snapshot.inputs.map { it.id }
    val currentSnapshot by rememberUpdatedState(snapshot)
    val currentBusy by rememberUpdatedState(busy)
    var draggedId by remember(port, sessionId) { mutableStateOf<String?>(null) }
    var dropTarget by remember(port, sessionId) { mutableStateOf<String?>(null) }
    LaunchedEffect(ids) {
        itemCenters.keys.retainAll(ids.toSet())
    }
    fun updateDropTarget() {
        dropTarget = currentSnapshot.inputs.mapNotNull { input ->
            itemCenters[input.id]?.let { center -> input.id to abs(center - pointerY) }
        }.minByOrNull { it.second }?.first
    }
    LaunchedEffect(draggedId, bodyScroll) {
        while (draggedId != null) {
            val delta = when {
                viewport.height <= edge * 2 -> 0f
                pointerY < viewport.top + edge -> -step
                pointerY > viewport.bottom - edge -> step
                else -> 0f
            }
            if (delta != 0f) {
                bodyScroll.dispatchRawDelta(delta)
                updateDropTarget()
            }
            delay(16)
        }
    }

    val move by rememberUpdatedState<(String, String) -> Unit> { from, to ->
        val next = reorderedQueueIds(snapshot.inputs.map { it.id }, from, to) ?: return@rememberUpdatedState
        change { identity -> port.reorder(identity, next) }
    }

    SyResponsiveSheet(
        title = "待执行消息",
        onDismiss = { if (!busy) onDismiss() },
        dismissEnabled = !busy,
        scrollable = true,
        useSnapStops = true,
        bodyScrollState = bodyScroll,
        bodyViewport = Modifier.onGloballyPositioned { viewport = it.boundsInRoot() },
    ) {
        Text(
            "可以调整尚未开始执行的消息。运行中的操作会继续进行。",
            style = TrailType.support.withTrailReadingWeight(),
            color = palette.supporting,
        )
        error?.let {
            Text(it, style = TrailType.support.withTrailReadingWeight(), color = palette.danger)
        }
        val rendered = snapshot
        val opened = editing
        if (opened != null && rendered.inputs.none { it.id == opened.messageId }) QueueEditor(opened)
        if (rendered.identity == null && error == null) {
            Text("正在核对当前队列…", modifier = Modifier.composerPoliteFeedback(),
                style = TrailType.support.withTrailReadingWeight(), color = palette.supporting)
        } else if (rendered.identity != null) {
            if (rendered.inputs.isEmpty()) Text("目前没有等待执行的用户消息",
                style = TrailType.support.withTrailReadingWeight(), color = palette.supporting)
            else Text("待发 ${rendered.inputs.size} 项", modifier = Modifier.semantics { heading() },
                style = TrailType.title.withTrailReadingWeight(), color = palette.text)
        }
        rendered.inputs.forEachIndexed { index, input ->
            androidx.compose.runtime.key(input.id) {
                var handleCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
                SyFlatSurface(
                    modifier = Modifier.fillMaxWidth().onGloballyPositioned {
                        val row = it.boundsInRoot()
                        if (row.height > 0f) itemCenters[input.id] = row.center.y
                        else itemCenters.remove(input.id)
                    },
                    shape = RoundedCornerShape(TrailSpace.radiusControl),
                    color = if (input.id == dropTarget && draggedId != null) palette.trace else palette.surface,
                ) {
                Column(
                    Modifier.fillMaxWidth().padding(TrailSpace.gap8),
                    verticalArrangement = Arrangement.spacedBy(TrailSpace.gap4),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("第 ${index + 1} 项", style = TrailType.metadata.withTrailReadingWeight(),
                                color = palette.supporting)
                            Text(input.preview.take(4_096).ifBlank { "附件消息" },
                                style = TrailType.body.withTrailReadingWeight(), color = palette.text,
                                maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                        Box(
                            Modifier.size(SyMetric.touch).testTag("queue-drag-${input.id}")
                                .onGloballyPositioned { handleCoordinates = it }
                                .semantics {
                                    contentDescription = "拖动把手调整顺序，也可用上移和下移"
                                    val targetIndex = dropTarget?.let(ids::indexOf) ?: -1
                                    if (draggedId == input.id && targetIndex >= 0) {
                                        stateDescription = "将移到第 ${targetIndex + 1} 项"
                                    }
                                }
                                .pointerInput(input.id, sessionId, port) {
                                    var startIds = emptyList<String>()
                                    var startIdentity = currentSnapshot.identity
                                    detectVerticalDragGestures(
                                        onDragStart = { position ->
                                            val rootY = handleCoordinates?.takeIf { it.isAttached }
                                                ?.localToRoot(position)?.y
                                            if (!currentBusy && rootY != null && currentSnapshot.identity != null) {
                                                startIds = currentSnapshot.inputs.map { it.id }
                                                startIdentity = currentSnapshot.identity
                                                pointerY = rootY
                                                draggedId = input.id
                                                dropTarget = input.id
                                            }
                                        },
                                        onDragEnd = {
                                            if (draggedId == input.id) updateDropTarget()
                                            val to = dropTarget
                                            val live = currentSnapshot
                                            if (draggedId == input.id && !currentBusy && to != null &&
                                                live.identity == startIdentity && live.inputs.map { it.id } == startIds
                                            ) {
                                                move(input.id, to)
                                            }
                                            draggedId = null
                                            dropTarget = null
                                        },
                                        onDragCancel = { draggedId = null; dropTarget = null },
                                    ) { change, _ ->
                                        if (draggedId == input.id && !currentBusy) {
                                            handleCoordinates?.takeIf { it.isAttached }?.let { coordinates ->
                                                pointerY = coordinates.localToRoot(change.position).y
                                                updateDropTarget()
                                            }
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(FeatherIcons.Menu, null, tint = palette.supporting)
                        }
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap4),
                        verticalArrangement = Arrangement.spacedBy(TrailSpace.gap4),
                    ) {
                        TrailButton(
                            label = "上移",
                            onClick = { move(input.id, snapshot.inputs[index - 1].id) },
                            enabled = !busy && index > 0,
                            kind = TrailButtonKind.SECONDARY,
                        )
                        TrailButton(
                            label = "下移",
                            onClick = { move(input.id, snapshot.inputs[index + 1].id) },
                            enabled = !busy && index < snapshot.inputs.lastIndex,
                            kind = TrailButtonKind.SECONDARY,
                        )
                        TrailButton(
                            label = "编辑",
                            onClick = {
                                val identity = rendered.identity ?: return@TrailButton
                                if (busy || editing != null) return@TrailButton
                                editing = UiQueuedUserCommand.Edit(identity, input.id, input.editRevision, input.preview)
                                editingText = input.preview
                                confirmRemoval = null
                                error = null
                            },
                            enabled = !busy && opened == null,
                            kind = TrailButtonKind.QUIET,
                        )
                        TrailButton(
                            label = if (confirmRemoval == input.id) "确定移除" else "移除",
                            onClick = {
                                if (confirmRemoval != input.id) {
                                    confirmRemoval = input.id
                                } else change { identity -> port.remove(identity, input.id) }
                            },
                            enabled = !busy && opened == null,
                            kind = if (confirmRemoval == input.id) TrailButtonKind.DANGER else TrailButtonKind.QUIET,
                        )
                    }
                    if (opened != null && opened.messageId == input.id) QueueEditor(opened)
                    }
                }
            }
        }
    }
}
