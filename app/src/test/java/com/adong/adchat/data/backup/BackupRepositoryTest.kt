package com.adong.adchat.data.backup

import android.content.Context
import com.adong.adchat.data.*
import com.adong.adchat.data.character.CharacterCard
import com.adong.adchat.data.rp.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class BackupRepositoryTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Test fun roundTripMakesIndependentCopiesIncludingRevisionHistoryAndDrafts() {
        val store = RpStore(context)
        val repo = BackupRepository(context, store)
        val archive = WorkArchive(context)
        val writing = WritingDrafts(context)
        val projectStore = WorkspaceStore.get(context)
        val key = "pencil-test-password".toCharArray()
        try {
            val chat = Conversation(title = "原对话", profileId = "private-profile", model = "private-model",
                messages = listOf(ChatMessage(role = "assistant", content = "第一场雨", reasoning = "观察", usage = TokenUsage(totalTokens = 340),
                    attachments = listOf(ChatImageAttachment(uri = "content://external/private", name = "file", mimeType = "image/jpeg")),
                    generatedFiles = listOf(ChatFileAttachment(name = "备忘.md", mimeType = "text/markdown", content = "纸上"),
                        ChatFileAttachment(name = "image", mimeType = "image/png", content = "AAAA", encoding = "base64")))))
            ConversationStore(context).saveConversation(chat)
            val project = WorkspaceProject(name = "秋游", profileId = "private-profile", skillSources = listOf("private"),
                materials = listOf(WorkspaceMaterial(name = "计划", text = "烤栗子")))
            projectStore.save(project)
            projectStore.bind(chat.id, project.id)
            val work = WorkHeader("note:old", "初稿", chatId = chat.id, messageId = chat.messages.single().id, projectId = project.id)
            archive.save(work, "初稿", "窗外有雨。")
            archive.save(work, "定稿", "雨停了。")
            writing.save(WritingDraft(WritingDraftHeader("draft", work.id, 2, project.id, "续", 2, 12), "后续"))
            val card = RpCardLibrary(context).save(RpConfig(card = CharacterCard("蓝", "雨", "", "")))
            val session = RpSession(config = card, profileId = "private-profile", cardScriptsAllowed = true,
                cardRegexAllowed = true, messages = listOf(RpMessage(role = "assistant", swipes =
                    listOf(RpSwipe("第一版"), RpSwipe("第二版", usage = TokenUsage(totalTokens = 70))), swipeId = 1)))
            store.save(session)
            val template = PromptTemplate(title = "润色", body = "今天{{内容}}")
            PromptLibrary(context).save(PromptCollection().put(template).pin(template.id))
            val recipe = StudioDraft("落日", "1536x1024", "电影")
            StudioShelf.replaceSaved(context, listOf(recipe))
            val source = repo.collect(BackupSection.entries.toSet(), listOf(chat))
            val encrypted = repo.export(source, key)
            val preview = repo.preview(encrypted.inputStream(), key)
            assertEquals("", preview.chats.single().profileId)
            assertEquals("", preview.projects.single().profileId)
            assertFalse(preview.projects.single().skillSources.isNotEmpty())
            assertNull(preview.sessions.single().cardScriptsAllowed)
            assertEquals(1, archive.index().size)
            assertEquals(listOf(recipe), preview.recipes)
            val restored = repo.restore(preview)
            assertEquals(listOf(recipe), StudioShelf.readSaved(context))
            val copy = restored.chats.single()
            val message = copy.messages.single()
            assertNotEquals(chat.id, copy.id)
            assertNotEquals(chat.messages.single().id, message.id)
            assertTrue(message.attachments.isEmpty())
            assertEquals("纸上", message.generatedFiles.single().content)
            assertEquals("观察", message.reasoning)
            assertNull(message.usage)
            assertEquals("秋游", projectStore.projectFor(copy.id)!!.name)
            assertNotEquals(project.id, projectStore.projectFor(copy.id)!!.id)
            assertFalse(projectStore.projectFor(copy.id)!!.materials.single().enabled)
            assertEquals(project.id, projectStore.projectFor(chat.id)!!.id)
            val restoredWork = restored.works.single()
            assertEquals(copy.id, restoredWork.header.chatId)
            assertEquals(message.id, restoredWork.header.messageId)
            assertEquals("窗外有雨。", archive.read(restoredWork.header.id, 1)!!.text)
            assertEquals("雨停了。", archive.read(restoredWork.header.id)!!.text)
            assertEquals(restoredWork.header.id, writing.read(restored.drafts.single().header.id)!!.header.workId)
            assertEquals(2, ConversationStore(context).load().size)
            val sessionCopy = store.loadSession(restored.sessions.single().id)!!
            assertEquals("第二版", sessionCopy.messages.single().content)
            assertNull(sessionCopy.messages.single().current.usage)
            assertNull(sessionCopy.cardScriptsAllowed)
            assertNull(sessionCopy.cardRegexAllowed)
            assertFalse(sessionCopy.memoryEnabled)
            assertEquals(restored.cards.single().cardId, sessionCopy.config.cardId)
            assertNotEquals(card.cardId, sessionCopy.config.cardId)
            assertTrue(store.loadSession(session.id)!!.cardScriptsAllowed == true)
            assertEquals(2, PromptLibrary(context).load().mine.size)
            assertEquals(2, PromptLibrary(context).load().pinned.size)
        } finally {
            archive.close()
            writing.close()
            store.close()
        }
    }

    @Test fun invalidOrDuplicateRecordsAreRejectedBeforeWriting() {
        val item = Conversation(title = "同一个编号", messages = emptyList())
        val snapshot = BackupContent(chats = listOf(item, item))
        assertThrows(IllegalArgumentException::class.java) { snapshot.independentCopies() }
        val bad = BackedUpWork(WorkHeader(UUID.randomUUID().toString(), "稿", version = 1),
            listOf(WorkVersion(5, "稿", "段落", 12)))
        assertThrows(IllegalArgumentException::class.java) { BackupContent(works = listOf(bad)).validate() }
        assertThrows(IllegalArgumentException::class.java) { BackupContent().validate() }
        val full = PromptCollection((0 until 60).map { PromptTemplate(title = "模板 $it", body = "内容") })
        val another = PromptCollection(listOf(PromptTemplate(title = "额外", body = "正文")))
        assertThrows(IllegalArgumentException::class.java) { BackupRepository.mergePrompts(full, another) }
    }
}
