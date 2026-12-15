package com.labteto.dshmobile.ui.screens.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.shenyan.SyDialog
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.components.TrailRule
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight

/** Acknowledge the specific effect once. Closing the dialog is always a cancellation. */
@Composable
internal fun TrailCapabilityReviewDialog(
    title: String,
    detail: String,
    confirmLabel: String,
    danger: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalTrailColors.current
    var consumed by remember(title, detail) { mutableStateOf(false) }
    val cancel: () -> Unit = {
        if (!consumed) {
            consumed = true
            onDismiss()
        }
    }
    SyDialog(title = title, onDismiss = cancel) {
        Text(detail, color = colors.supporting, style = TrailType.support.withTrailReadingWeight())
        TrailButton(confirmLabel, onClick = {
            if (!consumed) {
                consumed = true
                onConfirm()
            }
        }, modifier = Modifier.fillMaxWidth(), enabled = !consumed,
            kind = if (danger) TrailButtonKind.DANGER else TrailButtonKind.PRIMARY)
        TrailButton(stringResource(R.string.common_cancel), cancel, modifier = Modifier.fillMaxWidth(),
            kind = TrailButtonKind.QUIET)
    }
}

@Composable
internal fun TrailOwnershipTabs(addedOnly: Boolean, onSelect: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalTrailColors.current
    Row(modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8)) {
        for (added in listOf(true, false)) {
            val selected = added == addedOnly
            Column(Modifier.weight(1f).background(if (selected) colors.trace else colors.paper)
                .heightIn(min = TrailSpace.hit)
                .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(added) }),
                verticalArrangement = Arrangement.Center) {
                Text(
                    stringResource(if (added) R.string.extension_added else R.string.extension_discover),
                    color = if (selected) colors.accentStrong else colors.supporting,
                    style = TrailType.rowTitle.withTrailReadingWeight(),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = TrailSpace.gap8),
                )
            }
        }
    }
}

@Composable
internal fun TrailCapabilityReadStatus(
    state: String,
    title: String,
    detail: String? = null,
    recovery: Pair<String, () -> Unit>? = null,
    error: Boolean = false,
) {
    val colors = LocalTrailColors.current
    Column(
        Modifier.fillMaxWidth().testTag("capability-inventory-state-$state")
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(vertical = TrailSpace.gap12),
        verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
    ) {
        TrailRule()
        Text(
            title, modifier = Modifier.semantics { heading() },
            color = if (error) colors.danger else colors.text,
            style = TrailType.rowTitle.withTrailReadingWeight(),
        )
        detail?.let { Text(it, color = colors.supporting, style = TrailType.support.withTrailReadingWeight()) }
        recovery?.let { TrailButton(it.first, it.second, kind = TrailButtonKind.QUIET) }
    }
}
