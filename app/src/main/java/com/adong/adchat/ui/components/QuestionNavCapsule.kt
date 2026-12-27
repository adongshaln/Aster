package com.adong.adchat.ui.components

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.AbsoluteRoundedCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adong.adchat.ui.chat.QuestionNavigationTargets
import com.adong.adchat.ui.theme.Accent
import com.adong.adchat.ui.theme.AsterSpring
import com.adong.adchat.ui.theme.Hairline
import com.adong.adchat.ui.theme.Ink
import com.adong.adchat.ui.theme.LocalAsterGlass
import com.adong.adchat.ui.theme.asterGlass
import com.adong.adchat.ui.theme.LocalAsterMotionEnabled
import com.adong.adchat.ui.theme.MutedInk
import com.adong.adchat.ui.theme.Surface
import com.adong.adchat.ui.theme.appleSpringPressable
import kotlin.math.abs
import kotlin.math.roundToInt

private const val DefaultQuestionNavFraction = 0.62f
private val TopClearance = 14.dp
private val ExpandedInset = 10.dp
private val ExpandedWidth = 42.dp
internal val QuestionNavEndClearance = ExpandedInset + ExpandedWidth + 4.dp
private val ExpandedHeight = 112.dp
private val MinExpandedHeight = 84.dp
private val EarWidth = 18.dp
private val EarHeight = 56.dp
private val ExpandedShape = RoundedCornerShape(21.dp)
private val EarShape = AbsoluteRoundedCornerShape(topLeft = 14.dp, bottomLeft = 14.dp)

internal enum class CapsuleDragAxis { Horizontal, Vertical }

internal fun resolveCapsuleDragAxis(dx: Float, dy: Float, touchSlop: Float): CapsuleDragAxis? = when {
    dx * dx + dy * dy <= touchSlop * touchSlop -> null
    abs(dx) > abs(dy) -> CapsuleDragAxis.Horizontal
    else -> CapsuleDragAxis.Vertical
}

internal fun resolveCapsuleTucked(
    tucked: Boolean,
    distanceXDp: Float,
    velocityXDpPerSecond: Float,
    velocityYDpPerSecond: Float
): Boolean {
    if (tucked) return distanceXDp >= -14f
    val rightFling = distanceXDp > 0f && velocityXDpPerSecond >= 650f &&
        velocityXDpPerSecond > abs(velocityYDpPerSecond)
    return distanceXDp > 22f || rightFling
}

private fun normalizedFraction(fraction: Float): Float =
    if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else DefaultQuestionNavFraction

internal fun resolveCapsuleOffsetY(
    containerHeight: Float,
    capsuleHeight: Float,
    topClearance: Float,
    bottomClearance: Float,
    yFraction: Float
): Float {
    val travel = (containerHeight - topClearance - bottomClearance - capsuleHeight).coerceAtLeast(0f)
    return topClearance + travel * normalizedFraction(yFraction)
}

internal fun resolveCapsuleDragFraction(startFraction: Float, deltaY: Float, travel: Float): Float =
    if (travel > 0f) normalizedFraction(normalizedFraction(startFraction) + deltaY / travel)
    else normalizedFraction(startFraction)

internal fun currentQuestionNumber(questionIndices: List<Int>, anchorItemIndex: Int): Int? =
    if (questionIndices.isEmpty()) null
    else (questionIndices.indexOfLast { it <= anchorItemIndex } + 1).coerceAtLeast(1)

private data class QuestionNavPlacement(
    val yFraction: Float = DefaultQuestionNavFraction,
    val tucked: Boolean = false
)

private class QuestionNavCapsuleStore(context: Context) {
    private val prefs by lazy {
        context.getSharedPreferences("aster_question_nav_capsule", Context.MODE_PRIVATE)
    }

    fun load(): QuestionNavPlacement = runCatching {
        QuestionNavPlacement(
            yFraction = normalizedFraction(prefs.getFloat("yFraction", DefaultQuestionNavFraction)),
            tucked = prefs.getBoolean("tucked", false)
        )
    }.getOrDefault(QuestionNavPlacement())

    fun save(placement: QuestionNavPlacement) {
        prefs.edit()
            .putFloat("yFraction", placement.yFraction)
            .putBoolean("tucked", placement.tucked)
            .apply()
    }
}

