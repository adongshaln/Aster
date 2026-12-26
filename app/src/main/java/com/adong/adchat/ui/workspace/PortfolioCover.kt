package com.adong.adchat.ui.workspace

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.adong.adchat.ui.theme.AsterSpring
import com.adong.adchat.ui.theme.LocalAsterMotionEnabled
import com.adong.adchat.ui.theme.LocalAsterPalette

/** Artwork for an empty collection. Its single entrance survives LazyColumn recycling. */
@Composable
internal fun PortfolioCover(icon: ImageVector, modifier: Modifier = Modifier) {
    val palette = LocalAsterPalette.current
    val motion = LocalAsterMotionEnabled.current
    var seen by rememberSaveable { mutableStateOf(false) }
    val spread = remember { Animatable(if (motion && !seen) 0f else 1f) }
    LaunchedEffect(motion) {
        seen = true
        if (motion) spread.animateTo(1f, AsterSpring.jelly()) else spread.snapTo(1f)
    }
    val cool = lerp(palette.surface, palette.sage, .36f)
    val warm = lerp(palette.surface, palette.accent, .46f)
    Box(modifier.size(136.dp, 84.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val open = if (motion) spread.value else 1f
            val unit = minOf(size.width / 136f, size.height / 84f)
            val card = Size(52f * unit, 66f * unit)
            val corner = CornerRadius(9f * unit)
            val outline = Stroke(width = unit)
            val mid = center.x
            repeat(2) { index ->
                val side = if (index == 0) -1f else 1f
                val cx = mid + side * 26f * unit * open
                rotate(16f * side * open, Offset(cx, center.y)) {
                    val at = Offset(cx - card.width / 2, center.y - 30f * unit)
                    val tone = if (side < 0f) cool else warm
                    drawRoundRect(tone, at, card, corner)
                    drawRoundRect(palette.ink.copy(alpha = .08f), at, card, corner, style = outline)
                    repeat(3) { i ->
                        val y = at.y + (14f + i * 6f) * unit
                        drawLine(palette.surface.copy(alpha = .72f),
                            Offset(at.x + 7f * unit, y), Offset(at.x + card.width - 7f * unit, y), 2f * unit)
                    }
                }
            }
            val front = Offset(mid - card.width / 2, center.y - (30f + open * 5f) * unit)
            drawRoundRect(palette.night.copy(alpha = .07f), front.copy(y = front.y + 3f * unit), card, corner)
            drawRoundRect(palette.surface, front, card, corner)
            drawRoundRect(palette.hairline, front, card, corner, style = outline)
            drawRoundRect(palette.accent.copy(alpha = .5f), Offset(mid - 10f * unit, front.y + 53f * unit),
                Size(20f * unit, 2f * unit), CornerRadius(unit))
        }
        Icon(icon, null, tint = palette.accentInk, modifier = Modifier.size(25.dp).graphicsLayer {
            translationY = (-2f - 5f * (if (motion) spread.value else 1f)) * density
        })
    }
}

@Composable
internal fun EmptyPortfolio(icon: ImageVector, description: String, title: String? = null) {
    val palette = LocalAsterPalette.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 25.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        PortfolioCover(icon)
        Spacer(Modifier.height(14.dp))
        if (title != null) {
            Text(title, color = palette.ink, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
        }
        Text(description, color = palette.mutedInk, style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center)
    }
}
