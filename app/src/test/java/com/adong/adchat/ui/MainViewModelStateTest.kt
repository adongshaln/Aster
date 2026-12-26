package com.adong.adchat.ui

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import com.adong.adchat.data.ApiProfile
import com.adong.adchat.data.AppConfig
import com.adong.adchat.data.ArtworkStore
import com.adong.adchat.data.ChatCitation
import com.adong.adchat.data.ChatFileAttachment
import com.adong.adchat.data.ChatIllustration
import com.adong.adchat.data.ChatImageAttachment
import com.adong.adchat.data.ChatMessage
import com.adong.adchat.data.ChatSessionStore
import com.adong.adchat.data.ConfigStore
import com.adong.adchat.data.Conversation
import com.adong.adchat.data.ConversationStore
import com.adong.adchat.data.IllustrationStatus
import com.adong.adchat.data.InputSuggester
import com.adong.adchat.data.PromptInjectionEntry
import com.adong.adchat.data.PromptInjectionPreset
import com.adong.adchat.data.PromptInjectionStore
import kotlinx.coroutines.Job
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONObject
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.io.File
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@LooperMode(LooperMode.Mode.PAUSED)
class MainViewModelStateTest {
    @get:org.junit.Rule val testKeys = com.adong.adchat.data.TestKeyStore()
    private lateinit var application: Application
    private lateinit var server: MockWebServer
    private val stores = mutableListOf<ViewModelStore>()

    @Before fun setUp() {
        application = RuntimeEnvironment.getApplication()
        listOf("adchat_api_config", "adchat_conversations", "adchat_stream_recovery", "adchat_chat_session", "adchat_artworks")
            .forEach { application.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit() }
        server = MockWebServer().apply { start() }
        configure(suggestions = false)
    }

    @After fun tearDown() {
        stores.forEach(ViewModelStore::clear)
        shadowOf(Looper.getMainLooper()).idle()
        server.shutdown()
    }

    private fun requestBody(): JSONObject =
        JSONObject(requireNotNull(server.takeRequest(2, TimeUnit.SECONDS)).body.readUtf8())

    private fun useTestPreset() {
        PromptInjectionStore(application).apply {
            setEnabled(false)
            savePreset(PromptInjectionPreset(
                id = "test", name = "测试", description = "", pureMode = false, zeroWidthObfuscation = false,
                entries = listOf(PromptInjectionEntry(id = "style", name = "语言", content = "INJECTION_FIRST",
                    position = "before_history"))
            ))
        }
    }

    @Test fun manualRegenerationUsesFreshSystemAndInjectionSettingsOnEveryRequest() {
        useTestPreset()
        val vm = createViewModel()
        fun checkTurn(system: String, injection: String?) {
            await { !vm.isChatLoading }
            val sent = requestBody().getJSONArray("messages").toString()
            assertTrue(sent.contains("同一个问题"))
            assertTrue(sent.contains(system))
            for (marker in listOf("SYSTEM_A", "SYSTEM_B", "INJECTION_FIRST", "INJECTION_SECOND")) {
                assertEquals(marker, marker == system || marker == injection, sent.contains(marker))
            }
        }
        repeat(4) { server.enqueue(completion("第 ${it + 1} 次")) }
        vm.updateSystemPrompt("SYSTEM_A")
        vm.updateChatInput("同一个问题")
        vm.sendMessage()
        checkTurn("SYSTEM_A", null)
        vm.updateSystemPrompt("SYSTEM_B")
        vm.setChatPromptInjectionEnabled(true)
        vm.regenerateMessage(vm.messages.last().id)
        checkTurn("SYSTEM_B", "INJECTION_FIRST")
        vm.updatePromptInjectionEntry("style", "语言", "system", "before_history", "INJECTION_SECOND")
        vm.regenerateMessage(vm.messages.last().id)
        checkTurn("SYSTEM_B", "INJECTION_SECOND")
        vm.setChatPromptInjectionEnabled(false)
        vm.regenerateMessage(vm.messages.last().id)
        checkTurn("SYSTEM_B", null)
    }

