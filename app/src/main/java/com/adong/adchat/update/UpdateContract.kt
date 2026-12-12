package com.adong.adchat.update

import androidx.compose.runtime.staticCompositionLocalOf

internal const val RELEASE_SITE = "https://github.com/adongshaln/Aster/releases"
internal const val OFFICIAL_PACKAGE = "com.adong.adchat"
internal const val MIN_CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000
internal const val MAX_APK_BYTES = 200L * 1024 * 1024

internal data class UpdateRelease(
    val versionCode: Int,
    val versionName: String,
    val minSdk: Int,
    val apkBytes: Long,
    val apkSha256: String,
    val notes: String
) {
    val apkName get() = "Aster-v$versionName.apk"
    val apkUrl get() = "$RELEASE_SITE/download/v$versionName/$apkName"
}

internal enum class UpdatePhase {
    Idle, Checking, Current, Available, Downloading, Paused, Verifying, Ready, Permission, Installing, Failed, Incompatible
}

internal data class UpdateState(
    val phase: UpdatePhase = UpdatePhase.Idle,
    val release: UpdateRelease? = null,
    val autoCheck: Boolean = true,
    val wifiAutoDownload: Boolean = false,
    val lastCheckedAt: Long = 0L,
    val bytes: Long = 0L,
    val message: String? = null,
    val visible: Boolean = false,
    val badge: Boolean = false,
    val currentNotes: String = "",
    val supported: Boolean = true,
    val showWhatsNew: Boolean = false
) {
    val progress: Float get() = release?.apkBytes?.takeIf { it > 0L }?.let {
        (bytes.toDouble() / it).toFloat().coerceIn(0f, 1f)
    } ?: 0f
}

internal interface UpdateActions {
    val state: UpdateState
    fun open()
    fun dismiss()
    fun check()
    fun setAutoCheck(enabled: Boolean)
    fun setWifiAutoDownload(enabled: Boolean)
    fun download()
    fun pause()
    fun retry()
    fun install()
    fun skip()
    fun remindLater()
    fun openReleases()
}

internal val LocalUpdater = staticCompositionLocalOf<UpdateActions?> { null }
