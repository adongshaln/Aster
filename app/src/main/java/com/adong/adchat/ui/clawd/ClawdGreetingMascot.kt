package com.adong.adchat.ui.clawd

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adong.adchat.ui.ForegroundEffect
import com.adong.adchat.ui.components.AsterMark
import com.adong.adchat.ui.theme.AccentInk
import com.adong.adchat.ui.theme.AccentSoft
import com.adong.adchat.ui.theme.AsterPaletteDark
import com.adong.adchat.ui.theme.AsterSpring
import com.adong.adchat.ui.theme.Hairline
import com.adong.adchat.ui.theme.Ink
import com.adong.adchat.ui.theme.LocalAsterMotionEnabled
import com.adong.adchat.ui.theme.LocalThemeDark
import com.adong.adchat.ui.theme.Surface as PaperSurface
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 问候语专属「迎宾大 Clawd」控制器句柄，供 `EmptyChat` 把按钮点击 / 问候语点击事件传达给大 Clawd。
 */
internal class ClawdGreetingController {
    internal var onGreetingTapped: (() -> Unit)? = null
    internal var onStarterSelected: ((String) -> Unit)? = null

    fun notifyGreetingTapped() {
        onGreetingTapped?.invoke()
    }

    fun notifyStarterSelected(starterTitle: String) {
        onStarterSelected?.invoke(starterTitle)
    }
}

@Composable
internal fun rememberClawdGreetingController(): ClawdGreetingController = remember {
    ClawdGreetingController()
}

/**
 * 问候语舞台的独立大号 Clawd 吉祥物。
 *
 * - 视觉尺度为底部工位大爪的 ~1.67×（常规 5.0dp/格、紧凑 3.5dp/格），附带专属暖纸光晕与微星芒；
 * - 复用 `ClawdBundleCache` 与 `BigSpriteCache`，零额外资产 I/O；
 * - 轻点（Tap）做灵动回应并可回调切换问候语，长按/轻抚（Pet）触发顺毛比心；
 * - 空闲待机时按眨眼与下次小日常时间点精准休眠，零无意义帧循环。
 */
