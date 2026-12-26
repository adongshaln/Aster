package com.adong.adchat.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adong.adchat.island.IslandInkRing
import com.adong.adchat.island.IslandPalette
import com.adong.adchat.island.IslandSurfacePainter
import com.adong.adchat.ui.theme.*
import kotlinx.coroutines.delay

/**
 * Interactive 3-act walkthrough of the authentic Star Island experience:
 * Act 0: Resident clay ink ring around the camera cutout.
 * Act 1: Tap to unfold the paper tag from the ring for clipboard translation/reading.
 * Act 2: Long-press to expand the screen selection frame with 4 paper-core clay eyelets & instant Markdown Q&A.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StarIslandUsageDemo(modifier: Modifier = Modifier) {
    val motionEnabled = LocalAsterMotionEnabled.current
    var step by rememberSaveable { mutableIntStateOf(0) }

    var playing by rememberSaveable { mutableStateOf(motionEnabled) }
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    LaunchedEffect(motionEnabled, step, playing, pressed) {
        if (motionEnabled && playing && !pressed) {
            delay(5500)
            if (step == 2) playing = false else step++
        }
    }

    val openClipboard = rememberAsterClick({
        playing = false
        step = if (step == 0) 1 else 0
    })

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("星岛怎么用", style = MaterialTheme.typography.titleSmall, color = Ink)
                Text("可直接在下方试用，不会读取剪贴板或截屏。", style = MaterialTheme.typography.bodySmall, color = MutedInk)
            }
            Surface(
                color = AccentSoft,
                shape = CircleShape,
                border = BorderStroke(1.dp, Accent.copy(alpha = 0.35f))
            ) {
                Text(
                    "${step + 1} / 3",
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = AccentInk,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Surface(
            color = SurfaceInset,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, Hairline),
            modifier = Modifier
                .fillMaxWidth()
                .height(178.dp)
                .clip(RoundedCornerShape(24.dp))
                .semantics { contentDescription = "星岛交互动画演示" }
                .combinedClickable(
                    interactionSource = touch,
                    indication = null,
                    onClickLabel = if (step == 0) "演示点按" else "收起演示卡片",
                    onLongClickLabel = "演示框选提问",
                    onLongClick = { playing = false; step = 2 },
                    onClick = openClipboard
                )
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val device = LocalDensity.current
                // The illustration scales as a unit. The caption below retains the user's text size.
                val scale = (maxWidth / 288.dp).coerceIn(0.45f, 1f)
                CompositionLocalProvider(LocalDensity provides Density(device.density * scale, 1f)) {
                    Box(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 12.dp)) {
                        val clayColor = Accent
                        val paperColor = Surface
                        val edgeColor = Hairline
                        IslandPreview(step, pressed) {
                            AnimatedContent(
                                targetState = step,
                                transitionSpec = {
                                    if (motionEnabled) {
                                        (fadeIn(tween(180, delayMillis = 95)) togetherWith fadeOut(tween(95))).using(null)
                                    } else {
                                        (EnterTransition.None togetherWith ExitTransition.None).using(null)
                                    }
                                },
                                label = "island-demo-card-body"
                            ) { cardStep ->
                                if (cardStep == 1) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(Icons.Rounded.ContentPaste, null, Modifier.size(14.dp), tint = AccentInk)
                                            Text(
                                                "剪贴板文字 · 极速",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = Ink,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.weight(1f)
                                            )
                                            DemoPill("收起")
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            DemoAction(Icons.Rounded.Translate, "翻译", primary = true)
                                            DemoAction(Icons.Rounded.AutoAwesome, "润色")
                                            DemoAction(Icons.Rounded.CropFree, "解释")
                                        }
                                    }
                                } else if (cardStep == 2) {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                "问问这里",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = Ink,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            DemoPill("极速模式", tinted = true)
                                            Spacer(Modifier.weight(1f))
                                            DemoPill("收起")
                                            DemoPill("结束")
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            // Mini crop preview with 4 clay eyelet corners
                                            Canvas(Modifier.size(42.dp, 32.dp)) {
                                                val pad = 4.dp.toPx()
                                                val rectSize = Size(size.width - pad * 2, size.height - pad * 2)
                                                drawRoundRect(
                                                    color = edgeColor,
                                                    topLeft = Offset(pad, pad),
                                                    size = rectSize,
                                                    cornerRadius = CornerRadius(5.dp.toPx())
                                                )
                                                drawRoundRect(
                                                    color = clayColor,
                                                    topLeft = Offset(pad, pad),
                                                    size = rectSize,
                                                    cornerRadius = CornerRadius(5.dp.toPx()),
                                                    style = Stroke(width = 1.5.dp.toPx())
                                                )
                                                val corners = listOf(
                                                    Offset(pad, pad),
                                                    Offset(size.width - pad, pad),
                                                    Offset(pad, size.height - pad),
                                                    Offset(size.width - pad, size.height - pad)
                                                )
                                                corners.forEach { pt ->
                                                    drawCircle(clayColor, radius = 3.2.dp.toPx(), center = pt)
                                                    drawCircle(paperColor, radius = 1.5.dp.toPx(), center = pt)
                                                }
                                            }
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    buildAnnotatedString {
                                                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("核心结论") }
                                                        append(" · 已提取选区要点")
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Ink,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    "• 支持 Markdown 排版与追问",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MutedInk,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Idle hint chip in step 0
                        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp)) {
                            AnimatedVisibility(
                                visible = step == 0,
                                enter = if (motionEnabled) fadeIn(tween(160, delayMillis = 120)) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                                exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
                            ) {
                                Surface(
                                    color = Surface,
                                    shape = RoundedCornerShape(18.dp),
                                    border = BorderStroke(1.dp, Hairline),
                                    shadowElevation = 2.dp
                                ) {
                                    Row(
                                        Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(16.dp), tint = Accent)
                                        Text(
                                            "轻点翻译，长按框选",
                                            color = Ink,
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        AnimatedContent(
            targetState = step,
            transitionSpec = {
                if (motionEnabled) {
                    (fadeIn(tween(175, delayMillis = 95)) + slideInVertically(AsterSpring.spatial()) { it / 6 }) togetherWith
                        (fadeOut(tween(95)) + slideOutVertically(tween(105)) { -it / 8 })
                } else {
                    (EnterTransition.None togetherWith ExitTransition.None).using(null)
                }
            },
            label = "island-demo-caption"
        ) { current ->
            val title = when (current) {
                0 -> "找到入口"
                1 -> "点按处理剪贴板"
                else -> "长按框选提问"
            }
            val detail = when (current) {
                0 -> "开启后，摄像头附近会出现墨线圈。横屏或全屏时会自动收起。"
                1 -> "先复制文字或链接，再点按墨线圈，选择翻译、润色、解释或阅读网页。"
                else -> "长按墨线圈，拖动选框，确认要提供给模型的区域后再提问。"
            }
            Column(Modifier.fillMaxWidth().heightIn(min = 58.dp)) {
                Text(title, color = Ink, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(3.dp))
                Text(detail, color = MutedInk, style = MaterialTheme.typography.bodySmall)
            }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val lead by animateFloatAsState(
                    step.toFloat(), if (motionEnabled) AsterSpring.snappy() else snap(),
                    label = "island-demo-leading-edge"
                )
                val tail by animateFloatAsState(
                    step.toFloat(), if (motionEnabled) AsterSpring.jelly() else snap(),
                    label = "island-demo-trailing-edge"
                )
                val dotColor = MutedInk
                val mark = Accent
                Row(
                    Modifier.weight(1f, fill = false).widthIn(max = 138.dp).fillMaxWidth()
                        .drawBehind {
                            val cell = size.width / 3f
                            val half = minOf(10.dp.toPx(), cell * 0.42f)
                            val r = minOf(3.dp.toPx(), half)
                            fun x(index: Float): Float {
                                val position = if (layoutDirection == LayoutDirection.Rtl) 2f - index else index
                                return cell * (position + 0.5f)
                            }
                            repeat(3) { i ->
                                drawCircle(dotColor.copy(alpha = 0.40f), r, Offset(x(i.toFloat()), center.y))
                            }
                            val a = x(lead)
                            val b = x(tail)
                            drawRoundRect(
                                mark, Offset(minOf(a, b) - half, center.y - r),
                                Size(kotlin.math.abs(a - b) + 2f * half, 2f * r),
                                CornerRadius(r)
                            )
                        }
                ) {
                    repeat(3) { index ->
                        Box(Modifier.weight(1f).height(48.dp).clip(CircleShape)
                            .semantics {
                                contentDescription = "演示第 ${index + 1} 步"
                                selected = index == step
                            }
                            .clickable(onClick = rememberAsterClick({ playing = false; step = index })))
                    }
                }
                Spacer(Modifier.width(4.dp))
                if (motionEnabled) AsterIconButton(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    if (playing) "暂停演示" else "播放演示", {
                        if (!playing && step == 2) step = 0
                        playing = !playing
                    }, tint = MutedInk)
            }
            AsterPillButton(
                text = if (step == 2) "重看" else "下一步",
                compact = true,
                onClick = { playing = false; step = (step + 1) % 3 },
                modifier = Modifier.semantics { contentDescription = "切换星岛演示步骤" }
            )
        }
    }
}

/** Rehearse the real outline without attaching a window, reading the clipboard or taking a screenshot. */
@Composable
private fun IslandPreview(step: Int, pressed: Boolean, content: @Composable () -> Unit) {
    val motion = LocalAsterMotionEnabled.current
    val palette = IslandPalette.forTheme(LocalThemeFamily.current, LocalThemeDark.current)
    val accent = Accent
    val ink by animateFloatAsState(
        if (pressed && step == 0) 1.5f else 1f,
        if (motion) AsterSpring.jelly() else snap(),
        label = "island-demo-pressure"
    )
    val open = step != 0
    val density = LocalDensity.current.density
    val radius = density * 9.5f
    val anchorY = density * 18f
    BoxWithConstraints(Modifier.fillMaxSize().clearAndSetSemantics {}) {
        val width = constraints.maxWidth.toFloat()
        val cardWidth = (density * 256f).coerceAtMost(width)
        val inset = (width - cardWidth) / 2f
        val sheet = remember(width, density) {
            IslandSurfacePainter(radius / IslandInkRing.CORE_RADIUS_DP).apply {
                body.configure(
                    width * 0.5f, anchorY, radius, inset, density * 2f,
                    width - inset, density * 128f, density * 28f
                )
                body.snap(open, 0.0)
                render(0.0)
            }
        }
        // Publish the existing spring body only to the draw and layer callbacks. The labels
        // stay laid out at their final dimensions even when reversing a partially open sheet.
        var frame by remember(sheet) { mutableStateOf(sheet.body, neverEqualPolicy()) }
        LaunchedEffect(sheet, open, motion) {
            val body = sheet.body
            if (!motion) {
                body.snap(open, 0.0)
                sheet.render(0.0)
                frame = body
                return@LaunchedEffect
            }
            val start = withFrameNanos { it * 1e-9 }
            if (open == body.opened && body.isAtRest(start)) return@LaunchedEffect
            if (open) body.open(start) else body.close(start)
            do {
                val now = withFrameNanos { it * 1e-9 }
                val settled = body.isAtRest(now)
                if (settled) body.snap(open, now)
                sheet.render(now)
                frame = body
            } while (!settled)
        }
        Box(
            Modifier.fillMaxSize()
                .drawWithCache {
                    val light = Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = 0.105f), accent.copy(alpha = 0f)),
                        center = Offset(size.width * 0.5f, anchorY), radius = 144.dp.toPx()
                    )
                    onDrawBehind { drawRect(light) }
                }
                .drawWithContent {
                    val lens = Offset(size.width * 0.5f, anchorY)
                    val halo = (1f - frame.inkTransfer).coerceIn(0f, 1f)
                    if (halo > 0f) {
                        drawCircle(accent.copy(alpha = 0.09f * halo), 22.dp.toPx() * ink, lens)
                    }
                    if (sheet.palette != palette) sheet.applyPalette(palette)
                    sheet.setInkState(ink, 1f, 1f)
                    val canvas = drawContext.canvas.nativeCanvas
                    sheet.drawPaper(canvas)
                    val save = sheet.beginClip(canvas)
                    drawContent()
                    canvas.restoreToCount(save)
                    sheet.drawInk(canvas)
                    drawCircle(Color.Black, radius, lens)
                },
            contentAlignment = Alignment.TopCenter
        ) {
            Box(
                Modifier.width(256.dp).height(128.dp)
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(0.5f, 0f)
                        alpha = frame.contentAlpha
                        scaleX = frame.contentScale
                        scaleY = frame.contentScale
                    }
                    .padding(top = 34.dp, start = 14.dp, end = 14.dp, bottom = 10.dp),
                contentAlignment = Alignment.CenterStart
            ) { content() }
        }
    }
}

@Composable
private fun DemoPill(label: String, tinted: Boolean = false) {
    Surface(
        color = if (tinted) AccentSoft else SurfaceInset,
        shape = CircleShape,
        border = BorderStroke(1.dp, if (tinted) Accent.copy(alpha = 0.35f) else Hairline)
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            color = if (tinted) AccentInk else Ink,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Medium
            )
        )
    }
}

@Composable
private fun DemoAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    primary: Boolean = false
) {
    Surface(
        color = if (primary) Ink else Surface,
        shape = RoundedCornerShape(14.dp),
        border = if (primary) null else BorderStroke(1.dp, Hairline.copy(alpha = 0.85f)),
        shadowElevation = if (primary) 2.dp else 0.dp
    ) {
        Row(
            Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, null, Modifier.size(13.dp), tint = if (primary) OnInk else MutedInk)
            Text(
                label,
                color = if (primary) OnInk else Ink,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            )
        }
    }
}
