package com.labteto.dshmobile.ui.screens.local

import com.shenyan.designsystem.components.SyActivityIndicator
import com.shenyan.designsystem.foundation.SyMetric

import android.content.Intent
import com.labteto.dshmobile.ui.components.FeatureBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import com.shenyan.designsystem.components.SyFlatSurface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.labteto.dshmobile.R
import com.labteto.dshmobile.local.files.LocalWorkspaceDirectoryEntry
import com.labteto.dshmobile.local.files.LocalWorkspaceDirectoryPage
import com.labteto.dshmobile.local.files.LocalWorkspaceSearchPage
import com.labteto.dshmobile.local.files.LocalWorkspaceFileChange
import com.labteto.dshmobile.local.session.LocalConversationFiles
import com.labteto.dshmobile.local.work.LocalWorkProjectSnapshot
import com.labteto.dshmobile.local.presentation.LocalRemoteGitDiffUi
import com.labteto.dshmobile.local.tools.LocalWorkspaceFile
import com.labteto.dshmobile.local.tools.LocalWorkspaceFilePreview
import com.labteto.dshmobile.ui.shenyan.SyButton
import com.labteto.dshmobile.ui.shenyan.SyButtonSize
import com.labteto.dshmobile.ui.shenyan.SyButtonVariant
import com.shenyan.designsystem.components.SyCheckboxControl
import com.shenyan.designsystem.components.SyCategoryRow
import com.shenyan.designsystem.components.SyEmptyState
import com.shenyan.designsystem.components.SyMaterialSurface
import com.shenyan.designsystem.components.SyMaterialTier
import com.shenyan.designsystem.components.SyLoadingState
import com.labteto.dshmobile.ui.shenyan.SySearchField
import com.labteto.dshmobile.ui.shenyan.SyTopBar
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet
import com.labteto.dshmobile.ui.components.MarkdownText
import com.labteto.dshmobile.ui.components.FeatherIcons
import com.labteto.dshmobile.ui.theme.SyShapes
import com.labteto.dshmobile.ui.theme.SyType
import com.labteto.dshmobile.ui.theme.wallpaperReadingBand
import com.labteto.dshmobile.ui.theme.rootSurface
import com.labteto.dshmobile.ui.theme.withReadingWeight
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay

private data class WorkspaceFirstPage(
    val directory: LocalWorkspaceDirectoryPage? = null,
    val search: LocalWorkspaceSearchPage? = null,
    val conversation: LocalConversationFiles? = null,
)

private class FileSelectionUi(
    val active: Boolean,
    val selected: Set<String>,
    val toggle: (String) -> Unit,
    val begin: (String) -> Unit,
)

