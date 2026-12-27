package com.adong.adchat.ui.theme

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Cache only the artwork. No view, window, message or input field is ever copied into this bitmap. */
internal class LiquidWallpaper(private val sample: Boolean) {
    private var cached: ImageBitmap? = null
    private var night = false

    fun texture(viewport: Size, style: AsterGlassStyle, palette: AsterPalette): ImageBitmap {
        val target = wallpaperResolution(viewport)
        cached?.let { if (it.width == target.width && it.height == target.height && night == style.dark) return it }
        val image = ImageBitmap(target.width, target.height)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image),
            Size(target.width.toFloat(), target.height.toFloat())) {
            if (sample) drawPrism(style.dark) else drawAsterBackdrop(palette, style)
        }
        image.prepareToDraw()
        cached = image
        night = style.dark
        return image
    }
}

internal fun wallpaperResolution(viewport: Size): IntSize {
    val factor = sqrt(1_440_000.0 / (viewport.width * viewport.height).coerceAtLeast(1f)).coerceAtMost(1.0)
    return IntSize((viewport.width * factor).roundToInt().coerceAtLeast(1),
        (viewport.height * factor).roundToInt().coerceAtLeast(1))
}

/** A single continuous field of light. The narrow, curved lines make refraction visible at the rim. */
fun DrawScope.drawAsterBackdrop(palette: AsterPalette, glass: AsterGlassStyle?, viewport: Size = size) {
    if (viewport.minDimension <= 0f) return
    if (glass == null) {
        drawRect(palette.canvas, size = viewport)
        return
    }
    val dark = glass.dark
    fun tone(day: Long, night: Long) = Color(if (dark) night else day)
    // Work in a portrait artboard. Light sources stay circular even on wide screens.
    val w = viewport.width
    val h = viewport.height
    val m = viewport.minDimension
    val clear = Color.Transparent
    val sky = tone(0xff89c3f6, 0xff0a1937)
    val horizon = tone(0xffeef5ff, 0xff101b31)
    val tide = tone(0xffb9e6f5, 0xff123f67)
    val pearl = tone(0xfff6faff, 0xff7ecffe)
    val ink = tone(0xff407eda, 0xff326ff4)
    val sun = tone(0xffffb07a, 0xffff9262)
    val coral = tone(0xffff8470, 0xffe5728d)
    val aqua = tone(0xff22bad2, 0xff31e2d4)
    val violet = tone(0xff9a87ed, 0xff8662ff)
    val edge = Color.White.copy(alpha = if (dark) .52f else .92f)
    drawRect(Brush.verticalGradient(
        0f to sky, .28f to horizon, .63f to palette.canvas, 1f to tide, endY = h
    ), size = viewport)
    fun light(x: Float, y: Float, radius: Float, color: Color, opacity: Float) {
        val center = Offset(w * x, h * y)
        drawRect(Brush.radialGradient(listOf(color.copy(alpha = opacity), color.copy(alpha = 0f)),
            center, radius * m), size = viewport)
    }
    light(.20f, .035f, .80f, pearl, if (dark) .33f else .98f)
    light(1.01f, .24f, .76f, coral, if (dark) .29f else .42f)
    light(.89f, .085f, .43f, sun, if (dark) .35f else .83f)
    light(-.06f, .52f, .52f, aqua, if (dark) .17f else .27f)
    light(.80f, .79f, .76f, violet, if (dark) .38f else .49f)

    scale(w / 400f, h / 840f, pivot = Offset.Zero) {
        fun fold(
            y: Float, x1: Float, y1: Float, x2: Float, y2: Float, end: Float,
            tint: Brush, shine: Float = .65f
        ) {
            val curve = Path().apply {
                moveTo(-4f, y)
                cubicTo(x1, y1, x2, y2, 404f, end)
                lineTo(404f, 845f)
                lineTo(-4f, 845f)
                close()
            }
            drawPath(curve, tint)
            drawPath(curve, Brush.horizontalGradient(
                0f to edge, .28f to edge.copy(alpha = .1f), .61f to edge, .9f to edge.copy(alpha = .23f), 1f to edge,
                endX = 400f
            ), alpha = shine, style = Stroke(.85f))
        }
        fun wash(from: Float, to: Float, vararg stops: Pair<Float, Color>) =
            Brush.verticalGradient(*stops, startY = from, endY = to)
        fun alpha(day: Float, night: Float): Float = if (dark) night else day

        // Crest crossing the top toolbar, then a quieter pool in the reading area.
        fold(-43f, 153f, 163f, 235f, -43f, 28f, wash(0f, 212f,
            0f to pearl.copy(alpha = alpha(.68f, .3f)), .38f to ink.copy(alpha = alpha(.23f, .19f)), 1f to clear))
        fold(74f, 150f, 8f, 260f, 210f, 51f, wash(38f, 244f,
            0f to pearl.copy(alpha = alpha(.8f,.18f)), .56f to horizon.copy(alpha = .4f), 1f to clear))
        fold(109f, 229f, 236f, 197f, -23f, 35f, wash(15f, 297f,
            0f to sun.copy(alpha = .52f), .37f to coral.copy(alpha = alpha(.27f,.21f)),
            .69f to palette.canvas.copy(alpha = .64f), 1f to clear))
        fold(157f, 122f, 109f, 293f, 233f, 90f, wash(89f, 340f,
            0f to pearl.copy(alpha = alpha(.76f,.26f)), .26f to horizon.copy(alpha = .55f), 1f to clear))
        fold(422f, 121f, 317f, 286f, 539f, 337f, wash(321f, 638f,
            0f to violet.copy(alpha = .24f), .51f to pearl.copy(alpha = alpha(.55f,.09f)), 1f to clear), .19f)

        // Broad lower wave, with reflected light on the inner edge of its curl.
        fold(599f, 198f, 762f, 240f, 401f, 497f, wash(418f, 770f,
            0f to ink.copy(alpha = alpha(.6f,.38f)), .36f to pearl.copy(alpha = .15f), 1f to clear), .88f)
        fold(522f, 148f, 728f, 163f, 613f, 674f, wash(511f, 820f,
            0f to aqua.copy(alpha = .4f), .4f to tide.copy(alpha = .76f), 1f to clear))
        fold(701f, 109f, 780f, 201f, 485f, 608f, wash(548f, 840f,
            0f to pearl.copy(alpha = alpha(.95f,.57f)), .27f to ink.copy(alpha = alpha(.36f,.51f)),
            .74f to violet.copy(alpha = alpha(.20f,.33f)), 1f to clear))
        fold(642f, 144f, 615f, 177f, 817f, 718f, wash(620f, 850f,
            0f to pearl.copy(alpha = alpha(.93f,.56f)), .32f to aqua.copy(alpha = alpha(.56f,.44f)),
            1f to ink.copy(alpha = .67f)), .91f)
        fold(822f, 210f, 854f, 167f, 580f, 685f, wash(655f, 853f,
            0f to coral.copy(alpha = .36f), .46f to sun.copy(alpha = alpha(.65f,.44f)),
            1f to violet.copy(alpha = .4f)), .8f)
        fold(776f, 151f, 696f, 273f, 900f, 756f, wash(720f, 846f,
            0f to pearl.copy(alpha = .9f), .6f to tide.copy(alpha = alpha(.5f,.64f)), 1f to ink.copy(alpha = .3f)), .96f)
    }
    light(.1f, .92f, .52f, aqua, if (dark) .22f else .35f)
    light(.9f, .69f, .34f, pearl, if (dark) .2f else .62f)

    // A twist of two transparent ribbons. Glints converge at their crossing, fading before
    // they enter the text column. All paths are rasterised once per wallpaper size.
    scale(w / 400f, h / 840f, pivot = Offset.Zero) {
        fun ribbon(t: Float) = Path().apply {
            moveTo(-24f, 714f - 120f * t)
            cubicTo(108f, 871f - 198f * t, 278f, 473f + 498f * t, 427f, 697f - 58f * t)
            cubicTo(291f, 592f + 194f * t, 159f, 905f - 168f * t, -24f, 731f - 88f * t)
            close()
        }
        drawPath(ribbon(0f), Brush.linearGradient(
            0f to aqua.copy(alpha = .05f), .32f to pearl.copy(alpha = .56f),
            .58f to ink.copy(alpha = .58f), .84f to violet.copy(alpha = .33f),
            1f to pearl.copy(alpha = .78f), start = Offset(-10f, 750f), end = Offset(410f, 630f)))
        drawPath(ribbon(1f), Brush.linearGradient(
            0f to pearl.copy(alpha = .26f), .20f to aqua.copy(alpha = .44f),
            .51f to ink.copy(alpha = .35f), .78f to sun.copy(alpha = .73f),
            1f to coral.copy(alpha = .46f), start = Offset(-10f, 620f), end = Offset(404f, 718f)))
        fun trace(t: Float, shift: Float, color: Color, weight: Float) {
            val line = Path().apply {
                moveTo(-24f, 714f - 120f * t + shift)
                cubicTo(108f, 871f - 198f * t + shift * 2, 278f, 473f + 498f * t - shift, 427f, 697f - 58f * t + shift)
            }
            drawPath(line, Brush.horizontalGradient(0f to clear, .1f to color.copy(alpha = color.alpha * .12f),
                .32f to color, .56f to color.copy(alpha = color.alpha * .17f), .78f to color, 1f to clear,
                endX = 400f), style = Stroke(weight, cap = StrokeCap.Round))
        }
        for (t in listOf(0f, 1f)) {
            trace(t, 3f, pearl.copy(alpha = .14f), 6f)
            trace(t, 1.5f, edge.copy(alpha = .30f), 2f)
            trace(t, 0f, Color.White.copy(alpha = .96f), .9f)
            trace(t, 8f, edge.copy(alpha = .42f), .40f)
        }
    }
    light(.75f, .86f, .27f, sun, if (dark) .34f else .48f)
    light(.22f, .80f, .28f, pearl, if (dark) .42f else .6f)
    // Specular details on the water line.
    fun droplet(x: Float, y: Float, r: Float) {
        val centre = Offset(w*x, h*y)
        val radius = r*m
        val highlight = centre - Offset(.32f, .38f)*radius
        drawCircle(Brush.radialGradient(0f to Color.White.copy(alpha = .62f),
            .27f to pearl.copy(alpha = .13f), .48f to ink.copy(alpha = .30f),
            .64f to aqua.copy(alpha = .29f), .91f to Color.White.copy(alpha = .82f),
            1f to pearl.copy(alpha = .15f), center = highlight, radius = radius*1.58f), radius, centre)
        drawCircle(Brush.linearGradient(listOf(edge, clear, edge),
            centre-Offset(radius, radius),centre+Offset(radius, radius)), radius, centre,
            style = Stroke(radius*.048f))
        drawCircle(Color.White, radius*.095f, highlight, alpha = .92f)
    }
    droplet(.815f, .776f, .039f)
    droplet(.89f, .757f, .012f)
    droplet(.148f, .844f, .018f)
}

