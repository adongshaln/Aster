package com.adong.adchat.ui.clawd

import android.content.Context
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ClawdModeTest {
    @Test fun visibilityMatchesEachMode() {
        assertTrue(ClawdMode.Normal.showGreeting && ClawdMode.Normal.showComposer)
        assertTrue(ClawdMode.Quiet.showGreeting && !ClawdMode.Quiet.showComposer)
        assertFalse(ClawdMode.Hidden.showGreeting || ClawdMode.Hidden.showComposer)
    }

    @Test fun displayChangesSurviveRestartWithoutResettingOutfit() {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("clawd-controls-test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val modes = ClawdModeStore(prefs)
        val looks = ClawdGreetingLookStore(prefs)
        looks.savePinnedLook(ClawdGreetingLook.BERET)
        assertEquals(ClawdMode.Normal, modes.load())
        modes.save(ClawdMode.Hidden)
        assertEquals(ClawdMode.Hidden, ClawdModeStore(prefs).load())
        modes.save(ClawdMode.Quiet)
        assertEquals(ClawdMode.Quiet, ClawdModeStore(prefs).load())
        assertEquals(ClawdGreetingLook.BERET, ClawdGreetingLookStore(prefs).loadPinnedLook())
    }
}
