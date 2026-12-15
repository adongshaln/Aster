package com.adong.adchat

import android.view.KeyEvent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.adong.adchat.data.*
import com.adong.adchat.ui.MainViewModel
import com.adong.adchat.ui.workspace.WorkspaceViewModel
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QuickFindUiTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun keyboardShortcutWorksBeforeAnyTouchAndLeavesPlainTypingAlone() {
        val vm = rule.runOnIdle { ViewModelProvider(rule.activity)[MainViewModel::class.java] }
        rule.waitUntil(12_000) { vm.conversationsLoaded }
        fun shortcut(modifier: Int) = rule.runOnIdle {
            val now = android.os.SystemClock.uptimeMillis()
            val event = KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_K, 0, modifier)
            rule.activity.window.decorView.dispatchKeyEvent(event)
            rule.activity.window.decorView.dispatchKeyEvent(KeyEvent.changeAction(event, KeyEvent.ACTION_UP))
        }
        shortcut(KeyEvent.META_CTRL_ON or KeyEvent.META_ALT_ON)
        rule.onNodeWithTag("global-query").assertDoesNotExist()
        shortcut(KeyEvent.META_CTRL_ON)
        rule.onNodeWithTag("global-query").assertIsDisplayed()
        rule.onNodeWithContentDescription("关闭全局查找").performClick()
        rule.onNodeWithTag("global-query").assertDoesNotExist()
        rule.onNodeWithTag("chat-input").performClick()
        shortcut(KeyEvent.META_META_ON)
        rule.onNodeWithTag("global-query").assertIsDisplayed()
    }

    @Test fun switchingFromATemporaryDraftCanBeCancelledThenConfirmed() {
        val vm = rule.runOnIdle { ViewModelProvider(rule.activity)[MainViewModel::class.java] }
        rule.waitUntil(15_000) { vm.conversationsLoaded }
        val chat = Conversation(title = "安全切换 " + System.nanoTime(), messages =
            listOf(ChatMessage(role = "user", content = "这里是普通对话")))
        rule.runOnIdle {
            vm.newConversation()
            vm.conversations.add(0, chat)
            vm.updateChatInput("之前的草稿")
            vm.startTemporaryChat()
            vm.updateChatInput("请别删")
        }
        try {
            rule.onNodeWithContentDescription("打开侧栏").performClick()
            rule.onNodeWithText(chat.title).performScrollTo().performClick()
            rule.onNodeWithText("结束临时对话并切换？").assertIsDisplayed()
            rule.onNodeWithText("取消").performClick()
            rule.runOnIdle {
                assertTrue(vm.isTemporaryChat)
                assertEquals("请别删", vm.chatInput)
            }
            if (rule.onAllNodesWithText(chat.title).fetchSemanticsNodes().isEmpty())
                rule.onNodeWithContentDescription("打开侧栏").performClick()
            rule.onNodeWithText(chat.title).performScrollTo().performClick()
            rule.onNodeWithText("结束并切换").performClick()
            rule.waitUntil(10_000) { vm.activeConversationId == chat.id }
            rule.runOnIdle {
                assertFalse(vm.isTemporaryChat)
                vm.newConversation()
                assertEquals("之前的草稿", vm.chatInput)
            }
        } finally {
            rule.runOnUiThread {
                vm.endTemporaryChat()
                vm.newConversation()
                vm.updateChatInput("")
                vm.deleteConversation(chat.id)
            }
        }
    }

    @Test fun draftBodySearchOpensTheUnsavedTextWithoutCreatingAVersion() {
        val vm = rule.runOnIdle { ViewModelProvider(rule.activity)[MainViewModel::class.java] }
        val workspace = rule.runOnIdle { ViewModelProvider(rule.activity)[WorkspaceViewModel::class.java] }
        rule.waitUntil(15_000) { vm.conversationsLoaded && !workspace.busy }
        val marker = "苏打水里有薄荷叶${System.nanoTime()}"
        val title = "还没写完${System.nanoTime()}"
        rule.runOnIdle {
            vm.newConversation()
            workspace.showLibrary()
            workspace.createNote()
            workspace.editWriting(workspace.draft!!.copy(title = title, text = marker))
            workspace.stopWriting(keep = true)
        }
        rule.waitUntil(10_000) { !workspace.busy && workspace.draftIndex.any { it.title == title } }
        val id = workspace.draftIndex.first { it.title == title }.id
        try {
            rule.onNodeWithContentDescription("全局查找").performClick()
            rule.onNodeWithTag("global-query").performTextReplacement(marker)
            val hit = "find-Work:draft:$id"
            rule.waitUntil(8_000) { rule.onAllNodesWithTag(hit).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag(hit).performScrollTo().performClick()
            rule.waitUntil(10_000) { workspace.draft != null }
            rule.onNodeWithTag("work-body").assertTextContains(marker)
            rule.runOnIdle {
                assertEquals(0, workspace.detail?.version?.number)
                assertEquals(title, workspace.draft?.title)
            }
            rule.onNodeWithContentDescription("返回").performClick()
            rule.onNodeWithText("保留草稿").performClick()
            rule.waitUntil(10_000) { !workspace.busy && workspace.draft == null }
            rule.onNodeWithTag("workspace-search").performTextReplacement(marker)
            rule.waitUntil(8_000) { rule.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText(title).performScrollTo().assertIsDisplayed()
        } finally {
            rule.runOnUiThread { if (workspace.draft != null) workspace.stopWriting(false) else workspace.deleteDraft(id) }
            rule.waitUntil(8_000) { !workspace.busy }
        }
    }

    @Test fun globalResultsLinkToEarlyMessageAndProjectFromItsMaterials() {
        val vm = rule.runOnIdle { ViewModelProvider(rule.activity)[MainViewModel::class.java] }
        val workspace = rule.runOnIdle { ViewModelProvider(rule.activity)[WorkspaceViewModel::class.java] }
        rule.waitUntil(15_000) { vm.conversationsLoaded }
        val suffix = System.nanoTime().toString().takeLast(7)
        val phrase = "月光照在北山径$suffix"
        val chat = Conversation(title = "归途$suffix", messages = List(23) {
            ChatMessage(role = "user", content = if (it == 1) phrase else "文字行 $it")
        })
        val project = WorkspaceProject(name = "行走计划$suffix",
            materials = listOf(WorkspaceMaterial(name = "路线", text = phrase)))
        rule.runOnIdle {
            vm.newConversation()
            vm.conversations.add(chat)
            workspace.store.save(project)
            vm.updateChatInput("留存输入")
        }
        try {
            rule.onNodeWithContentDescription("全局查找").performClick()
            rule.onNodeWithTag("global-query").performTextReplacement(phrase)
            val target = "find-Chat:${chat.id}"
            rule.waitUntil(8_000) { rule.onAllNodesWithTag(target).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag(target).performScrollTo().performClick()
            rule.waitUntil(8_000) { vm.activeConversationId == chat.id && vm.pendingScrollToMessageId == null }
            rule.onNodeWithText(phrase, substring = true).assertIsDisplayed()
            rule.onNodeWithContentDescription("打开侧栏").performClick()
            rule.onNodeWithText("全局查找").performClick()
            rule.onNodeWithTag("global-query").performTextReplacement(phrase)
            val next = "find-Project:${project.id}"
            rule.waitUntil(8_000) { rule.onAllNodesWithTag(next).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag(next).performScrollTo().performClick()
            rule.waitUntil(8_000) { workspace.projectId == project.id }
            rule.onNodeWithText(project.name).assertIsDisplayed()
            rule.runOnIdle { vm.newConversation(); assertEquals("留存输入", vm.chatInput) }
        } finally {
            rule.runOnUiThread {
                vm.updateChatInput("")
                vm.deleteConversation(chat.id)
                workspace.store.delete(project.id)
            }
        }
    }
}
