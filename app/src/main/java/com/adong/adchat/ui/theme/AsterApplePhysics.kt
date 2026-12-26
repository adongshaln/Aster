package com.adong.adchat.ui.theme

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.ViewConfiguration
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidatePlacement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Small controls may overshoot; large surfaces and colors settle more firmly. */
object AsterSpring {
    private val JELLY = spring<Any>(dampingRatio = 0.76f, stiffness = 515f)
    private val SPATIAL = spring<Any>(dampingRatio = 0.91f, stiffness = 400f)
    private val SNAPPY = spring<Any>(dampingRatio = 0.90f, stiffness = 770f)
    private val EDITORIAL = spring<Any>(dampingRatio = 1f, stiffness = 590f)
    private val PRESS = spring<Any>(dampingRatio = 0.94f, stiffness = 1100f)
    private val RELEASE_HORIZONTAL = spring<Any>(dampingRatio = 0.74f, stiffness = 575f)
    private val RELEASE_VERTICAL = spring<Any>(dampingRatio = 0.78f, stiffness = 485f)
    private val SETTLE = spring<Any>(dampingRatio = 0.91f, stiffness = 430f)
    private val FADE_OUT: FiniteAnimationSpec<Float> = tween(durationMillis = 110)

    @Suppress("UNCHECKED_CAST")
    fun <T> jelly(): SpringSpec<T> = JELLY as SpringSpec<T>

    @Suppress("UNCHECKED_CAST")
    fun <T> spatial(): SpringSpec<T> = SPATIAL as SpringSpec<T>

    @Suppress("UNCHECKED_CAST")
    fun <T> snappy(): SpringSpec<T> = SNAPPY as SpringSpec<T>

    @Suppress("UNCHECKED_CAST")
    fun <T> editorial(): SpringSpec<T> = EDITORIAL as SpringSpec<T>

    @Suppress("UNCHECKED_CAST")
    fun <T> press(): SpringSpec<T> = PRESS as SpringSpec<T>

    @Suppress("UNCHECKED_CAST")
    fun <T> releaseHorizontal(): SpringSpec<T> = RELEASE_HORIZONTAL as SpringSpec<T>

    @Suppress("UNCHECKED_CAST")
    fun <T> releaseVertical(): SpringSpec<T> = RELEASE_VERTICAL as SpringSpec<T>

    @Suppress("UNCHECKED_CAST")
    fun <T> settle(): SpringSpec<T> = SETTLE as SpringSpec<T>

    fun <T> gentleBounce(): SpringSpec<T> = jelly()

    /** Critically damped non-overshooting exit fade so leaving layers never linger over entering content. */
    fun fadeOutSpec(): FiniteAnimationSpec<Float> = FADE_OUT

    fun <T> motion(enabled: Boolean, spec: () -> SpringSpec<T>): FiniteAnimationSpec<T> =
        if (enabled) spec() else snap()
}

/** Provided once at the app root; Compose still applies the system duration scale. */
val LocalAsterMotionEnabled = staticCompositionLocalOf { true }

/** Haptics belong to an accepted action, so a cancelled scroll never feels like a click. */
@Composable
fun rememberAsterClick(onClick: () -> Unit, enabled: Boolean = true): () -> Unit {
    val view = LocalView.current
    val latestAction by rememberUpdatedState(onClick)
    val latestEnabled by rememberUpdatedState(enabled)
    return remember(view) {
        {
            if (latestEnabled) {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                latestAction()
            }
        }
    }
}

@Composable
fun rememberAsterMotionEnabled(): Boolean {
    val resolver = LocalContext.current.contentResolver
    val readEnabled = remember(resolver) {
        { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f }
    }
    var enabled by remember(resolver) { mutableStateOf(readEnabled()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                enabled = readEnabled()
            }
        }
        resolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
            false,
            observer
        )
        enabled = readEnabled()
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return enabled
}

