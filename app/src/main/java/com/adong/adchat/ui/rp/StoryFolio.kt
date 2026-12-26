package com.adong.adchat.ui.rp

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import com.adong.adchat.ui.theme.*
import kotlin.math.sin

/** An original bookplate. Three illustrated cards settle into a single hand of stories. */
@Composable
internal fun StoryFolio(modifier: Modifier) {
    val motion = LocalAsterMotionEnabled.current
    val progress = remember { Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(motion) {
        if (motion) progress.animateTo(1f, tween(510, easing = AsterEase))
        else progress.snapTo(1f)
    }
    val paper = Surface
    val line = Hairline
    val ochre = Accent
    val dusk = if (LocalThemeDark.current) Color(0xff344857) else Color(0xff384857)
    val jade = if (LocalThemeDark.current) Color(0xff38574e) else Color(0xff9db2a0)
    val gold = Color(0xffffd8a4)
    Canvas(modifier) {
        val t = if (motion) progress.value else 1f
        val unit = minOf(size.width / 216f, size.height / 132f)
        if (unit <= 0f) return@Canvas
        translate(center.x - 108f * unit, center.y - 66f * unit) {
            scale(unit, unit, Offset.Zero) {
                val pivot = Offset(108f, 112f)
                drawOval(line.copy(alpha = .35f), Offset(39f, 111f), Size(138f, 8f))
                for (side in intArrayOf(-1, 1, 0)) {
                    val turn = side * (6f + 17f * t)
                    val lift = if (side == 0) 8f * (1f - t) else 8f
                    translate(side * (10f + 12f * t), lift) {
                        rotate(turn, pivot) {
                            val cover = when (side) { -1 -> jade; 1 -> ochre; else -> dusk }
                            val bounds = Offset(73f, 9f)
                            val page = Size(70f, 99f)
                            drawRoundRect(Color.Black.copy(.11f), bounds + Offset(0f, 2f), page, CornerRadius(9f))
                            drawRoundRect(paper, bounds, page, CornerRadius(9f))
                            drawRoundRect(cover, Offset(76f, 12f), Size(64f, 93f), CornerRadius(7f))
                            drawRoundRect(gold.copy(.56f), Offset(81f, 17f), Size(54f, 83f), CornerRadius(4f), style = Stroke(.7f))
                            if (side == 0) {
                                drawCircle(gold, 10f, Offset(111f, 42f))
                                drawCircle(cover, 9f, Offset(115f, 39f))
                                for (x in 84..131 step 2) {
                                    val wave = 2.3f * sin(x * .15f)
                                    val y = 66f + wave - 7f * sin(x * .08f)
                                    drawLine(gold.copy(.55f), Offset(x.toFloat(), y), Offset(x.toFloat(), 86f + wave), .72f)
                                }
                                drawLine(gold, Offset(98f, 94f), Offset(118f, 94f), 1.2f, StrokeCap.Round)
                            }
                            for (pt in listOf(Offset(89f, 28f), Offset(125f, 51f), Offset(126f, 26f))) {
                                drawLine(gold, pt - Offset(2f, 0f), pt + Offset(2f, 0f), .9f)
                                drawLine(gold, pt - Offset(0f, 3f), pt + Offset(0f, 3f), .9f)
                            }
                        }
                    }
                }
            }
        }
    }
}