@Composable
internal fun ClawdGreetingMascotStage(
    band: Int,
    roll: Int,
    hasModel: Boolean,
    compact: Boolean,
    userName: String = "",
    draftTextProvider: () -> String = { "" },
    controller: ClawdGreetingController = rememberClawdGreetingController(),
    onCycleGreeting: () -> Unit = {},
    onSubtitleChanged: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val night = LocalThemeDark.current
    val motionEnabled = LocalAsterMotionEnabled.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val d = density.density
    val touchSlopPx = LocalViewConfiguration.current.touchSlop
    val scope = rememberCoroutineScope()

    val latestOnCycleGreeting by rememberUpdatedState(onCycleGreeting)
    val latestOnSubtitleChanged by rememberUpdatedState(onSubtitleChanged)
    val latestDraftProvider by rememberUpdatedState(draftTextProvider)
    val latestCompact by rememberUpdatedState(compact)
    val latestMotionEnabled by rememberUpdatedState(motionEnabled)

    val bundle by produceState(ClawdBundleCache.cached, context.applicationContext) {
        value = ClawdBundleCache.load(context.applicationContext)
    }
    val rig = bundle?.rig

    val brain = remember {
        ClawdGreetingBrain(
            initialBand = band,
            initialRoll = roll,
            hasModel = hasModel,
            userName = userName,
        ).also { it.syncStartClock(SystemClock.elapsedRealtime()) }
    }
    var brainSnapshot by remember { mutableStateOf(brain.state) }
    val wakeChannel = remember { Channel<Unit>(Channel.CONFLATED) }

    fun publishBrainState() {
        val next = brain.state
        if (next != brainSnapshot) {
            brainSnapshot = next
            latestOnSubtitleChanged(next.subtitle)
        }
        wakeChannel.trySend(Unit)
    }

    // 首帧把初始温润副标题同步给 EmptyChat
    LaunchedEffect(Unit) {
        latestOnSubtitleChanged(brain.state.subtitle)
    }

    // 同步时段 / 问候语槽位 / 模型状态 / 昵称（仅跨时段或模型可用状态切换时重播迎宾开场，避免覆盖轻点反馈）
    var trackedBand by remember { mutableStateOf(band) }
    var trackedHasModel by remember { mutableStateOf(hasModel) }
    LaunchedEffect(band, roll, hasModel, userName) {
        val majorContextChanged = trackedBand != band || trackedHasModel != hasModel
        trackedBand = band
        trackedHasModel = hasModel
        brain.updateContext(
            band = band,
            roll = roll,
            hasModel = hasModel,
            userName = userName,
            nowMs = SystemClock.elapsedRealtime(),
            animateSceneChange = majorContextChanged,
        )
        publishBrainState()
    }

    // 监听键盘展开/收起（输入框聚焦时立刻抬头倾听）
    LaunchedEffect(compact, rig) {
        brain.onComposerFocusChanged(compact, SystemClock.elapsedRealtime(), rig)
        publishBrainState()
    }

    // 通过 snapshotFlow 监听草稿末尾标点，不让 EmptyChat 或 ChatScreen 随打字重组
    LaunchedEffect(rig) {
        snapshotFlow { latestDraftProvider() }
            .distinctUntilChanged()
            .collect { draft ->
                brain.onDraftChanged(draft, SystemClock.elapsedRealtime(), rig)
                publishBrainState()
            }
    }

    // 挂载来自问候语点击 / 入口胶囊点击的外部事件
    DisposableEffect(controller, rig) {
        controller.onGreetingTapped = {
            brain.onGreetingTapped(SystemClock.elapsedRealtime(), rig)
            publishBrainState()
        }
        controller.onStarterSelected = { title ->
            brain.onStarterSelected(title, SystemClock.elapsedRealtime(), rig)
            publishBrainState()
        }
        onDispose {
            controller.onGreetingTapped = null
            controller.onStarterSelected = null
        }
    }

    // 果冻按压弹性（仅在交互期间驱动，静止零开销）
    val touchSquashX = remember { Animatable(1f) }
    val touchSquashY = remember { Animatable(1f) }

    fun triggerBouncePop() {
        if (!latestMotionEnabled) return
        scope.launch {
            touchSquashX.snapTo(0.92f)
            touchSquashY.snapTo(1.09f)
            launch { touchSquashX.animateTo(1f, AsterSpring.jelly()) }
            launch { touchSquashY.animateTo(1f, AsterSpring.jelly()) }
        }
    }

    fun triggerTap() {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        triggerBouncePop()
        val reaction = brain.onTap(SystemClock.elapsedRealtime(), rig)
        publishBrainState()
        if (reaction.cycleGreeting) {
            latestOnCycleGreeting()
        }
    }

    fun triggerPet() {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        triggerBouncePop()
        brain.onPet(SystemClock.elapsedRealtime(), rig)
        publishBrainState()
    }

    // 尺度动画：常规态 5.0dp/格（80dp 宽大号主角），键盘展开紧凑态 3.5dp/格（56dp 宽）
    val animatedCellDp by animateFloatAsState(
        targetValue = if (compact) GREETING_CELL_DP_COMPACT else GREETING_CELL_DP_REGULAR,
        animationSpec = AsterSpring.motion(motionEnabled) { AsterSpring.spatial() },
        label = "clawd-greeting-scale",
    )

    val stageWidthDp = (16f * animatedCellDp).dp
    val stageHeightDp = (16.5f * animatedCellDp).dp

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 像素角色坐标系保持 LTR，避免 RTL 下左右错位
        androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(
                modifier = Modifier
                    .width(stageWidthDp)
                    .height(stageHeightDp)
                    .semantics(mergeDescendants = true) {
                        role = Role.Button
                        contentDescription = "Aster 迎宾吉祥物 Clawd"
                        onClick(label = "与 Clawd 互动并切换问候语") {
                            triggerTap()
                            true
                        }
                    }
                    .pointerInput(rig) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            val downAt = SystemClock.elapsedRealtime()
                            val downPos = down.position
                            var lastPos = downPos
                            var rubTravel = 0f
                            var petTriggered = false
                            val rubThresholdPx = 18f * d
                            val holdJob = scope.launch {
                                if (latestMotionEnabled) {
                                    launch { touchSquashX.animateTo(1.07f, AsterSpring.snappy()) }
                                    launch { touchSquashY.animateTo(0.91f, AsterSpring.snappy()) }
                                }
                                kotlinx.coroutines.delay(PET_HOLD_MS)
                                if (!petTriggered) {
                                    petTriggered = true
                                    triggerPet()
                                }
                            }
                            try {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Main)
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                        ?: event.changes.firstOrNull()
                                        ?: break
                                    if (!change.pressed) {
                                        change.consume()
                                        if (!petTriggered) {
                                            val dist = (change.position - downPos).getDistance()
                                            val elapsed = SystemClock.elapsedRealtime() - downAt
                                            if (dist <= touchSlopPx * 1.6f && elapsed < PET_HOLD_MS) {
                                                triggerTap()
                                            }
                                        }
                                        break
                                    }
                                    val step = (change.position - lastPos).getDistance()
                                    lastPos = change.position
                                    rubTravel += step
                                    if (step > 0.5f) change.consume()
                                    if (!petTriggered && rubTravel >= rubThresholdPx) {
                                        petTriggered = true
                                        triggerPet()
                                    }
                                }
                            } finally {
                                holdJob.cancel()
                                if (latestMotionEnabled) {
                                    scope.launch {
                                        launch { touchSquashX.animateTo(1f, AsterSpring.jelly()) }
                                        launch { touchSquashY.animateTo(1f, AsterSpring.jelly()) }
                                    }
                                } else {
                                    scope.launch {
                                        touchSquashX.snapTo(1f)
                                        touchSquashY.snapTo(1f)
                                    }
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.BottomCenter,
            ) {
                if (rig == null) {
                    // 资产异步首次解析中的极短过渡，保持精确尺寸零跳动
                    Box(
                        Modifier
                            .fillMaxSize()
                            .padding(bottom = 8.dp),
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        AsterMark(Modifier.size(if (compact) 38.dp else 52.dp))
                    }
                } else {
                    GreetingClawdCanvas(
                        rig = rig,
                        brain = brain,
                        snapshot = brainSnapshot,
                        wakeChannel = wakeChannel,
                        onBrainUpdated = ::publishBrainState,
                        cellDp = animatedCellDp,
                        night = night,
                        motionEnabled = motionEnabled,
                        allowAmbient = !compact,
                        touchSquashX = { touchSquashX.value },
                        touchSquashY = { touchSquashY.value },
                    )
                }
            }
        }

        // 右侧灵性低语气泡：有话想说时轻盈浮现，3s+ 后柔和隐退，保持暖纸极简留白
        val whisperText = brainSnapshot.whisper
        AnimatedVisibility(
            visible = !whisperText.isNullOrBlank(),
            enter = if (motionEnabled) {
                fadeIn(AsterSpring.editorial()) + scaleIn(AsterSpring.spatial(), initialScale = 0.90f)
            } else {
                EnterTransition.None
            },
            exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) else ExitTransition.None,
            modifier = Modifier
                .padding(bottom = if (compact) 12.dp else 22.dp)
                .weight(1f, fill = false),
        ) {
            ClawdWhisperBubble(
                text = whisperText.orEmpty(),
                motionEnabled = motionEnabled,
            )
        }
    }
}

