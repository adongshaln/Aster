package com.adong.adchat.ui.theme

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Canvas as ComposeCanvas

/**
 * 液态玻璃材质参数。玻璃只用于 chrome（顶栏、输入胶囊、底栏、抽屉、Sheet、悬浮层），
 * 列表内卡片保持不透明 surface，避免玻璃叠玻璃发灰。
 */
@Immutable
data class AsterGlassStyle(
    /** 叠在（已模糊提饱和的）背景层之上的半透明底色。 */
    val tint: Color,
    /** 没有背景层可折射时（内容之上的 chrome、Sheet、Dialog）使用的近不透明底色。 */
    val fallbackTint: Color,
    val blurRadius: Dp,
    val saturate: Float,
    val highlightTop: Color,
    val highlightBottom: Color,
    val highlightThickness: Dp,
    val innerGlow: Color,
    val innerGlowRadius: Dp,
    val stroke: Color,
    val strokeWidth: Dp,
    val gridLine: Color,
    val gridMajor: Color,
    val gridStep: Dp,
    val bandPrimary: Color,
    val bandSecondary: Color,
    val bandHalo: Color,
    val bandAlpha: Float
)

/** Liquid 浅色：暖白玻璃 + 顶部/底部内高光 + 细网格纸。 */
private val AsterGlassLight = AsterGlassStyle(
    tint = Color(0x6EFFFFFF),
    fallbackTint = Color(0xEBF7F4EF),
    blurRadius = 4.dp,
    saturate = 1.8f,
    highlightTop = Color(0x66FFFFFF),
    highlightBottom = Color(0x59FFFFFF),
    highlightThickness = 2.dp,
    innerGlow = Color(0x59FFFFFF),
    innerGlowRadius = 20.dp,
    stroke = Color(0x40FFFFFF),
    strokeWidth = 1.dp,
    gridLine = Color(0xFFECE9E2),
    gridMajor = Color(0xFFE5E1DA),
    gridStep = 16.dp,
    bandPrimary = Color(0xFFD66E49),
    bandSecondary = Color(0xFFE58D64),
    bandHalo = Color(0xFFD59671),
    bandAlpha = 0.10f
)

/** Liquid 深色：白 6% 玻璃面（与参考配方 `#FFFFFF0F` 一致）+ 收敛的高光。 */
private val AsterGlassDark = AsterGlassStyle(
    tint = Color(0x0FFFFFFF),
    fallbackTint = Color(0xE81A1A18),
    blurRadius = 4.dp,
    saturate = 1.8f,
    highlightTop = Color(0x40FFFFFF),
    highlightBottom = Color(0x33FFFFFF),
    highlightThickness = 2.dp,
    innerGlow = Color(0x26FFFFFF),
    innerGlowRadius = 20.dp,
    stroke = Color(0x26FFFFFF),
    strokeWidth = 1.dp,
    gridLine = Color(0xFF1B1B19),
    gridMajor = Color(0xFF22221F),
    gridStep = 16.dp,
    bandPrimary = Color(0xFFD66E49),
    bandSecondary = Color(0xFFE58D64),
    bandHalo = Color(0xFFD59671),
    bandAlpha = 0.15f
)

/** 纸墨家族为 `null`，所有玻璃入口据此退回现有纸面渲染。 */
val LocalAsterGlass = staticCompositionLocalOf<AsterGlassStyle?> { null }

/** API 31+ 且系统未关闭动态效果时才做真实模糊；否则退化为半透明 + 内高光。 */
val LocalAsterGlassBlurEnabled = staticCompositionLocalOf { false }

/** 根背景层的实测尺寸，供玻璃面板按根坐标重绘同一背景。 */
@Stable
class AsterBackdropState {
    var size by mutableStateOf(Size.Zero)
        internal set
}

val LocalAsterBackdropState = staticCompositionLocalOf { AsterBackdropState() }

fun asterGlassStyleFor(family: ThemeFamily, dark: Boolean): AsterGlassStyle? = when (family) {
    ThemeFamily.Paper -> null
    ThemeFamily.Liquid -> if (dark) AsterGlassDark else AsterGlassLight
}

/** 页面根背景色：Liquid 家族让出给根背景层，纸墨家族保持原色。 */
@Composable
fun asterPageBackgroundColor(): Color =
    if (LocalAsterGlass.current != null) Color.Transparent else LocalAsterPalette.current.canvas

/**
 * chrome 面板的 `Surface` 底色：Liquid 家族交给 [asterGlass] 绘制（此处透明），
 * 纸墨家族保持调用方原本的颜色。
 */
