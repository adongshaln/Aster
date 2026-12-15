package com.adong.adchat.island

import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import android.view.DisplayCutout
import android.view.Surface
import android.view.WindowInsets
import android.view.WindowManager
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Resolves the physical front-camera center Y in full-display portrait screen coordinates.
 *
 * Never reads [android.view.View.getRootWindowInsets]: an anchored overlay sits at a negative
 * window Y (above screen top 0) so the 64dp ring centers on the camera. Android translates
 * `rootWindowInsets.displayCutout` into window-local coordinates by offsetting it by `-windowTop`
 * (downward by `|y|`), which creates a feedback attractor that shifts the island downward to
 * `y = 0` and locks it below the camera after the first expand/close/unlock cycle.
 */
internal object IslandCutoutAnchor {
    const val DEFAULT_CUTOUT_CENTER_Y_DP = 25.5f
    private const val MIN_CUTOUT_CENTER_Y_DP = 12f
    private const val MAX_CUTOUT_CENTER_Y_DP = 56f
    private const val TOP_RECT_FALLBACK_MARGIN_DP = 6f
    private const val FLOATING_HOLE_TOP_THRESHOLD_DP = 2f
    private const val FALLBACK_STATUS_BAR_DP = 30

    /**
     * Returns the display-space portrait camera center Y in pixels, or `null` if the display is
     * currently landscape or exposes no top cutout metadata.
     */
    fun resolvePortraitCenterYPx(
        context: Context,
        windowManager: WindowManager,
        density: Float,
    ): Float? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        val displayCutout = displaySpacePortraitCutout(context, windowManager) ?: return null
        return centerFromDisplayCutout(displayCutout, density)
    }

    /** Extract the physical camera center from a screen-space (0,0-origin) [DisplayCutout]. */
    fun centerFromDisplayCutout(cutout: DisplayCutout, density: Float): Float? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        val topRect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            cutout.boundingRectTop
        } else {
            cutout.boundingRects.firstOrNull { it.top <= (12f * density).roundToInt() && it.height() > 0 }
        }
        if (topRect == null || topRect.height() <= 0 || topRect.top < 0) return null

        val pathBounds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            extractTopPathBounds(cutout.cutoutPath, topRect)
        } else {
            null
        }
        return computeCenterYPx(topRect, pathBounds, density)
    }

    /**
     * Pure geometric resolution from a screen-space top cutout rect and optional API 31+ top
     * cutout path bounds.
     */
    fun computeCenterYPx(topRect: Rect?, cutoutPathBounds: RectF?, density: Float): Float {
        val defaultCenter = DEFAULT_CUTOUT_CENTER_Y_DP * density
        val minCenter = MIN_CUTOUT_CENTER_Y_DP * density
        val maxCenter = MAX_CUTOUT_CENTER_Y_DP * density
        if (topRect == null || topRect.height() <= 0 || topRect.top < 0) {
            return defaultCenter
        }

        // Only trust cutoutPath midpoint when the path actually floats below the top bezel
        // (true punch-hole circle). Many OEMs model punch-holes as a y=0..bottom stadium mask,
        // whose (0 + bottom)/2 midpoint sits too high above the physical lens.
        if (cutoutPathBounds != null &&
            cutoutPathBounds.height() > 0f &&
            cutoutPathBounds.top >= FLOATING_HOLE_TOP_THRESHOLD_DP * density &&
            cutoutPathBounds.bottom <= topRect.bottom + 2f
        ) {
            val pathCenter = (cutoutPathBounds.top + cutoutPathBounds.bottom) / 2f
            return pathCenter.coerceIn(minCenter, minOf(maxCenter, topRect.bottom.toFloat().coerceAtLeast(minCenter)))
        }

        // Some OEMs report an explicit floating punch-hole top (> 2dp) directly in boundingRectTop.
        if (topRect.top >= FLOATING_HOLE_TOP_THRESHOLD_DP * density) {
            val rectCenter = (topRect.top + topRect.bottom) / 2f
            return rectCenter.coerceIn(minCenter, maxCenter)
        }

        // Standard AOSP boundingRectTop starts at screen edge top=0 and spans down to lensBottom.
        // Taking (0 + bottom)/2 places a punch-hole ring systematically too high; preserve the
        // calibrated punch-hole center while clamping cleanly inside shallow notches.
        val maxSafeCenter = max(minCenter, topRect.bottom - TOP_RECT_FALLBACK_MARGIN_DP * density)
        return minOf(defaultCenter, maxSafeCenter).coerceIn(minCenter, maxCenter)
    }

    /** Status bar height in portrait screen space for non-accessibility overlay offsets. */
    fun resolveStatusBarHeightPx(
        anchor: android.view.View,
        windowManager: WindowManager,
        density: Float,
    ): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val topInset = runCatching {
                val metrics = windowManager.maximumWindowMetrics
                if (metrics.bounds.height() >= metrics.bounds.width()) {
                    metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
                } else 0
            }.getOrDefault(0)
            if (topInset > 0) return topInset
        }
        val measured = androidx.core.view.ViewCompat.getRootWindowInsets(anchor)
            ?.getInsetsIgnoringVisibility(androidx.core.view.WindowInsetsCompat.Type.statusBars())?.top ?: 0
        return measured.takeIf { it > 0 } ?: (FALLBACK_STATUS_BAR_DP * density).roundToInt()
    }

    private fun displaySpacePortraitCutout(
        context: Context,
        windowManager: WindowManager,
    ): DisplayCutout? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metricsCutout = runCatching {
                val metrics = windowManager.maximumWindowMetrics
                if (metrics.bounds.height() < metrics.bounds.width()) return@runCatching null
                metrics.windowInsets.displayCutout
            }.getOrNull()
            if (metricsCutout != null) return metricsCutout
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val display = runCatching {
                (context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)
                    ?.getDisplay(Display.DEFAULT_DISPLAY)
            }.getOrNull()
            if (display != null) {
                val rotation = display.rotation
                if (rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270) return null
                return runCatching { display.cutout }.getOrNull()
            }
        }
        return null
    }

    private fun extractTopPathBounds(cutoutPath: Path?, topRect: Rect): RectF? {
        if (cutoutPath == null || cutoutPath.isEmpty) return null
        return runCatching {
            val clipped = Path(cutoutPath)
            val topBand = Path().apply { addRect(RectF(topRect), Path.Direction.CW) }
            if (!clipped.op(topBand, Path.Op.INTERSECT) || clipped.isEmpty) return@runCatching null
            RectF().also { clipped.computeBounds(it, true) }.takeIf { it.height() > 0f }
        }.getOrNull()
    }
}