/**
 * Compress promptly, then release with different horizontal and vertical response times.
 * Pass a clickable's interaction source to animate its visual child without moving its hit area.
 * The fallback observes gestures without consuming them, so scroll cancellation still wins.
 *
 * Implemented as a [Modifier.Node] with lazily allocated [Animatable] instances so unpressed list
 * rows incur zero animation allocations and zero active graphics layers.
 */
fun Modifier.appleSpringPressable(
    pressedScale: Float = 0.967f,
    enabled: Boolean = true,
    enableHaptics: Boolean = false,
    jellySquish: Boolean = true,
    interactionSource: InteractionSource? = null,
    pressedAlpha: Float = 1f
): Modifier = this then AppleSpringPressableElement(
    pressedScale = pressedScale,
    enabled = enabled,
    enableHaptics = enableHaptics,
    jellySquish = jellySquish,
    interactionSource = interactionSource,
    pressedAlpha = pressedAlpha
)

private data class AppleSpringPressableElement(
    val pressedScale: Float,
    val enabled: Boolean,
    val enableHaptics: Boolean,
    val jellySquish: Boolean,
    val interactionSource: InteractionSource?,
    val pressedAlpha: Float
) : ModifierNodeElement<AppleSpringPressableNode>() {
    override fun create(): AppleSpringPressableNode = AppleSpringPressableNode(
        pressedScale = pressedScale,
        enabled = enabled,
        enableHaptics = enableHaptics,
        jellySquish = jellySquish,
        interactionSource = interactionSource,
        pressedAlpha = pressedAlpha
    )

    override fun update(node: AppleSpringPressableNode) {
        node.updateParams(
            pressedScale = pressedScale,
            enabled = enabled,
            enableHaptics = enableHaptics,
            jellySquish = jellySquish,
            interactionSource = interactionSource,
            pressedAlpha = pressedAlpha
        )
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "appleSpringPressable"
        properties["pressedScale"] = pressedScale
        properties["enabled"] = enabled
        properties["enableHaptics"] = enableHaptics
        properties["jellySquish"] = jellySquish
        properties["interactionSource"] = interactionSource
        properties["pressedAlpha"] = pressedAlpha
    }
}

