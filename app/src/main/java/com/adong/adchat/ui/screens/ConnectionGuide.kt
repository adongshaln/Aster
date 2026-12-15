package com.adong.adchat.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.adong.adchat.data.*
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.theme.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Shortcuts only fill a form. Never send, verify or carry credentials across destinations. */
internal enum class ConnectionPreset(val label: String, val endpoint: String) {
    OpenAI("OpenAI", "https://api.openai.com"),
    DeepSeek("DeepSeek", "https://api.deepseek.com"),
    Anthropic("Anthropic", "https://api.anthropic.com"),
    Custom("自定义", "");

    fun fresh(id: String) = ApiProfile(
        id = id, name = if (this == Custom) "自定义服务" else label, baseUrl = endpoint,
        apiFormat = if (this == Anthropic) API_FORMAT_ANTHROPIC else API_FORMAT_OPENAI,
        modelsPath = if (this == DeepSeek) "/models" else "/v1/models",
        chatPath = if (this == DeepSeek) "/chat/completions" else "/v1/chat/completions"
    )

    companion object {
        fun forUrl(raw: String): ConnectionPreset {
            val host = raw.trim().toHttpUrlOrNull()?.host ?: return Custom
            return entries.firstOrNull { it != Custom && it.endpoint.removePrefix("https://") == host } ?: Custom
        }
    }
}

internal val ApiProfile.missingCredential: Boolean
    get() = ConnectionPreset.forUrl(baseUrl) != ConnectionPreset.Custom && apiKey.isBlank() && extraHeaders.isBlank()

internal fun ApiProfile.connectionHint(): String = when {
    !hasValidBaseUrl() -> "填写服务提供的完整地址"
    missingCredential -> "填写 API Key"
    invalidExtraHeaderLines().isNotEmpty() -> "检查额外请求头"
    chatModel.isBlank() -> "同步或手填模型 ID"
    else -> "保存后即可开始对话"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ConnectionGuide(
    profile: ApiProfile,
    canCreate: Boolean,
    onNewService: () -> Unit,
    onApply: (ApiProfile) -> Unit
) {
    val selected = remember(profile.baseUrl) { ConnectionPreset.forUrl(profile.baseUrl) }
    var pending by remember { mutableStateOf<ConnectionPreset?>(null) }
    Column(Modifier.fillMaxWidth().testTag("connection-guide"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("选择服务", style = MaterialTheme.typography.titleMedium, color = Ink, modifier = Modifier.weight(1f))
            AsterReveal(canCreate, label = "another-service") {
                TextButton(onClick = onNewService) { Text("另加一个服务", color = AccentInk) }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ConnectionPreset.entries.forEach { preset ->
                AsterPillButton(preset.label, {
                    if (selected != preset) {
                        if (profile.apiKey.isNotEmpty() || profile.extraHeaders.isNotEmpty() ||
                            profile.cachedModels.isNotEmpty() || selected == ConnectionPreset.Custom && profile.baseUrl.isNotBlank()) {
                            pending = preset
                        } else onApply(preset.fresh(profile.id))
                    }
                }, selected = selected == preset, compact = true, modifier = Modifier.testTag("connection-${preset.name}"))
            }
        }
        AsterScene(selected, "connection-preset", Modifier.fillMaxWidth()) { choice ->
            Text(if (choice == ConnectionPreset.Custom) "填写兼容服务或本地模型的地址，按服务要求选择协议。"
                else "使用自己的 API Key，费用由服务商收取。测试连接只获取模型列表。",
                style = MaterialTheme.typography.bodySmall, color = MutedInk, modifier = Modifier.fillMaxWidth())
        }
        val hint = profile.connectionHint()
        AsterScene(hint, "connection-step", Modifier.fillMaxWidth()) { step ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(if (step == "保存后即可开始对话") Icons.Rounded.CheckCircle else Icons.Rounded.Adjust,
                    null, Modifier.size(17.dp), tint = AccentInk)
                Text(step, color = AccentInk, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
    pending?.let { preset ->
        AdConfirmDialog("改用${preset.label}？", "将重置表单中的地址、模型与凭据。原服务在保存前保持不变。",
            "切换服务", "取消", Icons.Rounded.SwapHoriz, { pending = null; onApply(preset.fresh(profile.id)) },
            { pending = null })
    }
}

private fun String.origin(): String? {
    val url = trim().toHttpUrlOrNull() ?: return null
    return url.newBuilder().username("").password("").encodedPath("/").query(null).fragment(null)
        .build().toString().removeSuffix("/")
}

internal fun ApiProfile.publicOrigin(): String? = baseUrl.origin()

private fun ApiProfile.origins(): Set<String> =
    listOf(baseUrl, chatPath, modelsPath, messagesPath, responsesPath, imagePath, imageEditPath)
        .mapNotNullTo(linkedSetOf()) { it.origin() }

/** A saved key must not silently follow a new host, port or protocol. */
internal fun ApiProfile.newCredentialDestinations(initial: ApiProfile): Set<String> {
    if (apiKey.isBlank() && extraHeaders.isBlank()) return emptySet()
    val reuse = apiKey.isNotBlank() && apiKey.trim() == initial.apiKey.trim() ||
        extraHeaders.isNotBlank() && extraHeaders.trim() == initial.extraHeaders.trim()
    val targets = origins()
    val extra = targets - setOfNotNull(publicOrigin())
    return if (reuse) targets - initial.origins() else extra
}
