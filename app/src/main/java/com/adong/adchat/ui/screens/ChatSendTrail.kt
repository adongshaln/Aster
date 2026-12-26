package com.adong.adchat.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.adong.adchat.ui.theme.LocalAsterPalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

/** A finite splash at the rim of the send control, drawn only in the composer. */
internal class ChatSendTrail {
    var shellWidth = 0f
    val progress = Animatable(1f)

    fun release(scope: CoroutineScope) {
        scope.launch {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(440, easing = LinearEasing))
        }
    }
}

/** All distances here are in dp, relative to the centre of the 38 dp send button. */
internal class InkGrain(index: Int) {
    private val angle = (index * 14f - 125f) * (Math.PI / 180.0)
    val dx = cos(angle).toFloat()
    val dy = sin(angle).toFloat()
    private val delay = (index * 7 % 5) * .028f
    private val reach = 10f + (index * 5 % 9)
    val radius = .9f + (index * 7 % 5) * .19f
    fun age(progress: Float) = ((progress - delay) / (1f - delay)).coerceIn(0f, 1f)
    fun distance(age: Float) = 19f + reach * age * (2f - age)
    fun opacity(age: Float) = (age * 8f).coerceAtMost(1f) * (1f - age * age)
}

private val plume = List(12, ::InkGrain)

@Composable
internal fun Modifier.chatSendTrail(trail: ChatSendTrail?): Modifier {
    if (trail == null) return this
    val palette = LocalAsterPalette.current
    return drawWithContent {
        drawContent()
        val time = trail.progress.value
        if (time >= 1f || trail.shellWidth <= 0f) return@drawWithContent
        // ConversationComposer centres the shell, including when width is capped on a tablet.
        // Each button is inset by 6 dp, and the shell has 10 dp of bottom breathing room.
        val direction = if (layoutDirection == LayoutDirection.Ltr) 1f else -1f
        val x = size.width / 2f + direction * (trail.shellWidth / 2f - 30.dp.toPx())
        val y = size.height - 40.dp.toPx()
        plume.forEachIndexed { index, grain ->
            val t = grain.age(time)
            if (t <= 0f || t >= 1f) return@forEachIndexed
            val travel = grain.distance(t)
            val tip = Offset(
                x + grain.dx * direction * travel * density,
                y + (grain.dy * travel + 6f * t * t) * density
            )
            val tail = (1f - t) * 2.4f * density
            val color = when (index % 4) {
                0 -> palette.quoteAmber
                1 -> palette.accentInk
                else -> palette.accent
            }
            drawLine(
                color, start = tip - Offset(grain.dx * direction * tail, grain.dy * tail), end = tip,
                strokeWidth = 2f * grain.radius * density * (1f - .75f * t),
                cap = StrokeCap.Round, alpha = grain.opacity(t)
            )
        }
    }
}
