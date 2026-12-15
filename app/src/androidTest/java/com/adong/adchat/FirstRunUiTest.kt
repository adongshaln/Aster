package com.adong.adchat

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.adong.adchat.data.ApiProfile
import com.adong.adchat.ui.MainViewModel
import com.adong.adchat.ui.workspace.WorkspaceViewModel
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FirstRunUiTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private lateinit var vm: MainViewModel
    private val profile = ApiProfile(name = "First launch", baseUrl = "https://api.openai.com")
    private lateinit var previous: String

    @Before fun open() {
        vm = rule.runOnIdle { ViewModelProvider(rule.activity)[MainViewModel::class.java] }
        rule.waitUntil(12_000) { vm.conversationsLoaded }
        rule.runOnIdle {
            previous = vm.defaultChatProfile.id
            vm.newConversation()
            vm.saveProfile(profile)
            vm.selectDefaultChatProfile(profile.id)
            vm.updateChatInput("")
            vm.dismissNotice()
        }
    }

    @After fun restore() {
        rule.runOnIdle {
            vm.updateChatInput("")
            vm.selectDefaultChatProfile(previous)
            vm.deleteProfile(profile.id)
        }
    }

    @Test fun setupNeverSendsAndBackReturnsToDraft() {
        rule.onNodeWithText("该怎么称呼您？").assertDoesNotExist()
        rule.onNodeWithText("未连接模型").assertIsDisplayed()
        rule.runOnIdle { vm.updateChatInput("等连接后再确认发送") }
        rule.onNodeWithText("连接第一个模型").performScrollTo().performClick()
        rule.onNodeWithTag("connection-guide").assertIsDisplayed()
        rule.onNodeWithTag("connection-DeepSeek").performClick()
        rule.onNodeWithText("https://api.deepseek.com").assertIsDisplayed()
        rule.onNodeWithText("保存").assertIsNotEnabled()
        rule.onNodeWithText("编辑地址与协议").performScrollTo().performClick()
        rule.onNodeWithText("Base URL").performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription("返回").performClick()
        rule.onNodeWithText("放弃").performClick()
        rule.onNodeWithTag("chat-input").assertTextContains("等连接后再确认发送")
        rule.runOnIdle {
            assertTrue(vm.messages.isEmpty())
            assertFalse(vm.isChatLoading)
            assertEquals(profile.baseUrl, vm.defaultChatProfile.baseUrl)
        }
    }

    @Test fun leavingSetupReturnsToTheStoryAndLeavesItsDraftUnsent() {
        val rp = rule.runOnIdle {
            ViewModelProvider(rule.activity)[com.adong.adchat.ui.rp.RpViewModel::class.java]
        }
        val story = rule.runOnIdle {
            rp.createSession(com.adong.adchat.data.rp.RpConfig(opening = "夜晚的潮声"), "missing-fixture", "fixture")
            rp.draft = "这封信寄给谁？"
            requireNotNull(rp.activeSession)
        }
        try {
            rule.onNodeWithContentDescription("打开侧栏").performClick()
            rule.onNodeWithText("剧情").performClick()
            rule.onNodeWithContentDescription("连接模型").performClick()
            // Other instrumentation scenarios may have created valid local providers.
            rule.waitUntil(8_000) {
                rule.onAllNodesWithTag("connection-guide").fetchSemanticsNodes().isNotEmpty() ||
                    rule.onAllNodesWithText("管理 API 与模型").fetchSemanticsNodes().isNotEmpty()
            }
            if (rule.onAllNodesWithText("管理 API 与模型").fetchSemanticsNodes().isNotEmpty()) {
                rule.onNodeWithText("管理 API 与模型").performClick()
            }
            rule.onNodeWithText("连接剧情服务").assertIsDisplayed()
            rule.onNodeWithContentDescription("返回").performClick()
            rule.onNodeWithTag("rp-input").assertTextContains("这封信寄给谁？")
            rule.runOnIdle {
                assertEquals(story.id, rp.activeSessionId)
                assertEquals(story.messages, rp.activeSession!!.messages)
                assertFalse(rp.generating)
                assertTrue(vm.messages.isEmpty())
            }
        } finally {
            rule.runOnIdle { rp.deleteSession(story.id) }
        }
    }

    @Test fun offlineWritingIsOneTapAway() {
        rule.onNodeWithText("写一份文稿").performScrollTo().performClick()
        rule.onNodeWithTag("work-body").assertIsDisplayed()
        rule.runOnIdle {
            assertNotNull(ViewModelProvider(rule.activity)[WorkspaceViewModel::class.java].draft)
            assertTrue(vm.messages.isEmpty())
        }
    }
}
