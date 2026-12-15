package com.adong.adchat.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import coil.compose.AsyncImage
import com.adong.adchat.data.ChatImageAttachment
import com.adong.adchat.ui.fittedImageDp
import com.adong.adchat.ui.markdown.stripNameMarks
import com.adong.adchat.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/** One editor stays mounted while its shell opens from a compact capsule. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConversationComposer(
    value: String,
    attachments: List<ChatImageAttachment>,
    loading: Boolean,
    attachmentLoading: Boolean,
    onValueChange: (String) -> Unit,
    onOptionsClick: () -> Unit,
    onRemoveImage: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onFocusChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    placeholder: String = "说说你的想法...",
    testTag: String = "chat",
    configureRequired: Boolean = false,
    suggestion: String? = null,
    onSuggestionClick: () -> Unit = {},
    contextAction: (@Composable () -> Unit)? = null,
    reasoningAction: (@Composable () -> Unit)? = null,
    enterToSend: Boolean = false,
    onSurfaceBounds: (Rect) -> Unit = {},
    returnToGeneration: Boolean = false,
    hasDocuments: Boolean = false,
    aboveInput: (@Composable () -> Unit)? = null,
    onExpandedChange: (Boolean) -> Unit = {}
) {
    val focus = LocalFocusManager.current
    val ownFocusRequester = remember { FocusRequester() }
    val resolvedFocusRequester = focusRequester ?: ownFocusRequester
    val haptics = LocalHapticFeedback.current
    val motionEnabled = LocalAsterMotionEnabled.current
    var isFocused by remember { mutableStateOf(false) }
    var shellHasFocus by remember { mutableStateOf(false) }
    var editorOpen by remember { mutableStateOf(false) }
    var fieldValue by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }

    LaunchedEffect(value) {
        if (value != fieldValue.text) {
            fieldValue = TextFieldValue(value, TextRange(value.length))
        }
    }
    val edit: (TextFieldValue) -> Unit = { next ->
        fieldValue = next
        if (next.text != value) onValueChange(next.text)
    }
    if (editorOpen) {
        ConversationDraftEditor(
            value = fieldValue,
            onValueChange = { if (editorOpen) edit(it) },
            attachments = attachments,
            attachmentLoading = attachmentLoading,
            loading = loading,
            configureRequired = configureRequired,
            onRemoveImage = onRemoveImage,
            onDismiss = { retained ->
                editorOpen = false
                fieldValue = retained
            },
            onSend = { editorOpen = false; onSend() },
            onStop = onStop,
            testTag = testTag,
            enterToSend = enterToSend
        )
    }

    val density = LocalDensity.current
    val ime = WindowInsets.ime
    val imeTarget = WindowInsets.imeAnimationTarget
    val toolbarLiftPx = with(density) { 6.dp.toPx() }
    LaunchedEffect(isFocused) {
        if (!isFocused) return@LaunchedEffect
        var previousBottom = ime.getBottom(density)
        var keyboardOpened = false
        snapshotFlow { ime.getBottom(density) to imeTarget.getBottom(density) }.collect { (bottom, target) ->
            // A slider taking focus can also hide the IME; only dismiss the active text editor here.
            // A sheet's previous keyboard can already be closing when we gain focus.
            // Only treat a subsequent collapse of our own input session as dismissal.
            if (target > 0 && bottom > 0) keyboardOpened = true
            if (isFocused && keyboardOpened && target == 0 && bottom < previousBottom) focus.clearFocus()
            previousBottom = bottom
        }
    }

    // Moving focus from the editor to its slider or toolbar continues the same editing session.
    val expanded = shellHasFocus && !editorOpen
    val currentOnFocusChange by rememberUpdatedState(onFocusChange)
    val currentOnExpandedChange by rememberUpdatedState(onExpandedChange)
    LaunchedEffect(expanded) {
        currentOnFocusChange(expanded)
        currentOnExpandedChange(expanded)
    }
    BackHandler(enabled = expanded && !isFocused) { focus.clearFocus() }
    val opening by animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = if (motionEnabled) AsterSpring.releaseVertical() else snap(),
        label = "composer-opening"
    )
    val progress = if (motionEnabled) opening.coerceIn(0f, 1f) else if (expanded) 1f else 0f
    val shellProgress = if (motionEnabled) opening.coerceIn(-0.035f, 1.06f) else progress
    val keepTools = expanded || progress > 0.001f
    // Derive the staggered toolbar wave directly from the single spring `opening` progress
    // instead of running 3 extra frame-by-frame tween animators on every focus toggle.
    val contextReveal = if (!motionEnabled) progress else if (expanded) {
        ((progress - 0.05f) / 0.85f).coerceIn(0f, 1f)
    } else (progress * 1.35f).coerceIn(0f, 1f)
    val expandReveal = if (!motionEnabled) progress else if (expanded) {
        ((progress - 0.14f) / 0.86f).coerceIn(0f, 1f)
    } else (progress * 1.25f).coerceIn(0f, 1f)
    val reasoningReveal = if (!motionEnabled) progress else if (expanded) {
        ((progress - 0.22f) / 0.78f).coerceIn(0f, 1f)
    } else (progress * 1.15f).coerceIn(0f, 1f)
    val sendSuggestion = suggestion?.takeIf {
        it.isNotBlank() && fieldValue.text.isEmpty() && value.isEmpty() &&
            attachments.isEmpty() && !loading && !attachmentLoading && !configureRequired
    }
    val canSend = !attachmentLoading &&
        (fieldValue.text.isNotBlank() || attachments.isNotEmpty() || hasDocuments || configureRequired || sendSuggestion != null)
    val canTrigger = loading || canSend
    val submit: () -> Unit = {
        if (loading) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            onStop()
        } else if (canSend) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            focus.clearFocus()
            if (sendSuggestion != null) onSuggestionClick() else onSend()
        }
    }
    // Width, rounding, tool placement and height share one reversible animation.
    val fullWidth = if (attachments.isNotEmpty() || hasDocuments) 1f else progress
    val corner = (29f - 6f * fullWidth).dp
    val elevation = (1.5f + progress).dp
    val outline = androidx.compose.ui.graphics.lerp(Hairline, AccentInk.copy(alpha = .34f), progress)
    val sendContainer by animateColorAsState(
        targetValue = when {
            loading -> Ink
            canTrigger -> Ink
            else -> SurfaceInset
        },
        animationSpec = if (motionEnabled) AsterSpring.editorial() else snap(),
        label = "composer-send-color"
    )
    val sendInk = when {
        loading -> OnInk
        canTrigger -> OnInk
        else -> MutedInk.copy(alpha = 0.45f)
    }
    val optionsInteraction = remember { MutableInteractionSource() }
    val sendInteraction = remember { MutableInteractionSource() }
    val expandInteraction = remember { MutableInteractionSource() }
    val inputStyle = MaterialTheme.typography.bodyLarge.copy(color = Ink)
    val lineHeightPx = with(density) { maxOf(24.dp.roundToPx(), inputStyle.lineHeight.toPx().roundToInt()) }

    BoxWithConstraints(
        modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(top = 4.dp, bottom = 10.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        val available = minOf(maxWidth, 680.dp)
        val compactWidth = minOf(available * 0.98f, 600.dp)
        val shellWidth = compactWidth + (available - compactWidth) * fullWidth
        Surface(
            color = LocalAsterGlass.current?.fallbackTint ?: Surface,
            shape = RoundedCornerShape(corner.coerceAtLeast(0.dp)),
            border = BorderStroke(0.6.dp, outline),
            shadowElevation = elevation.coerceAtLeast(0.dp),
            modifier = Modifier
                .width(shellWidth.coerceIn(0.dp, maxWidth))
                .testTag("${testTag}-composer")
                .onFocusChanged { shellHasFocus = it.hasFocus }
                .focusGroup()
                .onGloballyPositioned { onSurfaceBounds(it.boundsInWindow()) }
        ) {
            Column {
                aboveInput?.invoke()
                // Attachments remain reachable when the keyboard is closed and are part of the shell.
                AnimatedVisibility(
                    visible = attachments.isNotEmpty(),
                    enter = if (motionEnabled) fadeIn(AsterSpring.editorial()) + expandVertically(AsterSpring.spatial()) else EnterTransition.None,
                    exit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) + shrinkVertically(AsterSpring.snappy()) else ExitTransition.None
                ) {
                    ConversationAttachmentPreview(attachments, attachmentLoading, onRemoveImage)
                }
                Layout(
                    modifier = Modifier.fillMaxWidth(),
                    content = {
                        BasicTextField(
                            value = fieldValue,
                            onValueChange = { if (!editorOpen) edit(it) },
                            modifier = Modifier
                                .layoutId("field")
                                .testTag("${testTag}-input")
                                .focusRequester(resolvedFocusRequester)
                                .onFocusChanged { isFocused = it.isFocused }
                                .onPreviewKeyEvent { event ->
                                    if (enterToSend &&
                                        event.type == KeyEventType.KeyDown &&
                                        (event.key == Key.Enter || event.key == Key.NumPadEnter) &&
                                        !event.isShiftPressed && !event.isAltPressed && !event.isCtrlPressed
                                    ) {
                                        if (!loading && canSend) submit()
                                        true
                                    } else {
                                        false
                                    }
                                },
                            textStyle = inputStyle,
                            cursorBrush = SolidColor(Accent),
                            maxLines = 5,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Sentences,
                                imeAction = if (enterToSend) ImeAction.Send else ImeAction.Default
                            ),
                            keyboardActions = if (enterToSend) KeyboardActions(onSend = { if (!loading && canSend) submit() }) else KeyboardActions.Default,
                            decorationBox = { innerTextField ->
                                Box(Modifier.fillMaxWidth()) {
                                    val summarizeDraft = !expanded && fieldValue.text.isNotEmpty()
                                    if (fieldValue.text.isEmpty() || summarizeDraft) {
                                        Text(
                                            text = if (summarizeDraft) fieldValue.text.replace('\n', ' ')
                                                else sendSuggestion ?: placeholder,
                                            modifier = if (summarizeDraft) Modifier.clearAndSetSemantics {} else Modifier,
                                            color = if (summarizeDraft) Ink else MutedInk,
                                            style = MaterialTheme.typography.bodyLarge,
                                            maxLines = if (expanded && sendSuggestion != null) 3 else 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    // Keeping the inner field in the same slot preserves selection and IME composition.
                                    Box(Modifier.graphicsLayer { alpha = if (summarizeDraft) 0f else 1f }) {
                                        innerTextField()
                                    }
                                }
                            }
                        )
                        IconButton(
                            onClick = rememberAsterClick({ focus.clearFocus(); onOptionsClick() }, !loading && !attachmentLoading),
                            enabled = !loading && !attachmentLoading,
                            interactionSource = optionsInteraction,
                            modifier = Modifier.layoutId("options").size(48.dp)
                        ) {
                            if (attachmentLoading) AsterLoadingIndicator(size = 18.dp)
                            else Icon(
                                Icons.Rounded.Add, "输入选项",
                                Modifier.size(23.dp).appleSpringPressable(
                                    pressedScale = 0.90f,
                                    enabled = !loading && !attachmentLoading,
                                    enableHaptics = false,
                                    interactionSource = optionsInteraction
                                ),
                                tint = Ink
                            )
                        }
                        IconButton(
                            onClick = submit,
                            enabled = canTrigger,
                            interactionSource = sendInteraction,
                            modifier = Modifier.layoutId("send").size(48.dp)
                        ) {
                            Box(
                                Modifier.size(38.dp)
                                    .appleSpringPressable(
                                        pressedScale = 0.91f, enabled = canTrigger, enableHaptics = false,
                                        interactionSource = sendInteraction
                                    )
                                    .clip(CircleShape).background(sendContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                val sendMode = when {
                                    loading -> "stop"
                                    returnToGeneration -> "return"
                                    configureRequired -> "settings"
                                    else -> "send"
                                }
                                AnimatedContent(
                                    targetState = sendMode,
                                    transitionSpec = {
                                        if (!motionEnabled) {
                                            fadeIn(snap()) togetherWith fadeOut(snap())
                                        } else {
                                            (fadeIn(AsterSpring.editorial()) +
                                                scaleIn(AsterSpring.jelly(), initialScale = 0.72f)) togetherWith
                                                (fadeOut(AsterSpring.fadeOutSpec()) +
                                                    scaleOut(AsterSpring.snappy(), targetScale = 0.72f))
                                        }
                                    },
                                    label = "composer-send-icon"
                                ) { mode ->
                                    val icon = when (mode) {
                                        "stop" -> Icons.Rounded.Stop
                                        "return" -> Icons.Rounded.Forum
                                        "settings" -> Icons.Rounded.Settings
                                        else -> Icons.Rounded.ArrowUpward
                                    }
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = when (mode) {
                                            "stop" -> "停止生成"
                                            "return" -> "回到生成会话"
                                            "settings" -> "选择模型"
                                            else -> if (sendSuggestion != null) "发送建议" else "发送"
                                        },
                                        modifier = Modifier.size(if (mode == "stop") 18.dp else 20.dp),
                                        tint = sendInk
                                    )
                                }
                            }
                        }
                        Box(
                            Modifier.layoutId("context")
                                .graphicsLayer {
                                    alpha = progress * contextReveal
                                    translationY = toolbarLiftPx * (1f - contextReveal)
                                }
                                .then(if (expanded) Modifier else Modifier.clearAndSetSemantics {}),
                            contentAlignment = Alignment.CenterStart
                        ) { if (keepTools) contextAction?.invoke() }
                        Box(
                            Modifier.layoutId("expand").size(48.dp)
                                .graphicsLayer {
                                    alpha = progress * expandReveal
                                    translationY = toolbarLiftPx * (1f - expandReveal)
                                }
                                .then(if (expanded) Modifier else Modifier.clearAndSetSemantics {})
                        ) {
                            if (keepTools) {
                                IconButton(
                                    onClick = rememberAsterClick({
                                        val retained = fieldValue.copy(composition = null)
                                        editorOpen = true
                                        focus.clearFocus()
                                        fieldValue = retained
                                    }, expanded),
                                    enabled = expanded,
                                    interactionSource = expandInteraction,
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    Icon(
                                        Icons.Rounded.OpenInFull, "展开草稿",
                                        Modifier.size(19.dp).appleSpringPressable(
                                            pressedScale = 0.92f, enableHaptics = false, interactionSource = expandInteraction
                                        ),
                                        tint = MutedInk
                                    )
                                }
                            }
                        }
                        Box(
                            Modifier.layoutId("reasoning")
                                .graphicsLayer {
                                    alpha = progress * reasoningReveal
                                    translationY = toolbarLiftPx * (1f - reasoningReveal)
                                }
                                .then(if (expanded) Modifier else Modifier.clearAndSetSemantics {})
                        ) { if (keepTools) reasoningAction?.invoke() }
                    }
                ) { measurables, constraints ->
                    val width = constraints.maxWidth
                    val buttonSize = 48.dp.roundToPx()
                    val collapsedHeight = maxOf(60.dp.roundToPx(), lineHeightPx + 20.dp.roundToPx())
                    fun blend(from: Int, to: Int) = (from + (to - from) * progress).roundToInt()
                    val fieldInset = blend(54.dp.roundToPx(), 18.dp.roundToPx())
                    val fieldTop = blend((collapsedHeight - lineHeightPx) / 2, 14.dp.roundToPx())
                    val field = measurables.first { it.layoutId == "field" }.measure(
                        Constraints(
                            minWidth = (width - 2 * fieldInset).coerceAtLeast(1),
                            maxWidth = (width - 2 * fieldInset).coerceAtLeast(1),
                            minHeight = lineHeightPx,
                            maxHeight = blend(lineHeightPx, maxOf(lineHeightPx, 132.dp.roundToPx()))
                        )
                    )
                    val options = measurables.first { it.layoutId == "options" }
                        .measure(Constraints.fixed(buttonSize, buttonSize))
                    val send = measurables.first { it.layoutId == "send" }
                        .measure(Constraints.fixed(buttonSize, buttonSize))
                    val expand = measurables.first { it.layoutId == "expand" }
                        .measure(Constraints.fixed(buttonSize, buttonSize))
                    val context = measurables.first { it.layoutId == "context" }.measure(
                        Constraints(maxWidth = (width - buttonSize * 3 - 12.dp.roundToPx()).coerceAtLeast(0), maxHeight = buttonSize)
                    )
                    val reasoningWidth = (width - buttonSize * 3 - context.width - 12.dp.roundToPx()).coerceAtLeast(0)
                    val reasoning = measurables.first { it.layoutId == "reasoning" }.measure(
                        Constraints(maxWidth = reasoningWidth, maxHeight = buttonSize)
                    )
                    val toolbarTop = 14.dp.roundToPx() + field.height + 4.dp.roundToPx()
                    val expandedHeight = toolbarTop + buttonSize + 6.dp.roundToPx()
                    // The shell may overshoot slightly; text constraints and control positions do not.
                    val height = constraints.constrainHeight(
                        (collapsedHeight + (expandedHeight - collapsedHeight) * shellProgress).roundToInt()
                            .coerceAtLeast(56.dp.roundToPx())
                    )
                    val buttonTop = blend((collapsedHeight - buttonSize) / 2, toolbarTop)
                    layout(width, height) {
                        field.placeRelative(fieldInset, fieldTop)
                        options.placeRelative(6.dp.roundToPx(), buttonTop)
                        send.placeRelative(width - buttonSize - 6.dp.roundToPx(), buttonTop)
                        if (keepTools) {
                            context.placeRelative(54.dp.roundToPx(), toolbarTop)
                            expand.placeRelative(width - 2 * buttonSize - 6.dp.roundToPx(), toolbarTop)
                            reasoning.placeRelative(54.dp.roundToPx() + context.width,
                                toolbarTop + (buttonSize - reasoning.height) / 2)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Claude App 原生风格极简无框等待指示器：
 * 星标直接呼吸悬浮在画布上，配合果冻弹性脉动，彻底去除冗余卡片边框。
 */
