package com.adong.adchat.ui

import android.content.Intent
import android.net.Uri
import com.adong.adchat.clearMediaHistoryIntent
import com.adong.adchat.clearSharedMediaIntent
import com.adong.adchat.extractMediaHistoryRequest
import com.adong.adchat.extractSharedMediaText
import com.adong.adchat.island.ACTION_OPEN_MEDIA_HISTORY
import com.adong.adchat.island.EXTRA_MEDIA_HISTORY_ID
import com.adong.adchat.island.EXTRA_MEDIA_LOCAL_PATH
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ShellIntentHandlingTest {

    @Test
    fun clearSharedMediaIntentPreventsReplayOnConfigurationChange() {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "  https://www.bilibili.com/video/BV1xx411c7mD  ")
        }
        assertEquals("https://www.bilibili.com/video/BV1xx411c7mD", extractSharedMediaText(sendIntent))

        clearSharedMediaIntent(sendIntent)
        assertNull(sendIntent.action)
        assertNull(sendIntent.getStringExtra(Intent.EXTRA_TEXT))
        assertNull(extractSharedMediaText(sendIntent))

        val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://x.com/test/status/123"))
        assertEquals("https://x.com/test/status/123", extractSharedMediaText(viewIntent))
        clearSharedMediaIntent(viewIntent)
        assertNull(viewIntent.action)
        assertNull(viewIntent.data)
        assertNull(extractSharedMediaText(viewIntent))
    }

    @Test
    fun mediaHistoryIntentExtractsExtrasAndClearsAfterConsumption() {
        val intent = Intent(ACTION_OPEN_MEDIA_HISTORY).apply {
            putExtra(EXTRA_MEDIA_HISTORY_ID, "rec-42")
            putExtra(EXTRA_MEDIA_LOCAL_PATH, "/tmp/demo.mp4")
        }

        val request = extractMediaHistoryRequest(intent)
        assertNotNull(request)
        assertEquals("rec-42", request!!.historyId)
        assertEquals("/tmp/demo.mp4", request.localPath)

        clearMediaHistoryIntent(intent)
        assertNull(intent.action)
        assertNull(intent.getStringExtra(EXTRA_MEDIA_HISTORY_ID))
        assertNull(intent.getStringExtra(EXTRA_MEDIA_LOCAL_PATH))
        assertNull(extractMediaHistoryRequest(intent))
    }
}
