package com.adong.adchat.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingTextTest {
    @Test fun initialMountReconnectAndCompletionShowTheEntireSnapshot() {
        val old = "已经收到的一段话"
        val newer = old + "，还有最后几句话。"
        assertEquals(old, nextStreamingText(null, old, true, true, 3))
        assertEquals(newer, nextStreamingText(old, newer, false, true, 3))
        assertEquals(newer, nextStreamingText(old, newer, true, false, 3))
        assertEquals("已替换正文", nextStreamingText(old, "已替换正文", true, true, 3))
        val long = old.repeat(1200)
        assertEquals(long, nextStreamingText(old, long, true, true, 3))
        assertEquals(long + newer, nextStreamingText(long, long + newer, true, true, 3))
    }

    @Test fun shortDeltaRevealsOnlyNewTextWithinThreeUpdatesWithoutSplittingSurrogates() {
        val original = "用户已读"
        val full = original + "🌙✨🍎🍊🌿🤝"
        var shown = original
        for (steps in 3 downTo 1) {
            val next = nextStreamingText(shown, full, true, true, steps)
            assertTrue(next.startsWith(shown))
            assertTrue(next.length > shown.length)
            assertTrue(!Character.isHighSurrogate(next.last()))
            if (steps > 1) assertTrue(next.length < full.length)
            shown = next
        }
        assertEquals(full, shown)
    }
}
