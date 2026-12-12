package com.adong.adchat

import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import com.adong.adchat.data.THEME_FAMILY_LIQUID
import com.adong.adchat.data.THEME_MODE_DARK
import com.adong.adchat.data.character.WorldBookEntry
import com.adong.adchat.data.rp.RpCardLibrary
import com.adong.adchat.ui.rp.*
import com.adong.adchat.ui.theme.AsterTheme
import com.adong.adchat.ui.theme.LocalAsterMotionEnabled
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class RpCardLibraryUiTest {
    @get:Rule val rule = createAndroidComposeRule<SharedUiTestActivity>()

    @Test fun restoringDraftAndStartingDoesNotBackfillOrDuplicateHistory() {
        val ctx = rule.activity.application
        val library = RpCardLibrary(ctx)
        assumeTrue("Only use an unoccupied scratch draft", library.loadDraft("new") == null)
        val name = "雾港" + UUID.randomUUID().toString().take(6)
        lateinit var vm: RpViewModel
        rule.runOnUiThread {
            vm = ViewModelProvider(rule.activity)[RpViewModel::class.java]
            rule.activity.setContent {
                AsterTheme(themeMode = THEME_MODE_DARK, themeFamily = THEME_FAMILY_LIQUID) {
                    CompositionLocalProvider(LocalAsterMotionEnabled provides true) { RpCardDeskHost(vm) }
                }
            }
            vm.requestNewSession()
            vm.consumeSetupRequest()
            vm.cardDesk.openLibrary()
        }
        val desk = vm.cardDesk
        fun settle() {
            rule.waitUntil(10_000) { !desk.busy }
            rule.waitForIdle()
        }
        fun click(tag: String) { rule.onNodeWithTag(tag).performClick(); settle() }
        try {
            settle()
            assertFalse(vm.sessions.any { it.title == name })
            val before = vm.sessions.size
            click("card-create")
            rule.onNodeWithTag("rp-card-name").performTextReplacement(name)
            rule.onNodeWithTag("rp-card-description").performTextReplacement("守灯人")
            rule.runOnIdle { desk.back() }
            settle()
            assertEquals(before, vm.sessions.size)
            assertEquals(name, library.loadDraft("new")?.card?.name)
            click("card-create")
            rule.onNodeWithTag("rp-card-description").assertTextContains("守灯人")
            rule.runOnIdle { desk.change(requireNotNull(desk.editor).withGreetings(listOf("秋", "冬"), 1)) }
            click("rp-card-start")
            rule.waitUntil(10_000) { vm.activeSession?.title == name }
            val story = requireNotNull(vm.activeSession)
            assertEquals(before + 1, vm.sessions.size)
            assertEquals("冬", story.messages.single().content)
            assertNull(library.loadDraft("new"))
            val id = requireNotNull(story.config.cardId)
            val card = requireNotNull(library.load(id))
            library.save(card.copy(card = card.card.copy(description = "抄写员")))
            assertEquals("守灯人", vm.activeSession?.config?.card?.description)
        } finally {
            rule.runOnIdle {
                vm.sessions.filter { it.title == name }.forEach { vm.deleteSession(it.id) }
            }
            library.list().filter { it.name == name }.forEach { library.remove(it.id) }
            if (library.loadDraft("new")?.card?.name == name) library.clearDraft("new")
        }
    }

    @Test fun worldBookEditorRequiresAKeywordAndSavesTheEntry() {
        var saved: Pair<String, WorldBookEntry?>? = null
        rule.runOnUiThread {
            rule.activity.setContent {
                AsterTheme(themeMode = THEME_MODE_DARK, themeFamily = THEME_FAMILY_LIQUID) {
                    RpWorldEntryEditor(RpWorldEdit(), {}) { title, entry -> saved = title to entry }
                }
            }
        }
        fun enter(tag: String, text: String) = rule.onNodeWithTag("rp-world-$tag").performScrollTo().performTextReplacement(text)
        fun save() = rule.onNodeWithTag("rp-world-save").performScrollTo().performClick()
        enter("book-name", "雾港来信")
        enter("title", "灯塔")
        enter("content", "灯光每七秒闪烁一次。")
        save()
        rule.runOnIdle { assertNull(saved) }
        enter("keys", "港口\n灯塔")
        save()
        rule.runOnIdle {
            assertEquals("雾港来信", saved?.first)
            assertEquals(listOf("港口", "灯塔"), saved?.second?.keys)
        }
    }
}
