package com.adong.adchat.update

import com.adong.adchat.data.withCancellableResponse
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Authenticator
import okhttp3.ConnectionSpec
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody

/** No chat client, profile headers, cookies, custom trust manager or shared connection pool.
 * Tests may inject a loopback transport. Both paths validate every logical URL before sending. */
internal class UpdateNetwork(client: OkHttpClient? = null) {
    private val http by lazy {
        (client?.newBuilder() ?: OkHttpClient.Builder().connectionSpecs(listOf(ConnectionSpec.MODERN_TLS)))
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .authenticator(Authenticator.NONE)
            .proxyAuthenticator(Authenticator.NONE)
            .cookieJar(CookieJar.NO_COOKIES)
            .cache(null)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    suspend fun fetchManifest(): ByteArray = withContext(Dispatchers.IO) {
        retry {
            get(null, 0L) { response ->
                if (response.code != 200 || response.header("Content-Range") != null) {
                    throw InvalidResponse("更新清单响应异常")
                }
                val body = checkedBody(response, MANIFEST_LIMIT, exact = false)
                val bytes = ByteArrayOutputStream()
                copyBounded(body, MANIFEST_LIMIT, exact = false) { buffer, count -> bytes.write(buffer, 0, count) }
                bytes.toByteArray()
            }
        }
    }

    /** The caller serializes writes per digest and verifies the entire APK before publishing it. */
    suspend fun download(release: UpdateRelease, partial: File, progress: (Long) -> Unit) =
        withContext(Dispatchers.IO) {
            if (!VERSION.matches(release.versionName) || release.apkBytes !in 1L..MAX_APK_BYTES) {
                throw InvalidResponse("安装包版本或大小无效")
            }
            var restart = false
            retry {
                val total = release.apkBytes
                val offset = partial.length().takeIf { !restart && it <= total } ?: 0L
                progress(offset)
                currentCoroutineContext().ensureActive()
                if (offset == total) return@retry
                get(release, offset) { response ->
                    if (response.code == 416 && offset > 0L) {
                        // Keep the prefix until a replacement 200 response passes all header checks.
                        restart = true
                        throw IOException("下载地址不支持当前断点")
                    }
                    val range = response.headers("Content-Range")
                    val start = when {
                        response.code == 200 && range.isEmpty() -> 0L
                        response.code == 206 && offset > 0L &&
                            range.singleOrNull().equals("bytes $offset-${total - 1}/$total", ignoreCase = true) -> offset
                        else -> throw InvalidResponse("安装包续传范围与清单不匹配")
                    }
                    val body = checkedBody(response, total - start, exact = true)
                    currentCoroutineContext().ensureActive()
                    localWrite { RandomAccessFile(partial, "rw") }.use { file ->
                        localWrite {
                            if (start == 0L) file.setLength(0L)
                            if (file.length() != start) throw InvalidResponse("本地下载进度已变化，请重试")
                            file.seek(start)
                        }
                        restart = false
                        if (start != offset) progress(start)
                        var written = start
                        var lastReport = 0L
                        try {
                            copyBounded(body, total - start, exact = true) { buffer, count ->
                                localWrite { file.write(buffer, 0, count) }
                                written += count
                                val now = System.nanoTime()
                                if (written < total && (lastReport == 0L || now - lastReport >= 100_000_000L)) {
                                    progress(written)
                                    lastReport = now
                                }
                            }
                        } catch (failure: InvalidResponse) {
                            // A chunked stream may send extra bytes after an exactly-sized prefix.
                            // Never let the next run mistake such a response for a completed file.
                            localWrite { file.setLength(start) }
                            throw failure
                        }
                        currentCoroutineContext().ensureActive()
                        localWrite { file.fd.sync() }
                        currentCoroutineContext().ensureActive()
                        progress(total)
                    }
                }
            }
        }

    private suspend fun <T : Any> get(
        release: UpdateRelease?,
        offset: Long,
        read: suspend (Response) -> T
    ): T {
        val initial = (release?.apkUrl ?: "$RELEASE_SITE/latest/download/$MANIFEST_NAME").toHttpUrl()
        var url = initial
        repeat(MAX_REDIRECTS + 1) { hop ->
            currentCoroutineContext().ensureActive()
            if (!trusted(url, release) || (hop == 0 && url.host != "github.com")) {
                throw InvalidResponse("更新地址不受信任")
            }
            val request = Request.Builder().url(url)
                .header("Accept-Encoding", "identity")
                .header("Cache-Control", "no-cache")
                .header("User-Agent", "Aster-Android-Updater")
                .apply { if (offset > 0L) header("Range", "bytes=$offset-") }
                .build()
            val call = http.newCall(request)
            call.timeout().timeout(if (release == null) 30L else 1800L, TimeUnit.SECONDS)
            val result = call.withCancellableResponse { response ->
                when (response.code) {
                    301, 302, 303, 307, 308 -> {
                        val location = response.headers("Location").singleOrNull()
                        if (hop == MAX_REDIRECTS || location == null || location.isBlank() || '\\' in location) {
                            throw InvalidResponse("更新地址跳转异常")
                        }
                        url = url.resolve(location) ?: throw InvalidResponse("更新地址无效")
                        null
                    }
                    404 -> if (release == null) throw FileNotFoundException("尚未发布更新清单")
                        else throw InvalidResponse("找不到该版本安装包")
                    408, 500, 502, 503, 504 -> throw IOException("更新服务暂不可用")
                    200, 206, 416 -> read(response)
                    else -> throw InvalidResponse("更新服务返回 HTTP ${response.code}")
                }
            }
            if (result != null) return result
        }
        throw InvalidResponse("更新地址跳转次数过多")
    }

    private fun trusted(url: HttpUrl, release: UpdateRelease?): Boolean {
        if (!url.isHttps || url.port != 443 || url.encodedUsername.isNotEmpty() ||
            url.encodedPassword.isNotEmpty() || url.fragment != null) return false
        // GitHub appends short-lived signed query parameters to CDN locations only.
        if (url.host in ASSET_HOSTS) return ASSET_PATH.matches(url.encodedPath)
        if (url.host != "github.com" || url.query != null) return false
        val path = url.encodedPathSegments
        if (path.size != 6 || !path[0].equals("adongshaln", true) || !path[1].equals("Aster", true) ||
            path[2] != "releases") return false
        if (release != null) return path[3] == "download" && path[4] == "v${release.versionName}" &&
            path[5] == release.apkName
        return path[5] == MANIFEST_NAME && (
            (path[3] == "latest" && path[4] == "download") ||
                (path[3] == "download" && path[4].startsWith("v") && VERSION.matches(path[4].drop(1)))
            )
    }

    private fun checkedBody(response: Response, limit: Long, exact: Boolean): ResponseBody {
        val body = response.body ?: throw InvalidResponse("更新响应为空")
        if (response.headers("Content-Encoding").any { !it.equals("identity", true) }) {
            throw InvalidResponse("更新文件编码不受支持")
        }
        val lengths = response.headers("Content-Length")
        if (lengths.isNotEmpty()) {
            val size = lengths.singleOrNull()?.toLongOrNull()
            if (size == null || size !in 0..limit || (exact && size != limit) || response.header("Transfer-Encoding") != null) {
                throw InvalidResponse("更新文件长度与预期不符")
            }
        }
        return body
    }

    private suspend fun copyBounded(
        body: ResponseBody,
        limit: Long,
        exact: Boolean,
        write: (ByteArray, Int) -> Unit
    ) {
        val input = body.byteStream()
        val buffer = ByteArray(32 * 1024)
        val context = currentCoroutineContext()
        var remaining = limit
        while (true) {
            context.ensureActive()
            val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining + 1L).toInt())
            context.ensureActive()
            if (count == -1) break
            if (count > remaining) throw InvalidResponse("更新文件超过允许大小")
            if (exact && count.toLong() == remaining) {
                // Do not leave a complete-looking partial if a chunked response stalls or is
                // cancelled before its terminator. Resume from the last confirmed write.
                if (input.read() != -1) throw InvalidResponse("更新文件超过允许大小")
                context.ensureActive()
                write(buffer, count)
                return
            }
            write(buffer, count)
            remaining -= count
        }
        if ((exact && remaining != 0L) || (body.contentLength() >= 0 && body.contentLength() != limit - remaining)) {
            throw EOFException("更新下载中断")
        }
    }

    private inline fun <T> localWrite(block: () -> T): T = try {
        block()
    } catch (failure: IOException) {
        // Disk errors leave a resumable prefix. Only malformed responses roll back a transfer.
        throw StorageFailure(failure)
    }

    private suspend fun <T> retry(block: suspend () -> T): T {
        var attempt = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            try {
                return block()
            } catch (failure: IOException) {
                currentCoroutineContext().ensureActive()
                when (failure) {
                    is InvalidResponse, is StorageFailure, is FileNotFoundException -> throw failure
                    is SSLException -> throw InvalidResponse("无法验证更新服务的安全连接")
                }
                if (++attempt >= 3) throw IOException("更新下载中断，请检查网络后重试")
                delay(attempt * 400L)
            }
        }
    }

    private class StorageFailure(cause: IOException) : IOException("更新文件写入失败，请检查存储空间", cause)
    private class InvalidResponse(message: String) : IOException(message)

    private companion object {
        const val MANIFEST_NAME = "aster-update.json"
        const val MANIFEST_LIMIT = 64L * 1024
        const val MAX_REDIRECTS = 5
        val VERSION = Regex("""[0-9]+\.[0-9]+\.[0-9]+""")
        val ASSET_HOSTS = setOf(
            "release-assets.githubusercontent.com", "objects.githubusercontent.com", "github-releases.githubusercontent.com"
        )
        val ASSET_PATH = Regex("""/(?:github-production-release-asset/)?[0-9]+/[a-zA-Z0-9._-]+""")
    }
}