private val LocalFileSelectionUi = compositionLocalOf<FileSelectionUi?> { null }

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun LocalWorkspaceFilesDialog(
    mode: LocalFilesMode,
    sessionId: String,
    workspacePath: String,
    loadWorkspace: suspend () -> List<LocalWorkspaceFile>,
    saveToDownloads: suspend (String) -> String = { error("下载目录保存功能不可用") },
    importFromPhone: (suspend (android.net.Uri) -> String)? = null,
    exportDirectoryArchive: (suspend (String, android.net.Uri) -> Int)? = null,
    loadDirectory: suspend (String) -> List<LocalWorkspaceDirectoryEntry> = { emptyList() },
    loadDirectoryPage: suspend (String, Int) -> LocalWorkspaceDirectoryPage = { path, offset ->
        if (offset == 0) LocalWorkspaceDirectoryPage(loadDirectory(path), null)
        else LocalWorkspaceDirectoryPage(emptyList(), null)
    },
    loadSearch: suspend (String) -> List<LocalWorkspaceFile> = { query ->
        loadWorkspace().filter { it.path.contains(query, ignoreCase = true) }
    },
    loadSearchPage: suspend (String, Int) -> LocalWorkspaceSearchPage = { search, offset ->
        if (offset == 0) LocalWorkspaceSearchPage(loadSearch(search), null)
        else LocalWorkspaceSearchPage(emptyList(), null)
    },
    stopSearch: suspend (String) -> Boolean = { false },
    projectActions: LocalWorkProjectsUiActions? = null,
    observeChanges: (List<String>) -> kotlinx.coroutines.flow.Flow<LocalWorkspaceFileChange> =
        { kotlinx.coroutines.flow.emptyFlow() },
    remoteGitBranches: (suspend (String) -> List<String>)? = null,
    compareLocalGit: (suspend (String, Boolean) -> LocalRemoteGitDiffUi)? = null,
    compareRemoteGit: (suspend (String, String, String) -> LocalRemoteGitDiffUi)? = null,
    compareCommitGit: (suspend (String, String) -> LocalRemoteGitDiffUi)? = null,
    findIndependentCodeReview: (suspend (String, String, LocalRemoteGitDiffUi) -> com.labteto.dshmobile.local.work.LocalIndependentCodeReview?)? = null,
    runIndependentCodeReview: (suspend (String, String, LocalRemoteGitDiffUi) -> com.labteto.dshmobile.local.work.LocalIndependentCodeReview)? = null,
    acceptIndependentCodeReview: (suspend (String, String, com.labteto.dshmobile.local.work.LocalIndependentCodeReview, LocalRemoteGitDiffUi) -> Boolean)? = null,
    findIndependentSecurityReview: (suspend (String, String, LocalRemoteGitDiffUi) -> com.labteto.dshmobile.local.work.LocalSecurityReview?)? = null,
    runIndependentSecurityReview: (suspend (String, String, LocalRemoteGitDiffUi) -> com.labteto.dshmobile.local.work.LocalSecurityReview)? = null,
    approveIndependentSecurityReview: (suspend (String, String, com.labteto.dshmobile.local.work.LocalSecurityReview, LocalRemoteGitDiffUi) -> Boolean)? = null,
    loadConversation: suspend (String) -> LocalConversationFiles,
    loadPreview: suspend (String) -> LocalWorkspaceFilePreview,
    loadPreviewPage: suspend (String, Long) -> LocalWorkspaceFilePreview = { path, _ -> loadPreview(path) },
    onDismiss: () -> Unit,
    initialFilePath: String? = null,
    entryRequest: Int = 0,
    onInitialFilePathConsumed: (String) -> Unit = {},
    initialFileOrigin: WorkspaceFileOrigin? = null,
    relocatedReadPath: suspend (String, String) -> String? = { _, _ -> null },
) = LocalWorkspaceBrowserScope(mode, sessionId, workspacePath, entryRequest, onDismiss) {
    frame, openConversation, locate, leaveLevel ->
    val mode = frame.mode
    var loading by remember(mode, sessionId) { mutableStateOf(true) }
    var error by remember(mode, sessionId) { mutableStateOf<String?>(null) }
    var workspace by remember(mode, sessionId) { mutableStateOf(emptyList<LocalWorkspaceFile>()) }
    var entries by remember(mode, sessionId) { mutableStateOf(emptyList<LocalWorkspaceDirectoryEntry>()) }
    var nextDirectoryOffset by remember(mode, sessionId) { mutableStateOf<Int?>(null) }
    var loadingNextPage by remember(mode, sessionId) { mutableStateOf(false) }
    var pageReadError by remember(mode, sessionId) { mutableStateOf<String?>(null) }
    var nextSearchOffset by remember(mode, sessionId) { mutableStateOf<Int?>(null) }
    var loadingNextSearchPage by remember(mode, sessionId) { mutableStateOf(false) }
    var searchPageError by remember(mode, sessionId) { mutableStateOf<String?>(null) }
    var conversation by remember(mode, sessionId) { mutableStateOf(LocalConversationFiles()) }
    var preview by remember(mode, sessionId) { mutableStateOf<LocalWorkspaceFilePreview?>(null) }
    var previewTarget by remember(mode, sessionId) { mutableStateOf<WorkspacePreviewTarget?>(null) }
    val previewPreviousOffsets = remember(mode, sessionId) { mutableStateListOf<Long>() }
    val targetPath = initialFilePath?.takeIf { path ->
        frame.isEntry && (initialFileOrigin == null || initialFileOrigin.matches(sessionId, path))
    }
    var previewPath by com.labteto.dshmobile.ui.components.rememberNavigationEntryState(targetPath, entryRequest, mode, sessionId)
    var previewOrigin by rememberSaveable(mode, sessionId, workspacePath, entryRequest, stateSaver = workspaceFileOriginSaver) {
        mutableStateOf(initialFileOrigin?.takeIf { it.matches(sessionId, targetPath) })
    }
    var previewLoading by remember(mode, sessionId) { mutableStateOf(false) }
    var previewEpoch by remember(mode, sessionId) { mutableStateOf(0L) }
    var previewJob by remember(mode, sessionId) { mutableStateOf<Job?>(null) }

    fun invalidatePreview() {
        previewEpoch++
        previewJob?.cancel()
        previewJob = null
        previewLoading = false
    }
    var directory by com.labteto.dshmobile.ui.components.rememberNavigationEntryState(
        frame.directory, entryRequest, mode, sessionId,
    )
    var section by com.labteto.dshmobile.ui.components.rememberNavigationEntryState(
        frame.section, entryRequest, mode, sessionId,
    )
    var query by com.labteto.dshmobile.ui.components.rememberNavigationEntryState("", entryRequest, mode, sessionId)
    // Keep scroll position when preview replaces the list or a containing folder takes the foreground.
    val listing = rememberSaveable(section, directory, query.trim(), saver = LazyListState.Saver) { LazyListState() }
    val readGate = remember(mode, sessionId, workspacePath, entryRequest) { WorkspaceReadGate() }
    var directoryReadJob by remember(readGate) { mutableStateOf<Job?>(null) }
    var activeRead by remember(readGate) {
        mutableStateOf(readGate.request(mode, sessionId, directory, section, query))
    }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val selectionScope = listOf(mode.name, sessionId, workspacePath, section.toString(), directory, entryRequest.toString())
    val selection = rememberSaveable(selectionScope, saver = workspaceSelectionSaver(selectionScope)) {
        WorkspaceSelectionState()
    }
    var selecting by selection.active
    val selected = selection.paths
    var sharing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var savedLocation by remember(mode, sessionId, section, directory) { mutableStateOf<String?>(null) }
    var importedLocation by remember(mode, sessionId) { mutableStateOf<String?>(null) }
    var importing by remember(mode, sessionId) { mutableStateOf(false) }
    var shareError by remember(mode, sessionId, section, directory) { mutableStateOf<String?>(null) }
    var gitSheetOpen by remember(mode, sessionId) { mutableStateOf(false) }
    var gitIsLocal by remember(mode, sessionId) { mutableStateOf(false) }
    var gitIsCommit by remember(mode, sessionId) { mutableStateOf(false) }
    var gitCommitInput by remember(mode, sessionId) { mutableStateOf("") }
    var projectsSheetOpen by remember(mode, sessionId) { mutableStateOf(false) }
    var localGitRead by remember(mode, sessionId, workspacePath, entryRequest) {
        mutableStateOf<WorkspaceGitRead?>(null)
    }
    var gitLoading by remember(mode, sessionId) { mutableStateOf(false) }
    var gitError by remember(mode, sessionId) { mutableStateOf<String?>(null) }
    var gitRepository by remember(mode, sessionId) { mutableStateOf(".") }
    var gitBranches by remember(mode, sessionId) { mutableStateOf(emptyList<String>()) }
    var gitBranchQuery by remember(mode, sessionId) { mutableStateOf("") }
    var gitSelectedRef by remember(mode, sessionId) { mutableStateOf<String?>(null) }
    var gitResult by remember(mode, sessionId) { mutableStateOf<LocalRemoteGitDiffUi?>(null) }
    var codeReview by remember(mode, sessionId) { mutableStateOf<com.labteto.dshmobile.local.work.LocalIndependentCodeReview?>(null) }
    var codeReviewBusy by remember(mode, sessionId) { mutableStateOf(false) }
    var codeReviewError by remember(mode, sessionId) { mutableStateOf<String?>(null) }
    var codeReviewConfirm by remember(mode, sessionId) { mutableStateOf(false) }
    var securityReview by remember(mode, sessionId) { mutableStateOf<com.labteto.dshmobile.local.work.LocalSecurityReview?>(null) }
    var securityReviewBusy by remember(mode, sessionId) { mutableStateOf(false) }
    var securityReviewError by remember(mode, sessionId) { mutableStateOf<String?>(null) }
    var securityReviewConfirm by remember(mode, sessionId) { mutableStateOf(false) }
    var gitJob by remember(mode, sessionId) { mutableStateOf<Job?>(null) }
    val chooserTitle = stringResource(R.string.local_files_share_chooser)
    val failedText = stringResource(R.string.local_files_share_failed)
    val limitText = stringResource(R.string.local_files_share_limit, MAX_LOCAL_SHARE_FILES)
    val shareableFiles = remember(mode, section, entries, workspace, conversation, query) {
        val normalizedQuery = query.trim()
        val candidates = when (mode) {
            LocalFilesMode.WORKSPACE -> when {
                normalizedQuery.isNotBlank() -> workspace
                section == -1 -> emptyList()
                else -> entries.filterNot(LocalWorkspaceDirectoryEntry::isDirectory).map {
                    LocalWorkspaceFile(it.path, it.bytes, it.modifiedAt)
                }
            }
            LocalFilesMode.CONVERSATION ->
                (conversation.artifacts + conversation.involved).distinctBy { it.path }
        }
        candidates.filter { file ->
            isShareableWorkspacePath(file.path) &&
                (mode == LocalFilesMode.WORKSPACE ||
                    workspaceConversationMatch(file.path, normalizedQuery, conversation.attachmentNames))
        }
    }
    val visibleSharePaths = remember(shareableFiles) {
        shareableFiles.map { it.path }.distinct()
    }

    val hiddenSelectionCount = if (selecting) {
        val visible = remember(visibleSharePaths) { visibleSharePaths.toHashSet() }
        selected.count { it !in visible }
    } else 0

    fun toggle(path: String) {
        if (path !in visibleSharePaths || !isShareableWorkspacePath(path)) return
        if (path in selected) selected.remove(path)
        else if (selected.size < MAX_LOCAL_SHARE_FILES) selected.add(path)
        else shareError = limitText
    }

    val changedFile = "文件已发生变化，请重新读取当前文件。"

    fun previewUnavailable(reason: String) {
        // Keep the selected path for Retry, but retire the old bytes and every transfer action.
        preview = null
        previewTarget = null
        previewPreviousOffsets.clear()
        error = reason
    }

    suspend fun ownsDelivery(epoch: Long?, paths: List<String>): Boolean {
        if (epoch == null) return true // A user-selected list, not a historical preview.
        val target = previewTarget ?: return false
        if (previewEpoch != epoch || target.source != previewPath || target.path != paths.singleOrNull()) return false
        try {
            target.requireCurrent()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (previewEpoch == epoch && previewTarget === target) previewUnavailable(changedFile)
            return false
        }
        return previewEpoch == epoch && previewTarget === target && preview?.file?.path == target.path
    }

    fun share(paths: List<String>, expectedPreview: Long? = null) {
        if (sharing || paths.isEmpty()) return
        sharing = true
        shareError = null
        scope.launch {
            try {
                val intent = withContext(Dispatchers.IO) {
                    createLocalWorkspaceShareIntent(context, workspacePath, paths)
                }
                if (!ownsDelivery(expectedPreview, paths)) return@launch
                context.startActivity(Intent.createChooser(intent, chooserTitle))
                selected.clear()
                selecting = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                shareError = failedText
            } finally {
                sharing = false
            }
        }
    }

    fun save(paths: List<String>, expectedPreview: Long? = null) {
        if (saving || paths.isEmpty()) return
        saving = true
        shareError = null
        savedLocation = null
        scope.launch {
            val exported = mutableListOf<String>()
            try {
                if (!ownsDelivery(expectedPreview, paths)) return@launch
                for (path in paths.distinct()) exported += saveToDownloads(path)
                savedLocation = if (exported.size == 1) {
                    "已保存：${exported.single()}"
                } else {
                    "已保存 ${exported.size} 个文件到 Download/神言神语"
                }
                selected.clear()
                selecting = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                shareError = "已保存 ${exported.size} 个文件；剩余文件保存失败：${failure.message.orEmpty()}"
            } finally {
                saving = false
            }
        }
    }

    fun openDownloads() {
        // Try the exact folder in the Android document provider first.
        val folder = android.provider.DocumentsContract.buildDocumentUri(
            "com.android.externalstorage.documents", "primary:Download/神言神语")
        val directOpened = try {
            context.startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(folder, android.provider.DocumentsContract.Document.MIME_TYPE_DIR)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
            true
        } catch (_: android.content.ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
        if (!directOpened) {
            try {
                context.startActivity(Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS))
                shareError = "请进入「神言神语」文件夹：手机存储/Download/神言神语"
            } catch (failure: Exception) {
                shareError = "请在手机文件管理器打开：手机存储/Download/神言神语"
            }
        }
    }

    /** Restore two independent durable reports for every Git comparison mode. */
    suspend fun restoreReviewHistory(diff: LocalRemoteGitDiffUi) {
        if (diff.truncated || diff.patch.isBlank()) return
        try {
            val saved = findIndependentCodeReview?.invoke(sessionId, gitRepository, diff)
            currentCoroutineContext().ensureActive()
            codeReview = saved
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            currentCoroutineContext().ensureActive()
            codeReviewError = failure.message ?: "读取历史代码审查记录失败"
        }
        try {
            val saved = findIndependentSecurityReview?.invoke(sessionId, gitRepository, diff)
            currentCoroutineContext().ensureActive()
            securityReview = saved
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            currentCoroutineContext().ensureActive()
            securityReviewError = failure.message ?: "读取历史安全审查记录失败"
        }
    }

    /** Review current tracked edits directly, even when the repo has no remote. */
    fun openLocalGitComparison() {
        val compare = compareLocalGit ?: return
        gitJob?.cancel()
        val read = workspaceGitRead(directory, localGitRead)
        localGitRead = read
        gitRepository = read.repository
        gitIsLocal = true
        gitIsCommit = false
        gitSheetOpen = true
        gitBranches = emptyList()
        gitSelectedRef = null
        gitResult = null
        gitError = null
        codeReview = null
        codeReviewError = null
        securityReview = null
        securityReviewError = null
        gitJob = scope.launch {
            gitLoading = true
            try {
                val diff = compare(read.repository, read.includeUntracked)
                currentCoroutineContext().ensureActive()
                gitResult = diff
                restoreReviewHistory(diff)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                gitError = failure.message ?: "读取本地 Git 修改失败"
            } finally {
                if (currentCoroutineContext().isActive) gitLoading = false
            }
        }
    }

    fun openGitComparison() {
        val listBranches = remoteGitBranches ?: return
        gitJob?.cancel()
        gitRepository = directory.ifBlank { "." }
        gitIsLocal = false
        gitIsCommit = false
        gitSheetOpen = true
        gitError = null
        gitSelectedRef = null
        gitResult = null
        codeReview = null
        codeReviewError = null
        securityReview = null
        securityReviewError = null
        gitBranches = emptyList()
        gitBranchQuery = ""
        gitJob = scope.launch {
            gitLoading = true
            try {
                val branches = listBranches(gitRepository)
                currentCoroutineContext().ensureActive()
                gitBranches = branches
                if (gitBranches.isEmpty()) {
                    gitError = "当前目录没有可比较的本地远端跟踪分支。请先在该 Git 仓库中获取远端分支。"
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                gitError = failure.message ?: "读取本地 Git 分支失败"
            } finally {
                if (currentCoroutineContext().isActive) gitLoading = false
            }
        }
    }

    fun compareGitReference(reference: String) {
        val compare = compareRemoteGit ?: return
        if (gitLoading || reference !in gitBranches) return
        val remote = reference.substringBefore('/')
        val branch = reference.substringAfter('/')
        gitJob?.cancel()
        gitJob = scope.launch {
            gitLoading = true
            gitSelectedRef = reference
            gitResult = null
            codeReview = null
            codeReviewError = null
            securityReview = null
            securityReviewError = null
            gitError = null
            try {
                val diff = compare(gitRepository, remote, branch)
                currentCoroutineContext().ensureActive()
                gitResult = diff
                // Reopening the same diff reuses its durable report instead of charging for another review.
                restoreReviewHistory(diff)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                gitError = failure.message ?: "比较远端分支失败"
            } finally {
                if (currentCoroutineContext().isActive) gitLoading = false
            }
        }
    }


    /** A single advanced target field, using the same review and approval pipeline as other diffs. */
    fun openCommitComparison() {
        if (compareCommitGit == null) return
        gitJob?.cancel()
        gitRepository = directory.ifBlank { "." }
        gitIsLocal = false
        gitIsCommit = true
        gitSheetOpen = true
        gitCommitInput = ""
        gitBranches = emptyList()
        gitSelectedRef = null
        gitResult = null
        gitError = null
        codeReview = null
        codeReviewError = null
        securityReview = null
        securityReviewError = null
    }

    fun loadCommitComparison() {
        val compare = compareCommitGit ?: return
        val commit = gitCommitInput.trim()
        if (commit.isEmpty()) {
            gitError = "请粘贴要审查的 Git 提交哈希"
            return
        }
        gitJob?.cancel()
        gitJob = scope.launch {
            gitLoading = true
            gitError = null
            gitResult = null
            gitSelectedRef = null
            codeReview = null
            codeReviewError = null
            securityReview = null
            securityReviewError = null
            try {
                val diff = compare(gitRepository, commit)
                currentCoroutineContext().ensureActive()
                gitResult = diff
                gitSelectedRef = diff.trackingRef
                restoreReviewHistory(diff)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                gitError = failure.message ?: "读取指定提交失败"
            } finally {
                if (currentCoroutineContext().isActive) gitLoading = false
            }
        }
    }

    val readFilesFailed = stringResource(R.string.local_files_read_failed)
    val previewFailed = stringResource(R.string.local_files_preview_failed)

    fun openPreview(path: String) {
        directoryReadJob?.cancel()
        invalidatePreview()
        previewPreviousOffsets.clear()
        val epoch = previewEpoch
        if (path != previewPath) previewOrigin = null
        previewPath = path
        val source = previewOrigin
        preview = null
        previewTarget = null
        previewLoading = true
        error = null
        // The initiating row leaves composition on open. Its coroutine must not own the read.
        previewJob = scope.launch {
            try {
                val target = WorkspacePreviewTarget.bind(path, sessionId, source, relocatedReadPath)
                if (previewEpoch != epoch) return@launch
                val loaded = target.first(loadPreview)
                if (previewEpoch == epoch) {
                    previewTarget = target
                    preview = loaded
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (previewEpoch == epoch) previewUnavailable(failure.message ?: previewFailed)
            } finally {
                if (previewEpoch == epoch) {
                    previewLoading = false
                    previewJob = null
                }
            }
        }
    }

    fun transferPreview(
        expected: LocalWorkspaceFilePreview?,
        boundTarget: WorkspacePreviewTarget?,
        epoch: Long,
        download: Boolean,
        external: Boolean = false,
    ) {
        if (expected == null || preview !== expected || previewEpoch != epoch || previewTarget !== boundTarget) return
        val target = boundTarget?.takeIf { it.source == previewPath } ?: return
        if (sharing || saving || !isShareableWorkspacePath(expected.file.path) ||
            !workspaceCanTransferPreview(target.path, expected, loading, previewLoading, error)) return
        previewLoading = true
        previewJob = scope.launch {
            try {
                val same = target.matches(expected, loadPreviewPage)
                if (epoch != previewEpoch || preview !== expected) return@launch
                if (!same) {
                    previewUnavailable(changedFile)
                    return@launch
                }
                val paths = listOf(expected.file.path)
                if (external) {
                    val intent = withContext(Dispatchers.IO) {
                        workspaceViewIntent(context, ReadOnlyResource(workspacePath, expected.file))
                    }
                    if (!ownsDelivery(epoch, paths) || preview !== expected) return@launch
                    shareError = null
                    try {
                        context.startActivity(Intent.createChooser(intent, "选择查看应用"))
                    } catch (_: Exception) {
                        shareError = "未能打开查看应用，可保存到下载后再试。"
                    }
                } else if (download) save(paths, epoch) else share(paths, epoch)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (epoch == previewEpoch) previewUnavailable(failure.message ?: previewFailed)
            } finally {
                if (epoch == previewEpoch) {
                    previewLoading = false
                    previewJob = null
                }
            }
        }
    }

    suspend fun pagePreview(offset: Long, backward: Boolean) {
        val target = previewTarget?.takeIf { it.source == previewPath } ?: return
        val previous = preview ?: return
        if (previewLoading || sharing || saving || error != null) return
        invalidatePreview()
        val epoch = previewEpoch
        previewJob = currentCoroutineContext()[Job]
        previewLoading = true
        error = null
        try {
            val loaded = target.page(offset, loadPreviewPage)
            if (previewEpoch == epoch) {
                require(loaded.offset == offset && loaded.file.path == previous.file.path &&
                    loaded.file.bytes == previous.file.bytes &&
                    loaded.file.modifiedAt == previous.file.modifiedAt) {
                    "文件预览内容已经发生变化，请刷新后重试"
                }
                if (backward) {
                    if (previewPreviousOffsets.isNotEmpty()) previewPreviousOffsets.removeAt(previewPreviousOffsets.lastIndex)
                } else previewPreviousOffsets.add(previous.offset)
                preview = loaded
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (previewEpoch == epoch) previewUnavailable(failure.message ?: previewFailed)
        } finally {
            if (previewEpoch == epoch) {
                previewLoading = false
                previewJob = null
            }
        }
    }

    fun requestFiles(force: Boolean = true) {
        val next = readGate.request(mode, sessionId, directory, section, query, force)
        if (next === activeRead) return
        // Invalidate immediately, before any debounce, so A -> B -> A cannot publish the first A.
        activeRead = next
        directoryReadJob?.cancel()
        loading = true
        invalidatePreview()
        preview = null
        error = null
    }

    fun changeQuery(text: String) {
        query = text
        if (mode == LocalFilesMode.WORKSPACE) requestFiles(force = false)
    }

    // Exactly one producer for the initial snapshot, folder entry, debounced search and refresh.
    val request = activeRead
    LaunchedEffect(readGate, request) {
        loadingNextPage = false
        loadingNextSearchPage = false
        nextSearchOffset = null
        nextDirectoryOffset = null
        pageReadError = null
        searchPageError = null
        readGate.read(
            request,
            load = {
                when {
                    request.mode == LocalFilesMode.CONVERSATION ->
                        WorkspaceFirstPage(conversation = loadConversation(request.sessionId))
                    request.query.isNotEmpty() -> {
                        delay(280)
                        WorkspaceFirstPage(search = loadSearchPage(request.query, 0))
                    }
                    request.section == -1 -> WorkspaceFirstPage()
                    else -> WorkspaceFirstPage(directory = readGate.directoryWindow(
                        request, 0, frame.anchor, loadDirectoryPage,
                    ))
                }
            },
            success = { page ->
                entries = page.directory?.entries.orEmpty()
                nextDirectoryOffset = page.directory?.nextOffset
                workspace = page.search?.files.orEmpty()
                nextSearchOffset = page.search?.nextOffset
                conversation = page.conversation ?: LocalConversationFiles()
                // Never discard offscreen selections based on a partial directory/search page.
                val complete = page.conversation != null ||
                    (request.query.isBlank() && nextDirectoryOffset == null)
                val available = when (request.mode) {
                    LocalFilesMode.WORKSPACE -> entries.filterNot { it.isDirectory }.map { it.path }
                    LocalFilesMode.CONVERSATION -> (conversation.artifacts + conversation.involved).map { it.path }
                }.toSet()
                val retained = retainedWorkspaceFiles(
                    selected.toList(), available, complete, request.mode, request.section, request.directory,
                )
                val removed = selected.size - retained.size
                if (removed > 0) {
                    selected.clear()
                    selected.addAll(retained)
                    shareError = "已移除 $removed 个不再可用的已选文件，其余选择已保留"
                }
                previewPath?.let(::openPreview)
            },
            failure = { failure -> error = failure.message ?: readFilesFailed },
            settled = { loading = false },
        )
    }

    fun fetchNextDirectoryPage(continueLocation: Boolean = false) {
        val offset = nextDirectoryOffset ?: return
        if (loading || loadingNextPage || previewPath != null || query.isNotBlank() ||
            mode != LocalFilesMode.WORKSPACE || section < 0) return
        val owner = activeRead
        val currentDirectory = directory
        val target = frame.anchor?.takeIf { continueLocation && frame.directory == currentDirectory }
        if (target == null && pageReadError != null) return
        pageReadError = null
        loadingNextPage = true
        directoryReadJob = scope.launch {
            try {
                val page = readGate.directoryWindow(owner, offset, target, loadDirectoryPage)
                if (readGate.owns(owner) && directory == currentDirectory && query.isBlank()) {
                    entries = entries + page.entries
                    nextDirectoryOffset = page.nextOffset
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (readGate.owns(owner)) pageReadError = failure.message ?: readFilesFailed
            } finally {
                if (readGate.owns(owner)) loadingNextPage = false
            }
        }
    }

    fun fetchNextSearchPage() {
        val offset = nextSearchOffset ?: return
        val search = query.trim()
        if (loading || loadingNextSearchPage || searchPageError != null || search.isEmpty() ||
            mode != LocalFilesMode.WORKSPACE) return
        val owner = activeRead
        loadingNextSearchPage = true
        scope.launch {
            try {
                val page = loadSearchPage(search, offset)
                if (readGate.owns(owner) && query.trim() == search) {
                    workspace = workspace + page.files
                    nextSearchOffset = page.nextOffset
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (readGate.owns(owner)) searchPageError = failure.message ?: readFilesFailed
            } finally {
                if (readGate.owns(owner)) loadingNextSearchPage = false
            }
        }
    }

    // A file change invalidates the preview immediately, even when opened from a conversation.
    val watchedPreview = previewPath
    val observedPaths = when {
        watchedPreview != null -> listOfNotNull(watchedPreview, previewTarget?.path).distinct()
        mode != LocalFilesMode.WORKSPACE -> emptyList()
        request.query.isNotBlank() -> listOf(".") + workspace.take(64).map(LocalWorkspaceFile::path)
        section < 0 -> emptyList()
        else -> listOf(directory.ifBlank { "." })
    }
    LaunchedEffect(readGate, request, watchedPreview, observedPaths) {
        if (observedPaths.isEmpty()) return@LaunchedEffect
        try {
            observeChanges(observedPaths).collectLatest { change ->
                if (!readGate.owns(request)) return@collectLatest
                if (watchedPreview != null) {
                    if (watchedPreview == previewPath &&
                        observedPaths.any { workspaceChangeAffectsPreview(change.path, it) }) {
                        invalidatePreview()
                        previewUnavailable(changedFile)
                    }
                } else {
                    delay(300)
                    if (readGate.owns(request) && previewPath == null && !loading) requestFiles()
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (readGate.owns(request) && mode == LocalFilesMode.WORKSPACE) {
                pageReadError = failure.message ?: "文件变化监听失败，请手动刷新"
            }
        }
    }

    // Cursor cleanup never starts a read and never restarts on a local conversation filter.
    LaunchedEffect(readGate, request.query) {
        if (request.query.isBlank()) return@LaunchedEffect
        try {
            awaitCancellation()
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { stopSearch(request.query) }
        }
    }
    LaunchedEffect(mode, sessionId, targetPath, entryRequest) {
        val target = targetPath ?: return@LaunchedEffect
        previewOrigin = initialFileOrigin
        selecting = false
        selected.clear()
        if (previewPath != target) {
            previewPath = target
            requestFiles()
        }
        onInitialFilePathConsumed(target)
    }

    val phoneFilePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { pickedUris ->
        val importFile = importFromPhone
        if (importFile != null && pickedUris.isNotEmpty() && !importing) {
            scope.launch {
                importing = true
                importedLocation = null
                var completed = 0
                var firstPath: String? = null
                try {
                    pickedUris.distinct().forEach { uri ->
                        val path = importFile(uri)
                        if (firstPath == null) firstPath = path
                        completed++
                    }
                    if (completed == 1) previewPath = firstPath
                    requestFiles()
                    importedLocation = "已将 $completed 个手机文件导入工作区" +
                        if (completed == 1) "：${firstPath.orEmpty()}" else ""
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    if (completed > 0) requestFiles()
                    importedLocation = "已导入 $completed 个文件，其余文件导入失败：${failure.message.orEmpty()}"
                } finally {
                    importing = false
                }
            }
        }
    }

    fun navigateBack() {
        invalidatePreview()
        when {
            selecting -> {
                selecting = false
                selected.clear()
                shareError = null
            }
            preview != null || previewPath != null -> {
                preview = null
                previewPath = null
                previewTarget = null
                previewOrigin = null
                error = null
            }
            query.isNotBlank() -> changeQuery("")
            frame.returnsToSource(directory) -> leaveLevel()
            mode == LocalFilesMode.WORKSPACE && section >= 0 -> {
                if (directory.isNotEmpty() &&
                    directory != "任务" && directory != "交付成果") {
                    directory = directory.substringBeforeLast('/', "")
                } else {
                    directory = ""
                    section = -1
                }
                requestFiles()
            }
            else -> leaveLevel()
        }
    }

    val hasInternalBackLayer =
        !frame.isEntry ||
        preview != null ||
            previewPath != null ||
            (mode == LocalFilesMode.WORKSPACE && section >= 0) ||
            selecting || query.isNotBlank()
    FeatureBackHandler(enabled = hasInternalBackLayer, onBack = ::navigateBack)

    SyFlatSurface(Modifier.fillMaxSize(), color = com.shenyan.designsystem.foundation.LocalSyColors.current.rootSurface()) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                val headerTitle = when {
                    preview != null -> preview?.file?.path?.substringAfterLast('/').orEmpty()
                    mode == LocalFilesMode.WORKSPACE && directory.contains('/') ->
                        directory.substringAfterLast('/')
                    mode == LocalFilesMode.WORKSPACE && section == 0 ->
                        stringResource(R.string.local_workspace_tasks)
                    mode == LocalFilesMode.WORKSPACE && section == 1 ->
                        stringResource(R.string.local_workspace_deliverables)
                    mode == LocalFilesMode.WORKSPACE && section == 2 ->
                        stringResource(R.string.local_workspace_other_files)
                    mode == LocalFilesMode.WORKSPACE -> stringResource(R.string.app_project_title)
                    else -> stringResource(R.string.local_files_conversation_title)
                }
                val headerSubtitle = when {
                    preview != null -> null // Full path and producer version are selectable in the reader.
                    mode == LocalFilesMode.WORKSPACE && section >= 0 ->
                        directory.takeIf(String::isNotEmpty)?.replace("/", " / ")
                            ?: stringResource(R.string.app_project_title)
                    else -> null
                }
                SyTopBar(
                    title = headerTitle,
                    subtitle = headerSubtitle,
                    onBack = ::navigateBack,
                    backContentDescription = stringResource(
                        if (preview != null || previewPath != null || directory.isNotEmpty() || frame.anchor != null) {
                            R.string.local_files_back_to_files
                        } else {
                            R.string.local_files_back
                        },
                    ),
                    modifier = Modifier.let { base ->
                        val selectedPath = previewPath ?: targetPath
                        if (!selectedPath.isNullOrBlank()) {
                            base.localArtifactSharedBounds(workspacePath, selectedPath)
                        } else base
                    },
                    largeTitle = preview == null && directory.isEmpty() &&
                        (mode != LocalFilesMode.WORKSPACE || section == -1),
                    actionIcon = FeatherIcons.RefreshCw,
                    actionContentDescription = stringResource(R.string.local_files_refresh),
                    actionEnabled = !loading && !previewLoading && !sharing && !saving,
                    onAction = { requestFiles() },
                )

                if (mode == LocalFilesMode.WORKSPACE && section >= 0 &&
                    previewPath == null && query.isBlank()) {
                    LocalWorkspacePathBreadcrumb(directory = directory, section = section) { destination ->
                        if (directory != destination) {
                            directory = destination
                            requestFiles()
                        }
                    }
                }

                if (previewPath == null) SySearchField(query, ::changeQuery,
                    placeholder = stringResource(if (mode == LocalFilesMode.WORKSPACE)
                        R.string.journey_workspace_search else R.string.journey_conversation_files_search),
                    modifier = Modifier.padding(horizontal = SyMetric.gapLg, vertical = SyMetric.gapMd))

                if (mode == LocalFilesMode.WORKSPACE && previewPath == null && !selecting) {
                    LocalWorkspaceBrowseToolbar(
                        importing = importing,
                        enabled = !loading,
                        onImport = if (section == -1 && query.isBlank() && importFromPhone != null) {
                            { phoneFilePicker.launch(arrayOf("*/*")) }
                        } else null,
                        onProjects = if (projectActions != null) ({ projectsSheetOpen = true }) else null,
                        onReview = if (compareLocalGit != null || compareCommitGit != null ||
                            (remoteGitBranches != null && compareRemoteGit != null)) ({
                            when {
                                compareLocalGit != null -> openLocalGitComparison()
                                remoteGitBranches != null && compareRemoteGit != null -> openGitComparison()
                                compareCommitGit != null -> openCommitComparison()
                            }
                        }) else null,
                        onDownloads = if (section == -1 && query.isBlank()) ::openDownloads else null,
                        onSelect = if (!loading && error == null && visibleSharePaths.isNotEmpty()) {
                            { selecting = true }
                        } else null,
                        modifier = Modifier.padding(horizontal = SyMetric.gapLg),
                    )
                }
                if (exportDirectoryArchive != null) WorkspaceDirectoryArchiveAction(
                    sourceDirectory = directory.takeIf {
                        mode == LocalFilesMode.WORKSPACE && previewPath == null && query.isBlank() && !selecting
                    }.orEmpty(),
                    scopeKey = "$sessionId/$workspacePath",
                    enabled = !loading && error == null,
                    exportArchive = exportDirectoryArchive,
                    onSaved = { savedLocation = it },
                    onError = { shareError = it },
                )
                val fileNotice = Modifier.fillMaxWidth().padding(horizontal = SyMetric.gapLg).wallpaperReadingBand()
                if (previewPath == null && query.isNotBlank() && mode == LocalFilesMode.WORKSPACE) {
                    Text(stringResource(R.string.local_workspace_search_scope),
                        modifier = fileNotice.padding(vertical = SyMetric.gapXs),
                        style = SyType.caption11.withReadingWeight(),
                        color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary)
                }
                if (previewPath == null && !loading && error == null && (selecting || visibleSharePaths.isNotEmpty())) {
                    if (selecting) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = SyMetric.gapLg),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
                        ) {
                            Text(
                                stringResource(R.string.local_files_selected_count, selected.size),
                                modifier = Modifier.weight(1f),
                                style = SyType.small13Strong.withReadingWeight(),
                                color = com.shenyan.designsystem.foundation.LocalSyColors.current.text,
                            )
                            SyButton(
                                text = stringResource(R.string.common_cancel),
                                onClick = { selecting = false; selected.clear(); shareError = null },
                                size = SyButtonSize.Small,
                                variant = SyButtonVariant.Ghost,
                            )
                        }
                        if (hiddenSelectionCount > 0) {
                            Text(
                                "其中 $hiddenSelectionCount 个不在当前列表，分享和保存仍会包含它们。",
                                modifier = fileNotice.padding(vertical = SyMetric.gapXs),
                                style = SyType.caption11.withReadingWeight(),
                                color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
                            )
                        }
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().padding(
                                horizontal = SyMetric.gapLg, vertical = SyMetric.gapSm,
                            ),
                            horizontalArrangement = Arrangement.spacedBy(SyMetric.gapSm),
                            verticalArrangement = Arrangement.spacedBy(SyMetric.gapSm),
                        ) {
                            SyButton(
                                text = stringResource(R.string.local_files_select_all),
                                enabled = visibleSharePaths.isNotEmpty(),
                                onClick = {
                                    val additions = visibleSharePaths.filterNot { it in selected }
                                    val remaining = (MAX_LOCAL_SHARE_FILES - selected.size).coerceAtLeast(0)
                                    selected.addAll(additions.take(remaining))
                                    shareError = if (additions.size > remaining) limitText else null
                                },
                                size = SyButtonSize.Small,
                                variant = SyButtonVariant.Outline,
                            )
                            SyButton(
                                text = stringResource(R.string.local_files_share_selected),
                                onClick = { share(selected.toList()) },
                                enabled = selected.isNotEmpty() && !sharing && !saving,
                                size = SyButtonSize.Small,
                            )
                            SyButton(
                                text = "保存到下载",
                                onClick = { save(selected.toList()) },
                                enabled = selected.isNotEmpty() && !sharing && !saving,
                                size = SyButtonSize.Small,
                                variant = SyButtonVariant.Outline,
                            )
                        }
                    } else if (mode != LocalFilesMode.WORKSPACE) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = SyMetric.gapLg),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            SyButton(
                                text = stringResource(R.string.local_files_select),
                                onClick = { selecting = true },
                                size = SyButtonSize.Small,
                                variant = SyButtonVariant.Ghost,
                            )
                        }
                    }
                }
                val currentTarget = previewTarget?.takeIf { it.source == previewPath }
                val displayedPreview = preview
                val displayedEpoch = previewEpoch
                if (workspaceCanTransferPreview(currentTarget?.path, preview, loading, previewLoading, error) &&
                    currentTarget?.path?.let(::isShareableWorkspacePath) == true) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = SyMetric.gapLg),
                        horizontalArrangement = Arrangement.spacedBy(SyMetric.gapSm, Alignment.End),
                        verticalArrangement = Arrangement.spacedBy(SyMetric.gapSm),
                    ) {
                        val path = currentTarget.path
                        val epoch = previewEpoch
                        if ((mode == LocalFilesMode.CONVERSATION || query.isNotBlank()) && frame.locate(path) != frame) {
                            SyButton(
                                text = "所在目录", onClick = {
                                    scope.launch { if (ownsDelivery(epoch, listOf(path))) locate(path) }
                                },
                                enabled = !sharing && !saving,
                                size = SyButtonSize.Small, variant = SyButtonVariant.Ghost,
                            )
                        }
                        SyButton(
                            text = stringResource(R.string.local_files_share_one),
                            onClick = { transferPreview(displayedPreview, currentTarget, displayedEpoch, download = false) },
                            enabled = !sharing && !saving,
                            size = SyButtonSize.Small,
                        )
                        SyButton(
                            text = "保存到下载",
                            onClick = { transferPreview(displayedPreview, currentTarget, displayedEpoch, download = true) },
                            enabled = !saving && !sharing,
                            size = SyButtonSize.Small,
                            variant = SyButtonVariant.Outline,
                        )
                    }
                }
                savedLocation?.let { location ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = SyMetric.gapLg),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(SyMetric.gapSm),
                    ) {
                        Text(location, modifier = Modifier.weight(1f).wallpaperReadingBand(),
                            style = SyType.small13.withReadingWeight())
                        SyButton(
                            text = "查看下载",
                            onClick = ::openDownloads,
                            size = SyButtonSize.Small,
                            variant = SyButtonVariant.Ghost,
                        )
                    }
                }
                importedLocation?.let { message ->
                    Text(
                        message,
                        modifier = fileNotice.padding(vertical = SyMetric.gapSm),
                        style = SyType.small13.withReadingWeight(),
                    )
                }
                shareError?.let {
                    Text(
                        it,
                        modifier = fileNotice.padding(vertical = SyMetric.gapSm),
                        style = SyType.small13.withReadingWeight(),
                        color = com.shenyan.designsystem.foundation.LocalSyColors.current.dangerInk,
                    )
                }

                CompositionLocalProvider(
                    LocalFileSelectionUi provides FileSelectionUi(
                        active = selecting,
                        selected = selected.toSet(),
                        toggle = ::toggle,
                        begin = { path -> selecting = true; toggle(path) },
                    ),
                ) {
                when {
                    loading || (previewLoading && preview == null) -> {
                        SyLoadingState(
                            icon = FeatherIcons.Folder,
                            label = stringResource(R.string.local_files_loading),
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    error != null -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            SyEmptyState(
                                icon = FeatherIcons.AlertTriangle,
                                title = if (previewPath != null) previewFailed else readFilesFailed,
                                body = error.orEmpty(),
                                actionText = stringResource(R.string.common_retry),
                                onAction = { requestFiles() },
                                modifier = Modifier.padding(horizontal = SyMetric.gapLg)
                                    .verticalScroll(rememberScrollState()).wallpaperReadingBand(),
                            )
                        }
                    }
                    preview != null -> LocalFilePreviewBody(
                        preview = preview!!,
                        workspacePath = workspacePath,
                        onOpenExternal = if (currentTarget == null || saving || sharing || previewLoading) null
                            else ({ transferPreview(displayedPreview, currentTarget, displayedEpoch, download = false, external = true) }),
                        origin = previewOrigin?.takeIf { it.matches(sessionId, previewPath) },
                        versionAtCreation = workspacePreviewVersion(
                            sessionId, previewPath ?: preview!!.file.path, previewOrigin, conversation.versionsAtCreation,
                        ),
                        loadingPage = previewLoading || saving || sharing,
                        hasPrevious = previewPreviousOffsets.isNotEmpty(),
                        onPrevious = { previewPreviousOffsets.lastOrNull()?.let { offset -> scope.launch {
                            pagePreview(offset, backward = true)
                        } } },
                        onNext = { preview?.nextOffset?.let { offset -> scope.launch {
                            pagePreview(offset, backward = false)
                        } } },
                    )
                    query.isNotBlank() -> {
                        if (shareableFiles.isEmpty() && nextSearchOffset == null) LocalFilesEmpty(
                            stringResource(R.string.fluid_files_no_matches), query.trim())
                        else LocalFlatFileList(
                            files = shareableFiles,
                            searchKey = query.trim(),
                            listState = listing,
                            names = conversation.attachmentNames,
                            hasMore = nextSearchOffset != null && mode == LocalFilesMode.WORKSPACE,
                            loadingMore = loadingNextSearchPage,
                            pageError = searchPageError,
                            onPrefetch = ::fetchNextSearchPage,
                            onRetry = { requestFiles() },
                        ) { file -> openPreview(file.path) }
                    }
                    mode == LocalFilesMode.WORKSPACE -> {
                        if (section == -1) {
                            val projectIndex = if (frame.isEntry && !selecting && sessionId.isNotBlank()) {
                                projectActions?.snapshots?.collectAsStateWithLifecycle()?.value
                            } else null
                            LocalWorkspaceRootList(
                                listing, openConversation.takeIf { frame.isEntry && sessionId.isNotBlank() && !selecting },
                                sessionId = sessionId,
                                snapshot = projectIndex,
                                onProjects = { projectsSheetOpen = true },
                            ) { category ->
                                section = category
                                directory = when (category) {
                                    0 -> "任务"
                                    1 -> "交付成果"
                                    else -> ""
                                }
                                requestFiles()
                            }
                        } else {
                            LocalWorkspaceDirectoryList(
                                directoryKey = directory,
                                listState = listing,
                                anchor = frame.anchor?.takeIf { frame.directory == directory },
                                entries = if (section == 2 && directory.isEmpty())
                                    entries.filterNot { it.path == "任务" || it.path == "交付成果" }
                                else entries,
                                localizedInternalName = section == 2 && directory.isEmpty(),
                                hasMore = nextDirectoryOffset != null,
                                loadingMore = loadingNextPage,
                                pageError = pageReadError,
                                onPrefetch = { fetchNextDirectoryPage() },
                                onContinueLocation = { fetchNextDirectoryPage(continueLocation = true) },
                                onRetry = { requestFiles() },
                                section = section,
                                isCategoryRoot = directory.isEmpty() || directory == "任务" || directory == "交付成果",
                                onDirectory = {
                                    directory = it
                                    requestFiles()
                                },
                            ) { file -> openPreview(file.path) }
                        }
                    }
                    conversation.isEmpty -> LocalFilesEmpty(
                        title = stringResource(R.string.local_empty_conversation_files_title),
                        body = stringResource(R.string.local_empty_conversation_files_body),
                    )
                    else -> ConversationLocalFileList(conversation, listing) { file -> openPreview(file.path) }
                }

                }

                if (previewLoading && preview != null) {
                    Text(
                        stringResource(R.string.local_files_loading),
                        modifier = Modifier.padding(horizontal = SyMetric.gapLg, vertical = SyMetric.gapMd),
                        color = com.shenyan.designsystem.foundation.LocalSyColors.current.textTertiary,
                    )
                }
            }
        }
    if (projectsSheetOpen && mode == LocalFilesMode.WORKSPACE && projectActions != null) {
        LocalWorkProjectsSheet(
            actions = projectActions,
            sessionId = sessionId,
            currentFolder = directory.takeIf { it.isNotBlank() && it != "任务" && it != "交付成果" } ?: ".",
            onOpenProject = { projectRoot ->
                projectsSheetOpen = false
                query = ""
                directory = if (projectRoot == ".") "" else projectRoot
                section = if (projectRoot == ".") -1 else workspaceFolderSection(projectRoot)
                requestFiles()
            },
            onDismiss = { projectsSheetOpen = false },
        )
    }
    if (codeReviewConfirm && codeReview != null && gitResult != null) {
        SyResponsiveSheet(
            title = "确认接纳审查结论",
            subtitle = "只保存人工接纳记录，不执行修改，也不会把审查意见当作测试通过。",
            onDismiss = { if (!codeReviewBusy) codeReviewConfirm = false },
        ) {
            SyButton(
                text = "确认接纳",
                enabled = !codeReviewBusy,
                onClick = {
                    val saved = codeReview
                    val diff = gitResult
                    val accept = acceptIndependentCodeReview
                    if (saved != null && diff != null && accept != null) {
                        gitJob?.cancel()
                        gitJob = scope.launch {
                            codeReviewBusy = true
                            codeReviewError = null
                            try {
                                if (accept(sessionId, gitRepository, saved, diff)) {
                                    codeReview = saved.copy(humanAccepted = true)
                                    codeReviewConfirm = false
                                } else {
                                    codeReviewError = "Git 差异或审查版本已变化，请重新审查。"
                                    codeReviewConfirm = false
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                codeReviewError = failure.message ?: "接纳审查结论失败"
                                codeReviewConfirm = false
                            } finally {
                                codeReviewBusy = false
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            SyButton("取消", onClick = { codeReviewConfirm = false }, enabled = !codeReviewBusy,
                variant = SyButtonVariant.Ghost, modifier = Modifier.fillMaxWidth())
        }
    }
    if (securityReviewConfirm && securityReview != null && gitResult != null) {
        SyResponsiveSheet(
            title = "确认安全放行",
            subtitle = "仅批准此份 Git 变更的安全审核结论；变更后自动失效。工具执行仍需原有权限与审批。",
            onDismiss = { if (!securityReviewBusy) securityReviewConfirm = false },
        ) {
            SyButton(
                text = "批准当前变更",
                enabled = !securityReviewBusy,
                onClick = {
                    val saved = securityReview
                    val diff = gitResult
                    val approve = approveIndependentSecurityReview
                    if (saved != null && saved.verdict == "allow" && diff != null && approve != null) {
                        gitJob?.cancel()
                        gitJob = scope.launch {
                            securityReviewBusy = true
                            securityReviewError = null
                            try {
                                if (approve(sessionId, gitRepository, saved, diff)) {
                                    securityReview = saved.copy(humanApproved = true)
                                } else {
                                    securityReviewError = "代码、风险裁决或审批版本已变化，请重新安全审查。"
                                }
                                securityReviewConfirm = false
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                securityReviewError = failure.message ?: "安全放行记录失败"
                                securityReviewConfirm = false
                            } finally {
                                securityReviewBusy = false
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().testTag("work_security_review_approve_confirm"),
            )
            SyButton("取消", onClick = { securityReviewConfirm = false },
                enabled = !securityReviewBusy, variant = SyButtonVariant.Ghost,
                modifier = Modifier.fillMaxWidth())
        }
    }
    if (gitSheetOpen) {
        val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
        SyResponsiveSheet(
            title = when {
                gitIsCommit -> "审查指定提交"
                gitIsLocal -> "检查本地修改"
                else -> "比较远端分支"
            },
            subtitle = when {
                gitIsCommit -> "审查已存在的 Git 提交，合并提交使用第一父提交作为基线；不联网"
                gitIsLocal -> "包括暂存与未暂存的已跟踪文件，不联网，不自动提交"
                else -> "只读取已获取的本地远端分支，不会自动联网"
            },
            onDismiss = { gitJob?.cancel(); localGitRead = null; gitLoading = false; gitSheetOpen = false },
            scrollable = true,
        ) {
            // ModalBottomSheet/Dialog owns a separate focus tree from the workspace.
            val sheetFocusManager = LocalFocusManager.current
            val sheetKeyboardController = LocalSoftwareKeyboardController.current
            val reviewNote = Modifier.fillMaxWidth().wallpaperReadingBand().padding(vertical = SyMetric.gapXs)
            Text("审查范围", style = SyType.small13Strong, color = colors.text)
            androidx.compose.foundation.layout.FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(SyMetric.gapSm),
                verticalArrangement = Arrangement.spacedBy(SyMetric.gapSm),
            ) {
                if (compareLocalGit != null) SyButton(
                    text = "本地修改",
                    onClick = ::openLocalGitComparison,
                    enabled = !gitLoading && !codeReviewBusy && !securityReviewBusy,
                    size = SyButtonSize.Small,
                    variant = if (gitIsLocal) SyButtonVariant.Outline else SyButtonVariant.Ghost,
                    modifier = Modifier.testTag("work_local_git_diff"),
                )
                if (remoteGitBranches != null && compareRemoteGit != null) SyButton(
                    text = "远端分支",
                    onClick = ::openGitComparison,
                    enabled = !gitLoading && !codeReviewBusy && !securityReviewBusy,
                    size = SyButtonSize.Small,
                    variant = if (!gitIsLocal && !gitIsCommit) SyButtonVariant.Outline else SyButtonVariant.Ghost,
                    modifier = Modifier.testTag("work_git_remote_diff"),
                )
                if (compareCommitGit != null) SyButton(
                    text = "指定提交",
                    onClick = ::openCommitComparison,
                    enabled = !gitLoading && !codeReviewBusy && !securityReviewBusy,
                    size = SyButtonSize.Small,
                    variant = if (gitIsCommit) SyButtonVariant.Outline else SyButtonVariant.Ghost,
                    modifier = Modifier.testTag("work_git_commit_review_open"),
                )
            }
            Text("仓库目录：$gitRepository", style = SyType.small13, color = colors.textSecondary)
            if (gitIsCommit && compareCommitGit != null) {
                SySearchField(
                    gitCommitInput, { gitCommitInput = it.take(64) },
                    placeholder = "粘贴 Git 提交哈希",
                    modifier = Modifier.fillMaxWidth().testTag("work_git_commit_input"),
                )
                SyButton(
                    text = if (gitLoading) "正在读取…" else "读取提交差异",
                    onClick = {
                        // Release the editor in this sheet's actual focus owner before showing results.
                        sheetFocusManager.clearFocus(force = true)
                        sheetKeyboardController?.hide()
                        loadCommitComparison()
                    },
                    enabled = !gitLoading && gitCommitInput.trim().length >= 7,
                    modifier = Modifier.fillMaxWidth().testTag("work_git_commit_load"),
                )
                Text("只接受仓库中已有的提交哈希，支持首次提交；提交内容变化时历史审查不会误复用。", modifier = reviewNote,
                    style = SyType.caption11, color = colors.textSecondary)
            }
            if (gitIsLocal && compareLocalGit != null) {
                val read = localGitRead
                val enabled = read != null && read.repository == gitRepository &&
                    !gitLoading && !codeReviewBusy && !securityReviewBusy
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .testTag("work_git_include_untracked")
                        .toggleable(
                            value = read?.includeUntracked == true,
                            enabled = enabled,
                            role = Role.Checkbox,
                            onValueChange = { selected ->
                                if (gitSheetOpen && gitIsLocal && read != null && read == localGitRead &&
                                    !gitLoading && !codeReviewBusy && !securityReviewBusy
                                ) {
                                    localGitRead = read.copy(includeUntracked = selected)
                                    openLocalGitComparison()
                                }
                            },
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(SyMetric.gapSm),
                ) {
                    SyCheckboxControl(checked = read?.includeUntracked == true, onCheckedChange = null, enabled = enabled)
                    Text("同时审查新建文件", style = SyType.small13, color = colors.text)
                }
                gitResult?.let { snapshot ->
                    if (snapshot.untrackedFileCount > 0) Text(
                        "发现 " + snapshot.untrackedFileCount + " 个未跟踪文件。新文件可能包含密钥；选择后才会纳入模型审查。", modifier = reviewNote,
                        style = SyType.caption11, color = colors.warningInk)
                }
            }
            if (gitLoading) Text("正在读取 Git 结果…", color = colors.textSecondary)
            gitError?.let { Text(it, modifier = reviewNote, color = colors.dangerInk) }
            if (gitBranches.size > 8) SySearchField(
                gitBranchQuery, { gitBranchQuery = it },
                placeholder = "搜索远端分支",
                modifier = Modifier.fillMaxWidth().testTag("work_git_branch_search"),
            )
            val visibleGitBranches = gitBranches.filter {
                gitBranchQuery.isBlank() || it.contains(gitBranchQuery.trim(), ignoreCase = true)
            }
            visibleGitBranches.take(20).forEach { reference ->
                SyButton(
                    text = if (gitSelectedRef == reference) "已选择 · $reference" else reference,
                    onClick = { compareGitReference(reference) },
                    enabled = !gitLoading,
                    variant = SyButtonVariant.Ghost,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (visibleGitBranches.size > 20) Text(
                "还有 ${visibleGitBranches.size - 20} 条分支，请缩小搜索范围。",
                style = SyType.caption11, color = colors.textSecondary,
            )
            gitResult?.let { result ->
                Text(result.trackingRef, style = SyType.small13Strong, color = colors.text)
                SelectionContainer {
                    Text(result.statistics.ifBlank { "没有已跟踪文件的变化" },
                        style = SyType.small13, color = colors.textSecondary)
                }
                if (result.patch.isNotEmpty()) {
                    Text("差异预览", style = SyType.small13Strong, color = colors.text)
                    LocalGitDiffPreview(result.patch)
                    SyButton(
                        text = "复制差异内容",
                        onClick = { clipboard.setText(AnnotatedString(result.patch)) },
                        variant = SyButtonVariant.Outline,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (result.truncated) {
                    Text("差异超过 128KB，当前结果仅包含前 128KB。", modifier = reviewNote,
                        style = SyType.caption11, color = colors.warningInk)
                }
                if (mode == LocalFilesMode.WORKSPACE && result.patch.isNotBlank() &&
                    (runIndependentCodeReview != null || codeReview != null || codeReviewError != null)) {
                    // A durable review remains readable even without a model-run capability.
                    if (runIndependentCodeReview != null) SyButton(
                        text = if (codeReviewBusy) "独立审查中…" else "独立代码审查",
                        onClick = {
                            val review = runIndependentCodeReview
                            if (review != null && !codeReviewBusy && !securityReviewBusy) {
                                gitJob?.cancel()
                                gitJob = scope.launch {
                                    codeReviewBusy = true
                                    codeReviewError = null
                                    codeReview = null
                                    try {
                                        codeReview = review(sessionId, gitRepository, result)
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (failure: Exception) {
                                        codeReviewError = failure.message ?: "独立代码审查失败"
                                    } finally {
                                        codeReviewBusy = false
                                    }
                                }
                            }
                        },
                        enabled = !gitLoading && !codeReviewBusy && !securityReviewBusy && !result.truncated,
                        modifier = Modifier.fillMaxWidth().testTag("work_code_review_start"),
                    )
                    codeReviewError?.let { Text(it, modifier = reviewNote, color = colors.dangerInk) }
                    codeReview?.let { saved ->
                        Text("审查结论 · " + saved.trackingRef,
                            style = SyType.small13Strong, color = colors.text)
                        SelectionContainer {
                            Column(
                                Modifier.fillMaxWidth().heightIn(max = 360.dp)
                                    .verticalScroll(rememberScrollState()),
                            ) {
                                MarkdownText(saved.report,
                                    modifier = Modifier.testTag("work_code_review_report"))
                            }
                        }
                        Column(modifier = reviewNote, verticalArrangement = Arrangement.spacedBy(SyMetric.gapSm)) {
                            Text("模型审查：已形成报告 · 人工接纳：" +
                                (if (saved.humanAccepted) "已确认" else "待确认"),
                                style = SyType.caption11, color = colors.textSecondary)
                            Text("实际构建与测试：此处没有关联回执；请在 Work 任务结果中查看真实执行状态。",
                                style = SyType.caption11, color = colors.textSecondary)
                        }
                        if (!saved.humanAccepted && acceptIndependentCodeReview != null) {
                            SyButton(
                                text = "人工接纳审查结论",
                                onClick = { codeReviewConfirm = true },
                                enabled = !codeReviewBusy,
                                modifier = Modifier.fillMaxWidth().testTag("work_code_review_accept"),
                                variant = SyButtonVariant.Outline,
                            )
                        } else if (saved.humanAccepted) {
                            Text("人工接纳已记录", color = colors.textSecondary)
                        }
                    }
                }
                if (mode == LocalFilesMode.WORKSPACE && result.patch.isNotBlank() &&
                    (runIndependentSecurityReview != null || securityReview != null ||
                        securityReviewError != null)) {
                    // Risk evidence and prior user decisions must survive a temporarily unavailable reviewer.
                    if (runIndependentSecurityReview != null) SyButton(
                        text = if (securityReviewBusy) "安全审查中…" else "独立安全审核",
                        onClick = {
                            val start = runIndependentSecurityReview
                            if (start != null && !securityReviewBusy && !codeReviewBusy) {
                                gitJob?.cancel()
                                gitJob = scope.launch {
                                    securityReviewBusy = true
                                    securityReviewError = null
                                    securityReview = null
                                    try {
                                        securityReview = start(sessionId, gitRepository, result)
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (failure: Exception) {
                                        securityReviewError = failure.message ?: "独立安全审核失败"
                                    } finally {
                                        securityReviewBusy = false
                                    }
                                }
                            }
                        },
                        enabled = !gitLoading && !securityReviewBusy && !codeReviewBusy &&
                            !result.truncated,
                        modifier = Modifier.fillMaxWidth().testTag("work_security_review_start"),
                        variant = SyButtonVariant.Outline,
                    )
                    securityReviewError?.let { Text(it, modifier = reviewNote, color = colors.dangerInk) }
                    securityReview?.let { saved ->
                        Text("安全审查 · " + saved.trackingRef,
                            style = SyType.small13Strong, color = colors.text)
                        SelectionContainer {
                            Column(Modifier.fillMaxWidth().heightIn(max = 360.dp)
                                .verticalScroll(rememberScrollState())) {
                                MarkdownText(saved.report,
                                    modifier = Modifier.testTag("work_security_review_report"))
                            }
                        }
                        if (saved.verdict == "block") {
                            Text("审核存在待处理风险，当前版本不可放行。修复后重新检查。", modifier = reviewNote,
                                style = SyType.caption11, color = colors.warningInk)
                        } else if (saved.humanApproved) {
                            Text("当前版本已人工批准；修改代码后需重新审核。", modifier = reviewNote,
                                style = SyType.caption11, color = colors.successInk)
                        } else if (approveIndependentSecurityReview != null) {
                            SyButton(
                                text = "人工批准当前变更",
                                onClick = { securityReviewConfirm = true },
                                enabled = !securityReviewBusy && !codeReviewBusy,
                                modifier = Modifier.fillMaxWidth().testTag("work_security_review_approve"),
                                variant = SyButtonVariant.Outline,
                            )
                        }
                        Column(modifier = reviewNote, verticalArrangement = Arrangement.spacedBy(SyMetric.gapSm)) {
                            Text("模型安全裁决：" + (if (saved.verdict == "allow") "未发现明确风险" else "已阻断风险") +
                                " · 人工确认：" + (if (saved.humanApproved) "已记录" else "未通过"),
                                style = SyType.caption11, color = colors.textSecondary)
                            Text("实际工具授权与测试：由原工具审批和 Work 执行记录分别判断；本页的模型裁决不会替代。",
                                style = SyType.caption11, color = colors.textSecondary)
                        }
                    }
                }
                Text(when {
                    gitIsCommit ->
                        "指定提交只包含该次提交的历史差异，不包含当前工作区的未提交修改。"
                    !gitIsLocal ->
                        "远端分支比较包含当前已跟踪文件的工作区变化，不包含未跟踪文件。"
                    result.includesUntrackedFiles ->
                        "已纳入所选新建文件；忽略规则仍生效，超出范围时会停止完整审查。"
                    else ->
                        "当前仅检查已跟踪文件；需要检查新建文件时可开启上方选项。"
                }, modifier = reviewNote, style = SyType.caption11, color = colors.textSecondary)
            }
        }
    }
}

/** Virtual root categories; actual file locations never change during an upgrade. */
internal fun workspaceSectionFiles(files: List<LocalWorkspaceFile>, section: Int): List<LocalWorkspaceFile> =
    when (section) {
        0 -> files.filter { it.path.startsWith("任务/") }
        1 -> files.filter { it.path.startsWith("交付成果/") }
        2 -> files.filterNot { it.path.startsWith("任务/") || it.path.startsWith("交付成果/") }
        else -> emptyList()
    }

@Composable
private fun LocalWorkspaceRootList(
    listState: LazyListState,
    onConversation: (() -> Unit)?,
    sessionId: String,
    snapshot: LocalWorkProjectSnapshot?,
    onProjects: () -> Unit,
    onOpen: (Int) -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), state = listState) {
        // Association is not a directory filter. Opening the chooser leaves both untouched.
        val linked = snapshot?.projects?.firstOrNull { it.id == snapshot.sessionProjects[sessionId] }
        if (linked != null) item(key = "workspace-current-project") {
            SyCategoryRow(
                icon = FeatherIcons.Folder,
                title = stringResource(R.string.journey_current_project, linked.name),
                subtitle = stringResource(R.string.journey_manage_project),
                onClick = onProjects,
                modifier = Modifier.padding(horizontal = SyMetric.gapLg).testTag("work_project_current"),
            )
        }
        item(key = "workspace-task-folders") {
            LocalDirectoryRow(
                name = stringResource(R.string.local_workspace_tasks),
                subtitle = stringResource(R.string.local_workspace_tasks_hint),
                onClick = { onOpen(0) },
            )
        }
        item(key = "workspace-deliverables") {
            LocalDirectoryRow(
                name = stringResource(R.string.local_workspace_deliverables),
                subtitle = stringResource(R.string.local_workspace_deliverables_hint),
                onClick = { onOpen(1) },
            )
        }
        if (onConversation != null) item(key = "workspace-conversation-files") {
            LocalDirectoryRow(
                name = stringResource(R.string.local_files_conversation_title),
                subtitle = "查看这次对话的附件、成果和引用文件",
                onClick = onConversation,
            )
        }
        item(key = "workspace-other-files") {
            LocalDirectoryRow(
                name = stringResource(R.string.local_workspace_other_files),
                subtitle = stringResource(R.string.local_workspace_other_hint),
                onClick = { onOpen(2) },
            )
        }
    }
}

/** A directory is stored as a real workspace path; display names are localized only. */
internal data class WorkspaceBreadcrumb(val name: String, val directory: String)

internal fun workspaceBreadcrumbs(
    directory: String,
    categoryRoot: String,
    categoryLabel: String,
): List<WorkspaceBreadcrumb> {
    val relative = when {
        directory == categoryRoot -> ""
        categoryRoot.isEmpty() -> directory
        directory.startsWith("$categoryRoot/") -> directory.removePrefix("$categoryRoot/")
        else -> error("工作区目录不属于当前分类：$directory")
    }
    return buildList {
        add(WorkspaceBreadcrumb(categoryLabel, categoryRoot))
        var path = categoryRoot
        relative.split('/').filter(String::isNotBlank).forEach { part ->
            path = if (path.isEmpty()) part else "$path/$part"
            add(WorkspaceBreadcrumb(part, path))
        }
    }
}

/** Every level is reachable without repeated Back presses; long paths remain scrollable. */
@Composable
internal fun LocalWorkspacePathBreadcrumb(
    directory: String,
    section: Int,
    onNavigate: (String) -> Unit,
) {
    val categoryRoot = when (section) {
        0 -> "任务"
        1 -> "交付成果"
        else -> ""
    }
    val categoryLabel = stringResource(when (section) {
        0 -> R.string.local_workspace_tasks
        1 -> R.string.local_workspace_deliverables
        else -> R.string.local_workspace_other_files
    })
    val segments = remember(directory, categoryRoot, categoryLabel) {
        workspaceBreadcrumbs(directory, categoryRoot, categoryLabel)
    }
    val scroll = rememberScrollState()
    LaunchedEffect(directory, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    Row(
        modifier = Modifier.fillMaxWidth()
            .horizontalScroll(scroll)
            .testTag("workspace_path_breadcrumb")
            .padding(horizontal = SyMetric.gapLg, vertical = SyMetric.gapXs),
        horizontalArrangement = Arrangement.spacedBy(SyMetric.gapXs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        segments.forEachIndexed { index, part ->
            if (index > 0) {
                Text("›", color = colors.textTertiary, style = SyType.small13)
            }
            if (index == segments.lastIndex) {
                SelectionContainer {
                    Text(part.name, color = colors.text,
                        style = SyType.std14Strong.withReadingWeight(),
                        modifier = Modifier.testTag("workspace_breadcrumb_$index"))
                }
            } else {
                SyButton(
                    text = part.name,
                    onClick = { onNavigate(part.directory) },
                    size = SyButtonSize.Small,
                    variant = SyButtonVariant.Ghost,
                    modifier = Modifier.testTag("workspace_breadcrumb_$index"),
                )
            }
        }
    }
}

@Composable
private fun LocalWorkspaceDirectoryList(
    directoryKey: String,
    listState: LazyListState,
    anchor: String?,
    entries: List<LocalWorkspaceDirectoryEntry>,
    localizedInternalName: Boolean,
    hasMore: Boolean,
    loadingMore: Boolean,
    pageError: String?,
    onPrefetch: () -> Unit,
    onContinueLocation: () -> Unit,
    onRetry: () -> Unit,
    section: Int,
    isCategoryRoot: Boolean,
    onDirectory: (String) -> Unit,
    onOpen: suspend (LocalWorkspaceFile) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val index = remember(entries, anchor) {
        if (anchor == null) -1 else entries.indexOfFirst { it.path == anchor && !it.isDirectory }
    }
    LaunchedEffect(anchor, index) {
        if (index >= 0) listState.scrollToItem(index)
    }
    // Never let scroll prefetch silently bypass the explicit location window.
    val locating = anchor != null && index < 0
    LaunchedEffect(directoryKey, entries.size, hasMore, loadingMore, pageError, locating) {
        if (!locating && hasMore && !loadingMore && pageError == null) {
            snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
                .first { it >= entries.size - 40 }
            onPrefetch()
        }
    }
    if (locating) {
        val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = SyMetric.gapLg)
                .wallpaperReadingBand().padding(vertical = SyMetric.gapXs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SyMetric.gapSm),
        ) {
            Text(
                when {
                    pageError != null -> "暂时无法定位：$pageError"
                    loadingMore -> "正在定位原文件…"
                    hasMore -> "这个目录还有文件，暂未找到原文件。"
                    else -> "当前目录未找到原文件，它可能已移动或删除。"
                },
                modifier = Modifier.weight(1f),
                style = SyType.small13.withReadingWeight(),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                color = if (pageError == null) colors.textSecondary else colors.warningInk,
            )
            if (!loadingMore) SyButton(
                text = when {
                    pageError != null -> stringResource(R.string.common_retry)
                    hasMore -> "继续定位"
                    else -> stringResource(R.string.local_files_refresh)
                },
                onClick = if (hasMore) onContinueLocation else onRetry,
                size = SyButtonSize.Small,
                variant = SyButtonVariant.Outline,
            )
        }
    }
    if (entries.isEmpty() && !hasMore) {
        if (locating) return
        LocalFilesEmpty(
            title = stringResource(
                when {
                    !isCategoryRoot -> R.string.local_empty_workspace_title
                    section == 0 -> R.string.local_workspace_tasks_empty_title
                    section == 1 -> R.string.local_workspace_deliverables_empty_title
                    else -> R.string.local_empty_workspace_title
                }
            ),
            body = stringResource(
                when {
                    !isCategoryRoot -> R.string.local_empty_workspace_body
                    section == 0 -> R.string.local_workspace_tasks_empty_body
                    section == 1 -> R.string.local_workspace_deliverables_empty_body
                    else -> R.string.local_empty_workspace_body
                }
            ),
        )
        return
    }
    LazyColumn(Modifier.fillMaxSize(), state = listState) {
        items(entries, key = LocalWorkspaceDirectoryEntry::path) { entry ->
            if (entry.isDirectory) {
                val internal = localizedInternalName && entry.path in setOf(".dsh", ".adsh")
                LocalDirectoryRow(
                    name = if (internal) "应用内部文件（${entry.path}）"
                        else entry.path.substringAfterLast('/'),
                    subtitle = if (internal) "系统资料 · 不建议手动修改" else null,
                    onClick = { onDirectory(entry.path) },
                )
            } else {
                val file = LocalWorkspaceFile(entry.path, entry.bytes, entry.modifiedAt)
                LocalFileRow(file, showPath = false, located = file.path == anchor) { scope.launch { onOpen(file) } }
            }
        }
        if (!locating && pageError != null) {
            item(key = "directory-page-read-error") {
                Column {
                    Text("部分文件暂未显示：$pageError",
                        modifier = Modifier.padding(horizontal = SyMetric.gapLg).wallpaperReadingBand()
                            .padding(vertical = SyMetric.gapMd),
                        style = SyType.caption11.withReadingWeight(),
                        color = com.shenyan.designsystem.foundation.LocalSyColors.current.warningInk)
                    SyButton(text = stringResource(R.string.common_retry), onClick = onRetry,
                        size = SyButtonSize.Small, variant = SyButtonVariant.Outline)
                }
            }
        }
    }
}

@Composable
private fun LocalFilesEmpty(title: String, body: String) {
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = SyMetric.gapPage).verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_ui_project_empty),
            contentDescription = null,
            colorFilter = ColorFilter.tint(com.shenyan.designsystem.foundation.LocalSyColors.current.textTertiary.copy(alpha = 0.72f)),
            modifier = Modifier.size(100.dp),
        )
        Column(
            modifier = Modifier.padding(top = SyMetric.gapMd).wallpaperReadingBand().padding(SyMetric.gapSm),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                title,
                style = SyType.base16Strong.withReadingWeight(),
                color = com.shenyan.designsystem.foundation.LocalSyColors.current.text,
                textAlign = TextAlign.Center,
            )
            Text(
                body,
                style = SyType.small13.withReadingWeight(),
                color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = SyMetric.gapSm),
            )
        }
    }
}

@Composable
private fun ConversationLocalFileList(
    files: LocalConversationFiles,
    listState: LazyListState,
    onOpen: suspend (LocalWorkspaceFile) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val (attachments, other) = remember(files) {
        files.involved.partition { it.path in files.attachmentNames }
    }
    val artifactsLabel = stringResource(R.string.panel_artifacts)
    val referencesLabel = stringResource(R.string.app_project_context)
    fun androidx.compose.foundation.lazy.LazyListScope.group(
        key: String, label: String, rows: List<LocalWorkspaceFile>,
    ) {
        if (rows.isEmpty()) return
        item(key = "local-$key-header") {
            Text(
                label, style = SyType.small13Strong.withReadingWeight(),
                color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
                modifier = Modifier.padding(horizontal = SyMetric.gapLg, vertical = SyMetric.gapMd),
            )
        }
        items(rows, key = { "$key:" + it.path }) { file ->
            LocalFileRow(file, displayName = files.attachmentNames[file.path]) { scope.launch { onOpen(file) } }
        }
    }
    LazyColumn(Modifier.fillMaxSize(), state = listState) {
        group("artifact", artifactsLabel, files.artifacts)
        group("attachment", "对话附件", attachments)
        group("involved", referencesLabel, other)
    }
}

@Composable
private fun LocalFlatFileList(
    files: List<LocalWorkspaceFile>,
    searchKey: String,
    listState: LazyListState,
    names: Map<String, String>,
    hasMore: Boolean,
    loadingMore: Boolean,
    pageError: String?,
    onPrefetch: () -> Unit,
    onRetry: () -> Unit,
    onOpen: suspend (LocalWorkspaceFile) -> Unit,
) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(searchKey, files.size, hasMore, loadingMore, pageError) {
        if (hasMore && !loadingMore && pageError == null) {
            snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
                .first { it >= files.size - 40 }
            onPrefetch()
        }
    }
    LazyColumn(Modifier.fillMaxSize(), state = listState) {
        if (files.isEmpty() && hasMore) {
            item(key = "search-discovery-in-progress") {
                Text("正在查找文件名…",
                    modifier = Modifier.padding(horizontal = SyMetric.gapLg, vertical = SyMetric.gapMd),
                    style = SyType.caption11.withReadingWeight(),
                    color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary)
            }
        }
        items(files, key = LocalWorkspaceFile::path) { file ->
            LocalFileRow(file, displayName = names[file.path]) { scope.launch { onOpen(file) } }
        }
        if (pageError != null) {
            item(key = "search-page-read-error") {
                Column {
                    Text("部分搜索结果暂未显示：$pageError",
                        modifier = Modifier.padding(horizontal = SyMetric.gapLg).wallpaperReadingBand()
                            .padding(vertical = SyMetric.gapMd),
                        style = SyType.caption11.withReadingWeight(),
                        color = com.shenyan.designsystem.foundation.LocalSyColors.current.warningInk)
                    SyButton(text = stringResource(R.string.common_retry), onClick = onRetry,
                        size = SyButtonSize.Small, variant = SyButtonVariant.Outline)
                }
            }
        }
    }
}

@Composable
private fun LocalFileList(
    files: List<LocalWorkspaceFile>,
    directory: String,
    onDirectory: (String) -> Unit,
    onOpen: suspend (LocalWorkspaceFile) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val prefix = if (directory.isEmpty()) "" else "$directory/"
    val children = remember(files, directory) {
        files.asSequence().mapNotNull { file ->
            if (!file.path.startsWith(prefix)) return@mapNotNull null
            file.path.removePrefix(prefix).takeIf { it.isNotEmpty() }?.substringBefore('/')
        }.distinct().sorted().toList()
    }
    val filesByPath = remember(files) { files.associateBy(LocalWorkspaceFile::path) }
    var showInternalOnly by remember(directory, files) { mutableStateOf(false) }
    if (directory.isEmpty() && children == listOf(".adsh") && !showInternalOnly) {
        SyEmptyState(
            icon = FeatherIcons.Folder,
            title = stringResource(R.string.local_workspace_internal_only_title),
            body = stringResource(R.string.local_workspace_internal_only_body),
            actionText = stringResource(R.string.local_workspace_internal_only_show),
            onAction = { showInternalOnly = true },
            modifier = Modifier.fillMaxSize(),
        )
        return
    }
    if (children.isEmpty()) {
        LocalFilesEmpty(
            title = stringResource(R.string.local_empty_workspace_title),
            body = stringResource(R.string.local_empty_workspace_body),
        )
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(children, key = { prefix + it }) { name ->
            val path = prefix + name
            val file = filesByPath[path]
            if (file == null) {
                LocalDirectoryRow(
                    name = name,
                    onClick = { onDirectory(path) },
                )
            } else {
                LocalFileRow(file) { scope.launch { onOpen(file) } }
            }
        }
    }
}

@Composable
private fun LocalDirectoryRow(
    name: String,
    onClick: () -> Unit,
    subtitle: String? = null,
) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    val dark = colors.canvas.luminance() < 0.5f
    SyMaterialSurface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth()
            .padding(horizontal = SyMetric.gapLg, vertical = SyMetric.gapXs),
        tier = SyMaterialTier.L3_CARD,
        shape = SyShapes.row,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 62.dp)
                .padding(horizontal = SyMetric.gapMd, vertical = SyMetric.gapSm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SyMetric.gapLg),
        ) {
            Image(
                painter = painterResource(
                    if (dark) R.drawable.ic_ui_filefolder_dark
                    else R.drawable.ic_ui_filefolder_light,
                ),
                contentDescription = null,
                modifier = Modifier.size(40.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(SyMetric.gapXs),
            ) {
                Text(
                    name,
                    style = SyType.std14Strong.withReadingWeight(),
                    color = colors.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle ?: stringResource(R.string.panel_folder),
                    style = SyType.caption11.withReadingWeight(),
                    color = colors.textTertiary,
                    maxLines = 1,
                )
            }
            Icon(
                FeatherIcons.ChevronRight,
                contentDescription = null,
                tint = colors.textTertiary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun LocalFileRow(
    file: LocalWorkspaceFile,
    showPath: Boolean = true,
    displayName: String? = null,
    located: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = com.shenyan.designsystem.foundation.LocalSyColors.current
    val controls = LocalFileSelectionUi.current
    val canShare = isShareableWorkspacePath(file.path)
    val selecting = canShare && controls?.active == true
    val selected = controls?.selected?.contains(file.path) == true
    val fileName = file.path.substringAfterLast('/')
    val dark = colors.canvas.luminance() < 0.5f
    val fileIconRes = workspaceFileIcon(fileName, dark)
    SyMaterialSurface(
        modifier = Modifier.fillMaxWidth()
            .then(if (located) Modifier.testTag("workspace_located_file") else Modifier)
            .padding(horizontal = SyMetric.gapLg, vertical = SyMetric.gapXs)
            .combinedClickable(
                onClick = { if (selecting) controls?.toggle?.invoke(file.path) else onClick() },
                onLongClick = if (canShare) ({ controls?.begin?.invoke(file.path) }) else null,
            ),
        tier = SyMaterialTier.L3_CARD,
        shape = SyShapes.row,
        tint = if (selected || located) colors.selected.copy(alpha = .28f)
            else androidx.compose.ui.graphics.Color.Unspecified,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 70.dp)
                .padding(horizontal = SyMetric.gapMd, vertical = SyMetric.gapSm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(SyMetric.gapLg),
        ) {
            Image(
                painter = painterResource(fileIconRes),
                contentDescription = null,
                modifier = Modifier.size(width = 38.dp, height = 50.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(SyMetric.gapXs),
            ) {
                Text(
                    displayName ?: fileName,
                    style = SyType.std14Strong.withReadingWeight(),
                    color = colors.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (showPath) "${file.path} · ${formatBytes(file.bytes)}"
                    else if (located) "当前文件 · " + formatBytes(file.bytes) else formatBytes(file.bytes),
                    style = SyType.caption11.withReadingWeight(),
                    color = colors.textTertiary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (selecting) {
                SyCheckboxControl(
                    checked = selected,
                    onCheckedChange = { controls?.toggle?.invoke(file.path) },
                )
            } else {
                Icon(
                    FeatherIcons.ChevronRight,
                    contentDescription = null,
                    tint = colors.textTertiary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun LocalFilePreviewBody(
    preview: LocalWorkspaceFilePreview,
    workspacePath: String,
    onOpenExternal: (() -> Unit)?,
    origin: WorkspaceFileOrigin?,
    versionAtCreation: String?,
    loadingPage: Boolean = false,
    hasPrevious: Boolean = false,
    onPrevious: () -> Unit = {},
    onNext: () -> Unit = {},
) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = SyMetric.gapLg)
            .then(if (preview.text == null) Modifier.verticalScroll(rememberScrollState()) else Modifier),
        verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().wallpaperReadingBand().padding(vertical = SyMetric.gapXs),
            verticalArrangement = Arrangement.spacedBy(SyMetric.gapMd),
        ) {
            SelectionContainer {
                Text(
                    "${preview.file.path} · ${formatBytes(preview.file.bytes)}",
                    style = SyType.caption11.withReadingWeight(),
                    color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
                    modifier = Modifier.testTag("workspace_preview_full_path"),
                )
            }
            if (origin != null && origin.path != preview.file.path) {
                Text("来源路径：" + origin.path, style = SyType.caption11.withReadingWeight(),
                    color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
                    modifier = Modifier.testTag("workspace_preview_source_path"))
            }
            workspaceVersionLabel(origin, versionAtCreation)?.let { description ->
                SelectionContainer {
                    Text(
                        description,
                        style = SyType.caption11.withReadingWeight(),
                        color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
                        modifier = Modifier.testTag("workspace_preview_created_version"),
                    )
                }
            }
            if (preview.text != null && preview.truncated) {
                Text(
                    "文件仍有后续内容。当前起点：" + formatBytes(preview.offset),
                    style = SyType.caption11.withReadingWeight(),
                    color = com.shenyan.designsystem.foundation.LocalSyColors.current.textSecondary,
                )
            }
        }
        if (preview.text == null) {
            WorkspaceReadOnlyPreview(ReadOnlyResource(workspacePath, preview.file), onOpenExternal)
        } else {
            // Compose must never lay out half a megabyte as one Text paragraph.
            // Virtualized chunks preserve the full bounded preview and selection
            // without a single pathological text-measurement operation.
            val previewChunks = remember(preview.text) { chunkWorkspacePreviewText(preview.text) }
            LazyColumn(Modifier.fillMaxSize()) {
                items(previewChunks.size) { index ->
                    SelectionContainer {
                        Text(previewChunks[index], style = SyType.mdCode)
                    }
                }
                item(key = "preview-paging-actions") {
                    Row(horizontalArrangement = Arrangement.spacedBy(SyMetric.gapMd)) {
                        if (hasPrevious) SyButton(
                            text = "上一段", onClick = onPrevious, enabled = !loadingPage,
                            size = SyButtonSize.Small, variant = SyButtonVariant.Outline,
                        )
                        if (preview.nextOffset != null) SyButton(
                            text = "继续阅读", onClick = onNext, enabled = !loadingPage,
                            size = SyButtonSize.Small,
                        )
                    }
                }
            }
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> "${"%.1f".format(bytes / (1024.0 * 1024.0))} MB"
}

/** Split a bounded UI preview into independently measured Compose text blocks. */
internal fun chunkWorkspacePreviewText(text: String, maxChars: Int = 4_096): List<String> {
    require(maxChars >= 2) { "预览分块长度必须至少两个字符" }
    if (text.isEmpty()) return emptyList()
    return buildList {
        var offset = 0
        while (offset < text.length) {
            var end = minOf(text.length, offset + maxChars)
            if (end < text.length && text[end - 1].isHighSurrogate() &&
                text[end].isLowSurrogate()) {
                end--
            }
            add(text.substring(offset, end))
            offset = end
        }
    }
}
