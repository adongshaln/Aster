package com.adong.adchat

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.adong.adchat.data.ApiProfile
import com.adong.adchat.data.PromptLibrary
import com.adong.adchat.ui.MainViewModel
import com.adong.adchat.ui.clawd.ClawdMode
import com.adong.adchat.ui.clawd.ClawdModeStore
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PromptDeskUiTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private lateinit var vm: MainViewModel
    private val local = ApiProfile(name = "离线测试", baseUrl = "http://127.0.0.1", chatModel = "fixture")
    private lateinit var previous: String
    private var previousMode: ClawdMode? = null
    private val custom = "草稿示例 " + System.nanoTime().toString().takeLast(5)

    @Before fun open() {
        // Keep input focus testable without the intentionally continuous composer animation.
        val modes = ClawdModeStore(rule.activity)
        previousMode = modes.load()
        modes.save(ClawdMode.Quiet)
        vm = rule.runOnIdle { ViewModelProvider(rule.activity)[MainViewModel::class.java] }
        rule.waitUntil(12_000) { vm.conversationsLoaded }
        rule.runOnIdle {
            previous = vm.defaultChatProfile.id
            vm.newConversation()
            vm.saveProfile(local)
            vm.selectDefaultChatProfile(local.id)
            vm.updateChatInput("慢慢写")
            vm.dismissNotice()
        }
        rule.onNodeWithText("提示词").performScrollTo().performClick()
        rule.onNodeWithTag("prompt-desk").assertIsDisplayed()
    }

    @After fun restore() {
        rule.runOnIdle {
            vm.updateChatInput("")
            vm.selectDefaultChatProfile(previous)
            vm.deleteProfile(local.id)
        }
        previousMode?.let { ClawdModeStore(rule.activity).save(it) }
        val store = PromptLibrary(rule.activity)
        val data = store.load()
        data.mine.firstOrNull { it.title == custom }?.let { store.save(data.remove(it.id)) }
    }

    @Test fun fillAndInsertPreservesDraftWithoutSendingOrSavingValues() {
        rule.waitUntil(8_000) { rule.onAllNodesWithText("润色文字").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("润色文字").performScrollTo().performClick()
        rule.onNodeWithTag("prompt-field-原文").assertTextContains("慢慢写")
        rule.onNodeWithTag("prompt-field-读者").performTextInput("同事")
        rule.onNodeWithText("填入草稿").performClick()
        rule.waitUntil(6_000) {
            vm.chatInput.contains("同事") &&
                ViewCompat.getRootWindowInsets(rule.activity.window.decorView)
                    ?.isVisible(WindowInsetsCompat.Type.ime()) == true &&
                rule.onAllNodes(hasTestTag("chat-input") and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("chat-input").assertIsFocused()
        rule.runOnIdle {
            assertEquals(1, Regex("慢慢写").findAll(vm.chatInput).count())
            assertTrue(vm.messages.isEmpty())
            assertFalse(vm.isChatLoading)
        }
        assertFalse(PromptLibrary(rule.activity).load().mine.any { it.body.contains("慢慢写") })
    }

    @Test fun newTemplateCanBeSavedPinnedAndDeleted() {
        rule.waitUntil(8_000) { rule.onAllNodesWithText("梳理想法").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("新建提示词").performClick()
        rule.onNodeWithTag("prompt-title").performTextInput(custom)
        rule.onNodeWithTag("prompt-body").performTextInput("给{{对象}}写一封信")
        rule.onNodeWithText("保存").performClick()
        rule.waitUntil(8_000) { rule.onAllNodesWithText(custom).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("收藏$custom").performClick()
        rule.onNodeWithContentDescription("取消收藏$custom").assertIsDisplayed()
        rule.onNodeWithText(custom).performClick()
        rule.onNodeWithContentDescription("编辑提示词").performClick()
        rule.onNodeWithText("删除提示词").performScrollTo().performClick()
        rule.onNodeWithText("删除").performClick()
        rule.waitUntil(8_000) { PromptLibrary(rule.activity).load().mine.none { it.title == custom } }
        rule.onNodeWithText(custom).assertDoesNotExist()
    }
}
