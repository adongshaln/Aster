package com.adong.adchat.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ClipboardUtilsTest {

    @Test fun returnsNullWhenClipboardIsEmpty() {
        val context = RuntimeEnvironment.getApplication()
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard?.clearPrimaryClip()

        assertNull(safePasteText(context))
    }

    @Test fun returnsNullWhenClipboardContainsOnlyWhitespace() {
        val context = RuntimeEnvironment.getApplication()
        assertTrue(safeCopyText(context, "blank", "   \n\t  "))
        assertNull(safePasteText(context))
    }

    @Test fun copiesAndPastesTextRoundTrip() {
        val context = RuntimeEnvironment.getApplication()
        assertTrue(safeCopyText(context, "test", "https://example.com/video/1"))
        assertEquals("https://example.com/video/1", safePasteText(context))
    }

    @Test fun safelyHandlesNullClipboardService() {
        val base = RuntimeEnvironment.getApplication()
        val noClipboardContext = object : ContextWrapper(base) {
            override fun getSystemService(name: String): Any? =
                if (name == Context.CLIPBOARD_SERVICE) null else super.getSystemService(name)
        }

        assertFalse(safeCopyText(noClipboardContext, "label", "payload"))
        assertNull(safePasteText(noClipboardContext))
    }

    @Test fun safelyHandlesThrowingClipboardService() {
        val base = RuntimeEnvironment.getApplication()
        val failingContext = object : ContextWrapper(base) {
            override fun getSystemService(name: String): Any? {
                if (name == Context.CLIPBOARD_SERVICE) throw SecurityException("restricted")
                return super.getSystemService(name)
            }
        }

        assertFalse(safeCopyText(failingContext, "label", "payload"))
        assertNull(safePasteText(failingContext))
    }

    @Test fun returnsNullWhenPrimaryClipHasZeroItems() {
        val context = RuntimeEnvironment.getApplication()
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        // Ensure a valid copy followed by empty clip does not crash.
        clipboard?.setPrimaryClip(ClipData.newPlainText("empty", ""))
        assertNull(safePasteText(context))
    }
}
