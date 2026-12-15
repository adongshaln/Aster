package com.adong.adchat

import android.content.ClipboardManager
import android.net.Uri
import java.io.File
import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.adong.adchat.data.*
import com.adong.adchat.ui.MainViewModel
import com.adong.adchat.ui.screens.ChatScreen
import com.adong.adchat.ui.theme.AsterTheme
import com.adong.adchat.ui.theme.LocalAsterMotionEnabled
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.TimeUnit

class ChatAuditUiTest {
    @get:Rule val rule = createAndroidComposeRule<SharedUiTestActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val search get() = rule.onNodeWithContentDescription("搜索关键词")
    private val input get() = rule.onNodeWithTag("chat-input")
    private lateinit var vm: MainViewModel

    private fun chat(dark: Boolean = false, motion: Boolean = false, history: List<ChatMessage> = emptyList(), url: String = "http://127.0.0.1") {
        rule.runOnUiThread {
            vm = ViewModelProvider(rule.activity)[MainViewModel::class.java]
        }
        rule.waitUntil(15_000) { vm.conversationsLoaded }
        rule.runOnUiThread {
            vm.setChatPromptInjectionEnabled(false)
            vm.newConversation()
            val profile = ApiProfile(id = "chat-audit", name = "本地走查", baseUrl = url,
                apiKey = "local-test", chatModel = if (url == "http://127.0.0.1") "gemini-3-test" else "audit-chat", autoResumeStream = false,
                cachedModels = (1..12).map { ApiModel("audit-model-$it") })
            vm.saveProfile(profile)
            vm.selectDefaultChatProfile(profile.id)
            if (history.isNotEmpty()) {
                val conversation = Conversation(title = "雨后散步", profileId = profile.id,
                    model = profile.chatModel, messages = history, titleSummarized = true)
                vm.conversations.add(conversation)
                vm.selectConversation(conversation.id)
            }
            val bar = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
            rule.activity.enableEdgeToEdge(statusBarStyle = bar, navigationBarStyle = bar)
            rule.activity.setContent {
                CompositionLocalProvider(LocalAsterMotionEnabled provides motion) {
                    AsterTheme(themeMode = if (dark) THEME_MODE_DARK else THEME_MODE_ASTER) {
                        ChatScreen(vm, {}, {})
                    }
                }
            }
        }
    }

    @Test fun editInPlaceCanCancelAndSaveWithoutForkingOrReplacingTheDraft() {
        val messages = listOf(ChatMessage(role = "user", content = "想去旧港"),
            ChatMessage(role = "assistant", content = "先往东走。"))
        chat(history = messages, motion = true)
        val before = rule.runOnIdle {
            vm.updateChatInput("未发送草稿")
            vm.activeConversationId to vm.conversations.size
        }
        val edit = rule.onNodeWithContentDescription("编辑")
        val field = rule.onNodeWithTag("chat-edit-text")
        edit.performClick()
        field.assertTextContains("想去旧港").performTextReplacement("取消的修改")
        rule.onNodeWithTag("chat-edit-cancel").performClick()
        field.assertDoesNotExist()
        rule.runOnIdle { assertEquals(messages, vm.messages.toList()) }
        rule.onNodeWithText("想去旧港").performTouchInput { longClick() }
        rule.onNodeWithText("从这里分叉").assertExists()
        rule.onNodeWithText("编辑").performClick()
        field.performTextReplacement("想去新港")
        capture("edit-in-place")
        rule.onNodeWithTag("chat-edit-save").performClick()
        field.assertDoesNotExist()
        rule.onNodeWithText("想去新港").assertExists()
        rule.onNodeWithText("先往东走。").assertExists()
        rule.runOnIdle {
            assertEquals(before, vm.activeConversationId to vm.conversations.size)
            assertEquals(messages.first().copy(content = "想去新港"), vm.messages.first())
            assertEquals(messages.last(), vm.messages.last())
            assertEquals("未发送草稿", vm.chatInput)
            assertFalse(vm.isChatLoading)
        }
    }

