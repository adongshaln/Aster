package com.adong.adchat

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Material owns the anchors, drag velocity, cancellation, scrim and back gesture. The page
 * reads that same offset in graphicsLayer, including during a reversal or an interrupted close. */
internal class DrawerMotion(val state: DrawerState) {
    private var widthPx by mutableIntStateOf(0)
    val fraction: Float get() = drawerFraction(state.currentOffset, widthPx, state.isOpen)

    fun measuredSheet(content: @Composable () -> Unit): @Composable () -> Unit = {
        Box(Modifier.onSizeChanged { widthPx = it.width }) { content() }
    }
}

/** Material 3 1.3.2 compares a negative sheet offset to a positive midpoint on slow opens.
 * Observe the native drag without consuming input. Only correct a wrong close after release.
 * A fling already headed to Open, a reversal or a child-owned gesture needs no correction. */
internal fun Modifier.observeDrawerRelease(
    motion: DrawerMotion,
    rtl: Boolean,
    scope: CoroutineScope
): Modifier = pointerInput(motion, rtl) {
    val state = motion.state
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (!state.isClosed || state.isAnimationRunning || motion.fraction > 0f) return@awaitEachGesture
        var peak = 0f
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Final)
            val change = event.changes.singleOrNull()?.takeIf { it.id == down.id } ?: break
            val travel = (change.position.x - down.position.x) * if (rtl) -1f else 1f
            peak = maxOf(peak, travel)
            if (!change.pressed) {
                if (event.type == PointerEventType.Release && shouldCompleteDrawerOpen(
                        motion.fraction, travel, peak, viewConfiguration.touchSlop
                    )) {
                    scope.launch {
                        // Let the native velocity-based settle choose its target first.
                        withFrameNanos { }
                        if (state.isClosed && state.targetValue == DrawerValue.Closed) state.open()
                    }
                }
                break
            }
        }
    }
}

internal fun shouldCompleteDrawerOpen(
    fraction: Float,
    inwardTravel: Float,
    peakTravel: Float,
    touchSlop: Float
): Boolean = fraction >= .5f && inwardTravel > touchSlop && peakTravel - inwardTravel <= touchSlop

internal fun drawerFraction(offset: Float, widthPx: Int, open: Boolean): Float {
    if (widthPx <= 0 || !offset.isFinite()) return if (open) 1f else 0f
    // Anchors remain [-width, 0] in RTL. Material mirrors placement and drag direction.
    return (1f + offset / widthPx).coerceIn(0f, 1f)
}

internal enum class DrawerSwipe { Wait, Allow, Reject }

/** Called after children, before the parent's horizontal recognizer sees a slop crossing. */
internal fun drawerSwipe(
    dx: Float,
    dy: Float,
    touchSlop: Float,
    rtl: Boolean,
    edgeBand: Boolean,
    blocked: Boolean
): DrawerSwipe {
    val vertical = abs(dy)
    val horizontal = abs(dx)
    if (horizontal < touchSlop) return DrawerSwipe.Wait
    val inward = if (rtl) -dx else dx
    val dominance = if (edgeBand) 1.35f else 1.85f
    return if (!blocked && inward > vertical * dominance) DrawerSwipe.Allow else DrawerSwipe.Reject
}