private class AppleSpringPressableNode(
    var pressedScale: Float,
    var enabled: Boolean,
    var enableHaptics: Boolean,
    var jellySquish: Boolean,
    var interactionSource: InteractionSource?,
    var pressedAlpha: Float
) : Modifier.Node(),
    LayoutModifierNode,
    PointerInputModifierNode,
    CompositionLocalConsumerModifierNode {

    private var scaleXAnim: Animatable<Float, AnimationVector1D>? = null
    private var scaleYAnim: Animatable<Float, AnimationVector1D>? = null
    private var alphaAnim: Animatable<Float, AnimationVector1D>? = null
    private var hasActiveLayer = false

    private var interactionJob: Job? = null
    private var animationJob: Job? = null
    private var revealJob: Job? = null
    private companion object {
        val bounceX = spring(dampingRatio = .65f, stiffness = 790f, visibilityThreshold = .0006f)
        val bounceY = spring(dampingRatio = .56f, stiffness = 655f, visibilityThreshold = .0008f)
    }

    private val activePresses = ArrayList<PressInteraction.Press>(2)
    private var pointerPressed = false
    private var isPressed = false
    private var trackedPointerId: PointerId? = null
    private var cachedMotionEnabled = true

    override fun onAttach() {
        if (enabled && interactionSource != null) {
            startObservingInteractions(interactionSource!!)
        }
    }

    override fun onDetach() {
        interactionJob?.cancel()
        interactionJob = null
        animationJob?.cancel()
        animationJob = null
        revealJob?.cancel()
        revealJob = null
        activePresses.clear()
        pointerPressed = false
        isPressed = false
        trackedPointerId = null
        scaleXAnim = null
        scaleYAnim = null
        alphaAnim = null
        hasActiveLayer = false
    }

    fun updateParams(
        pressedScale: Float,
        enabled: Boolean,
        enableHaptics: Boolean,
        jellySquish: Boolean,
        interactionSource: InteractionSource?,
        pressedAlpha: Float
    ) {
        val sourceChanged = this.interactionSource !== interactionSource
        val enabledChanged = this.enabled != enabled
        val visualChanged = this.pressedScale != pressedScale ||
            this.jellySquish != jellySquish ||
            this.pressedAlpha != pressedAlpha

        this.pressedScale = pressedScale
        this.enabled = enabled
        this.enableHaptics = enableHaptics
        this.jellySquish = jellySquish
        this.interactionSource = interactionSource
        this.pressedAlpha = pressedAlpha

        if (!isAttached) return

        if (sourceChanged || enabledChanged) {
            interactionJob?.cancel()
            interactionJob = null
            cancelPointerTracking(animateRelease = false)
            activePresses.clear()
            if (!enabled) {
                isPressed = false
                animationJob?.cancel()
                animationJob = null
                scaleXAnim = null
                scaleYAnim = null
                alphaAnim = null
                if (hasActiveLayer) {
                    hasActiveLayer = false
                    invalidatePlacement()
                }
            } else {
                if (interactionSource != null) {
                    startObservingInteractions(interactionSource)
                }
                if (isPressed) {
                    isPressed = false
                    animateToCurrentTarget()
                }
            }
        } else if (visualChanged && isPressed) {
            animateToCurrentTarget()
        }
    }

    private fun startObservingInteractions(source: InteractionSource) {
        interactionJob?.cancel()
        interactionJob = coroutineScope.launch {
            source.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> {
                        activePresses.add(interaction)
                        applyPressedState(fromInteractionSource = true)
                    }
                    is PressInteraction.Release -> {
                        activePresses.remove(interaction.press)
                        applyPressedState(fromInteractionSource = true, released = true)
                    }
                    is PressInteraction.Cancel -> {
                        activePresses.remove(interaction.press)
                        applyPressedState(fromInteractionSource = true)
                    }
                }
            }
        }
    }

    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize
    ) {
        if (!enabled || interactionSource != null || pass != PointerEventPass.Main) return
        val tracked = trackedPointerId
        if (tracked == null) {
            val down = pointerEvent.changes.firstOrNull { it.changedToDownIgnoreConsumed() } ?: return
            trackedPointerId = down.id
            revealJob?.cancel()
            revealJob = coroutineScope.launch {
                delay(ViewConfiguration.getTapTimeout().toLong())
                if (isAttached && enabled && interactionSource == null && trackedPointerId == down.id) {
                    pointerPressed = true
                    applyPressedState(fromInteractionSource = false)
                }
            }
        } else {
            val change = pointerEvent.changes.firstOrNull { it.id == tracked }
            val outOfBounds = change != null && (
                change.position.x < 0f ||
                    change.position.y < 0f ||
                    change.position.x > bounds.width ||
                    change.position.y > bounds.height
                )
            if (change == null || !change.pressed || change.isConsumed || outOfBounds) {
                cancelPointerTracking(animateRelease = true)
            }
        }
    }

    override fun onCancelPointerInput() {
        cancelPointerTracking(animateRelease = true)
    }

    private fun cancelPointerTracking(animateRelease: Boolean) {
        revealJob?.cancel()
        revealJob = null
        trackedPointerId = null
        if (pointerPressed) {
            pointerPressed = false
            if (animateRelease) {
                applyPressedState(fromInteractionSource = false)
            }
        }
    }

    private fun applyPressedState(fromInteractionSource: Boolean, released: Boolean = false) {
        if (!isAttached) return
        val nowPressed = enabled && if (interactionSource != null) activePresses.isNotEmpty() else pointerPressed
        if (nowPressed == isPressed) return
        val wasPressed = isPressed
        isPressed = nowPressed
        if (!wasPressed && nowPressed && enableHaptics && fromInteractionSource) {
            currentValueOf(LocalView).performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
        animateToCurrentTarget(released)
    }

    private fun animateToCurrentTarget(released: Boolean = false) {
        if (!isAttached) return
        val motion = currentValueOf(LocalAsterMotionEnabled)
        cachedMotionEnabled = motion
        val activePress = isPressed && enabled && motion

        if (!activePress && scaleXAnim == null && scaleYAnim == null && alphaAnim == null) {
            return
        }
        if (!motion || !enabled) {
            animationJob?.cancel()
            animationJob = null
            scaleXAnim = null
            scaleYAnim = null
            alphaAnim = null
            if (hasActiveLayer) {
                hasActiveLayer = false
                invalidatePlacement()
            }
            return
        }

        val delta = (1f - pressedScale).coerceIn(0f, 0.10f)
        val targetScaleX = if (!activePress) 1f else if (jellySquish) 1f + delta * 0.16f else 1f - delta
        val targetScaleY = if (!activePress) 1f else 1f - delta
        val clampedPressedAlpha = pressedAlpha.coerceIn(0.1f, 1f)
        val needsAlpha = clampedPressedAlpha < 0.999f || alphaAnim != null
        val targetAlpha = if (!activePress) 1f else clampedPressedAlpha

        // Lazily allocate Animatables only once a press actually occurs.
        val sx = scaleXAnim ?: Animatable(1f).also { scaleXAnim = it }
        val sy = scaleYAnim ?: Animatable(1f).also { scaleYAnim = it }
        val al = if (needsAlpha) alphaAnim ?: Animatable(1f).also { alphaAnim = it } else null

        if (!hasActiveLayer) {
            hasActiveLayer = true
            invalidatePlacement()
        }

        // A clickable inside a scrollable can emit both events in one frame. Complete
        // only the missing compression, never play a delayed bump for a cancelled drag.
        val rebound = released && !activePress && jellySquish
        val shortTap = rebound && delta > 0f && sy.value > 1f - delta * .54f
        val sxSpec = if (rebound) bounceX else if (activePress) AsterSpring.press<Float>() else AsterSpring.releaseHorizontal()
        val sySpec = if (rebound) bounceY else if (activePress) AsterSpring.press<Float>() else AsterSpring.releaseVertical()
        val alSpec = if (activePress) AsterSpring.press<Float>() else AsterSpring.editorial()

        animationJob?.cancel()
        animationJob = coroutineScope.launch {
            coroutineScope {
                launch {
                    if (shortTap) sx.animateTo(1f + delta * .15f, tween(44))
                    sx.animateTo(targetScaleX, sxSpec)
                }
                launch {
                    if (shortTap) sy.animateTo(1f - delta * .76f, tween(44))
                    sy.animateTo(targetScaleY, sySpec)
                }
                if (al != null) {
                    launch { al.animateTo(targetAlpha, alSpec) }
                }
            }
            if (!isPressed && isAttached) {
                if (hasActiveLayer) {
                    hasActiveLayer = false
                    invalidatePlacement()
                }
                animationJob = null
            }
        }
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        cachedMotionEnabled = if (isAttached) currentValueOf(LocalAsterMotionEnabled) else true
        return layout(placeable.width, placeable.height) {
            if (!hasActiveLayer || !enabled || !cachedMotionEnabled) {
                placeable.place(0, 0)
            } else {
                placeable.placeWithLayer(0, 0) {
                    val active = enabled && cachedMotionEnabled
                    scaleX = if (active) scaleXAnim?.value ?: 1f else 1f
                    scaleY = if (active) scaleYAnim?.value ?: 1f else 1f
                    alpha = if (active) alphaAnim?.value ?: 1f else 1f
                    transformOrigin = TransformOrigin.Center
                }
            }
        }
    }
}

