package com.labteto.dshmobile.ui.screens.local

import com.labteto.dshmobile.local.presentation.LocalArtifactUiItem
import com.labteto.dshmobile.local.presentation.LocalRequirementUiTarget
import com.labteto.dshmobile.local.presentation.LocalToolActivityUiItem
import com.labteto.dshmobile.local.presentation.LocalWorkHistoryCursor
import com.labteto.dshmobile.local.presentation.LocalWorkHistoryRecord
import com.labteto.dshmobile.local.presentation.LocalWorkUiState
import com.labteto.dshmobile.local.work.LocalRequirementEvidenceLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Work identity changes retire the selection. Progress updates on the same task do not. */
internal data class EvidenceOwner(
    val session: String, val goal: String?, val start: Long?, val revision: Long?, val requirements: List<String>,
)

internal fun LocalWorkUiState.evidenceOwner() =
    EvidenceOwner(sessionId, goal?.id, goal?.startedAtSequence, goal?.revision, todos.map { it.content })

internal data class LocalWorkEvidenceState(
    val records: List<LocalWorkHistoryRecord> = emptyList(),
    val older: LocalWorkHistoryCursor? = null,
    val activities: List<LocalToolActivityUiItem> = emptyList(),
    val links: List<LocalRequirementEvidenceLink> = emptyList(),
    val loading: Boolean = false,
    val failed: Boolean = false,
    val invalidated: Boolean = false,
    val linking: Boolean = false,
    val linkAccepted: Boolean? = null,
    val linksFailed: Boolean = false,
    val inspectionSource: LocalArtifactUiItem? = null,
    val inspected: LocalArtifactUiItem? = null,
    val submitted: LocalRequirementUiTarget? = null,
    val receiptFound: Boolean? = null,
) {
    fun clearSelection() = copy(
        inspectionSource = null, inspected = null, linking = false,
        submitted = null, linkAccepted = null, receiptFound = null,
    )
}

/** The sheet owns only reads/cursors. Session facts and writes stay behind Work's action boundary. */
internal class LocalWorkEvidenceController(
    parent: CoroutineScope,
    private val sessionId: String,
    private val actions: LocalWorkFeatureUiActions,
) {
    private val scope = CoroutineScope(parent.coroutineContext + SupervisorJob(parent.coroutineContext[Job]))
    private val mutable = MutableStateFlow(LocalWorkEvidenceState())
    val state = mutable.asStateFlow()
    private var revision = 0L
    private var reading: Job? = null
    private var appendRequest = false
    private val owner = actions.workState.value.evidenceOwner()
    private fun current() = scope.isActive && owner.session == sessionId &&
        actions.workState.value.evidenceOwner() == owner

    fun close() {
        revision++
        scope.cancel()
        mutable.value = LocalWorkEvidenceState()
    }
    fun refresh() = read(append = false)
    fun retry() = read(appendRequest)
    fun older() { if (!state.value.loading && state.value.older != null) read(append = true) }
    private fun read(append: Boolean) {
        if (state.value.submitted != null && state.value.linking) return
        appendRequest = append
        val request = ++revision
        reading?.cancel()
        val previous = state.value
        mutable.update { it.clearSelection().copy(loading = true, failed = false) }
        reading = scope.launch {
            try {
                val (page, activities) = withContext(Dispatchers.IO) {
                    actions.historyPage(sessionId, if (append) previous.older else null) to
                        if (append) previous.activities else actions.toolActivities(sessionId)
                }
                if (request != revision) return@launch
                if (page.invalidated || !current()) {
                    mutable.update { it.copy(loading = false, invalidated = true, records = emptyList(), older = null, inspected = null, activities = emptyList(), links = emptyList()) }
                } else mutable.update { it.copy(
                    records = ((if (append) previous.records else emptyList()) + page.records).distinctBy { it.sequence },
                    older = page.older, activities = activities,
                    loading = false, invalidated = false) }
                if (!append && !page.invalidated && current()) readLinks(request)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (request == revision) mutable.update { it.copy(loading = false, failed = true) } }
        }
    }
    fun dismissInspection() {
        if (!state.value.linking) mutable.update { it.clearSelection() }
    }

    private fun ready() = current() && !state.value.run { linking || loading || invalidated }

    private fun finish(request: Long) {
        if (request != revision) return
        mutable.update { if (current()) it.copy(linking = false) else it.clearSelection() }
    }

    fun inspect(item: LocalArtifactUiItem) {
        if (!ready() || item.category != "file" || state.value.submitted != null) return
        val request = revision
        mutable.update { it.clearSelection().copy(linking = true, inspectionSource = item) }
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { actions.inspectArtifact(sessionId, item) }
                if (request != revision || !current()) return@launch
                // A refreshed observation may change; the original call, event, log and digest cannot.
                val checked = result?.takeIf {
                    it.currentlyAvailable != false && !it.versionNow.isNullOrBlank() &&
                        it.copy(currentlyAvailable = item.currentlyAvailable, versionNow = item.versionNow,
                            fileObservation = item.fileObservation) == item
                }
                mutable.update { it.copy(inspected = checked) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* Keep the original selection for a read-only retry. */ }
            finally { finish(request) }
        }
    }

    fun retryInspection(source: LocalArtifactUiItem) {
        if (state.value.inspectionSource === source && state.value.inspected == null) inspect(source)
    }

    fun link(target: LocalRequirementUiTarget, item: LocalArtifactUiItem) {
        if (!ready() || state.value.inspected !== item || state.value.submitted != null ||
            owner.goal != target.goalId || owner.requirements.getOrNull(target.index) != target.content) return
        val request = ++revision // A pending history read must not replace a newer receipt.
        mutable.update { it.copy(linking = true, submitted = target) }
        scope.launch {
            try {
                val accepted = withContext(Dispatchers.IO) {
                    current() && actions.linkRequirementEvidence(sessionId, target, item)
                }
                if (request != revision || !current()) return@launch
                mutable.update { it.copy(linkAccepted = accepted) }
                if (accepted) readLinks(request)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* The write may have completed. Only reread its receipt. */ }
            finally { finish(request) }
        }
    }

    fun retryReceipt(target: LocalRequirementUiTarget) {
        if (!ready() || state.value.submitted !== target) return
        val request = ++revision
        mutable.update { it.copy(linking = true, receiptFound = null) }
        scope.launch {
            try { readLinks(request) }
            finally { finish(request) }
        }
    }

    private suspend fun readLinks(request: Long) {
        try {
            val links = withContext(Dispatchers.IO) { actions.requirementEvidence(sessionId) }
            if (request != revision || !current()) return
            mutable.update { previous ->
                val target = previous.submitted
                val item = previous.inspected
                val found = if (item == null || target == null) null else links.any {
                    it.requirementIndex == target.index && it.requirement == target.content &&
                        it.artifactPath == item.reference && it.artifactSequence == item.asOfSequence &&
                        it.sourceCallId == item.sourceCallId && it.versionAtLink == item.versionNow
                }
                previous.copy(links = links, linksFailed = false, receiptFound = found)
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) {
            if (request == revision && current()) mutable.update { it.copy(linksFailed = true) }
        }
    }
}
