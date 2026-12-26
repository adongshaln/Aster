package com.adong.adchat.ui.rp

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adong.adchat.data.rp.RpMessage
import com.adong.adchat.ui.components.AsterCheckCircle
import com.adong.adchat.ui.components.AsterOptionsSheet
import com.adong.adchat.ui.theme.*
import kotlin.math.abs
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import com.adong.adchat.ui.screens.drawProperNameUnderlines
import com.adong.adchat.data.rp.RpConfig
import com.adong.adchat.data.rp.prompt.RpMacroContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Select existing text only. Regeneration is a separate explicit action. */
internal fun candidateAt(index: Int, count: Int, distance: Float, threshold: Float): Int? {
    if (index !in 0 until count || threshold <= 0f || abs(distance) < threshold) return null
    return (index + if (distance < 0f) 1 else -1).takeIf { it in 0 until count }
}

/**
 * A single live body avoids running a second HTML panel or scripts during the handoff.
 * A vertical scroll, text long-press or cancelled drag never commits a selection.
 */
@Composable
internal fun RpCandidateBody(
    index: Int, count: Int, enabled: Boolean, onChoose: (Int) -> Unit, content: @Composable () -> Unit
) {
    val motion = LocalAsterMotionEnabled.current
    val choose by rememberUpdatedState(onChoose)
    var distance by remember(index, enabled, count) { mutableFloatStateOf(0f) }
    val held by animateFloatAsState(
        if (motion) distance * 0.28f else 0f,
        if (motion && distance == 0f) AsterSpring.snappy() else snap(), label = "rp-swipe-return"
    )
    val previous = remember { intArrayOf(index) }
    val direction = remember(index) { index.compareTo(previous[0]) }
    SideEffect { previous[0] = index }
    val reveal = remember(index) { Animatable(if (motion && direction != 0) 0f else 1f) }
    LaunchedEffect(index, motion) {
        if (motion) reveal.animateTo(1f, AsterSpring.spatial()) else reveal.snapTo(1f)
    }
    val touch = if (enabled && count > 1) Modifier.testTag("rp-candidate-body")
        .pointerInput(index, count) {
            val threshold = minOf(58.dp.toPx(), size.width * 0.18f).coerceAtLeast(1f)
            detectHorizontalDragGestures(
                onDragStart = { distance = 0f },
                onHorizontalDrag = { change, dx ->
                    change.consume()
                    distance = (distance + dx).coerceIn(-threshold * 2, threshold * 2)
                },
                onDragCancel = { distance = 0f },
                onDragEnd = {
                    val target = candidateAt(index, count, distance, threshold)
                    distance = 0f
                    if (target != null) choose(target)
                }
            )
        } else Modifier
    val sizeMotion = if (motion && enabled && count > 1) Modifier.animateContentSize(AsterSpring.spatial()) else Modifier
    Box(Modifier.fillMaxWidth().then(touch).then(sizeMotion).graphicsLayer {
        if (motion) {
            val tilt = (held / 36.dp.toPx() + direction * (1f - reveal.value)).coerceIn(-1f, 1f)
            translationX = held + direction * (1f - reveal.value) * 22.dp.toPx()
            cameraDistance = maxOf(size.height, size.width, 1f) * 3f
            rotationY = -tilt * 5f
            alpha = (0.48f + 0.52f * reveal.value - abs(held) / 160.dp.toPx()).coerceIn(0.35f, 1f)
        }
    }) { key(index) { content() } }
}

@Composable
internal fun RpCandidateCount(
    message: RpMessage, opening: Boolean, onChoose: (Int) -> Unit, macros: RpMacroContext = RpMacroContext()
) {
    var show by remember(message.id) { mutableStateOf(false) }
    val number = message.currentIndex + 1
    val count = message.swipeCount
    val title = if (opening) "选择开场" else "候选回复"
    Text(
        "$number / $count",
        color = AccentInk, style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.testTag("rp-candidate-count").clip(AsterShape.pill)
            .clickable(role = Role.Button, onClickLabel = "查看$title") { show = true }
            .semantics { contentDescription = "$title，第 $number 个，共 $count 个" }
            .padding(horizontal = 11.dp, vertical = 12.dp)
    )
    if (!show) return
    val preview = remember(macros) {
        RpConfig(userPersona = macros.persona).let { config ->
            config.copy(card = config.card.copy(
                name = macros.char, description = macros.description,
                personality = macros.personality, scenario = macros.scenario, characterVersion = macros.charVersion
            ))
        }
    }
    AsterOptionsSheet(title, "只切换已有内容，不会生成新回复。", { show = false }, Icons.Rounded.Layers) {
        val scroll = rememberLazyListState(initialFirstVisibleItemIndex = message.currentIndex)
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp).testTag("rp-candidate-list"),
            state = scroll, verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            itemsIndexed(message.safeSwipes) { index, swipe ->
                val selected = index == message.currentIndex
                val sample by produceState(AnnotatedString("…"), swipe.content, preview, macros.user) {
                    value = withContext(Dispatchers.Default) {
                        val reading = cardReading(swipe.content, preview, macros.user, bodyLimit = 6000)
                        if (reading.text.isBlank()) AnnotatedString("此版本包含格式化内容")
                        else reading.text.subSequence(0, minOf(reading.text.length, 600))
                    }
                }
                Row(
                    Modifier.fillMaxWidth().clip(AsterShape.control)
                        .background(if (selected) AccentSoft else Surface).testTag("rp-choice-$index")
                        .clickable(role = Role.Button) { show = false; if (!selected) onChoose(index) }.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top
                ) {
                    AsterCheckCircle(selected)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(listOf("版本 "+(index + 1), if (selected) "当前" else "", swipe.model,
                            if (swipe.interrupted) "未完成" else "").filter(String::isNotBlank).joinToString(" · "),
                            style = MaterialTheme.typography.labelMedium, color = if (selected) OnAccentSoft else MutedInk)
                        var layout by remember(sample) { mutableStateOf<TextLayoutResult?>(null) }
                        Text(sample, color = if (selected) OnAccentSoft else Ink, maxLines = 5,
                            modifier = Modifier.drawProperNameUnderlines(sample, { layout }, Accent.copy(alpha = 0.6f)),
                            onTextLayout = { layout = it }, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
