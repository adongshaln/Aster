package com.adong.adchat.data

import com.adong.adchat.data.rp.RpLorebook
import com.adong.adchat.data.rp.RpLorebookStore
import com.adong.adchat.data.rp.RpPromptMessage
import com.adong.adchat.data.rp.RpWorldScanInput
import com.adong.adchat.data.rp.prompt.RpMacroContext
import com.adong.adchat.data.rp.prompt.RpMacros
import com.adong.adchat.data.rp.prompt.RpWorldInfo
import com.adong.adchat.data.character.WorldBook
import com.adong.adchat.data.character.WorldBookEntry

/**
 * Controls where activated SillyTavern world-book entries (especially `@D` depth entries) are
 * placed in ordinary Chat requests.
 */
enum class ChatWorldBookPlacement(val wire: String, val label: String, val subtitle: String) {
    BeforeHistory(
        wire = "before_history",
        label = "固定前置（推荐）",
        subtitle = "统一前置以保持多轮前缀稳定，优先命中 Prompt Cache"
    ),
    OriginalDepth(
        wire = "original_depth",
        label = "遵循原书深度（@D）",
        subtitle = "保留原书 position / depth 穿插位置，贴近酒馆原始权重"
    );

    companion object {
        fun fromWire(value: String?): ChatWorldBookPlacement =
            entries.firstOrNull { it.wire == value } ?: BeforeHistory
    }
}

data class ChatWorldBookActivation(
    val entries: List<PromptInjectionEntry> = emptyList(),
    val activatedNames: List<String> = emptyList(),
    val omittedByBudget: Int = 0,
    val totalChars: Int = 0,
    val estimatedTokens: Int = 0,
    val hasDepthEntries: Boolean = false
) {
    val isEmpty: Boolean get() = entries.isEmpty()
}

data class WorldBookStats(
    val totalEntries: Int,
    val enabledEntries: Int,
    val constantEnabledEntries: Int,
    val enabledChars: Int,
    val estimatedEnabledTokens: Int
)

object ChatWorldBookEngine {
    /**
     * Quick summary of a single library book for UI badges and budget hints without scanning history.
     */
    fun statsOf(book: RpLorebook): WorldBookStats = statsOf(book.book)

    fun statsOf(book: WorldBook): WorldBookStats {
        var enabled = 0
        var constantEnabled = 0
        var chars = 0
        var tokens = 0
        for (entry in book.entries) {
            if (!entry.enabled) continue
            enabled++
            if (entry.constant) constantEnabled++
            val text = entry.content.trim()
            if (text.isNotEmpty()) {
                chars += text.length
                tokens += ContextTokenEstimate.text(text)
            }
        }
        return WorldBookStats(
            totalEntries = book.entries.size,
            enabledEntries = enabled,
            constantEnabledEntries = constantEnabled,
            enabledChars = chars,
            estimatedEnabledTokens = tokens
        )
    }

