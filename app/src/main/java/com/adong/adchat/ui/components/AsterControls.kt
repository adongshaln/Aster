package com.adong.adchat.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.adong.adchat.ui.theme.*

/**
 * Unified Aster paper-surface text field:
 * - Warm paper fill (`Surface`) framed by a crisp hairline border (`Hairline` -> `Ink` on focus, `Danger` on error)
 * - Sans-serif `bodyMedium` typography by default so controls never inherit serif `bodyLarge`
 * - Optional animated clear button with full 48dp touch target
 */
@Composable
fun AsterTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    label: String? = null,
    placeholder: String? = null,
    supportingText: String? = null,
    isError: Boolean = false,
    showClearButton: Boolean = false,
    clearContentDescription: String = "清空",
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    shape: Shape = AsterShape.control,
    containerColor: Color = Surface,
    textStyle: TextStyle = MaterialTheme.typography.bodyMedium.copy(color = Ink),
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default
) {
    val motionEnabled = LocalAsterMotionEnabled.current
    val resolvedTrailing: (@Composable () -> Unit)? = when {
        trailingIcon != null -> trailingIcon
        showClearButton -> {
            {
                AnimatedVisibility(
                    visible = value.isNotEmpty() && enabled && !readOnly,
                    enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + scaleIn(AsterSpring.snappy(), initialScale = 0.78f) else EnterTransition.None,
                    exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + scaleOut(AsterSpring.snappy(), targetScale = 0.78f) else ExitTransition.None
                ) {
                    AsterIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = clearContentDescription,
                        onClick = { onValueChange("") },
                        tint = MutedInk
                    )
                }
            }
        }
        else -> null
    }
    val glass = LocalAsterGlass.current
    val fieldColor = if (glass != null && (containerColor == Surface || containerColor == Canvas)) {
        containerColor.copy(alpha = .52f + glass.frost.opacity * .44f)
    } else containerColor
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        readOnly = readOnly,
        textStyle = textStyle,
        label = label?.let { { Text(it, style = MaterialTheme.typography.bodyMedium) } },
        placeholder = placeholder?.let { { Text(it, color = MutedInk, style = MaterialTheme.typography.bodyMedium) } },
        supportingText = supportingText?.let {
            {
                Text(
                    text = it,
                    color = if (isError) Danger else MutedInk,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        },
        isError = isError,
        leadingIcon = leadingIcon,
        trailingIcon = resolvedTrailing,
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        shape = shape,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Ink,
            unfocusedTextColor = Ink,
            disabledTextColor = MutedInk.copy(alpha = 0.55f),
            errorTextColor = Ink,
            focusedContainerColor = fieldColor,
            unfocusedContainerColor = fieldColor,
            disabledContainerColor = SurfaceInset.copy(alpha = 0.6f),
            errorContainerColor = fieldColor,
            cursorColor = Accent,
            errorCursorColor = Danger,
            focusedBorderColor = Ink.copy(alpha = 0.55f),
            unfocusedBorderColor = glass?.stroke ?: Hairline,
            disabledBorderColor = Hairline.copy(alpha = 0.5f),
            errorBorderColor = Danger,
            focusedLabelColor = Ink,
            unfocusedLabelColor = MutedInk,
            errorLabelColor = Danger,
            focusedLeadingIconColor = Ink,
            unfocusedLeadingIconColor = MutedInk,
            focusedTrailingIconColor = Ink,
            unfocusedTrailingIconColor = MutedInk
        )
    )
}

/**
 * Unified Aster progress bar:
 * - Rounded pill geometry (`CircleShape`) with a guaranteed-visible track even on `AccentSoft` cards
 * - Determinate mode smoothly tracks progress via `AsterSpring.editorial()`; indeterminate mode uses
 *   a restrained sliding terracotta capsule that falls back cleanly when reduced motion is enabled.
 */
@Composable
fun AsterProgressBar(
    modifier: Modifier = Modifier,
    progress: Float? = null,
    height: Dp = 5.dp,
    color: Color = Accent,
    trackColor: Color = Ink.copy(alpha = 0.10f)
) {
    val motionEnabled = LocalAsterMotionEnabled.current
    if (progress != null) {
        val clamped = progress.coerceIn(0f, 1f)
        val animated by animateFloatAsState(
            targetValue = clamped,
            animationSpec = if (motionEnabled) AsterSpring.editorial() else snap(),
            label = "aster-progress-value"
        )
        ComposeCanvas(
            modifier = modifier
                .fillMaxWidth()
                .height(height)
                .progressSemantics(clamped)
                .clip(CircleShape)
        ) {
            val radius = CornerRadius(size.height / 2f, size.height / 2f)
            drawRoundRect(color = trackColor, size = size, cornerRadius = radius)
            val fillWidth = (size.width * animated.coerceIn(0f, 1f))
            if (fillWidth > 0.5f) {
                drawRoundRect(
                    color = color,
                    size = Size(fillWidth, size.height),
                    cornerRadius = radius
                )
            }
        }
    } else {
        val phase = if (motionEnabled) {
            val transition = rememberInfiniteTransition(label = "aster-progress-indeterminate")
            val v by transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1350, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "aster-progress-phase"
            )
            v
        } else {
            0.35f
        }
        ComposeCanvas(
            modifier = modifier
                .fillMaxWidth()
                .height(height)
                .progressSemantics()
                .clip(CircleShape)
        ) {
            val radius = CornerRadius(size.height / 2f, size.height / 2f)
            drawRoundRect(color = trackColor, size = size, cornerRadius = radius)
            val segmentFraction = if (motionEnabled) 0.34f else 0.42f
            val segWidth = size.width * segmentFraction
            val travel = size.width + segWidth
            val left = if (motionEnabled) phase * travel - segWidth else (size.width - segWidth) * 0.5f
            val clippedLeft = left.coerceAtLeast(0f)
            val clippedRight = (left + segWidth).coerceAtMost(size.width)
            if (clippedRight > clippedLeft) {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(clippedLeft, 0f),
                    size = Size(clippedRight - clippedLeft, size.height),
                    cornerRadius = radius
                )
            }
        }
    }
}

/**
 * Tactile selection circle pairing warm terracotta fill with a crisp warm-ivory check icon.
 */
@Composable
fun AsterCheckCircle(
    selected: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp
) {
    val motionEnabled = LocalAsterMotionEnabled.current
    val fill by androidx.compose.animation.animateColorAsState(
        targetValue = if (selected) Accent else Hairline.copy(alpha = 0.85f),
        animationSpec = if (motionEnabled) AsterSpring.editorial() else snap(),
        label = "aster-check-fill"
    )
    val checkScale by animateFloatAsState(
        targetValue = if (selected) 1f else 0.4f,
        animationSpec = if (motionEnabled) AsterSpring.jelly() else snap(),
        label = "aster-check-scale"
    )
    val checkAlpha by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = if (motionEnabled) AsterSpring.editorial() else snap(),
        label = "aster-check-alpha"
    )
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(fill),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.Check,
            contentDescription = null,
            tint = AsterIvoryThumb,
            modifier = Modifier
                .size(size * 0.62f)
                .graphicsLayer {
                    scaleX = if (motionEnabled) checkScale else if (selected) 1f else 0f
                    scaleY = if (motionEnabled) checkScale else if (selected) 1f else 0f
                    alpha = if (motionEnabled) checkAlpha else if (selected) 1f else 0f
                }
        )
    }
}
