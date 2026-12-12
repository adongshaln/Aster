package com.adong.adchat.data.character

import org.json.JSONArray
import org.json.JSONObject

enum class WorldLogic(val st: Int) {
    AND_ANY(0), NOT_ANY(2), AND_ALL(3), NOT_ALL(1);

    companion object {
        /** SillyTavern selectiveLogic numbering: 0 AND_ANY, 1 NOT_ALL, 2 NOT_ANY, 3 AND_ALL. */
        fun fromSt(value: Int): WorldLogic = entries.firstOrNull { it.st == value } ?: AND_ANY
    }
}

/**
 * One lorebook entry. The first block is the legacy schema; the rest mirrors SillyTavern
 * world-info fields (null = fall back to the global default) and is only read by the RP scanner.
 */
data class WorldBookEntry(
    val keys: List<String>,
    val secondaryKeys: List<String> = emptyList(),
    val logic: WorldLogic = WorldLogic.AND_ANY,
    val content: String,
    val enabled: Boolean = true,
    val constant: Boolean = false,
    val insertionOrder: Int = 100,
    val beforeChar: Boolean = false,
    val caseSensitive: Boolean = false,
    val priority: Int = 0,
    val comment: String = "",
    val entryName: String = "",
    val extensionsRaw: String = "{}",
    /** -1 = unset; the scanner then uses the list index. */
    val uid: Int = -1,
    /** 0 before, 1 after, 2 ANTop, 3 ANBottom, 4 atDepth, 5 EMTop, 6 EMBottom, 7 outlet. */
    val position: Int = if (beforeChar) 0 else 1,
    val depth: Int = 4,
    /** 0 system, 1 user, 2 assistant. */
    val role: Int = 0,
    val probability: Int = 100,
    val useProbability: Boolean = true,
    val group: String = "",
    val groupOverride: Boolean = false,
    val groupWeight: Int = 100,
    val useGroupScoring: Boolean? = null,
    val sticky: Int? = null,
    val cooldown: Int? = null,
    val delay: Int? = null,
    val scanDepth: Int? = null,
    val matchWholeWords: Boolean? = null,
    val caseSensitiveOverride: Boolean? = null,
    val excludeRecursion: Boolean = false,
    val preventRecursion: Boolean = false,
    /** 0 = off; N = only activates on recursion level N and later. */
    val delayUntilRecursion: Int = 0,
    val ignoreBudget: Boolean = false,
    val matchPersonaDescription: Boolean = false,
    val matchCharacterDescription: Boolean = false,
    val matchCharacterPersonality: Boolean = false,
    val matchCharacterDepthPrompt: Boolean = false,
    val matchScenario: Boolean = false,
    val matchCreatorNotes: Boolean = false,
    val outletName: String = "",
    val triggers: List<String> = emptyList(),
    val selective: Boolean = true,
    /** SillyTavern numbering; kept in step with [logic]. */
    val selectiveLogic: Int = logic.st,
    val automationId: String = "",
    val extraFieldsRaw: String = "{}"
) {
    fun toJson(): JSONObject = JSONObject()
        .put("keys", JSONArray(keys))
        .put("secondary_keys", JSONArray(secondaryKeys))
        .put("logic", logic.name)
        .put("content", content)
        .put("enabled", enabled)
        .put("constant", constant)
        .put("insertion_order", insertionOrder)
        .put("before_char", beforeChar)
        .put("case_sensitive", caseSensitive)
        .put("priority", priority)
        .put("comment", comment)
        .put("name", entryName)
        .put("extensions", extensionsRaw)
        .put("uid", uid)
        .put("position", position)
        .put("depth", depth)
        .put("role", role)
        .put("probability", probability)
        .put("use_probability", useProbability)
        .put("group", group)
        .put("group_override", groupOverride)
        .put("group_weight", groupWeight)
        .putOpt("use_group_scoring", useGroupScoring)
        .putOpt("sticky", sticky)
        .putOpt("cooldown", cooldown)
        .putOpt("delay", delay)
        .putOpt("scan_depth", scanDepth)
        .putOpt("match_whole_words", matchWholeWords)
        .putOpt("case_sensitive_override", caseSensitiveOverride)
        .put("exclude_recursion", excludeRecursion)
        .put("prevent_recursion", preventRecursion)
        .put("delay_until_recursion", delayUntilRecursion)
        .put("ignore_budget", ignoreBudget)
        .put("match_persona_description", matchPersonaDescription)
        .put("match_character_description", matchCharacterDescription)
        .put("match_character_personality", matchCharacterPersonality)
        .put("match_character_depth_prompt", matchCharacterDepthPrompt)
        .put("match_scenario", matchScenario)
        .put("match_creator_notes", matchCreatorNotes)
        .put("outlet_name", outletName)
        .put("triggers", JSONArray(triggers))
        .put("selective", selective)
        .put("selective_logic", selectiveLogic)
        .put("automation_id", automationId)
        .putOpt("extra_fields_raw", extraFieldsRaw.takeUnless { it == "{}" })

    companion object {
        fun fromJson(item: JSONObject): WorldBookEntry {
            val stLogic = item.optIntOrNull("selective_logic")
            val logic = stLogic?.let(WorldLogic::fromSt)
                ?: runCatching { WorldLogic.valueOf(item.optString("logic")) }.getOrDefault(WorldLogic.AND_ANY)
            val beforeChar = item.optBoolean("before_char", false)
            return WorldBookEntry(
                keys = item.optJSONArray("keys")?.stringList().orEmpty(),
                secondaryKeys = item.optJSONArray("secondary_keys")?.stringList().orEmpty(),
                logic = logic,
                content = item.optString("content"),
                enabled = item.optBoolean("enabled", true),
                constant = item.optBoolean("constant", false),
                insertionOrder = item.optInt("insertion_order", 100),
                beforeChar = beforeChar,
                caseSensitive = item.optBoolean("case_sensitive", false),
                priority = item.optInt("priority", 0),
                comment = item.optString("comment"),
                entryName = item.optString("name"),
                extensionsRaw = item.opt("extensions")?.toString() ?: "{}",
                uid = item.optInt("uid", -1),
                position = item.optIntOrNull("position") ?: if (beforeChar) 0 else 1,
                depth = item.optInt("depth", 4),
                role = item.optInt("role", 0),
                probability = item.optInt("probability", 100),
                useProbability = item.optBoolean("use_probability", true),
                group = item.optString("group"),
                groupOverride = item.optBoolean("group_override", false),
                groupWeight = item.optInt("group_weight", 100),
                useGroupScoring = item.optBooleanOrNull("use_group_scoring"),
                sticky = item.optIntOrNull("sticky"),
                cooldown = item.optIntOrNull("cooldown"),
                delay = item.optIntOrNull("delay"),
                scanDepth = item.optIntOrNull("scan_depth"),
                matchWholeWords = item.optBooleanOrNull("match_whole_words"),
                caseSensitiveOverride = item.optBooleanOrNull("case_sensitive_override"),
                excludeRecursion = item.optBoolean("exclude_recursion", false),
                preventRecursion = item.optBoolean("prevent_recursion", false),
                delayUntilRecursion = item.optInt("delay_until_recursion", 0),
                ignoreBudget = item.optBoolean("ignore_budget", false),
                matchPersonaDescription = item.optBoolean("match_persona_description", false),
                matchCharacterDescription = item.optBoolean("match_character_description", false),
                matchCharacterPersonality = item.optBoolean("match_character_personality", false),
                matchCharacterDepthPrompt = item.optBoolean("match_character_depth_prompt", false),
                matchScenario = item.optBoolean("match_scenario", false),
                matchCreatorNotes = item.optBoolean("match_creator_notes", false),
                outletName = item.optString("outlet_name"),
                triggers = item.optJSONArray("triggers")?.stringList().orEmpty(),
                selective = item.optBoolean("selective", true),
                selectiveLogic = stLogic ?: logic.st,
                automationId = item.optString("automation_id"),
                extraFieldsRaw = item.optString("extra_fields_raw", "{}")
            )
        }
    }
}

