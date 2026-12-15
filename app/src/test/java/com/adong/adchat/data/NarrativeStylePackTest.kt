package com.adong.adchat.data

import android.os.Looper
import androidx.lifecycle.ViewModelStore
import com.adong.adchat.ui.MainViewModel
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.time.Duration
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@LooperMode(LooperMode.Mode.PAUSED)
class NarrativeStylePackTest {
    @get:org.junit.Rule val testKeys = com.adong.adchat.data.TestKeyStore()
    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun loadsAllFourBundledSectionsForBothVariantsWithoutDuplicatingWritingStyle() {
        NarrativeStylePackCatalog.clearCache()
        val v1 = NarrativeStylePackCatalog.load(context, NarrativeStyleVariant.Version1)
        val v2 = NarrativeStylePackCatalog.load(context, NarrativeStyleVariant.Version2)

        assertEquals(4, v1.sections.size)
        assertEquals(4, v2.sections.size)
        assertTrue(v1.totalChars > 14_000)
        assertTrue(v2.totalChars > 15_000)
        assertTrue(v1.estimatedTokens > 4_000)
        assertTrue(v2.estimatedTokens > 4_000)

        listOf(v1, v2).forEach { pack ->
            assertEquals(1, Regex("<Writing_style>").findAll(pack.combinedContent).count())
            assertTrue(pack.combinedContent.contains("</Writing_style>"))
            assertTrue(pack.combinedContent.contains("<B1_核心>"))
            assertTrue(pack.combinedContent.contains("<B1_素材>"))
            assertTrue(pack.combinedContent.contains("<B2>"))
            assertTrue(pack.combinedContent.contains("<B3>"))
            assertTrue(pack.combinedContent.contains("</B3>"))
        }

        assertTrue(v1.combinedContent.contains("格子裙"))
        assertFalse(v1.combinedContent.contains("小区公约第十二条"))
        assertTrue(v2.combinedContent.contains("小区公约第十二条"))
        assertFalse(v2.combinedContent.contains("格子裙"))
    }

    @Test
    fun storePersistsStylePackIndependentlyOfPromptInjectionMasterAndPreset() {
        val store = PromptInjectionStore(context)
        assertFalse(store.isNarrativeStylePackEnabled())
        assertEquals(NarrativeStyleVariant.DEFAULT, store.narrativeStylePackVariant())
        assertFalse(store.isEnabled())

        store.setNarrativeStylePackEnabled(true)
        store.setNarrativeStylePackVariant(NarrativeStyleVariant.Version1)

        val reloaded = PromptInjectionStore(context)
        assertTrue(reloaded.isNarrativeStylePackEnabled())
        assertEquals(NarrativeStyleVariant.Version1, reloaded.narrativeStylePackVariant())
        assertFalse(reloaded.isEnabled())

        // Resetting or exporting the Ny-Gemini preset must stay clean and not wipe or bloat with the style pack.
        val exported = reloaded.exportPresetJson()
        assertFalse(exported.contains("<Writing_style>"))
        reloaded.resetToDefault()
        assertTrue(reloaded.isNarrativeStylePackEnabled())
        assertEquals(NarrativeStyleVariant.Version1, reloaded.narrativeStylePackVariant())
    }

