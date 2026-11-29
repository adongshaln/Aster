package com.adong.adchat.ui.screens

import com.adong.adchat.data.ChatMessage
import com.adong.adchat.island.ACTION_OPEN_MEDIA_HISTORY
import com.adong.adchat.island.EXTRA_MEDIA_HISTORY_ID
import com.adong.adchat.island.EXTRA_MEDIA_LOCAL_PATH
import com.adong.adchat.island.IslandService
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatClawdIntegrationTest {

    @Test
    fun resolveChatClawdOutcomeMapsAllTerminalStates() {
        assertEquals("done", resolveChatClawdOutcome(isChatLoading = true, lastMessage = null))
        assertEquals(
            "done",
            resolveChatClawdOutcome(
                isChatLoading = false,
                lastMessage = ChatMessage(role = "assistant", content = "回答完成")
            )
        )
        assertEquals(
            "error",
            resolveChatClawdOutcome(
                isChatLoading = false,
                lastMessage = ChatMessage(role = "assistant", content = "失败", isError = true)
            )
        )
        assertEquals(
            "stopped",
            resolveChatClawdOutcome(
                isChatLoading = false,
                lastMessage = ChatMessage(role = "assistant", content = "半截内容", isStopped = true)
            )
        )
        assertEquals(
            "stopped",
            resolveChatClawdOutcome(
                isChatLoading = false,
                lastMessage = ChatMessage(role = "assistant", content = "断流内容", isInterrupted = true)
            )
        )
        assertEquals(
            "stopped",
            resolveChatClawdOutcome(
                isChatLoading = false,
                lastMessage = ChatMessage(role = "user", content = "空回复被移除后的用户消息")
            )
        )
    }

    @Test
    fun islandMediaHistoryIntentConstantsStayAlignedAcrossModules() {
        assertEquals(ACTION_OPEN_MEDIA_HISTORY, IslandService.ACTION_OPEN_MEDIA_HISTORY)
        assertEquals(EXTRA_MEDIA_HISTORY_ID, IslandService.EXTRA_MEDIA_HISTORY_ID)
        assertEquals(EXTRA_MEDIA_LOCAL_PATH, IslandService.EXTRA_MEDIA_LOCAL_PATH)
    }
}