@Composable
fun asterGlassSurfaceColor(fallback: Color = LocalAsterPalette.current.surface): Color =
    if (LocalAsterGlass.current != null) Color.Transparent else fallback

/**
 * 根级背景层：纸墨家族只画纯 canvas（与今天完全等价）；Liquid 家族画网格纸 + 上下两条橙红色带。
 * 必须放在应用根 `Box` 的最底层。
 */
@Composable
fun AsterBackdrop(modifier: Modifier = Modifier) {
    val palette = LocalAsterPalette.current
    val glass = LocalAsterGlass.current
    val state = LocalAsterBackdropState.current
    Canvas(
        modifier
            .fillMaxSize()
            .onGloballyPositioned { state.size = Size(it.size.width.toFloat(), it.size.height.toFloat()) }
    ) {
        drawAsterBackdrop(palette, glass)
    }
}

/**
 * 程序化背景层。玻璃面板会在裁剪 + 平移后的图层里重绘同一函数，因此两处必须逐像素对齐：
 * 网格从根原点起算，色带按 [viewport] 比例定位。
 */
fun DrawScope.drawAsterBackdrop(
    palette: AsterPalette,
    glass: AsterGlassStyle?,
    viewport: Size = size
) {
    drawRect(palette.canvas, size = viewport)
    if (glass == null) return

    val step = glass.gridStep.toPx()
    if (step > 0.5f) {
        var x = 0f
        var index = 0
        while (x <= viewport.width) {
            val line = if (index % 5 == 0) glass.gridMajor else glass.gridLine
            drawLine(line, Offset(x, 0f), Offset(x, viewport.height), strokeWidth = 1f)
            x += step
            index++
        }
        var y = 0f
        index = 0
        while (y <= viewport.height) {
            val line = if (index % 5 == 0) glass.gridMajor else glass.gridLine
            drawLine(line, Offset(0f, y), Offset(viewport.width, y), strokeWidth = 1f)
            y += step
            index++
        }
    }

    // 色带只落在顶部与底部 chrome 之后，正文区域保持干净的网格纸。
    val bandHeight = viewport.height * 0.14f
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                glass.bandSecondary.copy(alpha = glass.bandAlpha),
                glass.bandPrimary.copy(alpha = glass.bandAlpha * 0.55f),
                Color.Transparent
            ),
            startY = 0f,
            endY = bandHeight
        ),
        size = Size(viewport.width, bandHeight)
    )
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.Transparent,
                glass.bandPrimary.copy(alpha = glass.bandAlpha * 0.55f),
                glass.bandSecondary.copy(alpha = glass.bandAlpha)
            ),
            startY = viewport.height - bandHeight,
            endY = viewport.height
        ),
        topLeft = Offset(0f, viewport.height - bandHeight),
        size = Size(viewport.width, bandHeight)
    )
    val haloRadius = viewport.minDimension * 0.42f
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(glass.bandHalo.copy(alpha = glass.bandAlpha * 0.8f), Color.Transparent),
            center = Offset(viewport.width * 0.9f, viewport.height * 0.06f),
            radius = haloRadius
        ),
        radius = haloRadius,
        center = Offset(viewport.width * 0.9f, viewport.height * 0.06f)
    )
}

// A null cached RenderNode still emits a check-cast on Android 8. Keep all platform
// classes introduced in Q/S out of the modifier's generated remember and draw lambdas.
@RequiresApi(Build.VERSION_CODES.S)
private class BlurredBackdrop(glass: AsterGlassStyle, private val density: Density) {
    private val scope = CanvasDrawScope()
    private val layer = RenderNode("aster-glass").apply {
        val radius = with(density) { glass.blurRadius.toPx() }
        setRenderEffect(RenderEffect.createColorFilterEffect(
            ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(glass.saturate) }),
            RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
        ))
    }

    fun record(size: Size, direction: LayoutDirection, draw: DrawScope.() -> Unit) {
        layer.setPosition(0, 0, size.width.toInt(), size.height.toInt())
        val recording = layer.beginRecording()
        try {
            scope.draw(density, direction, ComposeCanvas(recording), size, draw)
        } finally {
            layer.endRecording()
        }
    }

    fun drawTo(target: android.graphics.Canvas): Boolean {
        if (!target.isHardwareAccelerated || !layer.hasDisplayList()) return false
        target.drawRenderNode(layer)
        return true
    }
}

