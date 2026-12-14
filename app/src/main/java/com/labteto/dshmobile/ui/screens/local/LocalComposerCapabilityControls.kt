package com.labteto.dshmobile.ui.screens.local

import com.shenyan.designsystem.components.SySliderControl
import com.shenyan.designsystem.foundation.SyMetric


import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.model.LocalModelProfile
import com.labteto.dshmobile.local.presentation.LocalModelPerformanceControls
import com.labteto.dshmobile.local.presentation.LocalReasoningControls
import com.labteto.dshmobile.local.presentation.LocalReasoningUiMode
import com.labteto.dshmobile.ui.shenyan.SyComposerAction
import com.labteto.dshmobile.ui.shenyan.SyPopupMenu
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.components.rememberHapticTickFeedback
import com.labteto.dshmobile.ui.components.rememberHapticPulse
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.withReadingWeight
import kotlin.math.roundToInt

/** Identical request-policy and UI capability assessment, never a guessed model tier. */
internal fun composerReasoningLabel(
    mode: LocalReasoningUiMode,
    modes: List<LocalReasoningUiMode>,
    needsBasicReasoning: Boolean = false,
): Int = when (LocalReasoningControls.effectiveMode(mode, modes, needsBasicReasoning)) {
    LocalReasoningUiMode.DEFAULT -> R.string.local_composer_reasoning_default
    LocalReasoningUiMode.FAST ->
        if (needsBasicReasoning) R.string.local_composer_reasoning_basic
        else R.string.local_composer_reasoning_short_off
    LocalReasoningUiMode.LOW -> R.string.local_composer_reasoning_low
    LocalReasoningUiMode.DEEP -> R.string.local_composer_reasoning_high
    LocalReasoningUiMode.MAX -> R.string.local_composer_reasoning_max
}

private fun reasoningModeLabel(mode: LocalReasoningUiMode, needsBasicReasoning: Boolean): Int =
    when (mode) {
        LocalReasoningUiMode.DEFAULT -> R.string.local_composer_reasoning_default
        LocalReasoningUiMode.FAST ->
            if (needsBasicReasoning) R.string.local_composer_reasoning_basic
            else R.string.local_composer_reasoning_off
        LocalReasoningUiMode.LOW -> R.string.local_composer_reasoning_low
        LocalReasoningUiMode.DEEP -> R.string.local_composer_reasoning_high
        LocalReasoningUiMode.MAX -> R.string.local_composer_reasoning_max
    }

/** Both actions share a popup anchor. DropdownMenu floats ABOVE the keyboard when needed,
 * rather than changing the text field height and scroll position. */
@Composable
internal fun LocalComposerCapabilityActions(
    profile: LocalModelProfile?,
    withTools: Boolean = false,
    reasoningMode: LocalReasoningUiMode,
    temperatureLevel: Int = 2,
    temperaturePosition: Int? = null,
    temperatureEnabled: Boolean = true,
    temperatureSaveFailed: Boolean = false,
    temperatureSaving: Boolean = false,
    onTemperatureLevelChange: (Int) -> Unit = {},
    running: Boolean,
    showLabels: Boolean,
    openPanel: String?,
    onSelectPanel: (String?) -> Unit,
    onReasoningModeChange: (LocalReasoningUiMode) -> Unit,
) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    val limits = LocalModelPerformanceControls.state.collectAsStateWithLifecycle().value
    val modes = LocalReasoningControls.availableModes(profile, withTools, limits.reasoningCeiling)
    val basicReasoning = LocalReasoningControls.requiresBasicReasoning(profile, withTools)
    Box {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SyComposerAction(
                icon = FeatherIcons.Gauge,
                contentDescription = stringResource(
                    R.string.local_composer_reasoning_action,
                    stringResource(composerReasoningLabel(reasoningMode, modes, basicReasoning)),
                ),
                onClick = { onSelectPanel(if (openPanel == "reasoning") null else "reasoning") },
                enabled = !running,
                tint = colors.linkInk,
                containerColor = colors.primary.copy(alpha = 0.18f),
                disabledTint = colors.linkInk,
                disabledContainerColor = colors.primary.copy(alpha = 0.18f),
            )
            if (showLabels) {
                Text(
                    text = stringResource(composerReasoningLabel(reasoningMode, modes, basicReasoning)),
                    style = SyType.caption11.withReadingWeight(),
                    color = colors.text,
                )
            }

        }
        SyPopupMenu(
            expanded = openPanel == "reasoning" && !running,
            onDismiss = { onSelectPanel(null) },
            modifier = Modifier.widthIn(min = 260.dp, max = 320.dp),
            focusable = false,
        ) {
            openPanel?.let { panel ->
                LocalComposerCapabilityPanel(
                    panel = panel,
                    profile = profile,
                    withTools = withTools,
                    reasoningMode = reasoningMode,
                    temperatureLevel = temperatureLevel,
                    temperaturePosition = temperaturePosition,
                    temperatureEnabled = temperatureEnabled,
                    temperatureSaveFailed = temperatureSaveFailed,
                    temperatureSaving = temperatureSaving,
                    onTemperatureLevelChange = onTemperatureLevelChange,
                    onReasoningModeChange = onReasoningModeChange,
                )
            }
        }
    }
}

