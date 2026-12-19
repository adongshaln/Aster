package com.adong.adchat.supermode

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.adong.adchat.data.ChatImageAttachment
import com.adong.adchat.data.ConfigStore
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.theme.*
import com.adong.adchat.ui.theme.Surface as Paper
import rikka.shizuku.Shizuku

class SuperModeActivity : ComponentActivity() {
    internal companion object {
        fun intent(context: Context, panel: Panel = Panel.Home, draft: String = "") =
            Intent(context, SuperModeActivity::class.java).putExtra("panel", panel.name).putExtra("draft", draft.take(180))

        // A crop never goes through Binder, saved state, a cache directory or the device gallery.
        private var pending: Pair<String, ChatImageAttachment>? = null
        fun fromCrop(context: Context, image: ChatImageAttachment): Intent {
            val token = java.util.UUID.randomUUID().toString()
            pending = token to image
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                if (pending?.first == token) pending = null
            }, 30_000)
            return intent(context, Panel.Memory).putExtra("crop", token)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (getSharedPreferences("aster_privacy", MODE_PRIVATE).getBoolean("screen", false))
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        val store = SuperStore(this)
        val config = ConfigStore(this).load()
        val initial = Panel.entries.find { it.name == intent.getStringExtra("panel") } ?: Panel.Home
        val token = intent.getStringExtra("crop")
        val selected = pending?.takeIf { it.first == token }?.second
        if (selected != null) pending = null
        val draft = intent.getStringExtra("draft").orEmpty()
        setContent {
            AsterTheme(themeMode = config.themeMode, themeFamily = config.themeFamily) {
                var panel by rememberSaveable { mutableStateOf(initial) }
                var crop by remember { mutableStateOf(selected) }
                var input by remember { mutableStateOf(draft) }
                val tick = refreshOnResume(store)
                val enabled = remember(tick) { store.enabled }
                fun back() {
                    if (panel == Panel.Home || panel == initial) finish()
                    else {
                        input = ""
                        crop = null
                        panel = Panel.Home
                    }
                }
                BackHandler { back() }
                Column(Modifier.fillMaxSize().background(Canvas).safeDrawingPadding().imePadding()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = Ink) }
                        Text(panel.title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                            fontFamily = FontFamily.Serif, color = Ink)
                        Text("预览", Modifier.padding(end = 12.dp).background(AccentSoft, AsterShape.pill)
                            .padding(horizontal = 12.dp, vertical = 5.dp), color = AccentInk, style = MaterialTheme.typography.labelMedium)
                    }
                    key(panel) {
                        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp, 8.dp),
                            verticalArrangement = Arrangement.spacedBy(13.dp)) {
                            if (panel == Panel.Home || !enabled) {
                                AdToggleCard("启用 Super Mode", "单独选择要用的能力。关闭后暂停代办、主动建议和上班提醒，保留本地资料。",
                                    enabled, { value ->
                                        store.enabled = value
                                        if (!value) {
                                            ShoppingSession.stop(this@SuperModeActivity, "Super Mode 已关闭")
                                            val manager = getSystemService(NotificationManager::class.java)
                                            store.apps.forEach { manager.cancel(it, 9322) }
                                        }
                                        ShiftAlarms(this@SuperModeActivity).run { replace(items) }
                                    })
                            }
                            if (panel == Panel.Home) {
                                SuperHome(store, tick, enabled) { panel = it }
                            } else if (enabled) {
                                when (panel) {
                                    Panel.Memory -> MemoryPanel(store, tick, input, crop) { crop = null }
                                    Panel.Tasks -> TaskPanel(store, tick, input)
                                    Panel.Shifts -> ShiftPanel(store, tick)
                                    Panel.Suggestions -> SuggestionPanel(store, tick)
                                    else -> Unit
                                }
                            }
                            Spacer(Modifier.height(24.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun refreshOnResume(store: SuperStore): Int {
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, store) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) tick++ }
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> tick++ }
        store.prefs.registerOnSharedPreferenceChangeListener(listener)
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            store.prefs.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }
    return tick
}

@Composable
internal fun SuperDraftAction(store: SuperStore, draft: String) {
    val tick = refreshOnResume(store)
    val enabled = remember(tick) { store.enabled }
    if (!enabled) return
    val panel = draftPanel(draft) ?: return
    val context = LocalContext.current
    AsterPillButton(if (panel == Panel.Memory) "核对并记住" else "打开${panel.title}",
        { context.startActivity(SuperModeActivity.intent(context, panel, draft)) },
        Modifier.padding(horizontal = 18.dp, vertical = 5.dp), compact = true, icon = Icons.Rounded.AutoAwesome)
}

