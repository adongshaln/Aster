package com.adong.adchat.data.rp

import com.adong.adchat.data.character.WorldBook
import com.adong.adchat.data.character.WorldBookEntry
import com.adong.adchat.ui.rp.RpEntryFields
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RpWorldEditingTest {
    @get:Rule val folder = TemporaryFolder()
    private val original = WorldBookEntry(
        keys = listOf("/船舶{1,3}/", "潮汐"), content = "天气", uid = 183,
        secondaryKeys = listOf("夜里"), entryName = "旧港", group = "port",
        sticky = 3, probability = 57, extensionsRaw = """{"custom":"{{char}}"}""",
        position = 7, outletName = "city", role = 1
    )

    @Test fun savingAFieldKeepsSourceMetadataAndRegex() {
        val fields = RpEntryFields(original)
        assertEquals(original, fields.applyTo(original))
        assertEquals(original.copy(content = "新天气", entryName = "新港"),
            fields.copy(title = "新港", content = "新天气").applyTo(original))
        assertEquals(original.keys, fields.copy(constant = true).applyTo(original).keys)
    }

    @Test fun invalidNewEntriesAreRejectedAndKeysAreLineBased() {
        val fields = RpEntryFields(content = "今晚有雾")
        assertThrows(IllegalArgumentException::class.java) { fields.applyTo(null) }
        assertThrows(IllegalArgumentException::class.java) { fields.copy(constant = true, content = " ").applyTo(null) }
        assertThrows(IllegalStateException::class.java) {
            fields.copy(constant = true, position = 4, depth = "-1").applyTo(null)
        }
        val entry = fields.copy(keys = " 夜里\n雾\n夜里", position = 0).applyTo(null)
        assertEquals(listOf("夜里", "雾"), entry.keys)
        assertTrue(entry.beforeChar)
    }

    @Test fun createAppendEditAndDeletePersistWithoutReusingTheWrongRow() {
        val store = RpLorebookStore(folder.root)
        val created = store.createBook("  港口  ", original)
        assertEquals("港口", created.name)
        assertEquals(RpLorebookSource.Created, created.source)
        assertTrue(store.globalIds().isEmpty())
        val first = created.book.entries.single()
        assertEquals(0, first.uid)
        val second = store.editEntry(created.id, null, null, original.copy(content = "乙")).book.entries.last()
        assertEquals(1, second.uid)
        store.editEntry(created.id, 0, first, null)
        assertThrows(IllegalStateException::class.java) { store.editEntry(created.id, 0, first, null) }
        store.editEntry(created.id, 0, second, second.copy(uid = 42, content = "新内容"))
        val reopened = requireNotNull(RpLorebookStore(folder.root).get(created.id))
        assertEquals(second.copy(content = "新内容"), reopened.book.entries.single())
    }

    @Test fun cardLibraryEditsAndEntryTogglesSurviveOpeningAnotherChatWithTheSameCard() {
        val store = RpLorebookStore(folder.root)
        val session = RpSession(config = RpConfig(card = RpConfig().card.copy(name = "守塔人")))
        val raw = WorldBook(entries = listOf(original))
        val id = requireNotNull(store.saveCardBook(session.cardKey, "守塔人", raw))
        val changed = original.copy(content = "修订")
        store.editEntry(id, 0, original, changed)
        val reopened = RpLorebookStore(folder.root)
        assertEquals(id, reopened.saveCardBook(session.cardKey, "守塔人", raw))
        assertEquals(changed, reopened.activeBooks(session).single().entries.single())
        reopened.setEntriesEnabled(id) { _, _ -> false }
        reopened.saveCardBook(session.cardKey, "守塔人", raw)
        assertFalse(reopened.activeBooks(session).single().entries.single().enabled)
        assertEquals("天气", raw.entries.single().content)
    }
}
