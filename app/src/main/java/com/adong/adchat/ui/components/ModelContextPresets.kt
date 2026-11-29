package com.adong.adchat.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.adong.adchat.data.ContextWindowPresets
import com.adong.adchat.data.ModelContextLimits
import com.adong.adchat.ui.theme.*

@Composable
fun ModelContextPresets(profileId: String, model: String, limits: ModelContextLimits?, onSelect: (Int) -> Unit) {
    var expanded by rememberSaveable(profileId, model) { mutableStateOf(false) }
    val motionEnabled = LocalAsterMotionEnabled.current
    val interaction = remember(profileId, model) { MutableInteractionSource() }
    val chevron by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = AsterSpring.motion(motionEnabled) { AsterSpring.jelly() },
        label = "model-context-chevron"
    )
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Surface(
            onClick = rememberAsterClick({ expanded = !expanded }),
            interactionSource = interaction,
            color = Color.Transparent,
            shape = AsterShape.control,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .appleSpringPressable(pressedScale = 0.98f, enableHaptics = false, interactionSource = interaction)
        ) {
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("上下文", color = MutedInk, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.weight(1f))
                Text(
                    limits?.let { ContextWindowPresets.label(it.windowTokens) } ?: "默认",
                    color = AccentInk,
                    style = MaterialTheme.typography.labelLarge
                )
                Icon(
                    Icons.Rounded.ExpandMore,
                    "设置 $model 的上下文",
                    Modifier
                        .padding(start = 4.dp)
                        .size(18.dp)
                        .graphicsLayer { rotationZ = if (motionEnabled) chevron else if (expanded) 180f else 0f },
                    tint = AccentInk
                )
            }
        }
        AnimatedVisibility(
            visible = expanded,
            enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
            exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
        ) {
            Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ContextWindowPresets.values.forEach { (window, label) ->
                        val isSelected = limits?.windowTokens == window
                        AsterPillButton(
                            text = label,
                            selected = isSelected,
                            compact = true,
                            onClick = { onSelect(window) },
                            modifier = Modifier.weight(1f).semantics { selected = isSelected }
                        )
                    }
                }
                Text(
                    "立即保存 · 此 API 下的同名模型共用",
                    color = MutedInk,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(start = 6.dp, bottom = 4.dp)
                )
            }
        }
    }
}
