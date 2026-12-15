package com.labteto.dshmobile.ui.screens.local

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.labteto.dshmobile.local.work.LocalWorkProjectSnapshot
import com.labteto.dshmobile.local.work.LocalWorkProject
import com.labteto.dshmobile.ui.shenyan.SyResponsiveSheet
import com.labteto.dshmobile.ui.theme.wallpaperReadingBand
import com.shenyan.designsystem.components.SyTextField
import com.labteto.dshmobile.R
import com.shenyan.designsystem.components.TrailButton
import com.shenyan.designsystem.components.TrailButtonKind
import com.shenyan.designsystem.components.TrailRule
import com.shenyan.designsystem.foundation.LocalTrailColors
import com.shenyan.designsystem.foundation.TrailSpace
import com.shenyan.designsystem.foundation.TrailType
import com.shenyan.designsystem.foundation.withTrailReadingWeight
import kotlinx.coroutines.flow.StateFlow

private data class ProjectMoveReview(
    val projectId: String,
    val source: String,
    val destination: String,
)

/** Project actions are Work-owned and session-bound; Files remains the owner of actual documents. */
internal data class LocalWorkProjectsUiActions(
    val snapshots: StateFlow<LocalWorkProjectSnapshot>,
    val create: (String, String) -> Unit,
    val importExisting: (String, String) -> Unit,
    val rename: (String, String) -> Boolean,
    val update: (String, String, String) -> Boolean,
    val changeRoot: (String, String) -> Boolean,
    val moveDirectory: (String, String, String) -> Boolean,
    val move: (String, Int) -> Boolean,
    val delete: (String) -> Boolean,
    val assignCurrentSession: (String, String?, Long) -> Boolean,
)

/**
 * Two levels inside the existing Workspace page: projects list and focused project editor.
 * Avoids technical forms on launch; all operations use the same persistent Work catalog.
 */
