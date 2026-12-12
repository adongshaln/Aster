package com.adong.adchat.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ConversationStoreMigrationTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences(ConversationStore.LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences(ConversationStore.LEGACY_RECOVERY_PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        File(context.filesDir, ConversationStore.DIR_NAME).deleteRecursively()
    }

    @Test
    fun savesLocalBudgetRejectionsWithoutReclassifyingOtherErrors() {
        val messages = listOf(
            ChatMessage(role = "assistant", content = "尚未发送", isError = true, failedBeforeDispatch = true),
            ChatMessage(role = "assistant", content = "请求失败", isError = true)
        )
        val store = ConversationStore(context)
        store.save(listOf(Conversation(title = "发送状态", messages = messages)))
        assertEquals(messages, ConversationStore(context).load().single().messages)
    }

    @Test
    fun migratesComplexLegacyBlobAndRecoveryLosslesslyAndClearsLegacyKeys() {
        val doc = DocumentFiles.create("report.docx", DocumentFiles.DOCX, "# 季度总结\n完整正文")
        val legacyConv1 = JSONObject()
            .put("id", "conv-complex-1")
            .put("title", "复杂历史对话")
            .put("createdAt", 1_700_000_000_000L)
            .put("updatedAt", 1_700_000_010_000L)
            .put("profileId", "profile-1")
            .put("model", "gpt-5.6-sol")
            .put("titleSummarized", true)
            .put("pinned", true)
            .put("archived", false)
            .put("favorite", true)
            .put("illustrationsEnabled", true)
            .put("tags", JSONArray(listOf("工作", "重要")))
            .put("messages", JSONArray().apply {
                put(JSONObject()
                    .put("id", 1001L)
                    .put("role", "user")
                    .put("content", "帮我分析附图并生成报告")
                    .put("attachments", JSONArray().put(
                        JSONObject()
                            .put("id", "att-1")
                            .put("uri", "content://media/external/images/42")
                            .put("name", "chart.jpg")
                            .put("mimeType", "image/jpeg")
                            .put("size", 24576L)
                            .put("width", 1280)
                            .put("height", 720)
                    )))
                put(JSONObject()
                    .put("id", 1002L)
                    .put("role", "assistant")
                    .put("content", "旧版初步回复")
                    .put("reasoning", "初步推理链")
                    .put("previousContent", "第一版内容")
                    .put("previousReasoning", "第一版推理")
                    .put("profileName", "主力接口")
                    .put("model", "gpt-5.6-sol")
                    .put("usage", JSONObject()
                        .put("inputTokens", 500)
                        .put("cachedTokens", 120)
                        .put("outputTokens", 300)
                        .put("reasoningTokens", 80)
                        .put("totalTokens", 800)
                        .put("cacheRequested", true)
                        .put("cacheKey", "adchat-conv-complex-1")
                        .put("cacheMetricsReported", true)
                        .put("cacheStrategy", "adaptive")
                        .put("providerUsageReported", true))
                    .put("citations", JSONArray().put(
                        JSONObject()
                            .put("title", "参考文档")
                            .put("url", "https://example.com/doc")
                            .put("startIndex", 0)
                            .put("endIndex", 6)
                    ))
                    .put("generatedFiles", JSONArray().apply {
                        put(JSONObject()
                            .put("id", "file-docx")
                            .put("name", doc.name)
                            .put("mimeType", doc.mimeType)
                            .put("content", doc.content)
                            .put("encoding", doc.encoding))
                        put(JSONObject()
                            .put("id", "file-txt")
                            .put("name", "notes.txt")
                            .put("mimeType", "text/plain")
                            .put("content", "纯文本附录")
                            .put("encoding", "utf-8"))
                    })
                    .put("toolActivities", JSONArray().put(
                        JSONObject()
                            .put("id", "tool-1")
                            .put("name", "web_search")
                            .put("label", "已搜索")
                            .put("status", TOOL_STATUS_COMPLETED)
                    ))
                    .put("illustration", ChatIllustration(
                        id = "ill-1",
                        sourceRevision = "rev-1",
                        textProfileId = "profile-1",
                        textModel = "gpt-5.6-sol",
                        imageProfileId = "img-1",
                        title = "星夜",
                        focus = "观测台",
                        prompt = "A starry observatory",
                        source = "file:///tmp/starry.png",
                        status = IllustrationStatus.Complete
                    ).toJson()))
            })

        val legacyConv2 = JSONObject()
            .put("id", "conv/special:id")
            .put("title", "特殊字符 ID 对话")
            .put("createdAt", 1_700_000_005_000L)
            .put("updatedAt", 1_700_000_005_000L)
            .put("messages", JSONArray().put(
                JSONObject().put("id", 2001L).put("role", "user").put("content", "你好")
            ))

        val legacyRecovery = JSONObject()
            .put("id", "conv-complex-1")
            .put("title", "流式临时标题")
            .put("createdAt", 1_700_000_000_000L)
            .put("updatedAt", 1_700_000_020_000L)
            .put("profileId", "profile-1")
            .put("model", "gpt-5.6-sol")
            .put("messages", JSONArray().apply {
                put(legacyConv1.getJSONArray("messages").getJSONObject(0))
                put(legacyConv1.getJSONArray("messages").getJSONObject(1))
                put(JSONObject()
                    .put("id", 1003L)
                    .put("role", "assistant")
                    .put("content", "流式中断前保存的付费片段")
                    .put("reasoning", "中断前思考过程")
                    .put("isInterrupted", true))
            })

        val legacyPrefs = context.getSharedPreferences(ConversationStore.LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
        val recoveryPrefs = context.getSharedPreferences(ConversationStore.LEGACY_RECOVERY_PREFS_NAME, Context.MODE_PRIVATE)
        assertTrue(
            legacyPrefs.edit()
                .putString(ConversationStore.KEY, JSONArray().put(legacyConv1).put(legacyConv2).toString())
                .commit()
        )
        assertTrue(
            recoveryPrefs.edit()
                .putString(ConversationStore.RECOVERY_KEY, legacyRecovery.toString())
                .commit()
        )

        val store = ConversationStore(context)
        val loaded = store.load()

        assertEquals(2, loaded.size)
        val first = loaded.first { it.id == "conv-complex-1" }
        val second = loaded.first { it.id == "conv/special:id" }

        // Recovery merged while preserving metadata & existing illustration.
        assertEquals("复杂历史对话", first.title)
        assertTrue(first.pinned)
        assertTrue(first.favorite)
        assertTrue(first.illustrationsEnabled)
        assertEquals(listOf("工作", "重要"), first.tags)
        assertEquals(3, first.messages.size)
        assertEquals("chart.jpg", first.messages[0].attachments.single().name)
        assertEquals("初步推理链", first.messages[1].reasoning)
        assertEquals("第一版内容", first.messages[1].previousContent)
        assertEquals("星夜", first.messages[1].illustration?.title)
        assertEquals(2, first.messages[1].generatedFiles.size)
        assertEquals("notes.txt", first.messages[1].generatedFiles[1].name)
        assertEquals("纯文本附录", first.messages[1].generatedFiles[1].bytes().decodeToString())
        assertEquals("流式中断前保存的付费片段", first.messages[2].content)
        assertEquals("中断前思考过程", first.messages[2].reasoning)
        assertTrue(first.messages[2].isInterrupted)
        assertEquals("你好", second.messages.single().content)

        // New per-file storage & index exist on disk, and legacy SharedPreferences are safely cleared.
        assertTrue(store.indexFile().isFile)
        assertTrue(store.conversationFile("conv-complex-1").isFile)
        assertTrue(store.conversationFile("conv/special:id").isFile)
        assertFalse(store.recoveryFile().isFile)
        assertNull(legacyPrefs.getString(ConversationStore.KEY, null))
        assertNull(recoveryPrefs.getString(ConversationStore.RECOVERY_KEY, null))

        // Simulated restart with fresh ConversationStore yields identical data.
        val reloaded = ConversationStore(context).load()
        assertEquals(loaded, reloaded)
    }

    @Test
    fun incrementalSaveOnlyTouchesDirtyConversationFile() {
        val store = ConversationStore(context)
        val convA = Conversation(
            id = "conv-alpha",
            title = "未改动对话",
            updatedAt = 1_700_000_001_000L,
            messages = listOf(
                ChatMessage(
                    id = 10L,
                    role = "user",
                    content = "图一",
                    attachments = listOf(ChatImageAttachment(id = "img-a", uri = "file:///a.jpg", name = "a.jpg"))
                )
            )
        )
        val convB = Conversation(
            id = "conv-beta",
            title = "待修改对话",
            updatedAt = 1_700_000_002_000L,
            messages = listOf(ChatMessage(id = 20L, role = "user", content = "初始消息"))
        )

        store.save(listOf(convA, convB))
        val fileA = store.conversationFile(convA.id)
        val fileB = store.conversationFile(convB.id)
        assertTrue(fileA.isFile)
        assertTrue(fileB.isFile)

        val sentinelTime = 1_600_000_000_000L
        assertTrue(fileA.setLastModified(sentinelTime))
        assertTrue(fileB.setLastModified(sentinelTime))

        // convA only differs by transient attachment bytes (not persisted), convB has a new message.
        val convAWithTransientBytes = convA.copy(
            messages = listOf(
                convA.messages.single().copy(
                    attachments = listOf(
                        convA.messages.single().attachments.single().copy(bytes = byteArrayOf(1, 2, 3, 4))
                    )
                )
            )
        )
        val convBUpdated = convB.copy(
            updatedAt = 1_700_000_009_000L,
            messages = convB.messages + ChatMessage(id = 21L, role = "assistant", content = "新回复")
        )

        store.save(listOf(convAWithTransientBytes, convBUpdated))

        assertEquals("Unchanged conversation file must not be rewritten", sentinelTime, fileA.lastModified())
        assertTrue("Dirty conversation file must be rewritten", fileB.lastModified() > sentinelTime)

        val reloaded = ConversationStore(context).load()
        assertEquals(2, reloaded.size)
        assertEquals(2, reloaded.first { it.id == convB.id }.messages.size)
        assertEquals("新回复", reloaded.first { it.id == convB.id }.messages.last().content)
        assertEquals("图一", reloaded.first { it.id == convA.id }.messages.single().content)
    }

    @Test
    fun loadDeduplicatesMessageIdsAndAdvancesWatermark() {
        val highBaseId = ChatMessageIds.next() + 50_000_000L
        val duplicateConversation = JSONObject()
            .put("id", "conv-dup-ids")
            .put("title", "重复 ID 历史对话")
            .put("createdAt", 1_700_000_000_000L)
            .put("updatedAt", 1_700_000_000_000L)
            .put("messages", JSONArray().apply {
                put(JSONObject().put("id", highBaseId).put("role", "user").put("content", "第一条"))
                put(JSONObject().put("id", highBaseId).put("role", "assistant").put("content", "第二条同 ID"))
                put(JSONObject().put("id", highBaseId).put("role", "user").put("content", "第三条同 ID"))
            })

        val legacyPrefs = context.getSharedPreferences(ConversationStore.LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
        legacyPrefs.edit()
            .putString(ConversationStore.KEY, JSONArray().put(duplicateConversation).toString())
            .commit()

        val loaded = ConversationStore(context).load().single()
        val ids = loaded.messages.map { it.id }

        assertEquals(3, ids.size)
        assertEquals(3, ids.toSet().size)
        assertEquals(highBaseId, ids[0])
        assertTrue(ids[1] > highBaseId)
        assertTrue(ids[2] > ids[1])

        val nextGeneratedId = ChatMessageIds.next()
        assertTrue("Watermark must exceed all loaded and deduplicated ids", nextGeneratedId > ids.max())

        // Deduplicated ids must be persisted back to disk.
        val reloaded = ConversationStore(context).load().single()
        assertEquals(ids, reloaded.messages.map { it.id })
    }

    @Test
    fun deletingConversationRemovesFileAndMatchingRecoveryCheckpoint() {
        val store = ConversationStore(context)
        val convA = Conversation(
            id = "conv-delete-me",
            title = "待删除",
            updatedAt = 200L,
            messages = listOf(ChatMessage(id = 301L, role = "user", content = "A"))
        )
        val convB = Conversation(
            id = "conv-keep-me",
            title = "保留",
            updatedAt = 100L,
            messages = listOf(ChatMessage(id = 302L, role = "user", content = "B"))
        )
        store.saveConversation(convA)
        store.saveConversation(convB)
        store.saveStreamRecovery(convA.copy(updatedAt = 250L))
        // Also seed a legacy recovery entry to confirm both new and legacy checkpoints are cleaned.
        val recoveryPrefs = context.getSharedPreferences(ConversationStore.LEGACY_RECOVERY_PREFS_NAME, Context.MODE_PRIVATE)
        recoveryPrefs.edit()
            .putString(ConversationStore.RECOVERY_KEY, JSONObject().put("id", convA.id).put("messages", JSONArray()).toString())
            .commit()

        assertTrue(store.conversationFile(convA.id).isFile)
        assertTrue(store.recoveryFile().isFile)

        store.deleteConversationFile(convA.id)

        assertFalse(store.conversationFile(convA.id).exists())
        assertTrue(store.conversationFile(convB.id).isFile)
        assertFalse(store.recoveryFile().exists())
        assertNull(recoveryPrefs.getString(ConversationStore.RECOVERY_KEY, null))

        val reloaded = ConversationStore(context).load()
        assertEquals(listOf(convB.id), reloaded.map { it.id })
    }

    @Test
    fun failedMigrationPreservesLegacySharedPreferencesWithoutDataLoss() {
        val conv = JSONObject()
            .put("id", "conv-protected")
            .put("title", "不可丢失对话")
            .put("createdAt", 100L)
            .put("updatedAt", 200L)
            .put("messages", JSONArray().put(
                JSONObject().put("id", 501L).put("role", "user").put("content", "重要数据")
            ))
        val legacyPrefs = context.getSharedPreferences(ConversationStore.LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
        legacyPrefs.edit()
            .putString(ConversationStore.KEY, JSONArray().put(conv).toString())
            .commit()

        // Obstruct the conversations directory path with a regular file so migration writes fail.
        val blocker = File(context.filesDir, ConversationStore.DIR_NAME)
        assertTrue(blocker.createNewFile())

        val fallbackLoaded = ConversationStore(context).load()
        assertEquals(1, fallbackLoaded.size)
        assertEquals("重要数据", fallbackLoaded.single().messages.single().content)
        assertNotNull(
            "Legacy SharedPreferences must remain intact when migration verification fails",
            legacyPrefs.getString(ConversationStore.KEY, null)
        )

        // Removing the obstruction allows migration to succeed on the next load.
        assertTrue(blocker.delete())
        val migrated = ConversationStore(context).load()
        assertEquals(1, migrated.size)
        assertEquals("重要数据", migrated.single().messages.single().content)
        assertNull(legacyPrefs.getString(ConversationStore.KEY, null))
    }

    @Test
    fun persistsConversationLorebookIdsAcrossSaveAndRecovery() {
        val store = ConversationStore(context)
        val initial = Conversation(
            id = "conv-wb",
            title = "世界书对话",
            messages = listOf(ChatMessage(role = "user", content = "开局")),
            createdAt = 1_000L,
            updatedAt = 2_000L,
            lorebookIds = listOf("book-1", "book-2")
        )
        store.save(listOf(initial))
        assertEquals(listOf("book-1", "book-2"), ConversationStore(context).load().single().lorebookIds)

        store.saveStreamRecovery(
            initial.copy(
                updatedAt = 3_000L,
                lorebookIds = emptyList(),
                messages = initial.messages + ChatMessage(role = "assistant", content = "部分内容", isInterrupted = true)
            )
        )
        val restored = ConversationStore(context).load().single()
        assertEquals(listOf("book-1", "book-2"), restored.lorebookIds)
        assertEquals(2, restored.messages.size)
    }
}