@Composable
fun ConversationThinkingIndicator() {
    val motionEnabled = LocalAsterMotionEnabled.current
    val density = LocalDensity.current
    val liftPx = with(density) { 2.5.dp.toPx() }
    val artworkMotion = if (motionEnabled) {
        val transition = rememberInfiniteTransition(label = "aster-thinking")
        val float by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), repeatMode = RepeatMode.Restart),
            label = "aster-thinking-float"
        )
        val sway by transition.animateFloat(
            initialValue = -12f,
            targetValue = 12f,
            animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), repeatMode = RepeatMode.Reverse),
            label = "aster-thinking-sway"
        )
        val pulseScale by transition.animateFloat(
            initialValue = 0.90f,
            targetValue = 1.08f,
            animationSpec = infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), repeatMode = RepeatMode.Reverse),
            label = "aster-thinking-scale"
        )
        Modifier.graphicsLayer {
            translationY = -liftPx * sin(PI * float).toFloat()
            rotationZ = sway
            scaleX = pulseScale
            scaleY = pulseScale
        }
    } else Modifier

    Row(
        Modifier
            .heightIn(min = 38.dp)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
            AsterArtwork(Modifier.size(22.dp).then(artworkMotion))
        }
        Spacer(Modifier.width(8.dp))
        Text(
            "正在思考…",
            color = MutedInk,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.claudeStreamingPulse()
        )
    }
}