@Composable
private fun GreetingClawdCanvas(
    rig: RigData,
    brain: ClawdGreetingBrain,
    snapshot: ClawdGreetingBrain.Snapshot,
    wakeChannel: Channel<Unit>,
    onBrainUpdated: () -> Unit,
    cellDp: Float,
    night: Boolean,
    motionEnabled: Boolean,
    allowAmbient: Boolean,
    touchSquashX: () -> Float,
    touchSquashY: () -> Float,
) {
    val nightInkArgb = remember { AsterPaletteDark.ink.copy(alpha = 0.88f).toArgb() }
    val palArgb = remember(night, nightInkArgb, rig) {
        rig.pal.mapValues { (ch, v) ->
            if (night && (ch == "e" || ch == "k")) nightInkArgb else ClawdLoader.colorArgb(v)
        }
    }
    val stickFrames = remember(rig) { findStickFrames(rig) }
    val spriteCache = remember(palArgb, stickFrames) { BigSpriteCache(palArgb, stickFrames) }
    val win = remember(rig) { rigWindow(rig) }
    val symPivot = remember(rig, win) {
        val o = rig.origin["sym"] ?: (7 to -9)
        Pair(rig.boxX + o.first + 0.5 - win.x0, rig.boxY + o.second + 2.5 - win.y0)
    }

    // 荧光棒换色时只增量刷新 stick 位图缓存，不重启帧循环
    LaunchedEffect(snapshot.stickRollSeq, spriteCache) {
        if (snapshot.stickRollSeq > 0) {
            val i = (snapshot.stickRollSeq * 3) % STICK_COLORS.size
            val j = (i + 2) % STICK_COLORS.size
            spriteCache.rerollSticks(STICK_COLORS[i], STICK_COLORS[j])
        }
    }

    var frame by remember { mutableStateOf(BigFrame.IDLE) }
    var sparklePhase by remember { mutableFloatStateOf(0f) }

    val latestAllowAmbient by rememberUpdatedState(allowAmbient)
    val latestOnBrainUpdated by rememberUpdatedState(onBrainUpdated)

    ForegroundEffect(rig, palArgb, motionEnabled) {
        var lastFrameAtMs = 0L
        var idleEnteredAtMs = -1L

        fun renderNow(nowMs: Long): BigFrame {
            val st = brain.state
            val clipId = st.clipId
            if (!motionEnabled && clipId == null) {
                return staticRestFrame(rig, spriteCache, win, symPivot)
            }
            if (clipId == null) {
                if (idleEnteredAtMs < 0L) idleEnteredAtMs = nowMs
                val idleElapsed = (nowMs - idleEnteredAtMs).coerceAtLeast(0L)
                return restFrame(rig, spriteCache, win, symPivot, nowMs, idleElapsed)
            }
            idleEnteredAtMs = -1L
            return sampleGreetingClipFrame(
                rig = rig,
                cache = spriteCache,
                win = win,
                symPivot = symPivot,
                clipId = clipId,
                clipStartMs = st.clipStartMs,
                nowMs = nowMs,
            )
        }

        val initNow = SystemClock.elapsedRealtime()
        brain.tick(initNow, rig, latestAllowAmbient)
        latestOnBrainUpdated()
        frame = renderNow(initNow)

        while (true) {
            wakeChannel.tryReceive()
            val checkNow = SystemClock.elapsedRealtime()
            val brainNextWait = brain.tick(checkNow, rig, latestAllowAmbient)
            latestOnBrainUpdated()
            val st = brain.state
            val isPureIdle = st.clipId == null

            if (!motionEnabled) {
                frame = staticRestFrame(rig, spriteCache, win, symPivot)
                withTimeoutOrNull(brainNextWait) { wakeChannel.receive() }
                continue
            }

            if (isPureIdle) {
                if (idleEnteredAtMs < 0L) idleEnteredAtMs = checkNow
                val idleElapsed = (checkNow - idleEnteredAtMs).coerceAtLeast(0L)
                frame = renderNow(checkNow)
                sparklePhase = ((checkNow % 3_600L) / 3_600f)
                val idleBlinkWait = computeIdleWakeDelayMs(checkNow, idleElapsed)
                val sleepMs = minOf(idleBlinkWait, brainNextWait).coerceAtLeast(16L)
                withTimeoutOrNull(sleepMs) { wakeChannel.receive() }
                continue
            }

            idleEnteredAtMs = -1L
            withFrameNanos { }
            val nowMs = SystemClock.elapsedRealtime()
            if (nowMs - lastFrameAtMs < GREETING_FRAME_INTERVAL_MS) continue
            lastFrameAtMs = nowMs
            brain.tick(nowMs, rig, latestAllowAmbient)
            latestOnBrainUpdated()
            frame = renderNow(nowMs)
            sparklePhase = ((nowMs % 3_600L) / 3_600f)
        }
    }

    val density = LocalDensity.current.density
    val glowColor = if (night) AccentInk.copy(alpha = 0.16f) else AccentSoft.copy(alpha = 0.72f)
    val starColor = AccentInk

    Canvas(Modifier.fillMaxSize()) {
        val currentFrame = frame
        val scalePx = cellDp * density
        val footPivot = Offset(8f * scalePx, 16f * scalePx)

        // 脚下柔和暖纸光晕，让迎宾大 Clawd 自然融入暖纸舞台
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(glowColor, Color.Transparent),
                center = Offset(footPivot.x, footPivot.y - 2f * scalePx),
                radius = 9.5f * scalePx,
            ),
            topLeft = Offset(footPivot.x - 9.5f * scalePx, footPivot.y - 5.5f * scalePx),
            size = Size(19f * scalePx, 7.2f * scalePx),
        )

        val sqX = touchSquashX()
        val sqY = touchSquashY()
        scale(sqX, sqY, pivot = footPivot) {
            translate(
                left = footPivot.x + currentFrame.flexTx * scalePx,
                top = footPivot.y + currentFrame.flexTy * scalePx,
            ) {
                rotate(currentFrame.flexR, pivot = Offset.Zero) {
                    scale(currentFrame.flexSx, currentFrame.flexSy, pivot = Offset.Zero) {
                        translate(-footPivot.x, -footPivot.y) {
                            if (currentFrame.clipGround) {
                                clipRect(-400f * density, -400f * density, 400f * density, 16f * scalePx) {
                                    drawParts(currentFrame, density, cellDp)
                                }
                            } else {
                                drawParts(currentFrame, density, cellDp)
                            }
                        }
                    }
                }
            }
        }

        // 专属 Aster 像素微星芒：当头顶没有自带符号且没有道具时轻呼吸，既延续 Aster 标识又不打架
        val hasOverheadProp = currentFrame.parts.any { it.part == "sym" || it.part == "propA" || it.part == "propB" }
        if (!hasOverheadProp) {
            val bob = if (motionEnabled) sin(sparklePhase * 2.0 * Math.PI).toFloat() * 0.28f else 0f
            val alpha = if (motionEnabled) (0.58f + 0.26f * sin(sparklePhase * 2.0 * Math.PI).toFloat()) else 0.72f
            drawPixelAsterStar(
                originX = 14.5f * scalePx,
                originY = (2.6f + bob) * scalePx,
                pixelSize = (scalePx * 0.52f).coerceAtLeast(2f),
                color = starColor.copy(alpha = alpha.coerceIn(0.25f, 0.92f)),
            )
        }
    }
}