/**
 * The card's embedded lorebook (character_book). Active by default; entries are injected by relevance.
 * [scanDepth]/[recursive] keep the legacy defaults; [bookScanDepth]/[recursiveScanning] hold what
 * the card actually declared (null = not provided) for the RP scanner.
 */
data class WorldBook(
    val entries: List<WorldBookEntry> = emptyList(),
    val scanDepth: Int = 4,
    val charBudget: Int = 20_000,
    val recursive: Boolean = true,
    val name: String = "",
    val tokenBudget: Int? = null,
    val bookScanDepth: Int? = null,
    val recursiveScanning: Boolean? = null,
    val extraFieldsRaw: String = "{}"
) {
    fun toJson(): String = JSONObject()
        .put("entries", JSONArray(entries.map { it.toJson() }))
        .put("scan_depth", scanDepth)
        .put("char_budget", charBudget)
        .put("recursive", recursive)
        .put("name", name)
        .putOpt("token_budget", tokenBudget)
        .putOpt("book_scan_depth", bookScanDepth)
        .putOpt("recursive_scanning", recursiveScanning)
        .putOpt("extra_fields_raw", extraFieldsRaw.takeUnless { it == "{}" })
        .toString()

    companion object {
        fun parse(raw: String): WorldBook = runCatching { fromJson(JSONObject(raw)) }
            .getOrDefault(WorldBook())

        fun fromJson(json: JSONObject): WorldBook = WorldBook(
            entries = json.optJSONArray("entries")?.let { array ->
                (0 until array.length()).mapNotNull { index ->
                    array.optJSONObject(index)?.let(WorldBookEntry::fromJson)
                }
            }.orEmpty(),
            scanDepth = json.optInt("scan_depth", 4),
            charBudget = json.optInt("char_budget", 20_000),
            recursive = json.optBoolean("recursive", true),
            name = json.optString("name"),
            tokenBudget = json.optIntOrNull("token_budget"),
            bookScanDepth = json.optIntOrNull("book_scan_depth"),
            recursiveScanning = json.optBooleanOrNull("recursive_scanning"),
            extraFieldsRaw = json.optString("extra_fields_raw", "{}")
        )
    }
}

