package com.adong.adchat.ui.screens

import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.adong.adchat.ui.components.AsterSegmentedControl
import com.adong.adchat.ui.theme.*
import kotlin.math.roundToInt

@Composable
internal fun GlassSettings() {
    val preference = LocalFrostPreference.current ?: return
    val motion = LocalAsterMotionEnabled.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("玻璃质感", style = MaterialTheme.typography.labelLarge, color = Ink)
        // Own backdrop so moving the loupe samples this miniature, even as the settings list scrolls.
        CompositionLocalProvider(LocalAsterBackdropState provides remember { AsterBackdropState(sample = true) }) {
            BoxWithConstraints(
                Modifier.fillMaxWidth().height(96.dp).clip(AsterShape.content).testTag("glass-preview")
            ) {
                val width = minOf(maxWidth * .36f, 111.dp)
                val travel = with(LocalDensity.current) { ((maxWidth - width) / 2 - 6.dp).toPx().coerceAtLeast(1f) }
                var held by remember { mutableStateOf(false) }
                var shift by remember { mutableFloatStateOf(0f) }
                val drag = rememberDraggableState { shift = (shift + it / travel).coerceIn(-1f, 1f) }
                val stretch by animateFloatAsState(if (motion && held) 1f else 0f,
                    AsterSpring.motion(motion) { AsterSpring.jelly() }, label = "glass-stretch")
                AsterBackdrop()
                Box(Modifier.align(Alignment.Center)
                    .absoluteOffset { IntOffset((shift * travel).roundToInt(), 0) }
                    .width(width).height(58.dp)
                    .graphicsLayer {
                        scaleX = 1f + stretch * .09f
                        scaleY = 1f - stretch * .055f
                    }
                    .asterGlass(AsterShape.pill)
                    .draggable(drag, Orientation.Horizontal, onDragStarted = { held = true }, onDragStopped = { held = false })
                    .testTag("glass-loupe"),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.DragIndicator, "左右拖动预览玻璃", tint = Ink)
                }
            }
        }
        AsterSegmentedControl(GlassFrost.entries.map { it.label }, preference.value.ordinal, {
            preference.select(GlassFrost.entries[it])
        })
        Text(when {
            Build.VERSION.SDK_INT < 31 -> "当前系统使用静态透镜与边缘高光。"
            Build.VERSION.SDK_INT < 33 -> "左右拖动上方透镜，预览背景模糊和高光。"
            else -> "左右拖动上方透镜，观察边缘折射。"
        }, style = MaterialTheme.typography.bodySmall, color = MutedInk)
    }
}
