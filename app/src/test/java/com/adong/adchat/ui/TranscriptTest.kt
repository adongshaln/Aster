package com.adong.adchat.ui

import com.adong.adchat.data.ChatCitation
import com.adong.adchat.data.ChatMessage
import com.adong.adchat.data.rp.*
import org.junit.Assert.*
import org.junit.Test

class TranscriptTest {
    @Test fun safeDefaultsExcludePrivateDataAndPartialTurnsStayInOrder() {
        val items = Transcript.chat("标题 / <n>海岛</n>", listOf(
            ChatMessage(role = "user", content = "之前的问题"),
            ChatMessage(role = "assistant", content = "<think>内部说明</think>收到"),
            ChatMessage(role = "user", content = "现在的问题"),
            ChatMessage(role = "assistant", content = "先去<n>新港</n>。", reasoning = "思考草稿", model = "internal-model",
                citations = listOf(ChatCitation("链接", "https://example.org"))),
            ChatMessage(role = "user", content = "代发指令", isContinuation = true),
            ChatMessage(role = "assistant", content = "内部错误", isError = true),
            ChatMessage(role = "assistant", content = "未生成完", isStreaming = true)
        ))
        val file = items.file(TranscriptOptions())
        assertEquals("标题_海岛.md", file.name)
        listOf("内部说明", "思考草稿", "internal-model", "https://", "代发指令", "内部错误", "未生成完")
            .forEach { assertFalse(file.content, it in file.content) }
        assertEquals(listOf("现在的问题", "先去新港。"), items.latestTurn.map { it.text })
        val full = items.file(TranscriptOptions(markdown = false, reasoning = true, references = true, models = true))
        assertEquals("text/plain", full.mimeType)
        assertTrue(full.content.contains("https://example.org"))
        assertTrue(full.content.contains("思考草稿"))
        assertTrue(full.content.contains("internal-model"))
    }

    @Test fun storyTranscriptsExcludeHiddenSwipesCodeAndPrivateNotes() {
        val session = RpSession(title = "雨停以后", messages = listOf(
            RpMessage(role = "assistant", name = "雨", swipes = listOf(RpSwipe("另一候选"),
                RpSwipe("<think>隐私说明</think><n>小雨</n>推开门。", reasoning = "调试记录")), swipeId = 1),
            RpMessage(role = "user", hidden = true, swipes = listOf(RpSwipe("隐藏的消息")))
        ))
        val result = Transcript.story(session).file(TranscriptOptions(reasoning = true))
        assertTrue(result.content, result.content.contains("小雨推开门"))
        listOf("另一候选", "隐私说明", "隐藏的消息", "调试记录", "<n>").forEach { assertFalse(it in result.content) }
    }

    @Test fun unsafeCitationSchemesAreNeverRenderedAsMarkdownLinks() {
        val transcript = Transcript("标题", listOf(TranscriptLine(1L, "作者", false, "正文",
            citations = listOf(ChatCitation("unsafe", "file:///private"), ChatCitation("safe", "https://example.org/x(y)")))))
        val markdown = transcript.file(TranscriptOptions(references = true)).content
        assertFalse("file:" in markdown)
        assertTrue("https://example.org/x%28y%29" in markdown)
    }
}
