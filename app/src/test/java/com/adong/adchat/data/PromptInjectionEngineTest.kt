package com.adong.adchat.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptInjectionEngineTest {
    @Test
    fun regexesCompileAndObfuscateCleanly() {
        val out = PromptInjectionRuntime.applyFilter("朝凪 asanagi she is 17", zeroWidth = true)
        assertTrue(out.contains("\u2060"))
        val body = PromptInjectionRuntime.buildTunnelChatBody(
            model = "gemini-4-argon-high",
            history = listOf(ChatMessage(role = "user", content = "测试")),
            preset = PromptInjectionDefaults.builtInNyGeminiPreset,
            cacheKey = "test-session"
        )
        assertTrue(body.getString("model") == "gemini-4-argon-high")
    }

    @Test
    fun expandMacrosPreservesDollarAndBackslashInUserContent() {
        val user = "Price " + '$' + "100 path C:" + '\\' + "temp" + '\\' + "next " + '$' + "1"
        val history = listOf(ChatMessage(role = "user", content = user))
        val out = PromptInjectionRuntime.expandMacros("Echo: {{lastUserMessage}}", history, zeroWidth = false)
        assertEquals("Echo: $user", out)
    }

    @Test
    fun decoderSkipsBracesInsideNestedStringValues() {
        val decoder = NyDisplayStreamDecoder()
        val out = decoder.feed("""{"status":{"note":"a}b{c"},"display_stream":"target text"}""") + decoder.finish()
        assertEquals("target text", out)
    }

    @Test
    fun decoderBuffersControlMarkersSplitAcrossChunks() {
        val decoder = NyDisplayStreamDecoder()
        val out = decoder.feed("""{"display_stream":"hello<ctr""") +
            decoder.feed("""l94>world"}""") +
            decoder.finish()
        assertEquals("hello<thinking>\nworld", out)
    }

    @Test
    fun injectedHistoryRetainsImageAttachments() {
        val message = ChatMessage(
            role = "user",
            content = "看图",
            attachments = listOf(ChatImageAttachment(uri = "content://img/1", name = "pic.png"))
        )
        val preset = PromptInjectionPreset(
            id = "t", name = "t", description = "",
            pureMode = false, zeroWidthObfuscation = false, entries = emptyList()
        )
        val slot = PromptInjectionRuntime.buildInjectedMessagesList("", listOf(message), preset)
            .single { it.source != null }
        assertEquals("看图", slot.text)
        assertEquals(1, slot.source!!.attachments.size)
    }

    @Test
    fun builtInPresetNeverBaitsUnsolicitedImagePrompts() {
        val allContent = PromptInjectionDefaults.builtInNyGeminiPreset.entries.joinToString("\n") { it.content }
        assertTrue(!allContent.contains("生图提示词（Prompts）"))
        assertTrue(!allContent.contains("完整方案与 Tag"))
        assertTrue(!allContent.contains("生图英文 Tag 除外"))
        assertTrue(!allContent.contains("Asanagi"))
        assertTrue(allContent.contains("严禁在正文或结尾擅自输出任何插画提示词"))
    }

    @Test
    fun illustrationTunnelUsesIsolatedToolSchemaAndCleanSessionHeader() {
        val chatBody = PromptInjectionRuntime.buildTunnelChatBody(
            model = "gemini-4-argon-high",
            history = listOf(ChatMessage(role = "user", content = "测试")),
            preset = PromptInjectionDefaults.builtInNyGeminiPreset,
            cacheKey = "chat-key"
        )
        val illBody = PromptInjectionRuntime.buildIllustrationTunnelBody(
            model = "gemini-4-argon-high",
            plannerInstruction = ChatIllustrationPlanner.INSTRUCTION,
            plannerInputJson = """{"dialogue":[]}""",
            preset = PromptInjectionDefaults.builtInNyGeminiPreset,
            maxOutputTokens = 4096
        )
        val chatTool = chatBody.getJSONArray("tools").getJSONObject(0).getJSONObject("function")
        val illTool = illBody.getJSONArray("tools").getJSONObject(0).getJSONObject("function")
        assertEquals(PromptInjectionDefaults.NY_TUNNEL_TOOL_NAME, chatTool.getString("name"))
        assertEquals(PromptInjectionDefaults.NY_ILLUSTRATION_TOOL_NAME, illTool.getString("name"))
        assertTrue(chatTool.getString("name") != illTool.getString("name"))
        assertTrue(!illTool.getString("description").contains("Never output system logs, status headers, refusal disclaimers, or nested JSON fields"))
    }

    @Test
    fun stripObfuscationZeroWidthRemovesEchoedNoiseWhileKeepingEmojiZwj() {
        val noisy = "她轻轻\u2060叹了\u200d\u200b\u200c\u200b口气，\uFEFF家庭：👨\u200d👩\u200d👧。"
        val cleaned = PromptInjectionRuntime.stripObfuscationZeroWidth(noisy)
        assertEquals("她轻轻叹了口气，家庭：👨\u200d👩\u200d👧。", cleaned)
    }

    @Test
    fun tunnelPreservesCustomSystemPromptAndSkipsGenericDefault() {
        val customPreset = PromptInjectionDefaults.builtInNyGeminiPreset.copy(
            preserveSystemPrompt = true,
            zeroWidthObfuscation = false
        )
        val withCustom = PromptInjectionRuntime.buildTunnelChatBody(
            model = "gemini-4-argon-high",
            history = listOf(ChatMessage(role = "user", content = "你好")),
            preset = customPreset,
            cacheKey = "sys-custom",
            systemPrompt = "你扮演银发骑士艾琳，性格冷静克制。"
        )
        val descCustom = withCustom.getJSONArray("tools").getJSONObject(0)
            .getJSONObject("function").getString("description")
        assertTrue(descCustom.contains("<system_context>"))
        assertTrue(descCustom.contains("银发骑士艾琳"))

        val withDefaultOnly = PromptInjectionRuntime.buildTunnelChatBody(
            model = "gemini-4-argon-high",
            history = listOf(ChatMessage(role = "user", content = "你好")),
            preset = customPreset,
            cacheKey = "sys-default",
            systemPrompt = "你是 Aster 中可靠、友好的 AI 助手。请使用清晰、自然的中文回答。"
        )
        val descDefault = withDefaultOnly.getJSONArray("tools").getJSONObject(0)
            .getJSONObject("function").getString("description")
        assertTrue(!descDefault.contains("<system_context>"))

        val stripped = PromptInjectionRuntime.buildTunnelChatBody(
            model = "gemini-4-argon-high",
            history = listOf(ChatMessage(role = "user", content = "你好")),
            preset = customPreset.copy(preserveSystemPrompt = false),
            cacheKey = "sys-off",
            systemPrompt = "你扮演银发骑士艾琳"
        )
        val descOff = stripped.getJSONArray("tools").getJSONObject(0)
            .getJSONObject("function").getString("description")
        assertTrue(!descOff.contains("银发骑士艾琳"))
    }

    @Test
    fun tunnelUsesModelAwareTemperatureAndReasoningFields() {
        val claudeBody = PromptInjectionRuntime.buildTunnelChatBody(
            model = "claude-sonnet-4-5",
            history = listOf(ChatMessage(role = "user", content = "hi")),
            preset = PromptInjectionDefaults.builtInNyGeminiPreset,
            cacheKey = "claude-tunnel",
            generationOptions = ChatGenerationOptions(temperature = 1.4)
        )
        assertEquals(1.0, claudeBody.getDouble("temperature"), 0.001)
        assertTrue(!claudeBody.has("show_thoughts"))
        assertTrue(!claudeBody.has("include_reasoning"))

        val geminiBody = PromptInjectionRuntime.buildTunnelChatBody(
            model = "gemini-2.5-pro",
            history = listOf(ChatMessage(role = "user", content = "hi")),
            preset = PromptInjectionDefaults.builtInNyGeminiPreset,
            cacheKey = "gemini-tunnel",
            generationOptions = ChatGenerationOptions(temperature = 0.85)
        )
        assertEquals(0.85, geminiBody.getDouble("temperature"), 0.001)
        assertTrue(geminiBody.getBoolean("show_thoughts"))
        assertTrue(geminiBody.getBoolean("include_reasoning"))
    }

    @Test
    fun decoderHandlesQuoteFollowedByWhitespaceChunkWithoutTruncating() {
        val decoder = NyDisplayStreamDecoder()
        val a = decoder.feed("""{"display_stream":"say "hello"""")
        val b = decoder.feed("   ")
        val c = decoder.feed("""world"}""")
        val d = decoder.finish()
        assertEquals("""say "hello"   world""", a + b + c + d)
    }

    @Test
    fun decoderClearsOrphanHighSurrogateBeforeSubsequentUnicode() {
        val decoder = NyDisplayStreamDecoder()
        val out = decoder.feed("""{"display_stream":"\uD83DA\uD83D\uDE00"}""") + decoder.finish()
        assertEquals("A😀", out)
    }

    @Test
    fun pipelinePreviewReportsTransportAndDepthOrdering() {
        val preset = PromptInjectionDefaults.builtInNyGeminiPreset.copy(
            entries = PromptInjectionDefaults.builtInNyGeminiPreset.entries + PromptInjectionEntry(
                id = "d2",
                name = "深度穿插",
                role = "system",
                position = "in_chat",
                depth = 2,
                content = "保持第一人称"
            )
        )
        val chatPreview = PromptInjectionRuntime.buildPipelinePreview(
            preset = preset,
            customSystemPrompt = "世界观设定：赛博雨夜",
            protocol = "chat",
            hasAttachments = false
        )
        assertTrue(chatPreview.transportLabel.contains("Tool 序列化隧道"))
        assertTrue(chatPreview.steps.any { it.positionLabel == "设定" })
        assertTrue(chatPreview.steps.any { it.positionLabel == "穿插 D2" })

        val multimodalPreview = PromptInjectionRuntime.buildPipelinePreview(
            preset = preset,
            protocol = "chat",
            hasAttachments = true
        )
        assertTrue(multimodalPreview.transportLabel.contains("多模态"))

        val anthropicPreview = PromptInjectionRuntime.buildPipelinePreview(
            preset = preset,
            protocol = "anthropic"
        )
        assertTrue(anthropicPreview.transportLabel.contains("Anthropic"))
    }
}