    @Test fun immersiveReadingChangesFontAndReturnsToTheSameDraft() {
        chat(history = history())
        rule.runOnIdle { vm.updateChatInput("还有一段草稿") }
        rule.onAllNodesWithText("Aster").onLast().performClick()
        rule.onNodeWithText("沉浸阅读").performClick()
        rule.onNodeWithContentDescription("放大字号").performClick()
        rule.onNodeWithContentDescription("缩小字号").performClick()
        capture("reader")
        rule.onNodeWithContentDescription("退出沉浸阅读").performClick()
        input.assertTextContains("还有一段草稿")
    }

    @Test fun temporaryChatRestoresTheOrdinaryDraftAndTheReplyMenu() {
        chat(history = history())
        rule.onNodeWithTag("chat-input").performTextInput("不要覆盖我的草稿")
        rule.onNodeWithContentDescription("对话操作").performClick()
        rule.onNodeWithText("临时对话").performClick()
        rule.waitUntil(10_000) { vm.isTemporaryChat }
        rule.runOnIdle { assertTrue(vm.messages.isEmpty() && vm.chatInput.isEmpty()) }
        rule.onNodeWithTag("chat-input").performTextInput("这行不保留")
        rule.onNodeWithContentDescription("结束临时对话").performClick()
        rule.onNodeWithTag("chat-input").assertTextContains("不要覆盖我的草稿")
        rule.onNodeWithTag("chat-messages").performScrollToIndex(vm.messages.size)
        rule.onAllNodesWithText("Aster").onLast().performClick()
        rule.onNodeWithText("从这里分叉").assertExists()
        rule.onNodeWithText("存为作品").assertExists()
    }

    @Test fun referencesCanBePreviewedExcludedAndRestoredFromComposer() {
        chat(history = history())
        val paper = ChatFileAttachment(name = "雨后散步.md", content = "沿着石桥走，下午三点出发。", mimeType = "text/plain")
        rule.runOnIdle { assertTrue(vm.appendReference(paper)) }
        rule.onNodeWithText("本轮资料 · 1").performClick()
        val check = rule.onNodeWithTag("reference-" + paper.id)
        check.assertIsOn()
        capture("turn-preview")
        check.performClick()
        rule.runOnIdle {
            assertTrue(vm.turn.selected.isEmpty())
            assertEquals(paper.content, vm.turn.documents.single().content)
        }
        capture("turn-materials")
        rule.onNodeWithText(paper.name).performClick()
        rule.onNodeWithText(paper.content).assertIsDisplayed()
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        check.assertIsOff().performClick()
        rule.onNodeWithText("完成").performScrollTo().performClick()
        rule.runOnIdle { assertEquals(paper.id, vm.turn.selected.single().id) }
    }

