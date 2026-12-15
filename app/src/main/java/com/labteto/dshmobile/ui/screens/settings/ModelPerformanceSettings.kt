package com.labteto.dshmobile.ui.screens.settings

import com.shenyan.designsystem.foundation.SyMetric
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight

import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import com.shenyan.designsystem.components.SyRadioControl
import com.labteto.dshmobile.ui.shenyan.SySlider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.labteto.dshmobile.local.presentation.LocalWorkSummaryControls
import com.labteto.dshmobile.ui.components.ToggleRow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.presentation.LocalModelPerformanceControls
import com.labteto.dshmobile.local.model.ModelReasoningCeiling
import com.labteto.dshmobile.ui.theme.SyShapes
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.withReadingWeight
import kotlin.math.roundToInt

/**
 * One global upper-bound page. Values are not per-session selections:
 * existing Chat/Work preferences stay intact and become effective again when raised.
 */
@Composable
internal fun ModelPerformanceSettingsPage() {
    val context = LocalContext.current
    remember(context) { LocalModelPerformanceControls.attach(context); true }
    val limits by LocalModelPerformanceControls.state.collectAsStateWithLifecycle()
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    remember(context) { LocalWorkSummaryControls.attach(context); true }
    val semanticSummary by LocalWorkSummaryControls.state.collectAsStateWithLifecycle()
    var summaryError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    SettingsSeamlessGroup("工作上下文摘要") {
        ToggleRow("模型背景摘要", semanticSummary,
            "默认关闭。开启后，常规压缩会额外调用当前模型保留背景和原因，并计入用量；任务与执行事实仍以原记录为准。") {
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { LocalWorkSummaryControls.setEnabled(!semanticSummary) }
                    summaryError = null
                } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (failure: Exception) { summaryError = failure.message ?: "摘要设置保存失败" }
            }
        }
        summaryError?.let { Text(it, style = TrailType.support.withTrailReadingWeight(), color = colors.dangerInk) }
        Text("紧急上下文溢出仍使用本地压缩，避免在请求占用模型资源时再排队调用模型。",
            style = TrailType.support.withTrailReadingWeight(), color = colors.textSecondary)
    }


    SettingsSeamlessGroup(stringResource(R.string.settings_model_performance_reasoning)) {
        Text(
            stringResource(R.string.settings_model_performance_reasoning_hint),
            style = TrailType.support.withTrailReadingWeight(),
            color = colors.textSecondary,
        )
        val choices = listOf(
            ModelReasoningCeiling.CUSTOM to R.string.settings_model_performance_custom,
            ModelReasoningCeiling.DEFAULT to R.string.local_composer_reasoning_default,
            ModelReasoningCeiling.FAST to R.string.local_composer_reasoning_off,
            ModelReasoningCeiling.LOW to R.string.local_composer_reasoning_low,
            ModelReasoningCeiling.DEEP to R.string.local_composer_reasoning_high,
            ModelReasoningCeiling.MAX to R.string.local_composer_reasoning_max,
        )
        choices.forEach { (ceiling, label) ->
            Row(
                Modifier.fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(SyShapes.row)
                    .background(if (limits.reasoningCeiling == ceiling) colors.selected.copy(alpha = 0.45f)
                        else androidx.compose.ui.graphics.Color.Transparent)
                    .selectable(selected = limits.reasoningCeiling == ceiling, role = Role.RadioButton,
                        onClick = { LocalModelPerformanceControls.setReasoningCeiling(ceiling) })
                    .padding(horizontal = SyMetric.gapMd),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
            ) {
                SyRadioControl(
                    selected = limits.reasoningCeiling == ceiling,
                    onClick = null,
                )
                Text(stringResource(label), style = TrailType.support.withTrailReadingWeight(), color = colors.text)
            }
        }
        Text(
            stringResource(R.string.settings_model_performance_restoration),
            style = SyType.caption11.withReadingWeight(), color = colors.textSecondary,
        )
    }

    SettingsSeamlessGroup(stringResource(R.string.settings_model_performance_temperature)) {
        Text(
            stringResource(R.string.settings_model_performance_temperature_hint),
            style = TrailType.support.withTrailReadingWeight(), color = colors.textSecondary,
        )
        var draft by remember(limits.temperatureCeiling) {
            mutableFloatStateOf(limits.temperatureCeiling.toFloat())
        }
        val rounded = (draft * 20).roundToInt() / 20f
        Text(
            stringResource(R.string.settings_model_performance_temperature_value, rounded),
            style = TrailType.rowTitle.withTrailReadingWeight(), color = colors.text,
        )
        SySlider(
            value = draft,
            onValueChange = { draft = (it * 20).roundToInt() / 20f },
            onValueChangeFinished = {
                LocalModelPerformanceControls.setTemperatureCeiling((draft * 20).roundToInt() / 20.0)
            },
            valueRange = 1f..2f,
            steps = 19,
            hapticSegments = 20,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("1.00", style = SyType.caption11.withReadingWeight(), color = colors.textSecondary)
            Text("2.00", style = SyType.caption11.withReadingWeight(), color = colors.textSecondary)
        }
    }
}