@Composable
internal fun QuestionNavCapsule(
    visible: Boolean,
    targets: QuestionNavigationTargets,
    questionNumber: Int?,
    questionCount: Int,
    bottomClearance: Dp,
    onNavigate: (Int) -> Unit,
    modifier: Modifier = Modifier,
    previousDescription: String = "回到上一个提问",
    nextDescription: String = "前往下一个提问",
    tuckDescription: String = "收起提问导航",
    expandDescription: String = "展开提问导航"
) {
    val context = LocalContext.current.applicationContext
    val store = remember(context) { QuestionNavCapsuleStore(context) }
    var placement by remember(store) { mutableStateOf(store.load()) }
    val motionEnabled = LocalAsterMotionEnabled.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current

    BoxWithConstraints(modifier.clipToBounds()) {
        val availableHeight = maxHeight - TopClearance - bottomClearance
        val canExpand = availableHeight >= MinExpandedHeight
        val canFitEar = availableHeight >= EarHeight
        val expandedHeight = availableHeight.coerceIn(MinExpandedHeight, ExpandedHeight)
        val tucked = placement.tucked || !canExpand
        val interactive = visible && canFitEar

        fun updatePlacement(next: QuestionNavPlacement) {
            if (placement != next) {
                placement = next
                store.save(next)
            }
        }

        AnimatedVisibility(
            visible = interactive,
            enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) else EnterTransition.None,
            exit = if (motionEnabled) fadeOut(AsterSpring.editorial()) else ExitTransition.None
        ) {
            if (canFitEar) {
                val travel = with(density) {
                    (availableHeight - if (tucked) EarHeight else expandedHeight).toPx()
                }
                val horizontalTravel = with(density) { (ExpandedInset + ExpandedWidth).toPx() }
                var dragFraction by remember { mutableStateOf<Float?>(null) }
                var dragProgress by remember { mutableStateOf<Float?>(null) }
                val settledProgress by animateFloatAsState(
                    targetValue = dragProgress ?: if (tucked) 1f else 0f,
                    animationSpec = if (dragProgress != null) snap()
                    else AsterSpring.motion(motionEnabled) { AsterSpring.spatial() },
                    label = "question-nav-tuck"
                )
                val dragModifier = if (interactive) Modifier.pointerInput(tucked, canExpand, travel, density) {
                    var startProgress = 0f
                    detectCapsuleDrag(
                        onDrag = { axis, delta ->
                            when (axis) {
                                CapsuleDragAxis.Horizontal -> if (canExpand) {
                                    if (dragProgress == null) startProgress = settledProgress
                                    val distance = delta.x / horizontalTravel
                                    val allowedDirection = if (tucked) distance <= 0f else distance >= 0f
                                    val stretch = distance * if (allowedDirection) 0.8f else 0.24f
                                    dragProgress = (startProgress + stretch).coerceIn(-0.12f, 1.12f)
                                }
                                CapsuleDragAxis.Vertical -> {
                                    dragFraction = resolveCapsuleDragFraction(placement.yFraction, delta.y, travel)
                                }
                            }
                        },
                        onRelease = { axis, delta, velocity ->
                            when (axis) {
                                CapsuleDragAxis.Horizontal -> if (canExpand) {
                                    val next = resolveCapsuleTucked(
                                        tucked, delta.x.toDp().value, velocity.x.toDp().value, velocity.y.toDp().value
                                    )
                                    updatePlacement(placement.copy(tucked = next))
                                }
                                CapsuleDragAxis.Vertical -> {
                                    val fraction = resolveCapsuleDragFraction(placement.yFraction, delta.y, travel)
                                    updatePlacement(placement.copy(yFraction = fraction))
                                }
                            }
                        },
                        onFinish = {
                            dragFraction = null
                            dragProgress = null
                        }
                    )
                } else Modifier

                val fraction = dragFraction ?: placement.yFraction
                val progress = dragProgress ?: settledProgress
                val blend = progress.coerceIn(0f, 1f)
                val layoutHeight = maxHeight
                fun verticalOffset(height: Dp): Int = with(density) {
                    val top = TopClearance.toPx()
                    val bottom = bottomClearance.toPx()
                    val expanded = expandedHeight.toPx()
                    val ear = EarHeight.toPx()
                    val readingHeight = layoutHeight.toPx()
                    val expandedTop = resolveCapsuleOffsetY(readingHeight, expanded, top, bottom, fraction)
                    val earTop = resolveCapsuleOffsetY(readingHeight, ear, top, bottom, fraction)
                    // Align the two shapes around the same center while they cross the edge.
                    val center = (expandedTop + expanded / 2) * (1 - blend) + (earTop + ear / 2) * blend
                    (center - height.toPx() / 2)
                        .coerceIn(top, (readingHeight - bottom - height.toPx()).coerceAtLeast(top))
                        .roundToInt()
                }

                Box(Modifier.fillMaxSize(), contentAlignment = AbsoluteAlignment.TopRight) {
                    if (canExpand && (!tucked || blend < 1f)) {
                        val active = interactive && !tucked
                        Column(
                            modifier = Modifier
                                .absoluteOffset {
                                    IntOffset(
                                        (horizontalTravel * progress - ExpandedInset.toPx()).roundToInt(),
                                        verticalOffset(expandedHeight)
                                    )
                                }
                                .size(ExpandedWidth, expandedHeight)
                                .then(if (active) dragModifier else Modifier)
                                .graphicsLayer { alpha = 1f - blend }
                                .capsulePaper(ExpandedShape, 0.95f, 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            CapsuleButton(
                                icon = Icons.Rounded.KeyboardArrowUp,
                                description = previousDescription,
                                active = active,
                                enabled = targets.previous != null,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    targets.previous?.let {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onNavigate(it)
                                    }
                                }
                            )
                            if (questionNumber != null) {
                                Text(
                                    "$questionNumber/$questionCount",
                                    style = TextStyle(fontSize = 9.5.sp, fontFeatureSettings = "tnum"),
                                    color = MutedInk,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                            CapsuleButton(
                                icon = Icons.Rounded.KeyboardArrowDown,
                                description = nextDescription,
                                active = active,
                                enabled = targets.next != null,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    targets.next?.let {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onNavigate(it)
                                    }
                                }
                            )
                            CapsuleButton(
                                icon = Icons.Rounded.ChevronRight,
                                description = tuckDescription,
                                active = active,
                                modifier = Modifier.height(if (expandedHeight == ExpandedHeight) 22.dp else 18.dp),
                                iconSize = 14.dp,
                                tint = MutedInk,
                                onClick = { updatePlacement(placement.copy(tucked = true)) }
                            )
                        }
                    }
                    if (tucked || blend > 0f) {
                        val active = interactive && tucked
                        Box(
                            modifier = Modifier
                                .absoluteOffset {
                                    IntOffset(
                                        (EarWidth.toPx() * (progress - 1f)).roundToInt(),
                                        verticalOffset(EarHeight)
                                    )
                                }
                                .size(EarWidth, EarHeight)
                                .then(if (active) dragModifier.systemGestureExclusion() else Modifier)
                                .graphicsLayer { alpha = blend }
                                .capsulePaper(EarShape, 0.88f, 2.dp)
                        ) {
                            CapsuleButton(
                                icon = Icons.Rounded.ChevronLeft,
                                description = expandDescription,
                                active = active,
                                enabled = canExpand,
                                modifier = Modifier.fillMaxSize(),
                                iconSize = 14.dp,
                                tint = Accent.copy(alpha = 0.78f),
                                onClick = { updatePlacement(placement.copy(tucked = false)) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Modifier.capsulePaper(shape: Shape, opacity: Float, elevation: Dp): Modifier =
    if (LocalAsterGlass.current != null) asterGlass(shape, interactive = false)
    else shadow(elevation, shape, clip = false)
        .background(Surface.copy(alpha = opacity), shape)
        .border(BorderStroke(0.8.dp, Hairline), shape)

@Composable
private fun CapsuleButton(
    icon: ImageVector,
    description: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    iconSize: Dp = 22.dp,
    tint: Color = Ink
) {
    val interaction = remember { MutableInteractionSource() }
    val action = if (active) Modifier.clickable(
        interactionSource = interaction,
        indication = null,
        enabled = enabled,
        role = Role.Button,
        onClick = onClick
    ) else Modifier
    Box(modifier.fillMaxWidth().then(action), contentAlignment = Alignment.Center) {
        Icon(
            icon,
            contentDescription = description.takeIf { active },
            modifier = Modifier.size(iconSize).appleSpringPressable(
                enabled = active && enabled,
                interactionSource = interaction
            ),
            tint = if (enabled) tint else MutedInk.copy(alpha = 0.28f)
        )
    }
}

private suspend fun PointerInputScope.detectCapsuleDrag(
    onDrag: (CapsuleDragAxis, Offset) -> Unit,
    onRelease: (CapsuleDragAxis, Offset, Offset) -> Unit,
    onFinish: () -> Unit
) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    val velocityTracker = VelocityTracker()
    velocityTracker.addPosition(down.uptimeMillis, Offset.Zero)
    var delta = Offset.Zero
    var axis: CapsuleDragAxis? = null
    try {
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (change.isConsumed) break
            // Accumulate per-event movement so relocating the hit target does not add to the drag.
            delta += change.position - change.previousPosition
            velocityTracker.addPosition(change.uptimeMillis, delta)
            if (axis == null) axis = resolveCapsuleDragAxis(delta.x, delta.y, viewConfiguration.touchSlop)
            val lockedAxis = axis
            if (lockedAxis != null) {
                change.consume()
                if (change.pressed) onDrag(lockedAxis, delta)
                else {
                    val velocity = velocityTracker.calculateVelocity()
                    onRelease(lockedAxis, delta, Offset(velocity.x, velocity.y))
                }
            }
            if (!change.pressed) break
        }
    } finally {
        onFinish()
    }
}
