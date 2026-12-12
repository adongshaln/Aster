package com.adong.adchat.data.rp

import com.adong.adchat.data.character.CharacterCard
import com.adong.adchat.data.character.CharacterCardFile
import com.adong.adchat.data.character.DepthPrompt
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RpCardLibraryTest {
    @get:Rule val folder = TemporaryFolder()

    private val library: RpCardLibrary get() = RpCardLibrary(folder.root)
    private val card = CharacterCard(
        name = "月见", nickname = "小月", creator = "作者", tags = listOf("雨夜", "日常"),
        description = "  开篇\n\n{{char}} 在等 {{user}}。  \n", scenario = "", personality = ""
    )
    private val config = RpConfig(card = card, presetId = "private-preset", userPersona = "private-persona")
        .withGreetings(listOf("{{user}}，你好。", "<i>{{char}}</i>"), 1)

    @Test fun separateCardsCanShareANameAndCopiesAreIndependent() {
        val first = library.save(config)
        val other = library.save(config)
        val copy = library.save(first, asCopy = true)
        assertEquals(3, listOf(first, other, copy).map { it.cardId }.distinct().size)
        assertNotEquals(RpSession(config = first).cardKey, RpSession(config = other).cardKey)
        val id = requireNotNull(first.cardId)
        val originalStory = RpSession(config = first)
        val renamed = library.save(first.copy(card = first.card.copy(name = "新名字", creator = "新署名")))
        assertEquals(id, renamed.cardId)
        assertEquals(originalStory.cardKey, RpSession(config = renamed).cardKey)
        assertEquals(first.card.name, originalStory.config.card.name)
        assertEquals(renamed, library.load(id))
        val row = library.list().single { it.id == id }
        assertEquals("新名字", row.name)
        assertEquals("小月", row.nickname)
        assertEquals("新署名", row.creator)
        assertEquals(2, row.openingCount)
        assertEquals(card.tags, row.tags)
        assertTrue(library.remove(id))
        assertFalse(library.remove(id))
        assertNull(library.load(id))
        assertEquals(2, library.list().size)
        assertEquals(first.card.name, library.load(requireNotNull(copy.cardId))?.card?.name)
        assertEquals(first, RpSession.fromJson(originalStory.toJson()).config)
    }

    @Test fun draftRecoveryRetainsWhitespaceAndEmptySlotsButNoSessionBindings() {
        val value = config.copy(card = card.copy(name = "  ", mesExample = "  <START>\n{{char}}: hi  \n"))
            .withGreetings(listOf("", "准备中", "", "  "), 2)
        val expected = value.copy(presetId = null, userPersona = "")
        library.saveDraft("session-../a", value)
        library.saveDraft("session-.._a", config)
        library.saveDraft("new", config)
        library.saveDraft("card-x", config)
        assertEquals(expected, library.loadDraft("session-../a"))
        assertEquals(config.card.name, library.loadDraft("session-.._a")?.card?.name)
        assertTrue(library.list().isEmpty())
        library.clearDraft("new")
        library.clearDraft("new")
        assertNull(library.loadDraft("new"))
        assertNotNull(library.loadDraft("card-x"))
        assertNotNull(value.cardValidationError())
        assertThrows(IllegalArgumentException::class.java) { library.save(value) }
        assertThrows(IllegalArgumentException::class.java) { library.exportJson(value) }
        folder.root.walkTopDown().filter(File::isFile).forEach { file ->
            assertFalse(file.readText().contains("private-"))
            assertEquals("card-drafts", file.parentFile?.name)
        }
    }

    @Test fun rejectsNonLibraryPathsAndIgnoresDamagedRows() {
        val saved = library.save(config)
        val file = folder.newFile("untouched.jsonl").apply { writeText("existing") }
        File(folder.root, "cards/00000000-0000-0000-0000-000000000000.jsonl").writeText("missing header")
        assertNull(library.load("../untouched"))
        assertFalse(library.remove("../untouched"))
        assertThrows(IllegalArgumentException::class.java) { library.save(config.copy(cardId = "../untouched")) }
        assertEquals("existing", file.readText())
        assertEquals(saved.cardId, library.list().single().id)
        assertEquals(saved, library.load(requireNotNull(saved.cardId)))
    }

    @Test fun editorAllowsUnnamedImportsButCannotPublishBeforeCompletingName() {
        val bytes = ("\ufeff  " + """{"data":{"name":null,"description":"{{char}} 要开一家书店。"}}""").toByteArray()
        assertThrows(IllegalArgumentException::class.java) { CharacterCardFile.parse(bytes) }
        val draft = RpConfig.fromImported(CharacterCardFile.parseForEditing(bytes))
        assertEquals("", draft.card.name)
        assertNotNull(draft.cardValidationError())
        val fixed = draft.copy(card = draft.card.copy(name = "莉"))
        val stored = library.save(fixed)
        assertEquals("{{char}} 要开一家书店。", stored.card.description)
        assertNull(fixed.cardValidationError())
        assertNotNull(RpConfig(card = card.copy(description = "")).cardValidationError())
    }

    @Test fun editingImportRetainsRawHtmlMacrosExtensionsWorldBookAndAuthorFields() {
        val imported = CharacterCardFile.parseForEditing(
            """{"spec":"chara_card_v3","spec_version":"3.0","data":{
                "name":"月见","description":"  {{char}}  \n","nickname":"小月",
                "first_mes":"<div>{{char}}：{{user}}</div>","alternate_greetings":["{{user}}，下雨了"],
                "group_only_greetings":["群聊"],"mes_example":"<START>\n{{user}}: 嗨",
                "system_prompt":"{{original}}","post_history_instructions":"保持 {{char}} 的语气",
                "creator_notes_multilingual":{"en":"Notes"},"creator_notes":"原备注",
                "extensions":{"unknown":{"keep":true},"regex_scripts":[{"id":"demo"}],
                   "depth_prompt":{"prompt":"{{char}} 在看雨","depth":2,"role":"system","extra":7}},
                "card_id":"00000000-0000-0000-0000-000000000000","preset_id":"private-preset",
                "character_book":{"name":"雨城","extensions":{"color":"red"},"entries":[
                  {"id":9,"keys":["雨伞"],"content":"{{char}} 带伞","use_regex":true,
                   "extensions":{"position":4,"depth":2,"sticky":3,"custom":["hi"]}}]}
            }}""".toByteArray()
        )
        val raw = RpConfig.fromImported(imported, userPersona = "private-persona", presetId = "private-preset")
        assertNull(raw.cardId)
        assertEquals("<div>{{char}}：{{user}}</div>", raw.opening)
        val changed = raw.copy(card = raw.card.copy(depthPrompt = DepthPrompt(6, "新提示 {{char}}", "assistant")))
            .withGreetings(raw.greetings + "第三条", 1)
        val saved = library.save(changed)
        assertEquals("", saved.userPersona)
        assertNull(saved.presetId)
        val stored = requireNotNull(library.load(requireNotNull(saved.cardId)))
        val encoded = library.exportJson(stored)
        assertFalse(encoded.contains("private-"))
        assertFalse(encoded.contains("card_id"))
        assertFalse(encoded.contains(requireNotNull(saved.cardId)))
        val json = JSONObject(encoded)
        assertEquals("chara_card_v3", json.getString("spec"))
        val data = json.getJSONObject("data")
        assertEquals("Notes", data.getJSONObject("creator_notes_multilingual").getString("en"))
        assertEquals("原备注", data.getString("creator_notes"))
        assertEquals("保持 {{char}} 的语气", data.getString("post_history_instructions"))
        assertEquals("第三条", data.getJSONArray("alternate_greetings").getString(1))
        val ext = data.getJSONObject("extensions")
        assertTrue(ext.getJSONObject("unknown").getBoolean("keep"))
        assertEquals(1, ext.getJSONArray("regex_scripts").length())
        assertEquals(7, ext.getJSONObject("depth_prompt").getInt("extra"))
        val book = data.getJSONObject("character_book")
        assertEquals("red", book.getJSONObject("extensions").getString("color"))
        val entry = book.getJSONArray("entries").getJSONObject(0)
        assertTrue(entry.getBoolean("use_regex"))
        assertEquals("hi", entry.getJSONObject("extensions").getJSONArray("custom").getString(0))
        val roundTrip = RpConfig.fromImported(CharacterCardFile.parse(encoded.toByteArray()))
        assertEquals(changed.card.description, roundTrip.card.description)
        assertEquals(changed.card.depthPrompt, roundTrip.card.depthPrompt)
        assertEquals(changed.card.mesExample, roundTrip.card.mesExample)
        assertEquals(listOf("群聊"), roundTrip.card.groupOnlyGreetings)
        assertEquals(changed.greetings, roundTrip.greetings)
        assertEquals("{{char}} 带伞", roundTrip.card.worldBook.entries.single().content)
        assertEquals(3, roundTrip.card.worldBook.entries.single().sticky)
        assertEquals(4, roundTrip.card.worldBook.entries.single().position)
        assertNull(roundTrip.cardId)
    }
}
