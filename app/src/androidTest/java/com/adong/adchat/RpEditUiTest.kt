package com.adong.adchat

import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import com.adong.adchat.data.rp.RpMessage
import com.adong.adchat.data.rp.RpSession
import com.adong.adchat.data.rp.RpSwipe
import com.adong.adchat.ui.MainViewModel
import com.adong.adchat.ui.rp.RpScreen
import com.adong.adchat.ui.rp.RpViewModel
import com.adong.adchat.ui.theme.AsterTheme
import com.adong.adchat.ui.theme.LocalAsterMotionEnabled
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class RpEditUiTest {
    @get:Rule val rule = createAndroidComposeRule<SharedUiTestActivity>()

    @Test fun unresolvedModelKeepsDraftAndBookmarkSearchUsesTheDisplayedCharacter() {
        val template = com.adong.adchat.data.rp.RpConfig()
        val initial = RpMessage(role = "assistant", swipes = listOf(RpSwipe("{{char}}带来一封信。"))).toggleBookmark()
        val session = RpSession(title = "邮局", messages = listOf(initial),
            profileId = "unavailable-route-fixture", model = "persisted-model",
            config = template.copy(card = template.card.copy(name = "林澈", nickname = "巡信员")))
        lateinit var vm: RpViewModel
        rule.runOnUiThread {
            val provider = ViewModelProvider(rule.activity)
            vm = provider[RpViewModel::class.java]
            val main = provider[MainViewModel::class.java]
            vm.sessions.add(session)
            assertTrue(vm.selectSession(session.id))
            vm.draft = "信是谁写的？"
            rule.activity.setContent { AsterTheme { RpScreen(vm, main, {}, {}) } }
        }
        try {
            rule.onNodeWithText("未连接模型").assertIsDisplayed()
            rule.onNodeWithText("persisted-model").assertDoesNotExist()
            rule.onNodeWithContentDescription("剧情操作").performClick()
            rule.onNodeWithText("连接剧情模型").assertExists()
            rule.onNodeWithText("回看剧情").performScrollTo().performClick()
            rule.onNodeWithText("书签").performClick()
            rule.onNodeWithTag("rp-review-search").performTextInput("巡信员")
            rule.waitUntil(8_000) {
                rule.onAllNodesWithContentDescription("移除第 1 条书签").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNode(hasText("巡信员带来一封信。") and hasAnyAncestor(hasTestTag("rp-review")))
                .assertIsDisplayed()
            rule.onNodeWithText("{{char}}", substring = true).assertDoesNotExist()
            rule.runOnIdle {
                assertEquals("信是谁写的？", vm.draft)
                assertFalse(vm.generating)
                assertEquals("{{char}}带来一封信。", vm.activeSession!!.messages.single().content)
            }
        } finally {
            rule.runOnIdle { vm.deleteSession(session.id) }
        }
    }

    @Test fun pencilLeavesLaterRepliesOtherCandidatesAndTheDraftIntact() {
        val user = RpMessage(role = "user", swipes = listOf(RpSwipe("回到港口")))
        val reply = RpMessage(role = "assistant", swipes = listOf(RpSwipe("风暴将至。"), RpSwipe("一封来信。")), swipeId = 1)
        val session = RpSession(title = "编辑测试", messages = listOf(user, reply))
        lateinit var vm: RpViewModel
        rule.runOnUiThread {
            val provider = ViewModelProvider(rule.activity)
            vm = provider[RpViewModel::class.java]
            val main = provider[MainViewModel::class.java]
            vm.sessions.add(session)
            assertTrue(vm.selectSession(session.id))
            vm.draft = "保留这份草稿"
            rule.activity.setContent {
                AsterTheme {
                    CompositionLocalProvider(LocalAsterMotionEnabled provides true) { RpScreen(vm, main, {}, {}) }
                }
            }
        }
        try {
            rule.onNodeWithContentDescription("编辑").performClick()
            rule.onNodeWithTag("chat-edit-text").assertTextContains(user.content).performTextReplacement("回到灯塔")
            rule.onNodeWithTag("chat-edit-save").performClick()
            rule.onNodeWithTag("chat-edit-text").assertDoesNotExist()
            rule.runOnIdle {
                assertEquals(session.id, vm.activeSessionId)
                assertEquals("保留这份草稿", vm.draft)
                val updated = requireNotNull(vm.activeSession).messages
                assertEquals(listOf(user.id, reply.id), updated.map { it.id })
                assertEquals("回到灯塔", updated.first().content)
                assertEquals(reply, updated.last())
                assertFalse(vm.generating)
            }
        } finally {
            rule.runOnIdle { vm.deleteSession(session.id) }
        }
    }

    @Test fun reviewBookmarksAndJumpsToEarlierMessagesWithoutOverwritingTheDraft() {
        val messages = List(36) { index ->
            RpMessage(role = if (index % 2 == 0) "user" else "assistant",
                swipes = listOf(RpSwipe(if (index == 2) "港口有一座蓝色灯塔" else "剧情台词 第 $index 行")))
        }
        val session = RpSession(title = "回看测试", messages = messages)
        lateinit var vm: RpViewModel
        rule.runOnUiThread {
            val provider = ViewModelProvider(rule.activity)
            vm = provider[RpViewModel::class.java]
            val main = provider[MainViewModel::class.java]
            vm.sessions.add(session)
            assertTrue(vm.selectSession(session.id))
            vm.draft = "未发送"
            rule.activity.setContent { AsterTheme { RpScreen(vm, main, {}, {}) } }
        }
        try {
            rule.onNodeWithContentDescription("剧情操作").performClick()
            rule.onNodeWithText("回看剧情").performScrollTo().performClick()
            rule.onNodeWithTag("rp-review-search").performTextInput("蓝色灯塔")
            rule.waitUntil(8_000) {
                rule.onAllNodesWithContentDescription("标记第 3 条").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithContentDescription("标记第 3 条").performClick()
            rule.onNodeWithText("书签").performClick()
            rule.onNodeWithContentDescription("移除第 3 条书签").assertIsDisplayed()
            rule.onNodeWithText("港口有一座蓝色灯塔").performClick()
            rule.onNodeWithTag("rp-review").assertDoesNotExist()
            rule.waitUntil(8_000) { vm.pendingJump == null }
            rule.onNodeWithText("港口有一座蓝色灯塔", substring = true).assertIsDisplayed()
            rule.runOnIdle {
                assertEquals("未发送", vm.draft)
                assertTrue(vm.activeSession!!.messages[2].bookmarked)
                assertEquals(session.id, vm.activeSessionId)
            }
        } finally {
            rule.runOnIdle { vm.deleteSession(session.id) }
        }
    }
}
