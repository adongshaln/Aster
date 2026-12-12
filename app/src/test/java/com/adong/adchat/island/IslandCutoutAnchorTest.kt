package com.adong.adchat.island

import android.graphics.Insets
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.Looper
import android.view.DisplayCutout
import android.view.WindowInsets
import android.view.WindowManager
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class IslandCutoutAnchorTest {

    @Test
    fun punchHoleCutoutPathReturnsPhysicalLensCenterInsteadOfZeroAnchoredRectMidpoint() {
        val density = 3f
        // Physical punch hole sits from 13dp..38dp (39px..114px); AOSP boundingRectTop starts at y=0.
        val topRect = Rect(480, 0, 600, 114)
        val pathBounds = RectF(495f, 39f, 585f, 114f)

        val center = IslandCutoutAnchor.computeCenterYPx(topRect, pathBounds, density)
        assertEquals(76.5f, center, 0.01f)

        // OEM stadium/rect cutout path touching y=0 must NOT pull the ring upward to 57px (19dp).
        val zeroAnchoredPathBounds = RectF(480f, 0f, 600f, 114f)
        assertEquals(25.5f * density, IslandCutoutAnchor.computeCenterYPx(topRect, zeroAnchoredPathBounds, density), 0.01f)
    }

    @Test
    fun zeroAnchoredBoundingRectWithoutPathPreservesCalibratedCenterAndClampsShallowNotch() {
        val density = 3f
        // Standard punch-hole boundingRectTop (top=0, bottom=38dp=114px): keep calibrated 25.5dp.
        val punchHoleRect = Rect(480, 0, 600, 114)
        assertEquals(25.5f * density, IslandCutoutAnchor.computeCenterYPx(punchHoleRect, null, density), 0.01f)

        // Shallow notch (bottom=22dp=66px): clamp cleanly inside notch (22 - 6 = 16dp).
        val shallowNotch = Rect(420, 0, 660, 66)
        assertEquals(16f * density, IslandCutoutAnchor.computeCenterYPx(shallowNotch, null, density), 0.01f)

        // Explicit floating rect reported by an OEM (top=12dp=36px, bottom=36dp=108px): midpoint = 72px.
        val explicitFloating = Rect(490, 36, 590, 108)
        assertEquals(72f, IslandCutoutAnchor.computeCenterYPx(explicitFloating, null, density), 0.01f)

        // Null cutout falls back to calibrated 25.5dp.
        assertEquals(25.5f * density, IslandCutoutAnchor.computeCenterYPx(null, null, density), 0.01f)
    }

    @Test
    fun multiCutoutPathIsClippedToTopCutoutBand() {
        val density = 3f
        val topRect = Rect(480, 0, 600, 114)
        val multiPath = Path().apply {
            addCircle(540f, 76.5f, 37.5f, Path.Direction.CW) // top punch-hole: 39..114
            addRect(0f, 2340f, 1080f, 2400f, Path.Direction.CW) // unrelated bottom edge cutout
        }
        val cutout = DisplayCutout.Builder()
            .setSafeInsets(Insets.of(0, 114, 0, 60))
            .setBoundingRectTop(topRect)
            .setBoundingRectBottom(Rect(0, 2340, 1080, 2400))
            .setCutoutPath(multiPath)
            .build()

        val center = IslandCutoutAnchor.centerFromDisplayCutout(cutout, density)
        assertEquals(76.5f, center!!, 0.5f)
    }

    @Test
    fun windowLocalShiftedRootWindowInsetsNeverDriftsIslandDownward() {
        val app = RuntimeEnvironment.getApplication()
        val callbacks = object : IslandView.Callbacks {
            override fun onParseRequested(link: IslandLink) = Unit
            override fun onLinkShown(link: IslandLink) = Unit
            override fun onDismissed() = Unit
        }
        val view = IslandView(app, callbacks, accessibilityOverlay = true)
        try {
            view.attach()
            val params = view.layoutParams as WindowManager.LayoutParams
            val initialY = params.y
            val density = view.resources.displayMetrics.density
            assertEquals(WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS, params.layoutInDisplayCutoutMode)

            // Simulate Android ViewRootImpl translating DisplayCutout into window-local coordinates
            // for an overlay whose frame.top == initialY (< 0): boundingRectTop shifts DOWN by -initialY.
            val shiftDown = (-initialY).coerceAtLeast((8f * density).toInt())
            val shiftedTopRect = Rect(480, shiftDown, 600, shiftDown + (38f * density).toInt())
            val shiftedCutout = DisplayCutout.Builder()
                .setSafeInsets(Insets.of(0, shiftedTopRect.bottom, 0, 0))
                .setBoundingRectTop(shiftedTopRect)
                .build()
            val shiftedInsets = WindowInsets.Builder().setDisplayCutout(shiftedCutout).build()
            view.dispatchApplyWindowInsets(shiftedInsets)
            val attachInfo = org.robolectric.util.ReflectionHelpers.getField<Any?>(view, "mAttachInfo")
            if (attachInfo != null) {
                org.robolectric.util.ReflectionHelpers.setField(attachInfo, "mRootWindowInsets", shiftedInsets)
            }

            // Expand, close, lock-screen suppress, unlock restore, and config refresh must keep Y invariant.
            val link = IslandLinkParser.parse("https://www.bilibili.com/video/BV1xx411c7mD")!!
            view.show(link)
            assertEquals("expanding card must not drift Y downward", initialY, params.y)

            view.collapse()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1_200))
            assertEquals("closing card must not drift Y downward", initialY, params.y)

            view.suppressForSecureDisplay()
            view.restoreAfterTemporaryHide()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
            assertEquals("unlock restore must not drift Y downward", initialY, params.y)

            view.refreshDisplayConfiguration(app.resources.configuration)
            assertEquals("configuration refresh must not drift Y downward", initialY, params.y)
        } finally {
            view.destroy()
        }
    }

    @Test
    fun applicationOverlayAlsoOptsIntoAlwaysCutoutMode() {
        val app = RuntimeEnvironment.getApplication()
        val callbacks = object : IslandView.Callbacks {
            override fun onParseRequested(link: IslandLink) = Unit
            override fun onLinkShown(link: IslandLink) = Unit
            override fun onDismissed() = Unit
        }
        val view = IslandView(app, callbacks, accessibilityOverlay = false)
        try {
            view.attach()
            val params = view.layoutParams as WindowManager.LayoutParams
            assertEquals(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, params.type)
            assertEquals(WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS, params.layoutInDisplayCutoutMode)
        } finally {
            view.destroy()
        }
    }
}