@Composable
private fun SuperHome(store: SuperStore, tick: Int, enabled: Boolean, open: (Panel) -> Unit) {
    val context = LocalContext.current
    val count = remember(tick) { store.notes.size }
    val suggestions = remember(tick) { store.candidates().size }
    val shifts = remember(tick) { ShiftAlarms(context).items.size }
    val appCount = remember(tick) { store.apps.size }
    AsterSectionLabel("个人助手")
    HomeRow(Panel.Memory, Icons.Rounded.BookmarkBorder, if (suggestions > 0) "$suggestions 条重复选择待核对" else "已记住 $count 条偏好 · 支持框选和截图", enabled, open)
    HomeRow(Panel.Tasks, Icons.Rounded.LocalMall, "美团外卖选奶茶 · 京东挑鞋", enabled, open)
    HomeRow(Panel.Shifts, Icons.Rounded.Alarm, "$shifts 个班次 · 提醒开启汽车空调", enabled, open)
    HomeRow(Panel.Suggestions, Icons.Rounded.TipsAndUpdates, "仅限选中的 $appCount 个应用 · 可调频率", enabled, open)
    if (enabled) {
        AsterSectionLabel("可选的系统连接")
        BridgePanel(store, tick)
    } else Hint("开启后可逐项设置。默认不在后台截屏，不自动发送个人资料。")
}

@Composable
private fun BridgePanel(store: SuperStore, tick: Int) {
    val context = LocalContext.current
    var revision by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val onReady = Shizuku.OnBinderReceivedListener { revision++ }
        val onDead = Shizuku.OnBinderDeadListener { revision++ }
        val onResult = Shizuku.OnRequestPermissionResultListener { _, _ -> revision++ }
        Shizuku.addBinderReceivedListener(onReady)
        Shizuku.addBinderDeadListener(onDead)
        Shizuku.addRequestPermissionResultListener(onResult)
        onDispose {
            Shizuku.removeBinderReceivedListener(onReady)
            Shizuku.removeBinderDeadListener(onDead)
            Shizuku.removeRequestPermissionResultListener(onResult)
        }
    }
    val granted = remember(tick, revision) { ScreenBridge.authorized() }
    val running = remember(tick, revision) { Shizuku.pingBinder() }
    Block {
        Heading("Shizuku · 星岛框选")
        Hint("请先在设置中开启星岛。未使用触摸兼容时，长按墨线圈下缘可截一帧。原图只留在内存，框选后可以转入记忆。")
        if (granted) {
            AdToggleCard("允许长按截屏", "关闭后可在 Shizuku 中撤销授权。", remember(tick) { store.capture }, { store.capture = it })
        } else if (running) {
            AsterPillButton("申请 Shizuku 授权", {
                runCatching { Shizuku.requestPermission(701) }.onFailure { context.tip("请确认 Shizuku 版本和授权状态") }
            })
        } else Hint("未连接。需要 Shizuku 13 或更高版本。其他功能可独立使用。")
    }
}

@Composable
private fun HomeRow(panel: Panel, icon: ImageVector, detail: String, enabled: Boolean, open: (Panel) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(AsterShape.card).background(Paper)
        .clickable(enabled = enabled) { open(panel) }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        Icon(icon, null, Modifier.background(AccentSoft, AsterShape.control).padding(10.dp).size(22.dp),
            tint = if (enabled) AccentInk else MutedInk)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Heading(panel.title)
            Hint(detail)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = MutedInk)
    }
}

@Composable
internal fun Block(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(Paper, AsterShape.card).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

@Composable
internal fun Heading(value: String) = Text(value, color = Ink, style = MaterialTheme.typography.titleMedium,
    fontWeight = FontWeight.SemiBold)

@Composable
internal fun Hint(value: String) = Text(value, color = MutedInk, style = MaterialTheme.typography.bodySmall)

@Composable
internal fun Field(label: String, value: String, limit: Int = 120, lines: Int = 1, number: Boolean = false, onChange: (String) -> Unit) {
    OutlinedTextField(value, { if (it.length <= limit) onChange(it) }, Modifier.fillMaxWidth(),
        shape = AsterShape.control, label = { Text(label) }, singleLine = lines == 1, maxLines = lines,
        keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else KeyboardType.Text))
}

@Composable
internal fun Choices(options: List<String>, selected: String, choose: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { value -> AsterPillButton(value, { choose(value) }, compact = true, selected = selected == value) }
    }
}

internal fun Context.tip(text: String) { Toast.makeText(this, text, Toast.LENGTH_SHORT).show() }
