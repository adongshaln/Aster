package com.adong.adchat.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adong.adchat.R
import com.adong.adchat.data.ModelBrand
import com.adong.adchat.data.ModelCatalogCopy
import com.adong.adchat.data.PeakRateBadgeState
import com.adong.adchat.ui.theme.*

@Composable
fun AsterMark(
    modifier: Modifier = Modifier,
    tint: Color = Accent
) {
    Image(
        painter = painterResource(R.drawable.aster_logo),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        colorFilter = if (tint != Accent) ColorFilter.tint(tint) else null,
        modifier = modifier
    )
}

@Composable
fun AsterArtwork(
    modifier: Modifier = Modifier,
    tint: Color = Accent
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        AsterMark(
            modifier = Modifier.fillMaxSize(),
            tint = tint
        )
    }
}

/** Continuous motion is reserved for active loading. */
@Composable
fun AsterLoadingIndicator(
    modifier: Modifier = Modifier,
    size: Dp,
    tint: Color = Accent
) {
    val motion = if (LocalAsterMotionEnabled.current) {
        val transition = rememberInfiniteTransition(label = "AsterLoading")
        val rotation by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(durationMillis = 6000, easing = LinearEasing)),
            label = "AsterLoadingRotation"
        )
        val breath by transition.animateFloat(
            initialValue = 0.97f,
            targetValue = 1.03f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1600, easing = AsterEase),
                repeatMode = RepeatMode.Reverse
            ),
            label = "AsterLoadingBreath"
        )
        Modifier.graphicsLayer {
            rotationZ = rotation
            scaleX = breath
            scaleY = 1f + (1f - breath) * 0.65f
        }
    } else Modifier
    Image(
        painter = painterResource(R.drawable.aster_logo),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        colorFilter = if (tint != Accent) ColorFilter.tint(tint) else null,
        modifier = modifier
            .progressSemantics()
            .size(size)
            .then(motion)
    )
}

@Composable
fun AsterWordmark(size: Int = 30, color: Color = Ink) {
    Text("Aster", fontFamily = AsterFontFamily, fontSize = size.sp,
        letterSpacing = (-0.4).sp, color = color, fontWeight = FontWeight.Medium)
}

@Composable
fun AsterPageHeader(
    title: String, onOpenDrawer: () -> Unit,
    modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}
) {
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        AsterIconButton(Icons.Rounded.Menu, "打开侧栏", onOpenDrawer)
        Text(title, Modifier.weight(1f).padding(start = 6.dp),
            style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
fun AsterSectionHeading(title: String, detail: String? = null, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        detail?.let { Text(it, color = MutedInk, style = MaterialTheme.typography.labelMedium) }
    }
}

@Composable
fun AsterIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = Ink
) {
    val interactionSource = remember { MutableInteractionSource() }
    IconButton(
        onClick = rememberAsterClick(onClick, enabled),
        modifier = modifier,
        enabled = enabled,
        interactionSource = interactionSource
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.appleSpringPressable(
                pressedScale = 0.96f, enabled = enabled, enableHaptics = false, interactionSource = interactionSource
            ),
            tint = if (enabled) tint else MutedInk.copy(alpha = 0.38f)
        )
    }
}

