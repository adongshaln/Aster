package com.adong.adchat.island

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import com.adong.adchat.ui.components.safeCopyText
import com.adong.adchat.ui.markdown.stripNameMarks
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.CalendarContract
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.Surface
import android.view.View
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.adong.adchat.MainActivity
import com.adong.adchat.data.ChatMessage
import com.adong.adchat.data.THEME_FAMILY_PAPER
import com.adong.adchat.media.BilibiliTvAuthStore
import com.adong.adchat.media.DouyinResolveRequest
import com.adong.adchat.media.DouyinUrlParser
import com.adong.adchat.media.MediaDownloadRecord
import com.adong.adchat.media.MediaDownloadStore
import com.adong.adchat.media.MediaFileDownloader
import com.adong.adchat.media.MediaGallerySaveResult
import com.adong.adchat.media.MediaGallerySaver
import com.adong.adchat.media.MediaPlatform
import com.adong.adchat.media.RemoteMediaResolver
import com.adong.adchat.media.ResolvedMedia
import com.adong.adchat.ui.media.DouyinResolverSession
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.collectLatest
import java.util.concurrent.atomic.AtomicBoolean

/** User-triggered clipboard tools, with requests isolated from ordinary conversations. */
class IslandService : Service(), IslandView.Callbacks {
    companion object {
        const val ACTION_START = "com.adong.adchat.island.START"
        const val ACTION_STOP = "com.adong.adchat.island.STOP"
        const val ACTION_OPEN_SETTINGS = "com.adong.adchat.island.OPEN_SETTINGS"
        const val ACTION_CONTINUE_IN_CHAT = "com.adong.adchat.island.CONTINUE_IN_CHAT"
        const val EXTRA_CHAT_TRANSFER = "com.adong.adchat.island.EXTRA_CHAT_TRANSFER"
        const val ACTION_OPEN_MEDIA_HISTORY = com.adong.adchat.island.ACTION_OPEN_MEDIA_HISTORY
        const val EXTRA_MEDIA_HISTORY_ID = com.adong.adchat.island.EXTRA_MEDIA_HISTORY_ID
        const val EXTRA_MEDIA_LOCAL_PATH = com.adong.adchat.island.EXTRA_MEDIA_LOCAL_PATH
        const val ACTION_THEME_CHANGED = "com.adong.adchat.island.THEME_CHANGED"
        const val EXTRA_THEME_NIGHT = "com.adong.adchat.island.THEME_NIGHT"
        const val EXTRA_THEME_FOLLOW_SYSTEM = "com.adong.adchat.island.THEME_FOLLOW_SYSTEM"
        const val EXTRA_THEME_FAMILY = "com.adong.adchat.island.THEME_FAMILY"
        // Keep the existing channel and preference IDs so upgrades retain the user's choices.
        private const val CHANNEL_ID = "link_island"
        private const val NOTIFICATION_ID = 9301
        private const val IDLE_TEXT = "点按处理内容，长按框选屏幕提问"

        private val runtime = MutableStateFlow(IslandRuntime.Stopped)
        internal val runState = runtime.asStateFlow()

        private fun submit(context: Context, intent: Intent) {
            val wasActive = runtime.value == IslandRuntime.Attached || runtime.value == IslandRuntime.Hidden
            if (!wasActive) runtime.value = IslandRuntime.Starting
            val started = try {
                ContextCompat.startForegroundService(context, intent) != null
            } catch (_: IllegalStateException) {
                false
            } catch (_: SecurityException) {
                false
            }
            if (!started && !wasActive) runtime.value = IslandRuntime.StartFailed
        }

        fun start(context: Context, night: Boolean? = null, followSystem: Boolean = false, family: String? = null) {
            if (!IslandPermissions.isEnabled(context) || !IslandPermissions.isReady(context)) return
            val intent = Intent(context, IslandService::class.java).setAction(ACTION_START)
            if (night != null) {
                intent.putExtra(EXTRA_THEME_NIGHT, night)
                    .putExtra(EXTRA_THEME_FOLLOW_SYSTEM, followSystem)
            }
            if (family != null) intent.putExtra(EXTRA_THEME_FAMILY, family)
            submit(context, intent)
        }

        fun stop(context: Context) {
            runtime.value = IslandRuntime.Stopped
            context.stopService(Intent(context, IslandService::class.java))
        }

        /** Synchronise Aster's in-app theme with the separately hosted overlay. */
        fun syncTheme(
            context: Context,
            night: Boolean,
            followSystem: Boolean,
            family: String = THEME_FAMILY_PAPER
        ) {
            if (!IslandPermissions.isEnabled(context) || !IslandPermissions.isReady(context)) return
            submit(
                context,
                Intent(context, IslandService::class.java)
                    .setAction(ACTION_THEME_CHANGED)
                    .putExtra(EXTRA_THEME_NIGHT, night)
                    .putExtra(EXTRA_THEME_FOLLOW_SYSTEM, followSystem)
                    .putExtra(EXTRA_THEME_FAMILY, family)
            )
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val runner by lazy { StarIslandTaskRunner(applicationContext) }
    private val mediaResolver by lazy {
        RemoteMediaResolver(biliAuthProvider = { BilibiliTvAuthStore.currentSession(applicationContext) })
    }
    private val mediaDownloader by lazy { MediaFileDownloader(applicationContext) }
    private val mediaGallerySaver by lazy { MediaGallerySaver(applicationContext) }
    private val mediaDownloadStore by lazy { MediaDownloadStore(applicationContext) }
    private var islandView: IslandView? = null
    private var resolveJob: Job? = null
    private var linkGeneration = 0L
    private var taskJob: Job? = null
    private var taskGeneration = 0L
    private var stopRequestedGeneration: Long? = null
    private var currentTask: StarIslandTaskState? = null
    private var lastCompletedMediaRecord: MediaDownloadRecord? = null
    private var themeNightOverride: Boolean? = null
    private var themeFamilyOverride: String? = null
    private var viewConfiguration: Configuration? = null
    private var landscapeMode = false
    private var fullScreenWindow = false
    private var restoringView = false
    private var shuttingDown = false
    private var foregroundActive = false
    private var screenSession: ScreenQuestionSession? = null
    private var pendingScreenPresentation = false
    private var screenTaskJob: Job? = null
    private var screenTaskGeneration = 0L
    private var screenStopGeneration: Long? = null
    private var captureJob: Job? = null
    private var captureGeneration = 0L
    private var capturing = false
    private var screenSelection: ScreenSelectionView? = null
    private val liveSelections = mutableSetOf<ScreenSelectionView>()
    private var selectionScreenshotLease: ManagedBitmap? = null
    private var unlockRecoveryJob: Job? = null
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) syncDisplayStateAndVisibility()
        }
    }
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            syncDisplayStateAndVisibility()
            if (intent?.action == Intent.ACTION_SCREEN_ON || intent?.action == Intent.ACTION_USER_PRESENT) {
                scheduleUnlockRecovery()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        landscapeMode = isDefaultDisplayLandscape()
        (getSystemService(DISPLAY_SERVICE) as DisplayManager)
            .registerDisplayListener(displayListener, android.os.Handler(android.os.Looper.getMainLooper()))
        ContextCompat.registerReceiver(this, screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_CONFIGURATION_CHANGED)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        scope.launch {
            IslandTouchService.connectedHost.collectLatest {
                cancelScreenSelection()
                if (islandView != null) recreateView()
                syncDisplayStateAndVisibility()
            }
        }
        scope.launch {
            IslandTouchService.windowFullScreen.collectLatest { fullScreen ->
                fullScreenWindow = fullScreen
                updateOverlayVisibility()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            IslandPermissions.setEnabled(this, false)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!IslandPermissions.isEnabled(this) || !IslandPermissions.isReady(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        // A sticky restart restores only the entry point; it never repeats a model request.
        try {
            startAsForeground()
        } catch (_: RuntimeException) {
            runtime.value = IslandRuntime.StartFailed
            stopSelf()
            return START_NOT_STICKY
        }
        foregroundActive = true
        val view = obtainView()
        view.attach()
        if (!view.windowAdded) {
            runtime.value = IslandRuntime.WindowFailed
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.hasExtra(EXTRA_THEME_NIGHT) == true) {
            val night = intent.getBooleanExtra(EXTRA_THEME_NIGHT, false)
            val followSystem = intent.getBooleanExtra(EXTRA_THEME_FOLLOW_SYSTEM, false)
            themeNightOverride = night.takeUnless { followSystem }
            view.setNightMode(night, followSystem)
        }
        if (intent?.hasExtra(EXTRA_THEME_FAMILY) == true) {
            val family = intent.getStringExtra(EXTRA_THEME_FAMILY) ?: THEME_FAMILY_PAPER
            themeFamilyOverride = family
            view.setThemeFamily(family)
        }
        updateOverlayVisibility()
        return START_STICKY
    }

    private fun obtainView(): IslandView {
        islandView?.let { return it }
        val touchHost = IslandTouchService.connectedHost.value
        return IslandView(touchHost ?: this, this, accessibilityOverlay = touchHost != null).also {
            islandView = it
            viewConfiguration = Configuration(resources.configuration)
            themeNightOverride?.let(it::setNightMode)
            themeFamilyOverride?.let(it::setThemeFamily)
        }
    }

    private fun isDefaultDisplayLandscape(): Boolean {
        val display = (getSystemService(DISPLAY_SERVICE) as DisplayManager).getDisplay(Display.DEFAULT_DISPLAY)
        val rotation = display?.rotation
        return if (rotation != null) {
            rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270
        } else {
            resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        }
    }

    private fun syncDisplayStateAndVisibility() {
        val wasLandscape = landscapeMode
        landscapeMode = isDefaultDisplayLandscape()
        IslandTouchService.connectedHost.value?.refreshImmersiveState()
        fullScreenWindow = IslandTouchService.windowFullScreen.value
        if (wasLandscape != landscapeMode && !landscapeMode) {
            islandView?.refreshDisplayConfiguration(resources.configuration)
        }
        updateOverlayVisibility()
    }

    private fun scheduleUnlockRecovery() {
        unlockRecoveryJob?.cancel()
        unlockRecoveryJob = scope.launch {
            // Fast face/fingerprint unlock on HyperOS may release KeyguardManager.isKeyguardLocked
            // a few hundred milliseconds after SCREEN_ON or before USER_PRESENT settles.
            for (delayMs in longArrayOf(120L, 280L, 600L, 1_100L)) {
                kotlinx.coroutines.delay(delayMs)
                if (shuttingDown) return@launch
                syncDisplayStateAndVisibility()
                val locked = (getSystemService(KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked
                val interactive = (getSystemService(POWER_SERVICE) as PowerManager).isInteractive
                if (!locked && interactive) break
            }
        }
    }

    private fun updateOverlayVisibility() {
        if (!foregroundActive || shuttingDown) return
        val locked = (getSystemService(KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked
        val interactive = (getSystemService(POWER_SERVICE) as PowerManager).isInteractive
        val view = islandView
        runtime.value = when {
            view != null && !view.windowAdded -> IslandRuntime.WindowFailed
            locked || !interactive || landscapeMode || fullScreenWindow -> IslandRuntime.Hidden
            view?.windowAdded == true -> IslandRuntime.Attached
            else -> IslandRuntime.Starting
        }
        if ((locked || !interactive) && capturing) cancelScreenSelection(restore = false)
        // Accessibility overlays sit above the lock screen too. Keep clipboard/results private.
        if (locked || !interactive) {
            view?.suppressForSecureDisplay()
            return
        }
        unlockRecoveryJob?.cancel()
        unlockRecoveryJob = null
        if (landscapeMode || fullScreenWindow) {
            view?.let { current ->
                if (!current.isTemporarilySuppressed) {
                    current.retractForTemporaryHide {
                        if (landscapeMode || fullScreenWindow) current.visibility = View.GONE
                        else current.restoreAfterTemporaryHide()
                    }
                }
            }
            if (capturing) cancelScreenSelection(restore = true)
            return
        }
        if (!capturing) {
            val current = view ?: obtainView().also { it.attach() }
            runtime.value = if (current.windowAdded) IslandRuntime.Attached else IslandRuntime.WindowFailed
            val pending = screenSession?.takeIf { pendingScreenPresentation && current.isTemporarilySuppressed }
            if (pending != null) {
                current.restoreAfterTemporaryHide {
                    if (pendingScreenPresentation && screenSession === pending) {
                        pendingScreenPresentation = false
                        current.showScreenQuestion(pending)
                    }
                }
            } else {
                current.restoreAfterTemporaryHide()
            }
            if (!current.isTemporarilySuppressed) current.visibility = View.VISIBLE
        }
    }

    private fun expandShortLink(content: StarIslandContent) {
        val link = content.mediaLink ?: return
        if (!IslandLinkParser.isShortLink(link.originalUrl)) return
        val generation = linkGeneration
        resolveJob = scope.launch {
            val expanded = IslandLinkResolver.expand(link.originalUrl) ?: return@launch
            if (generation != linkGeneration || islandView?.displayedContent?.key != content.key) return@launch
            IslandLinkParser.resolveExpanded(link, expanded)?.let { islandView?.updateCard(it) }
        }
    }

    private fun invalidateLinkResolution() {
        linkGeneration++
        resolveJob?.cancel()
        resolveJob = null
    }

    private fun invalidateTask() {
        taskGeneration++
        stopRequestedGeneration = null
        mediaDownloader.cancel()
        taskJob?.cancel()
        taskJob = null
        currentTask = null
        lastCompletedMediaRecord = null
    }

    override fun onContentShown(content: StarIslandContent) {
        if (restoringView) return
        invalidateTask()
        invalidateLinkResolution()
        notifyStatus(IDLE_TEXT)
        expandShortLink(content)
    }

    override fun onLinkShown(link: IslandLink) {
        onContentShown(StarIslandContent(link.originalUrl, link.originalUrl, link))
    }

    override fun onActionRequested(content: StarIslandContent, action: StarIslandAction) {
        if (islandView?.displayedContent?.key != content.key) return
        when (action) {
            StarIslandAction.Download -> content.mediaLink?.let { startMediaDownloadTask(content, it) }
            StarIslandAction.OpenLink -> (content.mediaLink?.let { it.cleanedUrl.ifBlank { it.originalUrl } }
                ?: content.url)?.let { url ->
                val uri = Uri.parse(url)
                if (uri.scheme?.lowercase() in setOf("http", "https") && !uri.host.isNullOrBlank()) {
                    openActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
                }
            }
            StarIslandAction.CopyLink -> (content.mediaLink?.let {
                if (it.platform == com.adong.adchat.media.MediaPlatform.Douyin) it.originalUrl
                else it.cleanedUrl.ifBlank { it.originalUrl }
            } ?: content.url)?.let { copyText(it, "链接已复制") }
            StarIslandAction.CopyExtracted -> {
                val code = content.textInsight.extractedCode?.takeIf { it.isNotBlank() } ?: content.text
                copyText(code, "已复制：$code")
                islandView?.collapse()
            }
            StarIslandAction.AddCalendar -> {
                val title = content.textInsight.suggestedScheduleTitle.ifBlank {
                    content.text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().take(36)
                }
                val calIntent = Intent(Intent.ACTION_INSERT).apply {
                    data = CalendarContract.Events.CONTENT_URI
                    putExtra(CalendarContract.Events.TITLE, title)
                    putExtra(CalendarContract.Events.DESCRIPTION, content.text)
                }
                openActivity(calIntent)
            }
            StarIslandAction.ContinueInChat -> {
                val taskOutput = currentTask?.output.orEmpty()
                val taskLabel = currentTask?.action?.label.orEmpty()
                openInChat(IslandChatHandoff(content.url ?: content.text, taskOutput, taskLabel))
            }
            StarIslandAction.Translate,
            StarIslandAction.Polish,
            StarIslandAction.Explain,
            StarIslandAction.Summarize,
            StarIslandAction.SmartReply,
            StarIslandAction.ExtractInfo,
            StarIslandAction.FactCheck ->
                if (content.kind == StarIslandKind.Text) startTask(content, action)
            StarIslandAction.ReadWeb -> if (content.kind == StarIslandKind.Web) startTask(content, action)
            StarIslandAction.AskScreen -> Unit // Screen input is accepted only after explicit crop confirmation.
        }
    }

    private fun startTask(content: StarIslandContent, action: StarIslandAction) {
        if (currentTask?.phase == StarIslandPhase.Working) return
        invalidateTask()
        invalidateLinkResolution()
        val generation = taskGeneration
        publishTask(StarIslandTaskState(action, StarIslandPhase.Working, detail = "正在准备${action.label}"))
        taskJob = scope.launch {
            try {
                runner.run(content, action) { state ->
                    if (generation == taskGeneration) {
                        publishTask(if (stopRequestedGeneration == generation) state.stopped() else state)
                    }
                }
            } catch (error: CancellationException) {
                if (generation == taskGeneration && stopRequestedGeneration == generation) {
                    currentTask?.let { publishTask(it.stopped()) }
                }
                throw error
            } finally {
                if (generation == taskGeneration) taskJob = null
            }
        }
    }

    private fun StarIslandTaskState.stopped() = copy(
        phase = StarIslandPhase.Stopped,
        detail = if (output.isBlank()) "已停止" else "已停止，已保留收到的内容",
    )

    private fun publishTask(state: StarIslandTaskState) {
        val previous = currentTask
        currentTask = state
        islandView?.updateTask(state)
        if (previous?.phase != state.phase || previous?.action != state.action) {
            notifyStatus(if (state.phase == StarIslandPhase.Working) "正在${state.action.label}" else "${state.action.label} · 点按星岛查看")
        }
    }

    private fun startMediaDownloadTask(content: StarIslandContent, link: IslandLink) {
        if (currentTask?.phase == StarIslandPhase.Working) return
        invalidateTask()
        invalidateLinkResolution()
        val generation = taskGeneration
        publishTask(
            StarIslandTaskState(
                action = StarIslandAction.Download,
                phase = StarIslandPhase.Working,
                detail = "正在解析 ${link.displayName} 无水印资源…",
                badge = "解析中",
                progress = -1f
            )
        )
        taskJob = scope.launch {
            try {
                val resolved = if (link.platform == MediaPlatform.Douyin) {
                    resolveDouyinInBackground(link, generation)
                } else {
                    mediaResolver.resolve(link.input) { progressText ->
                        if (generation == taskGeneration && stopRequestedGeneration != generation) {
                            scope.launch {
                                publishTask(
                                    StarIslandTaskState(
                                        action = StarIslandAction.Download,
                                        phase = StarIslandPhase.Working,
                                        detail = progressText,
                                        badge = "解析中",
                                        progress = -1f
                                    )
                                )
                            }
                        }
                    }
                }
                if (generation != taskGeneration || stopRequestedGeneration == generation) return@launch

                val specLabel = buildString {
                    append(resolved.qualityLabel.ifBlank { "高清" })
                    if (resolved.prefersWatermarkFree && "无水印" !in resolved.qualityLabel) append(" · 无水印")
                }
                val cleanTitle = resolved.title.replace('\n', ' ').trim().ifBlank { "${link.displayName}作品" }
                publishTask(
                    StarIslandTaskState(
                        action = StarIslandAction.Download,
                        phase = StarIslandPhase.Working,
                        output = cleanTitle,
                        detail = if (resolved.imageUrls.isNotEmpty()) "$specLabel · 正在拉取原图与配乐" else "$specLabel · 正在高速拉流",
                        badge = "0%",
                        progress = 0.04f
                    )
                )

                var lastUpdateMs = 0L
                val downloadedRecord = mediaDownloader.download(resolved) { progress ->
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (generation == taskGeneration && stopRequestedGeneration != generation && now - lastUpdateMs >= 160L) {
                        lastUpdateMs = now
                        val fraction = progress.fraction.coerceIn(0f, 1f)
                        val pct = (fraction * 100f).toInt()
                        val (stageBadge, stageDetail) = when {
                            resolved.imageUrls.isNotEmpty() && pct >= 58 ->
                                "合成 $pct%" to "$specLabel · 正在合成 1080P 配乐视频"
                            progress.totalBytes > 0L ->
                                "下载 $pct%" to "$specLabel · 正在下载无水印源文件"
                            else ->
                                "下载中" to "$specLabel · 正在下载无水印源文件"
                        }
                        withContext(Dispatchers.Main.immediate) {
                            if (generation == taskGeneration && stopRequestedGeneration != generation) {
                                publishTask(
                                    StarIslandTaskState(
                                        action = StarIslandAction.Download,
                                        phase = StarIslandPhase.Working,
                                        output = cleanTitle,
                                        detail = stageDetail,
                                        badge = stageBadge,
                                        progress = if (progress.totalBytes > 0L) fraction else -1f
                                    )
                                )
                            }
                        }
                    }
                }

                val savedRecord = withContext(Dispatchers.IO) {
                    val galleryResult = mediaGallerySaver.save(downloadedRecord)
                    val finalRec = if (galleryResult is MediaGallerySaveResult.Saved) {
                        downloadedRecord.copy(galleryUri = galleryResult.uri)
                    } else {
                        downloadedRecord
                    }
                    mediaDownloadStore.add(finalRec)
                    finalRec
                }

                if (generation == taskGeneration) {
                    lastCompletedMediaRecord = savedRecord
                    val savedToGallery = savedRecord.galleryUri.isNotBlank()
                    publishTask(
                        StarIslandTaskState(
                            action = StarIslandAction.Download,
                            phase = StarIslandPhase.Complete,
                            output = cleanTitle,
                            detail = if (savedToGallery) "$specLabel · 已存入系统相册" else "$specLabel · 已保存至下载页",
                            badge = if (savedToGallery) "已存相册" else "已完成",
                            progress = 1f
                        )
                    )
                }
            } catch (cancelled: CancellationException) {
                if (generation == taskGeneration && stopRequestedGeneration == generation) {
                    currentTask?.let { publishTask(it.stopped()) }
                }
                throw cancelled
            } catch (_: DouyinVerificationNeededException) {
                if (generation == taskGeneration) {
                    val opened = launchParseActivity(link)
                    if (!opened) {
                        publishTask(
                            StarIslandTaskState(
                                action = StarIslandAction.Download,
                                phase = StarIslandPhase.Error,
                                detail = "抖音需要人机验证，请点击前往验证",
                                badge = "需验证",
                                needsConfiguration = true,
                            )
                        )
                    }
                }
            } catch (error: Exception) {
                if (generation == taskGeneration) {
                    publishTask(
                        StarIslandTaskState(
                            action = StarIslandAction.Download,
                            phase = StarIslandPhase.Error,
                            detail = error.message ?: "下载失败，可点按打开 Aster 重试",
                            badge = "需关注",
                            needsConfiguration = link.platform == MediaPlatform.Douyin
                        )
                    )
                }
            } finally {
                if (generation == taskGeneration) taskJob = null
            }
        }
    }

    private suspend fun resolveDouyinInBackground(link: IslandLink, generation: Long): ResolvedMedia =
        withContext(Dispatchers.Main.immediate) {
            val douyinLink = DouyinUrlParser.parse(link.originalUrl.ifBlank { link.cleanedUrl })
                ?: throw IllegalStateException("抖音链接格式不正确")
            suspendCancellableCoroutine { cont ->
                var sessionRef: DouyinResolverSession? = null
                val session = DouyinResolverSession(
                    request = DouyinResolveRequest(
                        token = System.nanoTime(),
                        link = douyinLink,
                        message = "正在安全解析抖音作品…"
                    ),
                    onProgress = { msg ->
                        if (generation == taskGeneration && stopRequestedGeneration != generation && cont.isActive) {
                            publishTask(
                                StarIslandTaskState(
                                    action = StarIslandAction.Download,
                                    phase = StarIslandPhase.Working,
                                    detail = msg,
                                    badge = "解析中",
                                    progress = -1f
                                )
                            )
                        }
                    },
                    onVerificationRequired = {
                        sessionRef?.destroy()
                        if (cont.isActive) {
                            cont.resumeWithException(DouyinVerificationNeededException())
                        }
                    },
                    onResolved = { media ->
                        sessionRef?.destroy()
                        if (cont.isActive) {
                            cont.resume(media)
                        }
                    },
                    onFailure = { reason ->
                        sessionRef?.destroy()
                        if (cont.isActive) {
                            cont.resumeWithException(IllegalStateException(reason))
                        }
                    }
                )
                sessionRef = session
                session.createWebView(applicationContext)
                cont.invokeOnCancellation {
                    session.destroy()
                }
            }
        }

    private class DouyinVerificationNeededException : Exception()

    override fun onStopRequested() {
        val task = currentTask ?: return
        if (task.phase != StarIslandPhase.Working) return
        // Keep this generation alive until the runner flushes its final throttled fragment.
        stopRequestedGeneration = taskGeneration
        mediaDownloader.cancel()
        taskJob?.cancel()
        publishTask(task.stopped())
    }

    override fun onBackRequested() {
        invalidateTask()
        islandView?.clearTask()
        notifyStatus(IDLE_TEXT)
    }

    override fun onCopyRequested() {
        currentTask?.output?.takeIf { it.isNotBlank() }?.let { copyText(stripNameMarks(it), "结果已复制") }
    }

    private fun copyText(text: String, confirmation: String) {
        if (safeCopyText(this, "星岛", text)) {
            Toast.makeText(this, confirmation, Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "无法访问剪贴板", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onConfigureRequested() {
        openActivity(Intent(this, MainActivity::class.java).setAction(ACTION_OPEN_SETTINGS))
    }

    override fun onParseRequested(link: IslandLink) {
        launchParseActivity(link)
    }

    private fun launchParseActivity(link: IslandLink): Boolean {
        val parseUrl = if (link.platform == MediaPlatform.Douyin) {
            link.originalUrl.ifBlank { link.cleanedUrl }
        } else {
            link.cleanedUrl.ifBlank { link.originalUrl }
        }
        return openActivity(Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_SEND
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, parseUrl)
        })
    }

    override fun onOpenMediaHistoryRequested() {
        val record = lastCompletedMediaRecord
        val intent = Intent(this, MainActivity::class.java).apply {
            action = ACTION_OPEN_MEDIA_HISTORY
            record?.id?.takeIf { it.isNotBlank() }?.let { putExtra(EXTRA_MEDIA_HISTORY_ID, it) }
            record?.filePath?.takeIf { it.isNotBlank() }?.let { putExtra(EXTRA_MEDIA_LOCAL_PATH, it) }
        }
        openActivity(intent)
    }

    private fun openActivity(intent: Intent): Boolean {
        return try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            islandView?.collapse()
            true
        } catch (_: Exception) {
            Toast.makeText(this, "暂时无法打开，请稍后再试", Toast.LENGTH_SHORT).show()
            false
        }
    }

    override fun onDismissed() {
        if (restoringView || shuttingDown) return
        // A screen conversation can be folded away and resumed from the ring without losing it.
        if (screenSession != null) return
        invalidateTask()
        invalidateLinkResolution()
        notifyStatus(IDLE_TEXT)
    }

    override fun onRingTapped(): Boolean {
        val session = screenSession ?: return false
        obtainView().showScreenQuestion(session)
        return true
    }

    override fun onScreenCaptureRequested() {
        if (capturing || shuttingDown) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            Toast.makeText(this, "屏幕框选需要 Android 11 或更新版本", Toast.LENGTH_LONG).show()
            return
        }
        val host = IslandTouchService.connectedHost.value
        if (host == null && !com.adong.adchat.supermode.ScreenBridge.allowed(this)) {
            Toast.makeText(this, "请先开启星岛无障碍服务，以便在长按时截取屏幕", Toast.LENGTH_LONG).show()
            openActivity(IslandPermissions.touchCompatibilitySettingsIntent())
            return
        }
        if ((getSystemService(KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked) return
        val generation = ++captureGeneration
        capturing = true
        islandView?.hideKeyboard()
        captureJob = scope.launch {
            var unownedLease: ManagedBitmap? = null
            try {
                islandView?.prepareForScreenCapture()
                val screenshot = withTimeout(5_000) {
                    host?.captureScreen() ?: com.adong.adchat.supermode.ScreenBridge.capture(this@IslandService)
                }
                val lease = ManagedBitmap(screenshot)
                unownedLease = lease
                if (generation != captureGeneration || shuttingDown) return@launch
                lateinit var selector: ScreenSelectionView
                selector = ScreenSelectionView(
                    context = host ?: this@IslandService,
                    screenshot = screenshot,
                    palette = islandView?.islandPalette ?: IslandPalette.forNightMode(IslandPalette.isNight(resources.configuration)),
                    onConfirm = { crop ->
                        if (!lease.retain()) {
                            cancelScreenSelection()
                            Toast.makeText(this@IslandService, "无法准备选区，请重新长按框选", Toast.LENGTH_LONG).show()
                            return@ScreenSelectionView
                        }
                        val cropLeaseHeld = AtomicBoolean(true)
                        fun releaseCropLease() {
                            if (cropLeaseHeld.compareAndSet(true, false)) lease.release()
                        }
                        captureJob = scope.launch {
                            try {
                                val session = withContext(Dispatchers.Default) {
                                    try {
                                        if (!isActive || lease.bitmap.isRecycled) return@withContext null
                                        val prepared = prepareScreenQuestion(lease.bitmap, crop)
                                        if (!isActive) {
                                            if (!prepared.preview.isRecycled) prepared.preview.recycle()
                                            null
                                        } else {
                                            prepared
                                        }
                                    } finally {
                                        releaseCropLease()
                                    }
                                }
                                if (session == null || generation != captureGeneration || shuttingDown) {
                                    if (session != null && !session.preview.isRecycled) session.preview.recycle()
                                    return@launch
                                }
                                val selection = screenSelection
                                selection?.dismiss {
                                    if (generation != captureGeneration || shuttingDown) {
                                        if (!session.preview.isRecycled) session.preview.recycle()
                                        return@dismiss
                                    }
                                    showPreparedScreenQuestion(session)
                                } ?: run {
                                    if (generation == captureGeneration && !shuttingDown) {
                                        showPreparedScreenQuestion(session)
                                    } else if (!session.preview.isRecycled) {
                                        session.preview.recycle()
                                    }
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                cancelScreenSelection()
                                Toast.makeText(this@IslandService, "无法准备选区，请重新长按框选", Toast.LENGTH_LONG).show()
                            } finally {
                                releaseCropLease()
                            }
                        }
                    },
                    onCancel = {
                        cancelScreenSelection()
                    },
                    onDestroyed = {
                        liveSelections.remove(selector)
                        if (selectionScreenshotLease === lease) selectionScreenshotLease = null
                        lease.release()
                    },
                )
                screenSelection = selector
                selectionScreenshotLease = lease
                liveSelections.add(selector)
                unownedLease = null
                if (!selector.attach()) {
                    selector.disposeImmediately()
                    if (screenSelection === selector) screenSelection = null
                    throw IllegalStateException("无法显示选区，请检查星岛无障碍服务")
                }
                captureJob = null
            } catch (cancelled: kotlinx.coroutines.TimeoutCancellationException) {
                cancelScreenSelection()
                Toast.makeText(this@IslandService, "截屏超时，请重新长按星岛", Toast.LENGTH_LONG).show()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                cancelScreenSelection()
                val message = if (error is SecurityException) "请在系统设置中重新开启星岛无障碍服务，允许主动截屏"
                    else error.message ?: "暂时无法截取屏幕"
                Toast.makeText(this@IslandService, message, Toast.LENGTH_LONG).show()
            } finally {
                unownedLease?.release()
            }
        }
    }

    private fun cancelScreenSelection(restore: Boolean = true) {
        val generation = ++captureGeneration
        captureJob?.cancel()
        captureJob = null
        val selection = screenSelection
        if (selection != null && !restore) {
            screenSelection = null
            selection.disposeImmediately()
            capturing = false
            islandView?.restoreAfterScreenCapture(animate = false)
            return
        }
        if (selection != null) {
            selection.dismiss {
                if (generation != captureGeneration) return@dismiss
                if (screenSelection === selection) screenSelection = null
                capturing = false
                islandView?.restoreAfterScreenCapture(seamlessFromContour = true)
                updateOverlayVisibility()
            }
            return
        }
        capturing = false
        if (restore) {
            islandView?.restoreAfterScreenCapture(seamlessFromContour = false)
            updateOverlayVisibility()
        }
    }

    private fun showPreparedScreenQuestion(session: ScreenQuestionSession) {
        screenSelection = null
        captureJob = null
        capturing = false
        clearScreenQuestion()
        invalidateTask()
        invalidateLinkResolution()
        screenSession = session
        pendingScreenPresentation = landscapeMode || fullScreenWindow
        updateOverlayVisibility()
        if (landscapeMode || fullScreenWindow) return
        // The selection sheet's closing stroke has already converged onto the camera ring; unfold
        // the question card immediately from that exact ring without pausing for a redundant fade.
        obtainView().restoreAfterScreenCapture(seamlessFromContour = true) {
            if (screenSession === session && !landscapeMode && !fullScreenWindow) {
                obtainView().showScreenQuestion(session)
            }
        }
    }

    override fun onScreenDraftChanged(draft: String) {
        screenSession = screenSession?.copy(draft = draft)
    }

    override fun onScreenQuestionRequested(question: String) {
        val session = screenSession ?: return
        if (session.task?.phase == StarIslandPhase.Working || question.isBlank() || question.length > 2_000) return
        val previous = if (session.question.isNotBlank() && !session.task?.output.isNullOrBlank()) {
            (session.history + listOf(ChatMessage(role = "user", content = session.question),
                ChatMessage(role = "assistant", content = session.task!!.output))).takeLast(8)
        } else session.history
        val generation = ++screenTaskGeneration
        screenStopGeneration = null
        val request = ScreenQuestionRequest(session.attachment, previous)
        screenSession = session.copy(history = previous, question = question, draft = "",
            task = StarIslandTaskState(StarIslandAction.AskScreen, StarIslandPhase.Working, detail = "正在查看选中区域…"))
        islandView?.hideKeyboard()
        islandView?.updateScreenQuestion(checkNotNull(screenSession))
        notifyStatus("正在回答屏幕问题")
        screenTaskJob = scope.launch {
            try {
                runner.runScreen(question, request) { update ->
                    if (generation == screenTaskGeneration) {
                        val task = if (screenStopGeneration == generation) update.stopped() else update
                        screenSession = screenSession?.let { current ->
                            current.copy(task = task, draft = if (task.phase == StarIslandPhase.Error && current.draft.isBlank())
                                question else current.draft)
                        }
                        screenSession?.let { islandView?.updateScreenQuestion(it) }
                        if (task.phase != StarIslandPhase.Working) notifyStatus("屏幕问答 · 点按星岛查看")
                    }
                }
            } finally {
                if (generation == screenTaskGeneration) screenTaskJob = null
            }
        }
    }

    override fun onScreenQuestionStopped() {
        val session = screenSession ?: return
        val task = session.task?.takeIf { it.phase == StarIslandPhase.Working } ?: return
        screenStopGeneration = screenTaskGeneration
        screenTaskJob?.cancel()
        screenSession = session.copy(task = task.stopped())
        islandView?.updateScreenQuestion(checkNotNull(screenSession))
        notifyStatus("屏幕问答已停止 · 点按星岛查看")
    }

    override fun onLearnSelection() {
        val image = screenSession?.attachment ?: return
        if (!com.adong.adchat.supermode.SuperStore(this).enabled) return
        val intent = com.adong.adchat.supermode.SuperModeActivity.fromCrop(this, image)
        if (openActivity(intent)) onScreenQuestionClosed()
    }

    override fun onScreenAnswerCopyRequested() {
        screenSession?.task?.output?.takeIf(String::isNotBlank)?.let { copyText(stripNameMarks(it), "回答已复制") }
    }

    override fun onScreenContinueInChatRequested() {
        val session = screenSession ?: return
        openInChat(IslandChatHandoff.screen(session.question, session.task?.output.orEmpty(), session.history))
    }

    private fun openInChat(handoff: IslandChatHandoff) {
        if (!IslandChatTransfers.offer(handoff)) {
            Toast.makeText(this, "请先在对话中处理待转入的内容", Toast.LENGTH_SHORT).show()
            return
        }
        val opened = openActivity(Intent(this, MainActivity::class.java).apply {
            action = ACTION_CONTINUE_IN_CHAT
            putExtra(EXTRA_CHAT_TRANSFER, handoff.token)
        })
        if (!opened) IslandChatTransfers.finish(handoff.token)
    }

    override fun onScreenQuestionClosed() {
        clearScreenQuestion()
        islandView?.collapse()
        notifyStatus(IDLE_TEXT)
    }

    private fun clearScreenQuestion() {
        pendingScreenPresentation = false
        screenTaskGeneration++
        screenTaskJob?.cancel()
        screenTaskJob = null
        screenStopGeneration = null
        screenSession = null
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val previous = viewConfiguration
        viewConfiguration = Configuration(newConfig)
        landscapeMode = isDefaultDisplayLandscape()
        if (capturing && !landscapeMode && !fullScreenWindow) cancelScreenSelection(restore = true)
        if (landscapeMode) {
            updateOverlayVisibility()
            return
        }
        islandView?.refreshDisplayConfiguration(newConfig)
        updateOverlayVisibility()
        if (previous != null && previous.orientation != newConfig.orientation) return
        // Palette/night changes are already applied smoothly in-place by refreshDisplayConfiguration;
        // only recreate the window when density, font scale, or locale actually changes.
        if (previous == null || (previous.densityDpi == newConfig.densityDpi &&
                previous.fontScale == newConfig.fontScale && previous.locales == newConfig.locales &&
                previous.orientation == newConfig.orientation)) return
        recreateView()
        updateOverlayVisibility()
    }

    /** Swap window hosts without restarting a model task or dropping its visible output. */
    private fun recreateView() {
        if (shuttingDown) return
        val old = islandView ?: return
        val content = old.displayedContent
        val task = currentTask
        val showingScreen = old.screenQuestionVisible
        restoringView = true
        try {
            old.destroy()
            islandView = null
            obtainView().also { replacement ->
                replacement.attach()
                if (content != null) {
                    replacement.showContent(content)
                    task?.let(replacement::updateTask)
                }
                if (showingScreen) screenSession?.let(replacement::showScreenQuestion)
            }
            updateOverlayVisibility()
        } finally {
            restoringView = false
        }
    }

    override fun onDestroy() {
        shuttingDown = true
        foregroundActive = false
        if (!IslandPermissions.isEnabled(this) ||
            runtime.value !in setOf(IslandRuntime.StartFailed, IslandRuntime.WindowFailed)) {
            runtime.value = IslandRuntime.Stopped
        }
        unlockRecoveryJob?.cancel()
        unlockRecoveryJob = null
        runCatching { (getSystemService(DISPLAY_SERVICE) as DisplayManager).unregisterDisplayListener(displayListener) }
        runCatching { unregisterReceiver(screenReceiver) }
        cancelScreenSelection(restore = false)
        liveSelections.toList().forEach { it.disposeImmediately() }
        liveSelections.clear()
        clearScreenQuestion()
        invalidateTask()
        invalidateLinkResolution()
        islandView?.destroy()
        islandView = null
        scope.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun startAsForeground() {
        createChannel()
        val notification = buildNotification((screenSession?.task ?: currentTask)?.takeIf { it.phase == StarIslandPhase.Working }
            ?.let { "正在${it.action.label}" } ?: IDLE_TEXT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun notifyStatus(text: String) {
        if (shuttingDown) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try {
            manager.notify(NOTIFICATION_ID, buildNotification(text))
        } catch (_: SecurityException) {
            // A permission can be revoked while a task is finishing.
            stopSelf()
        }
    }

    private fun buildNotification(text: String): Notification {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags)
        val stop = PendingIntent.getService(this, 1,
            Intent(this, IslandService::class.java).setAction(ACTION_STOP), flags)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_share)
            .setContentTitle("Aster · 星岛")
            .setContentText(text)
            .setContentIntent(open)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "关闭星岛", stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun createChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "星岛", NotificationManager.IMPORTANCE_LOW).apply {
                description = "维持星岛入口与用户主动发起的内容处理"
            }
        )
    }
}
