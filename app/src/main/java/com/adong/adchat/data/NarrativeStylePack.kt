package com.adong.adchat.data

import android.content.Context
import java.util.concurrent.ConcurrentHashMap

/**
 * Selects which built-in `🅰️` V30 few-shot variant (`示例二`) is paired with `🅱️1 + 🅱️2 + 🅱️3`.
 * Lines 1–69 of V30 are identical across both files; only the second example differs, so picking
 * one variant avoids duplicating ~5,000 identical characters in the prompt.
 */
enum class NarrativeStyleVariant(
    val id: String,
    val shortLabel: String,
    val detail: String,
    val assetFile: String
) {
    Version1(
        id = "v1",
        shortLabel = "版本一",
        detail = "V30 示例二：校园反差",
        assetFile = "a_writing_style_v30_v1.txt"
    ),
    Version2(
        id = "v2",
        shortLabel = "版本二",
        detail = "V30 示例二：日常反差（推荐）",
        assetFile = "a_writing_style_v30_v2.txt"
    );

    companion object {
        val DEFAULT: NarrativeStyleVariant = Version2

        fun fromId(raw: String?): NarrativeStyleVariant =
            entries.firstOrNull { it.id == raw } ?: DEFAULT
    }
}

data class NarrativeStyleSection(
    val id: String,
    val badge: String,
    val title: String,
    val tag: String,
    val content: String
) {
    val charCount: Int get() = content.length
    val preview: String get() = content
        .lineSequence()
        .map(String::trim)
        .filter { it.isNotEmpty() && !it.startsWith("<") && !it.endsWith(":") }
        .firstOrNull()
        .orEmpty()
}

data class NarrativeStylePack(
    val variant: NarrativeStyleVariant,
    val sections: List<NarrativeStyleSection>
) {
    val combinedContent: String = sections
        .map { it.content.trim() }
        .filter(String::isNotEmpty)
        .joinToString("\n\n")

    val totalChars: Int get() = combinedContent.length

    val estimatedTokens: Int = ContextTokenEstimate.text(combinedContent)

    val isEmpty: Boolean get() = combinedContent.isBlank()

    fun toInjectionEntry(): PromptInjectionEntry = PromptInjectionEntry(
        id = NarrativeStylePackCatalog.ENTRY_ID,
        name = "核心叙事文风包（${variant.shortLabel}）",
        description = "🅰️ 叙事技法文风 V30 + 🅱️1 肉体描写 V16 + 🅱️2 对白滤镜 V7 + 🅱️3 词汇规范 V8",
        role = "system",
        position = "before_history",
        depth = 0,
        content = combinedContent,
        enabled = true
    )
}

object NarrativeStylePackCatalog {
    const val ENTRY_ID = "builtin-narrative-style-pack"
    const val STANDALONE_PRESET_ID = "standalone-narrative-style-pack"
    private const val ASSET_DIR = "prompt_packs/narrative_style"

    private val cache = ConcurrentHashMap<NarrativeStyleVariant, NarrativeStylePack>()

    fun load(
        context: Context,
        variant: NarrativeStyleVariant = NarrativeStyleVariant.DEFAULT
    ): NarrativeStylePack = cache.computeIfAbsent(variant) { v ->
        val appAssets = context.applicationContext.assets
        fun readAsset(fileName: String): String = runCatching {
            appAssets.open("$ASSET_DIR/$fileName").bufferedReader(Charsets.UTF_8).use { it.readText().trim() }
        }.getOrDefault("")

        val specs = listOf(
            Triple("a-v30", "🅰️", "色情叙事技法文风 V30（${v.shortLabel}）") to ("<Writing_style>" to v.assetFile),
            Triple("b1-v16", "🅱️1", "雌性肉体描写技法 V16") to ("<B1>" to "b1_body_v16.txt"),
            Triple("b2-v7", "🅱️2", "对白色情滤镜 V7") to ("<B2>" to "b2_dialogue_v7.txt"),
            Triple("b3-v8", "🅱️3", "词汇与短语规范 V8") to ("<B3>" to "b3_vocab_v8.txt")
        )
        val sections = specs.mapNotNull { (meta, source) ->
            val content = readAsset(source.second)
            if (content.isBlank()) null
            else NarrativeStyleSection(
                id = meta.first,
                badge = meta.second,
                title = meta.third,
                tag = source.first,
                content = content
            )
        }
        NarrativeStylePack(variant = v, sections = sections)
    }

    internal fun clearCache() {
        cache.clear()
    }
}
