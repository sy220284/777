package com.labteto.dshmobile.local.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Parsing and merge fixtures for historical generated drafts. No network or model calls. */
internal data class PersonaDraft(
    val name: String = "",
    val franchise: String = "",
    val coreIdentity: String = "",
    val facts: List<CharacterFact> = emptyList(),
    val loreEntries: List<PersonaLoreEntry> = emptyList(),
)

/**
 * AI-assisted edits are incremental. Preserve existing canonical facts and explicit user edits;
 * generated lore can enrich a matching entry or append a new one, never erase unrelated entries.
 */
/** Model suggestions cannot grant themselves author-edit or verified-canon authority. */
private fun CharacterFact.asModelSuggestion(): CharacterFact = copy(
    provenance = when (provenance) {
        CharacterFactProvenance.USER_CREATED -> CharacterFactProvenance.INFERRED
        CharacterFactProvenance.CANON -> CharacterFactProvenance.UNVERIFIED
        CharacterFactProvenance.INFERRED, CharacterFactProvenance.UNVERIFIED -> provenance
    },
)

internal fun mergeGeneratedCharacterFacts(
    previous: List<CharacterFact>,
    incoming: List<CharacterFact>,
): List<CharacterFact> {
    val result = previous.filter { CharacterFactCategories.isSupported(it.category) }.toMutableList()
    incoming.filter { CharacterFactCategories.isSupported(it.category) && it.content.isNotBlank() }
        .forEach { fact ->
        val suggestion = fact.asModelSuggestion()
        // Stable IDs identify individual facts, not authority to rewrite their provenance.
        val index = result.indexOfFirst { it.id == suggestion.id }
        if (index >= 0) {
            val original = result[index]
            // A model cannot replace either an explicit author edit or verified canon.
            if (original.provenance != CharacterFactProvenance.USER_CREATED &&
                original.provenance != CharacterFactProvenance.CANON
            ) {
                result[index] = suggestion
            }
        } else if (result.none {
                it.category == suggestion.category && it.content.trim() == suggestion.content.trim()
            }) {
            // A different event can be added within the same category without elevation.
            result += suggestion
        }
    }
    return result
}

internal fun mergeGeneratedLoreEntries(
    previous: List<PersonaLoreEntry>,
    incoming: List<PersonaLoreEntry>,
): List<PersonaLoreEntry> {
    val merged = previous.toMutableList()
    incoming.filter { it.content.isNotBlank() }.forEach { next ->
        val key = next.title.trim().lowercase().replace(Regex("\\s+"), "")
        val index = merged.indexOfFirst { old ->
            old.temporalScope == next.temporalScope && (
                (next.id.isNotBlank() && next.id == old.id) ||
                    (key.isNotBlank() && old.title.trim().lowercase().replace(Regex("\\s+"), "") == key)
            )
        }
        if (index >= 0) {
            val old = merged[index]
            merged[index] = old.copy(
                title = next.title.ifBlank { old.title },
                content = old.content.ifBlank { next.content },
                keywords = (old.keywords + next.keywords).distinct(),
                secondaryKeywords = (old.secondaryKeywords + next.secondaryKeywords).distinct(),
                priority = if (next.priority == 50) old.priority else next.priority,
                alwaysOn = old.alwaysOn || next.alwaysOn,
                spoilerLevel = maxOf(old.spoilerLevel, next.spoilerLevel),
            )
        } else {
            val incomingId = next.id.ifBlank {
                "ai-lore-${(next.title.ifBlank { next.content.take(80) } + next.temporalScope).hashCode().toUInt().toString(16)}"
            }
            // A source can reuse its ID for distinct plot stages. Do not let later
            // document normalization drop either stage's independent world-book entry.
            val uniqueId = if (merged.any { it.id == incomingId }) {
                "${incomingId}-${merged.size}"
            } else incomingId
            merged += next.copy(id = uniqueId)
        }
    }
    return merged.take(80)
}

