package com.adong.adchat.ui.theme

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import kotlinx.coroutines.launch
import kotlin.math.min
import kotlin.math.roundToInt

@Immutable
data class AsterGlassStyle(
    val dark: Boolean,
    val tint: Color,
    val fallbackTint: Color,
    val stroke: Color,
    val frost: GlassFrost = GlassFrost.Balanced
)

enum class GlassFrost(val label: String, val blur: Float, val opacity: Float, val power: Float) {
    Clear("清透", 1.6f, .20f, 1.14f),
    Balanced("均衡", 3.2f, .34f, 1.04f),
    Frosted("柔雾", 8f, .54f, .84f)
}

private val AsterGlassLight = AsterGlassStyle(
    false, Color(0xFFF9FCFF), Color(0xF4EEF5FF), Color(0xB0FFFFFF)
)
private val AsterGlassDark = AsterGlassStyle(
    true, Color(0xFF111D34), Color(0xF4131F35), Color(0x56CCE5FF)
)

val LocalAsterGlass = staticCompositionLocalOf<AsterGlassStyle?> { null }
val LocalAsterGlassBlurEnabled = staticCompositionLocalOf { false }

@Stable
class AsterBackdropState(internal val sample: Boolean = false) {
    var size by mutableStateOf(Size.Zero)
        internal set
    internal var origin by mutableStateOf(Offset.Zero)
    internal val artwork = LiquidWallpaper(sample)
}

val LocalAsterBackdropState = staticCompositionLocalOf { AsterBackdropState() }

fun asterGlassStyleFor(family: ThemeFamily, dark: Boolean): AsterGlassStyle? = when (family) {
    ThemeFamily.Paper -> null
    ThemeFamily.Liquid -> if (dark) AsterGlassDark else AsterGlassLight
}

@Composable
fun asterPageBackgroundColor(): Color =
    if (LocalAsterGlass.current != null) Color.Transparent else LocalAsterPalette.current.canvas

@Composable
fun asterGlassSurfaceColor(fallback: Color = LocalAsterPalette.current.surface): Color =
    if (LocalAsterGlass.current != null) Color.Transparent else fallback

@Composable
fun AsterBackdrop(modifier: Modifier = Modifier) {
    val palette = LocalAsterPalette.current
    val glass = LocalAsterGlass.current
    val state = LocalAsterBackdropState.current
    Canvas(modifier.fillMaxSize().onGloballyPositioned {
        state.size = it.size.toSize()
        state.origin = it.positionInRoot()
    }) {
        if (glass == null || size.minDimension < 1f) drawRect(palette.canvas)
        else drawImage(state.artwork.texture(size, glass, palette), dstSize = IntSize(size.width.toInt(), size.height.toInt()))
    }
}

/** A single, deliberately one-way display-list dependency: transcript -> composer or page -> drawer.
 * Do not put the glass reader inside its own source. No window capture or CPU readback. */
internal class GlassSource(val layer: GraphicsLayer) {
    var origin by mutableStateOf(Offset.Zero)
}

internal val LocalGlassSource = staticCompositionLocalOf<GlassSource?> { null }

@Composable
internal fun rememberGlassSource(active: Boolean = true): GlassSource? {
    if (!active || LocalAsterGlass.current == null || !LocalAsterGlassBlurEnabled.current) return null
    val layer = rememberGraphicsLayer()
    return remember(layer) { GlassSource(layer) }
}

internal fun Modifier.glassSource(source: GlassSource?): Modifier {
    if (source == null) return this
    return onGloballyPositioned { source.origin = it.positionInRoot() }.drawWithContent {
        if (!drawContext.canvas.nativeCanvas.isHardwareAccelerated || size.minDimension < 1f) {
            drawContent()
        } else {
            source.layer.record { this@drawWithContent.drawContent() }
            drawLayer(source.layer)
        }
    }
}

/**
 * Extend the list behind its header but clip the normal pass to the original viewport. Only
 * the header's lens sees the extra rows. Matching before-content padding keeps scrollToItem
 * and keyboard focus aligned to the visible top.
 */
internal fun Modifier.underGlassHeader(extra: Int): Modifier {
    if (extra <= 0) return this
    return clipToBounds().layout { measurable, constraints ->
        val height = constraints.maxHeight
        val child = measurable.measure(constraints.copy(minHeight = height + extra, maxHeight = height + extra))
        layout(child.width, height) { child.place(0, -extra) }
    }
}

@Composable
internal fun Modifier.readingSurface(active: Boolean = true): Modifier {
    if (!active || LocalAsterGlass.current == null) return this
    val paper = LocalAsterPalette.current.canvas
    return background(Brush.verticalGradient(0f to paper.copy(alpha = 0f),
        .16f to paper.copy(alpha = .74f), .78f to paper.copy(alpha = .82f), 1f to paper.copy(alpha = .48f)))
}

