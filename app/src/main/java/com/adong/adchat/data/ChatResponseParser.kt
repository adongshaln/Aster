package com.adong.adchat.data

import org.json.JSONArray
import org.json.JSONObject

/** Pure response decoding shared by streamed and buffered OpenAI-compatible results. */
internal fun parseStreamDelta(root: JSONObject): String = runCatching {
    val choice = root.optJSONArray("choices")?.optJSONObject(0)
    val content = choice?.optJSONObject("delta")?.opt("content")
    when (content) {
        is String -> content
        is JSONArray -> buildString {
            for (i in 0 until content.length()) append(content.optJSONObject(i)?.optString("text").orEmpty())
        }
        else -> choice?.optString("text").orEmpty()
    }
}.getOrDefault("")

/**
 * 推理模型的思考增量。各服务端字段不一：DeepSeek 系用 reasoning_content，
 * 部分网关用 reasoning（字符串或含 content/text 的对象），非流式响应放在 message 上。
 */
internal fun parseReasoningDelta(root: JSONObject): String = runCatching {
    val choice = root.optJSONArray("choices")?.optJSONObject(0) ?: return@runCatching ""
    val delta = choice.optJSONObject("delta")
    val fields = listOfNotNull(delta, choice.optJSONObject("message"))
    val raw = fields.firstNotNullOfOrNull { source ->
        when (val value = source.opt("reasoning_content") ?: source.opt("reasoning")) {
            is String -> value
            is JSONObject -> value.optString("content").ifBlank { value.optString("text") }
            else -> null
        }
    }.orEmpty()
    raw
}.getOrDefault("")

/** 兼容网关把思考文本放在 text 字段或 delta 对象内。 */
internal fun reasoningEventText(root: JSONObject): String {
    root.optString("delta").takeIf { it.isNotBlank() }?.let { return it }
    root.optString("text").takeIf { it.isNotBlank() }?.let { return it }
    return root.optJSONObject("delta")?.optString("text").orEmpty()
}

/** 非流式 Responses：从 output 里 type=reasoning 的 item 提取思考摘要。 */
internal fun parseResponsesReasoning(root: JSONObject): String {
    val output = root.optJSONArray("output") ?: return ""
    return buildString {
        for (index in 0 until output.length()) {
            val item = output.optJSONObject(index) ?: continue
            if (!item.optString("type").equals("reasoning", ignoreCase = true)) continue
            item.optJSONArray("summary")?.let { summary ->
                for (i in 0 until summary.length()) append(summary.optJSONObject(i)?.optString("text").orEmpty())
            }
            item.optJSONArray("content")?.let { content ->
                for (i in 0 until content.length()) append(content.optJSONObject(i)?.optString("text").orEmpty())
            }
        }
    }.toString()
}

internal fun parseMessageContent(root: JSONObject): String {
    val content = root.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.opt("content")
    val parsed = when (content) {
        is String -> content
        is JSONArray -> buildString {
            for (i in 0 until content.length()) append(content.optJSONObject(i)?.optString("text").orEmpty())
        }
        else -> ""
    }
    return parsed.takeIf { it.isNotBlank() }
        ?: root.optString("response").takeIf { it.isNotBlank() }
        ?: root.optString("content").takeIf { it.isNotBlank() }
        ?: throw IllegalStateException("No recognizable message content in API response")
}

internal fun parseResponsesText(root: JSONObject): String {
    root.optString("output_text").takeIf { it.isNotBlank() }?.let { return it }
    val output = root.optJSONArray("output") ?: JSONArray()
    return buildString {
        for (i in 0 until output.length()) {
            val content = output.optJSONObject(i)?.optJSONArray("content") ?: continue
            for (j in 0 until content.length()) append(content.optJSONObject(j)?.optString("text").orEmpty())
        }
    }.ifBlank { throw IllegalStateException("No output_text in Responses API response") }
}

internal fun parseUsage(root: JSONObject): TokenUsage {
    val usage = root.optJSONObject("usage") ?: root.optJSONObject("response")?.optJSONObject("usage") ?: return TokenUsage()
    val inputDetails = usage.optJSONObject("prompt_tokens_details") ?: usage.optJSONObject("input_tokens_details")
    val outputDetails = usage.optJSONObject("completion_tokens_details") ?: usage.optJSONObject("output_tokens_details")
    val input = usage.optInt("prompt_tokens").takeIf { it > 0 } ?: usage.optInt("input_tokens")
    val output = usage.optInt("completion_tokens").takeIf { it > 0 } ?: usage.optInt("output_tokens")
    val cached = maxOf(inputDetails?.optInt("cached_tokens") ?: 0, usage.optInt("cache_read_input_tokens"), usage.optInt("cached_tokens"))
    val cacheWrite = maxOf(
        inputDetails?.optInt("cache_creation_tokens") ?: 0,
        inputDetails?.optInt("cache_write_tokens") ?: 0,
        usage.optInt("cache_creation_input_tokens"),
        usage.optInt("cache_write_input_tokens"),
        usage.optInt("claude_cache_creation_5_m_tokens"),
        usage.optInt("claude_cache_creation_1_h_tokens")
    )
    val cacheMetricsReported = inputDetails?.has("cached_tokens") == true ||
        inputDetails?.has("cache_creation_tokens") == true || inputDetails?.has("cache_write_tokens") == true ||
        usage.has("cache_read_input_tokens") || usage.has("cached_tokens") ||
        usage.has("cache_creation_input_tokens") || usage.has("cache_write_input_tokens") ||
        usage.has("claude_cache_creation_5_m_tokens") || usage.has("claude_cache_creation_1_h_tokens")
    val reasoning = maxOf(outputDetails?.optInt("reasoning_tokens") ?: 0, usage.optInt("reasoning_tokens"))
    val total = usage.optInt("total_tokens").takeIf { it > 0 } ?: input + output
    return TokenUsage(
        inputTokens = input,
        cachedTokens = cached.coerceAtMost(input),
        cacheWriteTokens = cacheWrite,
        outputTokens = output,
        reasoningTokens = reasoning,
        totalTokens = total,
        cacheMetricsReported = cacheMetricsReported,
        providerUsageReported = listOf("prompt_tokens", "input_tokens").any { usage.opt(it) is Number && usage.optDouble(it, -1.0) >= 0 } &&
            listOf("completion_tokens", "output_tokens").any { usage.opt(it) is Number && usage.optDouble(it, -1.0) >= 0 }
    )
}
