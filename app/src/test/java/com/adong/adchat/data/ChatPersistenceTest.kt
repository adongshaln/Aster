package com.adong.adchat.data

import android.content.Context
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ChatPersistenceTest {
    private lateinit var context: Context

    @Before fun clean() {
        context = RuntimeEnvironment.getApplication()
        File(context.filesDir, ConversationStore.DIR_NAME).deleteRecursively()
        listOf(ConversationStore.LEGACY_PREFS_NAME, ConversationStore.LEGACY_RECOVERY_PREFS_NAME, "adchat_chat_session")
            .forEach { context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit() }
    }

    @Test fun largeLibraryAndUnreadableFilesSurviveOrdinarySaves() {
        val store = ConversationStore(context)
        val library = (1..103).map {
            Conversation(id = "c$it", title = "第 $it 个会话", updatedAt = it.toLong(), messages = emptyList())
        }
        store.save(library)
        val broken = store.conversationFile("broken")
        broken.writeText("{bad")
        assertEquals(library.asReversed(), store.load())
        assertEquals(1, store.unreadableFileCount)
        store.save(library.drop(1))
        assertEquals(library.asReversed(), store.load())
        store.save(library.drop(1), deletedIds = setOf(library.first().id))
        assertFalse(store.conversationFile(library.first().id).exists())
        assertEquals(library.drop(1).asReversed(), store.load())
        assertEquals("{bad", broken.readText())
    }

    @Test fun allDraftsRoundTripEvenWhenAnImportedDraftExceedsThirtyThousandCharacters() {
        val document = DocumentImport.append("开头", "字".repeat(35_000) + "核对结尾 🏁")
        val drafts = (1..104).associate { "c$it" to if (it == 104) document else "草稿$it" }
        ChatSessionStore(context).save(drafts, "c104")
        assertEquals(drafts, ChatSessionStore(context).load().drafts)
    }

    @Test fun malformedMessageArraysAreNeverRewrittenAsEmptyConversations() {
        val store = ConversationStore(context)
        val old = context.getSharedPreferences(ConversationStore.LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
        val mixed = """[{"id":"usable","messages":[]},{"id":"bad-entry","messages":[null]}]"""
        old.edit().putString(ConversationStore.KEY, mixed).commit()
        val broken = store.conversationFile("broken")
        broken.parentFile!!.mkdirs()
        val malformed = """{"id":"broken","messages":"unreadable"}"""
        broken.writeText(malformed)
        val loaded = store.load()
        assertEquals("usable", loaded.single().id)
        assertEquals(2, store.unreadableFileCount)
        assertTrue(old.all.values.contains(mixed))
        store.save(loaded)
        assertEquals(malformed, broken.readText())
    }

    @Test fun compactCheckpointPreservesNewerMetadataAndNeverReplacesTheCompletedReply() {
        val store = ConversationStore(context)
        val longQuestion = ChatMessage(role = "user", content = "历史原文".repeat(4000))
        val owner = Conversation(id = "owner", title = "旧标题", messages = listOf(longQuestion), updatedAt = 1L)
        val reply = ChatMessage(role = "assistant", content = "未完", isInterrupted = true)
        store.save(listOf(owner))
        store.saveStreamRecovery(owner.copy(messages = owner.messages + reply, updatedAt = 2L))
        val raw = JSONObject(store.recoveryFile().readText())
        assertEquals(1, raw.getJSONArray("messages").length())
        assertEquals(longQuestion.id, raw.getLong("baseMessageId"))
        val renamed = owner.copy(title = "新标题", tags = listOf("归档前"), updatedAt = 3L)
        store.save(listOf(renamed))
        val restored = ConversationStore(context).load().single()
        assertEquals("新标题", restored.title)
        assertEquals(renamed.tags, restored.tags)
        assertEquals(owner.messages + reply, restored.messages)
        assertFalse(store.recoveryFile().exists())

        store.save(listOf(renamed.copy(updatedAt = 4L)))
        store.saveStreamRecovery(renamed.copy(messages = owner.messages + reply, updatedAt = 6L))
        val finished = renamed.copy(messages = owner.messages + reply.copy(content = "完毕", isInterrupted = false), updatedAt = 5L)
        store.save(listOf(finished))
        assertEquals(finished, ConversationStore(context).load().single())
        assertFalse(store.recoveryFile().exists())
    }

    @Test fun fullCheckpointCanRestoreBeforeBaseSaveAndInvalidCheckpointIsPreserved() {
        val store = ConversationStore(context)
        val owner = Conversation(id = "new", title = "新会话", messages = listOf(
            ChatMessage(role = "user", content = "问题"),
            ChatMessage(role = "assistant", content = "回复", isInterrupted = true)
        ))
        store.saveStreamRecovery(owner)
        assertEquals(2, JSONObject(store.recoveryFile().readText()).getJSONArray("messages").length())
        assertEquals(owner, store.load().single())
        store.recoveryFile().writeText("{broken")
        assertEquals(owner, store.load().single())
        assertTrue(store.recoveryFile().parentFile!!.listFiles().orEmpty().any {
            it.name.endsWith(".bak") && it.readText() == "{broken"
        })
    }

    @Test fun fullCheckpointHandlesReorderedWritesAndClockSkew() {
        val owner = Conversation(id = "owner", title = "请求发起时", model = "原模型", messages = listOf(
            ChatMessage(role = "user", content = "问题")
        ), updatedAt = 1L)
        val partial = ChatMessage(role = "assistant", content = "", reasoning = "推理中", isInterrupted = true)
        val newerBase = owner.copy(title = "改名后", model = "下次模型", updatedAt = 5L)
        val store = ConversationStore(context)
        store.saveStreamRecovery(owner.copy(messages = owner.messages + partial, updatedAt = 2L))
        store.save(listOf(newerBase))
        val restored = ConversationStore(context).load().single()
        assertEquals(newerBase.title, restored.title)
        assertEquals(newerBase.model, restored.model)
        assertEquals(partial, restored.messages.last())

        ConversationStore(context).saveStreamRecovery(owner.copy(messages = owner.messages + partial, updatedAt = 10L))
        val complete = newerBase.copy(messages = owner.messages + partial.copy(content = "完整答复", isInterrupted = false))
        store.save(listOf(complete))
        assertEquals(complete, ConversationStore(context).load().single())
        assertFalse(store.recoveryFile().exists())
    }

    @Test fun usageSurvivesRegenerationAndBranchesWithoutRecordingPromptOrResponseBodies() = runBlocking {
        val file = File(context.filesDir, "ledger-${System.nanoTime()}.jsonl")
        val store = ChatUsageStore(file)
        val usage = TokenUsage(inputTokens = 123, outputTokens = 45, totalTokens = 168,
            cacheKey = "adchat-orig", providerUsageReported = true)
        val message = ChatMessage(role = "assistant", id = 31L, content = "这段文字不应进入账本", usage = usage)
        val owner = Conversation(id = "orig", title = "标题不得入账", messages = listOf(message))
        val fork = owner.copy(id = "fork", messages = listOf(message.copy(id = 32L)))
        assertTrue(store.restore(listOf(owner, fork)))
        assertEquals(1, store.records.size)
        assertTrue(store.records.single().estimatedTime)
        val generated = ChatUsageRecord("chat:orig:33", "orig", System.currentTimeMillis(), "API", "model", usage)
        assertTrue(store.record(generated))
        assertTrue(ChatUsageStore(file).record(generated))
        assertEquals(2, store.records.size)
        assertFalse(file.readText().contains(message.content))
        assertFalse(file.readText().contains(owner.title))
        val copy = File(context.filesDir, "restarted-${System.nanoTime()}.jsonl")
        file.copyTo(copy)
        copy.appendText("{torn")
        val restarted = ChatUsageStore(copy)
        assertTrue(restarted.restore(emptyList()))
        assertEquals(store.records, restarted.records)
        val rp = generated.copy(id = "rp:1", mode = "rp", createdAt = generated.createdAt + 1)
        assertTrue(restarted.record(rp))
        assertEquals(3, restarted.records.size)
        assertEquals(usage, restarted.records.first().usage)
    }
}