private fun JSONArray.stringList(): List<String> =
    (0 until length()).mapNotNull { index -> optString(index).takeIf(String::isNotEmpty) }

private fun JSONObject.optIntOrNull(key: String): Int? =
    if (!has(key) || isNull(key)) null else (opt(key) as? Number)?.toInt() ?: optString(key).trim().toIntOrNull()

private fun JSONObject.optBooleanOrNull(key: String): Boolean? =
    if (!has(key) || isNull(key)) null else when (val value = opt(key)) {
        is Boolean -> value
        is String -> value.toBooleanStrictOrNull()
        else -> null
    }

/** SillyTavern extensions.depth_prompt: an instruction injected at a fixed chat depth. */
data class DepthPrompt(
    val depth: Int = 4,
    val prompt: String = "",
    val role: String = "system"
)

/**
 * The {{char}} card. Definition fields (description/personality/…) are cleaned prose for the model;
 * greeting fields keep their raw HTML so the frontend can render them in the sandbox. V2/V3 metadata
 * is preserved for display and round-trip but never sent to the model. New fields default so legacy
 * stored cards stay compatible.
 */
data class CharacterCard(
    val name: String,
    val description: String,
    val personality: String,
    val scenario: String,
    val mesExample: String = "",
    val systemPrompt: String = "",
    val postHistory: String = "",
    val imported: Boolean = false,
    val worldBook: WorldBook = WorldBook(),
    val nickname: String = "",
    val creatorNotes: String = "",
    val tags: List<String> = emptyList(),
    val creator: String = "",
    val characterVersion: String = "",
    val source: List<String> = emptyList(),
    val creationDate: Long? = null,
    val modificationDate: Long? = null,
    val firstMes: String = "",
    val alternateGreetings: List<String> = emptyList(),
    val groupOnlyGreetings: List<String> = emptyList(),
    val depthPrompt: DepthPrompt? = null,
    val talkativeness: Double? = null,
    val extensionsRaw: String = "{}",
    /** Extra interchange fields (for example multilingual notes) carried across local edits. */
    val extraFieldsRaw: String = "{}"
) {
    /** Raw greetings in swipe order: first_mes then each alternate greeting. Blank entries dropped. */
    val greetings: List<String>
        get() = (listOf(firstMes) + alternateGreetings).filter { it.isNotBlank() }

    /** The name {{char}} resolves to: nickname wins over name when present (V3 rule). */
    val macroName: String
        get() = nickname.ifBlank { name }

    /**
     * True when the card carries frontend machinery (structural HTML in a greeting, regex scripts or
     * tavern_helper scripts). Such cards define their own output format, so the blanket "prose only,
     * no status bar" instruction is relaxed for them; the display regex + sandbox render the interface.
     */
    val hasFrontend: Boolean
        get() = greetings.any { FRONTEND_HTML.containsMatchIn(it) } || runCatching {
            val ext = JSONObject(extensionsRaw)
            (ext.optJSONArray("regex_scripts")?.length() ?: 0) > 0 ||
                (ext.optJSONObject("tavern_helper")?.optJSONArray("scripts")?.length() ?: 0) > 0
        }.getOrDefault(false)

    fun toJson(): String = JSONObject()
        .put("name", name)
        .put("description", description)
        .put("personality", personality)
        .put("scenario", scenario)
        .put("mes_example", mesExample)
        .put("system_prompt", systemPrompt)
        .put("post_history", postHistory)
        .put("imported", imported)
        .put("world_book", JSONObject(worldBook.toJson()))
        .put("nickname", nickname)
        .put("creator_notes", creatorNotes)
        .put("tags", JSONArray(tags))
        .put("creator", creator)
        .put("character_version", characterVersion)
        .put("source", JSONArray(source))
        .put("creation_date", creationDate ?: JSONObject.NULL)
        .put("modification_date", modificationDate ?: JSONObject.NULL)
        .put("first_mes", firstMes)
        .put("alternate_greetings", JSONArray(alternateGreetings))
        .put("group_only_greetings", JSONArray(groupOnlyGreetings))
        .put("depth_prompt", depthPrompt?.let {
            JSONObject().put("depth", it.depth).put("prompt", it.prompt).put("role", it.role)
        } ?: JSONObject.NULL)
        .put("talkativeness", talkativeness ?: JSONObject.NULL)
        .put("extensions_raw", extensionsRaw)
        .putOpt("extra_fields_raw", extraFieldsRaw.takeUnless { it == "{}" })
        .toString()

    companion object {
        fun parse(raw: String): CharacterCard =
            read(raw).also { require(it.name.isNotBlank() && it.description.isNotBlank()) { "角色卡缺少名字或描述" } }

        fun fromStored(raw: String): CharacterCard? =
            raw.takeIf { it.isNotBlank() }?.let { runCatching { read(it).also { card -> require(card.name.isNotBlank()) } }.getOrNull() }

        /** Decodes a stored card object without requiring a name (used by RP config round-trip). */
        fun decode(obj: JSONObject): CharacterCard = read(obj, preserveSpacing = true)

        private val FRONTEND_HTML = Regex("<(?:div|span|style|script|details|section|article|html|body|table|img|iframe)\\b", RegexOption.IGNORE_CASE)

        private fun read(raw: String): CharacterCard = read(JSONObject(extractJsonObject(raw)))

        private fun read(json: JSONObject, preserveSpacing: Boolean = false): CharacterCard {
            fun field(key: String) = json.optString(key).let { if (preserveSpacing) it else it.trim() }
            return CharacterCard(
                name = field("name"),
                description = field("description"),
                personality = field("personality"),
                scenario = field("scenario"),
                mesExample = field("mes_example"),
                systemPrompt = field("system_prompt"),
                postHistory = field("post_history"),
                imported = json.optBoolean("imported", false),
                worldBook = json.optJSONObject("world_book")?.let { obj ->
                    runCatching { WorldBook.fromJson(obj) }.getOrNull()
                } ?: WorldBook(),
                nickname = field("nickname"),
                creatorNotes = json.optString("creator_notes"),
                tags = json.optJSONArray("tags").stringList(),
                creator = field("creator"),
                characterVersion = field("character_version"),
                source = json.optJSONArray("source").stringList(),
                creationDate = json.optLongOrNull("creation_date"),
                modificationDate = json.optLongOrNull("modification_date"),
                firstMes = json.optString("first_mes"),
                alternateGreetings = json.optJSONArray("alternate_greetings")?.let { array ->
                    (0 until array.length()).mapNotNull { array.opt(it) as? String }
                }.orEmpty(),
                groupOnlyGreetings = json.optJSONArray("group_only_greetings").stringList(),
                depthPrompt = json.optJSONObject("depth_prompt")?.let {
                    DepthPrompt(
                        depth = it.optInt("depth", 4),
                        prompt = it.optString("prompt"),
                        role = it.optString("role").trim().ifBlank { "system" }
                    )
                },
                talkativeness = json.optDoubleOrNull("talkativeness"),
                extensionsRaw = json.optString("extensions_raw").ifBlank { "{}" },
                extraFieldsRaw = json.optString("extra_fields_raw", "{}")
            )
        }

        private fun JSONArray?.stringList(): List<String> =
            this?.let { array -> (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotEmpty) } }.orEmpty()

        private fun JSONObject.optLongOrNull(key: String): Long? =
            takeIf { has(key) && !isNull(key) }?.optLong(key)?.takeIf { it > 0 }

        private fun JSONObject.optDoubleOrNull(key: String): Double? =
            takeIf { has(key) && !isNull(key) }?.optDouble(key)?.takeIf { it.isFinite() }
    }
}

