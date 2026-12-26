package com.adong.adchat.ui.components

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.adong.adchat.ui.theme.Accent
import com.adong.adchat.ui.theme.LocalAsterMotionEnabled
import kotlin.math.abs
import kotlin.math.min

/**
 * Travel along the outline at constant distance per frame, including the corners.
 * Only the illuminated fragment changes. No blur, bitmap readback or clock at rest.
 */
@Composable
internal fun Modifier.asterFlowBorder(active: Boolean, shape: Shape, color: Color = Accent): Modifier {
    if (!active || !LocalAsterMotionEnabled.current) return this
    val phase by rememberInfiniteTransition(label = "task-light").animateFloat(
        0f, 1f, infiniteRepeatable(tween(2350, easing = LinearEasing)), label = "perimeter"
    )
    return drawWithCache {
        val bevel = 1.dp.toPx()
        if (size.minDimension <= bevel * 2) return@drawWithCache onDrawWithContent { drawContent() }
        val dimensions = Size(size.width - 2 * bevel, size.height - 2 * bevel)
        val path = Path().apply { addOutline(shape.createOutline(dimensions, layoutDirection, this@drawWithCache)) }
        val curve = PathMeasure().apply { setPath(path, true) }
        val length = curve.length
        val tail = min(length * 0.31f, 132.dp.toPx())
        val fragment = Path()
        val line = Stroke(1.55.dp.toPx(), cap = StrokeCap.Round)
        val glint = Stroke(0.75.dp.toPx(), cap = StrokeCap.Round)
        val light = lerp(color, Color.White, .58f)
        onDrawWithContent {
            drawContent()
            if (length <= 0f) return@onDrawWithContent
            val rtl = layoutDirection == LayoutDirection.Rtl
            val head = (if (rtl) 1f - phase else phase) * length
            inset(bevel) {
                for (i in 0..7) {
                    val n = i / 7f
                    val span = tail * (1f - n * .93f)
                    val start = if (rtl) head else head - span
                    val end = if (rtl) head + span else head
                    fragment.rewind()
                    if (start < 0f) curve.getSegment(start + length, length, fragment)
                    curve.getSegment(start.coerceAtLeast(0f), end.coerceAtMost(length), fragment)
                    if (end > length) curve.getSegment(0f, end - length, fragment)
                    drawPath(fragment, if (i == 7) light else color,
                        alpha = if (i == 7) .93f else .055f + n * n * .54f, style = if (i == 7) glint else line)
                }
            }
        }
    }
}

/** Geometry shared by tab wells. Follow the fast edge, pull in at the waist, then settle. */
internal data class LiquidFootprint(val left: Float, val right: Float, val tension: Float)

internal fun liquidFootprint(
    width: Float, gap: Float, count: Int, start: Float, end: Float, rtl: Boolean
): LiquidFootprint {
    val w = width.coerceAtLeast(0f)
    val slots = count.coerceAtLeast(1)
    val spacing = gap.coerceIn(0f, w / slots)
    val cell = (w - spacing * (slots - 1)) / slots
    val stride = cell + spacing
    val center = ((start + end) * .5f).coerceIn(0f, slots - 1f) * stride + cell * .5f
    val tension = (abs(end - start) * 2.75f).coerceAtMost(1f)
    val radius = cell * (.5f + .26f * tension)
    val x = if (rtl) w - center else center
    return LiquidFootprint((x - radius).coerceIn(0f, w), (x + radius).coerceIn(0f, w), tension)
}

internal fun Modifier.liquidSelection(
    count: Int, fill: Color, edge: Color, glint: Color,
    start: () -> Float, end: () -> Float
) = drawWithCache {
    val path = Path()
    val cap = 16.dp.toPx()
    val border = Stroke(.9.dp.toPx())
    val gap = 4.dp.toPx()
    val inset = .6.dp.toPx()
    val wash = Brush.verticalGradient(listOf(glint.copy(alpha = .11f), glint.copy(alpha = .01f)))
    onDrawBehind {
        val (lo, hi, t) = liquidFootprint(size.width, gap, count, start(), end(), layoutDirection == LayoutDirection.Rtl)
        val l = lo + inset
        val r = hi - inset
        val top = inset + size.height * t * .022f
        val bottom = size.height - top
        if (l >= r || top >= bottom) return@onDrawBehind
        val mid = (l + r) / 2f
        val radius = minOf(cap + cap * t, (bottom - top) / 2f, (r - l) / 2f)
        val waist = min((r - l - 2 * radius) * .18f, size.height * .15f) * t
        val handle = (mid - l - radius) * .45f
        val k = .447715f * radius
        path.rewind()
        with(path) {
            moveTo(l, top + radius)
            cubicTo(l, top + k, l + k, top, l + radius, top)
            cubicTo(l + radius + handle, top, mid - handle, top + waist, mid, top + waist)
            cubicTo(mid + handle, top + waist, r - radius - handle, top, r - radius, top)
            cubicTo(r - k, top, r, top + k, r, top + radius)
            lineTo(r, bottom - radius)
            cubicTo(r, bottom - k, r - k, bottom, r - radius, bottom)
            cubicTo(r - radius - handle, bottom, mid + handle, bottom - waist, mid, bottom - waist)
            cubicTo(mid - handle, bottom - waist, l + radius + handle, bottom, l + radius, bottom)
            cubicTo(l + k, bottom, l, bottom - k, l, bottom - radius)
            close()
        }
        drawPath(path, fill)
        if (t > 0f) drawPath(path, wash, alpha = t)
        drawPath(path, lerp(edge, glint, .45f * t), style = border)
    }
}

/** Bind the hinge to AnimatedContent's own clock. Swipes can retarget it mid-flight. */
@Composable
internal fun Modifier.pageFold(
    scope: AnimatedVisibilityScope, degrees: Float = 8f, vertical: Boolean = false
): Modifier {
    if (!LocalAsterMotionEnabled.current || degrees == 0f) return this
    val transition = scope.transition
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val bend by transition.animateFloat(
        transitionSpec = {
            if (targetState == EnterExitState.Visible) tween(285, easing = FastOutSlowInEasing)
            else tween(125, easing = FastOutLinearInEasing)
        }, label = "page-hinge"
    ) {
        when (it) {
            EnterExitState.PreEnter -> 1f
            EnterExitState.Visible -> 0f
            EnterExitState.PostExit -> -.55f
        }
    }
    if (transition.currentState == transition.targetState && !transition.isRunning) return this
    return graphicsLayer {
        val angle = bend * degrees
        cameraDistance = maxOf(size.width, size.height, 1f) * 2.4f
        val end = if (bend > 0f) 0f else 1f
        transformOrigin = if (vertical) TransformOrigin(.5f, 0f) else TransformOrigin(if (rtl) 1f - end else end, .5f)
        rotationX = if (vertical) angle else 0f
        rotationY = if (vertical) 0f else if (rtl) -angle else angle
        val compression = 1f - .018f * abs(bend)
        scaleX = compression
        scaleY = compression
    }
}
