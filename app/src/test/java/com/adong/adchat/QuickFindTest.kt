package com.adong.adchat

import com.adong.adchat.data.*
import com.adong.adchat.data.rp.*
import com.adong.adchat.ui.workspace.WorkEntry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class QuickFindTest {
    private val message = ChatMessage(role = "assistant", content = "见过<n>冬海</n>的人",
        generatedFiles = listOf(ChatFileAttachment(name = "地图.md", mimeType = "text/markdown", content = "地图")))
    private val chat = Conversation(title = "旅行", messages = listOf(message))
    private val story = RpSession(title = "海港", messages = listOf(
        RpMessage(role = "user", swipes = listOf(RpSwipe("冬海，三年前。"))),
        RpMessage(role = "assistant", swipes = listOf(RpSwipe("老地方。")))))
    private val project = WorkspaceProject(name = "目的地", materials = listOf(WorkspaceMaterial(name = "路线", text = "冬海")))
    private val work = WorkEntry(WorkHeader("doc", "冬海地图"))
    private val card = RpCardSummary("card", "舟", tags = listOf("冬海"))

    private suspend fun search(q: String, group: FindGroup? = null) = findLocalItems(q, group, listOf(chat),
        listOf(project), if (work.header.title.contains(q)) listOf(work) else emptyList(), listOf(story), listOf(card))

    @Test fun exactTargetsRemainDistinctAcrossFiveLocalCollections() = runBlocking {
        val found = search("冬海")
        assertEquals(5, found.size)
        assertEquals(5, found.map { it.key }.distinct().size)
        assertEquals(message.id, found.single { it.group == FindGroup.Chat }.message)
        assertEquals(story.messages.first().id, found.single { it.group == FindGroup.Story }.message)
        assertEquals(project.id, found.single { it.group == FindGroup.Project }.id)
        assertSame(work, found.single { it.group == FindGroup.Work }.work)
        assertEquals("card", found.single { it.group == FindGroup.Card }.id)
    }

    @Test fun nameOfGeneratedFileOpensOriginAndEmptyQueryRespectsArchives() = runBlocking {
        assertEquals(message.id, search("地图.md").single().message)
        val hidden = listOf(chat.copy(archived = true))
        assertTrue(findLocalItems("", FindGroup.Chat, hidden, emptyList(), emptyList(), emptyList(), emptyList()).isEmpty())
        val restored = findLocalItems("旅行", FindGroup.Chat, hidden, emptyList(), emptyList(), emptyList(), emptyList())
        assertTrue(restored.single().detail.startsWith("归档"))
        assertEquals(FindGroup.Card, search("冬海", FindGroup.Card).single().group)
    }
}
