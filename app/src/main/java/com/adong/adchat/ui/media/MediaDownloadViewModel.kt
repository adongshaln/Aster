package com.adong.adchat.ui.media

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.adong.adchat.media.BilibiliTvAuthStore
import com.adong.adchat.media.BilibiliTvSession
import com.adong.adchat.media.DouyinResolveRequest
import com.adong.adchat.media.DouyinUrlParser
import com.adong.adchat.media.ExpiredMediaUrlException
import com.adong.adchat.media.MediaDownloadProgress
import com.adong.adchat.media.MediaDownloadRecord
import com.adong.adchat.media.MediaDownloadStore
import com.adong.adchat.media.MediaFileDownloader
import com.adong.adchat.media.MediaGallerySaveResult
import com.adong.adchat.media.MediaGallerySaver
import com.adong.adchat.media.MediaInputParser
import com.adong.adchat.media.MediaPlatform
import com.adong.adchat.media.RemoteMediaResolver
import com.adong.adchat.media.ResolvedMedia
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class MediaWorkspacePhase {
    Idle,
    Resolving,
    Verification,
    Ready,
    Downloading,
    Error
}

@Immutable
data class MediaDownloadUiState(
    val input: String = "",
    val detectedPlatform: MediaPlatform? = null,
    val phase: MediaWorkspacePhase = MediaWorkspacePhase.Idle,
    val resolveRequest: DouyinResolveRequest? = null,
    val resolverMessage: String = "",
    val resolvedMedia: ResolvedMedia? = null,
    val downloadProgress: MediaDownloadProgress = MediaDownloadProgress(),
    val downloads: List<MediaDownloadRecord> = emptyList(),
    val queuedLinks: List<String> = emptyList(),
    val rememberQueue: Boolean = false,
    val resolveNext: Boolean = false,
    val canRetryDownload: Boolean = false,
    val errorMessage: String = "",
    val savingToGallery: Boolean = false,
    val galleryPermissionRecordId: String? = null,
    val notice: String? = null,
    val biliSession: BilibiliTvSession? = null
)

class MediaDownloadViewModel(application: Application) : AndroidViewModel(application) {
    private val store by lazy { MediaDownloadStore(application) }
    private val biliAuthStore by lazy { BilibiliTvAuthStore(application) }
    private val downloaderLazy = lazy { MediaFileDownloader(application) }
    private val downloader: MediaFileDownloader get() = downloaderLazy.value
    private val gallerySaver by lazy { MediaGallerySaver(application) }
    private val remoteResolver by lazy {
        RemoteMediaResolver(
            biliAuthProvider = { BilibiliTvAuthStore.currentSession(application) }
        )
    }
    private val historyWriteMutex = Mutex()
    private var historyMutationSequence = 0L
    private var requestSequence = 0L
    private var resolveJob: Job? = null
    private var downloadJob: Job? = null
    private var pendingAutoDownload = false
    private var automaticRefreshAttempts = 0
    private var loaded = false
    private var refreshQuality: String? = null
    private val queuePreferences by lazy {
        getApplication<Application>().getSharedPreferences("aster_media_queue", 0)
    }

    var state = mutableStateOf(MediaDownloadUiState())
        private set

    internal val queuedSharedTextForTesting: String? get() = state.value.queuedLinks.firstOrNull()

    @VisibleForTesting
    internal fun setStateForTesting(transform: MediaDownloadUiState.() -> MediaDownloadUiState) {
        update(transform)
    }

