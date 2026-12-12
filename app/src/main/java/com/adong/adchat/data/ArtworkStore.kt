package com.adong.adchat.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import android.util.Base64
import android.util.Base64InputStream
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

class ArtworkStore(private val context: Context, private val collection: String = "artworks") {
    private val prefs = context.getSharedPreferences("adchat_$collection", Context.MODE_PRIVATE)
    private val imageDir by lazy { File(context.filesDir, collection).apply { mkdirs() } }
    private val downloadClient: OkHttpClient by lazy {
        SharedHttp.baseClient.newBuilder()
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    fun load(): List<GeneratedImage> = runCatching {
        val array = JSONArray(prefs.getString(KEY, "[]"))
        buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val source = item.optString("source")
                // A missing image must not silently erase its prompt and generation settings.
                if (source.isBlank()) continue
                add(GeneratedImage(
                    id = item.optLong("id", System.nanoTime()),
                    prompt = item.optString("prompt"),
                    source = source,
                    size = item.optString("size", "1024x1024"),
                    style = item.optString("style", "原始"),
                    profileName = item.optString("profileName"),
                    model = item.optString("model"),
                    seriesId = item.optString("seriesId"),
                    seriesIndex = item.optInt("seriesIndex"),
                    seriesTotal = item.optInt("seriesTotal"),
                    seriesTitle = item.optString("seriesTitle")
                ))
            }
        }
    }.getOrDefault(emptyList())

    fun save(images: List<GeneratedImage>) {
        val array = JSONArray()
        images.forEach { image ->
            array.put(JSONObject()
                .put("id", image.id)
                .put("prompt", image.prompt)
                .put("source", image.source)
                .put("size", image.size)
                .put("style", image.style)
                .put("profileName", image.profileName)
                .put("model", image.model)
                .put("seriesId", image.seriesId)
                .put("seriesIndex", image.seriesIndex)
                .put("seriesTotal", image.seriesTotal)
                .put("seriesTitle", image.seriesTitle))
        }
        // Saving the index must never evict an older original or a concurrent task's new file.
        check(prefs.edit().putString(KEY, array.toString()).commit()) { "作品记录未写入本机" }
    }

    fun cacheSource(source: String): String {
        if (!source.startsWith("data:") && !source.startsWith("https://") && !source.startsWith("http://")) return source
        val staging = File.createTempFile("artwork-", ".part", imageDir)
        try {
            writeSource(source, staging)
            val extension = originalFormat(staging, source).first
            val file = File(imageDir, "${staging.nameWithoutExtension}.$extension")
            check(!file.exists() && staging.renameTo(file)) { "无法保存原图" }
            return "file://${file.absolutePath}"
        } finally {
            if (staging.exists()) staging.delete()
        }
    }

    private fun originalFormat(file: File, source: String): Pair<String, String> {
        require(file.isFile && file.length() > 0L) { "原图为空或已失效" }
        val header = ByteArray(12)
        file.inputStream().use { input ->
            var offset = 0
            while (offset < header.size) {
                val count = input.read(header, offset, header.size - offset)
                if (count < 1) break
                offset += count
            }
        }
        return artworkFormat(header, source)
    }

    fun delete(image: GeneratedImage) {
        if (image.source.startsWith("file://")) runCatching {
            val file = File(image.source.removePrefix("file://"))
            if (file.canonicalFile.parentFile == imageDir.canonicalFile) file.delete()
        }
    }

    fun pruneCache(retainedSources: Set<String>) {
        if (collection != "chat-illustrations") return
        val retained = retainedSources.map { it.removePrefix("file://") }.toSet()
        // Leave recent files alone: a just-finished background job may not have persisted its reference yet.
        val cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)
        imageDir.listFiles()?.filter { it.isFile && it.lastModified() < cutoff && it.absolutePath !in retained }
            ?.forEach { runCatching { it.delete() } }
    }

    fun saveToGallery(image: GeneratedImage): String {
        if (image.source.startsWith("file://")) {
            return exportOriginal(image, File(image.source.removePrefix("file://")))
        }
        val staging = File.createTempFile("artwork-", ".part", context.cacheDir)
        return try {
            writeSource(image.source, staging)
            exportOriginal(image, staging)
        } finally {
            staging.delete()
        }
    }

    private fun exportOriginal(image: GeneratedImage, original: File): String {
        val (extension, mimeType) = originalFormat(original, image.source)
        val fileName = "Aster-${System.currentTimeMillis()}-${image.id}.$extension"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, mimeType)
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Aster")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("无法创建相册文件")
            try {
                context.contentResolver.openOutputStream(uri)?.use { output ->
                    original.inputStream().use { input -> input.copyTo(output) }
                } ?: error("无法写入相册")
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                check(context.contentResolver.update(uri, values, null, null) > 0) { "无法发布相册图片" }
            } catch (failure: Exception) {
                runCatching { context.contentResolver.delete(uri, null, null) }
                throw failure
            }
        } else {
            val dir = File(context.getExternalFilesDir(null), "Aster").apply { mkdirs() }
            val target = File(dir, fileName)
            val staging = File.createTempFile("export-", ".part", dir)
            try {
                original.inputStream().use { input -> staging.outputStream().use { output -> input.copyTo(output) } }
                check(staging.renameTo(target)) { "无法写入相册" }
            } finally {
                if (staging.exists()) staging.delete()
            }
        }
        return fileName
    }

    private fun writeSource(source: String, staging: File) {
        if (source.startsWith("data:")) {
            require("base64," in source) { "无法读取图片数据" }
            val encoded = source.substringAfter("base64,").byteInputStream(Charsets.US_ASCII)
            Base64InputStream(encoded, Base64.DEFAULT).use { input ->
                FileOutputStream(staging).use { output ->
                    input.copyTo(output)
                    output.fd.sync()
                }
            }
            return
        }
        require(source.startsWith("http://") || source.startsWith("https://")) { "无法读取图片数据" }
        val request = Request.Builder().url(source).get().build()
        repeat(2) { attempt ->
            try {
                downloadClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("图片下载失败：HTTP ${response.code}")
                    val body = response.body ?: throw IOException("图片下载返回空内容")
                    val type = body.contentType()
                    if (type?.type == "text" || type?.subtype == "json") throw IOException("图片链接已失效")
                    require(body.contentLength() <= MAX_IMAGE_BYTES) { "原图超过本机下载上限" }
                    // Do not keep a second full-resolution copy in the Android heap during download.
                    body.byteStream().use { input ->
                        FileOutputStream(staging).use { output ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            var total = 0L
                            while (true) {
                                val count = input.read(buffer)
                                if (count == -1) break
                                total += count
                                require(total <= MAX_IMAGE_BYTES) { "原图超过本机下载上限" }
                                output.write(buffer, 0, count)
                            }
                            output.fd.sync()
                        }
                    }
                }
                return
            } catch (error: IOException) {
                if (attempt > 0) throw error
                Thread.sleep(250)
            }
        }
    }

    private companion object {
        const val KEY = "artworks_v1"
        const val MAX_IMAGE_BYTES = 128L * 1024 * 1024
    }
}

/** Providers often return a temporary URL without an extension, or a mislabeled data URI. */
internal fun artworkFormat(bytes: ByteArray, source: String): Pair<String, String> {
    val prefix = String(bytes, 0, minOf(bytes.size, 12), Charsets.ISO_8859_1)
    return when {
        prefix.startsWith("\u00ff\u00d8\u00ff") -> "jpg" to "image/jpeg"
        prefix.startsWith("\u0089PNG") -> "png" to "image/png"
        prefix.startsWith("RIFF") && prefix.endsWith("WEBP") -> "webp" to "image/webp"
        prefix.startsWith("GIF8") -> "gif" to "image/gif"
        prefix.endsWith("ftypavif") -> "avif" to "image/avif"
        prefix.endsWith("ftypheic") -> "heic" to "image/heic"
        source.startsWith("data:image/jpeg") -> "jpg" to "image/jpeg"
        source.startsWith("data:image/webp") -> "webp" to "image/webp"
        else -> "png" to "image/png"
    }
}
