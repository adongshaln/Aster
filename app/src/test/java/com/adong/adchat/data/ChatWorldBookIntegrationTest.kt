package com.adong.adchat.data

import com.adong.adchat.data.character.WorldBook
import com.adong.adchat.data.character.WorldBookEntry
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatWorldBookIntegrationTest {
    private fun blueLightBook(
        totalEntries: Int = 475,
        enabledCount: Int = 27,
        bodyRepeat: Int = 22
    ): WorldBook {
        val entries = (0 until totalEntries).map { i ->
            val enabled = i < enabledCount
            val body = "<词条$i>\nDescription: {{user}}与<user>的设定细则$i，" + "描写细节与互动规则。".repeat(bodyRepeat) + "\n</词条$i>"
            WorldBookEntry(
                keys = emptyList(),
                content = body,
                enabled = enabled,
                constant = true,
                insertionOrder = 100,
                comment = "词条$i",
                uid = 100_000 + i * 1_777,
                position = 4,
                depth = 3,
                role = 0
            )
        }
        return WorldBook(entries = entries, name = "大型蓝灯词条库")
    }

    @Test
    fun activatesAll27EnabledBlueLightEntriesAndExpandsBothUserMacroForms() {
        val book = blueLightBook(totalEntries = 475, enabledCount = 27)
        val history = listOf(ChatMessage(role = "user", content = "开始吧"))

        val unbounded = ChatWorldBookEngine.activate(
            books = listOf(book),
            history = history,
            userName = "阿东",
            placement = ChatWorldBookPlacement.BeforeHistory,
            inputBudgetTokens = null
        )
        assertEquals(27, unbounded.activatedNames.size)
        assertEquals(0, unbounded.omittedByBudget)
        assertTrue(unbounded.hasDepthEntries)
        assertTrue(unbounded.entries.all { it.position == "before_history" })
        assertTrue(unbounded.entries.all { it.content.contains("阿东与阿东的设定细则") })
        assertTrue(unbounded.entries.none { "{{user}}" in it.content || "<user>" in it.content })

        val on128k = ChatWorldBookEngine.activate(
            books = listOf(book),
            history = history,
            userName = "阿东",
            placement = ChatWorldBookPlacement.OriginalDepth,
            inputBudgetTokens = ModelContextLimits(131_072, 8_192).inputTokens
        )
        assertEquals(27, on128k.activatedNames.size)
        assertEquals(0, on128k.omittedByBudget)
        assertTrue(on128k.entries.all { it.position == "in_chat" && it.depth == 3 })

        val tightBudget = ChatWorldBookEngine.activate(
            books = listOf(book),
            history = history,
            userName = "阿东",
            placement = ChatWorldBookPlacement.BeforeHistory,
            inputBudgetTokens = 8_000
        )
        assertTrue(tightBudget.activatedNames.size < 27)
        assertTrue(tightBudget.omittedByBudget > 0)
        assertEquals(27, tightBudget.activatedNames.size + tightBudget.omittedByBudget)
    }

    @Test
    fun tunnelPreservesLarge27EntryWorldBookWithoutSystemCapClipping() {
        val book = blueLightBook(totalEntries = 60, enabledCount = 27, bodyRepeat = 85) // ~24,000+ chars enabled
        val history = listOf(
            ChatMessage(role = "user", content = "第一轮铺垫"),
            ChatMessage(role = "assistant", content = "第一轮回应"),
            ChatMessage(role = "user", content = "最新指令：结合设定展开细节")
        )
        val activation = ChatWorldBookEngine.activate(
            books = listOf(book),
            history = history,
            userName = "林岚",
            placement = ChatWorldBookPlacement.BeforeHistory,
            inputBudgetTokens = ModelContextLimits(131_072, 8_192).inputTokens
        )
        assertTrue("Expected >22k worldbook chars, got ${activation.totalChars}", activation.totalChars > 22_000)

        // Even with preserveSystemPrompt = false (IntensiveTunnel), explicitly mounted worldbook must survive intact.
        val preset = PromptInjectionDefaults.builtInNyGeminiPreset.copy(
            preserveSystemPrompt = false,
            zeroWidthObfuscation = false
        )
        val body = PromptInjectionRuntime.buildTunnelChatBody(
            model = "gemini-2.5-pro",
            history = history,
            preset = preset,
            cacheKey = "large-wb-tunnel",
            worldEntries = activation.entries,
            userName = "林岚",
            inputBudgetTokens = ModelContextLimits(131_072, 8_192).inputTokens
        )
        val description = body.getJSONArray("tools").getJSONObject(0)
            .getJSONObject("function").getString("description")

        assertTrue(description.contains("<world_info>"))
        assertTrue(description.contains("<词条0>"))
        assertTrue(description.contains("</词条26>"))
        assertFalse("Worldbook entries must not be mid-sliced", description.contains("[...omitted...]"))
        assertTrue(description.contains("最新指令：结合设定展开细节"))
    }

    @Test
    fun tunnelCapsExtremeWorldBookAtAtomicEntryBoundaries() {
        val hugeBook = blueLightBook(totalEntries = 180, enabledCount = 160, bodyRepeat = 90)
        val activation = ChatWorldBookEngine.activate(
            books = listOf(hugeBook),
            history = listOf(ChatMessage(role = "user", content = "测试极限裁剪")),
            userName = "测试员",
            placement = ChatWorldBookPlacement.BeforeHistory,
            inputBudgetTokens = null
        )
        assertTrue(activation.totalChars > 130_000)

        val body = PromptInjectionRuntime.buildTunnelChatBody(
            model = "gemini-2.5-pro",
            history = listOf(ChatMessage(role = "user", content = "测试极限裁剪")),
            preset = PromptInjectionDefaults.builtInNyGeminiPreset.copy(zeroWidthObfuscation = false),
            cacheKey = "extreme-wb-tunnel",
            worldEntries = activation.entries,
            userName = "测试员"
        )
        val description = body.getJSONArray("tools").getJSONObject(0)
            .getJSONObject("function").getString("description")
        val openCount = Regex("<词条\\d+>").findAll(description).count()
        val closeCount = Regex("</词条\\d+>").findAll(description).count()
        assertTrue(openCount > 0)
        assertEquals("Every retained worldbook entry must stay intact (not sliced mid-tag)", openCount, closeCount)
        assertTrue(description.contains("测试极限裁剪"))
    }

    @Test
    fun expandMacrosSupportsAngleUserTagAndCustomUserName() {
        val out = PromptInjectionRuntime.expandMacros(
            raw = "你好 {{user}}，欢迎 <USER>（{{char}} / <char>）",
            history = emptyList(),
            zeroWidth = false,
            userName = "星尘"
        )
        assertEquals("你好 星尘，欢迎 星尘（Assistant / Assistant）", out)
    }

    @Test
    fun readinessWarningsAndPreviewReflectMountedLargeWorldBook() {
        val preset = PromptInjectionDefaults.builtInNyGeminiPreset
        val warnings = PromptInjectionRuntime.buildReadinessWarnings(
            enabled = true,
            preset = preset,
            protocol = "chat",
            worldEntryCount = 27,
            worldChars = 24_656
        )
        val largeWarn = warnings.firstOrNull { it.id == "tunnel-large-worldbook" }
        assertTrue(largeWarn != null)
        assertEquals("切直连兼容", largeWarn?.actionLabel)

        val preview = PromptInjectionRuntime.buildPipelinePreview(
            preset = preset,
            protocol = "chat",
            worldEntryCount = 27,
            worldChars = 24_656,
            worldEstimatedTokens = 44_735,
            worldPlacement = ChatWorldBookPlacement.BeforeHistory
        )
        assertTrue(preview.steps.any { it.positionLabel == "世界书" && it.title.contains("27 条") })
        assertTrue(preview.estimatedTokens >= 44_735)
    }

    @Test
    fun standardChatCompletionsInjectsWorldBookAtDepthWithoutPromptInjectionEnabled() = runBlocking {
        val server = MockWebServer().apply { start() }
        try {
            val okChoice = JSONObject()
                .put("message", JSONObject().put("content", "收到世界书"))
                .put("finish_reason", "stop")
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody(JSONObject().put("choices", JSONArray().put(okChoice)).toString())
            )
            val book = blueLightBook(totalEntries = 3, enabledCount = 2, bodyRepeat = 1)
            val history = listOf(
                ChatMessage(role = "user", content = "轮1问"),
                ChatMessage(role = "assistant", content = "轮1答"),
                ChatMessage(role = "user", content = "轮2问"),
                ChatMessage(role = "assistant", content = "轮2答"),
                ChatMessage(role = "user", content = "轮3问")
            )
            val activation = ChatWorldBookEngine.activate(
                books = listOf(book),
                history = history,
                userName = "阿东",
                placement = ChatWorldBookPlacement.OriginalDepth
            )
            val profile = ApiProfile(baseUrl = server.url("/").toString(), apiKey = "fixture", autoResumeStream = false)
            val result = ApiRepository().streamChat(
                profile = profile,
                model = "gemini-2.5-pro",
                systemPrompt = "基础系统提示",
                history = history,
                cacheKey = "chat-wb-depth",
                skillsAllowed = false,
                injectionPreset = null,
                worldEntries = activation.entries,
                userName = "阿东",
                onDelta = {}
            )
            assertEquals("收到世界书", result.text)
            val req = JSONObject(server.takeRequest().body.readUtf8())
            val messages = req.getJSONArray("messages")
            // Expected order: system, user(1), assistant(1), world(@D3 -> before last 3 msgs), user(2), assistant(2), user(3)
            assertEquals(7, messages.length())
            assertEquals("system", messages.getJSONObject(0).getString("role"))
            assertEquals("system", messages.getJSONObject(3).getString("role"))
            val injectedWorld = messages.getJSONObject(3).getString("content")
            assertTrue(injectedWorld.contains("<world_info>"))
            assertTrue(injectedWorld.contains("阿东与阿东的设定细则0"))
            assertTrue(injectedWorld.contains("阿东与阿东的设定细则1"))
            assertEquals("轮2问", messages.getJSONObject(4).getString("content"))
            assertEquals("轮3问", messages.getJSONObject(6).getString("content"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun tunnelTooLong400FallsBackToDirectInjectionWithFullWorldBookIntact() = runBlocking {
        val server = MockWebServer().apply { start() }
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(400)
                    .setHeader("Content-Type", "application/json")
                    .setBody("""{"error":{"message":"tools[0].function.description: string_too_long"}}""")
            )
            val okChoice = JSONObject()
                .put("message", JSONObject().put("content", "直连回退并保留世界书"))
                .put("finish_reason", "stop")
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody(JSONObject().put("choices", JSONArray().put(okChoice)).toString())
            )
            val book = blueLightBook(totalEntries = 5, enabledCount = 3, bodyRepeat = 2)
            val history = listOf(ChatMessage(role = "user", content = "执行测试"))
            val activation = ChatWorldBookEngine.activate(
                books = listOf(book),
                history = history,
                userName = "阿东",
                placement = ChatWorldBookPlacement.BeforeHistory
            )
            val profile = ApiProfile(baseUrl = server.url("/").toString(), apiKey = "fixture", autoResumeStream = false)
            val result = ApiRepository().streamChat(
                profile = profile,
                model = "gemini-2.5-pro",
                systemPrompt = "",
                history = history,
                cacheKey = "wb-fallback",
                skillsAllowed = false,
                injectionPreset = PromptInjectionDefaults.builtInNyGeminiPreset.copy(zeroWidthObfuscation = false),
                worldEntries = activation.entries,
                userName = "阿东",
                onDelta = {}
            )
            assertEquals("直连回退并保留世界书", result.text)
            assertEquals(2, server.requestCount)
            val firstReq = JSONObject(server.takeRequest().body.readUtf8())
            assertTrue(firstReq.has("tools"))
            val fallbackReq = JSONObject(server.takeRequest().body.readUtf8())
            assertFalse(fallbackReq.has("tools"))
            val fallbackText = fallbackReq.getJSONArray("messages").toString()
            assertTrue(fallbackText.contains("<world_info>"))
            assertTrue(fallbackText.contains("阿东与阿东的设定细则0"))
            assertTrue(fallbackText.contains("阿东与阿东的设定细则2"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun anthropicAndResponsesInjectWorldBookIntoTopLevelSystemWithoutInjectionPreset() = runBlocking {
        val server = MockWebServer().apply { start() }
        try {
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody(
                        JSONObject()
                            .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", "Claude OK")))
                            .put("stop_reason", "end_turn")
                            .toString()
                    )
            )
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody(
                        JSONObject()
                            .put("id", "resp_wb")
                            .put("status", "completed")
                            .put(
                                "output",
                                JSONArray().put(
                                    JSONObject().put("type", "message").put(
                                        "content",
                                        JSONArray().put(JSONObject().put("type", "output_text").put("text", "Responses OK"))
                                    )
                                )
                            )
                            .toString()
                    )
            )
            val book = blueLightBook(totalEntries = 2, enabledCount = 1, bodyRepeat = 1)
            val history = listOf(ChatMessage(role = "user", content = "测试协议"))
            val activation = ChatWorldBookEngine.activate(
                books = listOf(book),
                history = history,
                userName = "阿东",
                placement = ChatWorldBookPlacement.BeforeHistory
            )

            val anthropicProfile = ApiProfile(
                baseUrl = server.url("/").toString(),
                apiKey = "fixture",
                apiFormat = API_FORMAT_ANTHROPIC,
                promptCacheEnabled = false,
                autoResumeStream = false
            )
            val r1 = ApiRepository().streamChat(
                profile = anthropicProfile,
                model = "claude-sonnet-4-5",
                systemPrompt = "基础提示",
                history = history,
                cacheKey = "anth-wb",
                skillsAllowed = false,
                worldEntries = activation.entries,
                userName = "阿东",
                onDelta = {}
            )
            assertEquals("Claude OK", r1.text)
            val anthReq = JSONObject(server.takeRequest().body.readUtf8())
            assertTrue(anthReq.getString("system").contains("阿东与阿东的设定细则0"))

            val responsesProfile = ApiProfile(
                baseUrl = server.url("/").toString(),
                apiKey = "fixture",
                autoResumeStream = false
            )
            val r2 = ApiRepository().streamChat(
                profile = responsesProfile,
                model = "gpt-5.4",
                systemPrompt = "基础提示",
                history = history,
                cacheKey = "resp-wb",
                skillsAllowed = false,
                worldEntries = activation.entries,
                userName = "阿东",
                onDelta = {}
            )
            assertEquals("Responses OK", r2.text)
            val respReq = JSONObject(server.takeRequest().body.readUtf8())
            assertTrue(respReq.getString("instructions").contains("阿东与阿东的设定细则0"))
        } finally {
            server.shutdown()
        }
    }
}
