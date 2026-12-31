package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.labteto.dshmobile.ui.shenyan.SyDialog
import com.shenyan.designsystem.components.SyTextField
import com.shenyan.designsystem.components.SySwitchControl
import com.shenyan.designsystem.components.SySliderControl
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import com.labteto.dshmobile.uicontract.UiCommandRejection
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.components.TrailRule
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.labteto.dshmobile.uicontract.DeleteUiDocumentCommand
import com.labteto.dshmobile.uicontract.EditUiDocumentChartPointCommand
import com.labteto.dshmobile.uicontract.EditUiDocumentTableCellCommand
import com.labteto.dshmobile.uicontract.EditUiDocumentTextCommand
import com.labteto.dshmobile.uicontract.GenerateLocalUiDocumentCommand
import com.labteto.dshmobile.uicontract.GenerateUiDocumentCommand
import com.labteto.dshmobile.uicontract.UiDocument
import com.labteto.dshmobile.uicontract.MediaUiPort
import com.labteto.dshmobile.uicontract.UiDocumentFormUiPort
import com.labteto.dshmobile.uicontract.UiDocumentFormKey
import com.labteto.dshmobile.uicontract.fieldRetention
import com.labteto.dshmobile.uicontract.UiDocumentAction
import com.labteto.dshmobile.uicontract.UiDocumentActionRequest
import com.labteto.dshmobile.uicontract.UiDocumentBinding
import com.labteto.dshmobile.uicontract.UiDocumentBoundValue
import com.labteto.dshmobile.uicontract.UiDocumentNode
import com.labteto.dshmobile.uicontract.UiDocumentReceipt
import com.labteto.dshmobile.uicontract.UiDocumentSnapshot
import com.labteto.dshmobile.uicontract.UiDocumentUiPort
import com.labteto.dshmobile.uicontract.UiLocalDocumentTemplate
import com.labteto.dshmobile.uicontract.UiSessionIdentity
import com.labteto.dshmobile.uicontract.initialFields
import com.labteto.dshmobile.uicontract.calculateUiDocumentValue
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonSize
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet
import com.shenyan.designsystem.foundation.LocalSyColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * V6-native rendering of durable interactive documents. The Session/Work Owner performs
 * every revision, identity, approval and submission check; document nodes are display data.
 */
