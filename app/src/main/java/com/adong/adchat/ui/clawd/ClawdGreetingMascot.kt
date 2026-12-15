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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adong.adchat.ui.ForegroundEffect
import com.adong.adchat.ui.components.AsterMark
import com.adong.adchat.ui.theme.AccentInk
import com.adong.adchat.ui.theme.AsterPaletteDark
import com.adong.adchat.ui.theme.LocalThemeFamily
import com.adong.adchat.ui.theme.asterPaletteFor
import com.adong.adchat.ui.theme.AsterSpring
import com.adong.adchat.ui.theme.LocalAsterMotionEnabled
import com.adong.adchat.ui.theme.LocalThemeDark
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield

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
 * 问候语舞台的独立大号 Clawd 吉祥物（含 7 套像素换装形象 + 配套招牌动作 + 复古像素气泡）。
 *
 * - 右侧平时完全留白，没有任何常驻文字介绍或标签；仅在大 Clawd 开口说话时，弹出复古像素风格对话框（12px 像素点阵字体）；
 * - 轻点（Tap）：演绎当前形象专属招牌动作、弹出像素气泡并换一句开场问候；
 * - 左右横滑大 Clawd：丝滑切换下一套/上一套形象（睡帽 / 墨镜 / 耳机 / 贝雷帽 / 星象巫师帽 / 嫩芽 / 经典星芒）并自动记忆；
 * - 长按或揉头轻抚（Pet）：触发专属顺毛比心；
 * - 动画帧循环严格隔离内部同步与外部唤醒，动作结束后彻底挂起休眠，杜绝主线程空转卡死。
 */
