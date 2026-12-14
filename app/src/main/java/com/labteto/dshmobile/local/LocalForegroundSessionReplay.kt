package com.labteto.dshmobile.local

import com.labteto.dshmobile.harness.session.ModelHistoryCheckpointCodec
import com.labteto.dshmobile.local.session.LocalHarnessSession
import com.labteto.dshmobile.local.session.LocalSessionCoordinator
import com.labteto.dshmobile.local.session.LocalSessionEventLog
import com.labteto.dshmobile.local.session.LocalSessionTranscriptRestore
import com.labteto.dshmobile.local.work.LOCAL_WORK_CONTROL_EVENT_TYPES
import com.labteto.dshmobile.local.work.LocalWorkState
import com.labteto.dshmobile.local.work.projectWorkSessionControls

internal data class LocalForegroundProjections(
    val controls: LocalWorkState,
    val transcript: LocalSessionTranscriptRestore,
    val history: LocalModelHistoryRestore,
)

/** Complete any legacy baseline writes before sampling a single immutable replay range. */
internal fun restoreForegroundProjections(
    coordinator: LocalSessionCoordinator,
    log: LocalSessionEventLog,
    stored: LocalHarnessSession,
    persistedSnapshotExists: Boolean,
    controlCursor: Long,
    codec: ModelHistoryCheckpointCodec,
): LocalForegroundProjections {
    val transcript = coordinator.restoreTranscript(stored, persistedSnapshotExists)
    val head = transcript.replayHead
    val controls = log.withReplayPages(head, controlCursor, LOCAL_WORK_CONTROL_EVENT_TYPES) { pages ->
        pages.fold(projectWorkSessionControls(stored, emptyList())) { state, page ->
            projectWorkSessionControls(state, page)
        }
    }
    val history = restorePagedModelHistory(log, head, stored.legacyModelHistory, codec)
    log.requireCurrentReplay(head)
    return LocalForegroundProjections(controls, transcript, history)
}
