package com.adong.adchat.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adong.adchat.data.character.ProsePresentation
import com.adong.adchat.ui.screens.StructuredMessageText
import com.adong.adchat.ui.screens.ReadableText
import com.adong.adchat.ui.screens.inlineMarkdown
import com.adong.adchat.ui.theme.*

/** Role-play prose has a native reading surface, independent of document artifact previews. */
@Composable
internal fun ProseContent(
    presentation: ProsePresentation,
    streaming: Boolean,
    onPanelAction: (String) -> Unit = {},
    helper: HelperHost? = null,
    messageId: Int? = null,
    revision: Int = 0,
    /** Stable message identity for card height caching. */
    heightKey: String? = null,
    /** RP card surfaces: scripts only after consent, remote images allowed. */
    allowScripts: Boolean = true,
    remoteMedia: Boolean = false
) {
    val bodyStarted = presentation.blocks.any { it.text.isNotBlank() || it.html != null }
    val thoughtsInitiallyExpanded = streaming && !bodyStarted
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (presentation.thinking.isNotBlank()) {
            ProseSection(
                title = if (presentation.thinkingIncomplete) "思考 · ${if (streaming) "接收中" else "未完整结束"}" else "思考",
                text = presentation.thinking,
                streaming = streaming && presentation.thinkingIncomplete,
                stateKey = "section:thinking",
                note = "动笔前的推敲，最终稿可能和这里不一样",
                initiallyExpanded = thoughtsInitiallyExpanded,
                collapseWhen = bodyStarted,
                featherlight = true
            )
        }
        if (presentation.planning.isNotBlank()) {
            ProseSection(
                title = if (presentation.planningIncomplete) "规划 · ${if (streaming) "接收中" else "未完整结束"}" else "规划",
                text = presentation.planning,
                streaming = streaming && presentation.planningIncomplete,
                stateKey = "section:planning",
                note = "按当前预设的要求，模型先给出的写作安排",
                initiallyExpanded = thoughtsInitiallyExpanded,
                collapseWhen = bodyStarted,
                featherlight = true
            )
        } else if (presentation.showPlanningStatus) Text(
            if (streaming && !bodyStarted) "正在等待回复…"
            else "本次回复没有单独的思考内容。",
            color = MutedInk, style = MaterialTheme.typography.labelSmall
        )
        presentation.blocks.forEachIndexed { index, block ->
            key(index, block.title) {
                val streamingLast = streaming && index == presentation.blocks.lastIndex
                when {
                    block.html != null && streamingLast -> Surface(
                        color = SurfaceInset.copy(alpha = 0.55f),
                        shape = AsterShape.content,
                        border = BorderStroke(0.8.dp, Hairline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AsterLoadingIndicator(size = 16.dp)
                            Text(
                                "界面生成中…",
                                color = MutedInk,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.claudeStreamingPulse()
                            )
                        }
                    }
                    block.html != null -> HtmlArtifactCard(
                        code = block.html,
                        allowScripts = allowScripts,
                        actions = false,
                        panelActions = onPanelAction,
                        adaptiveHeight = true,
                        helper = helper,
                        messageId = messageId,
                        revision = revision,
                        heightKey = heightKey?.let { "$it:$index" },
                        remoteMedia = remoteMedia
                    )
                    block.title != null -> ProseSection(
                        title = block.title,
                        text = block.text,
                        streaming = streamingLast,
                        stateKey = "block:$index:${block.title}"
                    )
                    else -> StructuredMessageText(block.text, streamingLast, false, false)
                }
            }
        }
        if (presentation.skippedScripts.isNotEmpty()) Text(
            "未生效的处理规则：${presentation.skippedScripts.joinToString("、")}",
            color = MutedInk, style = MaterialTheme.typography.labelSmall
        )
    }
}

@Composable
private fun ProseSection(
    title: String,
    text: String,
    streaming: Boolean = false,
    stateKey: Any = title,
    note: String? = null,
    initiallyExpanded: Boolean = false,
    collapseWhen: Boolean = false,
    featherlight: Boolean = false
) {
    var expanded by rememberSaveable(stateKey) { mutableStateOf(initiallyExpanded) }
    val motionEnabled = LocalAsterMotionEnabled.current
    val interaction = remember { MutableInteractionSource() }
    LaunchedEffect(collapseWhen) {
        if (collapseWhen) expanded = false
    }
    if (featherlight) {
        // Unified with ConversationReasoningPanel: frameless trigger + 1.5dp hairline guide bar.
        val chevronRotation by animateFloatAsState(
            targetValue = if (expanded) 90f else 0f,
            animationSpec = AsterSpring.motion(motionEnabled) { AsterSpring.jelly() },
            label = "prose-thought-chevron"
        )
        val guideColor = Hairline
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .clip(AsterShape.icon)
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = rememberAsterClick({ expanded = !expanded })
                    )
                    .appleSpringPressable(pressedScale = 0.96f, enableHaptics = false, interactionSource = interaction)
                    .padding(vertical = 8.dp, horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium, fontSize = 13.sp),
                    color = MutedInk
                )
                Spacer(Modifier.width(3.dp))
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = if (expanded) "收起$title" else "展开$title",
                    modifier = Modifier.size(16.dp).graphicsLayer {
                        rotationZ = if (motionEnabled) chevronRotation else if (expanded) 90f else 0f
                    },
                    tint = MutedInk.copy(alpha = 0.72f)
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                exit = if (motionEnabled) fadeOut(tween(110)) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, start = 4.dp, bottom = 4.dp)
                        .drawBehind {
                            val barW = 1.5.dp.toPx()
                            drawRoundRect(
                                color = guideColor,
                                topLeft = Offset.Zero,
                                size = Size(barW, size.height),
                                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                            )
                        }
                        .padding(start = 13.5.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (note != null) Text(note, color = MutedInk, style = MaterialTheme.typography.labelSmall)
                    ReadableText(
                        inlineMarkdown(text, streaming), MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                        color = MutedInk.copy(alpha = 0.9f), selectable = !streaming
                    )
                }
            }
        }
        return
    }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = AsterSpring.motion(motionEnabled) { AsterSpring.jelly() },
        label = "prose-section-chevron"
    )
    Surface(
        shape = AsterShape.content,
        color = SurfaceInset.copy(alpha = 0.65f),
        border = BorderStroke(0.8.dp, Hairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = rememberAsterClick({ expanded = !expanded })
                    )
                    .appleSpringPressable(pressedScale = 0.985f, enableHaptics = false, interactionSource = interaction)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, Modifier.weight(1f), color = Ink, style = MaterialTheme.typography.labelLarge)
                Icon(
                    Icons.Rounded.ExpandMore,
                    if (expanded) "收起$title" else "展开$title",
                    tint = MutedInk,
                    modifier = Modifier.graphicsLayer {
                        rotationZ = if (motionEnabled) chevronRotation else if (expanded) 180f else 0f
                    }
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = if (motionEnabled) expandVertically(AsterSpring.spatial()) + fadeIn(AsterSpring.editorial()) else EnterTransition.None,
                exit = if (motionEnabled) shrinkVertically(AsterSpring.snappy()) + fadeOut(tween(110)) else ExitTransition.None
            ) {
                Column(
                    Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (note != null) Text(note, color = MutedInk, style = MaterialTheme.typography.labelSmall)
                    ReadableText(inlineMarkdown(text, streaming), MaterialTheme.typography.bodyLarge, Ink, selectable = !streaming)
                }
            }
        }
    }
}