/**
 * 玻璃面板。
 *
 * @param shape 面板形状，同时用于裁剪、描边与内高光。
 * @param style 省略时取 [LocalAsterGlass]；`null`（纸墨家族）时退回普通 `surface` 背景，行为与今天一致。
 * @param backdrop `true` 表示面板直接坐在根背景层上（无内容夹在中间），此时重绘并模糊同一背景；
 *                 `false` 表示面板之下有滚动内容或位于独立窗口，只叠 [AsterGlassStyle.fallbackTint] 与高光。
 */
fun Modifier.asterGlass(
    shape: Shape,
    style: AsterGlassStyle? = null,
    backdrop: Boolean = true
): Modifier = composed {
    // Settings can preview a family/tone different from the host application's current one.
    val palette = when (style) {
        AsterGlassLight -> AsterPaletteLiquidLight
        AsterGlassDark -> AsterPaletteLiquidDark
        else -> LocalAsterPalette.current
    }
    val glass = style ?: LocalAsterGlass.current ?: return@composed Modifier.background(palette.surface, shape)
    val blurEnabled = LocalAsterGlassBlurEnabled.current
    val backdropState = LocalAsterBackdropState.current
    val density = LocalDensity.current
    var rootOffset by remember { mutableStateOf(Offset.Zero) }
    val blur = remember(glass, density, backdrop, blurEnabled) {
        if (backdrop && blurEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            BlurredBackdrop(glass, density)
        } else null
    }

    // Moving list rows should not register a position callback or allocate blur resources.
    val useRoot = backdrop && style == null
    val anchor = if (useRoot) Modifier.onGloballyPositioned { rootOffset = it.positionInRoot() } else Modifier
    anchor.drawWithCache {
        val shapePath = Path().apply { addOutline(shape.createOutline(size, layoutDirection, density)) }
        val viewport = if (useRoot) backdropState.size.takeIf { it.width > 0 && it.height > 0 } ?: size else size
        val offset = if (useRoot) rootOffset else Offset.Zero
        // The recorded layer contains only the static background. Text, cursor and child
        // animations can now invalidate this panel without re-recording the grid each frame.
        val hasArea = size.width >= 1f && size.height >= 1f
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blur != null && hasArea) {
            blur.record(size, layoutDirection) {
                translate(-offset.x, -offset.y) { drawAsterBackdrop(palette, glass, viewport) }
            }
        }
        onDrawWithContent {
            clipPath(shapePath) {
                if (backdrop && hasArea) {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || blur == null ||
                        !blur.drawTo(drawContext.canvas.nativeCanvas)
                    ) {
                        translate(-offset.x, -offset.y) { drawAsterBackdrop(palette, glass, viewport) }
                    }
                }
                drawRect(if (backdrop) glass.tint else glass.fallbackTint)
            }
            drawGlassHighlights(shapePath, glass)
            drawContent()
        }
    }
}

/** 顶部/底部内高光 + 四周内发光 + 细描边，对应参考配方的三段 inset 阴影。 */
private fun DrawScope.drawGlassHighlights(
    shapePath: Path,
    glass: AsterGlassStyle
) {
    clipPath(shapePath) {
        val edge = glass.highlightThickness.toPx() * 2f
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(glass.highlightTop, glass.highlightTop.copy(alpha = 0f)),
                startY = 0f,
                endY = edge
            ),
            size = Size(size.width, edge)
        )
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(glass.highlightBottom.copy(alpha = 0f), glass.highlightBottom),
                startY = size.height - edge,
                endY = size.height
            ),
            topLeft = Offset(0f, size.height - edge),
            size = Size(size.width, edge)
        )
        val glow = glass.innerGlowRadius.toPx()
        if (glow > 0.5f) {
            val glowEnd = glass.innerGlow.copy(alpha = 0f)
            drawRect(
                brush = Brush.verticalGradient(listOf(glass.innerGlow, glowEnd), 0f, glow),
                size = Size(size.width, glow)
            )
            drawRect(
                brush = Brush.verticalGradient(listOf(glowEnd, glass.innerGlow), size.height - glow, size.height),
                topLeft = Offset(0f, size.height - glow),
                size = Size(size.width, glow)
            )
            drawRect(
                brush = Brush.horizontalGradient(listOf(glass.innerGlow, glowEnd), 0f, glow),
                size = Size(glow, size.height)
            )
            drawRect(
                brush = Brush.horizontalGradient(listOf(glowEnd, glass.innerGlow), size.width - glow, size.width),
                topLeft = Offset(size.width - glow, 0f),
                size = Size(glow, size.height)
            )
        }
    }
    drawPath(shapePath, color = glass.stroke, style = Stroke(width = glass.strokeWidth.toPx()))
}
