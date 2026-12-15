package com.adong.adchat

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.adong.adchat.data.ChatFileAttachment
import com.adong.adchat.data.ChatMessage
import com.adong.adchat.data.Conversation
import com.adong.adchat.data.WorkArchive
import com.adong.adchat.data.WorkspaceProject
import com.adong.adchat.data.WritingDrafts
import com.adong.adchat.ui.MainViewModel
import com.adong.adchat.ui.theme.AsterTheme
import com.adong.adchat.ui.theme.Canvas
import com.adong.adchat.ui.workspace.WorkspaceScreen
import com.adong.adchat.ui.workspace.WorkspaceViewModel
import com.adong.adchat.ui.workspace.WorkspaceStart
import com.adong.adchat.ui.workspace.startFrom
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkspaceUiTest {
    @get:Rule val rule = createAndroidComposeRule<SharedUiTestActivity>()
    private val message = ChatMessage(role = "assistant", content = "河边小径\n带上薄荷茶。")
    private val chat = Conversation(title = "周末徒步", messages = listOf(message))
    private val project = WorkspaceProject(name = "本地项目测试")
    private lateinit var main: MainViewModel
    private lateinit var workspace: WorkspaceViewModel
    private var jumped: Pair<String, Long?>? = null
    private var referenced: ChatFileAttachment? = null

    @Before fun setUp() {
        rule.runOnUiThread {
            val models = ViewModelProvider(rule.activity)
            main = models[MainViewModel::class.java]
            workspace = models[WorkspaceViewModel::class.java]
        }
        rule.waitUntil(15_000L) { main.conversationsLoaded }
        rule.runOnUiThread {
            main.conversations.add(0, chat)
            workspace.store.save(project)
            workspace.store.bind(chat.id, project.id)
            rule.activity.setContent {
                AsterTheme {
                    Surface(Modifier.fillMaxSize(), color = Canvas) {
                        WorkspaceScreen(workspace, main, onOpenDrawer = {}, onNewChat = {},
                            onConversation = { id, target -> jumped = id to target },
                            onReference = { referenced = it }, onReferenceImage = {})
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.waitUntil(10_000L) { !workspace.busy }
    }

    @After fun cleanUp() {
        if (::workspace.isInitialized) rule.runOnUiThread {
            workspace.store.delete(project.id)
            main.conversations.removeAll { it.id == chat.id }
        }
        WorkArchive(rule.activity).use { it.delete("message:${chat.id}:${message.id}") }
    }

    @Test fun templatesOnlyFillEditorsAndStayInTheChosenProject() {
        val count = rule.runOnIdle { workspace.store.projects.size }
        rule.onNodeWithContentDescription("项目模板").performClick()
        rule.onNodeWithText("专题研读").performClick()
        rule.onNodeWithText("专题研读").assertIsDisplayed()
        rule.runOnIdle {
            assertEquals(WorkspaceStart.Study.content, workspace.editingProject?.instructions)
            workspace.startFrom(WorkspaceStart.Design)
            assertEquals(WorkspaceStart.Study.title, workspace.editingProject?.name)
            assertEquals(count, workspace.store.projects.size)
        }
        rule.onNodeWithContentDescription("返回").performClick()
        rule.onNodeWithText("放弃修改").performClick()
        rule.runOnIdle { workspace.showLibrary(focusProjectId = project.id) }
        rule.onNodeWithContentDescription("文稿模板").performClick()
        rule.onNodeWithText("会议纪要").performClick()
        rule.onNodeWithTag("work-title").assertTextContains("会议纪要")
        rule.onNodeWithTag("work-body").assertTextContains("后续行动", substring = true)
        rule.runOnIdle {
            assertEquals(project.id, workspace.detail?.entry?.header?.projectId)
            workspace.startFrom(WorkspaceStart.Scene)
            assertEquals(WorkspaceStart.Minutes.content, workspace.draft?.text)
            assertEquals(0, workspace.detail?.version?.number)
        }
        rule.onNodeWithContentDescription("预览文稿").performClick()
        rule.onNodeWithText("负责人", substring = true).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("1 行 · 3 列").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("|  |  |  |", substring = true).assertDoesNotExist()
        rule.onNodeWithContentDescription("返回").performClick()
        rule.onNodeWithText("放弃修改").performClick()
        rule.waitUntil(8_000) { workspace.draft == null && !workspace.busy }
        rule.runOnIdle { assertEquals(count, workspace.store.projects.size) }
    }

    @Test fun writingDraftCanBePreviewedKeptAndRecoveredAsACopyAfterSourceChanges() {
        val title = "待续 · ${project.id.take(6)}"
        val body = "## 城市散步\n沿河慢走，穿过两座石桥。"
        val workId = "message:${chat.id}:${message.id}"
        try {
            rule.runOnIdle { workspace.saveMessage(chat.id, message) }
            rule.waitUntil(10_000L) { !workspace.busy && workspace.detail != null }
            rule.onNodeWithContentDescription("编辑文稿").performClick()
            rule.onNodeWithTag("work-title").performTextReplacement(title)
            rule.onNodeWithTag("work-body").performTextReplacement(body)
            rule.onNodeWithContentDescription("预览文稿").performClick()
            rule.onNodeWithText("沿河慢走", substring = true).assertIsDisplayed()
            rule.onNodeWithContentDescription("返回编辑").performClick()
            rule.waitUntil(8_000L) { workspace.draftIndex.any { it.title == title } }
            rule.onNodeWithContentDescription("返回").performClick()
            rule.onNodeWithText("保留草稿").performClick()
            rule.waitUntil(8_000L) { !workspace.busy && workspace.draft == null }
            rule.onNodeWithContentDescription("返回").performClick()
            WorkArchive(rule.activity).use { archive ->
                archive.save(archive.index().first { it.id == workId }, "另一个版本", "新改动")
            }
            rule.onNodeWithText(title).performScrollTo().performClick()
            rule.waitUntil(8_000L) { !workspace.busy && workspace.draft != null }
            rule.onNodeWithTag("work-body").assertTextContains(body)
            rule.runOnIdle { assertEquals(true, workspace.detail!!.entry.id.startsWith("note:")) }
            rule.onNodeWithContentDescription("返回").performClick()
            rule.onNodeWithText("放弃修改").performClick()
            rule.waitUntil(8_000L) { !workspace.busy && workspace.draft == null }
            WorkArchive(rule.activity).use { archive -> assertEquals("新改动", archive.read(workId)?.text) }
            WritingDrafts(rule.activity).use { db -> assertEquals(false, db.index().any { it.title == title }) }
        } finally {
            WritingDrafts(rule.activity).use { db -> db.index().filter { it.title == title }.forEach { db.remove(it.id) } }
        }
    }

    @Test fun projectSearchOpensTheExactSourceMessage() {
        rule.onNodeWithText(project.name).performClick()
        rule.onNodeWithTag("workspace-project-search").performTextReplacement("薄荷茶")
        rule.waitUntil(10_000L) {
            rule.onAllNodesWithText("带上薄荷茶", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText(chat.title).performScrollTo().performClick()
        rule.runOnIdle { assertEquals(chat.id to message.id, jumped) }
    }

    @Test fun focusedProjectAndLibraryKeepDistinctNavigationTargets() {
        rule.runOnIdle { workspace.showProjects(focusProjectId = project.id) }
        rule.onNodeWithText("在项目中新建对话").assertIsDisplayed()
        rule.runOnIdle { workspace.showLibrary(focusProjectId = project.id) }
        rule.onNodeWithTag("workspace-library-scope").performClick()
        rule.runOnIdle { assertEquals(false, workspace.onlyProject) }
        rule.onNodeWithTag("workspace-library-scope").performClick()
        rule.runOnIdle { assertEquals(true, workspace.onlyProject) }
        rule.onNodeWithContentDescription("新建文稿").performClick()
        rule.runOnIdle { assertEquals(project.id, workspace.detail?.entry?.header?.projectId) }
    }

    @Test fun saveEditCancelAndRestoreHaveIndependentCopies() {
        rule.runOnUiThread { workspace.saveMessage(chat.id, message) }
        rule.waitUntil(10_000L) { !workspace.busy && workspace.detail != null }
        rule.onNodeWithText("查看来源消息").performClick()
        rule.runOnIdle { assertEquals(chat.id to message.id, jumped) }
        rule.onNodeWithContentDescription("编辑文稿").performClick()
        rule.onNodeWithTag("work-body").performTextReplacement("未保存的修改")
        rule.onNodeWithContentDescription("返回").performClick()
        rule.onNodeWithText("放弃修改").performClick()
        rule.onNodeWithText("引用到对话").performClick()
        rule.runOnIdle { assertEquals(message.content, referenced?.content) }
        rule.onNodeWithContentDescription("编辑文稿").performClick()
        rule.onNodeWithTag("work-body").performTextReplacement("改为骑行。")
        rule.onNodeWithText("保存版本").performClick()
        rule.waitUntil(10_000L) { !workspace.busy && workspace.detail?.version?.number == 2 }
        rule.onNodeWithText("版本 2").performClick()
        rule.onNodeWithText("版本 1").performClick()
        rule.waitUntil(10_000L) { !workspace.busy && workspace.detail?.version?.number == 1 }
        rule.onNodeWithText("恢复为最新版本").performClick()
        rule.waitUntil(10_000L) { !workspace.busy && workspace.detail?.version?.number == 3 }
        rule.runOnIdle {
            assertEquals(message.content, workspace.detail?.version?.text)
            assertEquals(message.content, main.conversations.first { it.id == chat.id }.messages.single().content)
        }
    }
}
