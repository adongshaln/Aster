package com.adong.adchat.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.adong.adchat.ui.theme.*
import kotlinx.coroutines.launch

/** A separate text buffer keeps even an attachment-bearing, unsent draft out of the edit flow. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MessageEditSheet(
    messageId: Long,
    initial: String,
    hasMaterials: Boolean,
    onSave: (String, String) -> Boolean,
    onDismiss: () -> Unit
) {
    val original = remember(messageId) { initial }
    var text by rememberSaveable(messageId) { mutableStateOf(original) }
    var error by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    val canSave = !closing && text != original && (text.isNotBlank() || hasMaterials)
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val requester = remember { FocusRequester() }
    val motion = LocalAsterMotionEnabled.current
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = sheet,
        containerColor = LocalAsterGlass.current?.fallbackTint ?: Canvas, shape = AsterShape.sheet,
        dragHandle = { BottomSheetDefaults.DragHandle(width = 32.dp, height = 4.dp, color = Hairline) }
    ) {
        val focus = LocalFocusManager.current
        fun close() {
            if (closing) return
            closing = true
            focus.clearFocus()
            scope.launch {
                try {
                    if (motion) sheet.hide()
                } finally {
                    onDismiss()
                }
            }
        }
        LaunchedEffect(sheet.currentValue) { if (sheet.isVisible && !closing) requester.requestFocus() }
        Column(
            Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(horizontal = 18.dp).padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AsterSheetHeader("编辑消息", if (hasMaterials) "保留附件、引用和后文，不会重发。"
                else "保留后续消息，不会重新发送。", Icons.Rounded.Edit, ::close)
            AsterTextField(
                value = text, onValueChange = { text = it; error = false },
                singleLine = false, minLines = 3, maxLines = 11, enabled = !closing,
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false).focusRequester(requester)
                    .testTag("chat-edit-text").then(if (motion) Modifier.animateContentSize(AsterSpring.spatial()) else Modifier),
                isError = error, supportingText = if (error) "消息已变化或正在生成，请稍后重试。" else null
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                AsterPillButton("取消", ::close, Modifier.weight(1f).testTag("chat-edit-cancel"), enabled = !closing)
                AsterPrimaryButton("保存修改", {
                    if (canSave && !closing) {
                        if (onSave(text, original)) close() else error = true
                    }
                }, Modifier.weight(1.35f).testTag("chat-edit-save"), enabled = canSave)
            }
        }
    }
}
