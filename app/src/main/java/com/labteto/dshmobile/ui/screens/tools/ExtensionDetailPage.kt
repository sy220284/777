package com.labteto.dshmobile.ui.screens.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.shenyan.SyFullScreenDialog
import com.shenyan.designsystem.components.LocalTrailChromeActions
import com.shenyan.designsystem.components.SyFlatSurface
import com.shenyan.designsystem.components.TrailRule
import com.shenyan.designsystem.components.TrailTopBar
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight

/** The full identity scrolls with the detail. Actions stay reachable even on short or large-text screens. */
@Composable
internal fun ExtensionDetailPage(
    title: String,
    onDismiss: () -> Unit,
    footer: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalTrailColors.current
    val scroll = rememberScrollState()
    SyFullScreenDialog(onDismiss = onDismiss) {
        SyFlatSurface(Modifier.fillMaxSize(), color = colors.paper) {
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                val inset = TrailSpace.pageInset(maxWidth)
                val inlineActions = maxHeight <= 420.dp || LocalDensity.current.fontScale >= 1.6f
                val chrome = LocalTrailChromeActions.current.copy(backLabel = "返回技能列表")
                Column(Modifier.fillMaxSize()) {
                    CompositionLocalProvider(LocalTrailChromeActions provides chrome) {
                        TrailTopBar(title = stringResource(R.string.trail_capability_detail), onBack = onDismiss)
                    }
                    Column(
                        modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)
                            .padding(horizontal = inset, vertical = TrailSpace.gap16),
                        verticalArrangement = Arrangement.spacedBy(TrailSpace.gap16),
                    ) {
                        Text(title, style = TrailType.display.withTrailReadingWeight(), color = colors.text,
                            modifier = Modifier.fillMaxWidth().semantics { heading() })
                        content()
                        if (inlineActions) {
                            TrailRule()
                            footer()
                        }
                    }
                    if (!inlineActions) {
                        TrailRule()
                        Column(Modifier.fillMaxWidth().padding(horizontal = inset, vertical = TrailSpace.gap12),
                            content = footer)
                    }
                }
            }
        }
    }
}
