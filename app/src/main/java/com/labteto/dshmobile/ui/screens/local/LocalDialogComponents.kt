package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.labteto.dshmobile.R
import com.labteto.dshmobile.ui.shenyan.SyDialog
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet
import com.shenyan.designsystem.components.SyTextField
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight

/** A single-field rename dialog, shared by the session and workspace rename paths. */
@Composable
internal fun RenameDialog(
    initial: String,
    title: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember(initial) { mutableStateOf(initial) }
    val colors = LocalTrailColors.current
    SyResponsiveSheet(
        title = title,
        onDismiss = onDismiss,
        scrollable = true,
        seamlessBackground = false,
    ) {
        SyTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth().testTag("trail-rename-field")
                .semantics { contentDescription = title },
            singleLine = true,
            textStyle = TrailType.body.withTrailReadingWeight(),
            placeholder = { Text(title, style = TrailType.support.withTrailReadingWeight(), color = colors.supporting) },
            shape = RoundedCornerShape(TrailSpace.radiusControl),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = colors.surface,
                unfocusedContainerColor = colors.surface,
                focusedBorderColor = colors.focus,
                unfocusedBorderColor = colors.outline,
                cursorColor = colors.accent,
            ),
            flat = true,
        )
        LocalDialogActions(
            confirmLabel = stringResource(R.string.common_save),
            onDismiss = onDismiss,
            onConfirm = { onConfirm(text.trim()) },
            enabled = text.trim().isNotEmpty(),
            kind = TrailButtonKind.PRIMARY,
        )
    }
}

/** A destructive confirmation with an explanatory body. */
@Composable
internal fun ConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    SyDialog(title = title, onDismiss = onDismiss) {
        Text(
            body,
            style = TrailType.body.withTrailReadingWeight(),
            color = LocalTrailColors.current.text,
        )
        LocalDialogActions(
            confirmLabel = confirmLabel,
            onDismiss = onDismiss,
            onConfirm = onConfirm,
            enabled = true,
            kind = TrailButtonKind.DANGER,
        )
    }
}

/** Wrap whole actions instead of shrinking the confirmation to the end of a short row. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LocalDialogActions(
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    enabled: Boolean,
    kind: TrailButtonKind,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
    ) {
        TrailButton(
            label = stringResource(R.string.common_cancel),
            onClick = onDismiss,
            modifier = Modifier.testTag("trail-dialog-cancel"),
            kind = TrailButtonKind.QUIET,
        )
        TrailButton(
            label = confirmLabel,
            onClick = onConfirm,
            modifier = Modifier.testTag("trail-dialog-confirm"),
            enabled = enabled,
            kind = kind,
        )
    }
}