    @Test
    fun standaloneModeInjectsCleanDirectSystemPromptWithoutJailbreakOrTunnel() {
        val pack = NarrativeStylePackCatalog.load(context, NarrativeStyleVariant.Version2)
        val effective = PromptInjectionRuntime.resolveEffectivePreset(
            injectionEnabled = false,
            preset = PromptInjectionDefaults.builtInNyGeminiPreset,
            stylePack = pack
        )

        assertNotNull(effective)
        assertFalse(effective!!.pureMode)
        assertFalse(effective.zeroWidthObfuscation)
        assertTrue(effective.preserveSystemPrompt)
        assertEquals(1, effective.entries.size)
        assertEquals(NarrativeStylePackCatalog.ENTRY_ID, effective.entries.single().id)

        val messages = PromptInjectionRuntime.buildInjectedMessagesList(
            systemPrompt = "自定义设定：保持角色口吻。",
            history = listOf(ChatMessage(role = "user", content = "继续写这一段")),
            preset = effective
        )
        assertEquals(3, messages.size)
        assertEquals("system", messages[0].role)
        assertTrue(messages[0].text.contains("自定义设定"))
        assertEquals("system", messages[1].role)
        assertTrue(messages[1].text.contains("<Writing_style>"))
        assertTrue(messages[1].text.contains("</B3>"))
        assertEquals("user", messages[2].role)
        assertEquals("继续写这一段", messages[2].text)

        val joined = messages.joinToString("\n") { it.text }
        assertFalse(joined.contains("Editorial Approval"))
        assertFalse(joined.contains("【Reply directly】"))

        val preview = PromptInjectionRuntime.buildPipelinePreview(
            preset = PromptInjectionDefaults.builtInNyGeminiPreset,
            customSystemPrompt = "自定义设定",
            protocol = "chat",
            injectionEnabled = false,
            stylePack = pack
        )
        assertTrue(preview.transportLabel.contains("核心文风包独立直连"))
        assertTrue(preview.steps.any { it.positionLabel == "文风包" })
        assertTrue(preview.estimatedTokens >= pack.estimatedTokens)

        assertNull(
            PromptInjectionRuntime.resolveEffectivePreset(
                injectionEnabled = false,
                preset = PromptInjectionDefaults.builtInNyGeminiPreset,
                stylePack = null
            )
        )
    }

    @Test
    fun stitchedModePlacesStylePackBeforeHistorySandboxAndExpandsTunnelBudget() {
        val pack = NarrativeStylePackCatalog.load(context, NarrativeStyleVariant.Version2)
        val stitched = PromptInjectionRuntime.resolveEffectivePreset(
            injectionEnabled = true,
            preset = PromptInjectionDefaults.builtInNyGeminiPreset,
            stylePack = pack
        )!!

        val ids = stitched.entries.map { it.id }
        val antiPreachIdx = ids.indexOf("ny-anti-preach")
        val styleIdx = ids.indexOf(NarrativeStylePackCatalog.ENTRY_ID)
        val sandboxOpenIdx = ids.indexOf("ny-sandbox-open")
        assertTrue(antiPreachIdx in 0 until styleIdx)
        assertTrue(styleIdx < sandboxOpenIdx)

        val history = (1..8).flatMap { turn ->
            listOf(
                ChatMessage(role = "user", content = "第 $turn 轮用户输入：" + "细节描述".repeat(35)),
                ChatMessage(role = "assistant", content = "第 $turn 轮助手回复：" + "推进剧情".repeat(45))
            )
        } + ChatMessage(role = "user", content = "最新一轮指令：写清楚走廊里的细节")

        val worldEntries = listOf(
            PromptInjectionEntry(
                id = "wb-1",
                name = "蓝灯设定",
                role = "system",
                position = "before_history",
                content = "世界书条目内容。".repeat(900),
                enabled = true
            )
        )

        listOf(0, 1).forEach { retry ->
            val body = PromptInjectionRuntime.buildTunnelChatBody(
                model = "gemini-2.5-pro",
                history = history,
                preset = stitched,
                cacheKey = "style-tunnel-test",
                retryAttempt = retry,
                systemPrompt = "保留系统设定",
                worldEntries = worldEntries
            )
            val description = body.getJSONArray("tools")
                .getJSONObject(0)
                .getJSONObject("function")
                .getString("description")
            assertTrue("retry=$retry should keep <Writing_style>", description.contains("<Writing_style>"))
            assertTrue("retry=$retry should keep </B3>", description.contains("</B3>"))
            assertTrue("retry=$retry should keep worldbook", description.contains("世界书条目内容"))
            assertTrue("retry=$retry should keep latest user turn", description.contains("最新一轮指令：写清楚走廊里的细节"))
            assertTrue(
                "retry=$retry should place style pack before <history>",
                description.indexOf("<Writing_style>") < description.indexOf("<history>")
            )
        }

        val warnings = PromptInjectionRuntime.buildReadinessWarnings(
            enabled = true,
            preset = PromptInjectionDefaults.builtInNyGeminiPreset,
            protocol = "chat",
            worldEntryCount = 1,
            worldChars = worldEntries.sumOf { it.content.length },
            stylePack = pack
        )
        assertTrue(warnings.any { it.id == "tunnel-large-worldbook" && it.message.contains("核心文风包") })

        val noEntryWarnings = PromptInjectionRuntime.buildReadinessWarnings(
            enabled = true,
            preset = PromptInjectionDefaults.builtInNyGeminiPreset.copy(entries = emptyList()),
            stylePack = pack
        )
        assertFalse(noEntryWarnings.any { it.id == "no-active-entries" })
    }

