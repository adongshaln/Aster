package com.adong.adchat.media

import java.net.URI
import java.util.Locale

internal data class MediaLinks(
    val links: List<String> = emptyList(), val duplicates: Int = 0,
    val unsupported: Int = 0, val tooMany: Boolean = false
) {
    val multiple get() = links.size + duplicates + unsupported > 1
}

object MediaInputParser {
    internal const val MAX_QUEUE = 24
    private val divider = Regex("""[，、。；,;](?=(?:https?://|www\.))""", RegexOption.IGNORE_CASE)

    /** Pure inspection, deliberately separate from resolution. Keep query strings in the source only. */
    internal fun inspect(input: String): MediaLinks {
        if (input.length > 120_000) return MediaLinks(tooMany = true)
        var duplicates = 0
        var skipped = 0
        val urls = linkedSetOf<String>()
        for ((index, match) in urlPattern.findAll(input.replace(divider, " ")).withIndex()) {
            if (index >= 120) return MediaLinks(urls.toList(), duplicates, skipped, tooMany = true)
            val raw = match.value
            val source = if (raw.length <= 4096) parse(raw)?.sourceUrl else null
            if (source == null) skipped++
            else if (!urls.add(source)) duplicates++
        }
        return MediaLinks(urls.toList(), duplicates, skipped)
    }

    internal fun queueLabel(source: String): String = runCatching {
        val uri = URI(source)
        val host = uri.host.orEmpty().removePrefix("www.")
        val page = uri.rawPath.orEmpty().trimEnd('/').substringAfterLast('/').takeLast(42)
        listOf(host, page).filter { it.isNotBlank() }.joinToString(" · ").ifEmpty { "待处理链接" }
    }.getOrDefault("待处理链接")

    private val urlPattern = Regex("https?://[^\\s<>\\\"']+|www\\.[^\\s<>\\\"']+", RegexOption.IGNORE_CASE)
    private val directExtensions = setOf("mp4", "webm", "mov", "m4v", "m3u8")

    fun parse(input: String): MediaInput? {
        val url = normalizeUrl(input) ?: return null
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (uri.rawUserInfo != null || uri.scheme?.lowercase(Locale.ROOT) !in setOf("http", "https")) return null
        val host = uri.host?.lowercase(Locale.ROOT)?.removePrefix("www.") ?: return null

        val platform = when {
            host == "douyin.com" || host.endsWith(".douyin.com") || host == "iesdouyin.com" || host.endsWith(".iesdouyin.com") -> MediaPlatform.Douyin
            host == "twitter.com" || host.endsWith(".twitter.com") || host == "x.com" || host.endsWith(".x.com") -> MediaPlatform.Twitter
            host == "bilibili.com" || host.endsWith(".bilibili.com") || host == "b23.tv" || host.endsWith(".b23.tv") -> MediaPlatform.Bilibili
            extensionOf(uri.path.orEmpty()) in directExtensions -> MediaPlatform.Direct
            else -> return null
        }

        val id = when (platform) {
            MediaPlatform.Douyin -> Regex("(?:video|note|slides)/(\\d+)", RegexOption.IGNORE_CASE).find(url)?.groupValues?.getOrNull(1)
                ?: Regex("[?&](?:modal_id|aweme_id)=(\\d+)", RegexOption.IGNORE_CASE).find(url)?.groupValues?.getOrNull(1)
                ?: Regex("/(\\d{10,})").find(url)?.groupValues?.getOrNull(1)
            MediaPlatform.Twitter -> Regex("(?:status|statuses)/(\\d+)").find(url)?.groupValues?.getOrNull(1)
            MediaPlatform.Bilibili -> Regex("BV[0-9A-Za-z]{10}").find(url)?.value
                ?: Regex("(?:/video/)?av(\\d+)", RegexOption.IGNORE_CASE).find(url)?.groupValues?.getOrNull(1)
            MediaPlatform.Direct -> null
        } ?: "${platform.key}-${url.hashCode().toUInt().toString(16)}"

        return MediaInput(platform = platform, sourceUrl = url, mediaId = id)
    }

    fun normalizeUrl(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isBlank()) return null
        val candidate = (urlPattern.find(trimmed)?.value ?: trimmed)
            .trimEnd(')', ']', '}', ',', '，', '。', '!', '！', '?', '？', ';', '；')
        return when {
            candidate.startsWith("http://", true) || candidate.startsWith("https://", true) -> candidate
            candidate.startsWith("www.", true) -> "https://$candidate"
            else -> null
        }
    }

    fun extensionOf(path: String): String = path.substringAfterLast('/', "")
        .substringBefore('?')
        .substringAfterLast('.', "")
        .lowercase(Locale.ROOT)
}
