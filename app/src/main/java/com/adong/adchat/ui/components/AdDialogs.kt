package com.adong.adchat.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.adong.adchat.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal val LocalAdDialogRequestDismiss = compositionLocalOf<((() -> Unit) -> Unit)?> { null }

@Composable
internal fun rememberAdDialogDismissAction(action: () -> Unit): () -> Unit {
    val requestDismiss = LocalAdDialogRequestDismiss.current
    val latestAction by rememberUpdatedState(action)
    return remember(requestDismiss) {
        {
            if (requestDismiss != null) requestDismiss { latestAction() } else latestAction()
        }
    }
}

@Composable
fun AdModalDialog(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = OnAccentSoft,
    iconContainerColor: Color = AccentSoft,
    content: @Composable ColumnScope.() -> Unit,
    actions: @Composable RowScope.() -> Unit,
    dismissOnClickOutside: Boolean = true,
    interceptDismiss: (() -> Boolean)? = null
) {
    val motionEnabled = LocalAsterMotionEnabled.current
    val scope = rememberCoroutineScope()
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val latestInterceptDismiss by rememberUpdatedState(interceptDismiss)
    var visible by remember { mutableStateOf(!motionEnabled) }
    var exiting by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }

    fun requestDismiss(after: () -> Unit = { latestOnDismiss() }, checkIntercept: Boolean = true) {
        if (exiting) return
        if (checkIntercept && latestInterceptDismiss?.invoke() == true) return
        if (!motionEnabled) {
            after()
            return
        }
        exiting = true
        visible = false
        scope.launch {
            delay(145)
            after()
        }
    }

    // Star Island asymmetric spring morph: width leads height slightly on entry, settles cleanly on exit.
    val scaleX by animateFloatAsState(
        targetValue = if (visible) 1f else 0.92f,
        animationSpec = if (!motionEnabled) snap() else if (visible) AsterSpring.releaseHorizontal() else tween(140, easing = AsterEase),
        label = "dialog-scale-x"
    )
    val scaleY by animateFloatAsState(
        targetValue = if (visible) 1f else 0.86f,
        animationSpec = if (!motionEnabled) snap() else if (visible) AsterSpring.releaseVertical() else tween(140, easing = AsterEase),
        label = "dialog-scale-y"
    )
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = if (!motionEnabled) snap() else if (visible) AsterSpring.editorial() else tween(130, easing = AsterEase),
        label = "dialog-alpha"
    )
    val liftPx = with(LocalDensity.current) { 16.dp.toPx() }
    val translationY by animateFloatAsState(
        targetValue = if (visible) 0f else -liftPx,
        animationSpec = if (!motionEnabled) snap() else if (visible) AsterSpring.spatial() else tween(140, easing = AsterEase),
        label = "dialog-lift"
    )

    Dialog(
        onDismissRequest = { requestDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = dismissOnClickOutside
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (dismissOnClickOutside) {
                        Modifier.clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() },
                            onClick = { requestDismiss() }
                        )
                    } else Modifier
                )
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = modifier
                    .fillMaxWidth()
                    .widthIn(max = 460.dp)
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                        onClick = {}
                    )
                    .graphicsLayer {
                        this.alpha = if (motionEnabled) alpha.coerceIn(0f, 1f) else 1f
                        this.scaleX = if (motionEnabled) scaleX else 1f
                        this.scaleY = if (motionEnabled) scaleY else 1f
                        this.translationY = if (motionEnabled) translationY else 0f
                        transformOrigin = TransformOrigin(0.5f, 0.08f)
                    },
                color = Canvas,
                contentColor = Ink,
                border = BorderStroke(1.dp, Hairline),
                shape = RoundedCornerShape(28.dp),
                shadowElevation = 18.dp,
                tonalElevation = 0.dp
            ) {
                CompositionLocalProvider(
                    LocalAdDialogRequestDismiss provides { after ->
                        requestDismiss(after = after, checkIntercept = false)
                    }
                ) {
                    Column(Modifier.padding(20.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (icon != null) {
                                Box(
                                    Modifier
                                        .size(44.dp)
                                        .clip(AsterShape.control)
                                        .background(iconContainerColor),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(icon, null, Modifier.size(21.dp), tint = iconTint)
                                }
                                Spacer(Modifier.width(12.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text(title, style = MaterialTheme.typography.titleLarge)
                                subtitle?.takeIf { it.isNotBlank() }?.let {
                                    Spacer(Modifier.height(2.dp))
                                    Text(it, color = MutedInk, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                            val closeInteraction = remember { MutableInteractionSource() }
                            Surface(
                                onClick = rememberAsterClick({ requestDismiss() }),
                                interactionSource = closeInteraction,
                                color = Surface,
                                contentColor = MutedInk,
                                shape = CircleShape,
                                border = BorderStroke(1.dp, Hairline),
                                modifier = Modifier
                                    .size(48.dp)
                                    .appleSpringPressable(pressedScale = 0.92f, enableHaptics = false, interactionSource = closeInteraction)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Close, "\u5173\u95ed", Modifier.size(18.dp))
                                }
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                            ) {
                                val delegate = this
                                val scrollSafeScope = remember(delegate) {
                                    object : ColumnScope by delegate {
                                        override fun Modifier.weight(weight: Float, fill: Boolean): Modifier = this
                                    }
                                }
                                scrollSafeScope.content()
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            content = actions
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AdConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    dismissLabel: String,
    icon: ImageVector,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false
) {
    val emphasis = if (destructive) Danger else Ink
    val onEmphasis = if (destructive) OnDanger else OnInk
    val soft = if (destructive) DangerSoft else AccentSoft
    val dismissInteraction = remember { MutableInteractionSource() }
    val confirmInteraction = remember { MutableInteractionSource() }
    AdModalDialog(
        title = title,
        subtitle = if (destructive) "\u8bf7\u786e\u8ba4\u540e\u518d\u7ee7\u7eed" else null,
        icon = icon,
        iconTint = if (destructive) OnDangerSoft else OnAccentSoft,
        iconContainerColor = soft,
        onDismiss = onDismiss,
        content = {
            Surface(
                color = Surface,
                shape = AsterShape.card,
                border = BorderStroke(1.dp, Hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    message,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 15.dp),
                    color = MutedInk,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        },
        actions = {
            val animatedDismiss = rememberAdDialogDismissAction(onDismiss)
            val animatedConfirm = rememberAdDialogDismissAction(onConfirm)
            Surface(
                onClick = rememberAsterClick(animatedDismiss),
                interactionSource = dismissInteraction,
                color = Surface,
                contentColor = Ink,
                border = BorderStroke(1.dp, Hairline),
                shape = AsterShape.card,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .appleSpringPressable(pressedScale = 0.96f, enableHaptics = false, interactionSource = dismissInteraction)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(dismissLabel, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
            }
            Surface(
                onClick = rememberAsterClick(animatedConfirm),
                interactionSource = confirmInteraction,
                color = emphasis,
                contentColor = onEmphasis,
                shape = AsterShape.card,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .appleSpringPressable(pressedScale = 0.96f, enableHaptics = false, interactionSource = confirmInteraction)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(confirmLabel, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    )
}

@Composable
fun AdToggleCard(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    dark: Boolean = false,
    warning: Boolean = false
) {
    val motionEnabled = LocalAsterMotionEnabled.current
    val palette = if (dark) asterPaletteFor(LocalThemeFamily.current, dark = true) else LocalAsterPalette.current
    val selectedColor = if (warning) palette.dangerSoft else palette.accentSoft
    val idleColor = palette.surface
    val container by animateColorAsState(
        targetValue = if (checked) selectedColor else idleColor,
        animationSpec = AsterSpring.motion(motionEnabled) { AsterSpring.editorial() },
        label = "toggleContainer"
    )
    val titleColor = if (enabled) palette.ink else palette.ink.copy(alpha = .38f)
    val subtitleColor = when {
        !enabled -> palette.mutedInk.copy(alpha = .38f)
        warning && checked -> palette.danger
        else -> palette.mutedInk
    }
    val borderColor = when {
        checked && enabled && warning -> palette.danger.copy(alpha = .42f)
        checked && enabled -> palette.accent.copy(alpha = .42f)
        else -> palette.hairline
    }
    val interactionSource = remember { MutableInteractionSource() }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .appleSpringPressable(pressedScale = 0.985f, enabled = enabled, enableHaptics = false, interactionSource = interactionSource),
        onClick = rememberAsterClick({ onCheckedChange(!checked) }, enabled),
        enabled = enabled,
        interactionSource = interactionSource,
        color = container,
        contentColor = titleColor,
        border = BorderStroke(1.dp, borderColor),
        shape = AsterShape.card
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, color = titleColor, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(2.dp))
                Text(subtitle, color = subtitleColor, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.width(14.dp))
            AsterSwitch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled
            )
        }
    }
}
