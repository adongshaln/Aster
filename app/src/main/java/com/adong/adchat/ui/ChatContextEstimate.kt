package com.adong.adchat.ui

import com.adong.adchat.data.*

data class ContextUsage(
    val model: String,
    val limits: ModelContextLimits?,
    val systemTokens: Int,
    val historyTokens: Int,
    val attachmentTokens: Int,
    val overheadTokens: Int,
    val omittedTurns: Int,
    val lastRequestInputTokens: Int,
    val lastRequestOutputTokens: Int,
    val lastRequestReasoningTokens: Int
) {
    val configured: Boolean get() = limits != null
    val totalTokens: Int get() = systemTokens + historyTokens + attachmentTokens + overheadTokens
    val budgetTokens: Int get() = limits?.inputTokens ?: 0
    val windowTokens: Int get() = limits?.windowTokens ?: 0
    val outputTokens: Int get() = limits?.outputTokens ?: 0
    val safetyTokens: Int get() = limits?.safetyTokens ?: 0

    /** 0..1；未配置上下文长度时返回 0，由界面显示为未知状态。 */
    val progress: Float
        get() = if (budgetTokens <= 0) 0f else (totalTokens.toFloat() / budgetTokens).coerceIn(0f, 1f)

    val percent: Int get() = if (budgetTokens <= 0) 0 else (progress * 100).toInt()

    val overflow: Boolean get() = budgetTokens > 0 && totalTokens > budgetTokens
}

internal fun estimateChatContext(input: MainViewModel.ContextUsageInput): ContextUsage {
    val model = input.profile.chatModel
    val limits = input.profile.contextLimits(model)
    val history = input.messages.filterNot { it.isStreaming }
    val activeStylePack = input.narrativeStylePack?.takeUnless { it.isEmpty }
    val styleTokens = activeStylePack?.estimatedTokens ?: 0
    val worldBudgetTokens = limits?.inputTokens?.let { (it - styleTokens).coerceAtLeast(1024) }
    val worldActivation = if (input.worldBooks.isEmpty()) {
        ChatWorldBookActivation()
    } else {
        ChatWorldBookEngine.activate(
            books = input.worldBooks,
            history = if (input.draft.isBlank()) history else history + ChatMessage(role = "user", content = input.draft),
            userName = input.userName,
            placement = input.worldBookPlacement,
            inputBudgetTokens = worldBudgetTokens
        )
    }
    val preflightSystem = if (worldActivation.isEmpty && activeStylePack == null) {
        input.systemPrompt
    } else {
        listOf(
            input.systemPrompt,
            PromptInjectionRuntime.formatWorldInfoBlock(worldActivation.entries),
            activeStylePack?.combinedContent.orEmpty()
        )
            .filter(String::isNotBlank)
            .joinToString("\n\n")
    }
    val prepared = runCatching {
        ModelContextPolicy.prepare(preflightSystem, history, limits, trimHistory = true)
    }.getOrNull()
    val effective = prepared?.history ?: history
    val injectionTokens = (if (input.promptInjectionEnabled) {
        val activeEntries = input.promptInjectionPreset?.entries.orEmpty().filter { it.enabled && it.content.isNotBlank() }
        activeEntries.sumOf { ContextTokenEstimate.text(it.content) }
    } else 0) + styleTokens
    val systemTokens = ContextTokenEstimate.text(input.systemPrompt) + 64 + worldActivation.estimatedTokens + injectionTokens
    var historyTokens = ContextTokenEstimate.text(input.draft) + if (input.draft.isBlank()) 0 else 16
    var attachmentTokens = input.draftAttachments.size * ContextTokenEstimate.IMAGE_TOKENS
    effective.forEach { message ->
        historyTokens += ContextTokenEstimate.text(message.content) + 16
        attachmentTokens += message.attachments.size * ContextTokenEstimate.IMAGE_TOKENS
        message.toolActivities.forEach { historyTokens += ContextTokenEstimate.text(it.label) + 24 }
    }
    val lastUsage = input.messages.lastOrNull { it.usage != null }?.usage
    return ContextUsage(
        model = model,
        limits = limits,
        systemTokens = systemTokens,
        historyTokens = historyTokens,
        attachmentTokens = attachmentTokens,
        overheadTokens = ModelContextPolicy.REQUEST_OVERHEAD,
        omittedTurns = prepared?.omittedTurns ?: 0,
        lastRequestInputTokens = lastUsage?.inputTokens ?: 0,
        lastRequestOutputTokens = lastUsage?.outputTokens ?: 0,
        lastRequestReasoningTokens = lastUsage?.reasoningTokens ?: 0
    )
}