/**
 * Claude App 原生极简无框思考面板 (Featherlight Minimalist Reasoning Panel)：
 * - 零外框、零背景盒、零多余徽章：平时仅是一行轻巧的 `正在思考… ›` 或 `思考过程 ›`；
 * - 箭头紧跟文字右侧，点击时整行产生 Apple 果冻形变，箭头以 `AsterSpring.jelly()` 旋转 90°；
 * - 展开过程采用高粘滞阻尼弹簧 (`AsterSpring.spatial()`)，左侧仅一条 `1.5.dp` 极细暖灰导引线衬托思考文本。
 */
@Composable
fun ConversationReasoningPanel(
    reasoning: String,
    streaming: Boolean,
    modifier: Modifier = Modifier,
    bodyStarted: Boolean = false
) {
    if (reasoning.isBlank()) return
    val context = LocalContext.current
    val motionEnabled = LocalAsterMotionEnabled.current
    val thinkingLive = streaming && !bodyStarted
    val visibleReasoning = remember(reasoning, thinkingLive) { stripNameMarks(reasoning, streaming = thinkingLive) }
    var expanded by rememberSaveable { mutableStateOf(thinkingLive) }
    var wasLive by rememberSaveable { mutableStateOf(false) }
    var copied by remember(reasoning) { mutableStateOf(false) }

    LaunchedEffect(thinkingLive) {
        if (wasLive && !thinkingLive) expanded = false
        wasLive = thinkingLive
    }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1800)
            copied = false
        }
    }

    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = AsterSpring.motion(motionEnabled) { AsterSpring.jelly() },
        label = "ReasoningChevronJelly"
    )
    val interactionSource = remember { MutableInteractionSource() }
    val copyInteraction = remember { MutableInteractionSource() }
    val guideColor = Hairline

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
    ) {
        // 极简无框触发行（对齐 Claude App 原生 "Thought for X seconds ›"），保证 48dp 可触达高度
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .clip(AsterShape.icon)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = rememberAsterClick({ expanded = !expanded })
                    )
                    .appleSpringPressable(pressedScale = 0.96f, enableHaptics = false, interactionSource = interactionSource)
                    .padding(vertical = 8.dp, horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (thinkingLive) "正在思考…" else "已思考 · ${visibleReasoning.length} 字",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.sp
                    ),
                    color = MutedInk,
                    modifier = if (thinkingLive) Modifier.claudeStreamingPulse() else Modifier
                )
                Spacer(Modifier.width(3.dp))
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = if (expanded) "收起思考过程" else "展开思考过程",
                    modifier = Modifier
                        .size(16.dp)
                        .graphicsLayer { rotationZ = if (motionEnabled) chevronRotation else if (expanded) 90f else 0f },
                    tint = MutedInk.copy(alpha = 0.72f)
                )
            }
            if (expanded && !streaming) {
                Spacer(Modifier.weight(1f))
                Surface(
                    onClick = rememberAsterClick({
                        if (safeCopyText(context, "Aster 思考过程", visibleReasoning)) copied = true
                    }),
                    interactionSource = copyInteraction,
                    color = Color.Transparent,
                    contentColor = if (copied) AccentInk else MutedInk.copy(alpha = 0.78f),
                    shape = AsterShape.icon,
                    modifier = Modifier
                        .size(44.dp)
                        .appleSpringPressable(pressedScale = 0.90f, enableHaptics = false, interactionSource = copyInteraction)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                            contentDescription = if (copied) "已复制思考过程" else "复制思考过程",
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
        }

        // 粘滞阻尼展开正文：用 drawBehind 绘制左侧 1.5dp 极细导引线，避免 IntrinsicSize.Min 二次测量开销
        AnimatedVisibility(
            visible = expanded,
            enter = if (motionEnabled) {
                fadeIn(animationSpec = AsterSpring.editorial()) +
                    expandVertically(
                        expandFrom = Alignment.Top,
                        animationSpec = AsterSpring.spatial()
                    )
            } else EnterTransition.None,
            exit = if (motionEnabled) {
                fadeOut(animationSpec = AsterSpring.fadeOutSpec()) +
                    shrinkVertically(
                        shrinkTowards = Alignment.Top,
                        animationSpec = AsterSpring.spatial()
                    )
            } else ExitTransition.None
        ) {
            Box(
                modifier = Modifier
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
                    .padding(start = 13.5.dp)
            ) {
                val reasoningText: @Composable () -> Unit = {
                    Text(
                        text = visibleReasoning,
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedInk.copy(alpha = 0.85f),
                        lineHeight = 20.sp
                    )
                }
                if (!streaming) SelectionContainer { reasoningText() } else reasoningText()
            }
        }
    }
}