internal fun extractJsonObject(raw: String): String {
    val trimmed = raw.trim()
    val candidate = when {
        trimmed.startsWith("{") -> trimmed
        else -> Regex("```(?:json)?\\s*([\\s\\S]*?)```").find(trimmed)?.groupValues?.get(1) ?: trimmed
    }
    // Braces can appear inside prose or string values; accept the first balanced object
    // that is itself valid JSON, and fall back to first-'{'..last-'}' for model prose.
    for (obj in balancedObjects(candidate)) {
        runCatching { JSONObject(obj) }.onSuccess { return obj }
    }
    val start = candidate.indexOf('{')
    val end = candidate.lastIndexOf('}')
    if (start >= 0 && end > start) {
        val sliced = candidate.substring(start, end + 1)
        runCatching { JSONObject(sliced) }.onSuccess { return sliced }
    }
    throw IllegalArgumentException("模型没有返回可解析的设定")
}

/** Every balanced {...} segment in the source, scanned left to right. */
private fun balancedObjects(source: String): Sequence<String> = sequence {
    var depth = 0
    var inString = false
    var escaped = false
    var start = -1
    for (i in source.indices) {
        val ch = source[i]
        if (inString) {
            if (escaped) escaped = false
            else if (ch == '\\') escaped = true
            else if (ch == '"') inString = false
            continue
        }
        when (ch) {
            '"' -> inString = true
            '{' -> { if (depth == 0) start = i; depth++ }
            '}' -> {
                depth--
                if (depth == 0 && start >= 0) {
                    yield(source.substring(start, i + 1))
                    start = -1
                } else if (depth < 0) {
                    depth = 0
                }
            }
        }
    }
}