@Composable
internal fun ClawdGreetingMascotStage(
    band: Int,
    roll: Int,
    hasModel: Boolean,
    compact: Boolean,
    modifier: Modifier = Modifier,
    userName: String = "",
    draftTextProvider: () -> String = { "" },
    controller: ClawdGreetingController = rememberClawdGreetingController(),
    onCycleGreeting: () -> Unit = {},
    onSubtitleChanged: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val night = LocalThemeDark.current
    val mode = rememberClawdMode()
    if (!mode.showGreeting) return
    // Static mode still accepts taps to cycle the greeting and swipes to change its look.
    val quiet = mode == ClawdMode.Quiet || !LocalAsterMotionEnabled.current
    val motionEnabled = !quiet
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val d = density.density
    val touchSlopPx = LocalViewConfiguration.current.touchSlop
    val scope = rememberCoroutineScope()

    val latestOnCycleGreeting by rememberUpdatedState(onCycleGreeting)
    val latestOnSubtitleChanged by rememberUpdatedState(onSubtitleChanged)
    val latestDraftProvider by rememberUpdatedState(draftTextProvider)
    val latestMotionEnabled by rememberUpdatedState(motionEnabled)

    val bundle by produceState(ClawdBundleCache.cached, context.applicationContext) {
        value = ClawdBundleCache.load(context.applicationContext)
    }
    val pixelFont by produceState(ClawdPixelFontCache.cached, context.applicationContext, quiet) {
        if (!quiet) value = ClawdPixelFontCache.load(context.applicationContext)
    }
    val rig = bundle?.rig

    val lookStore = remember(context.applicationContext) { ClawdGreetingLookStore(context) }
    val brain = remember(lookStore) {
        ClawdGreetingBrain(
            initialBand = band,
            initialRoll = roll,
            hasModel = hasModel,
            userName = userName,
            initialPinnedLook = lookStore.loadPinnedLook(),
        ).also { it.syncStartClock(SystemClock.elapsedRealtime()) }
    }
    var brainSnapshot by remember { mutableStateOf(brain.state) }
    val wakeChannel = remember { Channel<Unit>(Channel.CONFLATED) }

    /** 纯 UI 快照同步：严禁向 `wakeChannel` 发信号，仅供帧循环内部调用。 */
    fun syncBrainSnapshot() {
        val next = brain.state
        if (next != brainSnapshot) {
            brainSnapshot = next
            latestOnSubtitleChanged(next.subtitle)
        }
    }

    /** 外部事件触发的状态更新：同步快照并唤醒休眠中的渲染协程。 */
    fun notifyBrainChanged() {
        syncBrainSnapshot()
        wakeChannel.trySend(Unit)
    }

    LaunchedEffect(Unit) {
        latestOnSubtitleChanged(brain.state.subtitle)
    }

    // 同步时段 / 问候语槽位 / 模型状态 / 昵称（仅跨时段或模型可用状态切换时重播开场）
    var trackedBand by remember { mutableIntStateOf(band) }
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
        notifyBrainChanged()
    }

    LaunchedEffect(compact, rig, quiet) {
        if (quiet) return@LaunchedEffect
        brain.onComposerFocusChanged(compact, SystemClock.elapsedRealtime(), rig)
        notifyBrainChanged()
    }

    // 通过 snapshotFlow 监听草稿末尾标点，不让 EmptyChat 或 ChatScreen 随打字重组
    ForegroundEffect(rig, quiet) {
        if (quiet) return@ForegroundEffect
        snapshotFlow { latestDraftProvider() }
            .distinctUntilChanged()
            .collect { draft ->
                val prevSeq = brain.state.clipSeq
                brain.onDraftChanged(draft, SystemClock.elapsedRealtime(), rig)
                if (brain.state.clipSeq != prevSeq) notifyBrainChanged()
            }
    }

    DisposableEffect(controller, rig, quiet) {
        if (quiet) return@DisposableEffect onDispose { }
        controller.onGreetingTapped = {
            brain.onGreetingTapped(SystemClock.elapsedRealtime(), rig)
            notifyBrainChanged()
        }
        controller.onStarterSelected = { title ->
            brain.onStarterSelected(title, SystemClock.elapsedRealtime(), rig)
            notifyBrainChanged()
        }
        onDispose {
            controller.onGreetingTapped = null
            controller.onStarterSelected = null
        }
    }

    val touchSquashX = remember { Animatable(1f) }
    val touchSquashY = remember { Animatable(1f) }

    fun triggerBouncePop() {
        if (!latestMotionEnabled) return
        scope.launch {
            touchSquashX.snapTo(0.90f)
            touchSquashY.snapTo(1.11f)
            launch { touchSquashX.animateTo(1f, AsterSpring.jelly()) }
            launch { touchSquashY.animateTo(1f, AsterSpring.jelly()) }
        }
    }

    fun triggerTap() {
        if (quiet) {
            latestOnCycleGreeting()
            return
        }
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        triggerBouncePop()
        val reaction = brain.onTap(SystemClock.elapsedRealtime(), rig)
        notifyBrainChanged()
        if (reaction.cycleGreeting) {
            latestOnCycleGreeting()
        }
    }

    fun triggerPet() {
        if (quiet) return
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        triggerBouncePop()
        brain.onPet(SystemClock.elapsedRealtime(), rig)
        notifyBrainChanged()
    }

    fun triggerCycleLook(step: Int) {
        if (!quiet) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        triggerBouncePop()
        val chosen = brain.cycleLook(SystemClock.elapsedRealtime(), rig, step)
        lookStore.savePinnedLook(chosen)
        notifyBrainChanged()
    }

    // 尺度动画：常规态 5.0dp/格，键盘展开紧凑态 3.5dp/格
    val animatedCellDp by animateFloatAsState(
        targetValue = if (compact) GREETING_CELL_DP_COMPACT else GREETING_CELL_DP_REGULAR,
        animationSpec = AsterSpring.motion(motionEnabled) { AsterSpring.spatial() },
        label = "clawd-greeting-scale",
    )

    val stageWidthDp = (17.5f * animatedCellDp).dp
    val stageHeightDp = (17.6f * animatedCellDp).dp

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 像素角色坐标系保持 LTR，避免 RTL 下左右错位
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(
                modifier = Modifier
                    .width(stageWidthDp)
                    .height(stageHeightDp)
                    .semantics(mergeDescendants = true) {
                        role = Role.Button
                        contentDescription = "Aster 迎宾吉祥物 Clawd"
                        onClick(label = "与 Clawd 互动") {
                            triggerTap()
                            true
                        }
                    }
                    .pointerInput(rig, quiet) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            val downAt = SystemClock.elapsedRealtime()
                            val downPos = down.position
                            var lastPos = downPos
                            var rubTravel = 0f
                            var petTriggered = false
                            var swipeTriggered = false
                            var maxHorizontalDelta = 0f
                            val swipeThresholdPx = 24f * d
                            val rubThresholdPx = 22f * d
                            val holdJob = scope.launch {
                                if (latestMotionEnabled) {
                                    launch { touchSquashX.animateTo(1.07f, AsterSpring.snappy()) }
                                    launch { touchSquashY.animateTo(0.91f, AsterSpring.snappy()) }
                                }
                                delay(PET_HOLD_MS)
                                if (!petTriggered && !swipeTriggered && abs(maxHorizontalDelta) < swipeThresholdPx * 0.6f) {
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
                                    val dxFromStart = change.position.x - downPos.x
                                    val dyFromStart = change.position.y - downPos.y
                                    if (abs(dxFromStart) > abs(maxHorizontalDelta)) {
                                        maxHorizontalDelta = dxFromStart
                                    }
                                    if (!change.pressed) {
                                        change.consume()
                                        val elapsed = SystemClock.elapsedRealtime() - downAt
                                        val dist = (change.position - downPos).getDistance()
                                        if (!petTriggered && !swipeTriggered) {
                                            // 左右横滑直接切换形象装扮
                                            if (abs(dxFromStart) >= swipeThresholdPx && abs(dxFromStart) > abs(dyFromStart) * 1.3f && elapsed < 650L) {
                                                swipeTriggered = true
                                                triggerCycleLook(if (dxFromStart > 0f) 1 else -1)
                                            } else if (dist <= touchSlopPx * 1.6f && elapsed < PET_HOLD_MS) {
                                                triggerTap()
                                            }
                                        }
                                        break
                                    }
                                    val step = (change.position - lastPos).getDistance()
                                    lastPos = change.position
                                    rubTravel += step
                                    if (step > 0.5f) change.consume()
                                    val elapsedNow = SystemClock.elapsedRealtime() - downAt
                                    if (!petTriggered && !swipeTriggered && elapsedNow >= 220L && rubTravel >= rubThresholdPx && abs(dxFromStart) < swipeThresholdPx) {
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
                        onSnapshotSync = ::syncBrainSnapshot,
                        cellDp = animatedCellDp,
                        night = night,
                        motionEnabled = motionEnabled,
                        allowAmbient = !compact && !quiet,
                        touchSquashX = { touchSquashX.value },
                        touchSquashY = { touchSquashY.value },
                    )
                }
            }
        }

        // 右侧平时完全留白；仅在大 Clawd 开口说话时，弹出复古像素风格对话框 + 12px 像素字体
        val whisperText = brainSnapshot.whisper.takeUnless { quiet }
        Box(
            modifier = Modifier
                .weight(1f)
                .padding(bottom = if (compact) 14.dp else 26.dp),
            contentAlignment = Alignment.BottomStart,
        ) {
            androidx.compose.animation.AnimatedVisibility(
                visible = !whisperText.isNullOrBlank(),
                enter = if (motionEnabled) {
                    fadeIn(AsterSpring.editorial()) + scaleIn(
                        animationSpec = AsterSpring.spatial(),
                        initialScale = 0.86f,
                        transformOrigin = TransformOrigin(0f, 0.85f),
                    )
                } else {
                    EnterTransition.None
                },
                exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) else ExitTransition.None,
            ) {
                ClawdPixelSpeechBubble(
                    text = whisperText.orEmpty(),
                    font = pixelFont,
                    night = night,
                    motionEnabled = motionEnabled,
                )
            }
        }
    }
}

