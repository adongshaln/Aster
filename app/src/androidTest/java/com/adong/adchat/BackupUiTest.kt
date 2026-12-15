package com.adong.adchat

import android.view.WindowManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.adong.adchat.data.ChatMessage
import com.adong.adchat.data.Conversation
import com.adong.adchat.data.backup.BackupSection
import com.adong.adchat.ui.MainViewModel
import com.adong.adchat.ui.screens.BackupModel
import com.adong.adchat.ui.screens.TransferStep
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupUiTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun screenProtectionFollowsPreferenceAndSecretsRequireConfirmation() {
        val vm = rule.runOnIdle { ViewModelProvider(rule.activity)[MainViewModel::class.java] }
        rule.waitUntil(12_000L) { vm.conversationsLoaded }
        val initial = vm.screenProtected
        val testChat = Conversation(title = "备份测试", messages = listOf(ChatMessage(role = "user", content = "示例")))
        try {
            rule.runOnIdle {
                vm.changeScreenProtection(true)
                vm.conversations.add(testChat)
            }
            rule.runOnIdle {
                assertTrue(rule.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
                vm.changeScreenProtection(false)
            }
            rule.runOnIdle { assertTrue(rule.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE == 0) }
            rule.onNodeWithContentDescription("打开侧栏").performClick()
            rule.onNodeWithText("设置").performClick()
            rule.onNodeWithTag("settings-list").performScrollToNode(hasText("备份与迁移"))
            rule.onNodeWithText("备份与迁移").performClick()
            rule.onNodeWithTag("backup-create").performClick()
            val model = rule.runOnIdle { ViewModelProvider(rule.activity)[BackupModel::class.java] }
            rule.runOnIdle { model.selected = setOf(BackupSection.Chats) }
            rule.onNodeWithText("加密并预览").performScrollTo().assertIsNotEnabled()
            rule.onNodeWithTag("backup-password").performScrollTo().performTextReplacement("demo-password")
            rule.onNodeWithTag("backup-confirm").performScrollTo().performTextReplacement("wrong-password")
            rule.onNodeWithText("加密并预览").performScrollTo().assertIsNotEnabled()
            rule.onNodeWithTag("backup-confirm").performScrollTo().performTextReplacement("demo-password")
            rule.onNodeWithText("加密并预览").performScrollTo().performClick()
            rule.waitUntil(25_000) { !model.busy && model.step == TransferStep.Save }
            rule.onNodeWithText("选择保存位置").performScrollTo().assertIsDisplayed()
            rule.onNodeWithContentDescription("关闭备份").performClick()
            rule.onNodeWithTag("backup-center").assertDoesNotExist()
            rule.runOnIdle { assertNull(model.step) }
        } finally {
            rule.runOnUiThread {
                vm.conversations.removeAll { it.id == testChat.id }
                vm.changeScreenProtection(initial)
            }
        }
    }
}
