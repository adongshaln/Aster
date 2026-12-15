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
}
