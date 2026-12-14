package com.labteto.dshmobile.local.chat

import kotlinx.serialization.Serializable

/** Stored suggestion fields used when merging older data. Not a live inspection service. */
@Serializable
data class PersonaAppendSuggestion(
    val field: String = "",
    val value: String = "",
    val evidence: String = "",
)
