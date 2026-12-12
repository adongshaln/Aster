package com.adong.adchat.update

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.adong.adchat.BuildConfig
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.security.PublicKey
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient

internal sealed interface UpdateEvent {
    data object Permission : UpdateEvent
    data object Releases : UpdateEvent
    data class Install(val file: File) : UpdateEvent
}

internal class UpdateViewModel(application: Application) : AndroidViewModel(application), UpdateActions {
    private val context: Application get() = getApplication()
    private val files = UpdateFiles(application.cacheDir)
    private val prefs = UpdatePreferences(context)
    private val network = UpdateNetwork()
    private val transferLock = Mutex()
    private val channel = Channel<UpdateEvent>(Channel.BUFFERED)
    internal val events = channel.receiveAsFlow()
    private var operation: Job? = null
    private var automaticTransfer = false
    private var publicKey: PublicKey? = null
    private var failedCheck = false
    private var waitingPermission = false
    private var foreground = false
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private var watching = false
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = onChanged()
        override fun onLost(network: Network) = onChanged()
        private fun onChanged() {
            viewModelScope.launch {
                if (automaticTransfer && context.updateWifi() == null) pauseTransfer(user = false)
                else if (foreground) maybeDownload()
            }
        }
    }
    override var state by mutableStateOf(UpdateState(supported = false))
        private set

    private val ready = viewModelScope.async {
        val (key, notes) = withContext(Dispatchers.IO) {
            val name = BuildConfig.VERSION_NAME.substringBefore('-')
            val text = runCatching { context.assets.open("$name.txt").bufferedReader().use { it.readText() } }.getOrDefault("")
            installedUpdateKey(context) to text
        }
        publicKey = key
        prefs.initial()
        state = state.copy(supported = key != null, autoCheck = key != null && prefs.auto,
            wifiAutoDownload = key != null && prefs.wifi, currentNotes = notes,
            showWhatsNew = prefs.hasNewNotes && notes.isNotBlank(), lastCheckedAt = prefs.lastChecked)
        if (key != null) {
            val cached = withContext(Dispatchers.IO) {
                prefs.manifest?.let { text -> runCatching { verifyUpdateManifest(text.toByteArray(), key) }.getOrNull() }
            }
            if (cached != null) applyRelease(cached, manual = false)
            else withContext(Dispatchers.IO) { files.prepare(null) }
        }
    }

    /** Lifecycle entry point. Never prompt on launch or block a conversation on the network. */
    internal suspend fun onForeground() {
        foreground = true
        try {
            ready.await()
            if (publicKey == null) return
            watchConnectivity()
            delay(2800)
            if (prefs.auto && automaticCheckDue(System.currentTimeMillis(), prefs.lastAttempt)) {
                checkForUpdate(manual = false)
            } else {
                state.release?.let { state = state.copy(badge = prefs.notify(it) && state.phase != UpdatePhase.Incompatible) }
                maybeDownload()
            }
            awaitCancellation()
        } finally {
            foreground = false
            watchConnectivity()
        }
    }

    private fun watchConnectivity() {
        val follow = state.wifiAutoDownload && (foreground || automaticTransfer)
        if (follow && !watching) {
            watching = runCatching { connectivity?.registerDefaultNetworkCallback(callback); connectivity != null }.getOrDefault(false)
        } else if (!follow && watching) {
            runCatching { connectivity?.unregisterNetworkCallback(callback) }
            watching = false
        }
    }

    private fun maybeDownload() {
        val current = state.release ?: return
        // The first Wi-Fi callback can precede the delayed foreground check. Refresh stale metadata first.
        if (!ready.isCompleted || operation?.isActive == true || !state.autoCheck || !state.wifiAutoDownload ||
            automaticCheckDue(System.currentTimeMillis(), prefs.lastAttempt) ||
            !prefs.notify(current) || prefs.paused(current) || !foreground) return
        if (state.phase != UpdatePhase.Available && state.phase != UpdatePhase.Paused) return
        val wifi = context.updateWifi() ?: return
        beginDownload(current, wifi)
    }

    override fun open() {
        viewModelScope.launch {
            ready.await()
            state = state.copy(visible = true)
            prefs.markRead()
        }
    }

    override fun dismiss() {
        state = state.copy(visible = false, showWhatsNew = false)
    }

    override fun setAutoCheck(enabled: Boolean) {
        if (!state.supported) return
        prefs.setAuto(enabled)
        state = state.copy(autoCheck = enabled, wifiAutoDownload = prefs.wifi)
        if (!enabled && automaticTransfer) pauseTransfer(user = false)
        watchConnectivity()
        if (enabled && automaticCheckDue(System.currentTimeMillis(), prefs.lastAttempt)) checkForUpdate(false)
    }

    override fun setWifiAutoDownload(enabled: Boolean) {
        if (!state.autoCheck || !state.supported) return
        prefs.setWifi(enabled)
        state = state.copy(wifiAutoDownload = enabled)
        if (!enabled && automaticTransfer) pauseTransfer(user = false)
        watchConnectivity()
        if (enabled) maybeDownload()
    }

    override fun check() = checkForUpdate(true)

    private fun checkForUpdate(manual: Boolean) {
        val key = publicKey ?: return
        if (operation?.isActive == true || state.phase == UpdatePhase.Installing) return
        val prior = state
        operation = viewModelScope.launch {
            prefs.attempt()
            failedCheck = true
            // A cached release must not show actionable buttons while this operation owns the files.
            state = state.copy(phase = UpdatePhase.Checking, message = null)
            var success = false
            try {
                val raw = withTimeoutOrNull(25_000) { network.fetchManifest() }
                    ?: throw IOException("检查更新超时")
                val release = withContext(Dispatchers.Default) { verifyUpdateManifest(raw, key) }
                ensureActive()
                val cached = prior.release
                if (cached != null && (release.versionCode < cached.versionCode ||
                        (release.versionCode == cached.versionCode && release.apkSha256 != cached.apkSha256))) {
                    throw UpdateIntegrityException("发布版本记录不一致，已保留上次验证的更新")
                }
                prefs.checked(raw)
                applyRelease(release, manual)
                success = true
                failedCheck = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                val hint = when (e) {
                    is FileNotFoundException -> "GitHub 暂无正式更新清单，请稍后再试"
                    is UpdateIntegrityException -> e.message
                    else -> "暂时无法连接 GitHub，请检查网络后重试"
                }
                // Preserve access to a previously verified download even if GitHub is unavailable.
                state = state.copy(
                    phase = when {
                        prior.release != null -> prior.phase
                        manual || state.visible -> UpdatePhase.Failed
                        else -> prior.phase
                    },
                    message = if (manual || state.visible) hint else prior.message
                )
            } finally {
                operation = null
            }
            if (success) maybeDownload()
        }
    }

    private suspend fun applyRelease(release: UpdateRelease, manual: Boolean) {
        val phase = phaseForRelease(release, BuildConfig.VERSION_CODE, Build.VERSION.SDK_INT)
        val available = phase == UpdatePhase.Available
        val (status, bytes) = withContext(Dispatchers.IO) {
            try {
                files.prepare(release.takeIf { available })
                val target = files.verified(release)
                val partialBytes = files.partial(release).length()
                when {
                    !available -> phase to 0L
                    target.isFile -> {
                        try {
                            verifyUpdateApk(context, target, release)
                            UpdatePhase.Ready to release.apkBytes
                        } catch (_: Exception) {
                            target.delete()
                            UpdatePhase.Available to 0L
                        }
                    }
                    partialBytes in 1..release.apkBytes -> UpdatePhase.Paused to partialBytes
                    else -> UpdatePhase.Available to 0L
                }
            } catch (_: Exception) {
                phase to 0L
            }
        }
        state = state.copy(phase = status, bytes = bytes, release = release.takeUnless { phase == UpdatePhase.Current },
            badge = available && prefs.notify(release), lastCheckedAt = prefs.lastChecked,
            message = if (manual && phase == UpdatePhase.Incompatible) "此版本需要 Android API " + release.minSdk + " 或更高版本" else null)
    }

    override fun skip() {
        val current = state.release ?: return
        if (operation?.isActive == true) return
        prefs.skip(current.versionCode)
        state = state.copy(badge = false, visible = false, showWhatsNew = false)
    }

    override fun remindLater() {
        val current = state.release ?: return
        prefs.later(current.versionCode)
        state = state.copy(badge = false, visible = false, showWhatsNew = false)
    }

    override fun retry() {
        if (failedCheck || state.release == null) check() else download()
    }

    override fun download() {
        val release = state.release ?: return
        if (!state.supported || state.phase !in setOf(UpdatePhase.Failed, UpdatePhase.Paused, UpdatePhase.Available) ||
            operation?.isActive == true) return
        prefs.optIn()
        beginDownload(release, wifi = null)
    }

    private fun beginDownload(release: UpdateRelease, wifi: Network?) {
        automaticTransfer = wifi != null
        failedCheck = false
        state = state.copy(phase = UpdatePhase.Downloading, message = null, badge = true)
        operation = viewModelScope.launch {
            val owner = currentCoroutineContext()[Job]
            try {
                transferLock.withLock {
                    val partial = files.partial(release)
                    val client = if (wifi == null) network else {
                        // Binding both sockets and DNS to the validated, unmetered Wi-Fi
                        // network prevents an automatic download from migrating to mobile data.
                        UpdateNetwork(OkHttpClient.Builder().socketFactory(wifi.socketFactory)
                            .dns(object : okhttp3.Dns {
                                override fun lookup(hostname: String) = wifi.getAllByName(hostname).toList()
                            }).build())
                    }
                    withContext(Dispatchers.IO) { files.prepare(release) }
                    client.download(release, partial) { bytes ->
                        viewModelScope.launch {
                            if (operation === owner && state.phase == UpdatePhase.Downloading)
                                state = state.copy(bytes = bytes)
                        }
                    }
                    ensureActive()
                    state = state.copy(phase = UpdatePhase.Verifying, bytes = release.apkBytes)
                    withContext(Dispatchers.IO) {
                        verifyUpdateApk(context, partial, release)
                        ensureActive()
                        files.promote(release)
                    }
                    state = state.copy(phase = UpdatePhase.Ready)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                val saved = withContext(Dispatchers.IO) {
                    if (e is UpdateIntegrityException) files.discard(release)
                    files.partial(release).length().coerceAtMost(release.apkBytes)
                }
                state = state.copy(phase = UpdatePhase.Failed,
                    bytes = saved,
                    message = when (e) {
                        is UpdateIntegrityException -> e.message
                        is IOException -> if (saved > 0) "下载中断，已保留进度。请确认网络和剩余空间后重试"
                            else "下载中断，请确认网络和剩余空间后重试"
                        else -> "无法保存更新，请检查可用空间后重试"
                    })
            } finally {
                if (operation === owner) {
                    automaticTransfer = false
                    watchConnectivity()
                }
            }
        }
    }

    override fun pause() = pauseTransfer(user = true)
    private fun pauseTransfer(user: Boolean) {
        val release = state.release ?: return
        if (state.phase != UpdatePhase.Downloading) return
        if (user) prefs.setPaused(release)
        automaticTransfer = false
        val task = operation
        operation = null
        task?.cancel()
        state = state.copy(phase = UpdatePhase.Paused,
            message = if (user) null else "自动下载已暂停，可手动继续")
        viewModelScope.launch {
            task?.join()
            val saved = transferLock.withLock {
                withContext(Dispatchers.IO) { files.partial(release).length().coerceAtMost(release.apkBytes) }
            }
            if (state.phase == UpdatePhase.Paused && state.release == release && operation == null) {
                state = state.copy(bytes = saved)
            }
        }
        watchConnectivity()
    }

    override fun install() {
        val release = state.release ?: return
        if (state.phase !in setOf(UpdatePhase.Ready, UpdatePhase.Permission) || !state.supported || operation?.isActive == true) return
        if (!context.packageManager.canRequestPackageInstalls()) {
            if (state.phase == UpdatePhase.Permission) {
                waitingPermission = true
                channel.trySend(UpdateEvent.Permission)
            } else state = state.copy(phase = UpdatePhase.Permission, message = null)
            return
        }
        val file = files.verified(release)
        state = state.copy(phase = UpdatePhase.Verifying, message = null)
        operation = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { verifyUpdateApk(context, file, release) }
                if (state.visible) {
                    state = state.copy(phase = UpdatePhase.Installing)
                    channel.send(UpdateEvent.Install(file))
                } else state = state.copy(phase = UpdatePhase.Ready)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                withContext(Dispatchers.IO) { files.discard(release) }
                failedCheck = false
                state = state.copy(phase = UpdatePhase.Failed, bytes = 0L, message = "安装包已过期或被修改，请重新下载")
            }
        }
    }

    internal fun permissionResult(busy: Boolean) {
        if (!waitingPermission) return
        waitingPermission = false
        if (state.phase != UpdatePhase.Permission) return
        if (context.packageManager.canRequestPackageInstalls()) {
            state = state.copy(phase = UpdatePhase.Ready, message = null)
            if (!busy && state.visible) install()
        } else state = state.copy(message = "尚未授权，安装包已保留")
    }

    internal fun installerClosed(message: String? = null) {
        waitingPermission = false
        if (state.phase == UpdatePhase.Installing || state.phase == UpdatePhase.Permission) {
            state = state.copy(phase = UpdatePhase.Ready, message = message)
        }
    }

    override fun openReleases() { channel.trySend(UpdateEvent.Releases) }

    internal fun browserUnavailable() {
        state = state.copy(message = "未找到浏览器，请使用浏览器访问 $RELEASE_SITE")
    }

    override fun onCleared() {
        foreground = false
        automaticTransfer = false
        watchConnectivity()
        channel.close()
        super.onCleared()
    }
}