    /** Idempotent entry point called when opening MediaDownloadScreen or accepting shared links. */
    fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val remember = queuePreferences.getBoolean("remember", false)
        val stored = if (remember) queuePreferences.getString("links", "").orEmpty() else ""
        val restored = MediaInputParser.inspect(stored).links.take(MediaInputParser.MAX_QUEUE)
        update { copy(rememberQueue = remember, queuedLinks = (queuedLinks + restored).distinct().take(MediaInputParser.MAX_QUEUE)) }
        refreshHistory()
    }

    fun refreshHistory() {
        loaded = true
        val snapshotVersion = historyMutationSequence
        viewModelScope.launch {
            val (records, biliSession) = withContext(Dispatchers.IO) {
                val loadedRecords = store.load().filter { File(it.filePath).exists() }
                val loadedBili = biliAuthStore.load()
                BilibiliTvAuthStore.updateCachedSession(loadedBili)
                loadedRecords to loadedBili
            }
            update {
                copy(
                    downloads = if (historyMutationSequence == snapshotVersion) records else downloads,
                    biliSession = biliSession
                )
            }
        }
    }

    fun onBilibiliAuthorized(session: BilibiliTvSession) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                biliAuthStore.save(session)
                BilibiliTvAuthStore.updateCachedSession(session)
            }
            val shouldRefreshBili = state.value.phase == MediaWorkspacePhase.Ready &&
                state.value.resolvedMedia?.platform == MediaPlatform.Bilibili
            update {
                copy(
                    biliSession = session,
                    notice = "已连接 ${session.uname} · 已解锁 ${session.vipLabel}"
                )
            }
            if (shouldRefreshBili) resolve()
        }
    }

    fun logoutBilibili() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                biliAuthStore.clear()
                BilibiliTvAuthStore.updateCachedSession(null)
            }
            val shouldRefreshBili = state.value.phase == MediaWorkspacePhase.Ready &&
                state.value.resolvedMedia?.platform == MediaPlatform.Bilibili
            update {
                copy(
                    biliSession = null,
                    notice = "已退出 B 站授权"
                )
            }
            if (shouldRefreshBili) resolve()
        }
    }

    fun updateInput(value: String) {
        if (state.value.phase == MediaWorkspacePhase.Downloading || value == state.value.input) return
        val detected = MediaInputParser.parse(value)?.platform
        // A source edit invalidates the result and any pending callbacks for the old URL.
        requestSequence++
        resolveJob?.cancel()
        pendingAutoDownload = false
        refreshQuality = null
        update {
            copy(
                input = value,
                detectedPlatform = detected,
                errorMessage = "",
                canRetryDownload = false,
                resolvedMedia = null,
                resolveRequest = null,
                resolverMessage = "",
                downloadProgress = MediaDownloadProgress(),
                phase = MediaWorkspacePhase.Idle
            )
        }
    }

    fun acceptSharedText(value: String) {
        val trimmed = value.trim()
        if (trimmed.isBlank()) return
        ensureLoaded()
        if (state.value.phase in setOf(MediaWorkspacePhase.Downloading, MediaWorkspacePhase.Resolving, MediaWorkspacePhase.Verification)) {
            val url = MediaInputParser.parse(trimmed)?.sourceUrl ?: return showNotice("未识别出支持的媒体链接")
            update {
                if (url in queuedLinks || url == MediaInputParser.normalizeUrl(input)) {
                    copy(notice = "该链接已在处理中")
                } else if (queuedLinks.size >= MediaInputParser.MAX_QUEUE || url.length > 4096) {
                    copy(notice = "待处理链接已满，或链接过长")
                } else {
                    val action = if (phase == MediaWorkspacePhase.Downloading) "正在下载" else "正在解析"
                    copy(queuedLinks = queuedLinks + url, notice = "$action，另有 ${queuedLinks.size + 1} 个链接待解析")
                }
            }
            return
        }
        removeQueuedLink(MediaInputParser.normalizeUrl(trimmed) ?: trimmed)
        updateInput(trimmed)
        resolve()
    }

    fun queueLinks(value: String, clearInput: Boolean = false) {
        ensureLoaded()
        val batch = MediaInputParser.inspect(value)
        if (batch.tooMany || batch.links.isEmpty()) {
            showNotice(if (batch.tooMany) "文字或链接太多，请分批添加" else "没有找到支持的媒体链接")
            return
        }
        val current = state.value
        val active = if (current.phase != MediaWorkspacePhase.Idle) MediaInputParser.normalizeUrl(current.input) else null
        val unique = batch.links.filterNot { it == active || it in current.queuedLinks }
        val additions = unique.take((MediaInputParser.MAX_QUEUE - current.queuedLinks.size).coerceAtLeast(0))
        val skipped = unique.size - additions.size
        if (clearInput && skipped == 0 && current.phase == MediaWorkspacePhase.Idle && value == current.input) updateInput("")
        update {
            copy(queuedLinks = queuedLinks + additions, notice = when {
                skipped > 0 -> "队列最多 24 条，已添加 ${additions.size} 条，还有 $skipped 条未添加"
                additions.isEmpty() -> "链接已在队列中或正在处理"
                else -> "已添加 ${additions.size} 条待处理链接"
            })
        }
    }

    fun prioritize(url: String) {
        update { if (url in queuedLinks) copy(queuedLinks = listOf(url) + (queuedLinks - url)) else this }
    }

    fun rememberQueue(enabled: Boolean) {
        update { copy(rememberQueue = enabled) }
    }

    fun resolveNext(enabled: Boolean) {
        update { copy(resolveNext = enabled) }
    }

    fun clearQueue() {
        update { copy(queuedLinks = emptyList(), resolveNext = false) }
    }

    fun removeQueuedLink(url: String) {
        update { copy(queuedLinks = queuedLinks - url) }
    }

    fun retry() {
        if (state.value.phase != MediaWorkspacePhase.Error) return
        if (state.value.canRetryDownload && state.value.resolvedMedia != null) startDownload() else resolve()
    }

    fun resolve() {
        if (state.value.phase == MediaWorkspacePhase.Downloading) {
            update { copy(notice = "当前正在下载，请等待完成或取消后再解析") }
            return
        }
        if (!pendingAutoDownload) automaticRefreshAttempts = 0
        // Invalidate the previous page/HTTP callbacks even when the new input is invalid.
        requestSequence += 1L
        resolveJob?.cancel()
        resolveJob = null
        val input = MediaInputParser.parse(state.value.input)
        if (input == null) {
            pendingAutoDownload = false
            update {
                copy(
                    phase = MediaWorkspacePhase.Error,
                    errorMessage = "无法识别链接，请使用抖音、X、B站或视频直链",
                    detectedPlatform = null,
                    resolveRequest = null,
                    resolvedMedia = null
                )
            }
            return
        }

        if (input.platform == MediaPlatform.Douyin) {
            val link = DouyinUrlParser.parse(input.sourceUrl)
            if (link == null) {
                update { copy(phase = MediaWorkspacePhase.Error, errorMessage = "抖音链接已失效或格式不正确") }
                return
            }
            update {
                copy(
                    phase = MediaWorkspacePhase.Resolving,
                    detectedPlatform = input.platform,
                    resolveRequest = DouyinResolveRequest(
                        token = requestSequence,
                        link = link,
                        message = if (pendingAutoDownload) "地址已过期，正在刷新" else "正在安全解析"
                    ),
                    resolverMessage = "正在读取播放器",
                    resolvedMedia = null,
                    downloadProgress = MediaDownloadProgress(),
                    errorMessage = ""
                )
            }
            return
        }

        val activeToken = requestSequence
        update {
            copy(
                phase = MediaWorkspacePhase.Resolving,
                detectedPlatform = input.platform,
                resolveRequest = null,
                resolverMessage = if (pendingAutoDownload) "地址已过期，正在刷新" else "正在解析 ${input.platform.displayName}",
                resolvedMedia = null,
                downloadProgress = MediaDownloadProgress(),
                errorMessage = ""
            )
        }
        resolveJob = viewModelScope.launch {
            try {
                val maxAttempts = if (input.platform == MediaPlatform.Bilibili) BILIBILI_RESOLVE_ATTEMPTS else 1
                var lastError: Exception? = null
                var media: ResolvedMedia? = null
                repeat(maxAttempts) { attempt ->
                    if (media != null) return@repeat
                    try {
                        media = remoteResolver.resolve(input) { message ->
                            viewModelScope.launch(Dispatchers.Main.immediate) {
                                onResolverProgress(message, activeToken)
                            }
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        lastError = error
                        if (attempt < maxAttempts - 1) {
                            onResolverProgress("B 站接口波动，正在自动重试 ${attempt + 2}/$maxAttempts", activeToken)
                            delay(BILIBILI_RETRY_DELAY_MS * (attempt + 1L))
                        }
                    }
                }
                val resolved = media ?: throw lastError ?: IllegalStateException("解析失败")
                onResolved(resolved, activeToken)
            } catch (_: CancellationException) {
                if (requestSequence == activeToken) update { copy(phase = MediaWorkspacePhase.Idle, resolverMessage = "") }
            } catch (error: Exception) {
                onResolveFailed(error.message ?: "解析失败，请稍后重试", activeToken)
            }
        }
    }

    private fun acceptsResolverCallback(token: Long): Boolean = token == requestSequence &&
        state.value.phase in setOf(MediaWorkspacePhase.Resolving, MediaWorkspacePhase.Verification)

    fun onResolverProgress(message: String, token: Long) {
        if (!acceptsResolverCallback(token)) return
        update { copy(resolverMessage = message) }
    }

    fun onVerificationRequired(message: String, token: Long) {
        if (!acceptsResolverCallback(token)) return
        update {
            if (phase != MediaWorkspacePhase.Resolving && phase != MediaWorkspacePhase.Verification) this
            else copy(phase = MediaWorkspacePhase.Verification, resolverMessage = message)
        }
    }

    fun onResolved(media: ResolvedMedia, token: Long) {
        if (!acceptsResolverCallback(token)) return
        val requestedQuality = refreshQuality
        val sameVariant = media.availableVariants.firstOrNull { it.label == requestedQuality }
        val resolved = sameVariant?.let { media.selectVariant(it.id) } ?: media
        val qualityChanged = !requestedQuality.isNullOrBlank() && resolved.qualityLabel != requestedQuality
        val shouldAutoDownload = pendingAutoDownload && !qualityChanged
        pendingAutoDownload = false
        refreshQuality = null
        update {
            copy(
                phase = MediaWorkspacePhase.Ready,
                detectedPlatform = media.platform,
                resolveRequest = null,
                resolverMessage = "解析完成",
                resolvedMedia = resolved,
                canRetryDownload = false,
                notice = if (qualityChanged) "先前选择的清晰度已不可用，请重新选择" else notice,
                errorMessage = ""
            )
        }
        if (shouldAutoDownload) startDownload()
    }

    fun onResolveFailed(message: String, token: Long) {
        if (!acceptsResolverCallback(token)) return
        pendingAutoDownload = false
        refreshQuality = null
        update {
            copy(
                phase = MediaWorkspacePhase.Error,
                canRetryDownload = false,
                resolveRequest = null,
                resolvedMedia = null,
                errorMessage = message
            )
        }
    }

    fun cancelResolve() {
        requestSequence += 1L
        resolveJob?.cancel(CancellationException("User cancelled media resolution"))
        resolveJob = null
        pendingAutoDownload = false
        refreshQuality = null
        update {
            copy(
                phase = MediaWorkspacePhase.Idle,
                resolveRequest = null,
                resolverMessage = "",
                errorMessage = ""
            )
        }
    }

    fun selectVariant(id: String) {
        if (state.value.phase == MediaWorkspacePhase.Downloading) return
        update { copy(resolvedMedia = resolvedMedia?.selectVariant(id)) }
    }

    fun startDownload() {
        val media = state.value.resolvedMedia ?: return
        if (downloadJob?.isActive == true) return
        downloadJob = viewModelScope.launch {
            var succeeded = false
            update {
                copy(
                    phase = MediaWorkspacePhase.Downloading,
                    canRetryDownload = false,
                    downloadProgress = MediaDownloadProgress(),
                    savingToGallery = false,
                    errorMessage = ""
                )
            }
            try {
                val record = downloader.download(media) { progress ->
                    withContext(Dispatchers.Main.immediate) { update { copy(downloadProgress = progress) } }
                }
                withContext(NonCancellable) {
                    update {
                        copy(
                            savingToGallery = true,
                            downloadProgress = MediaDownloadProgress(record.fileSize, record.fileSize, 0L)
                        )
                    }
                    val galleryResult = runCatching { gallerySaver.save(record) }
                        .getOrElse { MediaGallerySaveResult.Failed(it.message ?: "无法写入系统相册") }
                    val storedRecord = when (galleryResult) {
                        is MediaGallerySaveResult.Saved -> record.copy(galleryUri = galleryResult.uri)
                        else -> record
                    }
                    writeRecord(storedRecord)
                    succeeded = true
                    automaticRefreshAttempts = 0
                    update {
                        copy(
                            phase = MediaWorkspacePhase.Ready,
                            downloadProgress = MediaDownloadProgress(record.fileSize, record.fileSize, 0L),
                            savingToGallery = false,
                            galleryPermissionRecordId = if (galleryResult is MediaGallerySaveResult.PermissionRequired) record.id else null,
                            notice = when (galleryResult) {
                                is MediaGallerySaveResult.Saved -> if (record.watermarkFree) "无水印视频已保存到相册" else "视频已保存到相册"
                                is MediaGallerySaveResult.PermissionRequired -> "视频已下载，请允许写入相册"
                                is MediaGallerySaveResult.Failed -> "视频已下载，相册保存失败"
                            }
                        )
                    }
                }
            } catch (_: CancellationException) {
                update {
                    copy(
                        phase = if (resolvedMedia != null) MediaWorkspacePhase.Ready else MediaWorkspacePhase.Idle,
                        downloadProgress = MediaDownloadProgress(),
                        savingToGallery = false,
                        notice = "下载已取消"
                    )
                }
            } catch (_: ExpiredMediaUrlException) {
                if (automaticRefreshAttempts < MAX_AUTOMATIC_REFRESHES) {
                    automaticRefreshAttempts += 1
                    pendingAutoDownload = true
                    refreshQuality = media.qualityLabel
                    update { copy(phase = MediaWorkspacePhase.Ready, savingToGallery = false) }
                    resolve()
                } else {
                    pendingAutoDownload = false
                    update { copy(phase = MediaWorkspacePhase.Error, savingToGallery = false, errorMessage = "视频地址反复失效，请重新解析") }
                }
            } catch (error: Exception) {
                update { copy(phase = MediaWorkspacePhase.Error, canRetryDownload = true,
                    savingToGallery = false, errorMessage = error.message ?: "下载失败，请检查网络") }
            } finally {
                // Preserve the failed task and queue until the user chooses retry or the next link.
                if (succeeded && state.value.resolveNext) state.value.queuedLinks.firstOrNull()?.let(::acceptSharedText)
            }
        }
    }

    fun onGalleryPermissionResult(granted: Boolean) {
        val recordId = state.value.galleryPermissionRecordId ?: return
        val record = state.value.downloads.firstOrNull { it.id == recordId }
        update { copy(galleryPermissionRecordId = null) }
        if (!granted || record == null) {
            update { copy(notice = if (granted) "找不到待保存的视频" else "视频已下载，未获得相册权限") }
            return
        }
        viewModelScope.launch {
            val result = gallerySaver.save(record)
            if (result is MediaGallerySaveResult.Saved) {
                val updatedRecord = record.copy(galleryUri = result.uri)
                writeRecord(updatedRecord)
                update { copy(notice = if (record.isGif()) "GIF 已保存到相册" else "视频已保存到相册") }
            } else {
                update { copy(notice = if (record.isGif()) "GIF 已生成，相册保存失败" else "视频已下载，相册保存失败") }
            }
        }
    }

    /** Adds a locally generated media file to the shared download history. */
    fun addDownloadRecord(record: MediaDownloadRecord) {
        persistRecord(record)
    }

    /** Persists a history update, such as the gallery URI after saving a GIF. */
    fun updateDownloadRecord(record: MediaDownloadRecord) {
        persistRecord(record)
    }

    fun showNotice(message: String) {
        update { copy(notice = message) }
    }

    private fun persistRecord(record: MediaDownloadRecord) {
        viewModelScope.launch {
            try {
                writeRecord(record)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                update { copy(notice = error.message ?: "无法更新媒体历史") }
            }
        }
    }

    private suspend fun writeRecord(record: MediaDownloadRecord): List<MediaDownloadRecord> {
        historyMutationSequence++
        return historyWriteMutex.withLock {
            val records = withContext(Dispatchers.IO) { store.add(record) }
            update { copy(downloads = records) }
            records
        }
    }

    fun cancelDownload() {
        if (state.value.savingToGallery) {
            update { copy(notice = "正在写入系统相册，请稍候") }
            return
        }
        downloadJob?.cancel(CancellationException("User cancelled media download"))
        if (downloaderLazy.isInitialized()) downloader.cancel()
    }

    fun saveRecordToGallery(record: MediaDownloadRecord) {
        viewModelScope.launch {
            val file = File(record.filePath)
            if (!file.exists()) {
                update { copy(notice = "本地文件不存在") }
                return@launch
            }
            when (val result = gallerySaver.save(record)) {
                is MediaGallerySaveResult.Saved -> {
                    val updated = record.copy(galleryUri = result.uri)
                    writeRecord(updated)
                    update { copy(notice = if (record.isGif()) "GIF 已保存到相册" else "视频已保存到相册") }
                }
                MediaGallerySaveResult.PermissionRequired -> {
                    update { copy(galleryPermissionRecordId = record.id, notice = "请允许写入相册权限") }
                }
                is MediaGallerySaveResult.Failed -> {
                    update { copy(notice = result.reason.ifBlank { "相册保存失败" }) }
                }
            }
        }
    }

    fun removeDownload(id: String, deleteFile: Boolean = true) {
        viewModelScope.launch {
            try {
                historyMutationSequence++
                historyWriteMutex.withLock {
                    withContext(Dispatchers.IO) { store.remove(id, deleteFile) }
                        .also { next ->
                            update { copy(downloads = next, notice = when {
                                next.any { it.id == id } -> "未能删除文件，记录已保留"
                                deleteFile -> "文件已删除"
                                else -> "记录已移除"
                            }) }
                        }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                update { copy(notice = error.message ?: "无法删除媒体记录") }
            }
        }
    }

    fun removeDownloads(ids: Set<String>, deleteFiles: Boolean = true) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            try {
                historyMutationSequence++
                historyWriteMutex.withLock {
                    val next = withContext(Dispatchers.IO) { store.removeAll(ids, deleteFiles) }
                    val retained = next.count { it.id in ids }
                    update {
                        copy(
                            downloads = next,
                            notice = when {
                                retained > 0 -> "$retained 个文件未能删除，对应记录已保留"
                                deleteFiles -> "已删除 ${ids.size} 个文件"
                                else -> "已移除 ${ids.size} 条记录"
                            }
                        )
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                update { copy(notice = error.message ?: "批量删除失败") }
            }
        }
    }

    fun openDownload(record: MediaDownloadRecord) {
        val context = getApplication<Application>()
        val file = File(record.filePath)
        if (!file.exists()) {
            update { copy(notice = "本地文件不存在") }
            return
        }
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, record.mimeType)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
        }.onFailure { error ->
            val message = when (error) {
                is ActivityNotFoundException -> "没有可播放该格式的应用"
                is IllegalArgumentException -> "无法打开该路径的文件"
                else -> error.message?.takeIf(String::isNotBlank) ?: "无法打开文件"
            }
            update { copy(notice = message) }
        }
    }

    fun shareDownload(record: MediaDownloadRecord) {
        val context = getApplication<Application>()
        val file = File(record.filePath)
        if (!file.exists()) {
            update { copy(notice = "本地文件不存在") }
            return
        }
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = record.mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TITLE, record.title)
                clipData = ClipData.newUri(context.contentResolver, record.title, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(send, if (record.isGif()) "分享 GIF" else "分享视频").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = send.clipData
            }
            context.startActivity(chooser)
        }.onFailure { error ->
            val message = when (error) {
                is ActivityNotFoundException -> "没有可分享该文件的应用"
                is IllegalArgumentException -> "无法分享该路径的文件"
                else -> error.message?.takeIf(String::isNotBlank) ?: "分享失败，请重试"
            }
            update { copy(notice = message) }
        }
    }

    fun consumeNotice() {
        update { copy(notice = null) }
    }

    private inline fun update(block: MediaDownloadUiState.() -> MediaDownloadUiState) {
        val before = state.value
        val after = before.block()
        state.value = after
        if (before.rememberQueue != after.rememberQueue || after.rememberQueue && before.queuedLinks != after.queuedLinks) {
            val editor = queuePreferences.edit().putBoolean("remember", after.rememberQueue)
            if (after.rememberQueue && after.queuedLinks.isNotEmpty()) editor.putString("links", after.queuedLinks.joinToString("\n"))
            else editor.remove("links")
            editor.apply()
        }
    }

    private fun MediaDownloadRecord.isGif(): Boolean =
        mimeType.equals("image/gif", ignoreCase = true) || fileExtension.equals("gif", ignoreCase = true)

    override fun onCleared() {
        resolveJob?.cancel()
        if (downloaderLazy.isInitialized()) downloader.cancel()
        super.onCleared()
    }

    private companion object {
        const val MAX_AUTOMATIC_REFRESHES = 2
        const val BILIBILI_RESOLVE_ATTEMPTS = 3
        const val BILIBILI_RETRY_DELAY_MS = 650L
    }
}
