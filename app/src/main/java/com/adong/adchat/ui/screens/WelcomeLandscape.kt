package com.adong.adchat.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.adong.adchat.ui.theme.LocalAsterMotionEnabled
import com.adong.adchat.ui.theme.LocalAsterPalette

/** A small paper landscape on the far side of the greeting. No clock runs once it settles. */
@Composable
internal fun Modifier.welcomeLandscape(band: Int): Modifier {
    val palette = LocalAsterPalette.current
    val motion = LocalAsterMotionEnabled.current
    val reveal = remember(band) { Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(reveal, motion) {
        if (!motion) reveal.snapTo(1f)
        else if (reveal.value < 1f) reveal.animateTo(1f, tween(560, easing = FastOutSlowInEasing))
    }
    return drawWithCache {
        // Work in an illustration coordinate space of 188 × 78. Reserve at least
        // the mascot's full width, and keep its speech bubble above the drawing.
        val ratio = minOf(size.width * .58f / 188f, size.height / 78f, 1.2.dp.toPx())
        val warm = band == 0 || band == 2
        val night = band == 3
        val sky = if (warm) palette.accent else palette.bracketBlue
        val earth = if (warm) palette.accentInk else if (night) palette.nameInk else palette.sage
        val disc = if (night) palette.bracketBlue else if (band == 2) palette.accent else palette.quoteAmber
        val distant = Path().apply {
            moveTo(5f, 65f)
            cubicTo(49f, 64f, 70f, 31f, 91f, 34f)
            cubicTo(114f, 37f, 128f, 64f, 180f, 65f)
            close()
        }
        val near = Path().apply {
            moveTo(38f, 65f)
            cubicTo(94f, 62f, 117f, 33f, 133f, 36f)
            cubicTo(153f, 38f, 161f, 60f, 186f, 65f)
            close()
        }
        val shore = Path().apply {
            moveTo(15f, 65f)
            cubicTo(54f, 65f, 62f, 52f, 80f, 52f)
            cubicTo(107f, 52f, 115f, 65f, 157f, 65f)
            close()
        }
        val haze = Brush.horizontalGradient(listOf(sky.copy(alpha = .01f), sky.copy(alpha = .21f)), endX = 128f)
        val shade = Brush.horizontalGradient(listOf(earth.copy(alpha = .01f), earth.copy(alpha = .30f)), endX = 178f)
        val sun = Offset(128f, when (band) { 0 -> 25f; 2 -> 34f; else -> 18f })
        val moon = Path().apply {
            moveTo(0f, -10f)
            cubicTo(-15f, -9f, -12f, 15f, 2f, 10f)
            quadraticTo(9f, 8f, 9f, 1f)
            cubicTo(2f, 5f, -5f, -1f, 0f, -10f)
            close()
        }
        onDrawBehind {
            if (ratio <= 0f) return@onDrawBehind
            val progress = reveal.value
            val rtl = layoutDirection == LayoutDirection.Rtl
            translate(if (rtl) 188f * ratio else size.width - 188f * ratio, size.height - 78f * ratio) {
                scale(if (rtl) -ratio else ratio, ratio, Offset.Zero) {
                    val discCenter = sun + Offset(0f, (1f - progress) * 12f)
                    drawCircle(disc, 16f, discCenter, alpha = .07f * progress)
                    if (night) {
                        translate(discCenter.x, discCenter.y) { drawPath(moon, disc, alpha = .88f * progress) }
                        drawCircle(disc, 1.3f, Offset(93f, 16f), alpha = progress)
                        drawCircle(disc, .9f, Offset(152f, 31f), alpha = progress)
                        drawCircle(disc, 1.6f, Offset(162f, 13f), alpha = progress)
                    } else {
                        drawCircle(disc, 10f, discCenter, alpha = .86f * progress)
                        val cloud = Offset(12f * progress, 0f)
                        drawLine(sky, Offset(43f, 26f) + cloud, Offset(64f, 26f) + cloud, 1.4f, StrokeCap.Round, alpha = .40f)
                        drawLine(sky, Offset(58f, 21f) + cloud, Offset(71f, 21f) + cloud, 1.4f, StrokeCap.Round, alpha = .30f)
                    }
                    drawPath(distant, haze)
                    drawPath(near, shade)
                    drawPath(shore, earth, alpha = .13f)
                    drawLine(earth, Offset(79f, 69f), Offset(146f, 69f), 1.2f, StrokeCap.Round, alpha = .22f)
                    drawLine(earth, Offset(104f, 73f), Offset(128f, 73f), 1.2f, StrokeCap.Round, alpha = .28f)
                }
            }
        }
    }
}
