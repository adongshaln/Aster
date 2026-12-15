package com.adong.adchat

import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.adong.adchat.data.ChatMessage
import com.adong.adchat.ui.Transcript
import com.adong.adchat.ui.screens.TranscriptExport
import com.adong.adchat.ui.theme.AsterTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class TranscriptUiTest {
    @get:Rule val rule = createAndroidComposeRule<SharedUiTestActivity>()

    @Test fun selectedTextPreviewMatchesSavedFileWithoutOldTitleOrThoughts() {
        val snapshot = Transcript.chat("旧标题不外传", listOf(
            ChatMessage(id = 1, role = "user", content = "另一轮提问"),
            ChatMessage(id = 2, role = "assistant", content = "另一轮回答"),
            ChatMessage(id = 3, role = "user", content = "下一轮提问"),
            ChatMessage(id = 4, role = "assistant", content = "只保存蓝色段落", reasoning = "私有推理")))
        var text = ""
        var mime = ""
        rule.runOnUiThread { rule.activity.setContent {
            AsterTheme {
                TranscriptExport(false, { snapshot }, {}, { text = it.content; mime = it.mimeType }, {})
            }
        } }
        rule.waitUntil(8_000L) { rule.onAllNodesWithText("纯文本").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("纯文本").performClick()
        rule.onNodeWithText("自选").performScrollTo().performClick()
        rule.onNodeWithTag("export-line-4").performScrollTo().performClick()
        rule.onNodeWithText("预览所选内容").performClick()
        rule.waitUntil(8_000L) { rule.onAllNodesWithTag("transcript-preview").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("只保存蓝色段落", substring = true).assertIsDisplayed()
        rule.onNodeWithText("私有推理", substring = true).assertDoesNotExist()
        rule.onNodeWithText("保存文件").performClick()
        rule.waitUntil(5_000) { text.isNotBlank() }
        assertEquals("text/plain", mime)
        assertTrue(text.contains("只保存蓝色段落"))
        assertFalse(text.contains("私有推理"))
        assertFalse(text.contains("旧标题"))
        assertFalse(text.contains("另一轮"))
    }
}