    private fun openSearch() {
        rule.onNodeWithContentDescription("对话操作").performClick()
        rule.onNodeWithText("会话内查找").performClick()
        rule.waitUntil(5_000) {
            rule.onAllNodes(hasContentDescription("搜索关键词") and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        search.assertIsFocused()
    }

    private fun history() = listOf(
        ChatMessage(role = "user", content = "沿着河岸散步，怎么走？"),
        ChatMessage(role = "assistant", content = "先经过河岸，再走上石桥。\n\n" + "树荫里有一条小路。\n\n".repeat(35) + "沿路的终点是白塔。"),
        ChatMessage(role = "user", content = "第二段呢？"),
        ChatMessage(role = "assistant", profileName = "本地走查", model = "gemini-test",
            content = "## 雨后的街道\n\n<n>沈青</n>沿着河岸往东走。\n\n> 到了桥头，抬头看看钟楼。",
            previousContent = "上一版：<n>沈\u200b青</n>遇见*+-林晚*+-。")
    )

    @Test fun searchNavigatesClearsAndYieldsToBackAndComposer() {
        chat(history = history())
        openSearch()
        rule.onNodeWithText("0/0").assertDoesNotExist()
        rule.onNodeWithText("无匹配").assertDoesNotExist()
        search.performTextInput("迷路")
        rule.onNodeWithText("无匹配").assertIsDisplayed()
        rule.onNodeWithContentDescription("下一条命中").assertIsNotEnabled()
        rule.onNodeWithContentDescription("清空关键词").performClick()
        search.performTextInput("河岸")
        rule.onNodeWithText("3/3").assertIsDisplayed()
        rule.onNodeWithContentDescription("上一条命中").performClick()
        rule.onNodeWithText("2/3").assertIsDisplayed()
        val firstLine = rule.onNodeWithText("先经过河岸，再走上石桥。").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(firstLine.top >= search.getUnclippedBoundsInRoot().bottom)
        assertTrue(firstLine.bottom <= input.getUnclippedBoundsInRoot().top)
        capture("search-light")
        search.performTextReplacement("白塔")
        rule.onNode(hasText("白塔", substring = true) and hasText("…", substring = true)).assertIsDisplayed()
        search.performTextReplacement("河岸")
        rule.onNodeWithContentDescription("上一条命中").performClick()
        rule.onNodeWithContentDescription("下一条命中").performClick()
        rule.onNodeWithText("3/3").assertIsDisplayed()
        rule.waitUntil(5_000) { ViewCompat.getRootWindowInsets(rule.activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true }
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        rule.waitUntil(5_000) { rule.onAllNodesWithContentDescription("搜索关键词").fetchSemanticsNodes().isEmpty() }
        openSearch()
        input.performClick().performTextInput("保留输入焦点")
        search.assertDoesNotExist()
        input.assertIsFocused().assertTextContains("保留输入焦点")
    }

    @Test fun darkHistoryActionsAndPreviousVersionClearTheComposer() {
        chat(dark = true, history = history())
        val copy = rule.onAllNodesWithContentDescription("复制").onLast().getUnclippedBoundsInRoot()
        for (name in listOf("引用追问", "重新生成", "详情")) {
            val action = rule.onAllNodesWithContentDescription(name).onLast().assertIsDisplayed().getUnclippedBoundsInRoot()
            assertEquals(copy.top, action.top)
        }
        val nav = rule.onNodeWithContentDescription("回到上一个提问").getUnclippedBoundsInRoot()
        for (fork in rule.onAllNodesWithContentDescription("分叉").fetchSemanticsNodes()) {
            assertTrue(fork.boundsInRoot.right / rule.density.density <= nav.left.value)
        }
        capture("actions-dark")
        rule.onAllNodesWithContentDescription("详情").onLast().performClick()
        rule.onNodeWithContentDescription("查看上一版").performScrollTo().performClick()
        val previous = rule.onNodeWithText("上一版：沈青遇见林晚。").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(previous.bottom <= rule.onNodeWithTag("chat-composer").getUnclippedBoundsInRoot().top)
        capture("previous-dark")
        openSearch()
        search.performTextInput("河岸")
        capture("search-dark")
        rule.onNodeWithContentDescription("新建对话").performClick()
        search.assertDoesNotExist()
        input.assertTextContains("")
    }

    @Test fun streamedTurnCanStopContinueRegenerateAndRetryWithoutAutomaticReplay() {
        MockWebServer().use { server ->
            server.start()
            val chunk = event("已保留的回复。", "先核对问题。")
            server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream")
                .setBody(chunk + event("再看一段。").repeat(100)).throttleBody(chunk.toByteArray().size.toLong(), 350, TimeUnit.MILLISECONDS))
            chat(url = server.url("/").toString())
            val mascot = rule.onNodeWithContentDescription("Aster 迎宾吉祥物 Clawd")
            val wardrobe = com.adong.adchat.ui.clawd.ClawdGreetingLookStore(rule.activity)
            val previous = wardrobe.loadPinnedLook()
            mascot.performTouchInput { swipeRight() }
            rule.waitUntil(5_000) { wardrobe.loadPinnedLook() != previous }
            capture("welcome-light")
            input.performClick().performTextInput("请帮我安排散步路线。")
            rule.onNodeWithContentDescription("发送").assertIsEnabled().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            rule.waitUntil(10_000) { vm.messages.lastOrNull()?.content?.isNotBlank() == true }
            rule.runOnIdle { assertTrue(vm.messages.last().content, vm.messages.last().content.contains("已保留")) }
            rule.onNodeWithContentDescription("停止生成").performClick()
            rule.waitUntil(5_000) { vm.messages.lastOrNull()?.isStopped == true }
            rule.runOnIdle {
                assertTrue(vm.messages.last().reasoning.contains("核对"))
                assertTrue(vm.messages.last().content.contains("已保留"))
                assertEquals(1, server.requestCount)
            }
            rule.onNodeWithText("已思考", substring = true).performClick()
            rule.onNodeWithText("先核对问题。").assertIsDisplayed()
            capture("stopped-light")
            server.enqueue(answer("从钟楼继续。"))
            rule.onNodeWithContentDescription("继续生成").performClick()
            rule.waitUntil(5_000) { !vm.isChatLoading }
            rule.onNodeWithText("从钟楼继续。").assertIsDisplayed()
            server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":{"message":"模型暂不可用"}}"""))
            rule.onNodeWithContentDescription("重新生成").performClick()
            rule.waitUntil(5_000) { vm.messages.lastOrNull()?.isError == true }
            rule.runOnIdle { assertEquals(3, server.requestCount) }
            rule.onNodeWithText("未收到有效回复", substring = true).assertIsDisplayed()
            capture("error-light")
            server.enqueue(answer("## 河岸\n\n| 人物 | 方向 |\n| --- | --- |\n| <n>沈青</n> | 向东 |"))
            rule.onNodeWithContentDescription("重试").performClick()
            rule.waitUntil(5_000) { !vm.isChatLoading }
            rule.onAllNodesWithContentDescription("重新生成").onLast().assertIsDisplayed()
            capture("table-light")
            rule.onNodeWithContentDescription("复制表格").performClick()
            rule.onNodeWithContentDescription("已复制表格").assertIsDisplayed()
            rule.runOnIdle {
                val clip = rule.activity.getSystemService(ClipboardManager::class.java).primaryClip
                assertEquals("人物\t方向\n沈青\t向东", clip?.getItemAt(0)?.text.toString())
                assertEquals(4, server.requestCount)
                assertEquals("从钟楼继续。", vm.messages.last().previousContent)
            }
        }
    }