/**
 * 复古 RPG 像素风格气泡（12px 像素点阵字体 + 切角阶梯描边 + 像素投影 + 指向 Clawd 的像素尾巴）。
 */
@Composable
private fun ClawdPixelSpeechBubble(
    text: String,
    font: ClawdPixelFont?,
    night: Boolean,
    motionEnabled: Boolean,
) {
    val palette = remember(night) {
        if (night) {
            PixelBubblePalette(
                fillArgb = 0xFF252421.toInt(),
                borderArgb = 0xFF9E9285.toInt(),
                shadowArgb = 0xB8090908.toInt(),
                highlightArgb = 0xFF34322E.toInt(),
                inkArgb = 0xFFF2ECE1.toInt(),
            )
        } else {
            PixelBubblePalette(
                fillArgb = 0xFFFFFDF8.toInt(),
                borderArgb = 0xFF5D4A3F.toInt(),
                shadowArgb = 0x9AD9CFC0.toInt(),
                highlightArgb = 0xFFFFFFFF.toInt(),
                inkArgb = 0xFF2D2621.toInt(),
            )
        }
    }

    BoxWithConstraints(
        modifier = Modifier.semantics(mergeDescendants = true) {
            contentDescription = text
        },
        contentAlignment = Alignment.BottomStart,
    ) {
        val pixelDp = PIXEL_BUBBLE_FONT_SCALE_DP
        val maxTextPx = ((maxWidth.value / pixelDp) - 22f).roundToInt().coerceIn(72, 168)

        AnimatedContent(
            targetState = text,
            transitionSpec = {
                if (motionEnabled) {
                    fadeIn(AsterSpring.editorial()) togetherWith fadeOut(AsterSpring.fadeOutSpec())
                } else {
                    fadeIn(snap()) togetherWith fadeOut(snap())
                }
            },
            label = "clawd-pixel-bubble-text",
        ) { line ->
            val rendered = remember(font, line, maxTextPx, palette) {
                if (font != null && line.isNotBlank()) {
                    renderPixelSpeechBubble(font, line, maxTextPx, palette)
                } else null
            }
            if (rendered != null) {
                val widthDp = (rendered.gridWidth * pixelDp).dp
                val heightDp = (rendered.gridHeight * pixelDp).dp
                Canvas(modifier = Modifier.size(widthDp, heightDp)) {
                    drawImage(
                        image = rendered.bitmap,
                        dstOffset = IntOffset.Zero,
                        dstSize = IntSize(
                            size.width.roundToInt().coerceAtLeast(1),
                            size.height.roundToInt().coerceAtLeast(1),
                        ),
                        filterQuality = FilterQuality.None,
                    )
                }
            } else if (line.isNotBlank()) {
                // 首次启动前 ~2ms 字体还在后台解压时的像素风矩形占位
                Box(
                    modifier = Modifier
                        .background(Color(palette.fillArgb), RectangleShape)
                        .border(1.5.dp, Color(palette.borderArgb), RectangleShape)
                        .padding(horizontal = 9.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = line,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = Color(palette.inkArgb),
                    )
                }
            }
        }
    }
}

