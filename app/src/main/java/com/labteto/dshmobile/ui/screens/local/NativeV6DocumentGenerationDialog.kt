package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet
import com.labteto.dshmobile.uicontract.UiDocumentReceipt
import com.shenyan.designsystem.components.SyTextField
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.components.TrailRule
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** A model call is admitted only through this explicitly confirmed action. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NativeV6DocumentGenerationDialog(
    messageId: String,
    onDismiss: () -> Unit,
    onGenerate: suspend (String, String) -> UiDocumentReceipt,
) {
    var prompt by remember(messageId) { mutableStateOf("把这条回复整理成可交互的文档") }
    var busy by remember(messageId) { mutableStateOf(false) }
    var feedback by remember(messageId) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val palette = LocalTrailColors.current

    fun generate() {
        if (busy || prompt.isBlank()) return
        busy = true
        feedback = null
        val request = prompt.trim()
        scope.launch {
            try {
                val result = onGenerate(messageId, request)
                if (result is UiDocumentReceipt.Published) onDismiss()
                else feedback = nativeV6DocumentReceiptMessage(result)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                feedback = failure.message ?: "生成失败"
            } finally {
                busy = false
            }
        }
    }

    SyResponsiveSheet(
        title = "为此回复生成交互文档", subtitle = "来源：你当前选择的回复 · 一次额外模型请求",
        onDismiss = { if (!busy) onDismiss() },
        dismissEnabled = !busy, scrollable = true, scrollBodyHeightFraction = .70f,
        footer = {
            TrailRule()
            FlowRow(
                modifier = Modifier.fillMaxWidth().testTag("trail-document-generation-actions"),
                horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8, Alignment.End),
            ) {
                TrailButton("取消", onClick = onDismiss, enabled = !busy, kind = TrailButtonKind.QUIET)
                TrailButton(
                    label = if (busy) "正在生成…" else "确认生成",
                    enabled = !busy && prompt.isNotBlank(), onClick = ::generate,
                )
            }
        },
    ) {
        SyTextField(
            value = prompt, onValueChange = { prompt = it },
            label = { Text("文档要求") }, modifier = Modifier.fillMaxWidth(),
            maxLines = 4, enabled = !busy,
        )
        Text(
            "生成会额外请求一次模型并产生相应消耗，仅在确认后执行。",
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(TrailSpace.radiusControl))
                .background(palette.attention).padding(TrailSpace.gap12),
            style = TrailType.support.withTrailReadingWeight(), color = palette.attentionInk,
        )
        feedback?.let {
            Text(it, modifier = Modifier.composerPoliteFeedback(),
                style = TrailType.body.withTrailReadingWeight(), color = palette.text)
        }
    }
}
