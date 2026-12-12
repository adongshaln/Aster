package com.adong.adchat.ui.theme

import android.content.Context
import androidx.compose.ui.text.font.FontFamily
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class MotionPreferenceTest {
    @Test fun observesChangesAcrossWindowsAndDetachesOnDispose() {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("motion-test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val changes = mutableListOf<Boolean>()
        val editor = MotionPreference(prefs)
        val dispose = MotionPreference(prefs).observe { changes += it }
        editor.enabled = false
        assertFalse(MotionPreference(prefs).enabled)
        dispose()
        editor.enabled = true
        assertEquals(listOf(true, false), changes)
        assertTrue(MotionPreference(prefs).enabled)
    }

    @Test fun readingMetricsAndCjkShapingAreSharedByBothFamilies() {
        val paper = asterTypography(ThemeFamily.Paper)
        val glass = asterTypography(ThemeFamily.Liquid)
        assertEquals(FontFamily.Serif, paper.titleLarge.fontFamily)
        assertEquals(FontFamily.SansSerif, glass.titleLarge.fontFamily)
        assertEquals(paper.bodyLarge, glass.bodyLarge)
        assertTrue(paper.labelSmall.fontSize.value >= 12f)
        assertTrue(paper.bodyMedium.lineHeight.value >= paper.bodyMedium.fontSize.value * 1.5f)
        assertEquals(CJK_SAFE_FONT_FEATURES, paper.bodyLarge.fontFeatureSettings)
    }
}
