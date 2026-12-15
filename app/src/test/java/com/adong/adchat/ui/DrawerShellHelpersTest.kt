package com.adong.adchat.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.ModifierNodeElement
import com.adong.adchat.data.ChatMessage
import com.adong.adchat.data.Conversation
import com.adong.adchat.drawerEdgeExclusionRect
import com.adong.adchat.matchSnippet
import com.adong.adchat.searchExcerpt
import com.adong.adchat.filterDrawerConversations
import com.adong.adchat.findDrawerMessageMatch
import com.adong.adchat.ui.theme.AsterSpring
import com.adong.adchat.ui.theme.appleSpringPressable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawerShellHelpersTest {
    @Test fun shortAndLongRowsKeepLateHitsInViewAndDoNotHighlightEllipses() {
        val term = "River14"
        for (sentence in listOf("邮戳上的日期。$term", "潮汐".repeat(28) + term,
                "长段落".repeat(80) + term + "身后".repeat(80))) {
            val row = requireNotNull(matchSnippet(1L, "assistant", sentence, term))
            assertTrue(row.matchStart <= 9)
            assertEquals(term, row.snippet.substring(row.matchStart, row.matchEndExclusive))
            assertTrue(row.snippet.length <= 64)
        }
        val long = "长关键词".repeat(16)
        val result = requireNotNull(matchSnippet(1L, "user", "前言" + long, long, 12))
        assertEquals("…长关键词长关键词长关…", result.snippet)
        assertEquals("长关键词长关键词长关", result.snippet.substring(result.matchStart, result.matchEndExclusive))
    }

    @Test fun emojiAtEitherCutPointRemainWellFormed() {
        for (n in 1..64) {
            val text = "🌊".repeat(n) + "船".repeat(5) + "目标" + "⚓🌙".repeat(n)
            for (limit in 8..70) {
                val row = requireNotNull(text.searchExcerpt("目标", limit))
                assertEquals(row.text, row.text.toByteArray().decodeToString())
                assertTrue(row.text.length <= limit)
                assertEquals("目标", row.text.substring(row.markStart, row.markEnd))
            }
        }
    }

    @Test fun drawerSkipsPresentationMarksAndHighlightsTheVisiblePhrase() {
        val raw = "## 雨后的街道\n\n<n>沈青</n>沿着河岸走。\n\n> 在桥头停下。"
        val message = ChatMessage(role = "assistant", content = raw)
        val chat = Conversation(title = "散步", messages = listOf(message))
        val match = requireNotNull(findDrawerMessageMatch(chat, "沈青沿着"))
        assertEquals("雨后的街道 沈青沿着河岸走。 在桥头停下。", match.snippet)
        assertEquals("沈青沿着", match.snippet.substring(match.matchStart, match.matchEndExclusive))
        assertEquals(raw, message.content)
        assertEquals("人物 | 方向 沈青 | 向东", com.adong.adchat.drawerReadingText("| 人物 | 方向 |\n| --- | --- |\n| <n>沈青</n> | 向东 |"))
    }


    @Test
    fun findDrawerMessageMatchReturnsNullForBlankQueryOrNoMatch() {
        val conversation = Conversation(
            id = "c1",
            title = "技术讨论",
            messages = listOf(
                ChatMessage(id = 101L, role = "user", content = "帮我分析 Android Compose 性能"),
                ChatMessage(id = 102L, role = "assistant", content = "建议先排查重组与主线程 IO")
            )
        )

        assertNull(findDrawerMessageMatch(conversation, ""))
        assertNull(findDrawerMessageMatch(conversation, "   \n\t  "))
        assertNull(findDrawerMessageMatch(conversation, "不存在的关键词"))
    }

    @Test
    fun findDrawerMessageMatchReturnsLatestMatchingMessageIdAndAccurateSnippetBounds() {
        val conversation = Conversation(
            id = "c2",
            title = "架构评审",
            messages = listOf(
                ChatMessage(id = 11L, role = "user", content = "早期的 WAL 模式说明"),
                ChatMessage(id = 12L, role = "assistant", content = "第一条回复没有关键词"),
                ChatMessage(
                    id = 13L,
                    role = "assistant",
                    content = "这是一段非常长的前置说明文字用于测试居中截取效果，接下来我们在 LocalDatabase 里开启 WAL 模式并设置 synchronous 为 NORMAL，以确保并发读写不阻塞。"
                ),
                ChatMessage(id = 14L, role = "user", content = "继续生成 WAL", isContinuation = true)
            )
        )

        val match = findDrawerMessageMatch(conversation, "wal 模式", maxSnippetChars = 40)
        assertNotNull(match)
        match!!
        assertEquals(13L, match.messageId)
        assertEquals("assistant", match.role)
        assertTrue("Snippet should stay bounded: ${match.snippet}", match.snippet.length <= 42)
        assertTrue(match.snippet.startsWith("…"))
        assertTrue(match.snippet.endsWith("…"))
        assertEquals(
            "wal 模式",
            match.snippet.substring(match.matchStart, match.matchEndExclusive).lowercase()
        )
    }

    @Test
    fun findDrawerMessageMatchNormalizesMultilineWhitespace() {
        val conversation = Conversation(
            id = "c3",
            title = "笔记",
            messages = listOf(
                ChatMessage(id = 21L, role = "user", content = "第一行\n\n  Modifier.Node   重构方案")
            )
        )

        val match = findDrawerMessageMatch(conversation, "modifier.node 重构")
        assertNotNull(match)
        match!!
        assertEquals(21L, match.messageId)
        assertEquals(
            "modifier.node 重构",
            match.snippet.substring(match.matchStart, match.matchEndExclusive).lowercase()
        )
    }

    @Test
    fun filterDrawerConversationsAppliesFilterMatchesTitleTagsOrMessagesAndSortsByUpdatedAt() {
        val olderHit = Conversation(
            id = "old",
            title = "日常问答",
            updatedAt = 1_000L,
            messages = listOf(ChatMessage(id = 501L, role = "assistant", content = "请使用 PredictiveBackHandler 处理返回"))
        )
        val newerTitleHit = Conversation(
            id = "new",
            title = "PredictiveBackHandler 改造",
            updatedAt = 2_000L,
            favorite = true,
            messages = listOf(ChatMessage(id = 502L, role = "user", content = "请检查动画"))
        )
        val archivedHit = Conversation(
            id = "arch",
            title = "旧归档",
            updatedAt = 3_000L,
            archived = true,
            tags = listOf("PredictiveBackHandler"),
            messages = emptyList()
        )

        val allMatches = filterDrawerConversations(listOf(olderHit, newerTitleHit, archivedHit), "PredictiveBackHandler", "all")
        assertEquals(listOf("new", "old"), allMatches.map { it.conversation.id })
        assertNull(allMatches[0].matchedMessage)
        assertEquals(501L, allMatches[1].matchedMessage?.messageId)

        val favoriteMatches = filterDrawerConversations(listOf(olderHit, newerTitleHit, archivedHit), "PredictiveBackHandler", "favorites")
        assertEquals(listOf("new"), favoriteMatches.map { it.conversation.id })

        val archivedMatches = filterDrawerConversations(listOf(olderHit, newerTitleHit, archivedHit), "PredictiveBackHandler", "archived")
        assertEquals(listOf("arch"), archivedMatches.map { it.conversation.id })
    }

    @Test
    fun drawerEdgeExclusionRectRespectsSafeInsetsAndAndroid200dpHeightCeiling() {
        val ltr = drawerEdgeExclusionRect(
            widthPx = 1080f,
            heightPx = 2400f,
            edgeWidthPx = 96f,
            maxBandHeightPx = 564f, // 188dp @ 3x density (< 200dp limit)
            topInsetPx = 300f,
            bottomInsetPx = 360f,
            isRtl = false
        )
        assertNotNull(ltr)
        ltr!!
        assertEquals(0f, ltr.left, 0.01f)
        assertEquals(96f, ltr.right, 0.01f)
        assertTrue(ltr.top >= 300f)
        assertTrue(ltr.bottom <= 2040f)
        assertEquals(564f, ltr.height, 0.01f)

        val rtl = drawerEdgeExclusionRect(
            widthPx = 1080f,
            heightPx = 2400f,
            edgeWidthPx = 96f,
            maxBandHeightPx = 564f,
            topInsetPx = 300f,
            bottomInsetPx = 360f,
            isRtl = true
        )
        assertNotNull(rtl)
        rtl!!
        assertEquals(984f, rtl.left, 0.01f)
        assertEquals(1080f, rtl.right, 0.01f)
        assertEquals(564f, rtl.height, 0.01f)

        // When insets leave no vertical room, no exclusion rect is returned.
        assertNull(
            drawerEdgeExclusionRect(
                widthPx = 1080f,
                heightPx = 400f,
                edgeWidthPx = 96f,
                maxBandHeightPx = 564f,
                topInsetPx = 250f,
                bottomInsetPx = 250f,
                isRtl = false
            )
        )
    }

    @Test
    fun appleSpringPressableUsesModifierNodeElementAndPreservesFadeOutSpec() {
        val source = MutableInteractionSource()
        val modifierA = Modifier.appleSpringPressable(
            pressedScale = 0.96f,
            enabled = true,
            enableHaptics = false,
            jellySquish = true,
            interactionSource = source,
            pressedAlpha = 0.92f
        )
        val modifierB = Modifier.appleSpringPressable(
            pressedScale = 0.96f,
            enabled = true,
            enableHaptics = false,
            jellySquish = true,
            interactionSource = source,
            pressedAlpha = 0.92f
        )

        assertTrue(
            "appleSpringPressable must be backed by ModifierNodeElement instead of Modifier.composed",
            modifierA is ModifierNodeElement<*>
        )
        assertEquals(modifierA, modifierB)
        assertEquals(modifierA.hashCode(), modifierB.hashCode())
        assertNotNull(AsterSpring.fadeOutSpec())
    }
}