@Composable
internal fun NativeV6DocumentsSheet(
    port: UiDocumentUiPort,
    forms: UiDocumentFormUiPort,
    media: MediaUiPort,
    identity: () -> UiSessionIdentity?,
    currentMessageId: () -> String?,
    workMode: Boolean,
    onPreparedDraft: () -> Unit,
    onDismiss: () -> Unit,
) {
    val snapshot by port.snapshots.collectAsStateWithLifecycle(initialValue = port.snapshot())
    val scope = rememberCoroutineScope()
    val trail = LocalTrailColors.current
    val current = identity()
    val sourceMessageId = if (current != null) currentMessageId() else null
    val items = snapshot.documents.filter { it.document.source.sessionId == current?.sessionId &&
        !it.document.documentId.startsWith("work-live:") }
    var prompt by remember(current?.sessionId) { mutableStateOf("") }
    var modelConsent by remember(current, workMode) { mutableStateOf<Pair<String, String>?>(null) }
    var notice by remember(current?.sessionId) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun doCommand(block: suspend () -> UiDocumentReceipt) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val receipt = withContext(Dispatchers.IO) { block() }
                notice = when (receipt) {
                    UiDocumentReceipt.DraftPrepared -> {
                        onPreparedDraft()
                        "已放入输入框，等待确认发送"
                    }
                    is UiDocumentReceipt.Published -> "文档已保存"
                    UiDocumentReceipt.Deleted -> "文档已删除，原会话消息仍保留"
                    is UiDocumentReceipt.Failed -> receipt.message ?: "操作失败"
                    is UiDocumentReceipt.Rejected -> "操作被拒绝：${receipt.reason}"
                    is UiDocumentReceipt.InvalidFields -> "请检查输入：${receipt.fieldIds.joinToString()}"
                    is UiDocumentReceipt.Fallback -> receipt.text
                    is UiDocumentReceipt.OwnerReceipt -> nativeV6DocumentReceiptMessage(receipt)
                    UiDocumentReceipt.NavigationRequested -> "已请求打开原生页面"
                    UiDocumentReceipt.AdditionalRequestConsentRequired -> "需要确认额外模型请求"
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                notice = failure.message ?: "文档操作失败"
            } finally {
                busy = false
            }
        }
    }

    SyResponsiveSheet(
        "交互文档", onDismiss = onDismiss,
        subtitle = "此会话中产生的文档、表单和预览", scrollable = true, scrollBodyHeightFraction = .78f,
    ) {
        if (snapshot.generating || busy) Text(
            if (snapshot.generating) "正在生成文档…" else "正在处理文档…",
            style = TrailType.support.withTrailReadingWeight(), color = trail.accentStrong,
            modifier = Modifier.composerPoliteFeedback(),
        )
        snapshot.error?.let { Text("文档读取失败：$it", color = trail.danger,
            style = TrailType.support.withTrailReadingWeight(), modifier = Modifier.composerPoliteFeedback()) }
        notice?.let { Text(it, color = trail.supporting, style = TrailType.support.withTrailReadingWeight(),
            modifier = Modifier.composerPoliteFeedback()) }
        val canCreate = current != null && sourceMessageId != null
        if (items.isEmpty() && !snapshot.generating && snapshot.error == null) {
            Text(documentEmptyHint(canCreate), color = trail.supporting, style = TrailType.body.withTrailReadingWeight())
        }
        if (items.isNotEmpty()) Text("已保存文档", modifier = Modifier.semantics { heading() },
            color = trail.text, style = TrailType.title.withTrailReadingWeight())
            items.forEach { item ->
                key(item.document.source.sessionId, item.document.documentId) {
                NativeV6DocumentCard(
                    item = item,
                    forms = forms,
                    media = media,
                    enabled = !busy && current != null,
                    onAction = { actionId, fields, confirmed ->
                        val id = identity()
                        if (id != null) {
                            doCommand { port.submit(id, UiDocumentActionRequest(
                                item.document.documentId, item.document.revision,
                                item.document.source, actionId, fields, confirmed,
                            )) }
                        } else notice = "会话已变化，请重新打开文档"
                    },
                    onDelete = {
                        val id = identity()
                        if (id != null) doCommand {
                            val receipt = port.delete(DeleteUiDocumentCommand(
                                id, item.document.documentId, item.document.revision,
                                item.document.source,
                            ))
                            if (receipt == UiDocumentReceipt.Deleted) {
                                forms.forgetDocument(UiDocumentFormKey(
                                    item.document.source.sessionId, item.document.documentId, item.document.revision))
                            }
                            receipt
                        }
                    },
                    onEdit = { target, value ->
                        val doc = item.document
                        if (current == null || identity() != current) {
                            UiDocumentReceipt.Rejected(UiCommandRejection.STALE_IDENTITY)
                        } else when (target) {
                            is NativeDocumentEdit.TextNode -> port.replaceText(EditUiDocumentTextCommand(
                                current, doc.documentId, doc.revision, doc.source, target.id, value,
                            ))
                            is NativeDocumentEdit.TableCell -> port.replaceTableCell(EditUiDocumentTableCellCommand(
                                current, doc.documentId, doc.revision, doc.source, target.id, target.row, target.column, value,
                            ))
                            is NativeDocumentEdit.ChartPoint -> port.replaceChartPoint(EditUiDocumentChartPointCommand(
                                current, doc.documentId, doc.revision, doc.source, target.id, target.index, value.toDouble(),
                            ))
                        }.also { receipt ->
                            if (receipt is UiDocumentReceipt.Published) notice = "文档已保存"
                        }
                    },
                )
                }
            }
            if (current != null && sourceMessageId != null) {
                val msg = sourceMessageId
                if (items.isNotEmpty()) TrailRule()
                Text("从回复创建", modifier = Modifier.semantics { heading() },
                    style = TrailType.title.withTrailReadingWeight(), color = trail.text)
                Text("来源：最近一条助手回复。下方两个本地模板均不调用模型。",
                    style = TrailType.support.withTrailReadingWeight(), color = trail.supporting)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TrailButton("本地状态卡", onClick = {
                        doCommand { port.generateLocal(GenerateLocalUiDocumentCommand(
                            current, workMode, msg, UiLocalDocumentTemplate.STATUS)) }
                    }, enabled = !busy, kind = TrailButtonKind.SECONDARY)
                    TrailButton("回复表单", onClick = {
                        doCommand { port.generateLocal(GenerateLocalUiDocumentCommand(
                            current, workMode, msg, UiLocalDocumentTemplate.REPLY_FORM)) }
                    }, enabled = !busy, kind = TrailButtonKind.SECONDARY)
                }
                SyTextField(
                    value = prompt, onValueChange = { prompt = it },
                    label = { Text("需要生成的交互文档") },
                    modifier = Modifier.fillMaxWidth(), maxLines = 3,
                )
                TrailButton("请求模型生成文档", onClick = { modelConsent = msg to prompt.trim() },
                    enabled = !busy && !snapshot.generating && prompt.isNotBlank(), modifier = Modifier.fillMaxWidth(),
                    kind = TrailButtonKind.QUIET)
            }
    }
    val review = modelConsent
    if (review != null && current != null) {
        SyDialog(title = "确认额外模型调用", onDismiss = { modelConsent = null }) {
            Text("将根据最近一条助手回复和以下要求额外请求一次模型，可能产生费用。",
                style = TrailType.support.withTrailReadingWeight(), color = trail.supporting)
            Text(review.second, style = TrailType.body.withTrailReadingWeight(), color = trail.text)
            SyButton("确认生成", enabled = !busy && !snapshot.generating, onClick = {
                if (modelConsent !== review || busy) return@SyButton
                modelConsent = null
                if (identity() != current || currentMessageId() != review.first) {
                    notice = "会话或来源回复已变化，未发起生成。请重新确认。"
                    return@SyButton
                }
                doCommand { port.generate(GenerateUiDocumentCommand(current, workMode, review.first,
                    review.second, acknowledgedAdditionalModelRequest = true)) }
            })
            SyButton("取消", onClick = { modelConsent = null }, variant = SyButtonVariant.Ghost)
        }
    }
}