internal fun parsePersonaDraft(json: Json, raw: String): PersonaDraft {
    val objectText = stripTrailingJsonCommas(extractFirstJsonObject(raw))
    val root = json.parseToJsonElement(objectText) as? JsonObject
        ?: error("persona response root is not a JSON object")

    // Older model responses sometimes emit retired top-level fields and no V4 facts.
    // Request a format repair instead of silently rendering an almost empty editor.
    if (root["facts"] == null && listOf("portrait", "lifeContext", "stableTraits").any { it in root }) {
        error("模型返回旧版人设字段，需转换为 V4 facts")
    }
    val parsedFacts = root.characterFacts()
    val identityFact = parsedFacts.firstOrNull { it.category == "identity" }?.content.orEmpty()
    val identity = root.text("coreIdentity").ifBlank { identityFact }
    val normalizedFacts = parsedFacts.mapNotNull { fact ->
        when (val category = normalizedGeneratedCategory(fact.category)) {
            null -> null // Six retired categories must never be revived.
            "identity" -> if (identityFact.isNotBlank() && identity == identityFact) null
                else fact.copy(category = CharacterFactCategories.CUSTOM_FACTS)
            else -> fact.copy(category = category)
        }
    }
    if (parsedFacts.isNotEmpty() && normalizedFacts.isEmpty() &&
        parsedFacts.any { normalizedGeneratedCategory(it.category) == null }
    ) error("模型仅返回已废弃的事实类别，需重新生成新版内容")
    return PersonaDraft(
        name = root.text("name"),
        franchise = root.text("franchise"),
        coreIdentity = identity,
        facts = normalizedFacts,
        loreEntries = root.loreEntries(),
    )
}

/** The nine standard facts are distinct from the optional free-form custom section. */
internal fun missingPersonaCategories(existing: List<CharacterFact>, generated: List<CharacterFact>): List<String> {
    val present = (existing + generated).asSequence()
        .filter { it.content.isNotBlank() }
        .map(CharacterFact::category).toSet()
    return CharacterFactCategories.canonical.filterNot {
        it == CharacterFactCategories.CUSTOM_FACTS || it in present
    }
}

/** Keep non-standard model category names out of the UI without losing their facts. */
internal fun normalizedGeneratedCategory(raw: String): String? = when (raw.trim()) {
    "definingChoices", "emotionalImprints", "lifeGravity",
    "unfinishedBusiness", "limitsAndCosts", "sensorySignature" -> null
    "identity", "coreIdentity" -> "identity"
    "personality", "personalityTraits", "stableTraits", "性格" -> CharacterFactCategories.PERSONALITY
    "valuesAndTradeoffs", "values", "valuesAndChoices", "价值观" -> CharacterFactCategories.VALUES_AND_TRADEOFFS
    "selfNarrative", "selfPerception", "selfStory", "自我认知" -> CharacterFactCategories.SELF_NARRATIVE
    "subjectiveBeliefs", "beliefs", "worldview", "主观认知" -> CharacterFactCategories.SUBJECTIVE_BELIEFS
    "identityGap", "innerOuterContrast", "publicPrivateGap", "反差" -> CharacterFactCategories.IDENTITY_GAP
    "preferencesAndHabits", "preferences", "habits", "爱好习惯" -> CharacterFactCategories.PREFERENCES_AND_HABITS
    "voiceStyle", "speechStyle", "communicationStyle", "说话方式" -> CharacterFactCategories.VOICE_STYLE
    "biography", "backstory", "experiences", "人生经历" -> CharacterFactCategories.BIOGRAPHY
    "relationships", "relations", "bonds", "人物关系" -> CharacterFactCategories.RELATIONSHIPS
    "customFacts", "custom", "other" -> CharacterFactCategories.CUSTOM_FACTS
    else -> if (raw.isBlank()) null else CharacterFactCategories.CUSTOM_FACTS
}

private fun JsonObject.text(name: String): String =
    (this[name] as? JsonPrimitive)
        ?.contentOrNull
        ?.trim()
        .orEmpty()
        .take(MAX_SCALAR_CHARS)

private fun JsonObject.stringList(name: String): List<String> {
    val value = this[name] ?: return emptyList()
    val values = when (value) {
        is JsonArray -> value.mapNotNull { item ->
            (item as? JsonPrimitive)
                ?.contentOrNull
                ?.trim()
                ?.takeIf(String::isNotBlank)
        }
        is JsonPrimitive -> splitLooseList(value.contentOrNull.orEmpty())
        else -> emptyList()
    }
    return values
        .map { it.take(MAX_LIST_ITEM_CHARS) }
        .distinct()
        .take(MAX_LIST_ITEMS)
}

private fun splitLooseList(value: String): List<String> {
    val clean = value.trim()
    if (clean.isBlank() || clean == "[]") return emptyList()
    return clean
        .split(Regex("""[\r\n；;]+"""))
        .map(String::trim)
        .filter(String::isNotBlank)
}

