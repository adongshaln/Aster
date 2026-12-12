package com.adong.adchat.island

import com.adong.adchat.data.ChatImageAttachment
import com.adong.adchat.data.ChatMessage
import org.junit.Assert.*
import org.junit.Test

class IslandChatHandoffTest {
    @Test fun preservesTurnsAndOmitsImageAndReasoning() {
        val source = listOf(
            ChatMessage(role = "user", content = "说明选区", attachments = listOf(
                ChatImageAttachment(uri = "memory://crop", name = "选区", mimeType = "image/png", bytes = byteArrayOf(1, 2))
            )),
            ChatMessage(role = "assistant", content = "第一轮回答", reasoning = "不应转入")
        )
        val item = IslandChatHandoff.screen("继续", "第二轮回答", source)
        assertEquals("继续", item.source)
        assertEquals("第二轮回答", item.result)
        assertEquals(listOf("user", "assistant"), item.history.map { it.role })
        assertEquals(listOf("说明选区", "第一轮回答"), item.history.map { it.content })
        assertTrue(item.history.all { it.attachments.isEmpty() && it.reasoning.isEmpty() })
    }

    @Test fun restrictsHistoryLengthAndRemovesNonChatRoles() {
        val source = (1..10).map { ChatMessage(role = if (it % 2 == 1) "user" else "assistant", content = "消息$it") }
        val item = IslandChatHandoff.screen("", "文字", source)
        assertEquals("屏幕选区问答", item.source)
        assertEquals((3..10).map { "消息$it" }, item.history.map { it.content })
        val filtered = IslandChatHandoff.screen("问", "答", listOf(
            ChatMessage(role = "system", content = "内部规则"),
            ChatMessage(role = "tool", content = "工具返回"),
            ChatMessage(role = "assistant", content = "   ")
        ))
        assertTrue(filtered.history.isEmpty())
    }

    @Test fun readsDoNotConsumePendingTransferAndFinishPreventsReplay() {
        val item = IslandChatHandoff("原文", "译文", "翻译")
        assertTrue(IslandChatTransfers.offer(item))
        try {
            assertNull(IslandChatTransfers.find("invalid-token"))
            assertEquals(item, IslandChatTransfers.find(item.token))
            assertEquals(item, IslandChatTransfers.find(item.token))
        } finally {
            IslandChatTransfers.finish(item.token)
        }
        assertNull(IslandChatTransfers.find(item.token))
    }
}
