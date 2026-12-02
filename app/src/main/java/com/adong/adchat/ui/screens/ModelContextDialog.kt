package com.adong.adchat.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.adong.adchat.data.ModelContextLimits
import com.adong.adchat.ui.components.AdModalDialog
import com.adong.adchat.ui.components.AsterPillButton
import com.adong.adchat.ui.components.AsterTextField
import com.adong.adchat.ui.theme.Danger
import com.adong.adchat.ui.theme.Ink
import com.adong.adchat.ui.theme.MutedInk
import com.adong.adchat.ui.theme.Surface

@Composable
internal fun ModelContextDialog(
    model: String,
    initial: ModelContextLimits?,
    onDismiss: () -> Unit,
    onApply: (ModelContextLimits?) -> Unit
) {
    var window by rememberSaveable(model) { mutableStateOf(initial?.windowTokens?.toString().orEmpty()) }
    var output by rememberSaveable(model) { mutableStateOf(initial?.outputTokens?.toString() ?: "8192") }
    val parsed = runCatching {
        ModelContextLimits(
            window.toIntOrNull() ?: error("请输入上下文 Token 数。"),
            output.toIntOrNull() ?: error("请输入最大输出 Token 数。")
        ).validate()
    }
    val windowNumber = window.toIntOrNull()
    val outputNumber = output.toIntOrNull()
    val showValidationError = parsed.isFailure && (window.isNotBlank() || output.isBlank() || outputNumber == null)
    val windowError = showValidationError && (windowNumber == null || (outputNumber != null && parsed.isFailure))
    val outputError = showValidationError && (outputNumber == null || (windowNumber != null && parsed.isFailure))

    AdModalDialog(
        title = "模型上下文",
        subtitle = model,
        icon = Icons.Rounded.Tune,
        onDismiss = onDismiss,
        content = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .heightIn(max = 410.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "窗口包含输入、输出和推理。请按服务商支持的容量填写；设置更大不会扩展模型能力。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedInk
                )
                AsterTextField(
                    value = window,
                    onValueChange = { window = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = "上下文窗口 · Token",
                    containerColor = Surface,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = windowError
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    com.adong.adchat.data.ContextWindowPresets.values.forEach { (size, title) ->
                        AsterPillButton(
                            text = title,
                            compact = true,
                            selected = windowNumber == size,
                            onClick = { window = size.toString() }
                        )
                    }
                }
                AsterTextField(
                    value = output,
                    onValueChange = { output = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = "最大输出 · Token",
                    containerColor = Surface,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = outputError
                )
                if (showValidationError) {
                    Text(
                        parsed.exceptionOrNull()?.message.orEmpty(),
                        color = Danger,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                parsed.getOrNull()?.let { limits ->
                    Text(
                        "可用输入约 ${limits.inputTokens} Token；另留 ${limits.safetyTokens} Token 安全余量。",
                        style = MaterialTheme.typography.bodySmall,
                        color = Ink
                    )
                }
                Text(
                    "本地 Token 为估算，图片按每张 4,096 Token 预留，实际以服务商为准。最大输出包含服务商计入的推理用量。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedInk
                )
                Text(
                    "普通对话优先省略较早完整轮次，本地记录保留。剧情设定与近期正文不会被静默删除；装不下时提示调整。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedInk
                )
            }
        },
        actions = {
            AsterPillButton(
                text = "恢复默认",
                compact = true,
                onClick = { onApply(null) }
            )
            Spacer(Modifier.weight(1f))
            AsterPillButton(
                text = "取消",
                compact = true,
                onClick = onDismiss
            )
            AsterPillButton(
                text = "应用",
                primary = true,
                compact = true,
                enabled = parsed.isSuccess,
                onClick = { parsed.getOrNull()?.let(onApply) }
            )
        }
    )
}