/** Short, bounded entrance for a small collection; content changes do not restart it. */
fun Modifier.appleStaggeredEntrance(
    index: Int,
    stepDelayMillis: Long = 32L,
    initialOffsetY: Dp = 12.dp
): Modifier = composed {
    val motionEnabled = LocalAsterMotionEnabled.current
    var triggered by remember { mutableStateOf(!motionEnabled) }
    LaunchedEffect(motionEnabled) {
        if (!triggered && motionEnabled) {
            delay((index.coerceAtLeast(0).toLong() * stepDelayMillis.coerceIn(0L, 60L)).coerceAtMost(120L))
        }
        triggered = true
    }
    val initialPx = with(LocalDensity.current) { initialOffsetY.coerceIn(0.dp, 20.dp).toPx() }
    val progress by animateFloatAsState(
        targetValue = if (triggered) 1f else 0f,
        animationSpec = if (motionEnabled) tween(260, easing = AsterEase) else snap(),
        label = "entrance-progress"
    )
    this.graphicsLayer {
        this.alpha = if (motionEnabled) progress else 1f
        this.translationY = if (motionEnabled) (1f - progress) * initialPx else 0f
        this.scaleX = if (motionEnabled) 0.99f + 0.01f * progress else 1f
        this.scaleY = scaleX
        transformOrigin = TransformOrigin(0.5f, 0.85f)
    }
}

