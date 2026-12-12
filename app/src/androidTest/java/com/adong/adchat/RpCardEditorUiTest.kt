package com.adong.adchat

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.adong.adchat.data.THEME_FAMILY_LIQUID
import com.adong.adchat.data.THEME_FAMILY_PAPER
import com.adong.adchat.data.THEME_MODE_ASTER
import com.adong.adchat.data.THEME_MODE_DARK
import com.adong.adchat.data.character.CharacterCard
import com.adong.adchat.data.rp.RpConfig
import com.adong.adchat.ui.rp.CardBudget
import com.adong.adchat.ui.rp.RpCardEditor
import com.adong.adchat.ui.rp.cardReading
import com.adong.adchat.ui.theme.AsterTheme
import com.adong.adchat.ui.theme.LocalAsterMotionEnabled
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RpCardEditorUiTest {
    @get:Rule val rule = createAndroidComposeRule<SharedUiTestActivity>()

    private var draft by mutableStateOf(RpConfig(card = CharacterCard("林知", "城中的渡船人", "", "", nickname = "阿知")))
    private val actions = mutableListOf<String>()

    private fun display(session: Boolean = false, wide: Boolean = false) {
        rule.runOnUiThread {
            rule.activity.setContent {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val width = if (wide) 960f else 370f
                    CompositionLocalProvider(
                        LocalDensity provides Density(constraints.maxWidth / width, fontScale = 1f),
                        LocalAsterMotionEnabled provides !wide
                    ) {
                        AsterTheme(
                            themeMode = if (wide) THEME_MODE_DARK else THEME_MODE_ASTER,
                            themeFamily = if (wide) THEME_FAMILY_LIQUID else THEME_FAMILY_PAPER
                        ) {
                            RpCardEditor(
                                config = draft, onChange = { draft = it }, userName = "小雨",
                                editingSession = session, onSave = { actions += "save" },
                                onStart = { actions += "start" }, onExport = { actions += "export" },
                                onBack = { actions += "back" }, onImport = { actions += "import" },
                                draftStatus = "草稿已保存", onSaveCopy = { actions += "copy" },
                                onDiscard = { actions += "discard" }
                            )
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun node(tag: String) = rule.onNodeWithTag("rp-card-$tag")

    @OptIn(ExperimentalTestApi::class)
    @Test fun focusEditorInsertsMacroAtSelectionAndKeepsEveryCharacter() {
        display()
        node("expand-description").performScrollTo().performClick()
        val body = "晨风拂过，" + "江水漫过石阶。".repeat(400)
        node("focus").performTextReplacement(body)
        node("focus").performTextInputSelection(TextRange(1, 3))
        node("macro-char").performClick()
        val expected = body.replaceRange(1, 3, "{{char}}")
        rule.runOnIdle { assertEquals(expected, draft.card.description) }
        rule.onNodeWithContentDescription("完成输入").performClick()
        node("description").assertTextContains(expected)
        node("save").performClick()
        rule.runOnIdle { assertEquals(listOf("save"), actions) }
    }

    @Test fun chooseEditReorderAndRemoveAlternateWithoutStartingAChat() {
        draft = draft.withGreetings(listOf("山间", "渡口"), 1)
        display()
        rule.onNodeWithText("开场").performClick()
        node("add-opening").performClick()
        node("opening").performTextReplacement("第三段")
        node("move-up").performScrollTo().performClick()
        rule.runOnIdle {
            assertEquals(listOf("山间", "第三段", "渡口"), draft.openings)
            assertEquals(1, draft.openingIndex)
            assertEquals("第三段", draft.opening)
        }
        node("delete-opening").performClick()
        rule.onNodeWithText("删除").performClick()
        node("opening-0").performClick()
        rule.runOnIdle {
            assertEquals(listOf("山间", "渡口"), draft.card.greetings)
            assertEquals("山间", draft.opening)
            assertTrue(actions.isEmpty())
        }
        node("start").performClick()
        rule.runOnIdle { assertEquals(listOf("start"), actions) }
    }

    @Test fun nativePreviewExpandsNamesAndIgnoresActiveContent() {
        val source = "<section><strong>{{char}}</strong>向{{user}}招手。" +
            "<script>badScript()</script><img src='https://example.invalid/picture'>" +
            "<iframe src='https://example.invalid/frame'>hidden</iframe></section>"
        draft = draft.withGreetings(listOf(source))
        display(wide = true)
        rule.waitUntil(10_000L) {
            rule.onAllNodesWithTag("rp-card-preview-0").fetchSemanticsNodes().isNotEmpty()
        }
        node("preview-0").assertTextContains("阿知向小雨招手。", substring = true)
        val rendered = cardReading(source, draft, "小雨").text
        assertTrue(rendered.spanStyles.isNotEmpty())
        assertFalse(rendered.text.contains("badScript"))
        assertFalse(rendered.text.contains("example.invalid"))
        assertFalse(rendered.text.contains("hidden"))
        rule.runOnIdle {
            assertEquals(source, draft.opening)
            assertTrue(actions.isEmpty())
        }
    }

    @Test fun sessionCopyAndApplyAreDistinctAndLongAlternatesDoNotInflateContextEstimate() {
        draft = draft.withGreetings(listOf("初次见面", "场景".repeat(10_000)))
        assertEquals(CardBudget.estimate(draft.withGreetings(listOf("初次见面"))), CardBudget.estimate(draft))
        display(session = true)
        node("more").performClick()
        rule.onNodeWithText("另存为角色卡").performClick()
        node("save").performClick()
        rule.runOnIdle { assertEquals(listOf("copy", "save"), actions) }
    }

    @Test fun validationDoesNotDropAnIncompleteDraft() {
        draft = RpConfig()
        display()
        node("name").performTextReplacement("雨巷")
        node("start").performClick()
        rule.onNodeWithText("请写下角色描述、性格、场景或开场白").assertExists()
        rule.runOnIdle {
            assertEquals("雨巷", draft.card.name)
            assertTrue(actions.isEmpty())
        }
    }
}