@Composable
internal fun LocalWorkProjectsSheet(
    actions: LocalWorkProjectsUiActions,
    sessionId: String,
    currentFolder: String,
    onOpenProject: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val snapshot by actions.snapshots.collectAsStateWithLifecycle()
    val colors = LocalTrailColors.current
    var editorId by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf(".") }
    var error by remember { mutableStateOf<String?>(null) }
    var moveDestination by remember { mutableStateOf("") }
    val owner = rememberConversationActionOwner(sessionId)
    val original = snapshot.projects.firstOrNull { it.id == snapshot.sessionProjects[sessionId] }
    val revision = snapshot.revision
    var pendingRemove by remember(owner, revision) { mutableStateOf<LocalWorkProject?>(null) }
    var pendingMove by remember(owner, revision, editorId) { mutableStateOf<ProjectMoveReview?>(null) }
    var pendingChange by remember(owner, revision) {
        mutableStateOf<Pair<LocalWorkProject, LocalWorkProject>?>(null)
    }

    fun assign(target: String?) = owner.ifCurrent {
        error = try {
            if (actions.assignCurrentSession(sessionId, target, revision)) null
            else "项目或会话已变化，请重新选择"
        } catch (failure: Exception) {
            failure.message ?: "会话关联失败"
        }
    }

    fun openCreate(useCurrent: Boolean) {
        creating = true
        importing = useCurrent
        editorId = null
        name = ""
        folder = if (useCurrent) currentFolder else ""
        moveDestination = ""
        error = null
    }

    val editing = snapshot.projects.firstOrNull { it.id == editorId }
    SyResponsiveSheet(
        title = if (creating) (if (importing) "导入现有文件夹" else "新建项目")
            else if (editing != null) "编辑项目" else "项目管理",
        subtitle = if (creating && importing) "仅登记文件夹，不会更改当前会话归属"
            else if (creating) "建立项目索引，保留原有文件和 Git 历史"
            else if (editing != null) "修改项目名称与文件夹位置"
            else "集中管理工作、文件夹与相关会话",
        onDismiss = {
            if (creating || editorId != null) {
                creating = false
                editorId = null
                error = null
            } else onDismiss()
        },
        scrollable = true,
        seamlessBackground = false,
    ) {
        val projectNote = Modifier.fillMaxWidth().wallpaperReadingBand().padding(vertical = TrailSpace.gap4)
        error?.let {
            Text(it, modifier = projectNote.semantics { liveRegion = LiveRegionMode.Polite },
                color = colors.danger, style = TrailType.support.withTrailReadingWeight())
        }
        if (creating || editing != null) {
            SyTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("项目名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("work_project_name"),
            )
            if (!creating || importing) {
                SyTextField(
                    value = folder,
                    onValueChange = { folder = it },
                    label = { Text("关联已有文件夹") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(if (importing) "保留原有文件和 Git 历史。保存后可在项目列表另行关联会话。"
                    else "重新关联只修改项目指向；下面的“移动实际文件夹”会迁移文件及 Git 历史。", modifier = projectNote,
                    style = TrailType.metadata.withTrailReadingWeight(), color = colors.supporting)
                TrailButton(
                    label = "使用当前目录",
                    onClick = { folder = currentFolder },
                    kind = TrailButtonKind.QUIET,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (editing != null && editing.root != ".") {
                    SyTextField(
                        value = moveDestination,
                        onValueChange = { moveDestination = it },
                        label = { Text("移动到新的工作区相对目录") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("work_project_move_destination"),
                    )
                    TrailButton(
                        label = "移动实际文件夹",
                        enabled = moveDestination.isNotBlank() &&
                            moveDestination.trim() != editing.root,
                        onClick = { pendingMove = ProjectMoveReview(editing.id, editing.root, moveDestination.trim()) },
                        kind = TrailButtonKind.SECONDARY,
                        modifier = Modifier.fillMaxWidth().testTag("work_project_move"),
                    )
                    Text(
                        "目标目录需尚不存在，上级文件夹已创建；文件、子目录和 Git 历史将一起移动。", modifier = projectNote,
                        style = TrailType.metadata.withTrailReadingWeight(), color = colors.supporting,
                    )
                }
            } else {
                Text("将自动创建独立的本地项目文件夹，直接保存即可。", modifier = projectNote,
                    style = TrailType.metadata.withTrailReadingWeight(), color = colors.supporting)
            }
            TrailButton(
                label = if (creating) "保存项目" else "保存修改",
                enabled = name.trim().isNotEmpty() && ((!creating || importing) && folder.trim().isNotEmpty() || creating && !importing),
                onClick = {
                    try {
                        if (creating) {
                            if (importing) actions.importExisting(name, folder)
                            else actions.create(name, folder)
                        } else if (editing != null) {
                            actions.update(editing.id, name, folder)
                        }
                        editorId = null
                        creating = false
                        error = null
                    } catch (failure: Exception) {
                        error = failure.message ?: "项目保存失败"
                    }
                },
                modifier = Modifier.fillMaxWidth().testTag("work_project_save"),
            )
            TrailButton(
                label = "返回项目列表",
                onClick = { editorId = null; creating = false; error = null },
                kind = TrailButtonKind.QUIET,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            TrailButton(label = "新建项目", onClick = { openCreate(false) },
                modifier = Modifier.fillMaxWidth().testTag("work_project_create"))
            if (currentFolder != ".") TrailButton(
                label = "将当前文件夹登记为项目",
                onClick = { openCreate(true) },
                kind = TrailButtonKind.SECONDARY,
                modifier = Modifier.fillMaxWidth(),
            )
            if (snapshot.projects.isEmpty()) {
                Text("尚无项目。新建一个项目后即可关联工作会话与文件夹。", modifier = projectNote,
                    style = TrailType.support.withTrailReadingWeight(), color = colors.supporting)
            }
            snapshot.projects.forEachIndexed { index, project -> key(project.id) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = TrailSpace.gap8),
                    verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
                ) {
                    val associated = snapshot.sessionProjects[sessionId] == project.id
                    Text(project.name, style = TrailType.title.withTrailReadingWeight(), color = colors.text)
                    Text("文件夹：" + project.root,
                        style = TrailType.metadata.withTrailReadingWeight(), color = colors.supporting)
                    if (associated) Text(
                        stringResource(R.string.trail_workspace_linked),
                        color = colors.accentStrong, style = TrailType.metadata.withTrailReadingWeight(),
                        modifier = Modifier.background(colors.trace, RoundedCornerShape(TrailSpace.radiusControl))
                            .padding(horizontal = TrailSpace.gap8, vertical = TrailSpace.gap4),
                    )
                    TrailButton(
                        label = "打开项目文件",
                        onClick = { onOpenProject(project.root) },
                        kind = TrailButtonKind.SECONDARY,
                        modifier = Modifier.fillMaxWidth().testTag("work_project_open"),
                    )
                    WorkspaceProjectActions(
                        associated = associated,
                        canAssign = sessionId.isNotBlank(),
                        onAssign = {
                            when {
                                associated -> assign(null)
                                original == null -> assign(project.id)
                                else -> pendingChange = original to project
                            }
                        },
                        onEdit = {
                            editorId = project.id
                            name = project.name
                            folder = project.root
                            moveDestination = ""
                            error = null
                        },
                        onMoveUp = if (index == 0) null else ({
                            try {
                                error = if (actions.move(project.id, index - 1)) null else "项目排序未更新"
                            } catch (failure: Exception) {
                                error = failure.message ?: "排序失败"
                            }
                        }),
                        onRemove = { pendingRemove = project },
                    )
                    TrailRule(Modifier.padding(top = TrailSpace.gap8))
                }
            } }
        }
    }
    pendingChange?.let { change ->
        val (previous, target) = change
        ConfirmDialog(
            title = "更改当前会话归属",
            body = "${previous.name} → ${target.name}\n只更改当前会话的关联，不移动文件，也不改写已有记录。",
            confirmLabel = "确认改绑",
            onDismiss = { if (pendingChange === change) pendingChange = null },
            onConfirm = {
                if (pendingChange === change && actions.snapshots.value.revision == revision) {
                    pendingChange = null
                    assign(target.id)
                }
            },
        )
    }
    pendingMove?.let { move ->
        ConfirmDialog(
            title = "移动实际项目文件夹",
            body = "将“" + move.source + "”的全部文件移动到“" + move.destination +
                "”。项目关联会同步更新，原路径将不再存在；历史消息里保存的旧文件路径需要重新选择。",
            confirmLabel = "确认移动",
            onDismiss = { if (pendingMove === move) pendingMove = null },
            onConfirm = {
                if (pendingMove === move && actions.snapshots.value.revision == revision) owner.ifCurrent {
                    pendingMove = null
                    try {
                        if (actions.moveDirectory(move.projectId, move.source, move.destination)) {
                            folder = actions.snapshots.value.projects.firstOrNull { it.id == move.projectId }
                                ?.root ?: move.destination
                            moveDestination = ""
                            error = null
                        } else {
                            error = "目录未移动，请检查源目录和目标路径。"
                        }
                    } catch (failure: Exception) {
                        error = failure.message ?: "项目文件夹移动失败"
                    }
                }
            },
        )
    }
    pendingRemove?.let { project ->
        ConfirmDialog(
            title = "移除项目登记",
            body = "仅删除项目登记和会话关联，工作文件、Git 仓库与会话历史都会保留。",
            confirmLabel = "确认移除",
            onDismiss = { if (pendingRemove === project) pendingRemove = null },
            onConfirm = {
                if (pendingRemove === project && actions.snapshots.value.revision == revision) owner.ifCurrent {
                    pendingRemove = null
                    try {
                        if (actions.delete(project.id)) {
                            if (editorId == project.id) editorId = null
                            error = null
                        } else error = "项目登记未移除"
                    } catch (failure: Exception) {
                        error = failure.message ?: "项目移除失败"
                    }
                }
            },
        )
    }
}

/** The four operations wrap as whole targets, including at large font sizes. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WorkspaceProjectActions(
    associated: Boolean,
    canAssign: Boolean,
    onAssign: () -> Unit,
    onEdit: () -> Unit,
    onMoveUp: (() -> Unit)?,
    onRemove: () -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
        verticalArrangement = Arrangement.spacedBy(TrailSpace.gap8),
    ) {
        TrailButton(
            label = if (associated) "取消关联" else "关联会话",
            onClick = onAssign, enabled = canAssign,
            kind = TrailButtonKind.SECONDARY,
        )
        TrailButton(label = "编辑", onClick = onEdit, kind = TrailButtonKind.QUIET)
        if (onMoveUp != null) TrailButton(
            label = "上移", onClick = onMoveUp, kind = TrailButtonKind.QUIET,
        )
        TrailButton(label = "移除登记", onClick = onRemove, kind = TrailButtonKind.DANGER)
    }
}
