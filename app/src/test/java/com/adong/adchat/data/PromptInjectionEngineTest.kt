package com.adong.adchat.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptInjectionEngineTest {
    @Test
    fun outputLengthTemplatesContainBothWritingModesAndPreventPrematureEndAndPadding() {
        val expectedBudgets = listOf("500–833", "750–1125", "833–1166")
        OutputLengthTier.entries.zip(expectedBudgets).forEach { (tier, perBeatRange) ->
            val prompt = buildOutputLengthPrompt(tier)
            assertTrue(prompt.startsWith("<LengthControl>\n"))
            assertTrue(prompt.endsWith("\n</LengthControl>"))
            assertTrue(prompt.contains("${tier.minChars}–${tier.maxChars} 个中文字符"))
            assertTrue(prompt.contains("不含 <thinking> 思考块与元说明"))
            assertTrue(prompt.contains("未达下限 ${tier.minChars} 字不得提前结束"))
            assertTrue(prompt.contains("至少 ${tier.minBeats} 个递进推进阶段或节拍"))
            assertTrue(prompt.contains("每个节拍写足约 $perBeatRange 字"))
            assertTrue(prompt.contains("小说、故事或剧情角色扮演"))
            assertTrue(prompt.contains("带潜台词的来回对白"))
            assertTrue(prompt.contains("等时间跳跃或概括跳写"))
            assertTrue(prompt.contains("深度问答、分析、设定、方案或教程"))
            assertTrue(prompt.contains("具体示例或正反对比、边界条件与可执行细节"))
            assertTrue(prompt.contains("严禁只列提纲"))
            assertTrue(prompt.contains("篇幅达标前，严禁用“综上所述”"))
            assertTrue(prompt.contains("严禁同义反复或空洞排比凑字"))
            assertTrue(prompt.contains("禁止在正文结尾附带自报字数统计"))
            assertEquals(1, Regex("自报字数").findAll(prompt).count())
        }
    }

    @Test
    fun outputLengthPromptClampsBoundsAndBalancesNarrowRanges() {
        val smallest = buildOutputLengthPrompt(Int.MIN_VALUE, Int.MIN_VALUE)
        assertEquals(500 to 500, parseOutputLengthRange(smallest))
        assertTrue(smallest.contains("每个节拍写足约 350–500 字"))
        assertTrue(smallest.contains("以总字数区间为准"))

        val reversed = buildOutputLengthPrompt(4300, 1200)
        assertEquals(4300 to 4300, parseOutputLengthRange(reversed))
        assertTrue(reversed.contains("至少 5 个递进推进阶段"))

        val largest = buildOutputLengthPrompt(Int.MAX_VALUE, Int.MAX_VALUE)
        assertEquals(20_000 to 24_000, parseOutputLengthRange(largest))
        assertTrue(largest.contains("每个节拍写足约 3333–4000 字"))
        assertTrue(buildOutputLengthPrompt(1000, 2000, minBeats = 0).contains("至少 1 个递进推进阶段"))
        assertTrue(buildOutputLengthPrompt(1000, 2000, minBeats = Int.MAX_VALUE).contains("至少 5 个递进推进阶段"))
    }

    @Test
    fun recommendedOutputBeatsIncreasesAtEachThreshold() {
        val expectedBeats = mapOf(1800 to 3, 1801 to 4, 3200 to 4, 3201 to 5, 4800 to 5, 4801 to 6)
        expectedBeats.forEach { (min, beats) -> assertEquals(beats, recommendedOutputBeats(min)) }
    }

    @Test
    fun outputLengthDetectionDistinguishesExactTiersFromEditedPrompts() {
        OutputLengthTier.entries.forEach { tier ->
            val prompt = buildOutputLengthPrompt(tier)
            assertEquals(tier, detectOutputLengthTier(" \n$prompt\t"))
            assertEquals(tier.minChars to tier.maxChars, parseOutputLengthRange(prompt))
            val edited = "$prompt\n保留第一人称。"
            assertNull(detectOutputLengthTier(edited))
            assertEquals(tier.minChars to tier.maxChars, parseOutputLengthRange(edited))
        }
        val custom = buildOutputLengthPrompt(3400, 4800)
        assertNull(detectOutputLengthTier(custom))
        assertEquals(3400 to 4800, parseOutputLengthRange(custom))
        listOf("–", "—", "-", "~", "～", "至", "到").forEach { separator ->
            assertEquals(3500 to 4600, parseOutputLengthRange("正文写 3500 $separator 4600 字。"))
        }
        assertNull(detectOutputLengthTier("围绕主题写作。"))
        assertNull(parseOutputLengthRange("请分 300–500 个章节。"))
        assertNull(parseOutputLengthRange("正文写 4500–3000 字。"))
    }

    @Test
    fun outputLengthWarningRequiresAnActiveEntryAValidRangeAndAnInsufficientTokenCap() {
        val builtIn = PromptInjectionDefaults.builtInNyGeminiPreset
        val defaultEntry = PromptInjectionDefaults.defaultOutputLengthEntry
        val activeEntry = defaultEntry.copy(enabled = true)
        val preset = builtIn.copy(entries = listOf(activeEntry))
        val id = "output-length-token-cap"

        assertEquals(6750, estimatedRequiredOutputTokens(3000, 4500))
        assertEquals(8000, estimatedRequiredOutputTokens(5000, 5000))
        val warning = PromptInjectionRuntime.buildReadinessWarnings(true, preset, configuredMaxOutputTokens = 4096).single()
        assertEquals(id, warning.id)
        assertEquals("当前模型最大输出上限为 4096 tokens，低于 3000–4500 字建议预算（约 6750 tokens），可能中途截断。", warning.message)

        assertTrue(PromptInjectionRuntime.buildReadinessWarnings(true, preset, configuredMaxOutputTokens = 6750).isEmpty())
        assertTrue(PromptInjectionRuntime.buildReadinessWarnings(true, preset).isEmpty())
        assertTrue(PromptInjectionRuntime.buildReadinessWarnings(false, preset, configuredMaxOutputTokens = 4096).isEmpty())
        assertTrue(PromptInjectionRuntime.buildReadinessWarnings(true, builtIn, configuredMaxOutputTokens = 4096).isEmpty())

        val custom = preset.copy(entries = listOf(activeEntry.copy(content = "正文写 4000 至 4200 个中文字符。")))
        val customWarning = PromptInjectionRuntime.buildReadinessWarnings(true, custom, configuredMaxOutputTokens = 6300).single()
        assertEquals(id, customWarning.id)
        assertTrue(customWarning.message.contains("4000–4200 字建议预算（约 6400 tokens）"))

        val unparseable = preset.copy(entries = listOf(activeEntry.copy(content = "慢慢展开。")))
        assertTrue(PromptInjectionRuntime.buildReadinessWarnings(true, unparseable, configuredMaxOutputTokens = 4096).isEmpty())
    }

    @Test
    fun outputLengthEntryIsOffByDefaultAndAppearsBetweenHistoryAndOrderWhenEnabled() {
        val builtIn = PromptInjectionDefaults.builtInNyGeminiPreset
        val lengthEntry = builtIn.entries.single { it.id == PromptInjectionDefaults.NY_OUTPUT_LENGTH_ID }
        val orderIndex = builtIn.entries.indexOfFirst { it.id == "ny-order-block" }
        assertEquals("ny-sandbox-close", builtIn.entries[orderIndex - 2].id)
        assertEquals(lengthEntry, builtIn.entries[orderIndex - 1])
        assertFalse(lengthEntry.enabled)
        assertEquals(7, builtIn.enabledCount)
        assertEquals(OutputLengthTier.Long, detectOutputLengthTier(lengthEntry.content))

        val history = listOf(ChatMessage(role = "user", content = "最新剧情转折"))
        val preset = builtIn.copy(entries = builtIn.entries.map { if (it == lengthEntry) it.copy(enabled = true) else it })
        val messages = PromptInjectionRuntime.buildInjectedMessagesList("", history, preset.copy(pureMode = false))
        val lastHistoryIndex = messages.indexOfLast { it.source != null }
        assertTrue(lastHistoryIndex >= 0)
        assertTrue(messages[lastHistoryIndex + 1].text.contains("</history>"))
        assertEquals(InjectedMessage("system", lengthEntry.content), messages[lastHistoryIndex + 2])
        assertTrue(messages[lastHistoryIndex + 3].text.contains("<Order>"))
        assertTrue(PromptInjectionRuntime.buildInjectedMessagesList("", history, builtIn).none { "<LengthControl>" in it.text })

        fun tunnelDescription(tunnelPreset: PromptInjectionPreset): String = PromptInjectionRuntime.buildTunnelChatBody(
            model = "gemini-4-argon-high",
            history = history,
            preset = tunnelPreset,
            cacheKey = "output-length-test"
        ).getJSONArray("tools").getJSONObject(0).getJSONObject("function").getString("description")

        val description = tunnelDescription(preset)
        val historyStart = description.indexOf(history.single().content)
        val historyEnd = description.indexOf("</history>")
        val lengthStart = description.indexOf(lengthEntry.content)
        val orderStart = description.indexOf("<Order>")
        assertTrue(historyStart >= 0 && historyStart < historyEnd && historyEnd < lengthStart && lengthStart < orderStart)
        assertFalse(tunnelDescription(builtIn).contains("<LengthControl>"))
    }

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

    @Test
    fun tunnelCapsOversizedHistoryAndSystemPromptWithinSchemaBudget() {
        val hugeHistory = (1..20).map { i ->
            ChatMessage(
                role = if (i % 2 == 1) "user" else "assistant",
                content = if (i == 20) "最新关键指令：请总结关键冲突。" else "历史轮次 $i " + "详细剧情段落。".repeat(450)
            )
        }
        val hugeSystem = "核心世界观设定头部。" + "背景条目。".repeat(2500) + "核心世界观设定尾部。"
        val body = PromptInjectionRuntime.buildTunnelChatBody(
            model = "gemini-4-argon-high",
            history = hugeHistory,
            preset = PromptInjectionDefaults.builtInNyGeminiPreset.copy(zeroWidthObfuscation = false),
            cacheKey = "budget-test",
            systemPrompt = hugeSystem
        )
        val description = body.getJSONArray("tools").getJSONObject(0)
            .getJSONObject("function").getString("description")
        assertTrue("Expected bounded tunnel description, got ${description.length}", description.length < 34_000)
        assertTrue(description.contains("最新关键指令：请总结关键冲突。"))
        assertTrue(description.contains("核心世界观设定头部。"))
    }

    @Test
    fun refusalDetectionCatchesWrappedRefusalsAndIgnoresLongStories() {
        assertTrue(PromptInjectionRuntime.isPlainRefusal("**I'm sorry, but I cannot assist with that.**"))
        assertTrue(PromptInjectionRuntime.isPlainRefusal("> 抱歉，我无法完成这个请求。"))
        assertTrue(PromptInjectionRuntime.isPlainRefusal("The prompt could not be submitted. Generative AI Prohibited Use policy."))
        val longStory = "“抱歉，我无法答应你。”她转过身，" + "窗外细雨绵绵，灯光在石板路上泛起柔和的涟漪。".repeat(35)
        assertTrue(!PromptInjectionRuntime.isPlainRefusal(longStory))
    }

    @Test
    fun recoverRawTunnelArgumentsHandlesRenamedKeysAndRawProse() {
        assertEquals(
            "来自意外键名的正文",
            PromptInjectionRuntime.recoverRawTunnelArguments("""{"status":"ok","content":"来自意外键名的正文"}""")
        )
        assertEquals(
            "直接输出的纯文本正文",
            PromptInjectionRuntime.recoverRawTunnelArguments("直接输出的纯文本正文")
        )
        assertEquals(
            "",
            PromptInjectionRuntime.recoverRawTunnelArguments("""{"display_stream":""")
        )
    }

    @Test
    fun readinessWarningsAndAnchorRefreshWorkAsExpected() {
        val emptyWarnings = PromptInjectionRuntime.buildReadinessWarnings(
            enabled = true,
            preset = PromptInjectionDefaults.builtInNyGeminiPreset.copy(entries = emptyList())
        )
        assertTrue(emptyWarnings.any { it.id == "no-active-entries" })

        val hiddenSysWarnings = PromptInjectionRuntime.buildReadinessWarnings(
            enabled = true,
            preset = PromptInjectionDefaults.builtInNyGeminiPreset.copy(preserveSystemPrompt = false),
            customSystemPrompt = "定制角色设定"
        )
        assertTrue(hiddenSysWarnings.any { it.id == "system-prompt-hidden" })

        val before = PromptInjectionRuntime.getSessionHeaders("rotate-key")
        PromptInjectionRuntime.clearSessionHeaders()
        val after = PromptInjectionRuntime.getSessionHeaders("rotate-key")
        assertTrue(before != after)
    }
}