    @Test
    fun standaloneStylePackSendsDirectlyAcrossOpenAiAnthropicAndResponsesProtocols() = runBlocking {
        val pack = NarrativeStylePackCatalog.load(context, NarrativeStyleVariant.Version2)
        val standalone = PromptInjectionRuntime.resolveEffectivePreset(
            injectionEnabled = false,
            preset = PromptInjectionDefaults.builtInNyGeminiPreset,
            stylePack = pack
        )!!
        val repo = ApiRepository()
        val server = MockWebServer()
        server.start()
        try {
            // 1. OpenAI Chat Completions
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "text/event-stream")
                    .setBody("data: {\"choices\":[{\"delta\":{\"content\":\"ok-chat\"}}]}\n\ndata: [DONE]\n\n")
            )
            val chatProfile = ApiProfile(
                id = "chat-p",
                name = "Chat",
                baseUrl = server.url("/").toString(),
                apiKey = "sk-test",
                chatModel = "gemini-2.5-pro",
                autoResumeStream = false
            )
            val chatOut = StringBuilder()
            repo.streamChat(
                profile = chatProfile,
                model = "gemini-2.5-pro",
                systemPrompt = "系统设定",
                history = listOf(ChatMessage(role = "user", content = "开始")),
                cacheKey = "k1",
                skillsAllowed = false,
                injectionPreset = standalone,
                onDelta = { chatOut.append(it) }
            )
            assertEquals("ok-chat", chatOut.toString())
            val chatReq = JSONObject(server.takeRequest().body.readUtf8())
            assertFalse("Standalone style pack must not invoke tunnel tools", chatReq.has("tools"))
            val chatMsgs = chatReq.getJSONArray("messages")
            val chatAll = (0 until chatMsgs.length()).joinToString("\n") { chatMsgs.getJSONObject(it).getString("content") }
            assertTrue(chatAll.contains("<Writing_style>"))
            assertTrue(chatAll.contains("</B3>"))
            assertFalse(chatAll.contains("【Reply directly】"))