/** Keep fine stripes and distinct hues in the preview so even small shifts in the lens are visible. */
private fun DrawScope.drawPrism(night: Boolean) {
    val colors = if (night) listOf(0xff154a7c,0xff137e91,0xff213689,0xff8155ba,0xffda7260)
        else listOf(0xff37a4ef,0xff63e0cf,0xffc8dffe,0xffa38af0,0xffff9979)
    val tones = colors.map { Color(it) }
    drawRect(Brush.horizontalGradient(tones))
    val w = size.width
    val h = size.height
    for (i in -1..6) {
        val x = w * (.155f * i - .12f)
        val band = Path().apply {
            moveTo(x - w * .125f, h)
            cubicTo(x + w * .12f, h * .51f, x + w * .045f, h * .44f, x + w * .28f, 0f)
            lineTo(w * 1.6f, 0f)
            lineTo(w * 1.6f, h)
            close()
        }
        drawPath(band, Brush.linearGradient(
            0f to Color.Transparent, .55f to Color.White.copy(alpha = .50f),
            .59f to tones[(i + 1) % tones.size].copy(alpha = .66f),
            .78f to Color.Transparent, 1f to Color.Transparent,
            start = Offset(x - .12f * w, .3f * h), end = Offset(x + .38f * w, h)
        ))
        drawPath(band, Color.White.copy(alpha = .69f), style = Stroke(h * .008f))
    }
}