private fun JsonObject.characterFacts(): List<CharacterFact> {
    val items = this["facts"] as? JsonArray ?: return emptyList()
    return items.mapIndexedNotNull { index, item ->
        val data = item as? JsonObject ?: return@mapIndexedNotNull null
        val category = data.text("category")
        val content = data.text("content")
        if (category.isBlank() || content.isBlank()) return@mapIndexedNotNull null
        val provenance = runCatching {
            CharacterFactProvenance.valueOf(data.text("provenance"))
        }.getOrDefault(CharacterFactProvenance.UNVERIFIED)
        CharacterFact(
            id = data.text("id").ifBlank { "generated-$category-$index" },
            category = category,
            content = content,
            relatedFactIds = data.stringList("relatedFactIds"),
            perspective = data.text("perspective"),
            temporalScope = data.text("temporalScope"),
            provenance = provenance,
            sourceReference = data.text("sourceReference"),
        )
    }
}

private fun JsonObject.loreEntries(): List<PersonaLoreEntry> {
    val source = this["loreEntries"] ?: return emptyList()
    val objects: List<JsonObject> = when (source) {
        is JsonArray -> source.mapNotNull { it as? JsonObject }
        is JsonObject -> listOf(source)
        else -> emptyList()
    }

    return objects.mapNotNull { entry ->
        val title = entry.text("title")
        val content = entry.text("content")
        if (title.isBlank() && content.isBlank()) return@mapNotNull null

        PersonaLoreEntry(
            id = entry.text("id"),
            title = title.take(MAX_LORE_TITLE_CHARS),
            content = content.take(MAX_LORE_CONTENT_CHARS),
            keywords = entry.stringList("keywords").take(MAX_LORE_KEYWORDS),
            secondaryKeywords = entry.stringList("secondaryKeywords").take(MAX_LORE_KEYWORDS),
            priority = entry.intValue("priority", 50).coerceIn(0, 100),
            alwaysOn = entry.booleanValue("alwaysOn", false),
            spoilerLevel = entry.intValue("spoilerLevel", 0).coerceAtLeast(0),
            temporalScope = entry.text("temporalScope").take(160),
        )
    }.take(MAX_LORE_ENTRIES)
}

private fun JsonObject.intValue(name: String, default: Int): Int =
    (this[name] as? JsonPrimitive)
        ?.contentOrNull
        ?.trim()
        ?.toIntOrNull()
        ?: default

private fun JsonObject.booleanValue(name: String, default: Boolean): Boolean {
    val value = (this[name] as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase() ?: return default
    return when (value) {
        "true", "1", "yes", "y", "是" -> true
        "false", "0", "no", "n", "否" -> false
        else -> default
    }
}

private fun extractFirstJsonObject(raw: String): String {
    var start = -1
    var depth = 0
    var inString = false
    var escaped = false

    raw.forEachIndexed { index, char ->
        if (inString) {
            if (escaped) {
                escaped = false
            } else {
                when (char) {
                    '\\' -> escaped = true
                    '"' -> inString = false
                }
            }
            return@forEachIndexed
        }

        when (char) {
            '"' -> if (start >= 0) inString = true
            '{' -> {
                if (depth == 0) start = index
                depth += 1
            }
            '}' -> if (depth > 0) {
                depth -= 1
                if (depth == 0 && start >= 0) {
                    return raw.substring(start, index + 1)
                }
            }
        }
    }

    if (start < 0) error("missing JSON object")
    error("unterminated JSON object")
}

private fun stripTrailingJsonCommas(raw: String): String {
    val output = StringBuilder(raw.length)
    var inString = false
    var escaped = false
    var index = 0

    while (index < raw.length) {
        val char = raw[index]
        if (inString) {
            output.append(char)
            if (escaped) {
                escaped = false
            } else {
                when (char) {
                    '\\' -> escaped = true
                    '"' -> inString = false
                }
            }
            index += 1
            continue
        }

        if (char == '"') {
            inString = true
            output.append(char)
            index += 1
            continue
        }

        if (char == ',') {
            var next = index + 1
            while (next < raw.length && raw[next].isWhitespace()) next += 1
            if (next < raw.length && (raw[next] == '}' || raw[next] == ']')) {
                index += 1
                continue
            }
        }

        output.append(char)
        index += 1
    }

    return output.toString()
}

private const val MAX_SCALAR_CHARS = 4_000
private const val MAX_LIST_ITEM_CHARS = 1_200
private const val MAX_LIST_ITEMS = 32
private const val MAX_LORE_ENTRIES = 12
private const val MAX_LORE_TITLE_CHARS = 160
private const val MAX_LORE_CONTENT_CHARS = 2_000
private const val MAX_LORE_KEYWORDS = 16