/** 绘制 5×5 像素风 Aster 小星芒（迎宾大 Clawd 专属徽记）。 */
private fun DrawScope.drawPixelAsterStar(
    originX: Float,
    originY: Float,
    pixelSize: Float,
    color: Color,
) {
    //  . . * . .
    //  . * * * .
    //  * * * * *
    //  . * * * .
    //  . . * . .
    val coreColor = color
    val edgeColor = color.copy(alpha = color.alpha * 0.58f)
    val cells = listOf(
        Triple(2, 0, edgeColor),
        Triple(1, 1, edgeColor), Triple(2, 1, coreColor), Triple(3, 1, edgeColor),
        Triple(0, 2, edgeColor), Triple(1, 2, coreColor), Triple(2, 2, coreColor), Triple(3, 2, coreColor), Triple(4, 2, edgeColor),
        Triple(1, 3, edgeColor), Triple(2, 3, coreColor), Triple(3, 3, edgeColor),
        Triple(2, 4, edgeColor),
    )
    for ((cx, cy, c) in cells) {
        drawRect(
            color = c,
            topLeft = Offset(originX + cx * pixelSize, originY + cy * pixelSize),
            size = Size(pixelSize, pixelSize),
        )
    }
}

@Composable
private fun ClawdWhisperBubble(
    text: String,
    motionEnabled: Boolean,
) {
    Surface(
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomEnd = 16.dp, bottomStart = 5.dp),
        color = PaperSurface,
        border = BorderStroke(1.dp, Hairline),
        shadowElevation = 0.dp,
        modifier = Modifier.widthIn(max = 220.dp),
    ) {
        AnimatedContent(
            targetState = text,
            transitionSpec = {
                if (motionEnabled) {
                    fadeIn(AsterSpring.editorial()) togetherWith fadeOut(AsterSpring.fadeOutSpec())
                } else {
                    fadeIn(snap()) togetherWith fadeOut(snap())
                }
            },
            label = "clawd-whisper-text",
        ) { line ->
            Text(
                text = line,
                style = MaterialTheme.typography.labelMedium.copy(lineHeight = 17.sp),
                color = Ink.copy(alpha = 0.88f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            )
        }
    }
}

