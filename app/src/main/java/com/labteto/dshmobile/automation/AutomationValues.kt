package com.labteto.dshmobile.automation

import kotlinx.serialization.KSerializer
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** Canonical immutable Automation API values; scheduling and normalization remain with Automation. */
object AutomationUiDefaults {
    const val DEFAULT_QUIET_START_HOUR = 23
    const val DEFAULT_QUIET_START_MINUTE = 0
    const val DEFAULT_QUIET_END_HOUR = 7
    const val DEFAULT_QUIET_END_MINUTE = 0
    const val DEFAULT_PROACTIVE_MIN_GAP_MINUTES = 6L * 60L
    const val DEFAULT_PROACTIVE_MAX_UNANSWERED = 2
}

/**
 * Keep the original wire token, including older group or unrecognized modes. An enum default
 * with coerceInputValues could turn a non-Work record into an executable Work definition.
 * Only a genuinely absent field gets the historical WORK default on AutomationTask.
 */
@Serializable
@JvmInline
value class AutomationMode private constructor(val name: String) : java.io.Serializable {
    companion object {
        val WORK = AutomationMode("WORK")
        val CHAT = AutomationMode("CHAT") // Historical wire value, not a creation option.
    }
}

@Serializable
enum class AutomationScheduleType {
    LEGACY,
    ONCE,
    INTERVAL,
    DAILY,
    WEEKLY,
    MONTHLY,
    SILENCE,
    WINDOW,
}

/**
 * Persisted scheduling ownership. Null means a pre-upgrade task: retain its original
 * WorkManager strategy until the user explicitly edits it. Do not silently replace
 * an in-flight periodic WorkRequest during application startup.
 */
@Serializable
enum class AutomationDispatchPolicy { PERIODIC, CHAINED }

@Serializable(with = AutomationStatusSerializer::class)
enum class AutomationStatus(val wireValue: String) {
    SCHEDULED("scheduled"),
    RUNNING("running"),
    WAITING_USER("waiting_user"),
    PAUSED("paused"),
    BLOCKED("blocked"),
    FAILED("failed"),
    COMPLETED("completed"),
    CANCELLED("cancelled"),
    SKIPPED("skipped"),
    QUEUED("queued");

    override fun toString(): String = wireValue
}

object AutomationStatusSerializer : KSerializer<AutomationStatus> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("AutomationStatus", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: AutomationStatus) {
        encoder.encodeString(value.wireValue)
    }

    override fun deserialize(decoder: Decoder): AutomationStatus {
        val wireValue = decoder.decodeString()
        return AutomationStatus.entries.firstOrNull { it.wireValue == wireValue }
            // A downgraded client must not execute a future state it cannot interpret.
            ?: AutomationStatus.BLOCKED
    }
}

@Serializable
data class AutomationRunReceipt(
    val startedAt: Long,
    val finishedAt: Long,
    val status: AutomationStatus,
    val sessionId: String? = null,
    val resultPreview: String? = null,
    val errorPreview: String? = null,
    val executionId: String? = null,
    /** Display evidence only. An absent association must never be inferred from today's session. */
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val projectId: String? = null,
)


/** The execution awaiting review is distinct from the periodic schedule and the enqueue UUID. */
@Serializable
data class AutomationPendingApproval(
    val executionId: String,
    val generation: Long,
    val sessionId: String,
    val blockedSequence: Long,
    val manual: Boolean,
    val detail: String,
)