            // 2. Anthropic Messages
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "text/event-stream")
                    .setBody(
                        "event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"ok-claude\"}}\n\n" +
                            "event: message_delta\ndata: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}\n\n" +
                            "event: message_stop\ndata: {\"type\":\"message_stop\"}\n\n"
                    )
            )
            val claudeProfile = ApiProfile(
                id = "claude-p",
                name = "Claude",
                baseUrl = server.url("/").toString(),
                apiKey = "sk-ant-test",
                chatModel = "claude-sonnet-4-5",
                apiFormat = API_FORMAT_ANTHROPIC,
                promptCacheEnabled = false,
                autoResumeStream = false
            )
            val claudeOut = StringBuilder()
            repo.streamChat(
                profile = claudeProfile,
                model = "claude-sonnet-4-5",
                systemPrompt = "系统设定",
                history = listOf(ChatMessage(role = "user", content = "开始")),
                cacheKey = "k2",
                skillsAllowed = false,
                injectionPreset = standalone,
                onDelta = { claudeOut.append(it) }
            )
            assertEquals("ok-claude", claudeOut.toString())
            val claudeReq = JSONObject(server.takeRequest().body.readUtf8())
            val claudeSys = claudeReq.get("system").toString()
            assertTrue(claudeSys.contains("<Writing_style>"))
            assertTrue(claudeSys.contains("</B3>"))

            // 3. OpenAI Responses
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "text/event-stream")
                    .setBody(
                        "event: response.output_text.delta\ndata: {\"type\":\"response.output_text.delta\",\"delta\":\"ok-resp\"}\n\n" +
                            "event: response.completed\ndata: {\"type\":\"response.completed\",\"response\":{\"id\":\"r1\",\"status\":\"completed\"}}\n\n"
                    )
            )
            val respProfile = ApiProfile(
                id = "resp-p",
                name = "Responses",
                baseUrl = server.url("/").toString(),
                apiKey = "sk-test",
                chatModel = "gpt-5.4",
                autoResumeStream = false
            )
            val respOut = StringBuilder()
            repo.streamChat(
                profile = respProfile,
                model = "gpt-5.4",
                systemPrompt = "系统设定",
                history = listOf(ChatMessage(role = "user", content = "开始")),
                cacheKey = "k3",
                skillsAllowed = false,
                injectionPreset = standalone,
                onDelta = { respOut.append(it) }
            )
            assertEquals("ok-resp", respOut.toString())
            val respReq = JSONObject(server.takeRequest().body.readUtf8())
            val respInst = respReq.getString("instructions")
            assertTrue(respInst.contains("<Writing_style>"))
            assertTrue(respInst.contains("</B3>"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun mainViewModelAccountsStylePackTokensAndSendsIndependently() {
        val server = MockWebServer().apply { start() }
        val store = ViewModelStore()
        try {
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "application/json")
                    .setBody("""{"choices":[{"message":{"content":"收到文风包"},"finish_reason":"stop"}]}""")
            )
            val profile = ApiProfile(
                id = "vm-style",
                baseUrl = server.url("/").toString(),
                apiKey = "sk-test",
                chatModel = "gemini-2.5-pro",
                suggestionModel = "",
                autoResumeStream = false
            )
            ConfigStore(context).save(
                AppConfig(profiles = listOf(profile), activeChatProfileId = "vm-style", activeImageProfileId = "vm-style")
            )
            val vm = MainViewModel(context).also { store.put("vm", it) }
            val startupDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8)
            while (!vm.conversationsLoaded && System.nanoTime() < startupDeadline) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25))
                Thread.sleep(10)
            }
            assertTrue(vm.conversationsLoaded)

            val baselineTokens = vm.contextUsage("").systemTokens
            vm.updateNarrativeStylePackEnabled(true)
            assertFalse(vm.promptInjectionEnabled)
            val enabledTokens = vm.contextUsage("").systemTokens
            assertTrue(
                "Expected enabled systemTokens ($enabledTokens) to exceed baseline ($baselineTokens) by pack tokens",
                enabledTokens - baselineTokens >= 4_000
            )

            vm.updateNarrativeStylePackVariant(NarrativeStyleVariant.Version1)
            assertTrue(vm.narrativeStylePack!!.combinedContent.contains("格子裙"))

            vm.sendMessage("写一段测试")
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8)
            while (System.nanoTime() < deadline && (vm.isChatLoading || server.requestCount < 1)) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25))
                Thread.sleep(10)
            }
            assertFalse(vm.isChatLoading)
            val req = JSONObject(server.takeRequest(1, TimeUnit.SECONDS)!!.body.readUtf8())
            assertFalse(req.toString().contains(PromptInjectionDefaults.NY_TUNNEL_TOOL_NAME))
            val msgs = req.getJSONArray("messages")
            val msgDump = (0 until msgs.length()).joinToString("\n") { msgs.getJSONObject(it).optString("content") }
            assertTrue(msgDump.contains("<Writing_style>"))
            assertTrue(msgDump.contains("格子裙"))
            assertTrue(msgDump.contains("</B3>"))
            assertFalse(msgDump.contains("Editorial Approval"))
        } finally {
            store.clear()
            shadowOf(Looper.getMainLooper()).idle()
            server.shutdown()
        }
    }
}