@Composable
fun ConversationMessageAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    accent: Boolean = false
) {
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = rememberAsterClick(onClick),
        interactionSource = interaction,
        color = Color.Transparent,
        contentColor = if (accent) AccentInk else MutedInk.copy(alpha = 0.82f),
        shape = AsterShape.icon,
        modifier = Modifier
            .size(48.dp)
            .appleSpringPressable(pressedScale = 0.90f, enableHaptics = false, interactionSource = interaction)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(18.dp))
        }
    }
}

private class AttachmentImageBoundsRef(var rect: Rect? = null)

@Composable
fun ConversationImages(attachments: List<ChatImageAttachment>) {
    var previewed by remember { mutableStateOf<Pair<ChatImageAttachment, Rect?>?>(null) }
    previewed?.let { (attachment, originRect) ->
        AttachmentImageLightbox(
            attachment = attachment,
            originRect = originRect,
            onDismiss = { previewed = null }
        )
    }
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        attachments.forEach { attachment ->
            val boundsRef = remember(attachment.id) { AttachmentImageBoundsRef() }
            val fitted = fittedImageDp(attachment.width, attachment.height, maxWidth = 200f, maxHeight = 200f)
            val frame = if (fitted == null) Modifier.size(116.dp) else Modifier.size(fitted.first.dp, fitted.second.dp)
            Surface(
                color = Surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(0.8.dp, Hairline),
                modifier = Modifier.onGloballyPositioned { boundsRef.rect = it.boundsInWindow() }
            ) {
                AsyncImage(
                    model = attachment.uri,
                    contentDescription = attachment.name,
                    contentScale = ContentScale.Fit,
                    modifier = frame
                        .clip(RoundedCornerShape(15.dp))
                        .clickable(onClick = rememberAsterClick({ previewed = attachment to boundsRef.rect }))
                )
            }
        }
    }
}

