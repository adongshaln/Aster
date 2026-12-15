package com.adong.adchat

import com.adong.adchat.data.rp.*
import com.adong.adchat.ui.Transcript
import com.adong.adchat.ui.rp.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class RpReadingNamesTest {
    private val locked = RpPersona(name = "小枝", description = "不应出现在导出里")
    private val connected = RpPersona(name = "晚风", connections = setOf("card:port"))
    private val default = RpPersona(name = "青梅")
    private val readers = RpReadingContext(RpPersonaLibrary(listOf(locked, connected, default), default.id), "河湾")
    private val config = RpConfig(cardId = "port",
        card = RpConfig().card.copy(name = "林澈", nickname = "巡信员"))
    private val opening = RpMessage(role = "assistant",
        swipes = listOf(RpSwipe("{{user}}，{{char}}给你带来一封信。"))).toggleBookmark()
    private val story = RpSession(title = "邮局", config = config, personaId = locked.id, messages = listOf(opening))

    @Test fun identityIsScopedToEachSessionAndRespectsTheFullPriorityOrder() {
        val unlocked = story.copy(personaId = null)
        val other = unlocked.copy(config = config.copy(cardId = "other"))
        assertEquals("小枝", readers.names(story).user)
        assertEquals("晚风", readers.names(unlocked).user)
        assertEquals("青梅", readers.names(other).user)
        assertEquals("河湾", RpReadingContext(fallback = "河湾").names(other).user)
        assertEquals("用户", RpReadingContext().names(story).user)
        assertEquals("巡信员", readers.names(story).character)
    }

    @Test fun bookmarksAndBothSearchSurfacesFindNamesAbsentFromTheRawMessage() = runBlocking {
        val visible = "小枝，巡信员给你带来一封信。"
        assertEquals(visible, story.reviewEntries(readers).matchReview("小枝", ReviewFilter.Marks).single().body)
        val match = requireNotNull(findStoryMatch(story, "巡信员", readers))
        assertEquals(opening.id, match.messageId)
        assertEquals("巡信员", match.snippet.substring(match.matchStart, match.matchEndExclusive))
        val other = story.copy(id = "other", personaId = null)
        val results = findLocalItems("小枝", FindGroup.Story, emptyList(), emptyList(), emptyList(),
            listOf(other, story), emptyList(), readers)
        assertEquals(story.id, results.single().id)
        assertEquals(opening.id, results.single().message)
        assertTrue(results.single().detail.contains(visible))
        assertNull(findStoryMatch(other, "小枝", readers))
    }

    @Test fun exportAndRecapUseOnlyVisibleTextWithoutChangingTheSavedCardOrSession() = runBlocking {
        val source = "<think>保密的规划</think><n>{{CHAR}}</n>推过信封。<USER>签收。"
        val current = opening.copy(swipes = listOf(RpSwipe("未选项"), RpSwipe(source)), swipeId = 1)
        val input = story.copy(messages = listOf(current))
        val line = Transcript.story(input, readers).lines.single().text
        assertTrue(line.contains("巡信员推过信封。小枝签收。"))
        assertEquals(line, input.reviewEntries(readers).single().body)
        for (secret in listOf("未选项", "保密的规划", "{{CHAR}}", "<USER>", locked.description)) {
            assertFalse(line.contains(secret))
        }
        assertEquals(source, input.messages.single().content)
        assertEquals("{{user}}，{{char}}给你带来一封信。", opening.content)
        assertEquals("林澈", input.config.card.name)
    }

    @Test fun codeMacrosAndUntrustedReplacementNamesStayLiteral() {
        val names = RpReadingNames("小{{char}}", "月亮")
        assertEquals("小{{char}} / 月亮 / 月亮 / 小{{char}}",
            names.display("<user> / <BOT> / {{groupNotMuted}} / {{notChar}}"))
        val literal = "`{{user}}`\n\n```txt\n{{char}} <USER>\n```\n\n{{getvar::secret}} {{roll:1d6}} {{persona}}"
        assertEquals(literal, names.display(literal))
    }

    @Test fun oversizedImportedNameCannotAmplifyAnIndexWithoutBound() {
        val raw = "{{char}}".repeat(500)
        val rendered = RpReadingNames("读者", "字".repeat(5000)).display(raw)
        assertTrue(rendered.startsWith("字"))
        assertTrue(rendered.length <= raw.length + 128 * 1024)
    }
}
