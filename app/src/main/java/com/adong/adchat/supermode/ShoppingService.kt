package com.adong.adchat.supermode

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The task itself is never written to disk, revived after process death or accepted via an intent. */
internal object ShoppingSession {
    var service by mutableStateOf<ShoppingService?>(null)
    var active by mutableStateOf<ShoppingPlan?>(null)
        private set
    var status by mutableStateOf("")
        private set

    fun start(context: Context, plan: ShoppingPlan) {
        val host = service ?: return
        if (!SuperStore(context).enabled || active != null || !context.canNotify(TASK_CHANNEL)) return
        require(plan.issue == null)
        val intent = context.packageManager.getLaunchIntentForPackage(plan.pkg)
        if (intent == null) {
            status = "未安装${if (plan.isDrink) "美团外卖独立版" else "京东"}，请先安装或复制搜索词。"
            return
        }
        active = plan
        runCatching {
            report(context, "正在打开${if (plan.isDrink) "美团外卖" else "京东"}")
            context.startActivity(intent)
            SuperStore(context).observeChoice(plan)
            host.begin()
        }.onFailure { stop(context, "未能打开应用，请手动搜索。") }
    }

    fun report(context: Context, text: String) {
        status = text
        val running = active != null
        val note = context.superNotification(TASK_CHANNEL, if (running) "Aster 正在代办" else "Aster 已停止操作", text)
            .setContentIntent(context.openPanel(Panel.Tasks)).setOnlyAlertOnce(true)
            .setOngoing(running).setAutoCancel(!running)
        if (running) {
            val stop = PendingIntent.getBroadcast(context, 0, Intent(context, SuperReceiver::class.java).setAction(SuperReceiver.STOP),
                PendingIntent.FLAG_IMMUTABLE)
            note.addAction(0, "立即停止", stop)
        }
        context.getSystemService(NotificationManager::class.java).notify(TASK_NOTIFICATION, note.build())
    }

    fun stop(context: Context, reason: String) {
        if (active == null) return
        active = null
        service?.halt()
        status = reason
        runCatching { report(context, reason) }
    }
}

/** Separate from Star Island. The service only visits nodes while a visible, bounded task is running. */
class ShoppingService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var step = Step()
    private var entered = false
    private var started = 0L
    private var lastChange = 0L
    private val check = Runnable {
        runCatching { tick() }.onFailure { stop("页面已变化，请自行继续。") }
    }

    override fun onServiceConnected() { ShoppingSession.service = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = stop("服务中断，已停止代办。")
    override fun onDestroy() {
        if (ShoppingSession.service === this) {
            stop("服务断开，已停止代办。")
            ShoppingSession.service = null
        }
        halt()
        super.onDestroy()
    }

    internal fun begin() {
        halt()
        step = Step()
        entered = false
        started = SystemClock.elapsedRealtime()
        lastChange = started
        handler.postDelayed(check, 900)
    }
    internal fun halt() = handler.removeCallbacks(check)
    private fun stop(reason: String) = ShoppingSession.stop(this, reason)

    private fun tick() {
        val plan = ShoppingSession.active ?: return
        val now = SystemClock.elapsedRealtime()
        if (!SuperStore(this).enabled || !canNotify(TASK_CHANNEL) ||
            !getSystemService(PowerManager::class.java).isInteractive || getSystemService(KeyguardManager::class.java).isKeyguardLocked)
            return stop("屏幕或权限状态已改变，已停止。")
        if (now - started > 60_000 || now - lastChange > 8_000)
            return stop("没有找到明确可用的下一步，请核对当前页面并手动继续。")
        val root = rootInActiveWindow
        if (root?.packageName?.toString() != plan.pkg) {
            if (entered || (root != null && root.packageName?.toString() != packageName)) return stop("离开目标应用，已停止。")
            handler.postDelayed(check, 500)
            return
        }
        entered = true
        val controls = ArrayList<Control>()
        val targets = ArrayList<AccessibilityNodeInfo?>()
        val labels = ArrayList<AccessibilityNodeInfo>()
        fun AccessibilityNodeInfo.label() = (text ?: contentDescription ?: hintText ?: "").take(180).toString().trim()
        var count = 0
        fun visit(node: AccessibilityNodeInfo, parent: AccessibilityNodeInfo?, depth: Int) {
            if (++count > 600 || depth > 25 || node.packageName?.toString() != plan.pkg) return
            if (node.isPassword) {
                controls.add(Control("输入密码", clickable = false))
                targets.add(null)
                labels.add(node)
                return
            }
            val target = if (node.isClickable) node.takeIf { it.isEnabled } else parent
            if (node.isVisibleToUser) {
                val label = node.label()
                if (label.isNotBlank() || node.isEditable) {
                    controls.add(Control(label, node.isEditable && node.isEnabled, target != null, node.isChecked || node.isSelected))
                    targets.add(if (node.isEditable) node else target)
                    labels.add(node)
                }
            }
            for (i in 0 until node.childCount) {
                if (count > 600) break
                node.getChild(i)?.let { visit(it, target, depth + 1) }
            }
        }
        visit(root, null, 0)
        if (count > 600) return stop("页面过于复杂，请自行核对。")
        val action = ShoppingFlow.decide(plan, step, controls)
        if (action == null) {
            handler.postDelayed(check, 650)
            return
        }
        val next = action.next ?: return stop(action.status)
        val target = targets.getOrNull(action.index) ?: return stop("控件不可用。")
        val label = labels[action.index]
        val expected = controls[action.index].label
        val window = rootInActiveWindow
        if (window?.packageName?.toString() != plan.pkg || window.windowId != root.windowId ||
            !label.refresh() || !label.isVisibleToUser || label.label() != expected ||
            !target.refresh() || !target.isVisibleToUser || !target.isEnabled || target.isPassword ||
            target.packageName?.toString() != plan.pkg || target.windowId != root.windowId ||
            ShoppingFlow.protectedAction("${target.text} ${target.contentDescription}") ||
            (target != label && ShoppingFlow.actionLabel("${target.text} ${target.contentDescription}"))) {
            return stop("页面已变化，请自行继续。")
        }
        val performed = if (action.fill) {
            target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, plan.query)
            })
        } else target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        if (!performed) return stop("无法操作当前控件，请手动继续。")
        step = next
        lastChange = now
        ShoppingSession.report(this, action.status)
        handler.postDelayed(check, 1100)
    }
}
