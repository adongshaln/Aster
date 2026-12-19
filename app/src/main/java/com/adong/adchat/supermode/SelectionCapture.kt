package com.adong.adchat.supermode

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.IBinder
import android.os.ParcelFileDescriptor
import com.adong.adchat.BuildConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/** Non-daemon Shizuku service. Single capture, no caller-provided parameters, no files or network. */
class SelectionCapture : ISelectionCapture.Stub() {
    private val used = AtomicBoolean()
    override fun destroy() { exitProcess(0) }

    override fun takeFrame(): ParcelFileDescriptor {
        check(used.compareAndSet(false, true))
        val (reader, writer) = ParcelFileDescriptor.createPipe()
        thread(name = "aster-selection") {
            ParcelFileDescriptor.AutoCloseOutputStream(writer).use { out ->
                runCatching {
                    val capture = ProcessBuilder("/system/bin/screencap", "-p").start()
                    try { capture.inputStream.use { it.copyTo(out) } } finally { capture.destroy() }
                }
            }
        }
        return reader
    }
}

internal object ScreenBridge {
    fun authorized() = runCatching {
        Shizuku.pingBinder() && Shizuku.getVersion() >= 13 &&
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    fun allowed(context: Context): Boolean {
        val store = SuperStore(context)
        return store.enabled && store.capture && authorized()
    }

    suspend fun capture(context: Context): Bitmap {
        check(allowed(context)) { "Shizuku 尚未连接或未获授权" }
        val args = Shizuku.UserServiceArgs(ComponentName(context, SelectionCapture::class.java))
            .version(BuildConfig.VERSION_CODE).processNameSuffix("selection").daemon(false)
        val binder = CompletableDeferred<ISelectionCapture>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                if (service != null) binder.complete(ISelectionCapture.Stub.asInterface(service)) else binder.cancel()
            }
            override fun onServiceDisconnected(name: ComponentName?) { binder.cancel() }
        }
        try {
            Shizuku.bindUserService(args, connection)
            val service = binder.await()
            check(allowed(context) && !context.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked)
            return withContext(Dispatchers.IO) {
                ParcelFileDescriptor.AutoCloseInputStream(service.takeFrame()).use {
                    BitmapFactory.decodeStream(it) ?: error("Shizuku 未取得画面，请重新连接或使用星岛触摸兼容")
                }
            }
        } finally {
            runCatching { Shizuku.unbindUserService(args, connection, true) }
        }
    }
}
