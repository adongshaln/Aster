package com.adong.adchat.data.rp

import com.adong.adchat.data.character.WorldBook
import com.adong.adchat.data.character.WorldBookEntry
import com.adong.adchat.data.rp.prompt.RpBudgetExceeded
import com.adong.adchat.data.rp.prompt.RpPromptEngine
import com.adong.adchat.data.rp.prompt.RpPromptOptions
import com.adong.adchat.data.rp.prompt.RpPromptStats
import com.adong.adchat.ui.rp.RpPendingInput
import org.junit.Assert.*
import org.junit.Test

class RpContextTest {
    private val card = RpConfig().card.copy(name = "守塔人")
    private val request = RpPromptRequest(
        card = card, persona = RpPersonaContext(name = "访客"),
        messages = listOf(RpPromptMessage(1, "assistant", "起风了"), RpPromptMessage(2, "user", "港口在哪")),
        inputBudgetTokens = 2500
    )

    @Test fun aLongLastInputMustNotDisappearBehindAnInjectedInstruction() {
        val huge = request.copy(
            messages = request.messages.dropLast(1) + RpPromptMessage(2, "user", "长".repeat(3000)),
            authorsNote = RpAuthorsNote("深夜", depth = 0)
        )
        assertThrows(RpBudgetExceeded::class.java) { RpPromptEngine.build(huge) }
        assertThrows(RpBudgetExceeded::class.java) {
            RpPromptEngine.build(request, RpPromptOptions(requestOverhead = 2500))
        }
    }

    @Test fun sameAssemblyReportsActualWorldHitsHistoryAndNote() {
        val entries = listOf(
            WorldBookEntry(keys = listOf("港口"), content = "一直往北", comment = "旧港", insertionOrder = 101),
            WorldBookEntry(keys = emptyList(), content = "长".repeat(300), constant = true)
        )
        var calls = 0
        lateinit var stats: RpPromptStats
        val result = RpPromptEngine.build(
            request.copy(
                worldBook = WorldBook(entries = entries), memorySummary = "大雾", coveredUntilId = 1,
                authorsNote = RpAuthorsNote("深夜", depth = 0)
            ),
            RpPromptOptions(worldBudgetTokens = 100, onContext = { stats = it; calls++ })
        )
        assertEquals(1, calls)
        assertEquals(result.activatedWorldEntries, stats.activatedEntries)
        assertEquals(listOf("旧港"), stats.activatedEntries)
        assertEquals(1, stats.skippedEntries)
        assertEquals(1, stats.keptMessages)
        assertEquals(1, stats.summarizedMessages)
        assertEquals(0, stats.omittedMessages)
        assertTrue(stats.includedSummary)
        assertTrue(stats.includedNote)
        assertTrue(result.messages.any { it.content.contains("深夜") })
        assertEquals("守塔人", stats.character)
        assertEquals("访客", stats.persona)
    }

    @Test fun aPrunedHistoryReportsWhatRemainsAndIgnoresInactiveNotes() {
        val chat = listOf(RpPromptMessage(9, "assistant", "旧".repeat(3000))) + request.messages
        lateinit var stats: RpPromptStats
        val built = RpPromptEngine.build(
            request.copy(messages = chat, authorsNote = RpAuthorsNote("不触发", interval = 0)),
            RpPromptOptions(onContext = { stats = it })
        )
        assertEquals(1, built.omittedMessages)
        assertEquals(1, stats.omittedMessages)
        assertEquals(2, stats.keptMessages)
        assertFalse(stats.includedNote)
        assertEquals("港口在哪", built.messages.last().content)
    }

    @Test fun rejectedDraftRestoresRawTextAndPreservesNewerInputWithoutDuplicatingAMessage() {
        val before = RpSession()
        val current = RpChatOps.append(before, "user", "正则处理后的内容")
        val raw = "  原样草稿\n"
        val pending = RpPendingInput(before, raw)
        val restored = requireNotNull(pending.restore(current, current, ""))
        assertEquals(raw, restored.second)
        assertTrue(restored.first.messages.isEmpty())
        assertFalse(restored.first.tainted)
        assertEquals(raw + "\n新内容", pending.restore(current, current, "新内容")?.second)
        assertNull(pending.restore(current.copy(id = "other"), current, ""))
        assertNull(pending.restore(RpChatOps.append(current, "assistant", "回复"), current, ""))
    }
}
