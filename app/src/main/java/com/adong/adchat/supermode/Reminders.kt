package com.adong.adchat.supermode

import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import com.adong.adchat.R
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal val shiftFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
private val shiftLine = Regex("""(?<!\d)(20\d\d)[./年-](\d{1,2})[./月-](\d{1,2})日?[\s,T，]*(?:上班|早班|晚班|夜班|中班|开始)?[\s,，]*(\d{1,2})[:：](\d\d)(?!\d)""")

/** One dated start per row. Never infer a year, time for a named shift, or the end of a range. */
internal fun parseShifts(text: String): List<LocalDateTime> = text.lineSequence().mapNotNull { row ->
    if (row.contains("休息") || row.contains("休假") || row.contains("请假")) return@mapNotNull null
    val match = shiftLine.find(row) ?: return@mapNotNull null
    val values = match.groupValues.drop(1).map { it.toInt() }
    runCatching { LocalDateTime.of(values[0], values[1], values[2], values[3], values[4]) }.getOrNull()
}.distinct().sorted().toList()

internal data class Shift(val start: LocalDateTime, val lead: Int) {
    val key get() = "$start/$lead"
    fun startMillis(zone: ZoneId) = start.atZone(zone).toInstant().toEpochMilli()
    fun alarmMillis(zone: ZoneId) = startMillis(zone) - lead * 60_000L
}

internal const val SHIFT_CHANNEL = "aster_shifts"
internal const val TIP_CHANNEL = "aster_super_suggestions"
internal const val TASK_CHANNEL = "aster_super_task"
internal const val TASK_NOTIFICATION = 9398

internal fun Context.canNotify(channel: String): Boolean {
    val manager = getSystemService(NotificationManager::class.java)
    return manager.areNotificationsEnabled() && manager.getNotificationChannel(channel)?.importance != NotificationManager.IMPORTANCE_NONE
}

internal fun Context.superNotification(channel: String, title: String, body: String): NotificationCompat.Builder {
    val name = when (channel) {
        SHIFT_CHANNEL -> "上班提醒"
        TIP_CHANNEL -> "主动建议"
        else -> "购物代办"
    }
    val priority = if (channel == SHIFT_CHANNEL) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT
    getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(channel, name, priority))
    return NotificationCompat.Builder(this, channel).setSmallIcon(R.drawable.ic_super_star)
        .setContentTitle(title).setContentText(body).setStyle(NotificationCompat.BigTextStyle().bigText(body))
        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setAutoCancel(true)
}

internal fun Context.openPanel(panel: Panel, draft: String = "", code: Int = panel.ordinal): PendingIntent =
    PendingIntent.getActivity(this, code, SuperModeActivity.intent(this, panel, draft),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

internal class ShiftAlarms(private val context: Context) {
    private val store = SuperStore(context)
    private val alarms = context.getSystemService(AlarmManager::class.java)
    val exact get() = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()
    val items: List<Shift> get() = store.prefs.getStringSet("shifts", emptySet()).orEmpty().mapNotNull {
        runCatching { Shift(LocalDateTime.parse(it.substringBefore('/')), it.substringAfter('/').toInt()) }.getOrNull()
    }.sortedBy { it.start }

    private fun token(item: Shift): PendingIntent {
        val intent = Intent(context, SuperReceiver::class.java).setAction(SuperReceiver.SHIFT)
            .setData(Uri.Builder().scheme("aster-shift").authority("local").appendPath(item.key).build())
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    fun replace(next: List<Shift>, now: Long = System.currentTimeMillis()) {
        val zone = ZoneId.systemDefault()
        val valid = next.distinctBy { it.start }.filter { it.lead in 1..1440 && it.startMillis(zone) > now }
        require(valid.size <= 90) { "最多保留 90 个未来班次" }
        val previous = items
        store.prefs.edit().putStringSet("shifts", valid.map { it.key }.toSet()).apply()
        previous.filter { !store.enabled || it !in valid }.forEach { alarms.cancel(token(it)) }
        if (!store.enabled) return
        valid.forEach {
            val at = it.alarmMillis(zone).coerceAtLeast(now)
            val pending = token(it)
            if (exact) {
                try {
                    alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
                    return@forEach
                } catch (_: SecurityException) { /* Access revoked between check and schedule. */ }
            }
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        }
    }

    fun fire(key: String?) {
        val item = items.find { it.key == key } ?: return
        if (!store.enabled) return
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        if (item.alarmMillis(zone) > now) return replace(items, now)
        replace(items - item, now)
        if (item.startMillis(zone) <= now || !context.canNotify(SHIFT_CHANNEL)) return
        val launch = store.carApp.takeIf(String::isNotBlank)?.let { context.packageManager.getLaunchIntentForPackage(it) }
        val action = if (launch != null) PendingIntent.getActivity(context, 9321, launch,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) else context.openPanel(Panel.Shifts)
        val hint = if (launch == null) "请在车企 App 中打开空调。" else "轻触打开车企 App，确认车辆状态后开启空调。"
        val note = context.superNotification(SHIFT_CHANNEL, "${item.start.toLocalTime()} 上班 · 记得开汽车空调", hint)
            .setContentIntent(action).setTimeoutAfter(item.startMillis(zone) - now)
        context.getSystemService(NotificationManager::class.java).notify(item.key, 9321, note.build())
    }
}

class SuperReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            SHIFT -> ShiftAlarms(context).fire(intent.data?.lastPathSegment)
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED, AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> {
                val alarms = ShiftAlarms(context)
                if (alarms.items.isNotEmpty()) alarms.replace(alarms.items)
            }
            STOP -> ShoppingSession.stop(context, "已由你停止")
            MUTE -> {
                val pkg = intent.data?.lastPathSegment ?: return
                val store = SuperStore(context)
                store.apps = store.apps - pkg
                context.getSystemService(NotificationManager::class.java).cancel(pkg, 9322)
            }
        }
    }

    companion object {
        const val SHIFT = "aster.super.SHIFT"
        const val STOP = "aster.super.STOP"
        const val MUTE = "aster.super.MUTE"
    }
}