@Composable
fun AsterPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val motionEnabled = LocalAsterMotionEnabled.current
    val containerColor by animateColorAsState(
        targetValue = if (enabled) Ink else SurfaceInset,
        animationSpec = AsterSpring.motion(motionEnabled) { AsterSpring.editorial() },
        label = "PrimaryBtnColor"
    )
    val elevation by animateDpAsState(
        targetValue = if (enabled) 1.dp else 0.dp,
        animationSpec = AsterSpring.motion(motionEnabled) { AsterSpring.snappy() },
        label = "PrimaryBtnElevation"
    )

    // Click and accessibility bounds stay fixed while the painted button deforms inside them.
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(),
                enabled = enabled,
                role = Role.Button,
                onClick = rememberAsterClick(onClick, enabled)
            ),
        propagateMinConstraints = true
    ) {
        Surface(
            color = containerColor,
            contentColor = if (enabled) OnInk else MutedInk,
            shape = AsterShape.card,
            border = null,
            shadowElevation = elevation.coerceAtLeast(0.dp),
            modifier = Modifier.appleSpringPressable(
                pressedScale = 0.96f, enabled = enabled, enableHaptics = false, interactionSource = interactionSource
            )
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (icon != null) {
                    Icon(icon, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Text(text, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
fun AsterSegmentedControl(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    if (labels.isEmpty()) return
    val selection = selectedIndex.coerceIn(labels.indices)
    val motionEnabled = LocalAsterMotionEnabled.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val transition = updateTransition(selection, label = "segment-selection")
    // Leading and trailing edges respond at different speeds, then reunite at rest.
    val start by transition.animateFloat(
        transitionSpec = {
            if (targetState < initialState) AsterSpring.snappy() else AsterSpring.releaseVertical()
        },
        label = "segment-start"
    ) { it.toFloat() }
    val end by transition.animateFloat(
        transitionSpec = {
            if (targetState > initialState) AsterSpring.snappy() else AsterSpring.releaseVertical()
        },
        label = "segment-end"
    ) { it.toFloat() }
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(SurfaceInset)
            .selectableGroup()
            .padding(4.dp)
    ) {
        val gap = 4.dp
        val itemWidth = ((maxWidth - gap * (labels.size - 1)) / labels.size).coerceAtLeast(1.dp)
        val stridePx = with(LocalDensity.current) { (itemWidth + gap).toPx() }
        val itemWidthPx = with(LocalDensity.current) { itemWidth.toPx() }
        val insetPx = with(LocalDensity.current) { 4.dp.toPx() }
        Box(Modifier.matchParentSize()) {
            Surface(
                color = Surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(0.8.dp, Hairline.copy(alpha = 0.85f)),
                shadowElevation = 2.dp,
                modifier = Modifier
                    .width(itemWidth)
                    .fillMaxHeight()
                    .graphicsLayer {
                        val startPosition = if (motionEnabled) start else selection.toFloat()
                        val endPosition = if (motionEnabled) end else selection.toFloat()
                        val position = ((startPosition + endPosition) * 0.5f)
                            .coerceIn(0f, labels.lastIndex.toFloat())
                        val edgeRoom = minOf(position, labels.lastIndex - position) * stridePx + insetPx
                        val stretch = (1f + (endPosition - startPosition) * stridePx / itemWidthPx)
                            .coerceIn(0.94f, minOf(1.16f, 1f + 2f * edgeRoom / itemWidthPx))
                        translationX = position * stridePx * (if (rtl) -1f else 1f)
                        scaleX = stretch
                        scaleY = 1f - (stretch - 1f) * 0.18f
                        transformOrigin = TransformOrigin.Center
                    }
            ) {}
        }
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            labels.forEachIndexed { index, label ->
                val selected = index == selection
                val interactionSource = remember { MutableInteractionSource() }
                val textColor by animateColorAsState(
                    targetValue = (if (selected) Ink else MutedInk).let {
                        if (enabled) it else it.copy(alpha = 0.45f)
                    },
                    animationSpec = AsterSpring.motion(motionEnabled) { AsterSpring.editorial() },
                    label = "segment-text"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(AsterShape.content)
                        .selectable(
                            selected = selected,
                            enabled = enabled,
                            role = Role.Tab,
                            interactionSource = interactionSource,
                            indication = ripple(),
                            onClick = rememberAsterClick({ onSelect(index) }, enabled && !selected)
                        )
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        modifier = Modifier.appleSpringPressable(
                            pressedScale = 0.95f, enabled = enabled, enableHaptics = false, interactionSource = interactionSource
                        ),
                        color = textColor,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun AsterModelRow(
    label: String,
    model: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Rounded.Tune
) {
    val interactionSource = remember { MutableInteractionSource() }
    val brand = remember(model) { ModelCatalogCopy.brandFor(model) }
    val description = remember(model) { ModelCatalogCopy.descriptionFor(model) }
    val peakRate = remember(model) { ModelCatalogCopy.peakRateBadgeFor(model) }
    Surface(
        onClick = rememberAsterClick(onClick),
        interactionSource = interactionSource,
        color = Surface,
        shape = AsterShape.content,
        border = BorderStroke(0.75.dp, Hairline.copy(alpha = 0.8f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.heightIn(min = 48.dp)
                .appleSpringPressable(pressedScale = 0.975f, enableHaptics = false, interactionSource = interactionSource)
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AsterModelBrandIcon(
                modelId = model,
                fallbackIcon = icon,
                containerSize = 38.dp,
                iconSize = 20.dp
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, color = MutedInk, style = MaterialTheme.typography.labelMedium)
                    if (brand != null) {
                        Text(" · ${brand.displayName}", color = MutedInk, style = MaterialTheme.typography.labelMedium)
                    }
                }
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (model.isBlank()) {
                        Text("选择模型", style = MaterialTheme.typography.titleSmall, color = Ink)
                    } else {
                        Text(model, color = Ink, style = MaterialTheme.typography.titleSmall,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    }
                    if (peakRate != null) {
                        Spacer(Modifier.width(6.dp))
                        AsterPeakRateBadge(state = peakRate)
                    }
                }
                if (!description.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = description,
                        color = MutedInk,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(SurfaceInset.copy(alpha = 0.7f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.UnfoldMore, null, Modifier.size(16.dp), tint = MutedInk)
            }
        }
    }
}

/**
 * Full-color / multi-stop gradient vendor mark rendered directly from `dsh-claude-style`
 * (`packages/assets/src/icons/combine/`), with zero monochrome tint distortion.
 */
@Composable
fun AsterModelBrandIcon(
    modelId: String,
    modifier: Modifier = Modifier,
    modelName: String = "",
    fallbackIcon: ImageVector = Icons.Rounded.Tune,
    containerSize: Dp = 40.dp,
    iconSize: Dp = 22.dp,
    selected: Boolean = false
) {
    val dark = LocalThemeDark.current
    val brand = remember(modelId, modelName) { ModelCatalogCopy.brandFor(modelId, modelName) }
    val containerBg = if (selected) Surface else Canvas
    Box(
        modifier = modifier
            .size(containerSize)
            .clip(RoundedCornerShape(containerSize * 0.32f))
            .background(containerBg),
        contentAlignment = Alignment.Center
    ) {
        if (brand != null) {
            Image(
                painter = painterResource(brand.markRes(dark)),
                contentDescription = brand.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(iconSize)
            )
        } else {
            Icon(
                imageVector = fallbackIcon,
                contentDescription = null,
                modifier = Modifier.size(iconSize * 0.9f),
                tint = if (selected) OnAccentSoft else MutedInk
            )
        }
    }
}

/**
 * Small inline full-color vendor mark without a container box (used in ConversationHeader).
 */
@Composable
fun AsterInlineBrandGlyph(
    modelId: String,
    modifier: Modifier = Modifier,
    size: Dp = 15.dp
) {
    val dark = LocalThemeDark.current
    val brand = remember(modelId) { ModelCatalogCopy.brandFor(modelId) } ?: return
    Image(
        painter = painterResource(brand.markRes(dark)),
        contentDescription = brand.displayName,
        contentScale = ContentScale.Fit,
        modifier = modifier.size(size)
    )
}

/**
 * Authentic `dsh-claude-style` vendor combine lockup label (`packages/client/src/features/model/brand.ts`):
 * replaces the vendor word inside the model name with the official [Mark + Custom Wordmark] lockup artwork,
 * keeping the model's version/tier suffix beside it on the same line.
 */
@Composable
fun AsterModelCombineLabel(
    modelId: String,
    modifier: Modifier = Modifier,
    displayText: String = modelId,
    textColor: Color = Ink,
    fontWeight: FontWeight = FontWeight.Medium,
    lockupHeight: Dp = 16.dp
) {
    val dark = LocalThemeDark.current
    val parts = remember(modelId, displayText) { ModelCatalogCopy.combineLabelParts(modelId, displayText) }
    if (parts == null) {
        Text(
            text = displayText.ifBlank { modelId },
            color = textColor,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = fontWeight,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier
        )
        return
    }
    val brand = parts.brand
    val lockupWidth = lockupHeight * brand.combineAspectRatio
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (parts.head.isNotEmpty()) {
            Text(
                text = parts.head,
                color = textColor,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = fontWeight,
                maxLines = 1
            )
        }
        Image(
            painter = painterResource(brand.combineRes(dark)),
            contentDescription = brand.displayName,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .width(lockupWidth)
                .height(lockupHeight)
        )
        if (parts.tail.isNotEmpty()) {
            Text(
                text = parts.tail,
                color = textColor,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = fontWeight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Live Peak / Off-Peak rate badge ported from `dsh-claude-style` (`features/peakrate/badge.ts`):
 * draws twin peaks for Peak (`2×`) or twin valleys for Off-Peak (`1×`) plus countdown to switch.
 */
@Composable
fun AsterPeakRateBadge(
    state: PeakRateBadgeState,
    modifier: Modifier = Modifier,
    showCountdown: Boolean = true
) {
    val fg = if (state.isPeak) AccentInk else Sage
    val bg = if (state.isPeak) AccentSoft.copy(alpha = 0.78f) else SageSoft.copy(alpha = 0.78f)
    Surface(
        color = bg,
        contentColor = fg,
        shape = CircleShape,
        border = BorderStroke(0.8.dp, fg.copy(alpha = 0.28f)),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            androidx.compose.foundation.Canvas(Modifier.size(11.dp)) {
                val path = androidx.compose.ui.graphics.Path().apply {
                    if (state.isPeak) {
                        // Twin peaks: M1.6 12.4 L5.4 6.2 L8.5 10.3 L10.9 7.0 L14.4 12.4
                        moveTo(size.width * 0.10f, size.height * 0.78f)
                        lineTo(size.width * 0.34f, size.height * 0.39f)
                        lineTo(size.width * 0.53f, size.height * 0.64f)
                        lineTo(size.width * 0.68f, size.height * 0.44f)
                        lineTo(size.width * 0.90f, size.height * 0.78f)
                    } else {
                        // Twin valleys: M1.6 3.6 L5.4 9.8 L8.5 5.7 L10.9 9.0 L14.4 3.6
                        moveTo(size.width * 0.10f, size.height * 0.22f)
                        lineTo(size.width * 0.34f, size.height * 0.61f)
                        lineTo(size.width * 0.53f, size.height * 0.36f)
                        lineTo(size.width * 0.68f, size.height * 0.56f)
                        lineTo(size.width * 0.90f, size.height * 0.22f)
                    }
                }
                drawPath(
                    path = path,
                    color = fg,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = 1.35.dp.toPx(),
                        cap = androidx.compose.ui.graphics.StrokeCap.Round,
                        join = androidx.compose.ui.graphics.StrokeJoin.Round
                    )
                )
            }
            Spacer(Modifier.width(3.5.dp))
            Text(
                text = buildString {
                    append(state.badge)
                    if (showCountdown && state.countdownLabel.isNotBlank()) {
                        append(" · ")
                        append(state.countdownLabel)
                    }
                },
                color = fg,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
fun AsterEmptyState(
    icon: ImageVector,
    title: String,
    description: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .claudeBreathingFloat(amplitudeDp = 3.5.dp, durationMillis = 2800)
                .clip(AsterShape.card)
                .background(AccentSoft.copy(alpha = 0.65f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, Modifier.size(26.dp), tint = OnAccentSoft)
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = Ink,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MutedInk,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * Star Island tactile switch: paper-well track with 1dp hairline border and a spring-driven
 * thumb that squishes horizontally while in flight.
 */
@Composable
fun AsterSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val interactionSource = remember { MutableInteractionSource() }
    val motionEnabled = LocalAsterMotionEnabled.current
    val dark = LocalThemeDark.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val transition = updateTransition(checked, label = "aster-switch")
    val leading by transition.animateFloat(
        transitionSpec = {
            if (!motionEnabled) snap()
            else if (targetState) AsterSpring.snappy() else AsterSpring.releaseHorizontal()
        },
        label = "aster-switch-leading"
    ) { if (it) 1f else 0f }
    val trailing by transition.animateFloat(
        transitionSpec = {
            if (!motionEnabled) snap()
            else if (targetState) AsterSpring.releaseHorizontal() else AsterSpring.snappy()
        },
        label = "aster-switch-trailing"
    ) { if (it) 1f else 0f }

    val colorSpec = AsterSpring.motion<Color>(motionEnabled) { AsterSpring.editorial() }
    val trackColor by animateColorAsState(
        targetValue = when {
            !enabled -> SurfaceInset.copy(alpha = 0.55f)
            checked -> Accent
            else -> SurfaceInset
        },
        animationSpec = colorSpec,
        label = "aster-switch-track"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            !enabled -> Hairline.copy(alpha = 0.5f)
            checked -> Accent
            else -> Hairline
        },
        animationSpec = colorSpec,
        label = "aster-switch-border"
    )
    // Option 1B: warm terracotta track paired with a crisp warm-ivory knob in both light and dark modes.
    val thumbColor by animateColorAsState(
        targetValue = when {
            !enabled -> MutedInk.copy(alpha = 0.42f)
            checked -> AsterIvoryThumb
            dark -> AsterDarkIdleThumb
            else -> Surface
        },
        animationSpec = colorSpec,
        label = "aster-switch-thumb"
    )
    val minOffsetPx = with(LocalDensity.current) { 3.dp.toPx() }
    val travelPx = with(LocalDensity.current) { 18.dp.toPx() }
    Surface(
        onClick = rememberAsterClick({ onCheckedChange(!checked) }, enabled),
        enabled = enabled,
        interactionSource = interactionSource,
        color = trackColor,
        shape = CircleShape,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .width(46.dp)
            .height(28.dp)
            .semantics {
                role = Role.Switch
                toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
            }
            .appleSpringPressable(pressedScale = 0.96f, enabled = enabled, enableHaptics = false, interactionSource = interactionSource)
    ) {
        Box(contentAlignment = Alignment.CenterStart) {
            Box(
                Modifier
                    .size(21.dp)
                    .graphicsLayer {
                        val l = if (motionEnabled) leading else if (checked) 1f else 0f
                        val r = if (motionEnabled) trailing else if (checked) 1f else 0f
                        val centerProgress = ((l + r) * 0.5f).coerceIn(-0.08f, 1.08f)
                        val stretch = (1f + kotlin.math.abs(l - r) * 0.34f).coerceIn(1f, 1.24f)
                        val dir = if (rtl) -1f else 1f
                        translationX = (minOffsetPx + centerProgress * travelPx) * dir
                        scaleX = stretch
                        scaleY = 1f - (stretch - 1f) * 0.28f
                    }
                    .clip(CircleShape)
                    .background(thumbColor)
            )
        }
    }
}

/**
 * Star Island paper-well pill button: replaces bare TextButtons and unstyled chips with a
 * crisp 1dp hairline border, warm paper fill, and asymmetric spring press feedback.
 */
@Composable
fun AsterPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = false,
    destructive: Boolean = false,
    selected: Boolean = false,
    compact: Boolean = false,
    icon: ImageVector? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val motionEnabled = LocalAsterMotionEnabled.current
    val colorSpec = AsterSpring.motion<Color>(motionEnabled) { AsterSpring.editorial() }
    val fill by animateColorAsState(
        targetValue = when {
            primary -> if (enabled) Ink else SurfaceInset
            destructive -> if (enabled) DangerSoft else SurfaceInset.copy(alpha = 0.6f)
            selected -> AccentSoft
            else -> Surface
        },
        animationSpec = colorSpec,
        label = "pill-btn-fill"
    )
    val stroke by animateColorAsState(
        targetValue = when {
            primary -> Color.Transparent
            destructive -> Danger.copy(alpha = if (enabled) 0.35f else 0.15f)
            selected -> Accent.copy(alpha = 0.48f)
            else -> Hairline
        },
        animationSpec = colorSpec,
        label = "pill-btn-stroke"
    )
    val content by animateColorAsState(
        targetValue = when {
            !enabled -> MutedInk.copy(alpha = 0.45f)
            primary -> OnInk
            destructive -> OnDangerSoft
            selected -> OnAccentSoft
            else -> Ink
        },
        animationSpec = colorSpec,
        label = "pill-btn-content"
    )
    val minHeight = 48.dp
    val horizontalPadding = if (compact) 13.dp else 16.dp
    val buttonShape = if (compact) AsterShape.content else AsterShape.card
    Surface(
        onClick = rememberAsterClick(onClick, enabled),
        enabled = enabled,
        interactionSource = interactionSource,
        color = fill,
        contentColor = content,
        shape = buttonShape,
        border = if (primary) null else BorderStroke(1.dp, stroke),
        modifier = modifier
            .heightIn(min = minHeight)
            .semantics { if (selected) this.selected = true }
            .appleSpringPressable(pressedScale = 0.96f, enabled = enabled, enableHaptics = false, interactionSource = interactionSource)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = horizontalPadding, vertical = if (compact) 6.dp else 9.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                Icon(icon, null, Modifier.size(if (compact) 15.dp else 17.dp), tint = content)
                Spacer(Modifier.width(if (compact) 5.dp else 6.dp))
            }
            Text(
                text = text,
                color = content,
                style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                fontWeight = if (primary || selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Quiet paper-note toast/snackbar: warm paper surface framed by a subtle hairline border,
 * soft elevation, and a restrained action pill.
 */
@Composable
fun AsterPaperSnackbar(
    message: String,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
    onDismiss: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val dismissInteraction = remember { MutableInteractionSource() }
    Surface(
        onClick = rememberAsterClick(onDismiss),
        interactionSource = dismissInteraction,
        color = asterGlassSurfaceColor(),
        contentColor = Ink,
        shape = AsterShape.card,
        border = BorderStroke(1.dp, Hairline),
        shadowElevation = 6.dp,
        modifier = modifier
            .fillMaxWidth()
            .appleSpringPressable(pressedScale = 0.98f, enableHaptics = false, interactionSource = dismissInteraction)
            .asterGlass(AsterShape.card, backdrop = false)
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 12.dp, top = 11.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = message,
                modifier = Modifier.weight(1f),
                color = Ink,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            if (actionLabel != null) {
                Spacer(Modifier.width(10.dp))
                AsterPillButton(
                    text = actionLabel,
                    onClick = onAction,
                    selected = true,
                    compact = true
                )
            }
        }
    }
}