@Composable
private fun AttachmentImageLightbox(
    attachment: ChatImageAttachment,
    originRect: Rect?,
    onDismiss: () -> Unit
) {
    val motionEnabled = LocalAsterMotionEnabled.current
    val scope = rememberCoroutineScope()
    val scaleAnim = remember(attachment.id) { Animatable(1f) }
    var offset by remember(attachment.id) { mutableStateOf(Offset.Zero) }
    var dismissDragY by remember(attachment.id) { mutableFloatStateOf(0f) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    val animatedDragY by animateFloatAsState(
        targetValue = dismissDragY,
        animationSpec = AsterSpring.motion(motionEnabled) { AsterSpring.spatial() },
        label = "attachment-lightbox-drag-y"
    )
    var visible by remember { mutableStateOf(!motionEnabled) }
    var exiting by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    fun requestDismiss() {
        if (exiting) return
        if (!motionEnabled) {
            onDismiss()
            return
        }
        exiting = true
        visible = false
        scope.launch {
            delay(155)
            onDismiss()
        }
    }
    val transform = rememberTransformableState { zoom, pan, _ ->
        val next = (scaleAnim.value * zoom).coerceIn(1f, 5f)
        scope.launch { scaleAnim.snapTo(next) }
        offset = if (next <= 1f) Offset.Zero else offset + pan
    }
    val morphProgress by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = if (!motionEnabled) snap()
            else if (visible) AsterSpring.spatial() else tween(150, easing = AsterEase),
        label = "attachment-lightbox-morph"
    )
    val entryAlpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = if (!motionEnabled) snap()
            else if (visible) AsterSpring.editorial() else tween(140, easing = AsterEase),
        label = "attachment-lightbox-alpha"
    )
    val backdropBase = Night
    Dialog(
        onDismissRequest = ::requestDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        val view = LocalView.current
        SideEffect {
            val dialogWindow = (view.parent as? DialogWindowProvider)?.window
            if (dialogWindow != null) {
                val controller = WindowCompat.getInsetsController(dialogWindow, view)
                controller.isAppearanceLightStatusBars = false
                controller.isAppearanceLightNavigationBars = false
            }
        }
        CompositionLocalProvider(
            LocalAsterPalette provides asterPaletteFor(LocalThemeFamily.current, dark = true),
            LocalThemeDark provides true
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .onSizeChanged { viewportSize = it }
                    .drawBehind {
                        val dragFade = 1f - (abs(animatedDragY) / 720f).coerceIn(0f, 0.55f)
                        val a = 0.94f * dragFade * (if (motionEnabled) entryAlpha.coerceIn(0f, 1f) else 1f)
                        drawRect(backdropBase.copy(alpha = a))
                    }
                    .pointerInput(attachment.id) {
                        detectTapGestures(
                            onDoubleTap = {
                                val target = if (scaleAnim.value > 1.05f) 1f else 2.4f
                                if (target == 1f) offset = Offset.Zero
                                scope.launch {
                                    if (motionEnabled) scaleAnim.animateTo(target, AsterSpring.spatial())
                                    else scaleAnim.snapTo(target)
                                }
                            },
                            onTap = { if (scaleAnim.value <= 1.02f) requestDismiss() }
                        )
                    }
                    .pointerInput(attachment.id) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (scaleAnim.value <= 1.02f && abs(dismissDragY) > 160f) requestDismiss()
                                else dismissDragY = 0f
                            },
                            onDragCancel = { dismissDragY = 0f }
                        ) { _, dragAmount ->
                            if (scaleAnim.value <= 1.02f) dismissDragY += dragAmount
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = attachment.bytes ?: attachment.uri,
                    contentDescription = attachment.name.ifBlank { "图片" },
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            val p = if (motionEnabled) morphProgress else 1f
                            val startScale = if (originRect != null && viewportSize.width > 0) {
                                (originRect.width / viewportSize.width.toFloat()).coerceIn(0.24f, 0.92f)
                            } else 0.88f
                            val startTx = if (originRect != null && viewportSize.width > 0) {
                                originRect.center.x - viewportSize.width * 0.5f
                            } else 0f
                            val startTy = if (originRect != null && viewportSize.height > 0) {
                                originRect.center.y - viewportSize.height * 0.5f
                            } else 0f
                            val heroScale = startScale + (1f - startScale) * p
                            val dragScale = 1f - (abs(animatedDragY) / 1800f).coerceIn(0f, 0.14f)
                            scaleX = scaleAnim.value * heroScale * dragScale
                            scaleY = scaleAnim.value * heroScale * dragScale
                            translationX = offset.x + startTx * (1f - p)
                            translationY = offset.y + animatedDragY + startTy * (1f - p)
                            alpha = if (motionEnabled) (entryAlpha * 1.15f).coerceIn(0f, 1f) else 1f
                        }
                        .transformable(state = transform, canPan = { scaleAnim.value > 1.02f })
                )
                AsterPillButton(
                    text = "关闭",
                    compact = true,
                    onClick = ::requestDismiss,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(14.dp)
                        .graphicsLayer { alpha = if (motionEnabled) entryAlpha.coerceIn(0f, 1f) else 1f }
                )
            }
        }
    }
}

