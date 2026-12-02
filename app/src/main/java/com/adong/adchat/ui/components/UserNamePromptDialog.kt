package com.adong.adchat.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.adong.adchat.ui.theme.AccentInk
import com.adong.adchat.ui.theme.AccentSoft
import com.adong.adchat.ui.theme.MutedInk
import com.adong.adchat.ui.theme.Surface

/** 称呼弹窗的使用场景：首启询问与设置编辑共用一套外观，但文案与按钮语义不同。 */
enum class UserNamePromptMode { Onboarding, Edit }

/**
 * 称呼编辑弹窗。
 * - [UserNamePromptMode.Onboarding]：首启一次性询问；跳过或关闭都由调用方标记完成，之后不再打扰。
 * - [UserNamePromptMode.Edit]：设置内编辑；取消只关闭、不写任何配置，允许留空保存以清除称呼。
 */
@Composable
fun UserNamePromptDialog(
    mode: UserNamePromptMode,
    currentName: String,
    onConfirm: (String) -> Unit,
    onSkip: () -> Unit
) {
    var name by rememberSaveable { mutableStateOf(currentName) }
    val trimmed = name.trim()
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    val title = if (mode == UserNamePromptMode.Onboarding) "该怎么称呼您？" else "我的称呼"
    val subtitle = if (mode == UserNamePromptMode.Onboarding)
        "可随时在设置-助手偏好处修改"
    else
        "留空保存即清除"
    val skipLabel = if (mode == UserNamePromptMode.Onboarding) "稍后再说" else "取消"
    val confirmLabel = if (mode == UserNamePromptMode.Onboarding) "就叫我这个" else "保存"
    val confirmEnabled = if (mode == UserNamePromptMode.Onboarding) trimmed.isNotBlank() else true

    val confirm: () -> Unit = { onConfirm(trimmed) }

    AdModalDialog(
        title = title,
        subtitle = subtitle,
        icon = Icons.Rounded.AutoAwesome,
        iconTint = AccentInk,
        iconContainerColor = AccentSoft,
        onDismiss = onSkip,
        content = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AsterTextField(
                    value = name,
                    onValueChange = { name = it.take(24) },
                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                    placeholder = "例如：小明",
                    singleLine = true,
                    showClearButton = true,
                    containerColor = Surface,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (confirmEnabled) confirm() })
                )
                Text(
                    "${name.length}/24",
                    color = MutedInk,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.align(Alignment.End)
                )
            }
        },
        actions = {
            AsterPillButton(
                text = skipLabel,
                onClick = onSkip,
                modifier = Modifier.weight(1f).height(48.dp)
            )
            AsterPillButton(
                text = confirmLabel,
                primary = true,
                enabled = confirmEnabled,
                onClick = confirm,
                modifier = Modifier.weight(1f).height(48.dp)
            )
        }
    )
}
