package com.adong.adchat.ui.clawd

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Checkroom
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.vector.ImageVector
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
import androidx.compose.ui.semantics.selected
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
import com.adong.adchat.ui.theme.MutedInk
import com.adong.adchat.ui.theme.OnAccentSoft
import com.adong.adchat.ui.theme.Surface as PaperSurface
import com.adong.adchat.ui.theme.SurfaceInset
import com.adong.adchat.ui.theme.appleSpringPressable
import com.adong.adchat.ui.theme.rememberAsterClick
import kotlin.math.abs
import kotlin.math.roundToInt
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
 * 问候语舞台的独立大号 Clawd 吉祥物（含 7 套可换装形象 + 配套招牌动作）。
 *
 * - 支持「随时间自动换装」（清晨嫩芽 / 午后墨镜·贝雷·耳机 / 夜晚睡帽·星象巫师）或用户手动一键换装；
 * - 轻点（Tap）：触发当前形象专属招牌动作并切换开场问候语；
 * - 左右横滑大 Clawd：瞬间丝滑切换下一套/上一套形象；
 * - 长按或左右揉头轻抚（Pet）：顺毛比心；
 * - 右侧小巧「装扮」胶囊：展开一行紧凑衣橱条，随时预览并锁定心仪形象或切回自动换装。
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
    val latestMotionEnabled by rememberUpdatedState(motionEnabled)

    val bundle by produceState(ClawdBundleCache.cached, context.applicationContext) {
        value = ClawdBundleCache.load(context.applicationContext)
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
    var wardrobeOpen by remember { mutableStateOf(false) }
    val wakeChannel = remember { Channel<Unit>(Channel.CONFLATED) }

    fun publishBrainState() {
        val next = brain.state
        if (next != brainSnapshot) {
            brainSnapshot = next
            latestOnSubtitleChanged(next.subtitle)
        }
        wakeChannel.trySend(Unit)
    }

    // 键盘展开进入紧凑态时自动收起衣橱条，保证问候语空间充足
    LaunchedEffect(compact) {
        if (compact && wardrobeOpen) wardrobeOpen = false
    }

    LaunchedEffect(Unit) {
        latestOnSubtitleChanged(brain.state.subtitle)
    }

    // 同步时段 / 问候语槽位 / 模型状态 / 昵称（仅跨时段或模型可用状态切换时重播开场，避免覆盖交互反馈）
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

    fun triggerSelectLook(target: ClawdGreetingLook?) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        triggerBouncePop()
        lookStore.savePinnedLook(target)
        brain.selectLook(target, SystemClock.elapsedRealtime(), rig)
        publishBrainState()
    }

    fun triggerCycleLook(step: Int) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        triggerBouncePop()
        val chosen = brain.cycleLook(SystemClock.elapsedRealtime(), rig, step)
        lookStore.savePinnedLook(chosen)
        publishBrainState()
    }

    // 尺度动画：常规态 5.0dp/格（80dp 宽大号主角，顶部给巫师帽/睡帽留足空间），键盘展开紧凑态 3.5dp/格
    val animatedCellDp by animateFloatAsState(
        targetValue = if (compact) GREETING_CELL_DP_COMPACT else GREETING_CELL_DP_REGULAR,
        animationSpec = AsterSpring.motion(motionEnabled) { AsterSpring.spatial() },
        label = "clawd-greeting-scale",
    )

    // 舞台高度 17.6 格（y=0..16.5，顶部的巫师尖帽/星夜睡帽完整展示不裁切）
    val stageWidthDp = (17.5f * animatedCellDp).dp
    val stageHeightDp = (17.6f * animatedCellDp).dp

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 像素角色坐标系保持 LTR，避免 RTL 下左右错位
            androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Box(
                    modifier = Modifier
                        .width(stageWidthDp)
                        .height(stageHeightDp)
                        .semantics(mergeDescendants = true) {
                            role = Role.Button
                            contentDescription = "Aster 迎宾吉祥物 Clawd · ${brainSnapshot.look.label}"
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
                                var swipeTriggered = false
                                var maxHorizontalDelta = 0f
                                val swipeThresholdPx = 30f * d
                                val rubThresholdPx = 22f * d
                                val holdJob = scope.launch {
                                    if (latestMotionEnabled) {
                                        launch { touchSquashX.animateTo(1.07f, AsterSpring.snappy()) }
                                        launch { touchSquashY.animateTo(0.91f, AsterSpring.snappy()) }
                                    }
                                    kotlinx.coroutines.delay(PET_HOLD_MS)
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
                                                // 快速水平横滑：切换形象装扮
                                                if (abs(dxFromStart) >= swipeThresholdPx && abs(dxFromStart) > abs(dyFromStart) * 1.4f && elapsed < 420L) {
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
                                        // 慢速揉搓（停顿或来回摩擦）触发顺毛，快速单向滑动留给换装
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

            // 右侧区域：上方灵性低语气泡，下方常驻一枚极简换装小胶囊（非紧凑态）
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(bottom = if (compact) 10.dp else 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.Start,
            ) {
                val whisperText = brainSnapshot.whisper
                AnimatedVisibility(
                    visible = !whisperText.isNullOrBlank(),
                    enter = if (motionEnabled) {
                        fadeIn(AsterSpring.editorial()) + scaleIn(AsterSpring.spatial(), initialScale = 0.90f)
                    } else {
                        EnterTransition.None
                    },
                    exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) else ExitTransition.None,
                ) {
                    ClawdWhisperBubble(
                        text = whisperText.orEmpty(),
                        motionEnabled = motionEnabled,
                    )
                }

                if (!compact) {
                    ClawdLookTriggerChip(
                        activeLook = brainSnapshot.look,
                        isAuto = brainSnapshot.pinnedLook == null,
                        expanded = wardrobeOpen,
                        onClick = { wardrobeOpen = !wardrobeOpen },
                    )
                }
            }
        }

        // 可折叠的横向极简衣橱条：一键试穿 7 套形象或切回「随时间自动换装」
        AnimatedVisibility(
            visible = wardrobeOpen && !compact,
            enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
            exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None,
        ) {
            ClawdWardrobeStrip(
                activeLook = brainSnapshot.look,
                pinnedLook = brainSnapshot.pinnedLook,
                onSelect = { target -> triggerSelectLook(target) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ClawdLookTriggerChip(
    activeLook: ClawdGreetingLook,
    isAuto: Boolean,
    expanded: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = rememberAsterClick(onClick),
        interactionSource = interaction,
        shape = RoundedCornerShape(999.dp),
        color = if (expanded) AccentSoft else SurfaceInset.copy(alpha = 0.85f),
        contentColor = if (expanded) OnAccentSoft else MutedInk,
        border = BorderStroke(1.dp, if (expanded) AccentInk.copy(alpha = 0.30f) else Hairline),
        modifier = Modifier
            .appleSpringPressable(pressedScale = 0.95f, enableHaptics = false, interactionSource = interaction)
            .semantics {
                role = Role.Button
                contentDescription = "切换 Clawd 形象，当前${activeLook.label}"
            },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = if (expanded) Icons.Rounded.Checkroom else lookIcon(activeLook),
                contentDescription = null,
                tint = if (expanded) AccentInk else AccentInk.copy(alpha = 0.86f),
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = if (isAuto) "${activeLook.badge} · 自动" else activeLook.badge,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ClawdWardrobeStrip(
    activeLook: ClawdGreetingLook,
    pinnedLook: ClawdGreetingLook?,
    onSelect: (ClawdGreetingLook?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WardrobeChoiceChip(
            label = "随时间",
            icon = Icons.Rounded.Schedule,
            selected = pinnedLook == null,
            onClick = { onSelect(null) },
        )
        ClawdGreetingLook.ALL.forEach { look ->
            WardrobeChoiceChip(
                label = look.badge,
                icon = lookIcon(look),
                selected = pinnedLook == look || (pinnedLook == null && activeLook == look),
                subtleActive = pinnedLook == null && activeLook == look,
                onClick = { onSelect(look) },
            )
        }
    }
}

@Composable
private fun WardrobeChoiceChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    subtleActive: Boolean = false,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val bg = when {
        selected && !subtleActive -> AccentSoft
        subtleActive -> PaperSurface
        else -> SurfaceInset.copy(alpha = 0.72f)
    }
    val fg = when {
        selected && !subtleActive -> OnAccentSoft
        subtleActive -> Ink
        else -> MutedInk
    }
    val border = when {
        selected && !subtleActive -> AccentInk.copy(alpha = 0.36f)
        subtleActive -> AccentInk.copy(alpha = 0.24f)
        else -> Hairline
    }
    Surface(
        onClick = rememberAsterClick(onClick),
        interactionSource = interaction,
        shape = RoundedCornerShape(999.dp),
        color = bg,
        contentColor = fg,
        border = BorderStroke(1.dp, border),
        modifier = Modifier
            .appleSpringPressable(pressedScale = 0.94f, enableHaptics = false, interactionSource = interaction)
            .semantics {
                this.selected = selected && !subtleActive
                role = Role.Button
            },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) AccentInk else MutedInk,
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
            )
        }
    }
}

private fun lookIcon(look: ClawdGreetingLook): ImageVector = when (look) {
    ClawdGreetingLook.CLASSIC -> Icons.Rounded.AutoAwesome
    ClawdGreetingLook.NIGHTCAP -> Icons.Rounded.Bedtime
    ClawdGreetingLook.SHADES -> Icons.Rounded.WbSunny
    ClawdGreetingLook.HEADPHONES -> Icons.Rounded.Headphones
    ClawdGreetingLook.BERET -> Icons.Rounded.Brush
    ClawdGreetingLook.WIZARD -> Icons.Rounded.DarkMode
    ClawdGreetingLook.SPROUT -> Icons.Rounded.Eco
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
    val latestOnBrainUpdated by rememberUpdatedState(onBrainUpdated)

    ForegroundEffect(rig, palArgb, motionEnabled) {
        var lastFrameAtMs = 0L
        var idleEnteredAtMs = -1L

        fun renderNow(nowMs: Long): SampledGreetingFrame {
            val st = brain.state
            val clipId = st.clipId
            if (!motionEnabled && clipId == null) {
                return SampledGreetingFrame(
                    staticRestFrame(rig, spriteCache, win, symPivot),
                    CostumeAnchor(0f, 6f, 0f, 8f, false),
                )
            }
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
        latestOnBrainUpdated()
        sampled = renderNow(initNow)
        phaseSec = (initNow % 60_000L) / 1_000f
        signatureProgress = brain.state.signatureProgressAt(initNow)

        while (true) {
            wakeChannel.tryReceive()
            val checkNow = SystemClock.elapsedRealtime()
            val brainNextWait = brain.tick(checkNow, rig, latestAllowAmbient)
            latestOnBrainUpdated()
            val st = brain.state
            val sigP = st.signatureProgressAt(checkNow)
            val isPureIdle = st.clipId == null && sigP < 0f

            if (!motionEnabled) {
                sampled = SampledGreetingFrame(
                    staticRestFrame(rig, spriteCache, win, symPivot),
                    CostumeAnchor(0f, 6f, 0f, 8f, false),
                )
                signatureProgress = -1f
                withTimeoutOrNull(brainNextWait) { wakeChannel.receive() }
                continue
            }

            if (isPureIdle) {
                if (idleEnteredAtMs < 0L) idleEnteredAtMs = checkNow
                val idleElapsed = (checkNow - idleEnteredAtMs).coerceAtLeast(0L)
                sampled = renderNow(checkNow)
                phaseSec = (checkNow % 60_000L) / 1_000f
                signatureProgress = -1f
                // 耳机/睡帽/嫩芽在进入空闲前 3 秒多保留轻缓微动，之后完全进入 LTPO 眨眼休眠省电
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
            // 脚下随形象呼应的柔和光晕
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

            // 经典星芒装扮：保留标志性 5×5 Aster 像素星芒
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
