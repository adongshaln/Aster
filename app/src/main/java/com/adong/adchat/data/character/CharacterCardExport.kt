package com.adong.adchat.data.character

import org.json.JSONArray
import org.json.JSONObject

/**
 * Character Card V3 interchange. Only the card enters this writer: no local library id, model,
 * persona, conversation, active swipe, script permissions or private variables are serialized.
 * The caller supplies the synchronized *raw* card, never rendered prose.
 */
internal object CharacterCardExport {
    fun toJson(card: CharacterCard): String {
        val data = JSONObject(card.extraFieldsRaw)
            .put("name", card.name)
            .put("nickname", card.nickname)
            .put("description", card.description)
            .put("personality", card.personality)
            .put("scenario", card.scenario)
            .put("first_mes", card.firstMes)
            .put("alternate_greetings", JSONArray(card.alternateGreetings))
            .put("group_only_greetings", JSONArray(card.groupOnlyGreetings))
            .put("mes_example", card.mesExample)
            .put("system_prompt", card.systemPrompt)
            .put("post_history_instructions", card.postHistory)
            .put("creator", card.creator)
            .put("creator_notes", card.creatorNotes)
            .put("character_version", card.characterVersion)
            .put("tags", JSONArray(card.tags))
            .put("source", JSONArray(card.source))
            .putOpt("creation_date", card.creationDate)
            .putOpt("modification_date", card.modificationDate)

        val extensions = JSONObject(card.extensionsRaw)
        val depth = card.depthPrompt
        if (depth == null) extensions.remove("depth_prompt")
        else {
            val obj = extensions.optJSONObject("depth_prompt") ?: JSONObject()
            extensions.put("depth_prompt", obj.put("depth", depth.depth).put("role", depth.role).put("prompt", depth.prompt))
        }
        extensions.putOpt("talkativeness", card.talkativeness)
        data.put("extensions", extensions)
        if (card.worldBook != WorldBook()) data.put("character_book", book(card.worldBook))

        return JSONObject().put("spec", "chara_card_v3").put("spec_version", "3.0")
            .put("data", data).toString().also {
                require(it.toByteArray(Charsets.UTF_8).size <= CharacterCardFile.MAX_BYTES) { "导出文件超过 32 MB，无法重新导入" }
            }
    }

    private fun book(book: WorldBook): JSONObject = JSONObject(book.extraFieldsRaw).apply {
        put("name", book.name)
        if (!has("extensions")) put("extensions", JSONObject())
        putOpt("scan_depth", book.bookScanDepth)
        putOpt("token_budget", book.tokenBudget)
        putOpt("recursive_scanning", book.recursiveScanning)
        put("entries", JSONArray(book.entries.mapIndexed(::entry)))
    }

    private fun entry(index: Int, entry: WorldBookEntry): JSONObject = with(entry) {
        val ext = JSONObject(extensionsRaw)
        // Local serialization flattens the Tavern fields for scanning. Restore their wire location
        // while retaining provider-specific keys and avoiding extra default-valued extensions.
        fun update(key: String, value: Any?, default: Any? = null) {
            if (ext.has(key) || value != default) ext.put(key, value)
        }
        update("position", position, if (beforeChar) 0 else 1)
        update("depth", depth, 4)
        update("role", role, 0)
        update("probability", probability, 100)
        update(if (ext.has("use_probability")) "use_probability" else "useProbability", useProbability, true)
        update("group", group, "")
        update("group_override", groupOverride, false)
        update("group_weight", groupWeight, 100)
        update("use_group_scoring", useGroupScoring)
        update("sticky", sticky)
        update("cooldown", cooldown)
        update("delay", delay)
        update("scan_depth", scanDepth)
        update("match_whole_words", matchWholeWords)
        update("case_sensitive", caseSensitiveOverride)
        update("exclude_recursion", excludeRecursion, false)
        update("prevent_recursion", preventRecursion, false)
        update("delay_until_recursion", delayUntilRecursion, 0)
        update("ignore_budget", ignoreBudget, false)
        update("match_persona_description", matchPersonaDescription, false)
        update("match_character_description", matchCharacterDescription, false)
        update("match_character_personality", matchCharacterPersonality, false)
        update("match_character_depth_prompt", matchCharacterDepthPrompt, false)
        update("match_scenario", matchScenario, false)
        update("match_creator_notes", matchCreatorNotes, false)
        update("outlet_name", outletName, "")
        if (triggers.isNotEmpty() || ext.has("triggers")) ext.put("triggers", JSONArray(triggers))
        update(if (ext.has("selective_logic")) "selective_logic" else "selectiveLogic", selectiveLogic, 0)
        update("automation_id", automationId, "")
        JSONObject(extraFieldsRaw).apply {
            put("id", uid.takeIf { it >= 0 } ?: index)
            put("name", entryName)
            put("keys", JSONArray(entry.keys))
            put("secondary_keys", JSONArray(secondaryKeys))
            put("content", content)
            put("comment", comment)
            put("constant", constant)
            put("enabled", enabled)
            put("selective", selective)
            put("insertion_order", insertionOrder)
            put("priority", priority)
            put("position", if (beforeChar) "before_char" else "after_char")
            if (caseSensitiveOverride != null || caseSensitive) put("case_sensitive", caseSensitive)
            if (!has("use_regex")) put("use_regex", false)
            put("extensions", ext)
        }
    }
}