/** Cover overflow behind the system navigation area without tinting the live source the lens reads. */
@Composable
internal fun Modifier.liquidReadingVeil(): Modifier {
    val glass = LocalAsterGlass.current ?: return this
    val palette = LocalAsterPalette.current
    val scene = LocalAsterBackdropState.current
    var origin by remember { mutableStateOf(Offset.Zero) }
    return onGloballyPositioned { origin = it.positionInRoot() }
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithCache {
            val viewport = scene.size
            val image = if (viewport.minDimension >= 1f) scene.artwork.texture(viewport, glass, palette) else null
            val dst = IntSize(viewport.width.toInt(), viewport.height.toInt())
            val fade = Brush.verticalGradient(
                0f to Color.Transparent, .29f to Color.White.copy(alpha = .19f),
                .63f to Color.White.copy(alpha = .90f), .74f to Color.White
            )
            onDrawBehind {
                if (image != null) {
                    val offset = scene.origin - origin
                    translate(offset.x, offset.y) { drawImage(image, dstSize = dst) }
                    drawRect(fade, blendMode = BlendMode.DstIn)
                }
            }
        }
}

/** Only optical properties are animated. This observer never consumes a gesture or moves a hit box. */
private class Gleam {
    var at by mutableStateOf(Offset.Zero)
    val amplitude = Animatable(0f)
}

private fun Modifier.observeLight(gleam: Gleam?) = if (gleam == null) this else pointerInput(gleam) {
    kotlinx.coroutines.coroutineScope {
        val scope = this
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            gleam.at = down.position
            val glow = scope.launch { gleam.amplitude.animateTo(1f, tween(135)) }
            try {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    gleam.at = change.position
                }
            } finally {
                glow.cancel()
                scope.launch {
                    if (gleam.amplitude.value < .25f) gleam.amplitude.snapTo(.25f)
                    gleam.amplitude.animateTo(0f, AsterSpring.spatial())
                }
            }
        }
    }
}

@Composable
internal fun Modifier.liquidHeader(readContent: Boolean = false) = if (LocalAsterGlass.current == null) this else
    padding(horizontal = 10.dp, vertical = 5.dp).asterGlass(AsterShape.pill, readContent = readContent)

/**
 * Floating controls use an aligned region of the same scene as the page. The optional source
 * contains just the earlier sibling, never the control's own text, buttons, or cursor.
 * In a separate window use backdrop = false to prevent sampling an unrelated coordinate space.
 */
