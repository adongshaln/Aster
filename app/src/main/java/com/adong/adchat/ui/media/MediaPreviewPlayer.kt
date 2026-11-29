package com.adong.adchat.ui.media

import android.graphics.Color as AndroidColor
import com.adong.adchat.data.SharedHttp
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.adong.adchat.media.ResolvedMedia
import com.adong.adchat.ui.components.AsterLoadingIndicator
import com.adong.adchat.ui.components.AsterPillButton
import com.adong.adchat.ui.theme.Accent
import com.adong.adchat.ui.theme.AsterShape
import com.adong.adchat.ui.theme.AsterSpring
import com.adong.adchat.ui.theme.Ink
import com.adong.adchat.ui.theme.LocalAsterMotionEnabled
import com.adong.adchat.ui.theme.Night
import com.adong.adchat.ui.theme.rememberAsterClick
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

// Player instances are short lived; share their network pool across previews and retries
// while continuing to honor the user's allowInsecureCertificates setting via SharedHttp.baseClient.
private val previewHttpClient: OkHttpClient by lazy {
    SharedHttp.baseClient.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()
}

@OptIn(markerClass = [UnstableApi::class])
@Composable
fun MediaPreviewPlayer(
    media: ResolvedMedia,
    modifier: Modifier = Modifier,
    onReResolve: (() -> Unit)? = null,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val motionEnabled = LocalAsterMotionEnabled.current
    var retryToken by remember(media.mediaUrl) { mutableIntStateOf(0) }
    var buffering by remember(media.mediaUrl, retryToken) { mutableStateOf(true) }
    var playing by remember(media.mediaUrl, retryToken) { mutableStateOf(false) }
    var durationMs by remember(media.mediaUrl, retryToken) { mutableLongStateOf(0L) }
    var errorMessage by remember(media.mediaUrl, retryToken) { mutableStateOf<String?>(null) }
    var linkExpiredError by remember(media.mediaUrl, retryToken) { mutableStateOf(false) }
    var controlsVisible by remember(media.mediaUrl, retryToken) { mutableStateOf(true) }
    var muted by remember(media.mediaUrl) { mutableStateOf(false) }
    var fullscreen by remember(media.mediaUrl) { mutableStateOf(false) }

    val isMotionNote = media.motionVideoUrls.isNotEmpty()
    val isSlideshow = media.imageUrls.isNotEmpty() && !isMotionNote
    val isSilentSlideshow = isSlideshow && media.audioUrl.isBlank()
    val player = remember(isSilentSlideshow, media.mediaUrl, media.audioUrl, media.imageUrls, media.motionVideoUrls, media.userAgent, media.referer, media.cookieHeader, retryToken) {
        if (isSilentSlideshow) null
        else {
            val headers = buildMap {
                if (media.userAgent.isNotBlank()) put("User-Agent", media.userAgent)
                if (media.referer.isNotBlank()) put("Referer", media.referer)
                if (media.cookieHeader.isNotBlank() && media.referer.isNotBlank()) put("Cookie", media.cookieHeader)
            }
            val httpFactory = OkHttpDataSource.Factory(previewHttpClient).setDefaultRequestProperties(headers)
            val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
            val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
            ExoPlayer.Builder(context)
                .setMediaSourceFactory(mediaSourceFactory)
                .build()
                .apply {
                    repeatMode = if (isSlideshow || isMotionNote) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
                    when {
                        isMotionNote -> {
                            setMediaItems(media.motionVideoUrls.map { MediaItem.fromUri(it) })
                            volume = if (media.audioUrl.isNotBlank()) 0f else 1f
                            playWhenReady = true
                        }
                        isSlideshow -> {
                            setMediaItem(MediaItem.fromUri(media.audioUrl))
                            playWhenReady = true
                        }
                        media.audioUrl.isNotBlank() -> {
                            val videoSource = ProgressiveMediaSource.Factory(dataSourceFactory)
                                .createMediaSource(MediaItem.fromUri(media.mediaUrl))
                            val audioSource = ProgressiveMediaSource.Factory(dataSourceFactory)
                                .createMediaSource(MediaItem.fromUri(media.audioUrl))
                            setMediaSource(MergingMediaSource(videoSource, audioSource))
                            playWhenReady = true
                        }
                        else -> {
                            setMediaItem(MediaItem.fromUri(media.mediaUrl))
                            playWhenReady = true
                        }
                    }
                }
        }
    }

    val bgmPlayer = remember(isMotionNote, media.audioUrl, media.userAgent, media.referer, media.cookieHeader, retryToken) {
        if (!isMotionNote || media.audioUrl.isBlank()) null
        else {
            val headers = buildMap {
                if (media.userAgent.isNotBlank()) put("User-Agent", media.userAgent)
                if (media.referer.isNotBlank()) put("Referer", media.referer)
                if (media.cookieHeader.isNotBlank() && media.referer.isNotBlank()) put("Cookie", media.cookieHeader)
            }
            val httpFactory = OkHttpDataSource.Factory(previewHttpClient).setDefaultRequestProperties(headers)
            val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
            ExoPlayer.Builder(context)
                .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
                .build()
                .apply {
                    repeatMode = Player.REPEAT_MODE_ALL
                    setMediaItem(MediaItem.fromUri(media.audioUrl))
                    playWhenReady = false
                    prepare()
                }
        }
    }

    DisposableEffect(bgmPlayer) {
        onDispose { bgmPlayer?.release() }
    }

    LaunchedEffect(playing, bgmPlayer) {
        if (bgmPlayer != null) {
            if (playing) bgmPlayer.play() else bgmPlayer.pause()
        }
    }

    LaunchedEffect(muted, player, bgmPlayer, isMotionNote, media.audioUrl) {
        val hasSeparateBgm = isMotionNote && media.audioUrl.isNotBlank()
        if (hasSeparateBgm) {
            player?.volume = 0f
            bgmPlayer?.volume = if (muted) 0f else 1f
        } else {
            player?.volume = if (muted) 0f else 1f
        }
    }

    DisposableEffect(player, isSilentSlideshow) {
        if (player == null) {
            buffering = false
            playing = true
            controlsVisible = false
            errorMessage = null
            linkExpiredError = false
            return@DisposableEffect onDispose {}
        }
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                buffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    buffering = false
                    val value = player.duration
                    durationMs = if (value == C.TIME_UNSET) 0L else value.coerceAtLeast(0L)
                }
                if (playbackState == Player.STATE_ENDED) {
                    playing = false
                    controlsVisible = true
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                if (isPlaying) controlsVisible = false
            }

            override fun onPlayerError(error: PlaybackException) {
                buffering = false
                playing = false
                controlsVisible = true
                val expiredHttp = isExpiredHttpError(error)
                linkExpiredError = expiredHttp
                errorMessage = when {
                    expiredHttp -> "视频地址已失效，请重新解析"
                    error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                        error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED -> "当前设备无法解码这个视频"
                    else -> "预览失败，请重试"
                }
            }
        }
        player.addListener(listener)
        buffering = true
        errorMessage = null
        linkExpiredError = false
        player.prepare()
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    DisposableEffect(player, bgmPlayer, lifecycleOwner, isSilentSlideshow) {
        val lifecycle = lifecycleOwner.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                if (isSilentSlideshow) playing = false else player?.pause()
                bgmPlayer?.pause()
            }
        }
        lifecycle.addObserver(observer)
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            if (isSilentSlideshow) playing = false else player?.pause()
            bgmPlayer?.pause()
        }
        onDispose { lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(controlsVisible, playing, errorMessage, buffering) {
        if (controlsVisible && playing && errorMessage == null && !buffering) {
            delay(3000L)
            controlsVisible = false
        }
    }

    var slideIndex by remember(media.imageUrls) { mutableIntStateOf(0) }
    LaunchedEffect(isSlideshow, playing, media.imageUrls.size) {
        if (!isSlideshow || media.imageUrls.size <= 1) return@LaunchedEffect
        while (playing) {
            delay(2600L)
            slideIndex = (slideIndex + 1) % media.imageUrls.size
        }
    }

    val syncSeek: (Long) -> Unit = { target ->
        player?.seekTo(target)
        bgmPlayer?.let { bgm ->
            val bgmDuration = bgm.duration
            val bgmTarget = if (bgmDuration != C.TIME_UNSET && bgmDuration > 0L) target % bgmDuration else target
            bgm.seekTo(bgmTarget)
        }
    }

    val togglePlayPause: () -> Unit = {
        if (isSilentSlideshow) {
            playing = !playing
            if (playing) controlsVisible = false
        } else if (playing) {
            player?.pause()
            bgmPlayer?.pause()
        } else {
            val activePlayer = player
            if (activePlayer != null) {
                val current = activePlayer.currentPosition.coerceAtLeast(0L)
                if (durationMs > 0L && current >= durationMs - 500L) {
                    syncSeek(0L)
                }
                activePlayer.play()
            }
        }
    }

    val retryPlayback: () -> Unit = {
        errorMessage = null
        linkExpiredError = false
        buffering = true
        retryToken += 1
    }

    if (fullscreen) {
        Box(
            modifier = modifier.background(Night),
            contentAlignment = Alignment.Center
        ) {
            Text("全屏播放中", color = Color.White.copy(alpha = .75f), style = MaterialTheme.typography.labelMedium)
        }
        Dialog(
            onDismissRequest = { fullscreen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
        ) {
            val dialogView = LocalView.current
            DisposableEffect(dialogView) {
                val dialogWindow = (dialogView.parent as? DialogWindowProvider)?.window
                if (dialogWindow != null) {
                    val controller = WindowCompat.getInsetsController(dialogWindow, dialogView)
                    controller.isAppearanceLightStatusBars = false
                    controller.isAppearanceLightNavigationBars = false
                }
                onDispose {}
            }
            PreviewSurfaceContent(
                media = media,
                player = player,
                isSlideshow = isSlideshow,
                isSilentSlideshow = isSilentSlideshow,
                slideIndex = slideIndex,
                buffering = buffering,
                playing = playing,
                durationMs = durationMs,
                errorMessage = errorMessage,
                linkExpiredError = linkExpiredError,
                controlsVisible = controlsVisible,
                muted = muted,
                fullscreen = true,
                motionEnabled = motionEnabled,
                modifier = Modifier.fillMaxSize().background(Night).safeDrawingPadding(),
                onToggleControls = { if (errorMessage == null && !buffering) controlsVisible = !controlsVisible },
                onToggleMute = { muted = !muted },
                onToggleFullscreen = { fullscreen = false },
                onTogglePlayPause = togglePlayPause,
                onSeek = syncSeek,
                onDurationUpdate = { durationMs = it },
                onScrubActive = { controlsVisible = true },
                onRetry = retryPlayback,
                onReResolve = onReResolve?.let { action ->
                    {
                        fullscreen = false
                        action()
                    }
                },
                onClose = {
                    fullscreen = false
                    onClose()
                }
            )
        }
    } else {
        PreviewSurfaceContent(
            media = media,
            player = player,
            isSlideshow = isSlideshow,
            isSilentSlideshow = isSilentSlideshow,
            slideIndex = slideIndex,
            buffering = buffering,
            playing = playing,
            durationMs = durationMs,
            errorMessage = errorMessage,
            linkExpiredError = linkExpiredError,
            controlsVisible = controlsVisible,
            muted = muted,
            fullscreen = false,
            motionEnabled = motionEnabled,
            modifier = modifier,
            onToggleControls = { if (errorMessage == null && !buffering) controlsVisible = !controlsVisible },
            onToggleMute = { muted = !muted },
            onToggleFullscreen = { fullscreen = true },
            onTogglePlayPause = togglePlayPause,
            onSeek = syncSeek,
            onDurationUpdate = { durationMs = it },
            onScrubActive = { controlsVisible = true },
            onRetry = retryPlayback,
            onReResolve = onReResolve,
            onClose = onClose
        )
    }
}

@OptIn(markerClass = [UnstableApi::class])
private fun isExpiredHttpError(error: PlaybackException): Boolean {
    if (error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ||
        error.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND
    ) {
        return true
    }
    val httpError = generateSequence<Throwable>(error) { it.cause }
        .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
        .firstOrNull()
    return httpError?.responseCode in setOf(403, 404, 410)
}

@OptIn(markerClass = [UnstableApi::class])
@Composable
private fun PreviewSurfaceContent(
    media: ResolvedMedia,
    player: ExoPlayer?,
    isSlideshow: Boolean,
    isSilentSlideshow: Boolean,
    slideIndex: Int,
    buffering: Boolean,
    playing: Boolean,
    durationMs: Long,
    errorMessage: String?,
    linkExpiredError: Boolean,
    controlsVisible: Boolean,
    muted: Boolean,
    fullscreen: Boolean,
    motionEnabled: Boolean,
    modifier: Modifier,
    onToggleControls: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onDurationUpdate: (Long) -> Unit,
    onScrubActive: () -> Unit,
    onRetry: () -> Unit,
    onReResolve: (() -> Unit)?,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val fadeEnter = if (motionEnabled) fadeIn(AsterSpring.editorial()) else EnterTransition.None
    val fadeExit = if (motionEnabled) fadeOut(AsterSpring.fadeOutSpec()) else ExitTransition.None

    Box(
        modifier = modifier.background(Night).clickable(onClick = onToggleControls)
    ) {
        if (isSlideshow) {
            val activeSlideUrl = media.imageUrls.getOrElse(slideIndex % media.imageUrls.size) { media.mediaUrl }
            Crossfade(
                targetState = activeSlideUrl,
                animationSpec = if (motionEnabled) AsterSpring.editorial() else snap(),
                modifier = Modifier.fillMaxSize(),
                label = "slideshow-preview"
            ) { url ->
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(url)
                        .apply {
                            if (media.referer.isNotBlank()) addHeader("Referer", media.referer)
                            if (media.userAgent.isNotBlank()) addHeader("User-Agent", media.userAgent)
                        }
                        .crossfade(motionEnabled)
                        .build(),
                    contentDescription = media.title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
        } else if (player != null) {
            AndroidView(
                factory = { viewContext ->
                    PlayerView(viewContext).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setShutterBackgroundColor(AndroidColor.rgb(25, 24, 22))
                        this.player = player
                    }
                },
                update = {
                    it.player = player
                    it.keepScreenOn = playing
                },
                onRelease = { it.player = null },
                modifier = Modifier.fillMaxSize()
            )
        }

        AnimatedVisibility(
            visible = controlsVisible || !playing || errorMessage != null || buffering,
            enter = fadeEnter,
            exit = fadeExit,
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                Modifier.fillMaxWidth()
                    .background(Night.copy(alpha = .56f))
                    .padding(start = 13.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isSlideshow && media.imageUrls.size > 1) "图文预览 · ${slideIndex + 1}/${media.imageUrls.size}" else "在线播放",
                    color = Color.White.copy(alpha = .92f),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f)
                )
                if (!isSilentSlideshow) {
                    IconButton(onClick = rememberAsterClick(onToggleMute), modifier = Modifier.size(44.dp)) {
                        Icon(
                            imageVector = if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = if (muted) "取消静音" else "静音",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                IconButton(onClick = rememberAsterClick(onToggleFullscreen), modifier = Modifier.size(44.dp)) {
                    Icon(
                        imageVector = if (fullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                        contentDescription = if (fullscreen) "退出全屏" else "全屏播放",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = rememberAsterClick(onClose), modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Rounded.Close, "关闭预览", tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
        }

        when {
            errorMessage != null -> {
                Surface(
                    color = com.adong.adchat.ui.theme.Surface,
                    shape = AsterShape.card,
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 30.dp)
                ) {
                    Column(
                        Modifier.padding(horizontal = 18.dp, vertical = 15.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(errorMessage, color = Ink, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (linkExpiredError && onReResolve != null) {
                                AsterPillButton(
                                    text = "重新解析",
                                    icon = Icons.Rounded.Refresh,
                                    primary = true,
                                    compact = true,
                                    onClick = onReResolve
                                )
                                AsterPillButton(
                                    text = "重试",
                                    compact = true,
                                    onClick = onRetry
                                )
                            } else {
                                AsterPillButton(
                                    text = "重试",
                                    icon = Icons.Rounded.Refresh,
                                    primary = true,
                                    compact = true,
                                    onClick = onRetry
                                )
                            }
                        }
                    }
                }
            }
            buffering -> AsterLoadingIndicator(
                tint = Color.White,
                modifier = Modifier.align(Alignment.Center),
                size = 38.dp
            )
            else -> AnimatedVisibility(
                visible = controlsVisible || !playing,
                enter = fadeEnter,
                exit = fadeExit,
                modifier = Modifier.align(Alignment.Center)
            ) {
                Surface(color = Night.copy(alpha = .72f), shape = CircleShape) {
                    IconButton(
                        onClick = rememberAsterClick(onTogglePlayPause),
                        modifier = Modifier.size(58.dp)
                    ) {
                        Icon(
                            if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            if (playing) "暂停" else "播放",
                            tint = Color.White,
                            modifier = Modifier.size(31.dp)
                        )
                    }
                }
            }
        }

        if (durationMs > 0L && !isSilentSlideshow && player != null) {
            AnimatedVisibility(
                visible = controlsVisible || !playing,
                enter = fadeEnter,
                exit = fadeExit,
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                PreviewProgressOverlay(
                    player = player,
                    playing = playing,
                    durationMs = durationMs,
                    onDurationUpdate = onDurationUpdate,
                    onScrubActive = onScrubActive,
                    onSeek = onSeek
                )
            }
        }
    }
}

/** Isolates 250ms playback progress polling from the video surface and slide crossfade. */
@Composable
private fun PreviewProgressOverlay(
    player: ExoPlayer,
    playing: Boolean,
    durationMs: Long,
    onDurationUpdate: (Long) -> Unit,
    onScrubActive: () -> Unit,
    onSeek: (Long) -> Unit
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var positionMs by remember(player) { mutableLongStateOf(player.currentPosition.coerceAtLeast(0L)) }
    var scrubbingPosition by remember(player) { mutableStateOf<Float?>(null) }

    LaunchedEffect(player, playing, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            do {
                if (scrubbingPosition == null) {
                    positionMs = player.currentPosition.coerceAtLeast(0L)
                }
                val value = player.duration
                if (value != C.TIME_UNSET && value >= 0L) onDurationUpdate(value)
                if (playing) delay(250)
            } while (playing)
        }
    }

    val displayedMs = scrubbingPosition?.let { (it * durationMs).toLong() } ?: positionMs
    val sliderFraction = scrubbingPosition ?: (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)

    Column(
        Modifier.fillMaxWidth()
            .background(Night.copy(alpha = .62f))
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Slider(
            value = sliderFraction,
            onValueChange = {
                onScrubActive()
                scrubbingPosition = it.coerceIn(0f, 1f)
            },
            onValueChangeFinished = {
                val target = scrubbingPosition?.let { (it * durationMs).toLong() }
                scrubbingPosition = null
                if (target != null) {
                    positionMs = target
                    onSeek(target)
                }
            },
            colors = SliderDefaults.colors(
                thumbColor = Accent,
                activeTrackColor = Accent,
                inactiveTrackColor = Color.White.copy(alpha = .28f)
            ),
            modifier = Modifier.fillMaxWidth().height(26.dp)
        )
        Text(
            "${formatPreviewTime(displayedMs)} / ${formatPreviewTime(durationMs)}",
            color = Color.White.copy(alpha = .92f),
            style = MaterialTheme.typography.labelSmall
        )
    }
}

private fun formatPreviewTime(milliseconds: Long): String {
    val totalSeconds = milliseconds.coerceAtLeast(0L) / 1_000L
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "%d:%02d".format(minutes, seconds)
}