    @Test fun fourImagesAndMultilineDraftStayWithTheSourceWhenForking() {
        chat(history = history())
        val source = requireNotNull(vm.activeConversationId)
        val draft = (1..8).joinToString("\n") { "第 $it 段散步笔记" }
        val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        val files = (1..4).map { number ->
            bitmap.eraseColor(android.graphics.Color.rgb(130 + number * 15, 132, 100))
            File(rule.activity.cacheDir, "walk-$number.png").also { file ->
                file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        bitmap.recycle()
        try {
            rule.runOnIdle { vm.attachChatImages(files.map(Uri::fromFile)) }
            rule.waitUntil(10_000) { vm.chatAttachments.size == 4 }
            input.performClick().performTextInput(draft)
            input.assertTextContains(draft)
            capture("draft-images-light")
            rule.onNodeWithContentDescription("展开草稿").performClick()
            rule.onNodeWithTag("chat-expanded-input").assertTextContains(draft)
            rule.onNodeWithContentDescription("收起草稿").performClick()
            input.performClick()
            rule.waitUntil(10_000) {
                ViewCompat.getRootWindowInsets(rule.activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true
            }
            rule.onNodeWithContentDescription("选择思考强度").assertIsDisplayed().performClick()
            rule.onNodeWithTag("reasoning-popover").assertIsDisplayed()
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            input.performClick()
            rule.onNodeWithContentDescription("上下文设置").performClick()
            rule.onNodeWithText("上下文预算").assertIsDisplayed()
            rule.onNodeWithContentDescription("关闭").performClick()
            openSearch()
            search.performTextInput("河岸")
            rule.onNodeWithTag("chat-messages").performScrollToIndex(vm.messages.size)
            capture("fork-before")
            rule.onAllNodesWithContentDescription("详情").onLast().performClick()
            rule.waitUntil(10_000) {
                ViewCompat.getRootWindowInsets(rule.activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) != true
            }
            capture("fork-after")
            rule.onAllNodesWithContentDescription("分叉").onLast().assertIsDisplayed().performClick()
            search.assertDoesNotExist()
            rule.runOnIdle {
                assertNotEquals(source, vm.activeConversationId)
                assertTrue(vm.chatAttachments.isEmpty())
                assertEquals("", vm.chatInput)
            }
            rule.onNodeWithText("沈青沿着河岸往东走。").assertIsDisplayed()
            rule.runOnIdle { vm.selectConversation(source) }
            input.assertTextContains(draft)
            rule.runOnIdle { assertEquals(files.map { Uri.fromFile(it).toString() }, vm.chatAttachments.map { it.uri }) }
        } finally {
            files.forEach(File::delete)
        }
    }

    @Test fun sheetBodyFlingsAndModelSearchKeepThePanelOpen() {
        chat(dark = true, history = history())
        rule.onNodeWithContentDescription("输入选项").performClick()
        rule.onNodeWithText("添加内容").performTouchInput { swipeDown() }
        rule.onNodeWithText("高级工具", substring = true).performScrollTo().performClick()
        rule.onNodeWithText("提示词按需注入").performScrollTo().performClick()
        val heading = rule.onNodeWithText("按需注入条目").performScrollTo().getUnclippedBoundsInRoot()
        assertTrue((heading.right - heading.left) > (heading.bottom - heading.top) * 3)
        rule.onNodeWithText("1500–2500 字").performScrollTo().performClick()
        val custom = rule.onNodeWithText("自定义").performScrollTo()
        capture("tiers-dark")
        custom.performClick()
        rule.onNodeWithText("自定义输出字数区间").assertIsDisplayed()
        capture("length-dark")
        rule.onNodeWithText("取消").performClick()
        rule.onNodeWithContentDescription("关闭").performClick()
        rule.onNodeWithTag("conversation-model-selector").performClick()
        rule.onNodeWithText("可用模型").performTouchInput { swipeDown() }
        rule.onNodeWithText("搜索模型 ID").performTextInput("audit-model-12")
        rule.onNode(hasText("audit-model-12") and !hasSetTextAction()).assertIsDisplayed()
        rule.onNodeWithText("选择对话模型").assertIsDisplayed()
        capture("model-search-dark")
    }

    @Test fun switchingProvidersKeepsReorderedModelRowsApartDuringTheTransition() {
        chat(history = listOf(ChatMessage(role = "assistant", content = "选择下一轮使用的模型。")))
        val first = "switch-model-first"
        val second = "switch-model-second"
        // Keep the two providers next to each other even when a previous run has left
        // extra fixture profiles. Never repurpose an unrelated connection.
        val template = rule.runOnIdle { vm.profiles.first { it.id == "chat-audit" } }
        val profile = template.copy(id = "provider-order-a")
        val otherProfile = template.copy(id = "provider-order-b")
        try {
            rule.runOnIdle {
                vm.saveProfile(profile.copy(
                    name = "走查甲",
                    chatModel = first,
                    cachedModels = listOf(ApiModel(first, "甲服务"), ApiModel(second, "甲服务"),
                        ApiModel("model-alpha"), ApiModel("model-beta"), ApiModel("model-gamma"), ApiModel("model-delta"))
                ))
                vm.saveProfile(otherProfile.copy(
                    name = "走查乙",
                    chatModel = second,
                    cachedModels = listOf(ApiModel(second, "乙服务"), ApiModel(first, "乙服务"),
                        ApiModel("model-epsilon"), ApiModel("model-zeta"), ApiModel("model-eta"))
                ))
                vm.selectChatModel(profile.id, first)
            }
            rule.onNodeWithTag("conversation-model-selector").performClick()
            val providerA = rule.onNode(hasText("走查甲") and hasClickAction())
            val providerB = rule.onNode(hasText("走查乙") and hasClickAction()).assertIsDisplayed()

            rule.mainClock.autoAdvance = false
            try {
                repeat(3) {
                    for ((provider, order) in listOf(providerB to (second to first), providerA to (first to second))) {
                        provider.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
                        rule.mainClock.advanceTimeByFrame()
                        rule.mainClock.advanceTimeByFrame()
                        val top = rule.onNodeWithContentDescription(order.first).getUnclippedBoundsInRoot()
                        val bottom = rule.onNodeWithContentDescription(order.second).getUnclippedBoundsInRoot()
                        assertTrue("Rows from the selected provider must be laid out in order: $top $bottom",
                            top.bottom <= bottom.top)
                    }
                }
            } finally {
                rule.mainClock.autoAdvance = true
            }
            providerB.performClick()
            capture("provider-switch")
            rule.onNodeWithContentDescription(second).performClick()
            rule.waitUntil(5_000) { vm.chatProfile.name == "走查乙" && vm.chatProfile.chatModel == second }
            rule.onNodeWithText("选择对话模型").assertDoesNotExist()
        } finally {
            rule.runOnIdle {
                vm.selectChatModel(template.id, template.chatModel)
                vm.deleteProfile(otherProfile.id)
                vm.deleteProfile(profile.id)
            }
        }
    }

    @Test fun unnamedCodeCopiesTheFirstLineAndInlineFormatDoesNotBleedThrough() {
        val code = "hello\n<n>代码原文</n>\nfoo_bar_baz"
        chat(history = listOf(ChatMessage(role = "assistant", content =
            "**<n>林晚</n>** 来了。<n></n>\n\n```\n$code\n```")))
        rule.onNodeWithText("林晚 来了。").assertExists()
        rule.onNodeWithContentDescription("复制代码").performScrollTo().performClick()
        rule.runOnIdle {
            val clip = rule.activity.getSystemService(ClipboardManager::class.java).primaryClip
            assertEquals(code, clip?.getItemAt(0)?.text.toString())
        }
    }

    @Test fun codeCopiesWithoutTheLiveCursorAndCompletedCodeCanWrapAndExpand() {
        val code = (1..31).joinToString("\n") { "val sample$it = $it" }
        val message = ChatMessage(role = "assistant", content = "```kotlin\n$code", isStreaming = true)
        chat(history = listOf(message))
        rule.onNodeWithContentDescription("复制代码").performScrollTo().performClick()
        rule.runOnIdle {
            val clip = rule.activity.getSystemService(ClipboardManager::class.java).primaryClip
            assertEquals(code, clip?.getItemAt(0)?.text.toString())
            vm.messages[0] = message.copy(isStreaming = false, content = message.content + "\n```")
        }
        rule.onNodeWithText("换行").performScrollTo().performClick()
        rule.onNodeWithText("已换行").assertIsDisplayed()
        rule.onNodeWithText("展开全部 31 行代码").performScrollTo().performClick()
        // Scroll the complete block above the floating composer before tapping its last row.
        rule.onNodeWithTag("chat-messages").performScrollToIndex(vm.messages.size)
        val collapse = rule.onNodeWithText("收起长代码").assertIsDisplayed()
        assertTrue(collapse.getUnclippedBoundsInRoot().bottom <= input.getUnclippedBoundsInRoot().top)
        collapse.performClick()
        rule.onNodeWithText("展开全部 31 行代码").assertExists()
    }

    @Test fun overBudgetTurnWaitsForExplicitRetryAfterContextAdjustment() {
        MockWebServer().use { server ->
            server.start()
            chat(dark = true, url = server.url("/").toString())
            rule.runOnIdle {
                vm.setModelContextLimits(vm.chatProfile.id, vm.chatProfile.chatModel, ModelContextLimits(4096, 2500))
                vm.updateChatInput("沿河散步。".repeat(800))
            }
            rule.onNodeWithContentDescription("发送").performClick()
            rule.waitUntil(10_000) { vm.messages.lastOrNull()?.isError == true }
            val adjust = rule.onNodeWithContentDescription("调整上下文").performScrollTo()
            rule.onNodeWithText("调整后可手动重试").assertIsDisplayed()
            rule.onNodeWithText("未收到有效回复", substring = true).assertDoesNotExist()
            capture("budget-dark")
            adjust.performClick()
            rule.onNodeWithText("上下文窗口 · Token").performTextReplacement("65536")
            rule.onNodeWithText("应用").performClick()
            assertEquals(0, server.requestCount)
            server.enqueue(answer("已按新预算回答。"))
            rule.onNodeWithContentDescription("重试").performScrollTo().performClick()
            rule.waitUntil(10_000) { !vm.isChatLoading }
            rule.onNodeWithText("已按新预算回答。").assertIsDisplayed()
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun attachmentAndRemoteLightboxesZoomAndDismissFromTheReadingView() {
        MockWebServer().use { server ->
            val file = File(rule.activity.cacheDir, "river-path.png")
            val bitmap = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(android.graphics.Color.rgb(145, 165, 152))
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            try {
                server.start()
                repeat(2) {
                    server.enqueue(MockResponse().setHeader("Content-Type", "image/png").setBody(okio.Buffer().write(file.readBytes())))
                }
                chat(history = listOf(
                    ChatMessage(role = "user", content = "看看这条步道。", attachments = listOf(
                        ChatImageAttachment(uri = Uri.fromFile(file).toString(), name = "步道照片", width = 160, height = 120))),
                    ChatMessage(role = "assistant", content = "![河岸预览](${server.url("/river.png")})")
                ))
                for (name in listOf("步道照片", "河岸预览")) {
                    rule.onNodeWithContentDescription(name).performScrollTo().performClick()
                    rule.onNode(hasContentDescription(name) and hasAnyAncestor(isDialog())).assertIsDisplayed()
                    val viewport = rule.onNode(isDialog())
                    val close = rule.onNodeWithText("关闭").assertIsDisplayed()
                    viewport.performTouchInput {
                        val near = Offset(width * .08f, 0f)
                        val far = Offset(width * .28f, 0f)
                        pinch(center - near, center + near, center - far, center + far)
                    }
                    viewport.performTouchInput { swipe(center, Offset(center.x, height * .77f)) }
                    close.assertIsDisplayed()
                    viewport.performTouchInput { doubleClick() }
                    viewport.performTouchInput { swipe(center, Offset(center.x, height * .77f)) }
                    close.assertDoesNotExist()
                }
            } finally {
                file.delete()
            }
        }
    }

    @Test fun browsingDuringStreamingCanReturnToTheLiveReply() {
        MockWebServer().use { server ->
            server.start()
            val chunk = event("沿河向东，经过一座旧石桥。\n\n")
            server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream")
                .setBody(chunk.repeat(200)).throttleBody(chunk.toByteArray().size.toLong(), 200, TimeUnit.MILLISECONDS))
            chat(history = history(), url = server.url("/").toString())
            rule.runOnIdle { vm.updateChatInput("接着说。") }
            rule.onNodeWithContentDescription("发送").performClick()
            rule.waitUntil(10_000) { vm.messages.last().content.contains("石桥") }
            rule.onNodeWithTag("chat-messages").performTouchInput { swipeDown() }
            val follow = rule.onNodeWithContentDescription("跟随生成").assertIsDisplayed()
            val earlier = vm.messages.last().content.length
            rule.waitUntil(5_000) { vm.messages.last().content.length > earlier }
            follow.performClick()
            follow.assertDoesNotExist()
            rule.onNodeWithContentDescription("停止生成").performClick()
            rule.waitUntil(5_000) { !vm.isChatLoading }
        }
    }

    @Test fun clarificationWaitsForAnAnswerAndLeavesTheComposerReachable() {
        MockWebServer().use { server ->
            server.start()
            val args = JSONObject().put("question", "想从哪里开始？")
                .put("options", org.json.JSONArray(listOf("河岸", "钟楼")))
            val call = JSONObject().put("index", 0).put("id", "walk-start").put("type", "function")
                .put("function", JSONObject().put("name", "ask_user").put("arguments", args.toString()))
            val delta = JSONObject().put("tool_calls", org.json.JSONArray().put(call))
            server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody(
                """data: {"choices":[{"delta":$delta,"finish_reason":"tool_calls"}]}""" + "\n\ndata: [DONE]\n\n"))
            server.enqueue(answer("那就从河岸出发。"))
            chat(history = history(), url = server.url("/").toString())
            rule.runOnIdle { vm.updateChatInput("安排一段行程。") }
            rule.onNodeWithContentDescription("发送").performClick()
            rule.waitUntil(10_000) { vm.pendingQuestion != null }
            assertEquals(1, server.requestCount)
            val custom = rule.onNodeWithText("描述您的其他想法").assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue(custom.bottom < input.getUnclippedBoundsInRoot().top)
            capture("clarification-light")
            rule.onNodeWithText("河岸").performClick()
            rule.waitUntil(10_000) { !vm.isChatLoading }
            rule.onNodeWithText("那就从河岸出发。").assertIsDisplayed()
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun animatedStreamCompletesSplitNameAndMarkdownBlocks() {
        rule.mainClock.autoAdvance = false
        val turn = ChatMessage(role = "assistant", content = "## 河岸\n\n<n>沈", isStreaming = true)
        chat(dark = true, motion = true, history = listOf(turn))
        rule.mainClock.advanceTimeBy(640)
        rule.onNodeWithText("<n>", substring = true).assertDoesNotExist()
        rule.runOnUiThread { vm.messages[0] = turn.copy(content = "## 步道\n\n<n>沈") }
        rule.mainClock.advanceTimeBy(320)
        rule.onNodeWithText("步道").assertExists()
        val fragments = listOf("青</n>沿河走。\n\n", "> 过桥向东。\n\n", "- 路线\n  - 钟楼\n\n",
            "用 `walk()` 记录。\n\n", "```kotlin\nval steps = 3\n```\n\n", "| 方向 | 步数 |\n| --- | --- |\n| 东 | 3 |")
        for (fragment in fragments) {
            rule.runOnUiThread { vm.messages[0] = vm.messages[0].copy(content = vm.messages[0].content + fragment) }
            rule.mainClock.advanceTimeBy(320)
        }
        rule.runOnUiThread { vm.messages[0] = vm.messages[0].copy(isStreaming = false) }
        rule.mainClock.advanceTimeBy(1400)
        rule.onNodeWithText("沈青沿河走。").assertExists()
        rule.onNodeWithContentDescription("复制代码").assertExists()
        rule.onNodeWithContentDescription("复制表格").assertExists()
        rule.onNodeWithText("</n>", substring = true).assertDoesNotExist()
    }

    private fun event(content: String, reasoning: String = ""): String {
        val delta = JSONObject().put("content", content)
        if (reasoning.isNotEmpty()) delta.put("reasoning_content", reasoning)
        return "data: {\"choices\":[{\"delta\":$delta}]}\n\n"
    }

    private fun answer(text: String) = MockResponse().setHeader("Content-Type", "text/event-stream")
        .setBody(event(text) + """data: {"choices":[{"delta":{},"finish_reason":"stop"}]}""" + "\n\ndata: [DONE]\n\n")

    private fun capture(name: String) {
        val group = InstrumentationRegistry.getArguments().getString("auditScreens") ?: return
        rule.waitForIdle()
        instrumentation.waitForIdleSync()
        // The native IME and SurfaceFlinger can present a frame after Compose settles.
        android.os.SystemClock.sleep(400)
        val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        rule.activity.saveAuditPng(bitmap, "$name.png", group)
    }
}
