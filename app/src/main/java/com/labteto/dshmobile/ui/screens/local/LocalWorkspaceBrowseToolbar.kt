package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.ui.shenyan.SyMenuRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.labteto.dshmobile.R
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.components.TrailIconAction
import com.shenyan.designsystem.foundation.TrailSpace
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.shenyan.SyPopupMenu

/** Browsing retains its space; secondary operations share one discoverable menu. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LocalWorkspaceBrowseToolbar(
    importing: Boolean,
    enabled: Boolean,
    onImport: (() -> Unit)?,
    onProjects: (() -> Unit)?,
    onReview: (() -> Unit)?,
    onDownloads: (() -> Unit)?,
    onSelect: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    FlowRow(modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8, androidx.compose.ui.Alignment.Start),
        verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8)) {
        if (onImport != null) {
            TrailButton(
                label = stringResource(if (importing) R.string.trail_workspace_importing else R.string.trail_workspace_import),
                onClick = onImport, enabled = enabled && !importing, kind = TrailButtonKind.SECONDARY,
                modifier = Modifier.testTag("work_import_phone_file"),
            )
        }
        if (onSelect != null) {
            TrailButton(
                label = stringResource(R.string.trail_workspace_select), onClick = onSelect, enabled = enabled,
                kind = TrailButtonKind.QUIET, modifier = Modifier.testTag("work_files_select"),
            )
        }
        if (onProjects != null || onReview != null || onDownloads != null) {
            Box {
                TrailIconAction(
                    icon = FeatherIcons.MoreVertical,
                    label = stringResource(R.string.trail_workspace_more),
                    onClick = { expanded = true }, enabled = enabled, modifier = Modifier.testTag("work_files_more"),
                )
                SyPopupMenu(expanded = expanded, onDismiss = { expanded = false }) {
                    @Composable fun Entry(label: String, tag: String, action: (() -> Unit)?, available: Boolean = true, hint: String? = null) {
                        if (action != null) SyMenuRow(
                            text = label, subtitle = hint, enabled = available,
                            modifier = Modifier.testTag(tag),
                            onClick = { expanded = false; action() },
                        )
                    }
                    Entry("管理项目", "work_projects_open", onProjects, enabled)
                    Entry("代码审查", "work_git_review_entry", onReview, enabled)
                    Entry("打开下载", "work_downloads_open", onDownloads, hint = "完成的成果：手机存储/Download/神言神语")
                }
            }
        }
    }
}