@Composable
internal fun LocalComposerCapabilityPanel(
    panel: String,
    profile: LocalModelProfile?,
    withTools: Boolean = false,
    reasoningMode: LocalReasoningUiMode,
    onReasoningModeChange: (LocalReasoningUiMode) -> Unit,
    temperatureLevel: Int = 2,
    temperaturePosition: Int? = null,
    temperatureEnabled: Boolean = true,
    temperatureSaveFailed: Boolean = false,
    temperatureSaving: Boolean = false,
    onTemperatureLevelChange: (Int) -> Unit = {},
) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    val limits = LocalModelPerformanceControls.state.collectAsStateWithLifecycle().value
    val modes = LocalReasoningControls.availableModes(profile, withTools, limits.reasoningCeiling)
    val basicReasoning = LocalReasoningControls.requiresBasicReasoning(profile, withTools)
    val effectiveMode = LocalReasoningControls.effectiveMode(reasoningMode, modes, basicReasoning)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = SyMetric.gapLg, vertical = SyMetric.gapMd),
        verticalArrangement = Arrangement.spacedBy(SyMetric.gapXs),
    ) {
        if (panel == "reasoning") {
            Text(
                stringResource(R.string.local_composer_reasoning_title),
                style = SyType.std14Strong.withReadingWeight(), color = colors.text,
            )
            if (modes.isEmpty()) {
                Text(stringResource(R.string.local_composer_reasoning_unsupported),
                    style = SyType.small13.withReadingWeight(), color = colors.textSecondary)
            } else {
                var chosen by remember(profile?.id, withTools, reasoningMode, modes) {
                    mutableFloatStateOf(modes.indexOf(effectiveMode).toFloat())
                }
                val tick = rememberHapticTickFeedback(modes.indexOf(effectiveMode))
                val sliderTitle = stringResource(R.string.local_composer_reasoning_title)
                val sliderState = stringResource(reasoningModeLabel(
                    modes[chosen.roundToInt().coerceIn(0, modes.lastIndex)], basicReasoning,
                ))
                SySliderControl(
                    modifier = Modifier.semantics {
                        contentDescription = sliderTitle
                        stateDescription = sliderState
                    },
                    value = chosen,
                    onValueChange = { next ->
                        chosen = next
                        tick(next.roundToInt().coerceIn(0, modes.lastIndex))
                    },
                    onValueChangeFinished = {
                        onReasoningModeChange(modes[chosen.roundToInt().coerceIn(0, modes.lastIndex)])
                    },
                    valueRange = 0f..modes.lastIndex.toFloat(),
                    steps = (modes.size - 2).coerceAtLeast(0),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    modes.forEach { mode ->
                        Text(stringResource(reasoningModeLabel(mode, basicReasoning)),
                            style = SyType.caption11.withReadingWeight(), color = colors.textSecondary)
                    }
                }
                if (effectiveMode == LocalReasoningUiMode.DEFAULT) {
                    Text(stringResource(R.string.local_composer_reasoning_default_tip),
                        style = SyType.caption11.withReadingWeight(), color = colors.textSecondary)
                }
            }
            // Sampling is independently controlled but governed by the same model/reasoning route.
            Text(
                stringResource(R.string.local_composer_temperature_title),
                style = SyType.std14Strong.withReadingWeight(),
                color = colors.text,
            )
            val sampling = localConversationTemperatureUi(
                profile, fast = effectiveMode == LocalReasoningUiMode.FAST, withTools = withTools,
            )
            val range = sampling.range
            // Mirror LocalModelGateway: explicit LOW/DEEP/MAX never transmit temperature;
            // DeepSeek also needs thinking explicitly disabled for sampling to take effect.
            val thinkingBlocksSampling =
                effectiveMode in setOf(
                    LocalReasoningUiMode.LOW,
                    LocalReasoningUiMode.DEEP,
                    LocalReasoningUiMode.MAX,
                ) || !sampling.tuningAvailable
            if (range == null) {
                Text(
                    stringResource(R.string.local_composer_temperature_unavailable),
                    style = SyType.caption11.withReadingWeight(),
                    color = colors.textSecondary,
                )
            } else {
                val maxTemperatureLevel = LocalModelPerformanceControls.temperatureStopLimit(range)
                val selectedLevel = temperatureLevel.coerceIn(0, maxTemperatureLevel)
                var temperatureSelection by remember(
                    profile?.id, withTools, selectedLevel, temperaturePosition, temperatureSaveFailed,
                ) {
                    mutableFloatStateOf(selectedLevel.toFloat())
                }
                var temperatureInteracted by remember(
                    profile?.id, withTools, selectedLevel, temperaturePosition, temperatureSaveFailed,
                ) { androidx.compose.runtime.mutableStateOf(false) }
                val temperatureTick = rememberHapticTickFeedback(selectedLevel)
                val temperatureText = stringResource(R.string.local_composer_temperature_title)
                // Show a supplied fine position until the user selects a new detent.
                val sliderPosition = if (!temperatureInteracted && temperaturePosition != null) {
                    temperaturePosition.coerceIn(0, 100) / 25f
                } else temperatureSelection
                val boundedPosition = sliderPosition.coerceIn(0f, maxTemperatureLevel.toFloat())
                val visiblePosition = (boundedPosition * 25).roundToInt().coerceIn(0, 100)
                val temperatureSample = LocalModelPerformanceControls.visibleTemperature(range.at(visiblePosition))
                val temperatureState = if (range.omitAtChatDefault && visiblePosition == range.defaultPosition) {
                    stringResource(R.string.local_composer_temperature_provider_default, temperatureSample)
                } else {
                    stringResource(R.string.local_composer_temperature_value, temperatureSample)
                }
                val allowTemperature = temperatureEnabled && !thinkingBlocksSampling
                Text(
                    temperatureState,
                    style = SyType.caption11.withReadingWeight(),
                    color = colors.textSecondary,
                )
                SySliderControl(
                    modifier = Modifier
                        .testTag("local-composer-temperature-slider")
                        .semantics {
                            contentDescription = temperatureText
                            stateDescription = temperatureState
                        },
                    value = boundedPosition,
                    enabled = allowTemperature,
                    onValueChange = { next ->
                        temperatureSelection = next
                        temperatureInteracted = true
                        temperatureTick(next.roundToInt().coerceIn(0, maxTemperatureLevel))
                    },
                    onValueChangeFinished = {
                        onTemperatureLevelChange(temperatureSelection.roundToInt().coerceIn(0, maxTemperatureLevel))
                    },
                    valueRange = 0f..maxTemperatureLevel.toFloat(),
                    steps = (maxTemperatureLevel - 1).coerceAtLeast(0),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.local_composer_temperature_work_low),
                        style = SyType.caption11.withReadingWeight(), color = colors.textSecondary)
                    Text(stringResource(R.string.local_composer_temperature_natural),
                        style = SyType.caption11.withReadingWeight(), color = colors.textSecondary)
                    Text(stringResource(R.string.local_composer_temperature_work_high),
                        style = SyType.caption11.withReadingWeight(), color = colors.textSecondary)
                }
                if (temperatureSaveFailed) {
                    Text(stringResource(R.string.local_composer_temperature_save_failed),
                        style = SyType.caption11.withReadingWeight(), color = colors.textSecondary)
                }
                if (thinkingBlocksSampling) {
                    Text(stringResource(R.string.local_composer_temperature_thinking),
                        style = SyType.caption11.withReadingWeight(), color = colors.textSecondary)
                } else if (!temperatureEnabled) {
                    val hint = if (temperatureSaving) R.string.local_composer_temperature_saving
                        else R.string.local_composer_temperature_busy
                    Text(stringResource(hint),
                        style = SyType.caption11.withReadingWeight(), color = colors.textSecondary)
                }
            }
        }
    }
}

/** Work-only plan action; the running session owns the state. */
@Composable
internal fun LocalComposerPlanAction(
    selected: Boolean,
    enabled: Boolean,
    waitingForApproval: Boolean,
    onToggle: () -> Unit,
) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    val pulse = rememberHapticPulse()
    val label = stringResource(
        when {
            waitingForApproval -> R.string.local_composer_plan_waiting_approval
            selected -> R.string.local_composer_plan_start
            else -> R.string.local_composer_plan_off
        },
    )
    SyComposerAction(
        icon = if (selected) FeatherIcons.CheckSquare else FeatherIcons.List,
        iconSize = 20.dp,
        modifier = Modifier
            .testTag("local-composer-plan-toggle")
            .semantics { stateDescription = label },
        contentDescription = stringResource(R.string.local_composer_plan_title) + " · " + label,
        onClick = { pulse(); onToggle() },
        enabled = enabled && !waitingForApproval,
        tint = colors.primaryPressed,
        containerColor = colors.primary.copy(alpha = if (selected) 0.26f else 0.18f),
        disabledTint = colors.primaryPressed,
        disabledContainerColor = colors.primary.copy(alpha = if (selected) 0.26f else 0.18f),
    )
}
