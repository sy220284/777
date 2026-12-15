package com.labteto.dshmobile.ui.screens.local

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.constrainHeight
import com.shenyan.designsystem.foundation.LocalSyMotionTempo
import com.shenyan.designsystem.foundation.LocalSyReduceMotion
import com.shenyan.designsystem.foundation.SyMetric
import com.shenyan.designsystem.foundation.SyMotion

/** Measure the actual task label (including font scaling) before allocating the model.
 * On a narrow screen, keep model/reasoning/plan together and submission actions below.
 * Each action has one composition, so switching layouts preserves the open popup and focus.
 */
@Composable
internal fun LocalConversationComposerActions(
    menuControl: @Composable () -> Unit,
    modelControl: @Composable () -> Unit,
    taskControl: @Composable () -> Unit,
    planControl: @Composable () -> Unit,
    capabilityControls: @Composable () -> Unit,
    primaryAction: @Composable () -> Unit,
) {
    val duration = SyMotion.duration(SyMotion.composerRevealMs, LocalSyReduceMotion.current, LocalSyMotionTempo.current)
    Layout(
        modifier = Modifier.fillMaxWidth().animateContentSize(
            animationSpec = tween(duration, easing = SyMotion.ease),
            alignment = Alignment.BottomEnd,
        ),
        content = {
            Box { menuControl() }
            Box { modelControl() }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(SyMetric.gapXs),
            ) {
                capabilityControls()
                planControl()
            }
            Box { taskControl() }
            Box { primaryAction() }
        },
    ) { (menuSlot, modelSlot, optionsSlot, taskSlot, primarySlot), constraints ->
        val width = constraints.maxWidth
        val gap = SyMetric.gapXs.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val primary = primarySlot.measure(loose)
        val menu = menuSlot.measure(loose)
        val options = optionsSlot.measure(loose)
        val primaryX = width - primary.width
        val task = taskSlot.measure(loose.copy(maxWidth = (primaryX - menu.width - 2 * gap).coerceAtLeast(0)))
        val taskX = primaryX - if (task.width > 0) task.width + gap else 0
        val menuSpace = if (menu.width > 0) menu.width + gap else 0
        val inlineWidth = taskX - menuSpace - options.width - 2 * gap
        val stacked = inlineWidth < SyMetric.touch.roundToPx()
        val optionsX = (if (stacked) width else taskX - gap) - options.width
        val modelX = if (stacked) 0 else menuSpace
        val modelWidth = (optionsX - gap - modelX).coerceAtLeast(0)
        val model = modelSlot.measure(loose.copy(minWidth = modelWidth, maxWidth = modelWidth))
        val configHeight = maxOf(model.height, options.height)
        val submitHeight = maxOf(menu.height, task.height, primary.height)
        val height = constraints.constrainHeight(
            if (stacked) configHeight + gap + submitHeight else maxOf(configHeight, submitHeight),
        )
        layout(width, height) {
            val configY = if (stacked) configHeight / 2 else height / 2
            val submitY = if (stacked) height - (submitHeight + 1) / 2 else height / 2
            model.placeRelative(modelX, configY - model.height / 2)
            options.placeRelative(optionsX, configY - options.height / 2)
            menu.placeRelative(0, submitY - menu.height / 2)
            task.placeRelative(taskX, submitY - task.height / 2)
            primary.placeRelative(primaryX, submitY - primary.height / 2)
        }
    }
}
