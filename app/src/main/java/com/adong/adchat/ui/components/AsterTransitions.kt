package com.adong.adchat.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import com.adong.adchat.ui.theme.AsterSpring
import com.adong.adchat.ui.theme.LocalAsterMotionEnabled

/**
 * Keep the outgoing view alive at its original size. Only a change of identity moves
 * the page, never typing, live progress, or new data for a view already on screen.
 */
@Composable
internal fun <T> AsterScene(
    target: T,
    label: String,
    modifier: Modifier = Modifier,
    identity: (T) -> Any? = { it },
    depth: (T) -> Int = { 0 },
    content: @Composable (T) -> Unit
) {
    val motion = LocalAsterMotionEnabled.current
    val sign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val travel = with(LocalDensity.current) { 22.dp.roundToPx() }
    AnimatedContent(
        targetState = target, modifier = modifier, contentKey = identity,
        contentAlignment = Alignment.TopCenter, label = label,
        transitionSpec = {
            val direction = depth(targetState).compareTo(depth(initialState))
            val enter = when {
                !motion -> EnterTransition.None
                direction == 0 -> fadeIn(AsterSpring.editorial()) +
                    slideInVertically(AsterSpring.spatial()) { minOf(it / 5, travel / 2) }
                else -> fadeIn(AsterSpring.editorial()) + slideInHorizontally(AsterSpring.spatial()) { sign * direction * travel }
            }
            val exit = when {
                !motion -> ExitTransition.None
                direction == 0 -> fadeOut(AsterSpring.fadeOutSpec())
                else -> fadeOut(AsterSpring.fadeOutSpec()) +
                    slideOutHorizontally(androidx.compose.animation.core.tween(110)) { -sign * direction * travel / 2 }
            }
            ContentTransform(enter, exit, sizeTransform = null)
        }
    ) { value ->
        // Titles and status labels stay planar. The workspace, prompt editor and backup
        // wizard provide nonzero depth for their secondary screens.
        if (depth(value) != 0) Box(Modifier.pageFold(this, 7.5f), propagateMinConstraints = true) { content(value) }
        else content(value)
    }
}

@Composable
internal fun AsterReveal(
    visible: Boolean, modifier: Modifier = Modifier, label: String = "section",
    content: @Composable AnimatedVisibilityScope.() -> Unit
) {
    val motion = LocalAsterMotionEnabled.current
    AnimatedVisibility(
        visible = visible, modifier = modifier, label = label,
        enter = if (motion) expandVertically(AsterSpring.spatial(), expandFrom = Alignment.Top) +
            fadeIn(AsterSpring.editorial()) else EnterTransition.None,
        exit = if (motion) shrinkVertically(AsterSpring.snappy(), shrinkTowards = Alignment.Top) +
            fadeOut(AsterSpring.fadeOutSpec()) else ExitTransition.None, content = content
    )
}

/** Fade and lift a new transcript once. Never restart a reveal for token or layout changes. */
@Composable
internal fun Modifier.transcriptArrival(identity: Any?): Modifier {
    val motion = LocalAsterMotionEnabled.current
    val previous = remember { arrayOf(identity) }
    var settled by remember(identity) { mutableStateOf(!motion || previous[0] == identity) }
    val progress = remember(identity) { Animatable(if (settled) 1f else 0f) }
    SideEffect { previous[0] = identity }
    LaunchedEffect(identity, motion) {
        if (!settled && motion) progress.animateTo(1f, AsterSpring.editorial())
        settled = true
    }
    return if (!motion || settled) this else graphicsLayer {
        val value = progress.value.coerceIn(0f, 1f)
        alpha = value
        translationY = (1f - value) * 12.dp.toPx()
    }
}
