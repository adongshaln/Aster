package com.adong.adchat.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.adong.adchat.data.ChatImageAttachment
import com.adong.adchat.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A live view of the existing draft, never a second copy requiring a save step. */
@Composable
fun ConversationDraftEditor(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    attachments: List<ChatImageAttachment>,
    attachmentLoading: Boolean,
    loading: Boolean,
    configureRequired: Boolean,
    onRemoveImage: (String) -> Unit,
    onDismiss: (TextFieldValue) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    testTag: String,
    enterToSend: Boolean = false
) {
    val motionEnabled = LocalAsterMotionEnabled.current
    val scope = rememberCoroutineScope()
    var visible by remember { mutableStateOf(!motionEnabled) }
    var exiting by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }

    fun finishExit(after: () -> Unit) {
        if (exiting) return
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

    val scaleX by animateFloatAsState(
        targetValue = if (visible) 1f else 0.93f,
        animationSpec = if (!motionEnabled) snap() else if (visible) AsterSpring.releaseHorizontal() else tween(140, easing = AsterEase),
        label = "draft-editor-scale-x"
    )
    val scaleY by animateFloatAsState(
        targetValue = if (visible) 1f else 0.88f,
        animationSpec = if (!motionEnabled) snap() else if (visible) AsterSpring.releaseVertical() else tween(140, easing = AsterEase),
        label = "draft-editor-scale-y"
    )
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = if (!motionEnabled) snap() else if (visible) AsterSpring.editorial() else tween(130, easing = AsterEase),
        label = "draft-editor-alpha"
    )

    Dialog(
        onDismissRequest = {
            val retained = value.copy(composition = null)
            finishExit { onDismiss(retained) }
        },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        val dark = LocalThemeDark.current
        val view = LocalView.current
        SideEffect {
            val dialogWindow = (view.parent as? DialogWindowProvider)?.window
            if (dialogWindow != null) {
                val controller = WindowCompat.getInsetsController(dialogWindow, view)
                controller.isAppearanceLightStatusBars = !dark
                controller.isAppearanceLightNavigationBars = !dark
            }
        }
        val focus = LocalFocusManager.current
        val requester = remember { FocusRequester() }
        val canSend = !attachmentLoading &&
            (value.text.isNotBlank() || attachments.isNotEmpty() || configureRequired)
        val submit: () -> Unit = {
            if (loading) onStop()
            else if (canSend) {
                focus.clearFocus()
                finishExit(onSend)
            }
        }
        LaunchedEffect(Unit) { requester.requestFocus() }
        Column(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    this.alpha = if (motionEnabled) alpha.coerceIn(0f, 1f) else 1f
                    this.scaleX = if (motionEnabled) scaleX else 1f
                    this.scaleY = if (motionEnabled) scaleY else 1f
                    transformOrigin = TransformOrigin(0.5f, 0.92f)
                }
                .background(Canvas)
                .safeDrawingPadding()
                .imePadding()
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                AsterIconButton(Icons.Rounded.CloseFullscreen, "收起草稿", {
                    // Dismiss with the selection before CoreTextField collapses it on blur.
                    val retained = value.copy(composition = null)
                    finishExit { onDismiss(retained) }
                })
                Text(
                    "编辑草稿",
                    Modifier.weight(1f).padding(start = 6.dp),
                    color = Ink,
                    style = MaterialTheme.typography.titleLarge
                )
                AsterPillButton(
                    text = if (loading) "停止生成" else if (configureRequired) "选择模型" else "发送",
                    primary = true,
                    compact = true,
                    enabled = loading || canSend,
                    onClick = submit
                )
            }
            HorizontalDivider(color = Hairline)
            Surface(
                color = Surface,
                shape = AsterShape.editor,
                border = BorderStroke(1.dp, Hairline),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 18.dp)
                ) {
                    BasicTextField(value = value, onValueChange = onValueChange,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp)
                            .focusRequester(requester).testTag("$testTag-expanded-input")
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
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = Ink),
                        cursorBrush = SolidColor(Accent),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                            imeAction = if (enterToSend) ImeAction.Send else ImeAction.Default
                        ),
                        keyboardActions = if (enterToSend) {
                            KeyboardActions(onSend = { if (!loading && canSend) submit() })
                        } else {
                            KeyboardActions.Default
                        },
                        decorationBox = { field ->
                            Box {
                                if (value.text.isEmpty()) Text("慢慢写，把想法完整展开…", color = MutedInk,
                                    style = MaterialTheme.typography.bodyLarge)
                                field()
                            }
                        })
                }
            }
            if (attachments.isNotEmpty()) {
                ConversationAttachmentPreview(attachments, attachmentLoading, onRemoveImage)
            }
            HorizontalDivider(color = Hairline)
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${value.text.codePointCount(0, value.text.length)} 字", color = MutedInk,
                    style = MaterialTheme.typography.labelMedium)
                Text(if (attachmentLoading) "正在导入附件…" else "收起后保留草稿", color = MutedInk,
                    style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
