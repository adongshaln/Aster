package com.adong.adchat.data

import com.adong.adchat.data.PromptInjectionRuntime.ZeroWidthDeltaFilter
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test

class ZeroWidthDeltaFilterTest {
    @Test fun apiStreamsKeepTheSameTextForTheCallbackAndTheSavedReply() = runBlocking {
        val preset = PromptInjectionPreset(
            id = "format", name = "Format", description = "Formatting test",
            pureMode = false, zeroWidthObfuscation = true,
            entries = listOf(PromptInjectionEntry(id = "style", name = "Style",
                position = "before_history", content = "Be brief."))
        )
        val chunks = listOf("你\u200B好", "👩", "\u200D", "💻")
        MockWebServer().use { server ->
            server.start()
            val profile = ApiProfile(baseUrl = server.url("/").toString(), apiKey = "fixture", autoResumeStream = false)
            suspend fun checkReply(model: String, settings: ApiProfile, events: List<String>) {
                server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream")
                    .setBody(events.joinToString("") { "data: $it\n\n" } + "data: [DONE]\n\n"))
                val shown = StringBuilder()
                val result = ApiRepository().streamChat(settings, model, "",
                    listOf(ChatMessage(role = "user", content = "Hello")), "format-test",
                    skillsAllowed = false, injectionPreset = preset, onDelta = { shown.append(it) })
                assertEquals("你好👩‍💻", result.text)
                assertEquals(result.text, shown.toString())
            }
            checkReply("test-model", profile,
                chunks.map { """{"choices":[{"delta":{"content":"$it"}}]}""" } +
                    """{"choices":[{"delta":{},"finish_reason":"stop"}]}""")
            checkReply("gpt-5", profile,
                chunks.map { """{"type":"response.output_text.delta","delta":"$it"}""" } +
                    """{"type":"response.completed","response":{"status":"completed"}}""")
            checkReply("test-model", profile.copy(apiFormat = API_FORMAT_ANTHROPIC),
                chunks.map { """{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"$it"}}""" } +
                    """{"type":"message_delta","delta":{"stop_reason":"end_turn"}}""")
        }
    }

    @Test fun everyUtf16BoundaryMatchesWholeTextFiltering() {
        for (source in listOf(
            "甲👩‍💻乙", "👩🏽‍⚕️", "两家人👩‍👩‍👧‍👦👨‍👩‍👧", "🏳️‍🌈",
            "隐\u200B形\u200C字\u2060符\uFEFF号\u200D。", "👩\u200D字", "汉\u200D💻", "👩\u200D",
            "👩\u200D\u200D💻", "👩\u200B\u200D💻", "👩\u200D\u2060💻"
        )) {
            val expected = PromptInjectionRuntime.stripObfuscationZeroWidth(source)
            for (at in 0..source.length) {
                val filter = ZeroWidthDeltaFilter()
                val result = filter.consume(source.take(at)) + filter.consume("") + filter.consume(source.drop(at))
                assertEquals("cut at $at in $source", expected, result)
            }
            val charByChar = ZeroWidthDeltaFilter()
            assertEquals(expected, source.map { charByChar.consume(it.toString()) }.joinToString(""))
        }
    }

    @Test fun partialJoinersAreDeferredButNeverLeakedIntoAnotherParagraphOrAttempt() {
        val filter = ZeroWidthDeltaFilter()
        assertEquals("👩", filter.consume("👩"))
        assertEquals("", filter.consume("\u200D"))
        assertEquals("\u200D💻", filter.consume("💻"))
        assertEquals("", filter.consume("\u200D"))
        assertEquals("👨", filter.consume("👨", afterThought = true))
        assertEquals("", filter.consume("\u200D"))
        filter.reset()
        assertEquals("💻", filter.consume("💻"))
        assertEquals("", filter.consume("👩".take(1), afterThought = true))
        assertEquals("👩", filter.consume("👩".drop(1), afterThought = true))
        assertEquals("中", filter.consume("\u200B中\u200D"))
        assertEquals("文", filter.consume("文"))
    }

    @Test fun disabledFilterNeverChangesOrDefersText() {
        val filter = ZeroWidthDeltaFilter(enabled = false)
        val input = "\u200B👩\u200D"
        assertEquals(input, filter.consume(input))
        assertEquals("💻", filter.consume("💻"))
    }
}
