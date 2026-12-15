package com.adong.adchat.data

import android.content.Context
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class WritingDraftsTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private fun draft(id: String, text: String, time: Long = 100) = WritingDraft(
        WritingDraftHeader(id, "note:old", 2, "trip", "未定", text.length, time), text
    )

    @Before fun clear() {
        context.deleteDatabase(context.noBackupFilesDir.resolve("aster-writing.db").absolutePath)
    }

    @Test fun bodyOnlySearchTreatsSqlCharactersAsLiteralAndForgetsRemovedText() {
        WritingDrafts(context).use {
            it.save(draft("first", "海岸 %_ Paper's edge"))
            it.save(draft("other", "海边 03"))
            assertEquals(setOf("first"), it.bodyMatches("海岸"))
            assertEquals(setOf("first"), it.bodyMatches("%_"))
            assertEquals(setOf("first"), it.bodyMatches("PAPER'S"))
            assertEquals(emptySet<String>(), it.bodyMatches(" "))
            it.remove("first")
            assertEquals(emptySet<String>(), it.bodyMatches("海岸"))
        }
    }

    @Test fun separateEditingSessionsSurviveCloseWithoutChangingRevisions() {
        val locked = draft("one", "这次不覆盖旧版本。")
        val other = draft("two", "上次写到这里 ✨", 300)
        WritingDrafts(context).use {
            it.save(locked)
            it.save(other)
            it.save(locked.copy(text = "新正文"))
        }
        WritingDrafts(context).use {
            assertEquals(listOf("two", "one"), it.index().map { h -> h.id })
            assertEquals(other, it.read("two"))
            assertEquals("新正文", it.read("one")?.text)
            assertEquals(3, it.read("one")?.header?.characters)
            it.remove("one")
            assertNull(it.read("one"))
            assertEquals(other, it.read("two"))
        }
        WorkArchive(context).use { assertNull(it.read("note:old")) }
        assertTrue(context.noBackupFilesDir.resolve("aster-writing.db").isFile)
    }

    @Test fun rejectsAnOversizeDraftBeforeReplacingTheLastGoodText() {
        val previous = draft("one", "字".repeat(400_000))
        WritingDrafts(context).use {
            it.save(previous)
            assertThrows(IllegalArgumentException::class.java) { it.save(draft("one", previous.text + "新")) }
            assertThrows(IllegalArgumentException::class.java) { it.save(previous.copy(header = previous.header.copy(title = "A".repeat(513)))) }
            assertEquals(previous, it.read("one"))
        }
    }
}