@Composable
private fun NativeV6DocumentCard(
    item: UiDocumentSnapshot,
    forms: UiDocumentFormUiPort,
    media: MediaUiPort,
    enabled: Boolean,
    onAction: (String, Map<String, String>, Boolean) -> Unit,
    onDelete: () -> Unit,
    onEdit: suspend (NativeDocumentEdit, String) -> UiDocumentReceipt,
) {
    val doc = item.document
    val trail = LocalTrailColors.current
    val formKey = remember(doc.documentId, doc.revision, doc.source.sessionId) {
        UiDocumentFormKey(doc.source.sessionId, doc.documentId, doc.revision)
    }
    val persisted by forms.values.collectAsStateWithLifecycle()
    val fields = doc.initialFields() + persisted[formKey].orEmpty()
    DisposableEffect(formKey) {
        forms.bindRetention(formKey, doc.fieldRetention())
        onDispose { forms.releaseRetention(formKey) }
    }
    var confirmAction by remember(doc.documentId, doc.revision) { mutableStateOf<String?>(null) }
    var confirmDelete by remember(doc.documentId, doc.revision) { mutableStateOf(false) }
    var edit by remember(doc.documentId) { mutableStateOf<NativeDocumentEdit?>(null) }
    var editValue by remember(doc.documentId) { mutableStateOf("") }
    var editRevision by remember(doc.documentId) { mutableStateOf(doc.revision) }
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TrailRule()
        Text(doc.title, modifier = Modifier.semantics { heading() },
            color = trail.text, style = TrailType.title.withTrailReadingWeight())
        item.recoveryNotice?.let { Text(it, color = trail.supporting,
            style = TrailType.support.withTrailReadingWeight()) }
        doc.nodes.forEach { node ->
            NativeV6DocumentNode(
                node = node,
                item = item,
                fields = fields,
                enabled = enabled,
                onFieldChange = { id, value -> forms.update(formKey, id, value) },
                media = media,
                onEdit = { target, value -> edit = target; editValue = value; editRevision = doc.revision },
                onAction = { actionId ->
                    val action = doc.actions.firstOrNull { it.id == actionId }
                    if (action is UiDocumentAction.SendUserInput && action.submit ||
                        action is UiDocumentAction.AnswerApproval) confirmAction = actionId
                    else onAction(actionId, fields.toMap(), false)
                },
            )
        }
        if (!doc.documentId.startsWith("work-live:") && item.recoveryNotice == null) {
            SyButton("删除文档", onClick = { confirmDelete = true },
                enabled = enabled, size = SyButtonSize.Small, variant = SyButtonVariant.Ghost)
        }
    }
    if (confirmAction != null) {
        val id = requireNotNull(confirmAction)
        SyDialog(title = "确认文档操作", onDismiss = { confirmAction = null }) {
    Text("该操作会向当前会话提交输入或处理审批，请确认。")
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        SyButton("取消", onClick = { confirmAction = null },
                variant = SyButtonVariant.Ghost)
        SyButton("确认执行", onClick = {
                confirmAction = null
                onAction(id, fields.toMap(), true)
            })
    }
}
    }
    if (confirmDelete) {
        SyDialog(title = "删除交互文档？", onDismiss = { confirmDelete = false }) {
    Text("仅删除这份文档，不会删除原会话消息。")
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        SyButton("取消", onClick = { confirmDelete = false },
                variant = SyButtonVariant.Ghost)
        SyButton("确认删除", onClick = {
                confirmDelete = false
                onDelete()
            })
    }
}
    }
    edit?.let { target ->
        NativeDocumentEditDialog(doc.documentId, target, editValue,
            current = enabled && doc.revision == editRevision,
            onClose = { edit = null },
            onSave = { value -> onEdit(target, value) })
    }
}