private fun sampleGreetingClipFrame(
    rig: RigData,
    cache: BigSpriteCache,
    win: RigWindow,
    symPivot: Pair<Double, Double>,
    clipId: String,
    clipStartMs: Long,
    nowMs: Long,
): BigFrame {
    val clip = rig.clips[clipId] ?: return restFrame(rig, cache, win, symPivot, nowMs, IDLE_SETTLE_BREATH_MS)
    val elapsed = (nowMs - clipStartMs).coerceAtLeast(0L)
    val t = if (clip.loop) {
        val intro = clip.intro
        if (elapsed < intro) elapsed.toInt()
        else intro + ((elapsed - intro) % maxOf(1L, clip.dur - intro.toLong())).toInt()
    } else {
        elapsed.coerceAtMost(clip.dur.toLong()).toInt()
    }
    val st = ClawdSampler.sampleState(rig, clip, t)
    val flex = ClawdSampler.flexAt(clip, t)
    return BigFrame(
        parts = buildParts(rig, cache, win, symPivot, st, mirror = false),
        flexSx = flex.sx.toFloat(),
        flexSy = flex.sy.toFloat(),
        flexR = flex.r.toFloat(),
        flexTx = flex.tx.toFloat(),
        flexTy = flex.ty.toFloat(),
        clipGround = clip.clipGround,
    )
}

private const val GREETING_CELL_DP_REGULAR = 5.0f
private const val GREETING_CELL_DP_COMPACT = 3.5f
private const val GREETING_FRAME_INTERVAL_MS = 40L
private const val PET_HOLD_MS = 280L
