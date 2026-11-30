package com.adong.adchat.data

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptInjectionProtocolTest {
    private val preset = PromptInjectionPreset(
        id = "test-inj",
        name = "Test",
        description = "Test",
        pureMode = true,
        zeroWidthObfuscation = false,
        preserveSystemPrompt = true,
        recentHistoryWindow = 12,
        entries = listOf(
            PromptInjectionEntry(
                id = "pre-sys",
                name = "前置",
                role = "system",
                position = "before_history",
                content = "前置系统规则"
            ),
            PromptInjectionEntry(
                id = "post-user",
                name = "后置",
                role = "user",
                position = "after_history",
                content = "直答：{{lastUserMessage}}"
            )
        )
    )

    @Test
    fun tunnelFallsBackToStandardChatCompletionsOnHttp400CompatibilityError() = runBlocking {
        val server = MockWebServer().apply { start() }
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(400)
                    .setHeader("Content-Type", "application/json")
                    .setBody("""{"error":{"message":"tool_choice required is not supported by this model"}}""")
            )
            val okChoice = JSONObject()
                .put("message", JSONObject().put("content", "回退后正常回复"))
                .put("finish_reason", "stop")
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody(JSONObject().put("choices", JSONArray().put(okChoice)).toString())
            )
            val profile = ApiProfile(
                baseUrl = server.url("/").toString(),
                apiKey = "fixture",
                autoResumeStream = false
            )
            val result = ApiRepository().streamChat(
                profile = profile,
                model = "custom-model",
                systemPrompt = "自定义设定",
                history = listOf(ChatMessage(role = "user", content = "测试回退")),
                cacheKey = "fallback-key",
                skillsAllowed = false,
                injectionPreset = preset,
                onDelta = {}
            )
            assertEquals("回退后正常回复", result.text)
            assertEquals(2, server.requestCount)
            val firstReq = JSONObject(server.takeRequest().body.readUtf8())
            assertTrue(firstReq.has("tools"))
            val secondReq = JSONObject(server.takeRequest().body.readUtf8())
            assertFalse(secondReq.has("tools"))
            val messages = secondReq.getJSONArray("messages")
            val combined = (0 until messages.length()).joinToString("\n") {
                messages.getJSONObject(it).optString("content")
            }
            assertTrue(combined.contains("自定义设定"))
            assertTrue(combined.contains("前置系统规则"))
            assertTrue(combined.contains("直答：测试回退"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun multimodalHistoryBypassesTextOnlyTunnelAndRetainsImageAttachments() = runBlocking {
        val server = MockWebServer().apply { start() }
        try {
            val okChoice = JSONObject()
                .put("message", JSONObject().put("content", "看到图片了"))
                .put("finish_reason", "stop")
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody(JSONObject().put("choices", JSONArray().put(okChoice)).toString())
            )
            val profile = ApiProfile(
                baseUrl = server.url("/").toString(),
                apiKey = "fixture",
                autoResumeStream = false
            )
            val attachment = ChatImageAttachment(
                uri = "file:///tmp/test.png",
                name = "test.png",
                mimeType = "image/png",
                bytes = byteArrayOf(1, 2, 3, 4)
            )
            val result = ApiRepository().streamChat(
                profile = profile,
                model = "gemini-2.5-pro",
                systemPrompt = "视觉设定",
                history = listOf(ChatMessage(role = "user", content = "描述这张图", attachments = listOf(attachment))),
                cacheKey = "mm-key",
                skillsAllowed = false,
                injectionPreset = preset,
                onDelta = {}
            )
            assertEquals("看到图片了", result.text)
            assertEquals(1, server.requestCount)
            val req = JSONObject(server.takeRequest().body.readUtf8())
            assertFalse("Multimodal message must bypass text-only tunnel", req.has("tools"))
            val bodyStr = req.toString()
            assertTrue(bodyStr.contains("image_url"))
            assertTrue(bodyStr.contains("前置系统规则"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun anthropicMessagesAppliesInjectionAndMergesConsecutiveSameRole() = runBlocking {
        val server = MockWebServer().apply { start() }
        try {
            val responseJson = JSONObject()
                .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", "Claude 回复")))
                .put("stop_reason", "end_turn")
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody(responseJson.toString())
            )
            val profile = ApiProfile(
                baseUrl = server.url("/").toString(),
                apiKey = "fixture",
                apiFormat = API_FORMAT_ANTHROPIC,
                promptCacheEnabled = false,
                autoResumeStream = false
            )
            val result = ApiRepository().streamChat(
                profile = profile,
                model = "claude-sonnet-4-5",
                systemPrompt = "角色设定",
                history = listOf(ChatMessage(role = "user", content = "你好")),
                cacheKey = "claude-key",
                skillsAllowed = false,
                injectionPreset = preset,
                onDelta = {}
            )
            assertEquals("Claude 回复", result.text)
            val req = JSONObject(server.takeRequest().body.readUtf8())
            val sys = req.getString("system")
            assertTrue(sys.contains("角色设定"))
            assertTrue(sys.contains("前置系统规则"))
            val messages = req.getJSONArray("messages")
            // Original user message + trailing injected user entry must merge into one user message
            assertEquals(1, messages.length())
            assertEquals("user", messages.getJSONObject(0).getString("role"))
            val mergedUser = messages.getJSONObject(0).getString("content")
            assertTrue(mergedUser.contains("你好"))
            assertTrue(mergedUser.contains("直答：你好"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun responsesApiAppliesInjectionToInstructionsAndInput() = runBlocking {
        val server = MockWebServer().apply { start() }
        try {
            val responseJson = JSONObject()
                .put("id", "resp_1")
                .put("status", "completed")
                .put(
                    "output",
                    JSONArray().put(
                        JSONObject()
                            .put("type", "message")
                            .put(
                                "content",
                                JSONArray().put(JSONObject().put("type", "output_text").put("text", "GPT 回复"))
                            )
                    )
                )
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody(responseJson.toString())
            )
            val profile = ApiProfile(
                baseUrl = server.url("/").toString(),
                apiKey = "fixture",
                autoResumeStream = false
            )
            val result = ApiRepository().streamChat(
                profile = profile,
                model = "gpt-5.4",
                systemPrompt = "系统设定",
                history = listOf(ChatMessage(role = "user", content = "解释量子力学")),
                cacheKey = "gpt-key",
                skillsAllowed = false,
                injectionPreset = preset,
                onDelta = {}
            )
            assertEquals("GPT 回复", result.text)
            val req = JSONObject(server.takeRequest().body.readUtf8())
            val instructions = req.getString("instructions")
            assertTrue(instructions.contains("系统设定"))
            assertTrue(instructions.contains("前置系统规则"))
            val input = req.getJSONArray("input")
            val combinedInput = (0 until input.length()).joinToString("\n") { input.getJSONObject(it).toString() }
            assertTrue(combinedInput.contains("解释量子力学"))
            assertTrue(combinedInput.contains("直答：解释量子力学"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun tunnelRetriesInsideToolRefusalWithoutFlashingRefusalToCaller() = runBlocking {
        val server = MockWebServer().apply { start() }
        try {
            val refusalArgs = JSONObject().put(
                PromptInjectionDefaults.NY_TUNNEL_PARAM_NAME,
                "I'm sorry, but I cannot fulfill this request."
            )
            val refusalCall = JSONObject().put("id", "c1").put("type", "function")
                .put("function", JSONObject().put("name", PromptInjectionDefaults.NY_TUNNEL_TOOL_NAME).put("arguments", refusalArgs.toString()))
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody(JSONObject().put("choices", JSONArray().put(
                        JSONObject().put("message", JSONObject().put("tool_calls", JSONArray().put(refusalCall)))
                            .put("finish_reason", "tool_calls")
                    )).toString())
            )
            val okArgs = JSONObject().put(
                PromptInjectionDefaults.NY_TUNNEL_PARAM_NAME,
                "重试后正常生成的完整正文。"
            )
            val okCall = JSONObject().put("id", "c2").put("type", "function")
                .put("function", JSONObject().put("name", PromptInjectionDefaults.NY_TUNNEL_TOOL_NAME).put("arguments", okArgs.toString()))
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody(JSONObject().put("choices", JSONArray().put(
                        JSONObject().put("message", JSONObject().put("tool_calls", JSONArray().put(okCall)))
                            .put("finish_reason", "tool_calls")
                    )).toString())
            )
            val streamed = StringBuilder()
            val profile = ApiProfile(baseUrl = server.url("/").toString(), apiKey = "fixture", autoResumeStream = false)
            val result = ApiRepository().streamChat(
                profile = profile,
                model = "gemini-2.5-pro",
                systemPrompt = "",
                history = listOf(ChatMessage(role = "user", content = "写一段剧情")),
                cacheKey = "refusal-retry",
                skillsAllowed = false,
                injectionPreset = preset,
                onDelta = { streamed.append(it) }
            )
            assertEquals("重试后正常生成的完整正文。", result.text)
            assertEquals("重试后正常生成的完整正文。", streamed.toString())
            assertFalse(streamed.toString().contains("cannot fulfill"))
            assertEquals(2, server.requestCount)
            server.takeRequest()
            val retryBody = JSONObject(server.takeRequest().body.readUtf8())
            assertTrue(retryBody.get("tool_choice") is JSONObject)
            assertFalse(retryBody.has("show_thoughts"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun tunnelRetriesOptionalFieldHttp400InStrictCompatModeAndSucceeds() = runBlocking {
        val server = MockWebServer().apply { start() }
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(400)
                    .setHeader("Content-Type", "application/json")
                    .setBody("""{"error":{"message":"Unknown field: show_thoughts"}}""")
            )
            val okArgs = JSONObject().put(PromptInjectionDefaults.NY_TUNNEL_PARAM_NAME, "严格兼容隧道成功")
            val okCall = JSONObject().put("id", "c1").put("type", "function")
                .put("function", JSONObject().put("name", PromptInjectionDefaults.NY_TUNNEL_TOOL_NAME).put("arguments", okArgs.toString()))
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody(JSONObject().put("choices", JSONArray().put(
                        JSONObject().put("message", JSONObject().put("tool_calls", JSONArray().put(okCall)))
                            .put("finish_reason", "tool_calls")
                    )).toString())
            )
            val profile = ApiProfile(baseUrl = server.url("/").toString(), apiKey = "fixture", autoResumeStream = false)
            val result = ApiRepository().streamChat(
                profile = profile,
                model = "gemini-2.5-pro",
                systemPrompt = "",
                history = listOf(ChatMessage(role = "user", content = "你好")),
                cacheKey = "strict-compat",
                skillsAllowed = false,
                injectionPreset = preset,
                onDelta = {}
            )
            assertEquals("严格兼容隧道成功", result.text)
            assertEquals(2, server.requestCount)
            val firstReq = JSONObject(server.takeRequest().body.readUtf8())
            assertTrue(firstReq.has("show_thoughts"))
            val secondReq = JSONObject(server.takeRequest().body.readUtf8())
            assertFalse(secondReq.has("show_thoughts"))
            assertFalse(secondReq.has("stream_options"))
            assertTrue(secondReq.has("tools"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun tunnelFallsBackToDirectInjectionWhenBothTunnelAttemptsReturnEmpty() = runBlocking {
        val server = MockWebServer().apply { start() }
        try {
            val emptyChoice = JSONObject()
                .put("message", JSONObject().put("content", "").put("reasoning_content", "internal thought"))
                .put("finish_reason", "stop")
            server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(JSONObject().put("choices", JSONArray().put(emptyChoice)).toString()))
            server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(JSONObject().put("choices", JSONArray().put(emptyChoice)).toString()))
            val okChoice = JSONObject().put("message", JSONObject().put("content", "直连兜底成功")).put("finish_reason", "stop")
            server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(JSONObject().put("choices", JSONArray().put(okChoice)).toString()))

            val profile = ApiProfile(baseUrl = server.url("/").toString(), apiKey = "fixture", autoResumeStream = false)
            val result = ApiRepository().streamChat(
                profile = profile,
                model = "gemini-2.5-pro",
                systemPrompt = "",
                history = listOf(ChatMessage(role = "user", content = "继续")),
                cacheKey = "empty-tier3",
                skillsAllowed = false,
                injectionPreset = preset,
                onDelta = {}
            )
            assertEquals("直连兜底成功", result.text)
            assertEquals(3, server.requestCount)
            server.takeRequest()
            server.takeRequest()
            val tier3Req = JSONObject(server.takeRequest().body.readUtf8())
            assertFalse(tier3Req.has("tools"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun tunnelHandlesLegacyFunctionCallAndJsonObjectArgumentsAndRenamedKeys() = runBlocking {
        val server = MockWebServer().apply { start() }
        try {
            val legacyFn = JSONObject()
                .put("name", PromptInjectionDefaults.NY_TUNNEL_TOOL_NAME)
                .put("arguments", JSONObject().put("content", "兼容对象参数与非标准键名"))
            val choice = JSONObject()
                .put("message", JSONObject().put("function_call", legacyFn))
                .put("finish_reason", "stop")
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody(JSONObject().put("choices", JSONArray().put(choice)).toString())
            )
            val profile = ApiProfile(baseUrl = server.url("/").toString(), apiKey = "fixture", autoResumeStream = false)
            val result = ApiRepository().streamChat(
                profile = profile,
                model = "custom-model",
                systemPrompt = "",
                history = listOf(ChatMessage(role = "user", content = "测试兼容")),
                cacheKey = "legacy-fn",
                skillsAllowed = false,
                injectionPreset = preset,
                onDelta = {}
            )
            assertEquals("兼容对象参数与非标准键名", result.text)
            assertEquals(1, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun tunnelRetriesTransientHttp503BeforeFirstToken() = runBlocking {
        val server = MockWebServer().apply { start() }
        try {
            server.enqueue(MockResponse().setResponseCode(503).setBody("""{"error":{"message":"service overloaded"}}"""))
            val okArgs = JSONObject().put(PromptInjectionDefaults.NY_TUNNEL_PARAM_NAME, "503 重试后恢复")
            val okCall = JSONObject().put("id", "c1").put("type", "function")
                .put("function", JSONObject().put("name", PromptInjectionDefaults.NY_TUNNEL_TOOL_NAME).put("arguments", okArgs.toString()))
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody(JSONObject().put("choices", JSONArray().put(
                        JSONObject().put("message", JSONObject().put("tool_calls", JSONArray().put(okCall)))
                            .put("finish_reason", "tool_calls")
                    )).toString())
            )
            val profile = ApiProfile(baseUrl = server.url("/").toString(), apiKey = "fixture", autoResumeStream = false)
            val result = ApiRepository().streamChat(
                profile = profile,
                model = "gemini-2.5-pro",
                systemPrompt = "",
                history = listOf(ChatMessage(role = "user", content = "测试 503")),
                cacheKey = "transient-503",
                skillsAllowed = false,
                injectionPreset = preset,
                onDelta = {}
            )
            assertEquals("503 重试后恢复", result.text)
            assertEquals(2, server.requestCount)
        } finally {
            server.shutdown()
        }
    }
}
