package com.shenyan.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight

/**
 * One native composer plane with measured side margins. Callers own what fills the plane
 * and adapt their own controls to the height the keyboard leaves behind.
 */
@Composable
fun TrailComposerDock(
    modifier: Modifier = Modifier,
    content: @Composable BoxWithConstraintsScope.() -> Unit,
) {
    val palette = LocalTrailColors.current
    BoxWithConstraints(modifier.fillMaxWidth().background(palette.paper)) {
        Box(
            Modifier.fillMaxWidth().padding(horizontal = TrailSpace.pageInset(maxWidth)),
        ) {
            content(this@BoxWithConstraints)
        }
    }
}

/** The caller owns the draft. No IME event here sends text, attaches a file, or executes a task. */
@Composable
fun TrailDraftField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    maxLines: Int = 6,
    compact: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    onFocusChanged: (Boolean) -> Unit = {},
) {
    val palette = LocalTrailColors.current
    val body = TrailType.body.withTrailReadingWeight()
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        visualTransformation = visualTransformation,
        modifier = modifier.fillMaxWidth().heightIn(min = TrailSpace.inputHeight)
            .onFocusChanged { onFocusChanged(it.isFocused) }
            .padding(vertical = if (compact) 4.dp else 8.dp),
        maxLines = maxLines,
        textStyle = body.copy(color = palette.text),
        cursorBrush = SolidColor(palette.accentStrong),
        decorationBox = { content ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Text(
                    placeholder, style = body, color = palette.supporting,
                    maxLines = minOf(2, maxLines), overflow = TextOverflow.Ellipsis,
                )
                content()
            }
        },
    )
}
