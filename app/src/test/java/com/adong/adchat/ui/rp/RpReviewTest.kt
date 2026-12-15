package com.adong.adchat.ui.rp

import com.adong.adchat.data.rp.*
import com.adong.adchat.data.backup.portable
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RpReviewTest {
    private val source = RpMessage(role = "assistant", name = "弥生", swipes = listOf(
        RpSwipe("另一条隐藏候选"), RpSwipe("<think>隐藏思考</think><n>弥生</n>走到蓝色灯塔。")
    ), swipeId = 1, extra = JSONObject().put("preserved", "value"))
    private val session = RpSession(messages = listOf(source, RpMessage(role = "user", swipes = listOf(RpSwipe("我知道了。")))))

    @Test fun searchesEarlierSelectedBodiesAndSkipsThoughtsAndOtherCandidates() = runBlocking {
        assertEquals(source.id, findStoryMatch(session, "蓝色灯塔")?.messageId)
        assertNull(findStoryMatch(session, "隐藏候选"))
        assertNull(findStoryMatch(session, "隐藏思考"))
        val rows = session.reviewEntries()
        assertEquals(1, rows.matchReview("弥生", ReviewFilter.Character).size)
        assertTrue(rows.matchReview("弥生", ReviewFilter.User).isEmpty())
        assertEquals(1, rows.matchReview("知道", ReviewFilter.User).size)
    }

    @Test fun bookmarksAreIndependentOfCandidatesPersistAndSurviveSafeBackup() {
        val marked = source.toggleBookmark()
        assertFalse(source.bookmarked)
        assertTrue(marked.bookmarked)
        assertEquals(source.swipes, marked.swipes)
        assertEquals(source.swipeId, marked.swipeId)
        assertEquals("value", marked.toggleBookmark().extra.getString("preserved"))
        val copy = RpSession.fromJson(session.copy(messages = listOf(marked)).toJson()).portable()
        assertTrue(copy.messages.single().bookmarked)
        assertFalse(copy.messages.single().extra.has("preserved"))
    }
}
