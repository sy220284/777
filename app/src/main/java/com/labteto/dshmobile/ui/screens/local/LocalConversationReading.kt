package com.labteto.dshmobile.ui.screens.local

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.labteto.dshmobile.ui.components.MarkdownText
import com.shenyan.designsystem.components.TrailRule
import com.shenyan.designsystem.foundation.LocalSyColors
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight

/** Reuse Markdown semantics, native selection, links and code actions in the actual reader. */
@Composable
internal fun TrailConversationMarkdown(
    text: String,
    modifier: Modifier = Modifier,
    streaming: Boolean = false,
) {
    val trail = LocalTrailColors.current
    val app = LocalSyColors.current
    val reading = remember(trail, app) {
        app.copy(
            canvas = trail.paper, surface = trail.surface, surfaceSolid = trail.surface,
            surfaceRaised = trail.input, materialL5 = trail.paper,
            border = trail.divider, text = trail.text, textSecondary = trail.supporting,
            textTertiary = trail.supporting, primary = trail.accentStrong, onPrimary = trail.onAccent,
            selected = trail.input, danger = trail.danger, warning = trail.attention,
        )
    }
    CompositionLocalProvider(LocalSyColors provides reading) {
        SelectionContainer(modifier.fillMaxWidth()) {
            MarkdownText(text, bodyStyle = TrailType.body, streaming = streaming)
        }
    }
}

/** Only persisted turns have a timestamp; an empty conversation does not manufacture one. */
@Composable
internal fun TrailConversationTurnTime(createdAt: Long) {
    if (createdAt <= 0L) return
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val time = remember(context, configuration, createdAt) {
        DateUtils.formatDateTime(context, createdAt, DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_DATE)
    }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap12),
    ) {
        TrailRule(Modifier.weight(1f))
        Text(time, style = TrailType.metadata.withTrailReadingWeight(),
            color = LocalTrailColors.current.supporting, modifier = Modifier.weight(2f, fill = false))
        TrailRule(Modifier.weight(1f))
    }
}
