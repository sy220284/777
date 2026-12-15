package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType

/** Configuration never takes width from the editor rail. Each action owns one focus/gesture slot. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LocalConversationComposerActions(
    compact: Boolean,
    editorControl: @Composable () -> Unit,
    menuControl: @Composable () -> Unit,
    modelControl: @Composable (Boolean) -> Unit,
    capabilityControls: @Composable () -> Unit,
    taskControl: @Composable () -> Unit,
    primaryAction: @Composable () -> Unit,
) {
    val palette = LocalTrailColors.current
    val modelFont = TrailType.support.fontSize
    Layout(
        modifier = Modifier.fillMaxWidth(),
        content = {
            Box(Modifier.background(palette.input, RoundedCornerShape(26.dp)))
            Box { menuControl() }
            Box { modelControl(compact) }
            Box { editorControl() }
            FlowRow(
                modifier = Modifier.testTag("composer-configuration-actions"),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (!compact) {
                    capabilityControls()
                    taskControl()
                }
            }
            Box { primaryAction() }
        },
    ) { slots, constraints ->
        val (surfaceSlot, menuSlot, modelSlot, editorSlot, optionsSlot) = slots
        val width = constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val menu = menuSlot.measure(loose)
        val primary = slots.last().measure(loose)
        val options = optionsSlot.measure(loose)
        val gap = 4.dp.roundToPx()
        val hit = TrailSpace.hit.roundToPx()
        val inlineModelWidth = if (options.width == 0) width else width - options.width - gap
        val arrangement = composerArrangement(
            inlineModelWidth,
            minimumLabelWidth = maxOf(hit, (modelFont.toPx() * 4).toInt() + 28.dp.roundToPx()),
        )
        val separateModel = !compact && arrangement == ComposerArrangement.STACKED && options.height > 0
        val modelWidth = when {
            compact -> minOf(width, hit)
            separateModel -> width
            else -> inlineModelWidth.coerceAtLeast(0)
        }
        val model = modelSlot.measure(loose.copy(minWidth = modelWidth, maxWidth = modelWidth))
        val editorX = menu.width + (if (compact) model.width else 0) + gap
        val editorWidth = (width - primary.width - editorX - gap).coerceAtLeast(0)
        val editor = editorSlot.measure(loose.copy(minWidth = editorWidth, maxWidth = editorWidth))
        val editorHeight = maxOf(menu.height, primary.height, editor.height, if (compact) model.height else 0)
        val controlsHeight = when {
            compact -> 0
            separateModel -> model.height + options.height + gap * 2
            else -> maxOf(model.height, options.height) + gap
        }
        val height = constraints.constrainHeight(editorHeight + controlsHeight)
        val editorY = height - editorHeight
        val pill = surfaceSlot.measure(loose.copy(
            minWidth = width, minHeight = editorHeight, maxHeight = editorHeight))
        layout(width, height) {
            pill.placeRelative(0, editorY)
            if (compact) {
                model.placeRelative(menu.width, editorY + (editorHeight - model.height) / 2)
                options.placeRelative(0, 0)
            } else if (separateModel) {
                options.placeRelative(width - options.width, editorY - gap - options.height)
                model.placeRelative(0, editorY - gap * 2 - options.height - model.height)
            } else {
                val configHeight = maxOf(model.height, options.height)
                model.placeRelative(0, editorY - gap - (configHeight + model.height) / 2)
                options.placeRelative(width - options.width,
                    editorY - gap - (configHeight + options.height) / 2)
            }
            menu.placeRelative(0, editorY + (editorHeight - menu.height) / 2)
            editor.placeRelative(editorX, editorY + (editorHeight - editor.height) / 2)
            primary.placeRelative(width - primary.width, editorY + (editorHeight - primary.height) / 2)
        }
    }
}