private data class SampledGreetingFrame(
    val bigFrame: BigFrame,
    val anchor: CostumeAnchor,
)

@Composable
private fun GreetingClawdCanvas(
    rig: RigData,
    brain: ClawdGreetingBrain,
    snapshot: ClawdGreetingBrain.Snapshot,
    wakeChannel: Channel<Unit>,
    onSnapshotSync: () -> Unit,
    cellDp: Float,
    night: Boolean,
    motionEnabled: Boolean,
    allowAmbient: Boolean,
    touchSquashX: () -> Float,
    touchSquashY: () -> Float,
) {
    val family = LocalThemeFamily.current
    val nightInkArgb = remember(family) { asterPaletteFor(family, dark = true).ink.copy(alpha = 0.88f).toArgb() }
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

    LaunchedEffect(snapshot.stickRollSeq, spriteCache) {
        if (snapshot.stickRollSeq > 0) {
            val i = (snapshot.stickRollSeq * 3) % STICK_COLORS.size
            val j = (i + 2) % STICK_COLORS.size
            spriteCache.rerollSticks(STICK_COLORS[i], STICK_COLORS[j])
        }
    }

    var sampled by remember {
        mutableStateOf(
            SampledGreetingFrame(
                BigFrame.IDLE,
                CostumeAnchor(headX = 0f, headY = 6f, eyeX = 0f, eyeY = 8f, bodyWide = false),
            )
        )
    }
    var phaseSec by remember { mutableFloatStateOf(0f) }
    var signatureProgress by remember { mutableFloatStateOf(-1f) }

    val latestAllowAmbient by rememberUpdatedState(allowAmbient)
    val latestOnSnapshotSync by rememberUpdatedState(onSnapshotSync)

    ForegroundEffect(rig, palArgb, motionEnabled) {
        if (!motionEnabled) {
            sampled = SampledGreetingFrame(
                staticRestFrame(rig, spriteCache, win, symPivot),
                CostumeAnchor(0f, 6f, 0f, 8f, false),
            )
            return@ForegroundEffect
        }
        var lastFrameAtMs = 0L
        var idleEnteredAtMs = -1L
        var lastIdleWakeMs = -1L

        fun renderNow(nowMs: Long): SampledGreetingFrame {
            val st = brain.state
            val clipId = st.clipId
            if (clipId == null) {
                if (idleEnteredAtMs < 0L) idleEnteredAtMs = nowMs
                val idleElapsed = (nowMs - idleEnteredAtMs).coerceAtLeast(0L)
                return SampledGreetingFrame(
                    restFrame(rig, spriteCache, win, symPivot, nowMs, idleElapsed),
                    CostumeAnchor(0f, 6f, 0f, 8f, false),
                )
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
        latestOnSnapshotSync()
        sampled = renderNow(initNow)
        phaseSec = (initNow % 60_000L) / 1_000f
        signatureProgress = brain.state.signatureProgressAt(initNow)

        while (true) {
            // 只在这里清空旧唤醒；绝不在循环体内部向 wakeChannel 投递信号
            wakeChannel.tryReceive()
            val checkNow = SystemClock.elapsedRealtime()
            val brainNextWait = brain.tick(checkNow, rig, latestAllowAmbient)
            latestOnSnapshotSync()
            val st = brain.state
            val sigP = st.signatureProgressAt(checkNow)
            val isPureIdle = st.clipId == null && sigP < 0f

            if (isPureIdle) {
                if (idleEnteredAtMs < 0L) idleEnteredAtMs = checkNow
                val idleElapsed = (checkNow - idleEnteredAtMs).coerceAtLeast(0L)
                sampled = renderNow(checkNow)
                phaseSec = (checkNow % 60_000L) / 1_000f
                signatureProgress = -1f
                val idleBlinkWait = computeIdleWakeDelayMs(checkNow, idleElapsed)
                val sleepMs = minOf(idleBlinkWait, brainNextWait).coerceAtLeast(16L)
                val woke = withTimeoutOrNull(sleepMs) { wakeChannel.receive() } != null
                val afterMs = SystemClock.elapsedRealtime()
                if (woke && afterMs == lastIdleWakeMs) {
                    // 防御性让出帧权：即使极短时间内连续收到外部信号，也绝不阻塞主线程 Looper
                    yield()
                }
                lastIdleWakeMs = afterMs
                continue
            }

            idleEnteredAtMs = -1L
            lastIdleWakeMs = -1L
            withFrameNanos { }
            val nowMs = SystemClock.elapsedRealtime()
            if (nowMs - lastFrameAtMs < GREETING_FRAME_INTERVAL_MS) continue
            lastFrameAtMs = nowMs
            brain.tick(nowMs, rig, latestAllowAmbient)
            latestOnSnapshotSync()
            sampled = renderNow(nowMs)
            phaseSec = (nowMs % 60_000L) / 1_000f
            signatureProgress = brain.state.signatureProgressAt(nowMs)
        }
    }

    val density = LocalDensity.current.density
    val activeLook = snapshot.look
    val glowColor = remember(activeLook, night) {
        glowColorFor(activeLook, night)
    }
    val starColor = AccentInk

    Canvas(Modifier.fillMaxSize()) {
        val current = sampled
        val currentFrame = current.bigFrame
        val scalePx = cellDp * density
        // 把 16×16 的角色原点向右移 0.75 格、向下移 1.0 格，给左侧耳机与头顶高帽留出舒展边距
        val originOffsetX = 0.75f * scalePx
        val originOffsetY = 1.0f * scalePx
        val footPivot = Offset(8f * scalePx, 16f * scalePx)
        val sigMotion = ClawdSignatureMotion(
            look = activeLook,
            progress = if (motionEnabled) signatureProgress else -1f,
            phaseSec = if (motionEnabled) phaseSec else 0f,
        )
        val extraPose = if (motionEnabled) ClawdCostumeArt.extraPoseFor(sigMotion) else ClawdCostumeArt.ExtraPose()

        translate(left = originOffsetX, top = originOffsetY) {
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(glowColor, Color.Transparent),
                    center = Offset(footPivot.x, footPivot.y - 2f * scalePx),
                    radius = 9.5f * scalePx,
                ),
                topLeft = Offset(footPivot.x - 9.5f * scalePx, footPivot.y - 5.5f * scalePx),
                size = Size(19f * scalePx, 7.2f * scalePx),
            )

            val sqX = touchSquashX() * extraPose.sx
            val sqY = touchSquashY() * extraPose.sy
            scale(sqX, sqY, pivot = footPivot) {
                translate(
                    left = footPivot.x + (currentFrame.flexTx + extraPose.txCells) * scalePx,
                    top = footPivot.y + (currentFrame.flexTy + extraPose.tyCells) * scalePx,
                ) {
                    rotate(currentFrame.flexR + extraPose.rotDeg, pivot = Offset.Zero) {
                        scale(currentFrame.flexSx, currentFrame.flexSy, pivot = Offset.Zero) {
                            translate(-footPivot.x, -footPivot.y) {
                                val costumePixels = ClawdCostumeArt.overlayPixels(
                                    look = activeLook,
                                    anchor = current.anchor,
                                    motion = sigMotion,
                                    night = night,
                                )
                                if (currentFrame.clipGround) {
                                    clipRect(-400f * density, -400f * density, 400f * density, 16f * scalePx) {
                                        drawParts(currentFrame, density, cellDp)
                                        drawCostumePixels(costumePixels, scalePx)
                                    }
                                } else {
                                    drawParts(currentFrame, density, cellDp)
                                    drawCostumePixels(costumePixels, scalePx)
                                }
                            }
                        }
                    }
                }
            }

            if (activeLook == ClawdGreetingLook.CLASSIC) {
                val hasOverheadProp = currentFrame.parts.any { it.part == "sym" || it.part == "propA" || it.part == "propB" }
                if (!hasOverheadProp) {
                    val bob = if (motionEnabled) sin(phaseSec * 1.75f) * 0.28f else 0f
                    val alpha = if (motionEnabled) (0.58f + 0.26f * sin(phaseSec * 1.75f)) else 0.72f
                    drawPixelAsterStar(
                        originX = 14.2f * scalePx,
                        originY = (2.4f + bob) * scalePx,
                        pixelSize = (scalePx * 0.52f).coerceAtLeast(2f),
                        color = starColor.copy(alpha = alpha.coerceIn(0.25f, 0.92f)),
                    )
                }
            }
        }
    }
}

