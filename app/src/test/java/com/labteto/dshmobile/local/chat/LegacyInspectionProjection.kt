package com.labteto.dshmobile.local.chat

/**
 * All already visited stages are available to inspection, just as they are to live replies.
 * Story stage labels are opaque; only the saved visit path grants additional knowledge.
 */
internal fun personaInspectionFactLines(
    persona: PersonaProfile,
    storyStage: String,
    unlockedStages: Collection<String>,
): List<String> = persona.visibleFacts(storyStage, unlockedStages)
    .filter { it.content.isNotBlank() }
    .map { fact -> "${fact.category}（${fact.provenance}；${fact.perspective}）：${fact.content.trim()}" }
