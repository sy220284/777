package com.labteto.dshmobile.local.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** Test fixture for archived post-turn parsing; never registered in the application graph. */
internal class ChatInteractionPlanner(json: Json) {
    private val promptBuilder = ChatInteractionPromptBuilder()
    private val parser = ChatInteractionPlanParser(json)
    private val reducer = ChatInteractionStateReducer()

    fun prompt(
        persona: PersonaProfile,
        state: ChatCharacterState,
        userMessage: String,
        assistantMessage: String,
        context: ChatContextState = ChatContextState(),
    ): String = promptBuilder.prompt(persona.forRuntimeStoryStage(context), state, userMessage, assistantMessage)

    fun suggestionsPrompt(
        persona: PersonaProfile, state: ChatCharacterState, userMessage: String,
        assistantMessage: String, recentDialogue: List<Pair<String, String>> = emptyList(),
        context: ChatContextState = ChatContextState(),
        intimacyModeEnabled: Boolean = false,
    ): String = promptBuilder.suggestionsPrompt(
        persona.forRuntimeStoryStage(context), state.canonicalizeLegacyCharacterState(), userMessage, assistantMessage, recentDialogue,
        intimacyModeEnabled,
    )

    fun parseSuggestions(text: String): List<ChatReplySuggestion>? = parser.parseSuggestions(text)

    fun postTurnParseFailureKind(text: String): String = parser.parseFailureKind(text)

    fun parseJsonObjectEnvelope(text: String): JsonObject? = parser.parseJsonObjectEnvelope(text)
    fun parse(
        text: String,
        previous: ChatCharacterState,
        userMessage: String = "",
        assistantMessage: String = "",
        persona: PersonaProfile = PersonaProfile(),
    ): ChatPostTurnPlan? = parser.parsePlan(text)?.let {
        reducer.reduce(it, previous, userMessage, assistantMessage, persona)
    }
    fun applyDeterministicInteractionState(
        previous: ChatCharacterState,
        userMessage: String,
        assistantMessage: String,
    ): ChatCharacterState =
        reducer.applyDeterministicInteractionState(previous, userMessage, assistantMessage)
}