/** Compatibility name: decorative artwork now settles once instead of floating forever. */
fun Modifier.claudeBreathingFloat(
    amplitudeDp: Dp = 2.5.dp,
    durationMillis: Int = 2800
): Modifier = composed {
    val motionEnabled = LocalAsterMotionEnabled.current
    var settled by remember { mutableStateOf(!motionEnabled) }
    LaunchedEffect(Unit) { settled = true }
    val amplitudePx = with(LocalDensity.current) { amplitudeDp.coerceIn(0.dp, 6.dp).toPx() }
    val offsetY by animateFloatAsState(
        targetValue = if (settled) 0f else amplitudePx,
        animationSpec = spring(
            dampingRatio = 0.62f,
            stiffness = 900_000f / durationMillis.coerceIn(1800, 3600)
        ),
        label = "artwork-settle"
    )
    this.graphicsLayer { translationY = if (motionEnabled) offsetY else 0f }
}

/** Reserved for work that is actively progressing; static and fully legible with motion off. */
fun Modifier.claudeStreamingPulse(): Modifier = composed {
    if (!LocalAsterMotionEnabled.current) return@composed this
    val infinite = rememberInfiniteTransition(label = "streaming")
    val alpha by infinite.animateFloat(
        initialValue = 0.88f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "streaming-alpha"
    )
    this.graphicsLayer { this.alpha = alpha }
}

@Composable
fun AsterStageDepthContainer(
    isOverlayOpen: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val motionEnabled = LocalAsterMotionEnabled.current
    val targetScale = if (isOverlayOpen && motionEnabled) 0.975f else 1f
    val scale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = AsterSpring.motion(motionEnabled) { AsterSpring.spatial() }, label = "stage-depth"
    )
    val targetCorner = if (isOverlayOpen && motionEnabled) 24.dp else 0.dp
    val corner by animateDpAsState(
        targetValue = targetCorner,
        animationSpec = AsterSpring.motion(motionEnabled) { AsterSpring.spatial() }, label = "stage-corner"
    )
    Box(
        modifier = modifier.fillMaxSize().graphicsLayer {
            scaleX = if (motionEnabled) scale else 1f
            scaleY = if (motionEnabled) scale else 1f
            // Read animated geometry in the layer, not composition: the page underneath a drawer
            // must not recompose for every radius tick.
            val radius = if (motionEnabled) corner.coerceAtLeast(0.dp) else 0.dp
            shape = RoundedCornerShape(radius)
            clip = motionEnabled && radius > 0.dp
        }
    ) { content() }
}
