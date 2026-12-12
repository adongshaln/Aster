package com.adong.adchat.data.rp

import com.adong.adchat.data.character.WorldBook
import com.adong.adchat.data.character.WorldBookEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class RpLorebooksTest {
    @Test
    fun parsesSillyTavernNativeLorebook() {
        val raw = """{"name":"大陆","entries":{"0":{"uid":0,"key":["王都"],"keysecondary":["夜"],"comment":"王都","content":"王都在北方","disable":false,"order":120,"position":4,"depth":2,"selectiveLogic":3,"constant":false},
            "1":{"uid":1,"key":["龙"],"comment":"龙","content":"龙已灭绝","disable":true,"order":100,"position":1}}}"""
        val book = RpLorebookStore.parseFile(raw, "x.json")
        assertEquals("大陆", book.name)
        val first = book.book.entries.first { it.comment == "王都" }
        assertEquals(listOf("夜"), first.secondaryKeys)
        assertEquals(4, first.position)
        assertEquals(2, first.depth)
        assertEquals(3, first.selectiveLogic)
        assertEquals(120, first.insertionOrder)
        assertFalse(book.book.entries.first { it.comment == "龙" }.enabled)
    }

    @Test
    fun fallsBackToOriginalDataNameWhenRootNameIsMissing() {
        val raw = """{"entries":{"0":{"uid":681118,"displayIndex":0,"key":[],"comment":"词条甲","content":"正文","constant":true,"disable":false,"position":4,"depth":3,"order":100}},"originalData":{"name":"XP大全蓝灯 Ver1.5","entries":[]}}"""
        val book = RpLorebookStore.parseFile(raw, "msf:12345")
        assertEquals("XP大全蓝灯 Ver1.5", book.name)
        assertEquals("XP大全蓝灯 Ver1.5", book.book.name)
        assertEquals(1, book.book.entries.size)
        assertTrue(book.book.entries.single().constant)
        assertEquals(4, book.book.entries.single().position)
        assertEquals(3, book.book.entries.single().depth)
    }

    @Test
    fun parsesCharacterBookFormat() {
        val raw = """{"name":"卡书","entries":[{"id":3,"keys":["猫"],"content":"猫会说话","enabled":true,"insertion_order":50}]}"""
        val book = RpLorebookStore.parseFile(raw, "card.json")
        assertEquals("猫会说话", book.book.entries.single().content)
    }

    @Test
    fun mergeRebasesLargeSixDigitRandomUidsWithoutCollisions() {
        val a = WorldBook(entries = listOf(
            WorldBookEntry(keys = listOf("a"), content = "A1", uid = 0),
            WorldBookEntry(keys = listOf("a2"), content = "A2", uid = 681_118),
            WorldBookEntry(keys = listOf("a3"), content = "A3", uid = 995_979)
        ))
        val b = WorldBook(entries = listOf(
            WorldBookEntry(keys = listOf("b"), content = "B1", uid = 0),
            WorldBookEntry(keys = listOf("b2"), content = "B2", uid = 581_118)
        ))
        val merged = RpLorebookStore.merge(listOf(a, b))
        assertEquals(5, merged.entries.size)
        assertEquals(5, merged.entries.map { it.uid }.distinct().size)
    }

    @Test
    fun chatGlobalsAreIsolatedFromRpGlobalsAndBatchToggleUpdatesAtomically() {
        val tempDir = Files.createTempDirectory("lorebook-store-test").toFile()
        try {
            val store = RpLorebookStore(tempDir)
            val saved = store.save(
                RpLorebook(
                    name = "蓝灯集",
                    book = WorldBook(
                        entries = listOf(
                            WorldBookEntry(keys = emptyList(), content = "一", constant = true, enabled = true, comment = "甲"),
                            WorldBookEntry(keys = emptyList(), content = "二", constant = true, enabled = true, comment = "乙")
                        )
                    )
                )
            )
            val revBefore = store.revision.value
            store.setGlobal(saved.id, true)
            assertTrue(saved.id in store.globalIds())
            assertFalse(saved.id in store.chatGlobalIds())

            store.setChatGlobal(saved.id, true)
            assertTrue(saved.id in store.chatGlobalIds())
            assertEquals(1, store.activeChatBooks(emptyList()).size)

            store.setChatPlacement("original_depth")
            assertEquals("original_depth", store.chatPlacement())

            val toggled = store.setEntriesEnabled(saved.id) { _, _ -> false }!!
            assertTrue(toggled.book.entries.none { it.enabled })
            assertTrue(store.revision.value > revBefore)

            store.delete(saved.id)
            assertTrue(store.globalIds().isEmpty())
            assertTrue(store.chatGlobalIds().isEmpty())
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
