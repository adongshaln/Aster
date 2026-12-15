package com.adong.adchat.island

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.RectF
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.adong.adchat.data.ChatImageAttachment
import com.adong.adchat.ui.theme.MotionPreference
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h640dp-mdpi")
class IslandAccessibilityTest {
    private val context get() = RuntimeEnvironment.getApplication()

    private fun children(root: View): List<View> = buildList {
        add(root)
        if (root is ViewGroup) repeat(root.childCount) { addAll(children(root.getChildAt(it))) }
    }

    private fun layout(view: View, w: Int, h: Int) {
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, w, h)
    }

    @Test fun captureFeedbackDistinguishesPrivacyFromLostWindowsAndRateLimits() {
        fun message(code: Int) = screenCaptureFailureMessage(code)
        val protected = message(AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW)
        assertTrue(protected.contains("受保护"))
        assertFalse(protected.contains("重试"))
        assertTrue(message(AccessibilityService.ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY).contains("显示屏"))
        assertTrue(message(AccessibilityService.ERROR_TAKE_SCREENSHOT_INVALID_WINDOW).contains("窗口"))
        assertTrue(message(AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT).contains("稍等"))
        assertTrue(message(AccessibilityService.ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS).contains("权限"))
        assertEquals(message(AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR), message(-1))
    }

    @Test fun overlayActionsExposeOneAccessibleButtonAndHonorReducedMotion() {
        var clicked = 0
        val control = islandActionLabel(context, .94f) { false }.apply {
            text = "重选"
            setOnClickListener { clicked++ }
        }
        assertEquals(android.widget.Button::class.java.name, control.accessibilityClassName)
        control.isPressed = true
        assertEquals(1f, control.scaleX, .01f)
        control.isPressed = false
        assertTrue(control.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null))
        assertEquals(1, clicked)
        assertEquals(1f, control.scaleY, .01f)
    }

    @Test fun presetsAndResizesStayInBoundsAndPreserveMinimumSize() {
        val bounds = RectF(8f, 4f, 328f, 484f)
        var current = RectF()
        for (action in CropAdjustment.entries) repeat(50) {
            current = requireNotNull(action.applyTo(current, bounds, 16f))
            assertTrue(bounds.contains(current))
            assertTrue(current.width() >= 16f && current.height() >= 16f)
        }
        assertEquals(CropAdjustment.entries.size, CropAdjustment.entries.map { it.actionId }.toSet().size)
        assertNull(CropAdjustment.Center.applyTo(current, RectF(), 16f))
    }

    @Test fun talkBackAndKeyboardAdjustmentsNeedSeparateConfirmation() {
        val screenshot = Bitmap.createBitmap(360, 640, Bitmap.Config.ARGB_8888)
        val preference = MotionPreference(context)
        val previous = preference.enabled
        preference.enabled = false
        var confirmations = 0
        val overlay = ScreenSelectionView(context, screenshot, IslandPalette.Light, { confirmations++ }, {})
        try {
            assertTrue(overlay.attach())
            layout(overlay, 360, 640)
            val targets = children(overlay)
            val crop = targets.filterIsInstance<ScreenSelectionView.CropCanvas>().single()
            val confirm = targets.filterIsInstance<TextView>().first { it.text == "就问这里" }
            assertFalse(confirm.isEnabled)
            assertTrue(crop.performAccessibilityAction(CropAdjustment.Top.actionId, null))
            assertTrue(confirm.isEnabled)
            assertTrue(crop.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
            assertTrue(requireNotNull(crop.selectedBounds()).top > 0)
            assertEquals(0, confirmations)
            confirm.performClick()
            assertEquals(1, confirmations)
        } finally {
            overlay.destroy()
            preference.enabled = previous
            screenshot.recycle()
        }
    }

    @Test fun compactPanelKeepsSendPinnedAndUsesOneScrollableReadingArea() {
        val callbacks = object : IslandView.Callbacks {
            override fun onParseRequested(link: IslandLink) = Unit
            override fun onLinkShown(link: IslandLink) = Unit
            override fun onDismissed() = Unit
        }
        val panel = ScreenQuestionPanel(context, callbacks, {}, {})
        val preview = Bitmap.createBitmap(80, 80, Bitmap.Config.ARGB_8888)
        try {
            val first = ScreenQuestionSession(preview = preview,
                attachment = ChatImageAttachment(uri = "", name = "crop.jpg", bytes = byteArrayOf(1)))
            panel.setMotionEnabled(false)
            panel.render(first)
            panel.setCompact(true)
            layout(panel, 320, 180)
            fun button(label: String) = children(panel).filterIsInstance<TextView>().first { it.text == label }
            assertTrue(button("提取文字").measuredHeight >= 48)
            val send = button("发送")
            assertTrue(send.measuredHeight >= 48)
            assertTrue((send.parent as View).bottom <= panel.height)
            panel.render(first.copy(question = "问题", task = StarIslandTaskState(
                action = StarIslandAction.AskScreen, phase = StarIslandPhase.Complete, output = "回答".repeat(200))))
            layout(panel, 320, 180)
            assertTrue(children(panel).filterIsInstance<android.widget.ScrollView>().any { it.canScrollVertically(1) })
            assertTrue((send.parent as View).bottom <= panel.height)
            panel.setCompact(false)
            layout(panel, 320, 480)
            assertTrue(button("转入对话").measuredHeight >= 48)
        } finally {
            preview.recycle()
        }
    }
}
