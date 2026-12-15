package com.adong.adchat.island

/** An enabled preference, permission grants and an attached window are three different things. */
internal enum class IslandRuntime { Stopped, Starting, Attached, Hidden, StartFailed, WindowFailed }

internal enum class IslandStatus(val title: String, val hint: String) {
    Off("未启用", "开启后可在其他应用上方使用星岛。"),
    Overlay("需要悬浮窗权限", "允许 Aster 在其他应用上方显示星岛。"),
    Notifications("需要通知权限", "Aster 通过常驻通知显示运行状态，也可从通知关闭星岛。"),
    Starting("正在启动", "正在准备悬浮入口。"),
    Visible("运行中", "点按顶部入口处理剪贴板内容，横屏和全屏时会自动收起。"),
    Hidden("已自动收起", "解锁、退出全屏或回到竖屏后会恢复。"),
    Blocked("未能启动", "请保持 Aster 在前台重试，并检查系统对后台运行的限制。"),
    MissingWindow("悬浮窗未显示", "系统未能添加悬浮窗，请核对悬浮窗权限后重试。")
}

internal fun islandStatus(enabled: Boolean, overlay: Boolean, notifications: Boolean, runtime: IslandRuntime): IslandStatus =
    when {
        !enabled -> IslandStatus.Off
        !overlay -> IslandStatus.Overlay
        !notifications -> IslandStatus.Notifications
        runtime == IslandRuntime.Starting -> IslandStatus.Starting
        runtime == IslandRuntime.Attached -> IslandStatus.Visible
        runtime == IslandRuntime.Hidden -> IslandStatus.Hidden
        runtime == IslandRuntime.WindowFailed -> IslandStatus.MissingWindow
        else -> IslandStatus.Blocked
    }