    @Test fun manualRetryUsesNewModelAndInjectionWithoutSendingTheNextDraft() {
        useTestPreset()
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":{"message":"first attempt"}}"""))
        server.enqueue(completion("重试成功"))
        val vm = createViewModel()
        vm.updateChatInput("原问题")
        vm.sendMessage()
        await { !vm.isChatLoading }
        assertTrue(vm.messages.last().isError)
        assertFalse(requestBody().toString().contains("INJECTION_FIRST"))
        vm.updateChatInput("保留草稿")
        vm.selectChatModel("test", "gemini-second")
        vm.setChatPromptInjectionEnabled(true)
        vm.retryMessage(vm.messages.last().id)
        await { !vm.isChatLoading }
        val retry = requestBody()
        assertTrue(retry.toString().contains("INJECTION_FIRST"))
        assertTrue(retry.toString().contains("原问题"))
        assertFalse(retry.toString().contains("保留草稿"))
        assertEquals("gemini-second", retry.getString("model"))
        assertEquals("gemini-second", vm.messages.last().model)
        assertEquals("重试成功", vm.messages.last().content)
        assertEquals("保留草稿", vm.chatInput)
    }

    @Test fun manualRegenerationCanSwitchProviderAndRefreshTheDestinationGuard() {
        val vm = createViewModel()
        val other = vm.chatProfile.copy(id = "other", name = "另一服务", baseUrl = server.url("/other/").toString())
        assertTrue(vm.saveProfile(other))
        server.enqueue(completion("原回答"))
        server.enqueue(completion("新回答"))
        vm.updateChatInput("换个模型")
        vm.sendMessage()
        await { !vm.isChatLoading }
        requestBody()
        vm.selectChatModel("other", "gemini-new")
        vm.regenerateMessage(vm.messages.last().id)
        await { !vm.isChatLoading }
        val next = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
        assertTrue(next.path.orEmpty(), next.path.orEmpty().startsWith("/other/"))
        assertEquals("gemini-new", JSONObject(next.body.readUtf8()).getString("model"))
        val reply = vm.messages.last()
        assertEquals("原回答", reply.previousContent)
        assertEquals("other", reply.requestSelection?.profileId)
        assertTrue(reply.requestSelection!!.matches(other, null))
        assertTrue(vm.saveProfile(other.copy(baseUrl = server.url("/changed/").toString())))
        vm.regenerateMessage(reply.id)
        assertEquals(reply, vm.messages.last())
        assertFalse(vm.isChatLoading)
        assertEquals(2, server.requestCount)
    }

    @Test fun manualRegenerationFreezesTheNewInjectionBeforePreparingHistory() {
        useTestPreset()
        val vm = createViewModel()
        server.enqueue(completion("原回答"))
        server.enqueue(completion("新版"))
        vm.updateChatInput("原问题")
        vm.sendMessage()
        await { !vm.isChatLoading }
        requestBody()
        vm.setChatPromptInjectionEnabled(true)
        vm.regenerateMessage(vm.messages.last().id)
        // The next toggle is for a future submission, even if the current request is still preparing.
        vm.setChatPromptInjectionEnabled(false)
        await { !vm.isChatLoading }
        assertTrue(requestBody().toString().contains("INJECTION_FIRST"))
        assertFalse(vm.promptInjectionEnabled)
    }

    @Test fun manualRegenerationRespectsAnExplicitReturnToBaseAfterASingleTurnChoice() {
        val vm = createViewModel()
        server.enqueue(completion("原回答"))
        server.enqueue(completion("临时模型回答"))
        server.enqueue(completion("对话模型回答"))
        vm.updateChatInput("第一条")
        vm.sendMessage()
        await { !vm.isChatLoading }
        requestBody()
        val draft = ChatFileAttachment(name = "draft.txt", mimeType = "text/plain", content = "DO_NOT_SEND")
        assertTrue(vm.appendReference(draft))
        vm.selectTurnModel("test", "gemini-once")
        vm.regenerateMessage(vm.messages.last().id)
        await { !vm.isChatLoading }
        val once = requestBody()
        assertEquals("gemini-once", once.getString("model"))
        assertFalse(once.toString().contains("DO_NOT_SEND"))
        assertEquals("gemini-test", vm.turnProfile.chatModel)
        assertEquals(listOf(draft), vm.turn.selected)
        val previous = vm.messages.last()
        vm.selectChatModel("test", "gemini-test")
        assertEquals("gemini-once", vm.messages.last().model)
        assertEquals(previous.id, vm.messages.last().id)
        vm.regenerateMessage(previous.id)
        await { !vm.isChatLoading }
        assertEquals("gemini-test", requestBody().getString("model"))
        assertEquals(listOf(draft), vm.turn.selected)
    }

    @Test fun manualContinuationCanSwitchToResponsesAndEnableInjection() {
        useTestPreset()
        val vm = createViewModel()
        server.enqueue(completion("暂停在这里"))
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json")
            .setBody("""{"id":"resp_1","status":"completed","output":[{"type":"message","content":[{"type":"output_text","text":"继续"}]}]}"""))
        vm.updateChatInput("写一段故事")
        vm.sendMessage()
        await { !vm.isChatLoading }
        requestBody()
        val interrupted = vm.messages.last().copy(isInterrupted = true)
        vm.messages[vm.messages.lastIndex] = interrupted
        vm.setChatPromptInjectionEnabled(true)
        vm.selectChatModel("test", "gpt-5.4")
        vm.retryMessage(interrupted.id)
        await { !vm.isChatLoading }
        val next = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
        assertEquals("/v1/responses", next.path)
        val body = JSONObject(next.body.readUtf8())
        assertEquals("gpt-5.4", body.getString("model"))
        assertTrue(body.getString("instructions").contains("INJECTION_FIRST"))
        assertTrue(body.getJSONArray("input").toString().contains("暂停在这里"))
        assertEquals("继续", vm.messages.last().content)
        assertTrue(vm.messages[2].isContinuation)
    }

    @Test fun manualRetryDoesNotRemoveMessagesOrFallBackWhenOneOffServiceIsMissing() {
        val vm = createViewModel()
        server.enqueue(completion("保留原文"))
        vm.updateChatInput("只发往选中的服务")
        vm.sendMessage()
        await { !vm.isChatLoading }
        vm.selectTurnModel("missing", "not-available")
        val before = vm.messages.toList()
        vm.regenerateMessage(before.last().id)
        assertFalse(vm.isChatLoading)
        assertEquals(before, vm.messages.toList())
        assertEquals("missing", vm.turn.profileId)
        assertEquals(1, server.requestCount)
    }

    @Test fun manualRegenerationNeverSendsAnOldConversationToAnAutomaticFallback() {
        val vm = createViewModel()
        val fallback = vm.chatProfile.copy(id = "fallback", name = "备用服务", baseUrl = server.url("/backup/").toString())
        assertTrue(vm.saveProfile(fallback))
        server.enqueue(completion("保留回复"))
        vm.updateChatInput("服务私有内容")
        vm.sendMessage()
        await { !vm.isChatLoading }
        val before = vm.messages.toList()
        vm.deleteProfile("test")
        assertEquals("fallback", vm.chatProfile.id)
        vm.regenerateMessage(before.last().id)
        assertEquals(before, vm.messages.toList())
        assertFalse(vm.isChatLoading)
        assertEquals(1, server.requestCount)
    }

    @Test fun manualRegenerationOfTemporaryChatUsesItsOwnRouteAndSkipsGlobalInjection() {
        useTestPreset()
        val vm = createViewModel()
        server.enqueue(completion("第一次"))
        server.enqueue(completion("第二次"))
        vm.startTemporaryChat()
        vm.updateChatInput("临时提问")
        vm.sendMessage()
        await { !vm.isChatLoading }
        requestBody()
        vm.setChatPromptInjectionEnabled(true)
        vm.selectChatModel("test", "gemini-private")
        vm.regenerateMessage(vm.messages.last().id)
        await { !vm.isChatLoading }
        val second = requestBody()
        assertEquals("gemini-private", second.getString("model"))
        assertFalse(second.toString().contains("INJECTION_FIRST"))
        assertTrue(vm.conversations.isEmpty())
        vm.endTemporaryChat()
        assertEquals("gemini-test", vm.chatProfile.chatModel)
    }

    @Test fun manualRegenerationOfAFileUsesTheSelectedModelAndLeavesTheDraftInTheOriginalChat() {
        val vm = createViewModel()
        server.enqueue(completion("第一版"))
        server.enqueue(completion("第二版"))
        vm.updateChatInput("写一份文稿")
        vm.sendMessage()
        await { !vm.isChatLoading }
        requestBody()
        val originalId = requireNotNull(vm.activeConversationId)
        val file = ChatFileAttachment(name = "原件.txt", mimeType = "text/plain", content = "第一版文件")
        val reply = vm.messages.last().copy(generatedFiles = listOf(file))
        vm.messages[vm.messages.lastIndex] = reply
        vm.updateChatInput("不要重发这个草稿")
        vm.selectTurnModel("test", "gemini-branch")
        vm.regenerateMessage(reply.id)
        await { !vm.isChatLoading }
        val body = requestBody()
        assertNotEquals(originalId, vm.activeConversationId)
        assertEquals("gemini-branch", body.getString("model"))
        assertFalse(body.toString().contains("不要重发这个草稿"))
        assertEquals("第二版", vm.messages.last().content)
        vm.selectConversation(originalId)
        assertEquals("不要重发这个草稿", vm.chatInput)
        assertEquals("gemini-test", vm.turnProfile.chatModel)
        assertEquals(file, vm.messages.last().generatedFiles.single())
    }

    @Test fun regenerateImageOnlyTurnPreservesTheImageAndSendsANewRequest() {
        server.enqueue(completion("第二次回答"))
        val vm = createViewModel()
        val image = ChatImageAttachment(uri = "file:///original.jpg", name = "original.jpg", bytes = byteArrayOf(1, 2, 3))
        vm.messages += ChatMessage(id = 10, role = "user", content = "", attachments = listOf(image))
        vm.messages += ChatMessage(id = 11, role = "assistant", content = "第一次回答")
        vm.updateChatInput("下一轮的草稿")
        val draftImage = ChatImageAttachment(uri = "file:///draft.jpg", name = "draft.jpg")
        vm.chatAttachments += draftImage

        vm.regenerateMessage(11)

        await { !vm.isChatLoading && server.requestCount == 1 }
        val user = vm.messages.first()
        assertEquals("", user.content)
        assertEquals(image, user.attachments.single())
        assertEquals("第一次回答", vm.messages.last().previousContent)
        assertEquals("第二次回答", vm.messages.last().content)
        assertEquals("下一轮的草稿", vm.chatInput)
        assertEquals(listOf(draftImage), vm.chatAttachments)
        assertEquals("data:image/jpeg;base64,AQID", requestedImageUrl())
    }

    @Test fun unreportedImageSizeStopsReadingAtTheLimitAndReleasesTheComposer() {
        val limit = 20 * 1024 * 1024
        val uri = android.net.Uri.parse("content://chat-audit/unknown-size")
        var consumed = 0
        val stream = object : java.io.InputStream() {
            override fun read(): Int = error("Expected a buffered read")
            override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
                if (consumed >= limit * 2) return -1
                consumed += length
                return length
            }
        }
        shadowOf(application.contentResolver).registerInputStream(uri, stream)
        val vm = createViewModel()
        vm.attachChatImages(listOf(uri))
        await { !vm.isChatAttachmentLoading }
        assertEquals(limit + 1, consumed)
        assertTrue(vm.chatAttachments.isEmpty())
        assertEquals(0, server.requestCount)
    }

    @Test fun retryFailedImageOnlyTurnPreservesTheImage() {
        server.enqueue(completion("图片已收到"))
        val vm = createViewModel()
        val image = ChatImageAttachment(uri = "file:///retry.jpg", name = "retry.jpg", bytes = byteArrayOf(4, 5, 6))
        vm.messages += ChatMessage(id = 20, role = "user", content = "", attachments = listOf(image))
        vm.messages += ChatMessage(id = 21, role = "assistant", content = "连接失败", isError = true)

        vm.retryMessage(21)

        await { !vm.isChatLoading && server.requestCount == 1 }
        assertEquals(image, vm.messages.first().attachments.single())
        assertEquals("图片已收到", vm.messages.last().content)
        assertEquals("data:image/jpeg;base64,BAUG", requestedImageUrl())
    }

    @Test fun unreadableCurrentImageStopsTheWholeRequestEvenWhenSomeImagesAndTextAreAvailable() {
        val vm = createViewModel()
        val available = ChatImageAttachment(uri = "file:///available.jpg", name = "a.jpg", bytes = byteArrayOf(1, 2, 3))
        val missing = ChatImageAttachment(uri = "file:///missing.jpg", name = "b.jpg")
        vm.sendMessage("请比较两张图片", attachmentsOverride = listOf(available, missing))
        await { !vm.isChatLoading }
        assertEquals(0, server.requestCount)
        assertTrue(vm.messages.last().isError)
        assertTrue(vm.messages.last().failedBeforeDispatch)
        assertEquals(listOf(available, missing), vm.messages.first().attachments)
    }

    @Test fun failedImageRetryUsesTheOriginalPromptModelAndSizeWithoutReplacingTheCanvas() {
        val vm = createViewModel()
        vm.selectImageModel("test", "image-original")
        vm.drawPrompt = "有月亮的夜空"
        vm.imageSize = "1024x1024"
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":{"message":"参数不支持"}}"""))
        vm.generateImage()
        await { !vm.isImageLoading && vm.failedImageTasks.isNotEmpty() }
        val task = vm.failedImageTasks.single()
        assertEquals(1, server.requestCount)
        vm.drawPrompt = "下一幅图的草稿"
        vm.imageSize = "1536x1024"
        vm.selectImageModel("test", "image-next")
        server.enqueue(MockResponse().setBody("""{"data":[{"b64_json":"AQID"}]}"""))
        vm.retryImageTask(task.task.id)
        await { !vm.isImageLoading && vm.images.isNotEmpty() }
        assertTrue(vm.failedImageTasks.isEmpty())
        assertEquals(2, server.requestCount)
        val first = server.takeRequest(1, TimeUnit.SECONDS)!!.body.readUtf8()
        assertEquals(first, server.takeRequest(1, TimeUnit.SECONDS)!!.body.readUtf8())
        assertEquals("有月亮的夜空", vm.images.first().prompt)
        assertEquals("image-original", vm.images.first().model)
        assertEquals("下一幅图的草稿", vm.drawPrompt)
        assertEquals("1536x1024", vm.imageSize)
        assertEquals("image-next", vm.imageProfile.imageModel)
    }

    @Test fun editingFirstTurnKeepsConversationHistoryMaterialsAndUnsentDraft() {
        val image = ChatImageAttachment(id = "original-image", uri = "file:///original.jpg", name = "original.jpg")
        val old = Conversation(id = "conversation", title = "原对话", profileId = "test", model = "gemini-test", messages = listOf(
            ChatMessage(id = 30, role = "user", content = "准备编辑的问题", attachments = listOf(image)),
            ChatMessage(id = 31, role = "assistant", content = "旧回答")
        ))
        ConversationStore(application).save(listOf(old))
        val vm = createViewModel()
        vm.updateChatInput("未发送的其他草稿")
        vm.chatAttachments += ChatImageAttachment(uri = "file:///other.jpg", name = "other.jpg")

        val before = vm.messages.toList()
        val newContent = "修改后的问题"
        assertTrue(vm.editUserMessage(30, newContent, old.id, before.first().content))
        val expected = before.toMutableList().apply { this[0] = first().copy(content = newContent) }
        assertEquals(expected, vm.messages.toList())
        assertEquals(listOf(image), vm.messages.first().attachments)
        assertEquals(old.id, vm.activeConversationId)
        assertEquals(1, vm.conversations.size)
        assertEquals("未发送的其他草稿", vm.chatInput)
        assertEquals("other.jpg", vm.chatAttachments.single().name)
        assertEquals(0, server.requestCount)
        await { idle(vm) }
        val disk = ConversationStore(application).load().single()
        assertEquals(old.id, disk.id)
        assertEquals(expected, disk.messages)
        assertEquals(old.title, disk.title)
        assertEquals("未发送的其他草稿", ChatSessionStore(application).load().drafts[old.id])
        val restored = createViewModel()
        assertEquals(old.id, restored.activeConversationId)
        assertEquals(expected, restored.messages.toList())
        assertEquals("gemini-test", restored.chatProfile.chatModel)
        assertEquals("未发送的其他草稿", restored.chatInput)
        assertEquals("other.jpg", restored.chatAttachments.single().name)
    }

    @Test fun rejectedEditsLeaveStaleOrBusyMessagesUnchanged() {
        val original = savedConversationWithDraft()
        val vm = createViewModel()
        assertFalse(vm.editUserMessage(100, "   "))
        assertFalse(vm.editUserMessage(100, "错误会话", "another"))
        assertFalse(vm.editUserMessage(100, "过期", original.id, "不同的内容"))
        assertFalse(vm.editUserMessage(101, "助手消息"))
        assertFalse(vm.editUserMessage(999, "不存在"))
        assertEquals(original.messages, vm.messages.toList())
        assertEquals(0, server.requestCount)
        server.enqueue(completion("回答").setBodyDelay(220, TimeUnit.MILLISECONDS))
        vm.sendMessage("生成中")
        assertFalse(vm.editUserMessage(100, "并发修改"))
        await { !vm.isChatLoading }
        assertEquals("原问题", vm.messages.first().content)
        assertEquals(1, server.requestCount)
    }

    @Test fun indirectNavigationNeverDiscardsTemporaryContent() {
        val source = savedConversationWithDraft()
        val vm = createViewModel()
        val before = vm.chatInput
        vm.startTemporaryChat()
        assertFalse(vm.hasTemporaryContent)
        vm.updateChatInput("临时想法")
        vm.selectConversation(source.id)
        vm.newConversation()
        vm.openConversationAtMessage(source.id, source.messages.first().id)
        assertTrue(vm.isTemporaryChat)
        assertTrue(vm.hasTemporaryContent)
        assertNull(vm.pendingScrollToMessageId)
        assertEquals("临时想法", vm.chatInput)
        vm.updateChatInput("")
        vm.messages.add(ChatMessage(role = "user", content = "还在这里"))
        vm.newConversation()
        assertEquals("还在这里", vm.messages.single().content)
        vm.endTemporaryChat()
        assertFalse(vm.hasTemporaryContent)
        assertEquals(before, vm.chatInput)
        assertEquals(0, server.requestCount)
    }

    @Test fun editingATemporaryChatIsInMemoryOnly() {
        val source = savedConversationWithDraft()
        val vm = createViewModel()
        vm.startTemporaryChat()
        val material = ChatFileAttachment(name = "手记", mimeType = "text/plain", content = "仅本轮")
        val message = ChatMessage(role = "user", content = "问题", references = listOf(material))
        vm.messages.add(message)
        vm.updateChatInput("保留临时草稿")
        assertTrue(vm.editUserMessage(message.id, "新的问题"))
        assertEquals(message.copy(content = "新的问题"), vm.messages.single())
        assertEquals("保留临时草稿", vm.chatInput)
        vm.endTemporaryChat()
        await { idle(vm) }
        assertEquals(source.messages, vm.messages.toList())
        assertEquals(source.messages, ConversationStore(application).load().single().messages)
        assertEquals(0, server.requestCount)
    }

    @Test fun doesNotRequestSuggestionWhenUserHasAlreadyStartedTheirNextDraft() {
        configure(suggestions = true)
        server.enqueue(completion("回答").setBodyDelay(150, TimeUnit.MILLISECONDS))
        server.enqueue(completion("旧预测"))
        val vm = createViewModel()
        vm.updateChatInput("问题")
        vm.sendMessage()
        vm.updateChatInput("我正在输入下一个问题")

        await { !vm.isChatLoading && idle(vm) }

        assertEquals(1, server.requestCount)
        assertNull(vm.inputSuggestion)
        assertEquals("我正在输入下一个问题", vm.chatInput)
    }

    @Test fun typingThenClearingDraftInvalidatesAnInFlightSuggestion() {
        configure(suggestions = true)
        server.enqueue(completion("回答"))
        server.enqueue(completion("请给一个带注释的缓存示例").setBodyDelay(300, TimeUnit.MILLISECONDS))
        val vm = createViewModel()
        vm.updateChatInput("问题")
        vm.sendMessage()
        await { server.requestCount == 2 }

        vm.updateChatInput("新输入")
        vm.updateChatInput("")
        await { idle(vm) }

        assertNull(vm.inputSuggestion)
    }

    @Test fun sendsVisibleSuggestionOnceAsUserTextAndInvalidatesTheNextOneWhenItsModelChanges() {
        configure(suggestions = true)
        val suggestion = "请给一个带注释的缓存示例"
        val suggestionRequests = AtomicInteger()
        val releaseOldSuggestion = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (!request.body.readUtf8().contains(InputSuggester.SUGGESTION_PLACEHOLDER)) return completion("可以按层设计缓存。")
                return if (suggestionRequests.incrementAndGet() == 1) completion(suggestion) else {
                    releaseOldSuggestion.await(8, TimeUnit.SECONDS)
                    completion("请说明缓存失效时如何回退")
                }
            }
        }
        val vm = createViewModel()
        try {
            vm.sendMessage("帮我设计一个缓存方案")
            await { vm.inputSuggestion == suggestion }
            assertEquals("", vm.chatInput)

            vm.sendInputSuggestion()
            vm.sendInputSuggestion()

            assertNull(vm.inputSuggestion)
            assertEquals("", vm.chatInput)
            assertEquals(listOf("帮我设计一个缓存方案", suggestion), vm.messages.filter { it.role == "user" }.map { it.content })
            assertFalse(vm.messages.last { it.role == "user" }.isContinuation)
            await { suggestionRequests.get() == 2 }
            vm.selectSuggestionModel("test", "replacement-model")
            releaseOldSuggestion.countDown()
            await { idle(vm) }
            assertNull(vm.inputSuggestion)
            assertEquals(4, server.requestCount)

            vm.selectSuggestionModel("test", "")
            vm.sendInputSuggestion()
            assertEquals("", ConfigStore(application).load().suggestionProfile().suggestionModel)
            assertEquals("已关闭输入建议", vm.notice)
            assertEquals(4, server.requestCount)
        } finally {
            releaseOldSuggestion.countDown()
        }
    }

    @Test fun anotherReplyDoesNotDuplicateAnInFlightTitleSummary() {
        val titleRequests = AtomicInteger()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return if (request.body.readUtf8().contains("根据对话写一个不超过16个字")) {
                    titleRequests.incrementAndGet()
                    completion("自动标题").setBodyDelay(500, TimeUnit.MILLISECONDS)
                } else completion("回复")
            }
        }
        val vm = createViewModel()
        repeat(2) { turn ->
            vm.messages += ChatMessage(role = "user", content = "问题$turn")
            vm.messages += ChatMessage(role = "assistant", content = "回答$turn")
        }
        vm.sendMessage("第三轮")
        await { !vm.isChatLoading && titleRequests.get() == 1 }
        vm.sendMessage("第四轮")
        await { !vm.isChatLoading && idle(vm) }

        assertEquals(1, titleRequests.get())
        assertEquals(3, server.requestCount)
        assertEquals("自动标题", vm.conversations.single().title)
    }

    @Test fun changingDefaultProfilePreservesHistoricalRouteAndDraftForItsNextVisit() {
        val config = ConfigStore(application).load()
        val nextProfile = config.chatProfile().copy(id = "next-profile", name = "另一个接口", chatModel = "next-model")
        ConfigStore(application).save(config.copy(profiles = config.profiles + nextProfile))
        val old = savedConversationWithDraft()
        val vm = createViewModel()
        val draftImage = ChatImageAttachment(uri = "file:///draft.jpg", name = "draft.jpg")
        vm.chatAttachments += draftImage

        vm.selectDefaultChatProfile(nextProfile.id)

        assertEquals(nextProfile.id, ConfigStore(application).load().chatProfile().id)
        assertEquals(old.id, vm.activeConversationId)
        assertEquals(old.profileId, vm.chatProfile.id)
        assertEquals(old.model, vm.chatProfile.chatModel)
        assertEquals(old.messages, vm.messages.toList())
        assertEquals("历史会话的未发送草稿", vm.chatInput)
        assertEquals(listOf(draftImage), vm.chatAttachments)
        assertEquals(old, ConversationStore(application).load().single())

        vm.newConversation()
        assertNull(vm.activeConversationId)
        assertEquals(nextProfile.id, vm.chatProfile.id)
        assertEquals(nextProfile.chatModel, vm.chatProfile.chatModel)
        assertEquals("新会话的未发送草稿", vm.chatInput)

        vm.selectConversation(old.id)
        assertEquals(old.model, vm.chatProfile.chatModel)
        assertEquals("历史会话的未发送草稿", vm.chatInput)
        assertEquals(0, server.requestCount)
    }

    @Test fun changingDefaultModelOnTheHistoricalProfileOnlyAffectsNewConversations() {
        val old = savedConversationWithDraft()
        val vm = createViewModel()
        vm.updateChatInput("继续编辑中的历史草稿")

        vm.selectDefaultChatModel(old.profileId, "  replacement-model  ")

        val persistedDefault = ConfigStore(application).load().chatProfile()
        assertEquals(old.profileId, persistedDefault.id)
        assertEquals("replacement-model", persistedDefault.chatModel)
        assertEquals(old.id, vm.activeConversationId)
        assertEquals(old.model, vm.chatProfile.chatModel)
        assertEquals(old.messages, vm.messages.toList())
        assertEquals("继续编辑中的历史草稿", vm.chatInput)
        assertEquals(old, ConversationStore(application).load().single())

        vm.newConversation()
        assertEquals("replacement-model", vm.chatProfile.chatModel)
        assertEquals("新会话的未发送草稿", vm.chatInput)
        vm.selectConversation(old.id)
        assertEquals(old.model, vm.chatProfile.chatModel)
        assertEquals("继续编辑中的历史草稿", vm.chatInput)
        await { ChatSessionStore(application).load().drafts[old.id] == "继续编辑中的历史草稿" }
        assertEquals(0, server.requestCount)
    }

    @Test fun savingProfileInvalidatesAnInFlightConnectionTest() {
        val releaseResponse = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                releaseResponse.await(8, TimeUnit.SECONDS)
                return MockResponse().setHeader("Content-Type", "application/json")
                    .setBody("""{"data":[{"id":"stale-model"}]}""")
            }
        }
        val vm = createViewModel()
        val original = vm.profiles.single()
        try {
            vm.testProfile(original)
            await { server.requestCount == 1 }
            val edited = original.copy(
                name = "修改后的服务", baseUrl = server.url("/updated").toString(),
                modelsPath = "/new-models", extraHeaders = "X-New: value", chatModel = "chosen-model"
            )
            vm.saveProfile(edited)
            val savedState = vm.connectionFor(edited.id)
            val savedNotice = vm.notice

            releaseResponse.countDown()
            await { idle(vm) }

            assertEquals(edited, vm.profiles.single())
            assertEquals(edited, ConfigStore(application).load().profiles.single())
            assertTrue(vm.modelsFor(edited.id).isEmpty())
            assertEquals(ConnectionPhase.Idle, savedState.phase)
            assertEquals(savedState, vm.connectionFor(edited.id))
            assertEquals(savedNotice, vm.notice)
        } finally {
            releaseResponse.countDown()
        }
    }

    @Test fun enterToSendPreferenceDefaultsOffAndPersistsAcrossRestart() {
        val vm = createViewModel()
        assertFalse(vm.appConfig.enterToSend)

        vm.setEnterToSend(true)
        assertTrue(vm.appConfig.enterToSend)
        assertTrue(ConfigStore(application).load().enterToSend)

        val restored = createViewModel()
        assertTrue(restored.appConfig.enterToSend)

        restored.setEnterToSend(false)
        assertFalse(ConfigStore(application).load().enterToSend)
    }

    @Test fun deleteActiveConversationClearsAttachmentsRestoresNewDraftAndClearsRecovery() {
        val old = savedConversationWithDraft()
        ConversationStore(application).saveStreamRecovery(old.copy(title = "恢复检查点"))
        val vm = createViewModel()
        vm.chatAttachments += ChatImageAttachment(uri = "file:///leaked.jpg", name = "leaked.jpg")
        vm.pendingScrollToMessageId = 101L

        vm.deleteConversation(old.id)

        assertNull(vm.activeConversationId)
        assertNull(vm.pendingScrollToMessageId)
        assertTrue(vm.messages.isEmpty())
        assertTrue(vm.chatAttachments.isEmpty())
        assertEquals("新会话的未发送草稿", vm.chatInput)
        val recoveryPrefs = application.getSharedPreferences("adchat_stream_recovery", Context.MODE_PRIVATE)
        assertNull(recoveryPrefs.getString("active_stream_v1", null))
    }

    @Test fun transientTitleSummaryFailureAllowsRetryOnNextTurn() {
        val titleAttempts = AtomicInteger()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return if (request.body.readUtf8().contains("根据对话写一个不超过16个字")) {
                    if (titleAttempts.incrementAndGet() == 1) MockResponse().setResponseCode(500).setBody("server error")
                    else completion("重试成功标题")
                } else completion("收到回复")
            }
        }
        val vm = createViewModel()
        repeat(2) { turn ->
            vm.messages += ChatMessage(role = "user", content = "问题$turn")
            vm.messages += ChatMessage(role = "assistant", content = "回答$turn")
        }

        vm.sendMessage("第三轮")
        await { !vm.isChatLoading && idle(vm) }
        assertEquals(1, titleAttempts.get())
        assertFalse(vm.conversations.single().titleSummarized)

        vm.sendMessage("第四轮")
        await { !vm.isChatLoading && idle(vm) }
        assertEquals(2, titleAttempts.get())
        assertTrue(vm.conversations.single().titleSummarized)
        assertEquals("重试成功标题", vm.conversations.single().title)
    }

    @Test fun openConversationAtMessageSwitchesAndSetsTarget() {
        val first = Conversation(
            id = "conv-a", title = "会话 A", profileId = "test", model = "gemini-test", updatedAt = 200L,
            messages = listOf(
                ChatMessage(id = 201L, role = "user", content = "A 问"),
                ChatMessage(id = 202L, role = "assistant", content = "A 答")
            )
        )
        val second = Conversation(
            id = "conv-b", title = "会话 B", profileId = "test", model = "gemini-test", updatedAt = 100L,
            messages = listOf(
                ChatMessage(id = 301L, role = "user", content = "B 问"),
                ChatMessage(id = 302L, role = "assistant", content = "B 答")
            )
        )
        ConversationStore(application).save(listOf(first, second))
        val vm = createViewModel()
        assertEquals("conv-a", vm.activeConversationId)

        vm.openConversationAtMessage("conv-b", 302L)
        assertEquals("conv-b", vm.activeConversationId)
        assertEquals(302L, vm.pendingScrollToMessageId)

        vm.pendingScrollToMessageId = null
        vm.openConversationAtMessage("conv-b", 301L)
        assertEquals("conv-b", vm.activeConversationId)
        assertEquals(301L, vm.pendingScrollToMessageId)

        vm.pendingScrollToMessageId = null
        vm.openConversationAtMessage("non-existent", 999L)
        assertEquals("conv-b", vm.activeConversationId)
        assertNull(vm.pendingScrollToMessageId)
    }

    @Test fun markdownExportCleansTitleReasoningAndBodyAndPreservesCodeAndEmoji() {
        val original = savedConversationWithDraft().copy(title = "旧稿 · <n>沈青</n>", messages = listOf(
            ChatMessage(role = "assistant", content = "*+-林\u2060晚*+- `<n>示例</n>` 👩‍💻",
                reasoning = "请/..顾\u200b宁../核对", citations = listOf(ChatCitation("<n>来源</n>", "https://example.org")))
        ))
        ConversationStore(application).save(listOf(original))
        val (filename, bytes) = requireNotNull(createViewModel().buildConversationMarkdownExport())
        assertTrue(filename.contains("沈青"))
        val markdown = bytes.toString(Charsets.UTF_8)
        for (expected in listOf("# 旧稿 · 沈青", "请顾宁核对", "林晚 `<n>示例</n>` 👩‍💻", "[来源](https://example.org)")) {
            assertTrue(markdown, expected in markdown)
        }
    }

    @Test fun forkTitleRemovesPreviousSuffixAndUsesFirstAvailableNumber() {
        assertEquals("旧标题 · 分支", buildForkedConversationTitle("旧标题", emptyList()))
        assertEquals("旧标题 · 分支", buildForkedConversationTitle("旧标题 · 分支 5", emptyList()))
        assertEquals(
            "旧标题 · 分支 3",
            buildForkedConversationTitle("旧标题 · 分支", listOf("旧标题 · 分支", "旧标题 · 分支 2", "旧标题 · 分支 4"))
        )
    }

    @Test fun forkingFromUserMessageKeepsOriginalAndDraftAndInheritsHistoricalRoute() {
        val config = ConfigStore(application).load()
        val historicalProfile = config.chatProfile().copy(id = "historical-profile", chatModel = "default-historical-model")
        ConfigStore(application).save(config.copy(profiles = config.profiles + historicalProfile))
        val original = savedConversationWithDraft().copy(
            profileId = historicalProfile.id,
            pinned = true,
            archived = true,
            favorite = true,
            tags = listOf("研究"),
            illustrationsEnabled = true
        )
        ConversationStore(application).save(listOf(original))
        val vm = createViewModel()
        vm.updateChatInput("未发送的后续草稿")
        vm.chatAttachments += ChatImageAttachment(uri = "file:///draft.jpg", name = "draft.jpg")
        vm.pendingScrollToMessageId = original.messages.last().id

        val forkId = requireNotNull(vm.forkConversationFromMessage(original.messages.first().id))
        val fork = vm.conversations.first { it.id == forkId }

        assertEquals(forkId, vm.activeConversationId)
        assertEquals(original.title + " · 分支", fork.title)
        assertTrue(fork.titleSummarized)
        assertFalse(fork.pinned)
        assertFalse(fork.archived)
        assertFalse(fork.favorite)
        assertEquals(original.tags, fork.tags)
        assertTrue(fork.illustrationsEnabled)
        assertEquals(original.profileId, fork.profileId)
        assertEquals(original.model, fork.model)
        assertEquals(original.profileId, vm.chatProfile.id)
        assertEquals(original.model, vm.chatProfile.chatModel)
        assertEquals(fork.messages, vm.messages.toList())
        assertEquals(original.messages.first(), fork.messages.single().copy(id = original.messages.first().id))
        assertFalse(original.messages.any { it.id == fork.messages.single().id })
        assertEquals(original, vm.conversations.first { it.id == original.id })
        assertNull(vm.pendingScrollToMessageId)
        assertTrue(vm.chatAttachments.isEmpty())
        assertEquals("", vm.chatInput)
        assertEquals("已从此处分叉新对话", vm.notice)
        await { idle(vm) }
        assertEquals(setOf(original, fork), ConversationStore(application).load().toSet())
        assertEquals(forkId, ChatSessionStore(application).load().lastActiveKey)

        assertNull(vm.forkConversationFromMessage(original.messages.first().id))
        vm.deleteConversation(forkId)
        vm.selectConversation(original.id)
        assertEquals("file:///draft.jpg", vm.chatAttachments.single().uri)
        vm.removeChatImage(vm.chatAttachments.single().id)
        assertTrue(ChatSessionStore(application).draftImages(original.id).isEmpty())
        assertEquals(original.messages, vm.messages.toList())
        assertEquals("未发送的后续草稿", vm.chatInput)
    }

    @Test fun rapidBranchSwitchesAndRestartRestoreOnlyTheLastSelectedDraft() {
        val source = savedConversationWithDraft()
        val vm = createViewModel()
        val image = ChatImageAttachment(uri = "file:///source.png", name = "source.png")
        vm.chatAttachments.add(image)
        val fork = requireNotNull(vm.forkConversationFromMessage(source.messages.last().id))
        vm.updateChatInput("分支草稿")
        repeat(20) {
            vm.selectConversation(source.id)
            assertEquals(listOf(image), vm.chatAttachments.toList())
            vm.selectConversation(fork)
            assertTrue(vm.chatAttachments.isEmpty())
        }
        stores.last().clear()
        val restored = createViewModel()
        assertEquals(fork, restored.activeConversationId)
        assertEquals("分支草稿", restored.chatInput)
        assertTrue(restored.chatAttachments.isEmpty())
        restored.selectConversation(source.id)
        assertEquals(listOf(image), restored.chatAttachments.toList())
        assertEquals("历史会话的未发送草稿", restored.chatInput)
        restored.deleteConversation(source.id)
        restored.undoDeleteConversation()
        restored.selectConversation(source.id)
        assertEquals(listOf(image), restored.chatAttachments.toList())
    }

    @Test fun forkingFromAssistantPersistsUnsavedSourceAndResetsTransientMessageState() {
        val vm = createViewModel()
        val attachment = ChatImageAttachment(uri = "file:///past.jpg", name = "past.jpg", bytes = byteArrayOf(1, 2, 3))
        val running = ChatIllustration(
            sourceRevision = "original-revision", textProfileId = "test", textModel = "gemini-test",
            imageProfileId = "drawing", status = IllustrationStatus.Generating
        )
        val original = listOf(
            ChatMessage(role = "user", content = "开场", attachments = listOf(attachment)),
            ChatMessage(role = "assistant", content = "生成中的插图对应回复", isRecovering = true, illustration = running),
            ChatMessage(role = "user", content = "请继续", isContinuation = true),
            ChatMessage(
                role = "assistant", content = "保留此回复", reasoning = "思考记录",
                citations = listOf(ChatCitation("资料", "https://example.com")),
                generatedFiles = listOf(ChatFileAttachment(name = "note.txt", mimeType = "text/plain", content = "笔记"))
            ),
            ChatMessage(role = "user", content = "后续提问")
        )
        vm.messages.addAll(original)
        assertNull(vm.activeConversationId)
        assertNull(vm.forkConversationFromMessage(original[2].id))

        val forkId = requireNotNull(vm.forkConversationFromMessage(original[3].id))
        val fork = vm.conversations.first { it.id == forkId }
        val source = vm.conversations.single { it.id != forkId }

        assertEquals(original, source.messages)
        assertEquals(original.take(4).map { it.content }, fork.messages.map { it.content })
        assertEquals(original[2], fork.messages[2].copy(id = original[2].id))
        assertEquals(original[3], fork.messages.last().copy(id = original[3].id))
        assertEquals(4, fork.messages.map { it.id }.toSet().size)
        assertTrue(fork.messages.none { forkMessage -> original.any { it.id == forkMessage.id } })
        assertTrue(fork.messages.none { it.isStreaming || it.isRecovering })
        assertNull(fork.messages[1].illustration)
        val copiedAttachment = fork.messages.first().attachments.single()
        assertEquals(attachment.copy(bytes = null), copiedAttachment.copy(bytes = null))
        assertArrayEquals(attachment.bytes, copiedAttachment.bytes)
        assertNotSame(attachment.bytes, copiedAttachment.bytes)
        await { idle(vm) }
        val saved = ConversationStore(application).load().associateBy { it.id }
        assertEquals(original.map { it.id }, saved.getValue(source.id).messages.map { it.id })
        assertEquals(fork.messages.map { it.id }, saved.getValue(forkId).messages.map { it.id })
    }

    @Test fun editingBothBranchesPreservesTheSharedIllustrationAndOriginalMessages() {
        val localSource = ArtworkStore(application, "chat-illustrations").cacheSource("data:image/png;base64,AQID")
        val file = File(localSource.removePrefix("file://"))
        val illustration = ChatIllustration(
            sourceRevision = "revision", textProfileId = "test", textModel = "gemini-test", imageProfileId = "drawing",
            status = IllustrationStatus.Complete, source = localSource
        )
        val original = Conversation(
            title = "带插图的对话", profileId = "test", model = "gemini-test",
            messages = listOf(
                ChatMessage(role = "user", content = "写一段故事"),
                ChatMessage(role = "assistant", content = "从前有座山", illustration = illustration)
            )
        )
        ConversationStore(application).save(listOf(original))
        val vm = createViewModel()
        requireNotNull(vm.forkConversationFromMessage(original.messages.last().id))
        assertEquals(illustration, vm.messages.last().illustration)

        assertTrue(vm.editUserMessage(vm.messages.first().id, "分支中修改的内容"))
        await { idle(vm) }
        assertTrue(file.isFile)
        assertEquals(original, vm.conversations.first { it.id == original.id })

        vm.selectConversation(original.id)
        assertTrue(vm.editUserMessage(original.messages.first().id, "原会话的修改"))
        await { idle(vm) }
        assertTrue(file.exists())
        assertEquals(2, vm.conversations.count { it.messages.lastOrNull()?.illustration == illustration })
    }

    @Test fun forkingWhileReplyIsLoadingLeavesTheCurrentConversationActive() {
        val original = savedConversationWithDraft()
        val vm = createViewModel()
        server.enqueue(completion("新回复"))
        vm.sendMessage("新的问题")
        assertTrue(vm.isChatLoading)
        val beforeFork = vm.conversations.toList()

        assertNull(vm.forkConversationFromMessage(original.messages.first().id))

        assertEquals(original.id, vm.activeConversationId)
        assertEquals(beforeFork, vm.conversations.toList())
        assertEquals("请等待当前回复或附件读取完成后再分叉", vm.notice)
        await { !vm.isChatLoading && idle(vm) }
    }

    @Test fun stoppingEmptyContinuationRemovesDanglingPillAndRestoresStoppedState() {
        val requestStarted = CountDownLatch(1)
        val releaseServer = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requestStarted.countDown()
                releaseServer.await(8, TimeUnit.SECONDS)
                return completion("不会送达")
            }
        }
        val vm = createViewModel()
        try {
            vm.messages += ChatMessage(id = 401L, role = "user", content = "写一段故事")
            vm.messages += ChatMessage(id = 402L, role = "assistant", content = "从前有座山", isStopped = true)

            vm.retryMessage(402L)
            await { requestStarted.count == 0L }
            assertTrue(vm.isChatLoading)

            vm.stopGeneration()
            await { !vm.isChatLoading && idle(vm) }

            assertEquals(2, vm.messages.size)
            assertFalse(vm.messages.any { it.isContinuation })
            assertEquals(402L, vm.messages.last().id)
            assertTrue(vm.messages.last().isStopped)
            assertFalse(vm.messages.last().isInterrupted)
        } finally {
            releaseServer.countDown()
        }
    }

    @Test fun deleteProfileNoticeShowsAffectedCountNotRawUuids() {
        val config = ConfigStore(application).load()
        val extra = config.chatProfile().copy(id = "extra-profile", name = "备用接口", chatModel = "extra-model")
        ConfigStore(application).save(config.copy(profiles = config.profiles + extra))
        val conv = Conversation(
            id = "conv-uuid-1234", title = "测试对话", profileId = extra.id, model = extra.chatModel,
            messages = listOf(ChatMessage(id = 501L, role = "user", content = "hi"))
        )
        ConversationStore(application).save(listOf(conv))
        val vm = createViewModel()

        vm.deleteProfile(extra.id)

        val message = vm.notice.orEmpty()
        assertTrue("Expected count in notice, got: $message", message.contains("1 个使用它的对话"))
        assertFalse("Notice must not leak raw UUID: $message", message.contains("conv-uuid-1234"))
    }

    @Test fun expiredHistoricalImageAttachmentDoesNotBlockSubsequentSend() {
        server.enqueue(completion("继续回答成功"))
        val vm = createViewModel()
        val expired = ChatImageAttachment(id = "expired-1", uri = "content://com.example.revoked/missing.jpg", name = "missing.jpg")
        vm.messages += ChatMessage(id = 601L, role = "user", content = "早前的图", attachments = listOf(expired))
        vm.messages += ChatMessage(id = 602L, role = "assistant", content = "早前的回复")

        vm.sendMessage("新问题")

        await { !vm.isChatLoading && server.requestCount == 1 }
        assertEquals("继续回答成功", vm.messages.last().content)
        assertFalse(vm.messages.last().isError)
        assertTrue(vm.notice.orEmpty().contains("图片已失效"))
    }

    @Test fun onClearedFlushesPendingConversationSaveImmediately() {
        val old = savedConversationWithDraft()
        val store = ViewModelStore()
        val vm = MainViewModel(application)
        store.put("flush-test", vm)
        await { vm.conversationsLoaded }

        vm.renameConversation(old.id, "销毁前立刻改名")
        store.clear()

        val persisted = ConversationStore(application).load().single()
        assertEquals("销毁前立刻改名", persisted.title)
    }

    @Test fun capturedContextUsageSnapshotIsIsolatedFromLaterMutations() {
        val vm = createViewModel()
        vm.messages += ChatMessage(id = 701L, role = "user", content = "第一句")
        vm.messages += ChatMessage(id = 702L, role = "assistant", content = "第一句回复")

        val expected = vm.contextUsage("正在写的草稿")
        val captured = vm.captureContextUsageInput("正在写的草稿")
        vm.messages += ChatMessage(id = 703L, role = "user", content = "后续追加的一段非常非常长的消息".repeat(20))

        assertEquals(expected, vm.computeContextUsage(captured))
    }

    @Test fun backgroundReplyFollowsItsOwnerAcrossSwitchesAndDraftChanges() {
        val other = savedConversationWithDraft()
        val vm = createViewModel()
        val arrived = CountDownLatch(1)
        val release = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                arrived.countDown()
                release.await(8, TimeUnit.SECONDS)
                return completion("只属于正在生成的会话")
            }
        }
        try {
            vm.newConversation()
            vm.sendMessage("新问题")
            val owner = requireNotNull(vm.generatingConversationId)
            await { arrived.count == 0L }
            vm.selectConversation(other.id)
            assertEquals(other.id, vm.activeConversationId)
            assertFalse(vm.isViewingGeneration)
            vm.updateChatInput("切出期间编辑的草稿")
            vm.sendMessage()
            vm.deleteConversation(owner)
            assertTrue(vm.conversations.any { it.id == owner })
            vm.returnToGeneratingConversation()
            assertTrue(vm.isViewingGeneration)
            assertTrue(vm.messages.last().isStreaming)
            vm.selectConversation(other.id)
            release.countDown()
            await { !vm.isChatLoading && idle(vm) }
            assertEquals(1, server.requestCount)
            assertEquals(other.messages, vm.messages.toList())
            assertEquals("切出期间编辑的草稿", vm.chatInput)
            val restored = createViewModel()
            assertEquals(other.id, restored.activeConversationId)
            assertEquals("切出期间编辑的草稿", restored.chatInput)
            restored.selectConversation(owner)
            assertEquals("只属于正在生成的会话", restored.messages.last().content)
            assertEquals(1, restored.usageRecords.count { it.conversationId == owner })
        } finally {
            release.countDown()
        }
    }

    @Test fun temporaryConversationKeepsPrivateTurnsOutOfHistoryDraftsCheckpointsAndUsage() {
        val original = savedConversationWithDraft()
        val vm = createViewModel()
        vm.updateChatInput("进入前的草稿")
        vm.startTemporaryChat()
        assertTrue(vm.isTemporaryChat)
        assertTrue(vm.chatInput.isEmpty())
        val question = "本机不应落盘的问题"
        val answer = "本机不应落盘的回复"
        server.enqueue(completion(answer))
        vm.updateChatInput(question)
        vm.sendMessage()
        await { !vm.isChatLoading && idle(vm) }
        assertEquals(answer, vm.messages.last().content)
        assertNull(vm.forkConversationFromMessage(vm.messages.last().id))
        vm.updateChatInput("临时草稿")
        assertEquals(listOf(original), ConversationStore(application).load())
        assertEquals("进入前的草稿", ChatSessionStore(application).load().drafts[original.id])
        assertFalse(ConversationStore(application).recoveryFile().exists())
        assertTrue(vm.usageRecords.none { it.conversationId.startsWith("temporary-") })
        assertFalse(File(application.filesDir, ConversationStore.DIR_NAME).listFiles().orEmpty()
            .any { it.readText().contains(answer) || it.readText().contains(question) })
        vm.endTemporaryChat()
        assertFalse(vm.isTemporaryChat)
        assertEquals(original.id, vm.activeConversationId)
        assertEquals(original.messages, vm.messages.toList())
        assertEquals("进入前的草稿", vm.chatInput)
        assertEquals(1, server.requestCount)
    }

    @Test fun clearingBeforeBackgroundLoadFinishesNeverErasesPreviousSession() {
        val old = savedConversationWithDraft()
        val store = ViewModelStore()
        val vm = MainViewModel(application)
        store.put("initializing", vm)
        store.clear()
        val restored = ChatSessionStore(application).load()
        assertEquals(old.id, restored.lastActiveKey)
        assertEquals("历史会话的未发送草稿", restored.drafts[old.id])
        assertEquals(old, ConversationStore(application).load().single())
    }

    @Test fun deleteThenUndoPersistsBothConversationAndItsDraftAfterImmediateClose() {
        val original = savedConversationWithDraft()
        val vm = createViewModel()
        val attachment = ChatFileAttachment(name = "参考资料.txt", mimeType = "text/plain", content = "未发送的参考内容")
        assertTrue(vm.appendReference(attachment))
        vm.selectTurnModel("test", "仅本轮")
        vm.deleteConversation(original.id)
        await { idle(vm) }
        assertTrue(ConversationStore(application).load().isEmpty())
        vm.undoDeleteConversation()
        stores.last().clear()
        assertEquals(original, ConversationStore(application).load().single())
        assertEquals("历史会话的未发送草稿", ChatSessionStore(application).load().drafts[original.id])
        val restored = TurnDrafts(application)[original.id]
        assertEquals(listOf(attachment), restored.selected)
        assertEquals("仅本轮", restored.model)
    }

    @Test fun batchDeletionUndoesEveryChatAndDraftOnceAndIgnoresAnOlderReceipt() {
        val first = savedConversationWithDraft()
        val second = first.copy(id = "second", title = "另一个会话", messages = listOf(ChatMessage(role = "user", content = "第二问")))
        val kept = first.copy(id = "kept", title = "保留这个", messages = emptyList())
        ConversationStore(application).save(listOf(first, second, kept))
        val drafts = ChatSessionStore(application)
        val photo = ChatImageAttachment(uri = "content://test/one", name = "one.jpg")
        drafts.saveDraftImages(second.id, listOf(photo))
        drafts.save(mapOf(first.id to "草稿一", second.id to "草稿二"), first.id)
        val vm = createViewModel()
        vm.selectTurnModel("test", "once-only")
        vm.deleteConversations(listOf(second.id, first.id, second.id, "not-here"))
        val receipt = requireNotNull(vm.deleteReceipt)
        assertEquals("已删除 2 段对话", receipt.message)
        assertEquals(kept.id, vm.conversations.single().id)
        vm.undoDeleteConversation(receipt.token)
        vm.undoDeleteConversation(receipt.token)
        assertEquals(3, vm.conversations.size)
        assertEquals("once-only", TurnDrafts(application)[first.id].model)
        assertEquals(listOf(photo), drafts.draftImages(second.id))
        vm.deleteConversation(kept.id)
        vm.undoDeleteConversation(receipt.token)
        assertEquals(2, vm.conversations.size)
        vm.undoDeleteConversation()
        stores.last().clear()
        assertEquals(setOf(first.id, second.id, kept.id), ConversationStore(application).load().map { it.id }.toSet())
        assertEquals("草稿一", drafts.load().drafts[first.id])
        assertEquals("草稿二", drafts.load().drafts[second.id])
    }

    @Test fun drawingAndTranslationHaveSeparateCanvasesAndOnlyRecoverTextOnRestart() {
        val vm = createViewModel()
        val drawing = com.adong.adchat.data.StudioDraft("晚霞里的港口", "1536x1024", "电影")
        vm.useStudioDraft(drawing)
        val image = com.adong.adchat.data.ReferenceImageAttachment(uri = "content://test/sea", name = "sea", size = 1L)
        vm.referenceImages.add(image)
        assertTrue(vm.studio.save())
        assertFalse(vm.studio.save())
        vm.activateMangaTranslation()
        assertTrue(vm.referenceImages.isEmpty())
        repeat(7) { vm.referenceImages.add(image.copy(id = "manga-$it")) }
        vm.exitMangaTranslation()
        assertEquals(listOf(image), vm.referenceImages.toList())
        assertEquals(drawing.prompt, vm.drawPrompt)
        assertEquals(drawing.style, vm.imageStyle)
        assertEquals(drawing.size, vm.imageSize)
        vm.activateMangaTranslation()
        assertEquals(7, vm.referenceImages.size)
        assertEquals("manga-6", vm.referenceImages.last().id)
        stores.last().clear()
        val next = createViewModel()
        assertEquals(drawing, next.studio.draft)
        assertEquals(listOf(drawing), next.studio.saved)
        assertTrue(next.referenceImages.isEmpty())
        next.studio.remove(drawing)
        assertTrue(next.studio.saved.isEmpty())
    }

    private fun savedConversationWithDraft(): Conversation {
        val conversation = Conversation(
            id = "historical-route", title = "历史会话", profileId = "test", model = "historical-model",
            messages = listOf(ChatMessage(id = 100, role = "user", content = "原问题"),
                ChatMessage(id = 101, role = "assistant", content = "原回答"))
        )
        ConversationStore(application).save(listOf(conversation))
        ChatSessionStore(application).save(mapOf(
            conversation.id to "历史会话的未发送草稿",
            ChatSessionStore.NEW_CONVERSATION_KEY to "新会话的未发送草稿"
        ), conversation.id)
        return conversation
    }

    @Test fun projectAndTurnReferencesAreScopedAndTheDefaultModelIsRestored() {
        val vm = createViewModel()
        val first = com.adong.adchat.data.WorkspaceMaterial(name = "活动资料", text = "selected-project-text")
        val other = com.adong.adchat.data.WorkspaceMaterial(name = "未选资料", text = "excluded-project-text")
        val project = com.adong.adchat.data.WorkspaceProject(name = "旅行", instructions = "project-private-instruction",
            materials = listOf(first, other), profileId = "test", model = "gemini-project")
        vm.activeWorkspace.save(project)
        assertTrue(vm.startProjectChat(project))
        val attach = ChatFileAttachment(name = "笔记.txt", mimeType = "text/plain", content = "one-off-content")
        val skip = ChatFileAttachment(name = "留待下轮.txt", mimeType = "text/plain", content = "excluded-attachment")
        vm.appendReference(attach)
        vm.appendReference(skip)
        vm.updateTurn { it.copy(excluded = setOf(skip.id, other.id)) }
        vm.selectTurnModel("test", "gemini-override")
        assertEquals("gemini-override", vm.turnProfile.chatModel)
        val estimate = vm.captureContextUsageInput("请分析")
        assertTrue(estimate.systemPrompt.contains("selected-project-text"))
        assertFalse(estimate.systemPrompt.contains("excluded-project-text"))
        assertTrue(estimate.draft.contains("one-off-content"))
        assertFalse(estimate.draft.contains("excluded-attachment"))
        server.enqueue(completion("完成"))
        vm.updateChatInput("请分析")
        vm.sendMessage()
        await { !vm.isChatLoading }
        val sent = server.takeRequest(2, TimeUnit.SECONDS)!!.body.readUtf8()
        listOf("project-private-instruction", "selected-project-text", "one-off-content", "gemini-override").forEach {
            assertTrue("missing $it", sent.contains(it))
        }
        assertFalse(sent.contains("excluded-project-text"))
        assertFalse(sent.contains("excluded-attachment"))
        assertEquals("gemini-project", vm.turnProfile.chatModel)
        assertEquals("gemini-test", vm.defaultChatProfile.chatModel)
        assertEquals(listOf(skip), vm.turn.documents)
        assertTrue(vm.turn.selected.isEmpty())
        assertEquals(listOf(attach), vm.messages.first().references)
        assertEquals("请分析", vm.conversations.first { it.id == vm.activeConversationId }.title)
        val selection = requireNotNull(vm.messages.last().requestSelection)
        assertEquals(selection, com.adong.adchat.data.ChatRequestSelection.decode(selection.encode()))
        server.enqueue(completion("第二个版本"))
        vm.regenerateMessage(vm.messages.last().id)
        await { !vm.isChatLoading }
        val replay = server.takeRequest(2, TimeUnit.SECONDS)!!.body.readUtf8()
        assertTrue(replay.contains("gemini-override"))
        assertTrue(replay.contains("one-off-content"))
        assertFalse(replay.contains("excluded-project-text"))
        assertFalse(replay.contains("excluded-attachment"))
        assertTrue(vm.turn.selected.isEmpty())
        server.enqueue(completion("继续"))
        vm.updateChatInput("下一个问题")
        vm.sendMessage()
        await { !vm.isChatLoading }
        val next = server.takeRequest(2, TimeUnit.SECONDS)!!.body.readUtf8()
        assertFalse(next.contains("one-off-content"))
        assertFalse(next.contains("excluded-attachment"))
        assertTrue(next.contains("gemini-project"))
        assertTrue(next.contains("excluded-project-text"))
        vm.newConversation()
        assertNull(vm.activeProject)
        assertFalse(vm.captureContextUsageInput().systemPrompt.contains("project-private-instruction"))
    }

    @Test fun regenerationKeepsOriginalFileAndDeclinesAChangedService() {
        val vm = createViewModel()
        val document = ChatFileAttachment(name = "清单.md", mimeType = "text/markdown", content = "原件")
        val original = Conversation(title = "原对话", messages = listOf(
            ChatMessage(role = "user", content = "请写清单"),
            ChatMessage(role = "assistant", content = "已完成", generatedFiles = listOf(document))))
        vm.conversations.add(original)
        vm.selectConversation(original.id)
        server.enqueue(completion("新版"))
        vm.regenerateMessage(vm.messages.last().id)
        await { !vm.isChatLoading }
        assertNotEquals(original.id, vm.activeConversationId)
        assertEquals(document, vm.conversations.single { it.id == original.id }.messages.last().generatedFiles.single())
        assertEquals("新版", vm.messages.last().content)
        val previous = vm.messages.toList()
        vm.saveProfile(vm.chatProfile.copy(baseUrl = server.url("/other/").toString()))
        vm.regenerateMessage(vm.messages.last().id)
        assertEquals(previous, vm.messages.toList())
        assertFalse(vm.isChatLoading)
        assertEquals(1, server.requestCount)
    }

    @Test fun starIslandHandoffKeepsTurnsAndTheIndependentUnsentDraft() {
        val vm = createViewModel()
        vm.updateChatInput("先别清空")
        val ref = ChatFileAttachment(name = "draft", mimeType = "text/plain", content = "another chat only")
        vm.appendReference(ref)
        val history = listOf(ChatMessage(role = "user", content = "第一次问"), ChatMessage(role = "assistant", content = "第一次答"))
        assertTrue(vm.startConversationFromStarIsland("第二次问", "第二次答", "翻译", history))
        assertEquals(listOf("user", "assistant", "user", "assistant"), vm.messages.map { it.role })
        assertEquals("第一次问", vm.messages.first().content)
        assertTrue(vm.turn.documents.isEmpty())
        vm.newConversation()
        assertEquals("先别清空", vm.chatInput)
        assertEquals(listOf(ref), vm.turn.documents)
        vm.startTemporaryChat()
        assertEquals(TurnContext(), vm.turn)
        assertFalse(vm.startConversationFromStarIsland("test", "", ""))
        vm.endTemporaryChat()
        assertEquals("先别清空", vm.chatInput)
    }

    @Test fun longFileCanReopenOutsideTheDraftAndKeepDisabledAttachments() {
        val doc = ChatFileAttachment(name = "长文.txt", mimeType = "text/plain", content = "文".repeat(35_000) + "尾")
        val state = TurnContext(documents = listOf(doc), search = false, files = true, excluded = setOf(doc.id))
        TurnDrafts(application)["long"] = state
        assertEquals(state, TurnDrafts(application)["long"])
        assertTrue(state.selected.isEmpty())
        assertEquals("尾", state.documents.first().content.takeLast(1))
        assertEquals(null, state.afterSend().search)
        assertEquals(listOf(doc), state.afterSend().documents)
    }

    @Test fun legacyBillingRowsRetainTheirOriginalUnitThroughDisplayChangesAndRestart() {
        val prefs = application.getSharedPreferences("adchat_api_config", 0)
        val old = JSONObject(prefs.getString("appConfigV2", null)!!)
        old.remove("customBillingCurrency")
        old.put("billingCurrency", "USD").put("customBillingRows", org.json.JSONArray().put("local|2|1|3"))
        prefs.edit().putString("appConfigV2", old.toString()).commit()
        val vm = createViewModel()
        assertEquals("USD", vm.appConfig.customBillingCurrency)
        vm.setBillingCurrency("OFF")
        vm.setBillingCurrency("CNY")
        val config = ConfigStore(application).load()
        assertEquals("USD", config.customBillingCurrency)
        assertEquals("CNY", config.billingCurrency)
        assertEquals(listOf("local|2|1|3"), config.customBillingRows)
        vm.setCustomBillingRows(listOf("local|7|2|9"), "CNY")
        assertEquals("CNY", ConfigStore(application).load().customBillingCurrency)
    }

    @Test fun serviceCertificateDoesNotFollowCopiesImportsOrAddressChanges() {
        val vm = createViewModel()
        val origin = "https://example.org"
        val proof = com.adong.adchat.data.ServerTrust(origin, "fixture")
        assertFalse(vm.setServerTrust("test", origin, proof))
        vm.saveProfile(vm.chatProfile.copy(baseUrl = origin))
        assertTrue(vm.setServerTrust("test", origin, proof))
        assertEquals(proof, vm.chatProfile.serverTrust)
        assertEquals(proof, ConfigStore(application).load().chatProfile().serverTrust)
        vm.duplicateProfile("test")
        assertNull(vm.profiles.last().serverTrust)
        vm.saveProfile(vm.chatProfile.copy(baseUrl = "https://changed.test"))
        assertNull(vm.chatProfile.serverTrust)
        assertFalse(vm.setServerTrust("test", origin, proof))
        assertEquals(0, server.requestCount)
    }

    @Test fun legacyBypassMigratesToReviewOnlyAndNeverBecomesAnImportedAnchor() {
        val prefs = application.getSharedPreferences("adchat_api_config", 0)
        val old = JSONObject(prefs.getString("appConfigV2", null)!!)
        val profile = old.getJSONArray("profiles").getJSONObject(0)
        profile.put("allowInsecureCertificates", true)
        old.put("allowInsecureCertificates", true)
        prefs.edit().putString("appConfigV2", old.toString()).commit()
        val migrated = ConfigStore(application).load()
        assertTrue(migrated.chatProfile().reviewLegacyCertificate)
        assertNull(migrated.chatProfile().serverTrust)
        assertFalse(prefs.getString("appConfigV2", "")!!.contains("allowInsecureCertificates"))
        val vm = createViewModel()
        assertTrue(vm.setServerTrust("test", vm.chatProfile.baseUrl, null))
        assertFalse(vm.chatProfile.reviewLegacyCertificate)
    }

    private fun configure(suggestions: Boolean) {
        val profile = ApiProfile(id = "test", baseUrl = server.url("/").toString(), chatModel = "gemini-test",
            suggestionModel = if (suggestions) "gemini-test" else "", autoResumeStream = false)
        ConfigStore(application).save(AppConfig(profiles = listOf(profile), activeChatProfileId = "test", activeImageProfileId = "test"))
    }

    private fun createViewModel(): MainViewModel = MainViewModel(application).also { vm ->
        stores += ViewModelStore().apply { put("main", vm) }
        await { vm.conversationsLoaded }
    }

    private fun completion(text: String): MockResponse = MockResponse()
        .setHeader("Content-Type", "application/json")
        .setBody("""{"choices":[{"message":{"content":"$text"},"finish_reason":"stop"}]}""")

    private fun requestedImageUrl(): String {
        val messages = JSONObject(server.takeRequest(1, TimeUnit.SECONDS)!!.body.readUtf8()).getJSONArray("messages")
        val user = (0 until messages.length()).map(messages::getJSONObject).first { it.getString("role") == "user" }
        val parts = user.getJSONArray("content")
        val image = (0 until parts.length()).map(parts::getJSONObject).first { it.getString("type") == "image_url" }
        return image.getJSONObject("image_url").getString("url")
    }

    private fun idle(vm: MainViewModel): Boolean = vm.viewModelScope.coroutineContext[Job]!!.children.none { it.isActive }

    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8)
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25))
            if (condition()) return
            Thread.sleep(10)
        }
        fail("Timed out waiting for ViewModel state")
    }
}
