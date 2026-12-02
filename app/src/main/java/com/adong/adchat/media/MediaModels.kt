package com.adong.adchat.media

import androidx.compose.runtime.Immutable
import java.io.File
import java.util.UUID

enum class MediaPlatform(val key: String, val displayName: String) {
    Douyin("douyin", "抖音"),
    Twitter("twitter", "X"),
    Bilibili("bilibili", "B站"),
    Direct("direct", "直链");

    companion object {
        fun fromKey(value: String): MediaPlatform = entries.firstOrNull { it.key == value } ?: Douyin
    }
}

data class MediaInput(
    val platform: MediaPlatform,
    val sourceUrl: String,
    val mediaId: String
)

@Immutable
data class MediaVariant(
    val id: String,
    val label: String,
    val mediaUrl: String,
    val mimeType: String = "video/mp4",
    val fileExtension: String = "mp4",
    val fileSize: Long = 0L,
    val fallbackMediaUrl: String = "",
    val audioUrl: String = "",
    val fallbackAudioUrl: String = "",
    val imageUrls: List<String> = emptyList(),
    val motionVideoUrls: List<String> = emptyList(),
    val prefersWatermarkFree: Boolean = false,
    val variantReferer: String? = null,
    val variantUserAgent: String? = null
)

@Immutable
data class ResolvedMedia(
    val videoId: String,
    val title: String,
    val author: String = "",
    val thumbnailUrl: String = "",
    val thumbnailFallbackUrl: String = "",
    val mediaUrl: String,
    val sourceUrl: String,
    val referer: String,
    val userAgent: String,
    val cookieHeader: String = "",
    val compatibilityMediaUrl: String = "",
    val audioUrl: String = "",
    val compatibilityAudioUrl: String = "",
    val imageUrls: List<String> = emptyList(),
    val motionVideoUrls: List<String> = emptyList(),
    val prefersWatermarkFree: Boolean = false,
    val platform: MediaPlatform = MediaPlatform.Douyin,
    val qualityLabel: String = "",
    val mimeType: String = "video/mp4",
    val fileExtension: String = "mp4",
    val expectedFileSize: Long = 0L,
    val availableVariants: List<MediaVariant> = emptyList()
) {
    fun selectVariant(id: String): ResolvedMedia {
        val variant = availableVariants.firstOrNull { it.id == id } ?: return this
        return copy(
            mediaUrl = variant.mediaUrl,
            compatibilityMediaUrl = variant.fallbackMediaUrl,
            audioUrl = variant.audioUrl,
            compatibilityAudioUrl = variant.fallbackAudioUrl,
            imageUrls = variant.imageUrls,
            motionVideoUrls = variant.motionVideoUrls,
            prefersWatermarkFree = variant.prefersWatermarkFree,
            referer = variant.variantReferer ?: referer,
            userAgent = variant.variantUserAgent ?: userAgent,
            qualityLabel = variant.label,
            mimeType = variant.mimeType,
            fileExtension = variant.fileExtension,
            expectedFileSize = variant.fileSize
        )
    }
}

data class DouyinResolveRequest(
    val token: Long,
    val link: DouyinLink,
    val message: String = "正在建立安全解析环境"
)

@Immutable
data class MediaDownloadRecord(
    val id: String = UUID.randomUUID().toString(),
    val videoId: String,
    val title: String,
    val author: String = "",
    val thumbnailUrl: String = "",
    val thumbnailFallbackUrl: String = "",
    val sourceUrl: String,
    val filePath: String,
    val galleryUri: String = "",
    val fileSize: Long,
    val watermarkFree: Boolean = false,
    val platform: MediaPlatform = MediaPlatform.Douyin,
    val qualityLabel: String = "",
    val mimeType: String = "video/mp4",
    val fileExtension: String = "mp4",
    val createdAt: Long = System.currentTimeMillis()
)

@Immutable
data class MediaDownloadProgress(
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val bytesPerSecond: Long = 0L,
    val connectionCount: Int = 1
) {
    val fraction: Float
        get() = if (totalBytes > 0L) {
            (downloadedBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }
}

class ExpiredMediaUrlException(message: String) : Exception(message)

/** 由视频下载记录派生 GIF 产物记录：产物落在同目录，文件名加 _gif 后缀。 */
fun MediaDownloadRecord.asGifRecord(gifFile: File, fileSize: Long): MediaDownloadRecord = copy(
    id = UUID.randomUUID().toString(),
    title = "$title (GIF)",
    thumbnailUrl = "",
    thumbnailFallbackUrl = "",
    filePath = gifFile.absolutePath,
    galleryUri = "",
    fileSize = fileSize,
    mimeType = "image/gif",
    fileExtension = "gif",
    qualityLabel = "",
    createdAt = System.currentTimeMillis()
)