fun Modifier.asterGlass(
    shape: Shape,
    style: AsterGlassStyle? = null,
    backdrop: Boolean = true,
    interactive: Boolean = true,
    readContent: Boolean = false
): Modifier = composed {
    val glass = style ?: LocalAsterGlass.current
        ?: return@composed Modifier.background(LocalAsterPalette.current.surface, shape)
    val palette = if (style != null) asterPaletteFor(ThemeFamily.Liquid, glass.dark) else LocalAsterPalette.current
    val scene = LocalAsterBackdropState.current
    val source = if (readContent && backdrop) LocalGlassSource.current else null
    val live = source != null
    val optics = LocalAsterGlassBlurEnabled.current && backdrop && style == null
    val motion = LocalAsterMotionEnabled.current
    val opacity by animateFloatAsState(
        glass.frost.opacity, AsterSpring.motion(motion) { AsterSpring.editorial() }, label = "glass-opacity"
    )
    val gleam = remember(motion, interactive) { if (motion && interactive) Gleam() else null }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val anchor = if (backdrop && style == null) Modifier.onGloballyPositioned {
        origin = it.positionInRoot()
    } else Modifier
    anchor.observeLight(gleam).drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val path = Path().apply { addOutline(outline) }
        val valid = size.minDimension >= 1f
        val viewport = if (backdrop && style == null) scene.size else Size.Zero
        val sceneSize = IntSize(viewport.width.toInt(), viewport.height.toInt())
        val texture = if (viewport.minDimension >= 1f) scene.artwork.texture(viewport, glass, palette) else null
        val frost = glass.frost
        val radius = when {
            live -> frost.blur + 7f
            scene.sample -> frost.blur * .58f
            else -> frost.blur
        } * density
        // The blurred pass has no fine detail. Run it at a fraction of the panel resolution,
        // then paint the rim, text, and hit targets at full device resolution.
        val resolution = when {
            size.maxDimension > 4096f -> 0f
            live && size.height > 320.dp.toPx() -> .33f
            live || size.minDimension > 130.dp.toPx() -> .5f
            else -> .75f
        }
        val raster = IntSize((size.width * resolution).roundToInt().coerceAtLeast(1),
            (size.height * resolution).roundToInt().coerceAtLeast(1))
        val sx = raster.width / size.width.coerceAtLeast(1f)
        val sy = raster.height / size.height.coerceAtLeast(1f)
        val layer = if (valid && resolution > 0f && optics && texture != null && Build.VERSION.SDK_INT >= 31) {
            val corners = lensCorners((outline as? Outline.Rounded)?.roundRect)
            for (i in corners.indices) corners[i] *= resolution
            val effect = LiquidOptics.effect(raster.toSize(), corners, density * resolution,
                radius * resolution, if (live) 1.32f else 1.13f, frost.power)
            obtainGraphicsLayer().apply {
                renderEffect = effect
                pivotOffset = Offset.Zero
                scaleX = 1f / sx
                scaleY = 1f / sy
            }
        } else null
        var recordedShift = Offset.Unspecified
        var recordedSource = Offset.Unspecified
        val white = Color.White
        val shadow = if (glass.dark) Color(0xff030818) else Color(0xff234670)
        val shade = Brush.linearGradient(
            0f to white.copy(alpha = if (glass.dark) .105f else .23f),
            .34f to white.copy(alpha = if (glass.dark) .034f else .05f),
            .68f to Color.Transparent, 1f to white.copy(alpha = if (glass.dark) .075f else .115f),
            start = Offset.Zero, end = Offset(size.width, size.height)
        )
        val rim = Brush.linearGradient(
            0f to white, .28f to glass.stroke, .49f to glass.stroke.copy(alpha = .12f),
            .77f to glass.stroke, 1f to white.copy(alpha = .95f),
            start = Offset(size.width * .04f, 0f), end = Offset(size.width * .97f, size.height)
        )
        val rimStroke = Stroke(.92.dp.toPx())
        val skirt = Stroke(2.4.dp.toPx())
        val lift = Stroke(6.dp.toPx())
        val displacement = 2.dp.toPx()
        val lightRadius = min(size.maxDimension * .68f, 123.dp.toPx()).coerceAtLeast(1f)
        val shine = Brush.radialGradient(listOf(white.copy(alpha = .35f), white.copy(alpha = 0f)),
            center = Offset.Zero, radius = lightRadius)
        onDrawWithContent {
            if (!valid) return@onDrawWithContent drawContent()
            val exposure = (opacity + if (live) .17f else 0f).coerceIn(0f, .78f)
            val light = gleam?.amplitude?.value ?: 0f
            val point = gleam?.at ?: Offset.Zero
            val pull = if (light > 0f) {
                val delta = center - point
                delta * (light * min(.034f, 3.dp.toPx() / delta.getDistance().coerceAtLeast(1f)))
            } else Offset.Zero
            val shift = if (texture == null) Offset.Zero else scene.origin - origin + pull
            val hardware = layer != null && drawContext.canvas.nativeCanvas.isHardwareAccelerated
            // Very soft contact shadows extend outside the clip but never above the foreground.
            translate(top = displacement) {
                drawPath(path, shadow, alpha = if (glass.dark) .16f else .045f, style = lift)
            }
            clipPath(path) {
                if (texture == null) {
                    drawRect(if (style == null) glass.fallbackTint else glass.tint.copy(alpha = .53f))
                } else if (hardware) {
                    val offset = source?.origin?.minus(origin)?.plus(pull) ?: Offset.Zero
                    if (shift != recordedShift || offset != recordedSource) {
                        layer.record(size = raster) {
                            scale(sx, sy, Offset.Zero) {
                                translate(shift.x, shift.y) { drawImage(texture, dstSize = sceneSize) }
                                if (source != null && !source.layer.isReleased) {
                                    translate(offset.x, offset.y) { drawLayer(source.layer) }
                                }
                            }
                        }
                        recordedShift = shift
                        recordedSource = offset
                    }
                    drawLayer(layer)
                    drawRect(glass.tint.copy(alpha = exposure))
                } else {
                    // Software and Android 8-11: magnify only the wallpaper, never sharp text behind the pane.
                    scale(1.045f, pivot = center) {
                        translate(shift.x, shift.y) { drawImage(texture, dstSize = sceneSize) }
                    }
                    drawRect(glass.tint.copy(alpha = exposure.coerceAtLeast(.42f)))
                }
                drawRect(shade)
                drawPath(path, glass.stroke, style = skirt, alpha = .21f)
                if (light > 0f) {
                    translate(point.x, point.y) { drawCircle(shine, lightRadius, Offset.Zero, alpha = light) }
                }
            }
            drawPath(path, rim, style = rimStroke)
            drawContent()
        }
    }
}