private fun glowColorFor(look: ClawdGreetingLook, night: Boolean): Color {
    val alpha = if (night) 0.19f else 0.30f
    return when (look) {
        ClawdGreetingLook.CLASSIC -> if (night) Color(0xFFD97757).copy(alpha = 0.16f) else Color(0xFFF3DDD2).copy(alpha = 0.78f)
        ClawdGreetingLook.NIGHTCAP -> Color(0xFF5372AD).copy(alpha = alpha)
        ClawdGreetingLook.SHADES -> Color(0xFFE09F3E).copy(alpha = alpha)
        ClawdGreetingLook.HEADPHONES -> Color(0xFFE5825E).copy(alpha = alpha)
        ClawdGreetingLook.BERET -> Color(0xFFC85A53).copy(alpha = alpha)
        ClawdGreetingLook.WIZARD -> Color(0xFF5B8FB9).copy(alpha = alpha)
        ClawdGreetingLook.SPROUT -> Color(0xFF66B37C).copy(alpha = alpha)
    }
}

private fun DrawScope.drawCostumePixels(pixels: List<CostumePixel>, scalePx: Float) {
    if (pixels.isEmpty()) return
    for (p in pixels) {
        val left = (p.x * scalePx).roundToInt().toFloat()
        val top = (p.y * scalePx).roundToInt().toFloat()
        val sz = (p.size * scalePx).roundToInt().coerceAtLeast(1).toFloat()
        drawRect(
            color = Color(p.argb),
            topLeft = Offset(left, top),
            size = Size(sz, sz),
        )
    }
}

