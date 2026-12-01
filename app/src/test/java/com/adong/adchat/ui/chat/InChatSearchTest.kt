package com.adong.adchat.ui.chat

import com.adong.adchat.data.ChatMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InChatSearchTest {
    @Test fun matchesIgnoringCaseOncePerMessageInConversationOrder() {
        val messages = listOf(
            ChatMessage(id = 1, role = "user", content = "Aster aster"),
            ChatMessage(id = 2, role = "assistant", content = "Other text"),
            ChatMessage(id = 3, role = "assistant", content = "ASTER", reasoning = "Aster")
        )

        assertEquals(listOf(InChatSearchMatch(0, 1), InChatSearchMatch(2, 3)), findInChatMatches(messages, " aStEr "))
    }

    @Test fun matchesAcrossCurrentAndLegacyNameMarksWithoutMatchingTheTags() {
        val messages = listOf(
            ChatMessage(id = 1, role = "user", content = "请问<n>林晚</n>到了吗"),
            ChatMessage(id = 2, role = "assistant", content = "请问*+-林晚*+-到了吗")
        )

        assertEquals(listOf(InChatSearchMatch(0, 1), InChatSearchMatch(1, 2)), findInChatMatches(messages, "问林晚到"))
        assertTrue(findInChatMatches(messages, "<n>").isEmpty())
        assertTrue(findInChatMatches(messages, "*+-").isEmpty())
    }

    @Test fun skipsContinuationAndFindsCleanedReasoning() {
        val messages = listOf(
            ChatMessage(id = 1, role = "user", content = "检查路线", reasoning = "核对路线", isContinuation = true),
            ChatMessage(id = 2, role = "assistant", content = "已确认", reasoning = "核对<n>路线</n>方向")
        )

        assertEquals(listOf(InChatSearchMatch(1, 2, "思考 · 核对路线方向")), findInChatMatches(messages, "核对路线"))
        assertTrue(findInChatMatches(messages, "").isEmpty())
        assertTrue(findInChatMatches(messages, " \t\n").isEmpty())
    }

    @Test fun navigationWrapsInBothDirections() {
        assertEquals(2, stepInChatMatchIndex(0, 3, -1))
        assertEquals(0, stepInChatMatchIndex(2, 3, 1))
        assertEquals(1, stepInChatMatchIndex(0, 3, 1))
        assertEquals(0, stepInChatMatchIndex(0, 1, -1))
        assertEquals(0, stepInChatMatchIndex(-1, 3, 1))
        assertEquals(2, stepInChatMatchIndex(-1, 3, -1))
        assertEquals(-1, stepInChatMatchIndex(0, 0, 1))
    }
}