@Composable
private fun NativeV6DocumentNode(
    node: UiDocumentNode,
    item: UiDocumentSnapshot,
    fields: Map<String, String>,
    enabled: Boolean,
    onFieldChange: (String, String) -> Unit,
    media: MediaUiPort,
    onEdit: (NativeDocumentEdit, String) -> Unit,
    onAction: (String) -> Unit,
) {
    val colors = LocalSyColors.current
    when (node) {
        is UiDocumentNode.Text -> {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(node.text, modifier = Modifier.weight(1f), color = colors.textSecondary)
                if (enabled) SyButton("修改", onClick = {
                    onEdit(NativeDocumentEdit.TextNode(node.id), node.text)
                }, size = SyButtonSize.Small, variant = SyButtonVariant.Ghost)
            }
        }
        is UiDocumentNode.BoundText -> {
            val value = when (val state = item.bindings[node.binding]) {
                is UiDocumentBoundValue.Text -> state.value
                is UiDocumentBoundValue.Count -> state.value.toString()
                is UiDocumentBoundValue.Phase -> state.value.name
                else -> "暂不可用"
            }
            Text("${node.label}：$value", color = colors.textSecondary)
        }
        is UiDocumentNode.Field -> SyTextField(
            value = fields[node.id] ?: node.initial,
            onValueChange = { onFieldChange(node.id, it) },
            label = { Text(node.label) }, modifier = Modifier.fillMaxWidth(),
            maxLines = if (node.multiline) 5 else 1, enabled = enabled,
        )
        is UiDocumentNode.Select -> NativeV6CompactSelect(
            node = node, fields = fields, enabled = enabled, onFieldChange = onFieldChange,
        )
        is UiDocumentNode.Switch -> Row {
            Text(node.label, modifier = Modifier.weight(1f), color = colors.textSecondary)
            SySwitchControl(checked = (fields[node.id] ?: node.initial.toString()) == "true",
                onCheckedChange = { onFieldChange(node.id, it.toString()) }, enabled = enabled)
        }
        is UiDocumentNode.Slider -> Column {
            val value = fields[node.id]?.toDoubleOrNull()?.coerceIn(node.minimum, node.maximum) ?: node.initial
            Text("${node.label}：${value.toBigDecimal().stripTrailingZeros().toPlainString()}",
                color = colors.textSecondary)
            SySliderControl(value = value.toFloat(),
                onValueChange = { update ->
                    val steps = kotlin.math.round((update.toDouble() - node.minimum) / node.step)
                    onFieldChange(node.id, (node.minimum + steps * node.step)
                        .coerceIn(node.minimum, node.maximum).toString())
                },
                valueRange = node.minimum.toFloat()..node.maximum.toFloat(),
                steps = (kotlin.math.round((node.maximum - node.minimum) / node.step).toInt() - 1).coerceAtLeast(0),
                enabled = enabled)
        }
        is UiDocumentNode.Calculated -> Column {
            Text(node.label, color = colors.textSecondary)
            Text(calculateUiDocumentValue(node, fields) ?: "请输入有效数字",
                style = MaterialTheme.typography.titleMedium)
        }
        is UiDocumentNode.Button -> SyButton(nativeV6ActionLabel(node.label, item.document.actions.firstOrNull { it.id == node.actionId }), onClick = { onAction(node.actionId) },
            enabled = enabled && item.actions[node.actionId]?.available == true,
            variant = SyButtonVariant.Outline, modifier = Modifier.fillMaxWidth())
        is UiDocumentNode.Column -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            node.children.forEach { child -> NativeV6DocumentNode(child, item, fields, enabled, onFieldChange, media, onEdit, onAction) }
        }
        is UiDocumentNode.Row -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            node.children.forEach { child -> NativeV6DocumentNode(child, item, fields, enabled, onFieldChange, media, onEdit, onAction) }
        }
        is UiDocumentNode.Disclosure -> {
            var expanded by remember(node.id) { mutableStateOf(false) }
            SyButton(node.title + if (expanded) " ▲" else " ▼",
                onClick = { expanded = !expanded }, variant = SyButtonVariant.Ghost)
            if (expanded) node.children.forEach {
                NativeV6DocumentNode(it, item, fields, enabled, onFieldChange, media, onEdit, onAction)
            }
        }
        is UiDocumentNode.Table -> {
            Text(node.headers.joinToString("  |  "), color = colors.textSecondary)
            node.rows.forEachIndexed { row, cells ->
                cells.forEachIndexed { column, cell ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${node.headers[column]}：$cell",
                            modifier = Modifier.weight(1f), color = colors.textSecondary)
                        if (enabled) SyButton("改", onClick = {
                            onEdit(NativeDocumentEdit.TableCell(node.id, row, column), cell)
                        }, size = SyButtonSize.Small, variant = SyButtonVariant.Ghost)
                    }
                }
            }
        }
        is UiDocumentNode.BarChart -> {
            Text("${node.title} (${node.unit})", color = colors.textSecondary)
            node.points.forEachIndexed { index, point ->
                Row {
                    Text("${point.label}：${point.value}", modifier = Modifier.weight(1f),
                        color = colors.textSecondary)
                    if (enabled) SyButton("改", onClick = {
                        onEdit(NativeDocumentEdit.ChartPoint(node.id, index), point.value.toString())
                    }, size = SyButtonSize.Small, variant = SyButtonVariant.Ghost)
                }
            }
        }
        is UiDocumentNode.LineChart -> {
            Text("${node.title} (${node.unit})", color = colors.textSecondary)
            node.points.forEachIndexed { index, point ->
                Row {
                    Text("${point.label}：${point.value}", modifier = Modifier.weight(1f),
                        color = colors.textSecondary)
                    if (enabled) SyButton("改", onClick = {
                        onEdit(NativeDocumentEdit.ChartPoint(node.id, index), point.value.toString())
                    }, size = SyButtonSize.Small, variant = SyButtonVariant.Ghost)
                }
            }
        }
        is UiDocumentNode.Media -> NativeV6DocumentMedia(node, item.document.source.sessionId, media)
    }
}
