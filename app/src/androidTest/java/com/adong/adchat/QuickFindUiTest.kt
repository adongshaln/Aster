package com.adong.adchat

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