@Composable
fun ConversationAttachmentPreview(
    attachments: List<ChatImageAttachment>,
    loading: Boolean,
    onRemove: (String) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(8.dp)
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        attachments.forEach { attachment ->
            val removeInteraction = remember(attachment.id) { MutableInteractionSource() }
            Box(Modifier.size(76.dp)) {
                AsyncImage(
                    model = attachment.uri,
                    contentDescription = attachment.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(AsterShape.content)
                )
                // 48dp invisible hit area wrapping a restrained 22dp badge so thumbnails stay unobstructed.
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(48.dp)
                        .clickable(
                            interactionSource = removeInteraction,
                            indication = null,
                            enabled = !loading,
                            onClick = rememberAsterClick({ onRemove(attachment.id) }, !loading)
                        ),
                    contentAlignment = Alignment.TopEnd
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 5.dp, end = 5.dp)
                            .size(22.dp)
                            .appleSpringPressable(pressedScale = 0.88f, enabled = !loading, enableHaptics = false, interactionSource = removeInteraction)
                            .clip(CircleShape)
                            .background(Night.copy(alpha = 0.82f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Close, "移除 ${attachment.name}", Modifier.size(13.dp), tint = AsterIvoryThumb)
                    }
                }
            }
        }
    }
}

@Composable
fun ConversationSheetAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null
) {
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = rememberAsterClick(onClick, enabled),
        enabled = enabled,
        interactionSource = interaction,
        color = Surface,
        contentColor = if (enabled) Ink else MutedInk,
        shape = RoundedCornerShape(18.dp),
        modifier = modifier.appleSpringPressable(pressedScale = 0.975f, enabled = enabled,
            enableHaptics = false, interactionSource = interaction)
    ) {
        Row(
            Modifier
                .heightIn(min = 60.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, Modifier.size(21.dp), tint = if (enabled) AccentInk else MutedInk)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(label, style = MaterialTheme.typography.labelLarge)
                detail?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MutedInk,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
fun ConversationReadingVeil(modifier: Modifier = Modifier) {
    val glass = LocalAsterGlass.current
    if (glass == null) {
        // 7-stop power-law fade starting at 0f alpha so messages dissolve smoothly with no hard seam.
        Box(
            modifier.background(
                Brush.verticalGradient(
                    0f to Canvas.copy(alpha = 0f),
                    0.18f to Canvas.copy(alpha = 0.08f),
                    0.35f to Canvas.copy(alpha = 0.24f),
                    0.52f to Canvas.copy(alpha = 0.48f),
                    0.70f to Canvas.copy(alpha = 0.76f),
                    0.86f to Canvas.copy(alpha = 0.94f),
                    1f to Canvas
                )
            )
        )
        return
    }
    // Liquid：消息必须淡出到根背景层本身（网格纸 + 色带），而不是盖一层纯色，
    // 否则胶囊正下方会留下一块与两侧、与背景网格都不一致的纯色板。
    val palette = LocalAsterPalette.current
    val backdropState = LocalAsterBackdropState.current
    var rootOffset by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier
            .onGloballyPositioned { rootOffset = it.positionInRoot() }
            .drawBehind {
                val viewport = if (backdropState.size.width > 0f && backdropState.size.height > 0f) {
                    backdropState.size
                } else {
                    size
                }
                drawIntoCanvas { canvas ->
                    canvas.saveLayer(size.toRect(), androidx.compose.ui.graphics.Paint())
                    translate(-rootOffset.x, -rootOffset.y) {
                        drawAsterBackdrop(palette, glass, viewport)
                    }
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.18f to Color.White.copy(alpha = 0.08f),
                            0.35f to Color.White.copy(alpha = 0.24f),
                            0.52f to Color.White.copy(alpha = 0.48f),
                            0.70f to Color.White.copy(alpha = 0.76f),
                            0.86f to Color.White.copy(alpha = 0.94f),
                            1f to Color.White
                        ),
                        blendMode = BlendMode.DstIn
                    )
                    canvas.restore()
                }
            }
    )
}

