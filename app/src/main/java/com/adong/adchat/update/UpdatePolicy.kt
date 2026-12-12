package com.adong.adchat.update

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.adong.adchat.BuildConfig
import java.io.File

internal fun automaticCheckDue(now: Long, previous: Long): Boolean =
    previous <= 0 || previous > now || now - previous >= MIN_CHECK_INTERVAL_MS

internal fun phaseForRelease(release: UpdateRelease, installedCode: Int, sdk: Int): UpdatePhase = when {
    release.versionCode <= installedCode -> UpdatePhase.Current
    release.minSdk > sdk -> UpdatePhase.Incompatible
    else -> UpdatePhase.Available
}

internal fun shouldNotify(version: Int, skipped: Int, postponed: Int, until: Long, now: Long) =
    version != skipped && (version != postponed || until <= now || until - now > MIN_CHECK_INTERVAL_MS)

internal fun Context.updateWifi(): Network? {
    val manager = getSystemService(ConnectivityManager::class.java) ?: return null
    val network = manager.activeNetwork ?: return null
    val caps = manager.getNetworkCapabilities(network) ?: return null
    return network.takeIf {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}

/** Only the verified directory is exported, and only via a per-file, read-only URI grant. */
internal class UpdateFiles(private val base: File) {
    private val root = File(base, "aster_updates")
    private val ready = File(root, "ready")

    fun partial(release: UpdateRelease) = File(root, release.apkSha256 + ".partial.apk")
    fun verified(release: UpdateRelease) = File(ready, release.apkName)
    fun prepare(release: UpdateRelease?) {
        if (release != null) check(ready.isDirectory || ready.mkdirs())
        root.listFiles()?.filter { it.isFile && it.name.endsWith(".partial.apk") }?.forEach {
            if (release == null || it != partial(release)) it.delete()
        }
        ready.listFiles()?.filter { it.isFile && it.name.endsWith(".apk") }?.forEach {
            if (release == null || it != verified(release)) it.delete()
        }
    }

    fun promote(release: UpdateRelease) {
        check(partial(release).renameTo(verified(release))) { "无法保存安装包" }
    }

    fun discard(release: UpdateRelease) {
        partial(release).delete()
        verified(release).delete()
    }
}

internal class UpdatePreferences(context: Context) {
    private val prefs = context.getSharedPreferences("aster_updates", Context.MODE_PRIVATE)

    val lastAttempt get() = prefs.getLong("attempt", 0)
    val lastChecked get() = prefs.getLong("checked", 0)
    val manifest get() = prefs.getString("envelope", null)
    val hasNewNotes get() = prefs.getInt("readCode", BuildConfig.VERSION_CODE) < BuildConfig.VERSION_CODE
    val auto get() = prefs.getBoolean("auto", true)
    val wifi get() = auto && prefs.getBoolean("wifi", false)
    fun paused(release: UpdateRelease) = prefs.getString("paused", null) == release.apkSha256
    fun notify(release: UpdateRelease, now: Long = System.currentTimeMillis()): Boolean =
        shouldNotify(release.versionCode, prefs.getInt("skipped", -1), prefs.getInt("later", -1),
            prefs.getLong("until", 0), now)

    fun initial() {
        if (!prefs.contains("readCode")) prefs.edit().putInt("readCode", BuildConfig.VERSION_CODE).apply()
    }
    fun markRead() = prefs.edit().putInt("readCode", BuildConfig.VERSION_CODE).apply()
    fun setAuto(value: Boolean) = prefs.edit().putBoolean("auto", value).apply {
        if (!value) putBoolean("wifi", false)
    }.apply()
    fun setWifi(value: Boolean) = prefs.edit().putBoolean("wifi", value).apply()
    fun checked(raw: ByteArray) = prefs.edit().putLong("checked", System.currentTimeMillis())
        .putString("envelope", raw.toString(Charsets.UTF_8)).apply()
    fun attempt() = prefs.edit().putLong("attempt", System.currentTimeMillis()).apply()
    fun skip(code: Int) = prefs.edit().putInt("skipped", code).apply()
    fun later(code: Int) = prefs.edit().putInt("later", code)
        .putLong("until", System.currentTimeMillis() + MIN_CHECK_INTERVAL_MS).apply()
    fun optIn() = prefs.edit().remove("later").remove("until").remove("skipped").remove("paused").apply()
    fun setPaused(release: UpdateRelease) = prefs.edit().putString("paused", release.apkSha256).apply()
}
