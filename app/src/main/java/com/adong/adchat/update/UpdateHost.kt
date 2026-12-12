package com.adong.adchat.update

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.adong.adchat.ui.ForegroundEffect
import com.adong.adchat.ui.screens.UpdateSheet
import java.io.File

internal fun updateInstallerIntent(context: Context, file: File): Intent {
    val content = FileProvider.getUriForFile(context, context.packageName + ".files", file)
    return Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(content, "application/vnd.android.package-archive")
        clipData = ClipData.newRawUri("Aster", content)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

/** Launch system UI only after an explicit action, while the app is in the foreground. */
@Composable
internal fun UpdateHost(updater: UpdateViewModel, busy: () -> Boolean) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentBusy by rememberUpdatedState(busy)
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        updater.permissionResult(currentBusy())
    }
    val installer = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        updater.installerClosed()
    }
    ForegroundEffect(updater) { updater.onForeground() }
    LaunchedEffect(lifecycle, updater) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            updater.events.collect { event ->
                if (event !is UpdateEvent.Releases && (currentBusy() || !updater.state.visible)) {
                    updater.installerClosed("请等当前任务完成后再安装")
                    return@collect
                }
                try {
                    when (event) {
                        UpdateEvent.Permission -> permission.launch(Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName)))
                        is UpdateEvent.Install -> installer.launch(updateInstallerIntent(context, event.file))
                        UpdateEvent.Releases -> context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(RELEASE_SITE)))
                    }
                } catch (_: Exception) {
                    if (event is UpdateEvent.Releases) updater.browserUnavailable()
                    else updater.installerClosed("无法打开系统安装界面，请检查设备设置，或从 GitHub 发布页手动安装")
                }
            }
        }
    }
    val visible by remember(updater) { derivedStateOf { updater.state.visible } }
    if (visible) UpdateSheet(updater, currentBusy())
}