@Serializable
data class AutomationTask(
    val id: String,
    val prompt: String,
    val createdAt: Long,
    val nextRunAt: Long,
    val recurringMinutes: Long? = null,
    val scheduleType: AutomationScheduleType = AutomationScheduleType.LEGACY,
    val scheduleAnchorAt: Long? = null,
    val scheduleGeneration: Long = 0L,
    val silenceMinutes: Long? = null,
    val windowStartMinuteOfDay: Int? = null,
    val windowEndMinuteOfDay: Int? = null,
    val notify: Boolean = true,
    /** Pre-mode Work tasks lacked this field; legacy target bindings stay read-only. */
    val mode: AutomationMode = AutomationMode.WORK,
    val targetSessionId: String? = null,
    val actorName: String? = null,
    val quietHoursEnabled: Boolean = false,
    val quietStartHour: Int = AutomationUiDefaults.DEFAULT_QUIET_START_HOUR,
    val quietStartMinute: Int = AutomationUiDefaults.DEFAULT_QUIET_START_MINUTE,
    val quietEndHour: Int = AutomationUiDefaults.DEFAULT_QUIET_END_HOUR,
    val quietEndMinute: Int = AutomationUiDefaults.DEFAULT_QUIET_END_MINUTE,
    val proactiveMinGapMinutes: Long = AutomationUiDefaults.DEFAULT_PROACTIVE_MIN_GAP_MINUTES,
    val proactiveMaxUnanswered: Int = AutomationUiDefaults.DEFAULT_PROACTIVE_MAX_UNANSWERED,
    val failureStreak: Int = 0,
    /** Dedicated Work-mode session that owns this task's run history and artifacts. */
    val workSessionId: String? = null,
    val status: AutomationStatus = AutomationStatus.SCHEDULED,
    val lastRunAt: Long? = null,
    val lastUserActivityAt: Long? = null,
    val lastResult: String? = null,
    val lastError: String? = null,
    val runReceipts: List<AutomationRunReceipt> = emptyList(),
    val dispatchPolicy: AutomationDispatchPolicy? = null,
    /** WorkManager request ID that currently owns manual-run settlement. Old records default to no owner. */
    val activeManualRunId: String? = null,
    /** Durable admission marker for this exact manual WorkManager run, not the scheduled lastRunAt. */
    val activeManualStartedAt: Long? = null,
    /** Distinct per delivery, even when WorkManager reuses a periodic request UUID. */
    val activeExecutionId: String? = null,
    val pendingApproval: AutomationPendingApproval? = null,
    /** A durable request about later triggers, not a cancellation of the active delivery. */
    val pauseAfterRun: Boolean = false,
    /** Snapshot of the admitted delivery, not a routing, permission or filesystem scope. */
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val activeRunProjectId: String? = null,
) {
    val delivery: AutomationDelivery?
        get() {
            if (isReadOnlyArchive) return null
            val execution = activeExecutionId?.takeIf(String::isNotBlank) ?: return null
            val start = when {
                !activeManualRunId.isNullOrBlank() -> activeManualStartedAt
                activeManualRunId == null && activeManualStartedAt == null && status == AutomationStatus.RUNNING -> lastRunAt
                else -> null
            } ?: return null
            return AutomationDelivery(id, scheduleGeneration, execution, start, activeManualRunId)
        }

    val canPauseAfterRun: Boolean
        get() = !pauseAfterRun && recurringMinutes != null && delivery != null &&
            (status == AutomationStatus.RUNNING || status == AutomationStatus.SCHEDULED ||
                status == AutomationStatus.BLOCKED && reviewableApproval?.manual == false)

    /** Worker recovery still needs reviewableApproval, but queued and active requests are not actionable. */
    val reviewKey: AutomationReviewKey?
        get() = reviewableApproval?.takeIf {
            status != AutomationStatus.QUEUED && status != AutomationStatus.RUNNING &&
                activeExecutionId == null && activeManualRunId == null && activeManualStartedAt == null
        }?.let { AutomationReviewKey(id, scheduleGeneration, it.executionId, it.sessionId, it.blockedSequence) }


    val reviewableApproval: AutomationPendingApproval?
        get() = pendingApproval?.takeIf {
            !isReadOnlyArchive && it.generation == scheduleGeneration && it.sessionId == workSessionId &&
                it.sessionId.isNotBlank() && it.executionId.isNotBlank() && it.blockedSequence >= 0 &&
                (it.manual || status == AutomationStatus.BLOCKED)
        }

    /** Read-time policy only. Never rewrite historical statuses, generation, targets or receipts. */
    val isReadOnlyArchive: Boolean
        get() = mode != AutomationMode.WORK || targetSessionId != null || actorName != null ||
            scheduleType == AutomationScheduleType.SILENCE || scheduleType == AutomationScheduleType.WINDOW ||
            silenceMinutes != null || windowStartMinuteOfDay != null || windowEndMinuteOfDay != null ||
            status == AutomationStatus.WAITING_USER || lastUserActivityAt != null
}

data class AutomationDelivery(
    val taskId: String,
    val generation: Long,
    val executionId: String,
    val startedAt: Long,
    val manualRunId: String?,
)

@Serializable
data class AutomationReviewKey(
    val taskId: String,
    val generation: Long,
    val executionId: String,
    val sessionId: String,
    val blockedSequence: Long,
) {
    /** Opaque routing hint only. The owner always revalidates the full key before acting. */
    val reference: String get() = java.security.MessageDigest.getInstance("SHA-256").digest(
        kotlinx.serialization.json.Json.encodeToString(serializer(), this).encodeToByteArray(),
    ).toHexString()
}
