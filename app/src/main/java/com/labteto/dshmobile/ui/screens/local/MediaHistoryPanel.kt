package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.local.model.LocalMediaCreationPhase
import com.labteto.dshmobile.local.model.LocalMediaPage
import com.labteto.dshmobile.local.model.LocalMediaVideoPhase
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonSize
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet
import com.labteto.dshmobile.ui.theme.SyType
import com.shenyan.designsystem.foundation.LocalSyColors
import com.shenyan.designsystem.foundation.SyMetric
import java.text.DateFormat
import java.util.Date

private fun MediaHistoryItem.status(): String = when (this) {
    is MediaHistoryItem.Result -> when {
        item.remoteUrl != null -> "临时链接"
        item.textOutput != null -> "已完成"
        else -> "本机成果"
    }
    is MediaHistoryItem.Video -> when (item.phase) {
        LocalMediaVideoPhase.SUBMITTING -> "提交中"
        LocalMediaVideoPhase.OUTCOME_UNKNOWN -> "提交结果待核对"
        LocalMediaVideoPhase.QUEUED -> "已排队"
        LocalMediaVideoPhase.PROCESSING -> "生成中"
        LocalMediaVideoPhase.SUCCEEDED -> "已完成"
        LocalMediaVideoPhase.FAILED -> "生成失败"
    }
    is MediaHistoryItem.Job -> when (item.phase) {
        LocalMediaCreationPhase.PREPARING -> "准备中"
        LocalMediaCreationPhase.SUBMITTING -> "提交中"
        LocalMediaCreationPhase.SAVING -> "保存中"
        LocalMediaCreationPhase.OUTCOME_UNKNOWN -> "提交结果待核对"
        LocalMediaCreationPhase.FAILED -> "未完成"
        LocalMediaCreationPhase.SAVE_FAILED -> "保存失败"
        LocalMediaCreationPhase.SUCCEEDED -> "已完成"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MediaHistoryPanel(
    current: String,
    page: LocalMediaPage?,
    showAll: Boolean,
    onScope: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onOlder: () -> Unit,
    onLocate: (String) -> Unit,
    content: @Composable (MediaHistoryItem) -> Unit,
) {
    SyResponsiveSheet("创作记录", onDismiss = onDismiss, scrollBodyHeightFraction = .8f) {
        MediaStudioFlatTabs(listOf("当前会话", "全部记录"), if (showAll) 1 else 0,
            onSelect = { onScope(it == 1) }, tag = "mediaArchiveScope")
        val entries = remember(page, current, showAll) { page?.history(current, showAll).orEmpty() }
        val colors = LocalSyColors.current
        val clock = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
        key(current, showAll) {
            var expanded by remember { mutableStateOf<String?>(null) }
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = (LocalConfiguration.current.screenHeightDp * .63f).dp),
                verticalArrangement = Arrangement.spacedBy(SyMetric.gapLg),
            ) {
                if (entries.isEmpty()) item {
                    Text(when {
                        page == null -> "正在读取记录…"
                        page.unavailable -> "记录暂时无法读取，请返回检查本机存储。"
                        showAll -> "还没有创作记录。"
                        else -> "这次会话还没有创作记录。可切换到全部记录查看其他会话。"
                    })
                }
                items(entries, key = { it.id }) { entry ->
                    val type = when (entry.kind) {
                        "IMAGE" -> "图片"
                        "VIDEO" -> "视频"
                        "TRANSCRIBE" -> "录音转写"
                        "SPEECH" -> "配音"
                        else -> "创作"
                    }
                    val source = entry.source(current)
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(SyMetric.gapXs)) {
                        Text("$type · ${entry.status()}", style = SyType.small13Strong, color = colors.text)
                        Text(clock.format(Date(entry.time)) + " · " + entry.provider + " · " + entry.model,
                            color = colors.textSecondary, style = SyType.caption11)
                        if (!entry.belongsTo(current)) {
                            Text(if (entry.sessionId.isNullOrBlank()) "旧记录 · 未关联会话" else "其他会话 · 不带入当前会话",
                                style = SyType.caption11, color = colors.textSecondary)
                        } else {
                            entry.description?.takeIf(String::isNotBlank)?.let {
                                Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis, style = SyType.small13)
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(SyMetric.gapMd)) {
                            SyButton(if (expanded == entry.id) "收起详情" else "查看详情",
                                modifier = Modifier.testTag("media-history-details:" + entry.id),
                                size = SyButtonSize.Small, variant = SyButtonVariant.Outline,
                                onClick = { expanded = entry.id.takeUnless { it == expanded } })
                            if (source != null) SyButton("定位原消息",
                                size = SyButtonSize.Small, variant = SyButtonVariant.Ghost,
                                onClick = { onLocate(source) })
                        }
                        if (expanded == entry.id) content(entry)
                    }
                }
                if (page?.hasMore == true && !page.unavailable) item {
                    SyButton("加载更早记录", onClick = onOlder, variant = SyButtonVariant.Ghost)
                }
            }
        }
    }
}
