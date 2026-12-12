package com.adong.adchat

import com.adong.adchat.media.MediaDownloadProgress
import com.adong.adchat.ui.ImageGenerationPhase
import com.adong.adchat.ui.ImageTaskUiState
import com.adong.adchat.ui.media.MediaDownloadUiState
import com.adong.adchat.ui.media.MediaWorkspacePhase
import com.adong.adchat.ui.screens.chatTailDistance
import org.junit.Assert.*
import org.junit.Test

class ActivityCenterTest {
    @Test fun emptyQueueStaysHiddenAndUnknownLengthNeverInventsAProgressValue() {
        val state = MediaDownloadUiState()
        assertNull(mediaActivity(state))
        val pending = state.copy(phase = MediaWorkspacePhase.Downloading)
        assertNull(mediaActivity(pending)?.percent)
        val known = pending.copy(downloadProgress = MediaDownloadProgress(13, 40))
        assertEquals(32, mediaActivity(known)?.percent)
        assertEquals(true, mediaActivity(pending.copy(phase = MediaWorkspacePhase.Verification))?.attention)
    }

    @Test fun taskProgressUsesCompletedPagesAndStaysBounded() {
        val task = ImageTaskUiState("fixture", 0L, ImageGenerationPhase.Rendering, true, 4, 4,
            completed = 2, total = 4)
        assertEquals(50, imageActivity(task).percent)
        assertEquals(100, imageActivity(task.copy(completed = 6)).percent)
        assertTrue(imageActivity(task).status.contains("翻译"))
        assertNull(imageActivity(task.copy(imageCount = 1, total = 1)).percent)
    }

    @Test fun tailUsesVisibleOverflowAndOnlyJumpsWhenLastMessageIsOffscreen() {
        assertNull(chatTailDistance(100, 95, 180, 150))
        assertEquals(0, chatTailDistance(5, 4, 64, 140))
        assertEquals(12, chatTailDistance(5, 3, 162, 150))
        assertEquals(0, chatTailDistance(0, 0, 0, 0))
    }
}
