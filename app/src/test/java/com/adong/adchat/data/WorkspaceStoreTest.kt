package com.adong.adchat.data

import android.content.Context
import com.adong.adchat.ui.workspace.*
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
class WorkspaceStoreTest {
    private lateinit var context: Context

    @Before fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("aster_workspace_v1", Context.MODE_PRIVATE).edit().clear().commit()
        context.deleteDatabase("aster_works.db")
    }

    @Test fun instructionsAndOnlySelectedReferencesEnterTheRequest() {
        val selected = WorkspaceMaterial(name = "Notes", text = "A\n\"B\"")
        val disabled = WorkspaceMaterial(name = "Private", text = "Sensitive", enabled = false)
        val project = WorkspaceProject(name = "Internal", instructions = "请用中文回答", materials = listOf(selected, disabled),
            profileId = "private-profile", skillSources = listOf("skill-source"))
        assertEquals("项目指令\n请用中文回答", project.contextText(emptySet()))
        val defaults = project.contextText()
        assertTrue(defaults.contains("Notes"))
        assertFalse(defaults.contains("Sensitive"))
        assertFalse(defaults.contains("private-profile"))
        assertFalse(defaults.contains("skill-source"))
        assertFalse(defaults.contains("Internal"))
        val custom = project.contextText(setOf(disabled.id, "unknown"))
        assertTrue(custom.contains("Sensitive"))
        assertFalse(custom.contains("Notes"))
        assertEquals(defaults, project.contextText())
    }

    @Test fun projectDataSurvivesRestartAndDeletingProjectUnlinksOnlyItsConversations() {
        val material = WorkspaceMaterial(name = "策划", text = "纸".repeat(40000))
        val project = WorkspaceProject(name = "手记", materials = listOf(material), model = "custom",
            profileId = "api", lorebookIds = listOf("l1"), skillSources = listOf("s1"))
        val other = WorkspaceProject(name = "阅读")
        WorkspaceStore(context).apply {
            save(project)
            save(other)
            bind("chat-one", project.id)
            bind("chat-two", project.id)
        }
        val reopened = WorkspaceStore(context)
        val loaded = requireNotNull(reopened.projectFor("chat-one"))
        assertEquals(project.copy(updatedAt = loaded.updatedAt), loaded)
        reopened.save(loaded.copy(name = "已改名"))
        assertEquals("已改名", reopened.projectFor("chat-two")?.name)
        reopened.bind("chat-two", other.id)
        reopened.delete(project.id)
        val refreshed = WorkspaceStore(context)
        assertNull(refreshed.projectFor("chat-one"))
        assertNull(refreshed.project(project.id))
        assertEquals(other.id, refreshed.projectFor("chat-two")?.id)
        refreshed.bind("chat-two", null)
        assertNull(WorkspaceStore(context).projectFor("chat-two"))
    }

    @Test fun invalidRecordIsIsolatedAndDisabledReferencesStayDisabled() {
        val material = WorkspaceMaterial(name = "清单", text = "2026", enabled = false)
        val project = WorkspaceProject(name = "策划", materials = listOf(material))
        WorkspaceStore(context).save(project)
        context.getSharedPreferences("aster_workspace_v1", Context.MODE_PRIVATE).edit()
            .putString("project.bad", "invalid").commit()
        val store = WorkspaceStore(context)
        assertEquals(project.id, store.projects.single().id)
        assertEquals("", store.project(project.id)?.contextText())
        store.bind("chat", "missing-project")
        assertNull(store.projectFor("chat"))
    }

    @Test fun generatedFileEditsPreserveOriginalAndRestoringAppendsInsteadOfOverwriting() {
        val entry = WorkHeader("file:42", "report.md", chatId = "chat", messageId = 10L)
        val original = WorkVersion(0, "report.md", "旧版", 1)
        WorkArchive(context).use { archive ->
            val edited = archive.save(entry, "已修改", "新版", original)
            assertEquals(2, edited.number)
            assertEquals(edited, archive.save(entry, "已修改", "新版", original))
            assertEquals("旧版", archive.read(entry.id, 1)?.text)
            assertEquals(setOf(entry.id), archive.search("新版"))
            assertTrue(archive.search("旧版").isEmpty())
            archive.save(entry, original.title, original.text)
        }
        WorkArchive(context).use { archive ->
            val index = archive.index().single()
            assertEquals(entry.messageId, index.messageId)
            assertEquals("chat", index.chatId)
            assertEquals(3, index.version)
            assertEquals("旧版", archive.read(entry.id)?.text)
            assertEquals("新版", archive.read(entry.id, 2)?.text)
            assertTrue(archive.search("新版").isEmpty())
            archive.delete(entry.id)
            assertTrue(archive.index().isEmpty())
            assertNull(archive.read(entry.id))
        }
    }

    @Test fun failedFirstEditLeavesNoPartialRecord() {
        WorkArchive(context).use { archive ->
            val entry = WorkHeader("note:42", "新建")
            assertThrows(IllegalArgumentException::class.java) {
                archive.save(entry, "未保存", " ", WorkVersion(0, "旧版本", "正文", 1L))
            }
            assertNull(archive.read(entry.id))
        }
    }

    @Test fun catalogCombinesLibraryDrawingsAndChatFilesAndExcludesStreamingData() {
        val file = ChatFileAttachment(id = "id", name = "hello.txt", mimeType = "text/plain", content = "hello")
        val saved = WorkHeader("file:id", "已保存", chatId = "chat", messageId = 11L, version = 3)
        val msg = ChatMessage(id = 11L, role = "assistant", content = "Answer", generatedFiles = listOf(file))
        val chat = Conversation(id = "chat", title = "Source", messages = listOf(msg, msg.copy(
            isStreaming = true, generatedFiles = listOf(file.copy(id = "not-ready"))
        )))
        val image = GeneratedImage(id = 7L, prompt = "插图", source = "file:///illustration.png")
        val catalog = workCatalog(listOf(chat, chat.copy(id = "fork")), listOf(image), listOf(saved))
        assertEquals(2, catalog.size)
        val linked = catalog.single { it.id == "file:id" }
        assertEquals(saved, linked.header)
        assertEquals(file, linked.file)
        assertEquals(image, catalog.single { it.id == "image:7" }.image)
        assertEquals(11L, chat.matchingMessage("answer")?.id)
        assertEquals("已保存", workCatalog(emptyList(), emptyList(), listOf(saved)).single().header.title)
    }

    @Test fun officePreviewPreservesTextAndNeverReturnsEncodedBytes() {
        val sources = listOf(
            DocumentFiles.DOCX to "# 报告\n手记",
            DocumentFiles.XLSX to """{"sheets":[{"name":"表格","rows":[["手记",42]]}]}""",
            DocumentFiles.PPTX to """{"slides":[{"title":"报告","bullets":["手记"]}]}"""
        )
        for ((mime, content) in sources) {
            val draft = DocumentFiles.create("file", mime, content)
            val file = ChatFileAttachment(name = "file", mimeType = mime, content = draft.content, encoding = draft.encoding)
            val preview = workspacePreview(context, file)
            assertTrue(preview, preview.contains("手记"))
            assertFalse(preview.startsWith("UEs"))
        }
    }

    @Test fun imagePreviewIsLocalToArtworkDirectories() {
        val privateFile = File(context.filesDir, "notes.dat").apply { writeText("private") }
        val dir = File(context.filesDir, "artworks").apply { mkdirs() }
        val art = File(dir, "drawing.png").apply { writeBytes(byteArrayOf(1, 2)) }
        assertNull(localArtwork(context, "https://example.invalid/remote"))
        assertNull(localArtwork(context, "file://${privateFile.absolutePath}"))
        assertNull(localArtwork(context, "file://${dir.absolutePath}/../notes.dat"))
        assertEquals(art.canonicalFile, localArtwork(context, "file://${art.absolutePath}"))
    }
}
