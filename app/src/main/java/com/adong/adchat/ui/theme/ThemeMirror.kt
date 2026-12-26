package com.adong.adchat.ui.theme

import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.graphics.withSave
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Symmetric reveal expands from the selected appearance swatch, including near either edge. */
internal fun mirrorRadius(origin: Float, width: Float, progress: Float): Float =
    (max(origin, width - origin) + 1f) * progress.coerceIn(0f, 1f)

internal const val MIRROR_PIXEL_LIMIT = 1_048_576
internal fun mirrorScale(width: Int, height: Int): Float =
    min(1.0, sqrt(MIRROR_PIXEL_LIMIT.toDouble() / (width.toLong() * height).coerceAtLeast(1L))).toFloat()

internal class ThemeMirror {
    internal var frame by mutableStateOf<MirrorFrame?>(null)
        private set

    /** Only explicit taps in Appearance request a frame. Never read a secure window. */
    fun prepare(view: View, origin: Float, paper: Int) {
        if (!view.isAttachedToWindow || !view.isLaidOut || view.width <= 1 || view.height <= 1) return
        val params = view.rootView.layoutParams as? WindowManager.LayoutParams ?: return
        if (params.flags and WindowManager.LayoutParams.FLAG_SECURE != 0) return
        val scale = mirrorScale(view.width, view.height)
        val bitmap = try {
            Bitmap.createBitmap((view.width * scale).roundToInt(), (view.height * scale).roundToInt(),
                Bitmap.Config.ARGB_8888).also { image ->
                // Local drawing only. Some hardware-only surfaces cannot draw on a software
                // canvas. In that case keep the normal synchronous theme change.
                val canvas = android.graphics.Canvas(image)
                canvas.drawColor(paper)
                canvas.scale(image.width.toFloat() / view.width, image.height.toFloat() / view.height)
                view.draw(canvas)
            }
        } catch (_: RuntimeException) { null } catch (_: OutOfMemoryError) { null }
        frame = bitmap?.let { MirrorFrame(it, origin.coerceIn(0f, view.width.toFloat()), view.width, view.height) }
    }

    fun clear() { frame = null }
}

internal class MirrorFrame(val paper: Bitmap, val x: Float, val width: Int, val height: Int)
internal val LocalThemeMirror = staticCompositionLocalOf<ThemeMirror?> { null }

@Composable
internal fun ThemeMirrorHost(protected: Boolean, content: @Composable () -> Unit) {
    val mirror = remember { ThemeMirror() }
    val enabled = LocalAsterMotionEnabled.current && !protected
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { mirror.clear() }
    if (!enabled) SideEffect { mirror.clear() }
    CompositionLocalProvider(LocalThemeMirror provides mirror.takeIf { enabled }) {
        Box(Modifier.fillMaxSize()) {
            content()
            if (enabled) MirrorOverlay(mirror)
        }
    }
}

@Composable
private fun MirrorOverlay(mirror: ThemeMirror) {
    val frame = mirror.frame ?: return
    val view = LocalView.current
    val progress = remember(frame) { Animatable(0f) }
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    val reflection = remember { Paint(paint).apply { alpha = 84 } }
    val highlight = Accent.copy(alpha = .60f).toArgb()
    val band = remember(highlight) {
        Paint().apply {
            shader = LinearGradient(0f, 0f, 1f, 0f, intArrayOf(0, 0x70ffffff, highlight, 0),
                floatArrayOf(0f, .47f, .51f, 1f), Shader.TileMode.CLAMP)
        }
    }
    DisposableEffect(frame, view) {
        val listener = View.OnLayoutChangeListener { _, l, t, r, b, _, _, _, _ ->
            if (frame.width != r - l || frame.height != b - t) mirror.clear()
        }
        view.addOnLayoutChangeListener(listener)
        onDispose { view.removeOnLayoutChangeListener(listener) }
    }
    LaunchedEffect(frame) {
        progress.animateTo(1f, tween(420, easing = CubicBezierEasing(.26f, .03f, .18f, 1f)))
        if (mirror.frame === frame) mirror.clear()
    }
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
        if (size.width.toInt() != frame.width || size.height.toInt() != frame.height) return@Canvas
        val p = progress.value
        val radius = mirrorRadius(frame.x, size.width, p)
        val old = frame.paper
        val w = size.width
        val h = size.height
        val sx = w / old.width
        val sy = h / old.height
        val ribbon = min(radius, 16f * density) * (1f - p * p)
        val canvas = drawContext.canvas.nativeCanvas
        // Leave the live UI and input hierarchy intact. Only a narrow lip of paper reflects.
        for (direction in -1..1 step 2) {
            val edge = frame.x + direction * radius
            if (edge <= 0f || edge >= w) continue
            canvas.withSave {
                if (direction < 0) clipRect(0f, 0f, edge, h) else clipRect(edge, 0f, w, h)
                scale(sx, sy)
                drawBitmap(old, 0f, 0f, paint)
            }
            if (ribbon <= .5f) continue
            canvas.withSave {
                if (direction < 0) clipRect(edge, 0f, edge + ribbon, h)
                else clipRect(edge - ribbon, 0f, edge, h)
                translate(edge * 2f, 0f)
                scale(-sx, sy)
                drawBitmap(old, 0f, 0f, reflection)
            }
            canvas.withSave {
                translate(edge - ribbon, 0f)
                scale(ribbon * 2f, 1f)
                drawRect(0f, 0f, 1f, h, band)
            }
        }
    }
}
