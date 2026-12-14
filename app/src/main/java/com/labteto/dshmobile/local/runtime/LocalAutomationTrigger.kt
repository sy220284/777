package com.labteto.dshmobile.local.runtime

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Correlation only: never grants execution or approval. The detached Work scope copies only this element. */
internal data class LocalAutomationTrigger(
    val taskId: String,
    val generation: Long,
    val executionId: String,
    val approvalBlockSequence: Long? = null,
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<LocalAutomationTrigger>

    val provenance = buildJsonObject {
        put("task_id", taskId)
        put("generation", generation)
        put("execution_id", executionId)
    }
}
