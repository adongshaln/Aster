package com.adong.adchat.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatMessageIdsTest {
    @Test fun nextProducesStrictlyMonotonicUniqueIdsInTightLoop() {
        val count = 5_000
        val generated = LongArray(count) { ChatMessageIds.next() }
        for (i in 1 until count) {
            assertTrue(
                "Expected strictly increasing ids at index $i: ${generated[i - 1]} < ${generated[i]}",
                generated[i] > generated[i - 1]
            )
        }
        assertEquals(count, generated.toSet().size)
    }

    @Test fun observeAdvancesWatermarkAboveLoadedIds() {
        val loadedFromDisk = ChatMessageIds.next() + 1_000_000_000L
        ChatMessageIds.observe(loadedFromDisk)
        val afterObserve = ChatMessageIds.next()
        assertTrue("Expected $afterObserve > $loadedFromDisk", afterObserve > loadedFromDisk)
        val next = ChatMessageIds.next()
        assertTrue("Expected $next > $afterObserve", next > afterObserve)
    }

    @Test fun defaultChatMessageIdsNeverCollideAcrossRapidCreations() {
        val messages = List(256) { index ->
            ChatMessage(role = if (index % 2 == 0) "user" else "assistant", content = "msg-$index")
        }
        assertEquals(messages.size, messages.map { it.id }.toSet().size)
    }
}
