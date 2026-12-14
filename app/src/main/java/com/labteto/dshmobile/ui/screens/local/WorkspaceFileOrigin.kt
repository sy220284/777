package com.labteto.dshmobile.ui.screens.local

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import com.labteto.dshmobile.local.presentation.LocalArtifactUiItem
import com.labteto.dshmobile.local.work.LocalRequirementEvidenceLink

/** One selection in the ledger. Never carry bytes or a current-file observation as historical proof. */
internal data class WorkspaceFileOrigin(
    val sessionId: String,
    val path: String,
    val artifactSequence: Long,
    val sourceCallId: String?,
    val versionAtSource: String?,
    val linkSequence: Long? = null,
    val sourceExecutionId: String? = null,
) {
    fun matches(owner: String, requested: String?): Boolean =
        owner.isNotBlank() && owner == sessionId && path == requested
}

internal fun workspaceArtifactOrigin(sessionId: String, artifact: LocalArtifactUiItem) = WorkspaceFileOrigin(
    sessionId, artifact.reference, artifact.asOfSequence, artifact.sourceCallId,
    artifact.versionAtCreation, sourceExecutionId = artifact.sourceExecutionId,
)

internal fun workspaceEvidenceOrigin(sessionId: String, link: LocalRequirementEvidenceLink) = WorkspaceFileOrigin(
    sessionId, link.artifactPath, link.artifactSequence, link.sourceCallId,
    link.versionAtLink, linkSequence = link.eventSequence,
)

/** An old unversioned event must not borrow the latest digest merely because its path was reused. */
internal fun workspacePreviewVersion(
    sessionId: String,
    path: String,
    origin: WorkspaceFileOrigin?,
    digestByPath: Map<String, String> = emptyMap(),
): String? = if (origin == null) digestByPath[path]
    else origin.takeIf { it.matches(sessionId, path) }?.versionAtSource

internal fun workspaceVersionLabel(origin: WorkspaceFileOrigin?, version: String?): String? {
    if (origin == null && version == null) return null
    val caption = when {
        origin == null -> "生成时版本"
        origin.linkSequence != null ->
            "需求关联 #" + origin.linkSequence + " · 原记录 #" + origin.artifactSequence + " · 关联时版本"
        else -> "工作记录 #" + origin.artifactSequence + " · 生成时版本"
    }
    return caption + "：" + (version?.let { it.take(12) + "…" } ?: "未记录") + " · 预览为当前文件"
}

internal val workspaceFileOriginSaver: Saver<WorkspaceFileOrigin?, Any> = listSaver(
    save = { origin ->
        if (origin == null) emptyList() else listOf(
            origin.sessionId, origin.path, origin.artifactSequence, origin.sourceCallId,
            origin.versionAtSource, origin.linkSequence, origin.sourceExecutionId,
        )
    },
    restore = { fields ->
        if (fields.size != 7) null else WorkspaceFileOrigin(
            fields[0] as? String ?: return@listSaver null,
            fields[1] as? String ?: return@listSaver null,
            fields[2] as? Long ?: return@listSaver null,
            fields[3] as? String, fields[4] as? String, fields[5] as? Long, fields[6] as? String,
        )
    },
)