/** Count distinct visits, not UI changes. Only opted-in applications are kept, in RAM. */
internal class Visits {
    private val visits = mutableMapOf<String, MutableList<Long>>()
    private var active: String? = null
    private var lastTip: Long? = null

    fun enter(pkg: String, allowed: Set<String>, threshold: Int, now: Long): Boolean {
        visits.keys.retainAll(allowed)
        val current = pkg.takeIf { it in allowed }
        if (current == active) return false
        active = current
        if (current == null) return false
        val history = visits.getOrPut(current) { mutableListOf() }
        history.removeAll { now - it > 30 * 60_000L }
        if (history.lastOrNull()?.let { now - it < 15_000 } == true) return false
        history += now
        if (history.size < threshold || lastTip?.let { now - it < 60 * 60_000L } == true) return false
        lastTip = now
        visits.clear()
        return true
    }
}

internal class SuggestionHost(private val context: Context) {
    private val store = SuperStore(context)
    private var visits = Visits()
    fun changed(packageName: CharSequence?) {
        if (!store.enabled || !store.suggestions) {
            visits = Visits()
            return
        }
        val pkg = packageName?.toString() ?: return
        if (context.getSystemService(KeyguardManager::class.java).isKeyguardLocked ||
            ShoppingSession.active != null || !context.canNotify(TIP_CHANNEL)) return
        if (!visits.enter(pkg, store.apps, store.threshold, SystemClock.elapsedRealtime())) return
        val (panel, draft, message) = when (pkg) {
            MEITUAN -> Triple(Panel.Tasks, "帮我点杯奶茶", "要按你的口味挑一杯奶茶吗？")
            JD -> Triple(Panel.Tasks, "帮我在京东挑双鞋", "要按你的偏好在京东挑鞋吗？")
            else -> Triple(Panel.Memory, "", "想记住这里的偏好吗？选一张截图，核对后再保存。")
        }
        val mute = Intent(context, SuperReceiver::class.java).setAction(SuperReceiver.MUTE)
            .setData(Uri.Builder().scheme("aster-mute").authority("local").appendPath(pkg).build())
        val action = PendingIntent.getBroadcast(context, 0, mute, PendingIntent.FLAG_IMMUTABLE)
        val note = context.superNotification(TIP_CHANNEL, "Aster · 常用应用建议", message)
            .setContentIntent(context.openPanel(panel, draft, pkg.hashCode()))
            .addAction(0, "不再提示此应用", action).setTimeoutAfter(300_000)
        context.getSystemService(NotificationManager::class.java).notify(pkg, 9322, note.build())
    }
}
