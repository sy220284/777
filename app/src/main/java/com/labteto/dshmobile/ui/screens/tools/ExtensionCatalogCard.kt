package com.labteto.dshmobile.ui.screens.tools

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.shenyan.designsystem.components.TrailRecordRow
import com.shenyan.designsystem.foundation.syReadableInk
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight

/** One flat marketplace row. Actions belong to its detail destination. Retain stable audit tags. */
@Composable
internal fun ExtensionCatalogCard(
    id: String,
    title: String,
    description: String,
    icon: ImageVector,
    accent: Color,
    documentIcon: Int? = null,
    brandLogo: ImageBitmap? = null,
    marketState: ExtensionMarketState? = null,
    enabled: Boolean = true,
    tagPrefix: String = "plugin-inventory",
    onOpen: () -> Unit,
) {
    val colors = LocalTrailColors.current
    TrailRecordRow(
        modifier = Modifier.testTag("$tagPrefix-card-$id"),
        enabled = enabled,
        onClick = onOpen,
        horizontalInset = TrailSpace.gap4,
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier.size(32.dp).testTag("$tagPrefix-icon-$id"),
            contentAlignment = Alignment.Center,
        ) {
            when {
                brandLogo != null -> Image(
                    bitmap = brandLogo, contentDescription = null,
                    modifier = Modifier.size(30.dp),
                )
                documentIcon != null -> Image(
                    painter = painterResource(documentIcon), contentDescription = null,
                    modifier = Modifier.size(30.dp),
                )
                else -> Icon(
                    icon, contentDescription = null, tint = syReadableInk(accent, colors.paper, 3f),
                    modifier = Modifier.size(TrailSpace.icon),
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(TrailSpace.gap4),
        ) {
            Text(
                title,
                modifier = Modifier.fillMaxWidth().testTag("$tagPrefix-title-$id"),
                style = TrailType.rowTitle.withTrailReadingWeight(),
                color = if (enabled) colors.text else colors.supporting,
            )
            Text(
                description,
                modifier = Modifier.testTag("$tagPrefix-detail-$id"),
                style = TrailType.support.withTrailReadingWeight(),
                color = colors.supporting,
                maxLines = if (LocalDensity.current.fontScale >= 1.2f) 4 else 2,
                overflow = TextOverflow.Ellipsis,
            )
            marketState?.let { state ->
                Text(
                    state.label,
                    modifier = Modifier.testTag("$tagPrefix-status-$id"),
                    style = TrailType.metadata.withTrailReadingWeight(),
                    color = when (state.status) {
                        ExtensionMarketStatus.FAILED -> colors.danger
                        ExtensionMarketStatus.NEEDS_SETUP,
                        ExtensionMarketStatus.UNSUPPORTED,
                        ExtensionMarketStatus.REGISTERED,
                        ExtensionMarketStatus.INSTALLED -> colors.accentStrong
                        ExtensionMarketStatus.BUILTIN,
                        ExtensionMarketStatus.INSTALLABLE,
                        ExtensionMarketStatus.MANUAL_ONLY,
                        ExtensionMarketStatus.CONNECTING -> colors.supporting
                    },
                )
            }
        }
        Icon(
            FeatherIcons.ChevronRight, contentDescription = null,
            tint = colors.supporting, modifier = Modifier.size(18.dp).align(Alignment.CenterVertically),
        )
    }
}
