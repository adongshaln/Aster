package com.adong.adchat.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PromptLibraryTest {
    private val prompt = PromptTemplate("fixture", "摘要", "提炼 {{ 要求 }}：{{原文}}，再检查{{要求}}。")

    @Test fun duplicateFieldsResolveOnceAndInsertedValuesAreLiteral() {
        assertEquals(listOf("要求", "原文"), prompt.fields)
        assertEquals("提炼 一句话：{{要求}}，再检查一句话。",
            prompt.render(mapOf("要求" to "一句话", "原文" to "{{要求}}")))
        assertTrue(prompt.render(emptyMap()).contains("{{原文}}"))
        assertEquals("保留 {{}}", PromptTemplate(body = "保留 {{}}").render(emptyMap()))
    }

    @Test fun draftIsOnlyReplacedWhenItWasActuallyWrappedAndDidNotChange() {
        assertEquals("修改后", promptDraft("初稿", "修改后", "初稿"))
        assertEquals("新到的内容\n\n修改后", promptDraft("新到的内容", "修改后", "初稿"))
        assertEquals("已有\n\n模板", promptDraft("已有", "模板", null))
        assertEquals("模板", promptDraft("", "模板", null))
    }

    @Test fun collectionRoundTripIncludesUserTemplatesAndFavoritesOnly() {
        val data = PromptCollection().put(prompt).pin("minutes").pin("fixture")
        val raw = PromptLibrary.encode(data)
        val restored = PromptLibrary.decode(JSONObject(raw.toString()))
        assertEquals(data, restored)
        assertEquals(listOf("fixture", "minutes"), restored.filtered("").take(2).map { it.id })
        assertEquals(prompt, restored.filtered("摘要").single())
        assertFalse(restored.remove(prompt.id).pinned.contains(prompt.id))
        assertEquals(1, raw.getJSONArray("items").length())
        assertThrows(IllegalArgumentException::class.java) { PromptLibrary.decode(raw.put("version", 20)) }
    }

    @Test fun valuesAndExpansionHaveLimitsEvenWhenVariablesRepeat() {
        starterPrompts.forEach { it.validate() }
        assertThrows(IllegalArgumentException::class.java) { prompt.copy(body = " ".repeat(32)).validate() }
        assertThrows(IllegalArgumentException::class.java) { prompt.copy(body = (1..9).joinToString { "{{$it}}" }).validate() }
        assertThrows(IllegalArgumentException::class.java) { prompt.render(mapOf("要求" to "长".repeat(40_000))) }
        assertThrows(IllegalArgumentException::class.java) { PromptCollection().put(starterPrompts.first()) }
        assertThrows(IllegalArgumentException::class.java) { PromptCollection().put(prompt.copy(id = "idea")) }
    }
}
