package com.labteto.dshmobile.local.session

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement

internal val LocalSessionDomainJson: Json = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    encodeDefaults = true
    explicitNulls = false
}

internal inline fun <reified T> decodeLocalSessionDomain(payload: JsonElement): T =
    LocalSessionDomainJson.decodeFromJsonElement(payload)

internal inline fun <reified T> encodeLocalSessionDomain(value: T): JsonElement =
    LocalSessionDomainJson.encodeToJsonElement(value)

/**
 * Narrow Feature hook for interpreting domain fields after a durable Session document is decoded.
 *
 * Session infrastructure owns file/version/transaction semantics. Each product Feature owns the
 * compatibility rules for its own persisted fields and contributes them through the app graph.
 */
internal interface LocalSessionDomainCodec {
    val id: String

    fun normalizeLoaded(session: LocalHarnessSession): LocalHarnessSession

    fun projectSummary(
        session: LocalHarnessSession,
        summary: LocalSessionSummary,
    ): LocalSessionSummary = summary

    /** Product-owned durable state that must survive even without a visible transcript. */
    fun hasSessionWork(session: LocalHarnessSession): Boolean = false
}

internal fun normalizeLocalSessionDomains(
    session: LocalHarnessSession,
    domainCodecs: List<LocalSessionDomainCodec>,
): LocalHarnessSession =
    if (session.isArchivedRecord()) session
    else domainCodecs.fold(session) { current, codec -> codec.normalizeLoaded(current) }

internal fun projectLocalSessionSummary(
    session: LocalHarnessSession,
    domainCodecs: List<LocalSessionDomainCodec>,
): LocalSessionSummary {
    val normalized = normalizeLocalSessionDomains(session, domainCodecs)
    val base = LocalSessionSummary(
        id = normalized.id,
        title = normalized.title,
        updatedAt = normalized.updatedAt,
        usageMode = normalized.usageMode,
        blank = isUnstartedSessionSnapshot(normalized, domainCodecs),
        summaryPreview = normalized.transcriptIndex.latestUserContent
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let { if (it.length > 72) it.take(72) + "…" else it },
        projectId = normalized.projectId,
        lineageId = normalized.lineageId.ifBlank { normalized.id },
    )
    if (normalized.isArchivedRecord()) return normalized.archiveSummary(base)
    return domainCodecs.fold(base) { current, codec ->
        codec.projectSummary(normalized, current)
    }
}

/** A freshly opened editor is not a durable conversation until it owns user work. */
internal fun isUnstartedSessionSnapshot(
    snapshot: LocalHarnessSession,
    domainCodecs: List<LocalSessionDomainCodec>,
): Boolean =
    snapshot.transcriptIndex.totalMessageCount == 0L &&
        snapshot.transcriptWindow.none { it.content.isNotBlank() || it.blocks.isNotEmpty() } &&
        snapshot.messages.none { it.content.isNotBlank() || it.blocks.isNotEmpty() } &&
        snapshot.handoffSummary.isNullOrBlank() &&
        snapshot.plan.isEmpty() && snapshot.todosPayload.isEmpty() &&
        snapshot.goalPayload == null && !snapshot.planMode &&
        if (snapshot.isArchivedRecord()) {
            snapshot.legacyChatMode != "GROUP" && snapshot.galleryId == null &&
                snapshot.galleryStoryId == null && snapshot.personaId == "default"
        } else domainCodecs.none { it.hasSessionWork(snapshot) }
