package com.adong.adchat.island

import android.graphics.Bitmap
import android.net.Uri
import com.adong.adchat.media.MediaInput
import com.adong.adchat.media.MediaInputParser
import com.adong.adchat.media.MediaPlatform
import java.util.Locale

/** 星岛下载完成卡片跳转主应用媒体下载历史页的 Intent 契约（供 Wave 2A 承接）。 */
const val ACTION_OPEN_MEDIA_HISTORY = "com.adong.adchat.ACTION_OPEN_MEDIA_HISTORY"
const val EXTRA_MEDIA_HISTORY_ID = "com.adong.adchat.EXTRA_MEDIA_HISTORY_ID"
const val EXTRA_MEDIA_LOCAL_PATH = "com.adong.adchat.EXTRA_MEDIA_LOCAL_PATH"

/**
 * 截屏选区 Bitmap 的线程安全引用计数租约：
 * 仅在 ScreenSelectionView 彻底卸载（destroy）且所有在途裁剪协程结束之后，才安全调用 bitmap.recycle()，
 * 根治主线程 onDraw 与后台 prepareScreenQuestion 并发访问已回收 Bitmap 的竞态崩溃。
 */
internal class ManagedBitmap(val bitmap: Bitmap) {
    private val lock = Any()
    private var refs = 1
    private var recycled = false

    val refCount: Int
        get() = synchronized(lock) { refs }

    val isReleased: Boolean
        get() = synchronized(lock) { refs <= 0 || recycled }

    fun retain(): Boolean = synchronized(lock) {
        if (refs <= 0 || recycled || bitmap.isRecycled) return false
        refs++
        true
    }

    fun release(): Boolean {
        val shouldRecycle = synchronized(lock) {
            if (refs <= 0) return false
            refs--
            if (refs == 0 && !recycled) {
                recycled = true
                true
            } else {
                false
            }
        }
        if (shouldRecycle && !bitmap.isRecycled) {
            bitmap.recycle()
        }
        return shouldRecycle
    }
}

/**
 * 灵动岛展示用的链接信息：原文短链、清洗后的规范链接、以及可直接跳转 App 的 deep link。
 */
data class IslandLink(
    val input: MediaInput,
    val originalUrl: String,
    val cleanedUrl: String,
    val deepLink: String
) {
    val platform: MediaPlatform get() = input.platform
    val displayName: String get() = input.platform.displayName
}

object IslandLinkParser {

    private val douyinHosts = hashSetOf("douyin.com", "iesdouyin.com")
    private val biliHosts = hashSetOf("bilibili.com", "b23.tv")
    private val twitterHosts = hashSetOf("twitter.com", "x.com")

    private val trackingKeys = hashSetOf(
        "share_medium", "share_source", "share_token", "tt_from",
        "utm_source", "utm_medium", "utm_campaign", "utm_content", "utm_term",
        "from", "from_spm", "spm_id_from", "referfrom", "refer_flag", "is_from_webapp",
        "with_sec_did", "mstoken", "a_biaoti", "a_type", "chgd_source"
    )

    /** 从分享文本中解析出可展示的链接；不识别的文本返回 null。 */
    fun parse(sharedText: String): IslandLink? {
        val input = MediaInputParser.parse(sharedText) ?: return null
        if (input.platform == MediaPlatform.Direct) return null
        val url = input.sourceUrl
        val cleaned = if (isShortLink(url)) url else clean(url) ?: url
        return IslandLink(
            input = input,
            originalUrl = url,
            cleanedUrl = cleaned,
            deepLink = deepLinkFor(input, cleaned)
        )
    }

    fun isShortLink(url: String): Boolean {
        val host = hostOf(url) ?: return false
        return host == "v.douyin.com" || host == "b23.tv" || host == "t.co"
    }

    fun isSupported(url: String): Boolean {
        val host = hostOf(url) ?: return false
        return host.endsWithAnyOf(douyinHosts) || host.endsWithAnyOf(biliHosts) || host.endsWithAnyOf(twitterHosts)
    }

    /** 短链 302 后落到真实页面时，重新构造清洗结果。 */
    fun resolveExpanded(original: IslandLink, expandedUrl: String): IslandLink? {
        if (!isSupported(expandedUrl)) return null
        val cleaned = clean(expandedUrl) ?: expandedUrl
        val input = MediaInputParser.parse(cleaned) ?: return null
        return original.copy(input = input, cleanedUrl = cleaned, deepLink = deepLinkFor(input, cleaned))
    }

    /** 去掉追踪参数并统一为适合直接访问的规范形式。 */
    fun clean(url: String): String? {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return null
        val builder = uri.buildUpon().clearQuery()
        var kept = 0
        uri.queryParameterNames
            ?.filter { it.lowercase(Locale.ROOT) !in trackingKeys }
            ?.forEach { name ->
                uri.getQueryParameters(name).forEach { value ->
                    builder.appendQueryParameter(name, value)
                    kept++
                }
            }
        if (kept == 0) builder.clearQuery()
        return builder.build().toString()
    }

    private fun deepLinkFor(input: MediaInput, cleanedUrl: String): String = when (input.platform) {
        MediaPlatform.Douyin -> "snssdk1128://aweme/detail/${input.mediaId}?needQueryLog=0"
        MediaPlatform.Bilibili -> "bilibili://video/${input.mediaId}"
        MediaPlatform.Twitter -> cleanedUrl
        MediaPlatform.Direct -> cleanedUrl
    }

    private fun hostOf(url: String): String? = runCatching { checkedHttpUrl(url).host }.getOrNull()

    private fun String.endsWithAnyOf(suffixes: Set<String>): Boolean =
        suffixes.any { this == it || this.endsWith(".$it") }
}