@Composable
fun rememberTowardBottomScrollVisible(
    listState: androidx.compose.foundation.lazy.LazyListState,
    hideDelayMillis: Long = 4000L
): Boolean {
    var visible by remember(listState) { mutableStateOf(false) }
    var ticker by remember(listState) { mutableIntStateOf(0) }
    LaunchedEffect(listState, ticker) {
        if (ticker == 0) return@LaunchedEffect
        kotlinx.coroutines.delay(hideDelayMillis)
        visible = false
    }
    LaunchedEffect(listState) {
        var lastProgress = Triple(
            listState.firstVisibleItemIndex,
            listState.firstVisibleItemScrollOffset,
            listState.isScrollInProgress
        )
        snapshotFlow {
            Triple(
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset,
                listState.isScrollInProgress
            )
        }.collect { current ->
            val progress = current.first.toLong() * Int.MAX_VALUE + current.second
            val previous = lastProgress.first.toLong() * Int.MAX_VALUE + lastProgress.second
            if (current.third && progress > previous && listState.canScrollForward) {
                visible = true
                ticker++
            } else if (!listState.canScrollForward) {
                if (visible) {
                    visible = false
                    ticker = 0
                }
            }
            lastProgress = current
        }
    }
    return visible
}

@Composable
fun ConversationJumpToBottom(
    visible: Boolean,
    loading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fadeMillisIn: Int = 140,
    fadeMillisOut: Int = 100
) {
    val motionEnabled = LocalAsterMotionEnabled.current
    val interaction = remember { MutableInteractionSource() }
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = if (motionEnabled) {
            scaleIn(
                initialScale = 0.68f,
                animationSpec = AsterSpring.jelly()
            ) + slideInVertically(animationSpec = AsterSpring.spatial()) { it / 2 } +
                fadeIn(animationSpec = AsterSpring.editorial())
        } else EnterTransition.None,
        exit = if (motionEnabled) {
            scaleOut(
                targetScale = 0.74f,
                animationSpec = AsterSpring.snappy()
            ) + slideOutVertically(animationSpec = AsterSpring.snappy()) { it / 3 } +
                fadeOut(animationSpec = AsterSpring.fadeOutSpec())
        } else ExitTransition.None
    ) {
        Surface(
            onClick = rememberAsterClick(onClick),
            interactionSource = interaction,
            color = Surface,
            contentColor = Ink,
            shape = CircleShape,
            border = BorderStroke(0.8.dp, Hairline),
            tonalElevation = 0.dp,
            shadowElevation = 4.dp,
            modifier = Modifier
                .size(48.dp)
                .appleSpringPressable(pressedScale = 0.90f, enableHaptics = false, interactionSource = interaction)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Rounded.KeyboardArrowDown,
                    if (loading) "跟随生成" else "回到底部",
                    Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
fun ComposerToolToggle(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Surface(color = Surface, shape = AsterShape.card, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.clickable(onClick = rememberAsterClick({ onCheckedChange(!checked) }))
            .heightIn(min = 68.dp).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(AsterShape.icon).background(if (checked) AccentSoft else SurfaceInset), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(19.dp), tint = if (checked) AccentInk else MutedInk)
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium, color = Ink, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MutedInk, lineHeight = 16.sp)
            }
            AsterSwitch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

@Composable
fun ConversationCopyAction(content: String, copyText: (() -> String)? = null) {
    val context = LocalContext.current
    var copied by remember(content) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(1800)
            copied = false
        }
    }
    ConversationMessageAction(
        if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
        if (copied) "已复制" else "复制",
        accent = copied,
        onClick = {
            val text = copyText?.invoke() ?: stripNameMarks(content)
            if (text.isNotEmpty() && safeCopyText(context, "Aster", text)) copied = true
        }
    )
}
