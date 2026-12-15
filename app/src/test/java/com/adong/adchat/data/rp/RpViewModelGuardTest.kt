package com.adong.adchat.data.rp

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.adong.adchat.data.ApiProfile
import com.adong.adchat.data.ApiRepository
import com.adong.adchat.data.AppConfig
import com.adong.adchat.data.ConfigStore
import com.adong.adchat.data.character.CharacterCard
import com.adong.adchat.ui.rp.RpViewModel
import com.adong.adchat.ui.rp.storyProfile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@LooperMode(LooperMode.Mode.PAUSED)
class RpViewModelGuardTest {
    @get:org.junit.Rule val testKeys = com.adong.adchat.data.TestKeyStore()
    private lateinit var application: Application
    private val stores = mutableListOf<ViewModelStore>()

    @Before
    fun setUp() {
        application = RuntimeEnvironment.getApplication()
        listOf("adchat_api_config", "aster_rp_settings", "aster_rp_memory", "aster_rp_sessions")
            .forEach { application.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit() }
        File(application.filesDir, "rp").deleteRecursively()
    }

    @After
    fun tearDown() {
        stores.forEach { it.clear() }
        stores.clear()
        File(application.filesDir, "rp").deleteRecursively()
    }

    private fun createVm(): RpViewModel {
        val store = ViewModelStore().also(stores::add)
        val provider = ViewModelProvider(store, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = RpViewModel(application) as T
        })
        return provider[RpViewModel::class.java]
    }

    private fun idleMain() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun awaitCondition(timeoutMs: Long = 3_000, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            idleMain()
            if (predicate()) return
            Thread.sleep(15)
        }
        idleMain()
        assertTrue("Condition timed out after ${timeoutMs}ms", predicate())
    }

    @Test
    fun unavailableAndRestoredStoriesNeverFallBackToTheCurrentDefaultOrConsumeADraft() {
        val server = MockWebServer()
        server.start()
        try {
            val current = ApiProfile(id = "other-service", name = "其他服务",
                baseUrl = server.url("/").toString(), chatModel = "chat")
            ConfigStore(application).save(AppConfig(profiles = listOf(current),
                activeChatProfileId = current.id, activeImageProfileId = current.id))
            val vm = createVm()
            for ((profile, model) in listOf("deleted" to "chat", "" to "", current.id to "")) {
                vm.createSession(RpConfig(opening = "你好"), profile, model)
                vm.draft = "只保留在本机"
                val before = vm.activeSession!!
                assertNull(vm.resolveRouteProfile(before))
                assertFalse(vm.sendMessage(vm.draft))
                assertFalse(vm.generating)
                assertEquals("只保留在本机", vm.draft)
                assertEquals(before.messages, vm.activeSession!!.messages)
                assertTrue(vm.error.orEmpty().contains("选择"))
            }
            assertEquals(0, server.requestCount)
            vm.setActiveProfileModel(current.id, "local-override")
            assertEquals(current.id, vm.resolveRouteProfile(vm.activeSession!!)!!.id)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun storyRequiresAValidExplicitConnectionWithoutRequiringKeysFromAllProviders() {
        val profile = ApiProfile(id = "connected", name = "服务", baseUrl = "https://api.openai.com",
            apiKey = "", chatModel = "")
        val session = RpSession(profileId = profile.id, model = "story-model")
        fun resolve(item: ApiProfile) = session.storyProfile(listOf(item))
        assertNull(resolve(profile))
        assertNull(resolve(profile.copy(baseUrl = "invalid url")))
        assertNull(resolve(profile.copy(extraHeaders = "invalid header")))
        assertNotNull(resolve(profile.copy(baseUrl = "http://127.0.0.1:8000")))
        assertNotNull(resolve(profile.copy(extraHeaders = "X-Test: fixture")))
        assertNotNull(resolve(profile.copy(apiKey = "fixture")))
    }

    @Test
    fun drawerTracksDefaultPersonaEvenWhenTheListOfIdentitiesHasNotChanged() {
        val vm = createVm()
        val first = RpPersona(name = "春潮")
        val second = RpPersona(name = "新月")
        vm.savePersona(first, makeDefault = true)
        vm.savePersona(second)
        vm.createSession(RpConfig(opening = "{{user}}，请签收。"), "offline", "test")
        fun preview() = vm.drawerConversations().first().messages.single().content
        assertTrue(preview().contains("春潮"))
        vm.setDefaultPersona(second.id)
        assertTrue(preview().contains("新月"))
        assertEquals("新月", vm.cachedUserName)
        assertTrue(vm.activeSession!!.messages.single().content.contains("{{user}}"))
    }

    @Test
    fun coldConstructIsLazyAndDoesNotInitStoreUntilEnsureLoaded() {
        val vm = createVm()
        assertFalse(vm.isStoreInitialized)
        vm.ensureLoaded()
        vm.ensureLoaded() // idempotent
        awaitCondition { vm.isStoreInitialized }
        assertTrue(vm.isStoreInitialized)
    }

    @Test
    fun selectSessionAndCreationGuardsRespectGeneratingSessionId() {
        val vm = createVm()
        vm.createSession(RpConfig(card = CharacterCard(name = "角色A", description = "", personality = "", scenario = "")), "p1", "gpt-4o")
        val sessionA = vm.activeSession!!
        vm.createSession(RpConfig(card = CharacterCard(name = "角色B", description = "", personality = "", scenario = "")), "p1", "gpt-4o")
        val sessionB = vm.activeSession!!

        assertTrue(vm.selectSession(sessionA.id))
        assertEquals(sessionA.id, vm.activeSessionId)
        assertNull(vm.error)

        // While sessionA is generating, switching or creating sessions is refused with a notice.
        vm.setGeneratingForTest(true, sessionA.id)
        assertEquals(sessionA.id, vm.generatingSessionId)
        assertFalse(vm.selectSession(sessionB.id))
        assertEquals(sessionA.id, vm.activeSessionId)
        assertNotNull(vm.error)

        val countBefore = vm.sessions.size
        vm.startNewSession()
        vm.createSession(RpConfig(), "p1", "gpt-4o")
        assertEquals(countBefore, vm.sessions.size)
        assertEquals(sessionA.id, vm.activeSessionId)

        // Once generation ends, switching succeeds again.
        vm.setGeneratingForTest(false)
        assertNull(vm.generatingSessionId)
        assertTrue(vm.selectSession(sessionB.id))
        assertEquals(sessionB.id, vm.activeSessionId)
        assertNull(vm.error)
    }

    @Test
    fun routeAndMemorySummarizeDisableWebSearchAndFileCreation() {
        val server = MockWebServer()
        server.start()
        try {
            val profile = ApiProfile(
                id = "chat-with-tools",
                name = "带工具配置",
                baseUrl = server.url("/").toString().trimEnd('/'),
                apiKey = "sk-test",
                chatModel = "deepseek-chat",
                reasoningEffort = "low",
                webSearchEnabled = true,
                fileCreationEnabled = true
            )
            ConfigStore(application).save(
                AppConfig(
                    profiles = listOf(profile),
                    activeChatProfileId = profile.id,
                    activeImageProfileId = profile.id
                )
            )

            val vm = createVm()
            val session = RpSession(id = "rp-route-test", profileId = profile.id, model = "deepseek-chat", reasoningEffort = "high")
            val resolved = vm.resolveRouteProfile(session)!!
            assertFalse(resolved.webSearchEnabled)
            assertFalse(resolved.fileCreationEnabled)
            assertEquals("high", resolved.reasoningEffort)

            // Also verify RpMemory.summarize never sends web_search_options or tools even if given a tools-enabled profile.
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "text/event-stream")
                    .setBody(
                        "data: {\"choices\":[{\"delta\":{\"content\":\"{\\\"summary\\\":\\\"测试摘要\\\"}\"},\"finish_reason\":\"stop\"}]}\n\n" +
                            "data: [DONE]\n\n"
                    )
            )
            val messages = (1..6).map { i ->
                RpMessage(id = i.toLong(), role = if (i % 2 == 0) "assistant" else "user", swipes = listOf(RpSwipe("内容$i")))
            }
            val plan = RpMemory.plan(messages, null)!!
            val summary = runBlocking {
                RpMemory.summarize(
                    api = ApiRepository(),
                    profile = profile,
                    model = "deepseek-chat",
                    store = RpMemoryStore(application),
                    sessionId = "rp-mem-test",
                    plan = plan
                ) { messages }
            }
            assertTrue(summary.contains("测试摘要"))
            val requestBody = JSONObject(server.takeRequest(3, TimeUnit.SECONDS)!!.body.readUtf8())
            assertFalse(requestBody.has("web_search_options"))
            assertFalse(requestBody.has("tools"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun streamFailureRetainsPartialContentAsInterruptedSwipe() {
        val server = MockWebServer()
        server.start()
        try {
            val profile = ApiProfile(
                id = "rp-stream-profile",
                name = "流式测试",
                baseUrl = server.url("/").toString().trimEnd('/'),
                apiKey = "sk-test",
                chatModel = "deepseek-chat",
                autoResumeStream = false
            )
            ConfigStore(application).save(
                AppConfig(
                    profiles = listOf(profile),
                    activeChatProfileId = profile.id,
                    activeImageProfileId = profile.id
                )
            )
            // Stream emits partial tokens and then disconnects cleanly mid-stream or with error event.
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "text/event-stream")
                    .setBody(
                        "data: {\"choices\":[{\"delta\":{\"content\":\"雨夜里她轻声说道\"},\"finish_reason\":null}]}\n\n" +
                            "data: {\"error\":{\"message\":\"上游连接中断\"}}\n\n"
                    )
            )

            val vm = createVm()
            vm.createSession(
                RpConfig(card = CharacterCard(name = "艾莉娅", description = "", personality = "", scenario = "")),
                profile.id,
                "deepseek-chat"
            )
            assertTrue(vm.sendMessage("你好"))
            awaitCondition(timeoutMs = 5_000) { !vm.generating }

            val last = vm.activeSession!!.messages.last()
            assertEquals("assistant", last.role)
            assertFalse(last.isError)
            assertEquals("雨夜里她轻声说道", last.content)
            assertTrue(last.current.interrupted)
            assertNull(vm.generatingSessionId)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun maybeScheduleMemoryCancellationDoesNotOverwriteNextSessionOrSupersededJob() {
        val vm = createVm()
        vm.createSession(RpConfig(card = CharacterCard(name = "A", description = "", personality = "", scenario = "")), "p1", "gpt-4o")
        val idA = vm.activeSessionId!!
        vm.setMemoryEnabled(true)

        vm.createSession(RpConfig(card = CharacterCard(name = "B", description = "", personality = "", scenario = "")), "p1", "gpt-4o")
        val idB = vm.activeSessionId!!
        vm.setMemoryEnabled(true)

        // Start a long-running memory job on session A.
        assertTrue(vm.selectSession(idA))
        val gateA = CompletableDeferred<String>()
        val jobA = vm.scheduleMemoryTask(idA) { gateA.await() }!!
        idleMain()
        assertTrue(vm.memoryBusy)
        assertTrue(vm.hasActiveMemoryJob(idA))

        // Switch to session B: jobA is cancelled, and session B starts its own memory job.
        assertTrue(vm.selectSession(idB))
        assertTrue(jobA.isCancelled)
        assertFalse(vm.memoryBusy)
        assertEquals("", vm.memoryStatus)

        val gateB1 = CompletableDeferred<String>()
        val jobB1 = vm.scheduleMemoryTask(idB) { gateB1.await() }!!
        idleMain()
        assertTrue(vm.memoryBusy)
        assertEquals("正在整理剧情摘要…", vm.memoryStatus)
        assertTrue(vm.hasActiveMemoryJob(idB))

        // Clearing memory cancels jobB1 and sets explicit cleared status; jobB1's cancel handler must not wipe it.
        vm.clearMemory(idB)
        idleMain()
        assertTrue(jobB1.isCancelled)
        assertFalse(vm.memoryBusy)
        assertEquals("剧情摘要已清空", vm.memoryStatus)

        // Starting jobB2 immediately after must not be cleared by any lingering completion of jobB1.
        val gateB2 = CompletableDeferred<String>()
        val jobB2 = vm.scheduleMemoryTask(idB) { gateB2.await() }!!
        idleMain()
        assertTrue(vm.memoryBusy)
        assertTrue(vm.hasActiveMemoryJob(idB))
        gateB2.complete("新的分层摘要")
        idleMain()
        assertFalse(vm.memoryBusy)
        assertTrue(vm.memoryStatus.contains("已更新"))
        assertTrue(jobB2.isCompleted)
    }

    @Test
    fun helperBridgeReadsWorkOffMainThreadAndDeleteSessionClosesHelper() {
        val vm = createVm()
        vm.createSession(
            RpConfig(
                card = CharacterCard(name = "艾莉娅", description = "测试角色", personality = "", scenario = ""),
                opening = "你好，{{user}}！"
            ),
            "p1",
            "gpt-4o"
        )
        val session = vm.activeSession!!
        val helper = vm.helperFor(session)

        // Exercise synchronous JavaBridge RPCs from a background thread (never touching SnapshotStateList).
        val bridgeError = AtomicReference<Throwable?>()
        val buttonsJson = AtomicReference<String>()
        val chatJson = AtomicReference<String>()
        val contextJson = AtomicReference<String>()
        val latch = CountDownLatch(1)
        Thread {
            try {
                helper.rpc(
                    JSONObject()
                        .put("op", "buttons.set")
                        .put("script_id", "s1")
                        .put("buttons", JSONArray().put(JSONObject().put("name", "状态栏").put("visible", true)))
                        .toString()
                )
                buttonsJson.set(helper.rpc(JSONObject().put("op", "buttons.get").put("script_id", "s1").toString()))
                chatJson.set(helper.rpc(JSONObject().put("op", "chat.get").put("range", "0").toString()))
                contextJson.set(helper.rpc(JSONObject().put("op", "context").toString()))
            } catch (t: Throwable) {
                bridgeError.set(t)
            } finally {
                latch.countDown()
            }
        }.start()
        assertTrue(latch.await(5, TimeUnit.SECONDS))
        assertNull("Unexpected error on bridge thread: ${bridgeError.get()}", bridgeError.get())
        assertEquals("状态栏", JSONObject(buttonsJson.get()).getJSONArray("buttons").getJSONObject(0).getString("name"))
        assertEquals(1, JSONObject(chatJson.get()).getJSONArray("messages").length())
        assertEquals("艾莉娅", JSONObject(contextJson.get()).getString("name2"))

        // Deleting the session closes its helper and blocks subsequent async callbacks.
        val orphanReplyCalled = AtomicBoolean(false)
        vm.deleteSession(session.id)
        assertTrue(helper.isClosed)
        helper.rpcAsync(JSONObject().put("op", "slash").put("command", "/echo hi").toString()) { reply ->
            if (!JSONObject(reply).has("error")) orphanReplyCalled.set(true)
        }
        idleMain()
        assertFalse(orphanReplyCalled.get())
    }

    @Test
    fun worldBookKeyChangesWhenSessionWorldBookSettingsChange() {
        val vm = createVm()
        vm.createSession(RpConfig(card = CharacterCard(name = "艾莉娅", description = "", personality = "", scenario = "")), "p1", "gpt-4o")
        val initial = vm.activeSession!!
        val key1 = vm.worldBookKey(initial)

        vm.setCardBookEnabled(false)
        val key2 = vm.worldBookKey(vm.activeSession!!)
        assertNotEquals(key1, key2)

        vm.setChatLorebook("book-1", true)
        val key3 = vm.worldBookKey(vm.activeSession!!)
        assertNotEquals(key2, key3)
    }

    @Test
    fun draftsArePerSessionAndReselectingOrBranchingNeverReassignsText() {
        val vm = createVm()
        vm.createSession(RpConfig(opening = "你好"), "one", "test")
        val first = vm.activeSession!!
        vm.draft = "待发送的第一句"
        assertTrue(vm.selectSession(first.id))
        assertEquals("待发送的第一句", vm.draft)
        vm.createSession(RpConfig(), "two", "test")
        val second = vm.activeSession!!
        assertEquals("", vm.draft)
        vm.draft = "另一句"
        assertTrue(vm.selectSession(first.id))
        assertEquals("待发送的第一句", vm.draft)
        vm.branchFrom(first.messages.first().id)
        assertNotEquals(first.id, vm.activeSessionId)
        assertEquals("", vm.draft)
        assertTrue(vm.selectSession(second.id))
        assertEquals("另一句", vm.draft)
        vm.deleteSession(second.id)
        assertTrue(vm.selectSession(first.id))
        assertEquals("待发送的第一句", vm.draft)
    }

    @Test
    fun memoryEditsRequireCurrentSourceSnapshot() {
        val vm = createVm()
        vm.createSession(RpConfig(opening = "你好"), "one", "test")
        val session = vm.activeSession!!
        vm.setMemoryEnabled(true)
        val first = session.messages.first().id
        val state = RpMemoryState("旧摘要", first, RpMemory.fingerprint(session.messages, first)!!)
        RpMemoryStore(application).saveState(session.id, state)
        assertFalse(vm.reviseMemory(session.id, state, " "))
        assertFalse(vm.reviseMemory(session.id, state, "多".repeat(3001)))
        assertTrue(vm.reviseMemory(session.id, state, "修订后的摘要"))
        assertFalse(vm.reviseMemory(session.id, state, "不应覆盖较新的修订"))
        assertEquals("修订后的摘要", vm.memorySummaryFor(session.id))
    }
}
