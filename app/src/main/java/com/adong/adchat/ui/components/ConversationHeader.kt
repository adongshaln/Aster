package com.adong.adchat.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adong.adchat.ui.theme.*

@Composable
fun ConversationHeader(
    title: String,
    model: String,
    onOpenDrawer: () -> Unit,
    onModelClick: () -> Unit,
    modelUnavailable: Boolean = false,
    oneTurn: Boolean = false,
    needsConnection: Boolean = false,
    actions: @Composable RowScope.() -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().liquidHeader(readContent = true)
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsterIconButton(
            icon = Icons.Rounded.Menu,
            contentDescription = "打开侧栏",
            onClick = onOpenDrawer
        )

        val modelInteraction = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        Surface(
            onClick = rememberAsterClick(onModelClick),
            interactionSource = modelInteraction,
            color = Color.Transparent,
            shape = AsterShape.control,
            modifier = Modifier.weight(1f)
                .testTag("conversation-model-selector")
                .appleSpringPressable(pressedScale = 0.985f, enableHaptics = false, interactionSource = modelInteraction)
        ) {
            Column(Modifier.heightIn(min = 52.dp).padding(start = 5.dp, end = 4.dp), verticalArrangement = Arrangement.Center) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    modifier = Modifier
                        .heightIn(min = 22.dp)
                        .padding(end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (needsConnection) {
                        ConnectionStatus(model, Modifier.weight(1f, fill = false))
                    } else if (!modelUnavailable && model.isNotBlank()) {
                        AsterModelCombineLabel(
                            modelId = model,
                            textColor = if (oneTurn) AccentInk else MutedInk,
                            fontWeight = FontWeight.Medium,
                            lockupHeight = 13.dp,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    } else {
                        Text(
                            text = model.ifBlank { "选择模型" },
                            modifier = Modifier.weight(1f, fill = false),
                            color = if (modelUnavailable) Danger else MutedInk,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(2.dp))
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = if (needsConnection) "连接模型" else "切换模型",
                        modifier = Modifier.size(15.dp),
                        tint = if (modelUnavailable) Danger else MutedInk.copy(alpha = 0.75f)
                    )
                }
            }
        }

        actions()
    }
}

/** Keep the search and new-chat touch targets intact, even with a task indicator or large type. */
@Composable
private fun ConnectionStatus(model: String, modifier: Modifier) {
    val style = MaterialTheme.typography.labelMedium
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val fullWidth = measurer.measure(model, style, maxLines = 1).size.width
    val iconWidth = with(density) { 20.dp.roundToPx() }
    BoxWithConstraints(modifier) {
        val showIcon = constraints.maxWidth >= fullWidth + iconWidth
        val fits = constraints.maxWidth >= fullWidth
        val label = if (!fits && model == "未连接模型") "未连接" else model
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (showIcon) {
                Icon(Icons.Rounded.AddLink, null, Modifier.size(16.dp), tint = AccentInk)
                Spacer(Modifier.width(4.dp))
            }
            Text(label, color = AccentInk, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
