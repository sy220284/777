package com.labteto.dshmobile.ui.screens.tools

import android.net.Uri
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import com.labteto.dshmobile.R
import com.labteto.dshmobile.uicontract.UiGitHubEntry
import com.labteto.dshmobile.uicontract.UiGitHubRepo
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.components.TrailListRow
import com.shenyan.designsystem.components.TrailRule
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight

/** Read-only links: a file always opens on github.com; writes still require explicit approval. */
internal fun githubFileWebUrl(repo: String, branch: String, path: String): String =
    "https://github.com/" + repo.split('/').joinToString("/") { Uri.encode(it) } +
        "/blob/" + Uri.encode(branch) + "/" +
        path.split('/').joinToString("/") { Uri.encode(it) }

internal data class GitHubBrowseTarget(val repository: String, val directory: String)

/** The shown path is always the last successfully opened one, never the pending path. */
internal data class GitHubBrowseState(
    val repositories: List<UiGitHubRepo> = emptyList(),
    val entries: List<UiGitHubEntry> = emptyList(),
    val selectedRepository: String? = null,
    val currentDirectory: String = "",
    val loading: Boolean = false,
    val error: String? = null,
    val rootRead: Boolean = repositories.isNotEmpty(),
    val failedTarget: GitHubBrowseTarget? = null,
    val errorRes: Int? = null,
) {
    val hasReadableSnapshot: Boolean get() = rootRead || selectedRepository != null || entries.isNotEmpty()
}

@Composable
internal fun GitHubRepositoryBrowserSheet(
    state: GitHubBrowseState,
    onBack: () -> Unit,
    onOpenRepository: (String) -> Unit,
    onOpenFolder: (String) -> Unit,
    onRefresh: () -> Unit,
    onOpenFile: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalTrailColors.current
    val clipboard = LocalClipboardManager.current
    val selectedRepo = state.repositories.firstOrNull { it.fullName == state.selectedRepository }
    val error = state.error ?: state.errorRes?.let { stringResource(it) }
    SyResponsiveSheet(
        title = "GitHub 仓库",
        subtitle = state.selectedRepository?.let { repo ->
            if (state.currentDirectory.isEmpty()) repo else "$repo / ${state.currentDirectory}"
        } ?: stringResource(R.string.trail_github_preview_limit),
        onDismiss = onDismiss,
        scrollable = true,
    ) {
        TrailButton("刷新仓库", onRefresh, enabled = !state.loading, kind = TrailButtonKind.QUIET)
        if (state.selectedRepository != null) {
            TrailButton(
                if (state.currentDirectory.isEmpty()) "返回仓库列表" else "返回上级目录",
                onBack, enabled = !state.loading, kind = TrailButtonKind.QUIET,
            )
        }
        if (selectedRepo != null) {
            TrailButton("复制仓库地址", onClick = {
                clipboard.setText(AnnotatedString("https://github.com/${selectedRepo.fullName}"))
            }, enabled = !state.loading, kind = TrailButtonKind.QUIET)
        }
        when {
            state.loading -> TrailCapabilityReadStatus(
                "github-loading",
                stringResource(if (state.hasReadableSnapshot) R.string.trail_capability_refreshing
                    else R.string.trail_github_loading),
            )
            error != null -> TrailCapabilityReadStatus(
                "github-failed", error,
                if (state.hasReadableSnapshot) stringResource(R.string.trail_github_stale) else null,
                error = true,
            )
        }
        if (state.selectedRepository == null) {
            if (state.rootRead && error == null && !state.loading && state.repositories.isEmpty()) {
                Text("当前账户没有可浏览的仓库", style = TrailType.support.withTrailReadingWeight(),
                    color = colors.supporting)
            }
            state.repositories.forEach { repo ->
                TrailRule()
                TrailListRow(
                    repo.fullName + if (repo.privateRepo) " · 私有" else "",
                    supporting = repo.description.takeIf { it.isNotBlank() },
                    onClick = { onOpenRepository(repo.fullName) }, enabled = !state.loading,
                )
            }
        } else {
            if (!state.loading && error == null && state.entries.isEmpty()) {
                Text("该目录没有文件", style = TrailType.support.withTrailReadingWeight(),
                    color = colors.supporting)
            }
            state.entries.forEach { entry ->
                TrailRule()
                TrailListRow(
                    title = (if (entry.directory) "目录 · " else "文件 · ") + entry.name,
                    enabled = !state.loading && (entry.directory || selectedRepo != null),
                    onClick = {
                        if (entry.directory) onOpenFolder(entry.path)
                        else selectedRepo?.let { onOpenFile(githubFileWebUrl(it.fullName, it.defaultBranch, entry.path)) }
                    },
                )
            }
        }
    }
}