/** 绘制 5×5 像素风 Aster 小星芒（经典星芒装扮专属徽记）。 */
private fun DrawScope.drawPixelAsterStar(
    originX: Float,
    originY: Float,
    pixelSize: Float,
    color: Color,
) {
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

private fun sampleGreetingClipFrame(
    rig: RigData,
    cache: BigSpriteCache,
    win: RigWindow,
    symPivot: Pair<Double, Double>,
    clipId: String,
    clipStartMs: Long,
    nowMs: Long,
): SampledGreetingFrame {
    val clip = rig.clips[clipId] ?: return SampledGreetingFrame(
        restFrame(rig, cache, win, symPivot, nowMs, IDLE_SETTLE_BREATH_MS),
        CostumeAnchor(0f, 6f, 0f, 8f, false),
    )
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
    val bodyPart = st.parts["body"]
    val eyesPart = st.parts["eyes"]
    val anchor = ClawdCostumeArt.anchorFor(
        bodyFrame = bodyPart?.f,
        bodyDx = bodyPart?.dx ?: 0.0,
        bodyDy = bodyPart?.dy ?: 0.0,
        eyesDx = eyesPart?.dx ?: 0.0,
        eyesDy = eyesPart?.dy ?: 0.0,
        rootDx = st.rootDx,
        rootDy = st.rootDy,
    )
    val frame = BigFrame(
        parts = buildParts(rig, cache, win, symPivot, st, mirror = false),
        flexSx = flex.sx.toFloat(),
        flexSy = flex.sy.toFloat(),
        flexR = flex.r.toFloat(),
        flexTx = flex.tx.toFloat(),
        flexTy = flex.ty.toFloat(),
        clipGround = clip.clipGround,
    )
    return SampledGreetingFrame(frame, anchor)
}

private const val GREETING_CELL_DP_REGULAR = 5.0f
private const val GREETING_CELL_DP_COMPACT = 3.5f
private const val GREETING_FRAME_INTERVAL_MS = 40L
private const val PET_HOLD_MS = 280L
private const val PIXEL_BUBBLE_FONT_SCALE_DP = 1.15f