    /**
     * Scans active world books against the current Chat conversation, expands SillyTavern macros
     * (`{{user}}`, `<user>`, `{{char}}`, `<char>`, etc.), and converts activated entries into
     * atomic [PromptInjectionEntry] blocks ready for both standard Chat and Prompt Injection paths.
     */
    fun activate(
        books: List<WorldBook>,
        history: List<ChatMessage>,
        userName: String = "",
        placement: ChatWorldBookPlacement = ChatWorldBookPlacement.BeforeHistory,
        inputBudgetTokens: Int? = null
    ): ChatWorldBookActivation {
        if (books.isEmpty()) return ChatWorldBookActivation()
        val merged = RpLorebookStore.merge(books)
        if (merged.entries.isEmpty()) return ChatWorldBookActivation()

        val stableHistory = history.filterNot { it.isError || it.isStreaming || it.isInterrupted || it.isStopped }
        val resolvedUser = userName.trim().ifBlank { "User" }
        val rpMessages = stableHistory.map { msg ->
            RpPromptMessage(
                id = msg.id,
                role = msg.role,
                content = msg.content,
                name = when (msg.role) {
                    "user" -> resolvedUser
                    "assistant" -> "Assistant"
                    else -> "System"
                }
            )
        }
        val macroCtx = RpMacroContext(
            user = resolvedUser,
            char = "Assistant",
            messages = rpMessages
        )
        // Unlike RP's 25% default (which silently truncates 27-entry blue-light books to 4 entries
        // when no context window is set), Chat leaves scanning unbounded unless the user configured
        // a model input budget, in which case we allow up to 65% while reserving room for overhead + user turn.
        val worldBudget = inputBudgetTokens?.let { budget ->
            val safeReserve = (ModelContextPolicy.REQUEST_OVERHEAD + 2_048).coerceAtMost(budget / 2)
            val maxWorld = (budget - safeReserve).coerceAtLeast(1_024)
            ((budget * 65L) / 100L).toInt().coerceAtMost(maxWorld).coerceAtLeast(1_024)
        } ?: 0

        val scanResult = RpWorldInfo.scan(
            RpWorldScanInput(
                book = merged,
                chatNewestFirst = stableHistory.asReversed().map { msg ->
                    val speaker = when (msg.role) {
                        "user" -> resolvedUser
                        "assistant" -> "Assistant"
                        else -> "System"
                    }
                    "$speaker: ${msg.content}"
                },
                characterName = "Assistant",
                chatLength = stableHistory.size,
                budgetTokens = worldBudget,
                macros = { RpMacros.expand(it, macroCtx) },
                dryRun = true
            )
        )

        val entries = mutableListOf<PromptInjectionEntry>()
        var seq = 0
        fun addEntry(name: String, role: String, position: String, depth: Int, content: String) {
            val trimmed = content.trim()
            if (trimmed.isEmpty()) return
            entries += PromptInjectionEntry(
                id = "wb-${seq++}",
                name = name,
                role = role.takeIf { it in setOf("system", "user", "assistant") } ?: "system",
                position = position,
                depth = if (position == "in_chat") depth.coerceAtLeast(0) else 0,
                content = trimmed,
                enabled = true
            )
        }

        if (scanResult.before.isNotBlank()) {
            addEntry("世界书（前置）", "system", "before_history", 0, scanResult.before)
        }
        if (scanResult.after.isNotBlank()) {
            addEntry("世界书（补充）", "system", "before_history", 0, scanResult.after)
        }
        scanResult.anTop.forEach { addEntry("世界书（注释前置）", "system", "before_history", 0, it) }
        scanResult.anBottom.forEach { addEntry("世界书（注释后置）", "system", "before_history", 0, it) }
        scanResult.emTop.forEach { addEntry("世界书（示例前置）", "system", "before_history", 0, it) }
        scanResult.emBottom.forEach { addEntry("世界书（示例后置）", "system", "before_history", 0, it) }

        val hasDepthEntries = scanResult.depth.isNotEmpty()
        when (placement) {
            ChatWorldBookPlacement.BeforeHistory -> {
                // Keep each depth entry atomic so tunnel budget fitting can drop whole entries cleanly
                // rather than mid-slicing an XML block; wire serializers merge consecutive before_history
                // system blocks into one cache-stable <world_info> section.
                scanResult.depth.forEach { d ->
                    addEntry("世界书", "system", "before_history", 0, d.content)
                }
            }
            ChatWorldBookPlacement.OriginalDepth -> {
                scanResult.depth.forEach { d ->
                    addEntry("世界书 @D${d.depth}", d.role, "in_chat", d.depth, d.content)
                }
            }
        }

        val totalChars = entries.sumOf { it.content.length }
        val estimatedTokens = entries.sumOf { ContextTokenEstimate.text(it.content) }
        return ChatWorldBookActivation(
            entries = entries,
            activatedNames = scanResult.activated,
            omittedByBudget = scanResult.omittedByBudget,
            totalChars = totalChars,
            estimatedTokens = estimatedTokens,
            hasDepthEntries = hasDepthEntries
        )
    }

    /** Formats human-friendly label for a single entry in the library browser. */
    fun entryTitle(entry: WorldBookEntry, index: Int): String =
        entry.comment.trim()
            .ifBlank { entry.entryName.trim() }
            .ifBlank { entry.keys.take(3).joinToString("、") }
            .ifBlank { "条目 ${index + 1}" }
}
