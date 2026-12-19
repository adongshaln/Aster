package com.adong.adchat.supermode

import android.Manifest
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.adong.adchat.data.DocumentImport
import com.adong.adchat.island.IslandTouchService
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.ZoneId

private fun Context.open(intent: Intent) {
    runCatching { startActivity(intent) }.onFailure { tip("当前系统无法打开，请手动前往设置") }
}

@Composable
private fun Notifications(channel: String, tick: Int): Boolean {
    val context = LocalContext.current
    var update by remember { mutableIntStateOf(0) }
    val allowed = remember(tick, update) { context.canNotify(channel) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { update++ }
    if (!allowed) {
        Block {
            Hint("请允许通知，用于显示提醒或代办进度与停止按钮。")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (Build.VERSION.SDK_INT >= 33) AsterPillButton("允许通知", { request.launch(Manifest.permission.POST_NOTIFICATIONS) })
                AsterPillButton("通知设置", {
                    context.open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                })
            }
        }
    }
    return allowed
}

@Composable
internal fun TaskPanel(store: SuperStore, tick: Int, draft: String) {
    val context = LocalContext.current
    val notes = remember(tick) { store.notes }
    var topic by rememberSaveable { mutableStateOf(if (topicOf(draft) == Topic.Shoes) Topic.Shoes else Topic.Drink) }
    val drink = topic == Topic.Drink
    var request by rememberSaveable(topic) { mutableStateOf(draft.takeIf { topicOf(it) == topic }.orEmpty()) }
    val related = remember(topic, notes) { notes.filter { it.topic == topic }.take(4) }
    val suggested = remember(request, topic, related) { ShoppingPlan.suggest(topic, request, related) }
    val reader = remember { SuperReader(context) }
    val scopeForModel = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var recommendation by remember(request, topic, related) { mutableStateOf<ShoppingPlan?>(null) }
    var brand by rememberSaveable(suggested) { mutableStateOf(suggested.brand) }
    var product by rememberSaveable(suggested) { mutableStateOf(suggested.product) }
    var options by rememberSaveable(suggested) { mutableStateOf(suggested.options.joinToString(" ")) }
    val plan = suggested.copy(brand = brand.trim(), product = product.trim(),
        options = options.split(Regex("[,，、\\s]+")).filter(String::isNotBlank).distinct())
    var confirm by remember { mutableStateOf<ShoppingPlan?>(null) }
    val ready = ShoppingSession.service != null
    val running = ShoppingSession.active != null
    val status = ShoppingSession.status
    if (status.isNotBlank()) Block {
        Heading(if (running) "正在代办" else "最近一次代办")
        Text(status, color = Ink)
        if (running) AsterPillButton("立即停止", { ShoppingSession.stop(context, "已由你停止") }, destructive = true)
    }
    Choices(listOf("美团外卖", "京东挑鞋"), if (drink) "美团外卖" else "京东挑鞋") {
        topic = if (it == "美团外卖") Topic.Drink else Topic.Shoes
    }
    Block {
        Field("想让 Aster 帮你做什么？", request, 180, 3) { request = it }
        Hint(if (drink) "例如：帮我点杯古茗，三分糖去冰。" else "例如：在京东帮我找双黑色跑鞋，42 码。")
        if (related.isNotEmpty()) {
            Heading("参考的偏好")
            related.forEach { Hint(it.text) }
        }
        Hint("按常见品牌、品类和规格在本机匹配。请核对以下选择，预算、忌口等额外要求需要你确认。")
        if (reader.destination.isNotBlank()) {
            Hint("也可以将上方需求和列出的偏好发送给 ${reader.destination}，请它推荐一款。")
            val answer = recommendation
            if (answer == null) {
                AsterPillButton(if (busy) "正在挑选…" else "发给模型挑选", {
                    scopeForModel.launch {
                        busy = true
                        try { recommendation = reader.recommend(topic, request, related) }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { context.tip("暂时没有可用的推荐，请手动选择") }
                        finally { busy = false }
                    }
                }, enabled = !busy)
            } else {
                Heading("推荐 · ${listOf(answer.brand, answer.product).plus(answer.options).joinToString(" ")}")
                AsterPillButton("填入推荐", {
                    brand = answer.brand
                    product = answer.product
                    options = answer.options.joinToString(" ")
                    recommendation = null
                })
            }
        }
        Field(if (drink) "门店品牌 · 留空自动选" else "品牌 · 可选", brand, 18) { brand = it }
        Field(if (drink) "饮品" else "鞋款", product, 24) { product = it }
        Field(if (drink) "甜度 冰量 杯型 · 空格分隔" else "颜色 尺码 · 空格分隔", options, 22) { options = it }
        TextButton(onClick = {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("搜索词", plan.query))
            context.tip("已复制搜索词")
        }) { Text("复制搜索词 · ${plan.query}") }
    }
    val notify = Notifications(TASK_CHANNEL, tick)
    if (!ready) {
        Block {
            Heading("购物代办权限")
            Hint("需要在系统无障碍设置中单独开启「Aster · 购物代办」。仅在确认任务后，读取美团外卖或京东的可见控件并操作，最长一分钟。")
            AsterPillButton("前往无障碍设置", { context.open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
        }
    }
    val scope = if (drink) "美团外卖独立版" else "京东"
    val detail = if (drink) "搜索门店、选择饮品和规格，最多加购一份并尝试进入结算页。不会提交订单或付款。"
        else "搜索并打开匹配的候选鞋款。尺码、价格和库存由你核对，不加购。"
    Hint("$scope · $detail 切换应用、锁屏或点击通知中的停止按钮可中止。")
    val issue = plan.issue
    if (issue != null) Text(issue, color = Danger)
    AsterPillButton("核对代办", { confirm = plan }, Modifier.fillMaxWidth(),
        enabled = ready && notify && !running && issue == null,
        primary = true)
    AsterPillButton("自行打开$scope", {
        val launch = context.packageManager.getLaunchIntentForPackage(plan.pkg)
        if (launch == null) context.tip("未安装$scope") else context.open(launch)
    }, Modifier.fillMaxWidth(), enabled = !running)
    confirm?.let { task ->
        AdConfirmDialog("允许这一次代办？",
            listOf("$scope · ${task.query}", if (drink) options else "", detail,
                if (drink) "操作后购物车变化不会自动撤销。" else "").filter(String::isNotBlank).joinToString("\n"),
            "开始代办", "返回修改", Icons.Rounded.LocalMall, {
                confirm = null
                ShoppingSession.start(context, task)
            }, { confirm = null })
    }
}

@Composable
internal fun ShiftPanel(store: SuperStore, tick: Int) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val alarms = remember { ShiftAlarms(context) }
    val saved = remember(tick) { alarms.items }
    val exact = remember(tick) { alarms.exact }
    val car = remember(tick) { store.carApp }
    var choosing by remember { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }
    var person by rememberSaveable { mutableStateOf("") }
    var lead by rememberSaveable { mutableStateOf("30") }
    var importing by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            importing = true
            try {
                text = withContext(Dispatchers.IO) { ShiftWorkbook.read(context, uri) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { context.tip("无法读取。请选择有文字层的 PDF、DOCX、XLSX、CSV 或文本。") }
            finally { importing = false }
        }
    }
    val notify = Notifications(SHIFT_CHANNEL, tick)
    Block {
        Heading("导入排班表")
        Hint("文本、CSV、XLSX（sheet1）、PDF 和 DOCX 在本机解析。每行提供日期与上班时间，例 ${LocalDateTime.now().plusDays(1).withHour(9).withMinute(0).format(shiftFormat)}。多人排班请只保留自己的行。")
        AsterPillButton(if (importing) "正在读取" else "选择排班文件", {
            runCatching { picker.launch(DocumentImport.mimeTypes + com.adong.adchat.data.DocumentFiles.XLSX) }.onFailure { context.tip("没有文件选择器") }
        }, enabled = !importing, icon = Icons.Rounded.Description)
        Field("图片中的姓名或工号 · 多人表填写", person, 32) { person = it }
        ImageInput(true, person) { text = it }
        Field("核对或粘贴班次 · 每行一班", text, 40000, 8) { text = it }
        Field("提前分钟数 · 1 到 1440", lead, 4, number = true) { lead = it.filter(Char::isDigit) }
    }
    Block {
        Heading("汽车空调")
        Hint("上班前发送提醒。点击通知可打开选中的车企 App，请在车企 App 中完成开空调操作。")
        AsterPillButton(if (car.isBlank()) "选择车企 App" else "更换 · ${context.appLabel(car)}", { choosing = true })
        if (car.isNotBlank()) TextButton(onClick = { store.carApp = "" }) { Text("仅提醒，不打开应用") }
        if (!exact && Build.VERSION.SDK_INT >= 31) {
            Hint("系统当前只允许大致时间，提醒可能延迟。")
            AsterPillButton("允许准时提醒", {
                context.open(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")))
            })
        }
    }
    if (choosing) AppPicker(setOf(car), false, { choosing = false }) {
        store.carApp = it.single()
        choosing = false
    }
    val minutes = lead.toIntOrNull()?.takeIf { it in 1..1440 }
    val rows = remember(text) { parseShifts(text) }
    val zone = ZoneId.systemDefault()
    val upcoming = if (minutes == null) emptyList() else rows.map { Shift(it, minutes) }
        .filter { it.alarmMillis(zone) > System.currentTimeMillis() }
    if (text.isNotBlank()) Block {
        Heading("将设置 ${upcoming.size} 个提醒")
        Hint("只安排下列未来时间。相同上班时间会更新提前量，未匹配或过期的行不会加入。")
        if (minutes == null) Text("请填写 1 至 1440 分钟", color = Danger)
        if (upcoming.size > 90) Text("请分批整理，最多 90 个班次", color = Danger)
        upcoming.take(90).forEach {
            val at = it.start.atZone(zone).minusMinutes(it.lead.toLong())
            Text("${it.start.format(shiftFormat)} 上班\n${at.format(shiftFormat)} 提醒", color = Ink)
        }
        AsterPillButton("确认安排提醒", {
            runCatching { alarms.replace(upcoming + saved) }
                .onSuccess { text = ""; context.tip("提醒已安排") }
                .onFailure { context.tip("无法设置，请检查闹钟权限及 90 个班次上限") }
        }, Modifier.fillMaxWidth(), enabled = notify && upcoming.size in 1..90, primary = true)
    }
    if (saved.isNotEmpty()) AsterSectionLabel("已安排 · ${saved.size}")
    saved.forEach { row ->
        Block {
            Heading("${row.start.format(shiftFormat)} 上班")
            Hint("提前 ${row.lead} 分钟 · ${if (exact) "精确提醒" else "大致时间"}")
            TextButton(onClick = { alarms.replace(alarms.items - row) }) { Text("取消此提醒", color = Danger) }
        }
    }
}

@Composable
internal fun SuggestionPanel(store: SuperStore, tick: Int) {
    val context = LocalContext.current
    val connected by IslandTouchService.connectedHost.collectAsState()
    val allowed = remember(tick) { store.apps }
    val enabled = remember(tick) { store.suggestions }
    var show by remember { mutableStateOf(false) }
    Notifications(TIP_CHANNEL, tick)
    AdToggleCard("主动建议", "仅统计选中应用的切换次数，不读界面内容、不截图。30 分钟内多次打开时提醒，每小时最多一次。",
        enabled, { store.suggestions = it })
    if (connected == null) Block {
        Heading("需要星岛触摸兼容")
        Hint("通过窗口切换事件获取应用名。计数只在内存中保留，关闭后停止。")
        AsterPillButton("前往无障碍设置", { context.open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
    }
    Block {
        Heading("触发频率")
        Choices(listOf("2 次", "3 次", "4 次", "5 次"), "${remember(tick) { store.threshold }} 次") {
            store.threshold = it.take(1).toInt()
        }
        Hint("美团外卖和京东提供购物建议，其他应用提示保存偏好。提醒只会打开草稿，代办由你确认。")
    }
    Block {
        Heading("允许提醒的应用")
        Hint("所有未选中的应用都不触发。也可以在通知中单独关闭。")
        allowed.forEach { pkg ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(context.appLabel(pkg), Modifier.weight(1f), color = Ink)
                TextButton(onClick = {
                    store.apps = allowed - pkg
                    context.getSystemService(NotificationManager::class.java).cancel(pkg, 9322)
                }) { Text("不再提示") }
            }
        }
        AsterPillButton("选择应用", { show = true })
    }
    if (show) AppPicker(allowed, true, { show = false }) {
        (allowed - it).forEach { pkg -> context.getSystemService(NotificationManager::class.java).cancel(pkg, 9322) }
        store.apps = it
        show = false
    }
}

private fun Context.appLabel(pkg: String) = runCatching {
    packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
}.getOrDefault(pkg)

@Composable
private fun AppPicker(initial: Set<String>, multiple: Boolean, dismiss: () -> Unit, save: (Set<String>) -> Unit) {
    val context = LocalContext.current
    var selection by remember { mutableStateOf(initial) }
    var query by remember { mutableStateOf("") }
    val apps by produceState<List<Pair<String, String>>>(emptyList(), context) {
        value = withContext(Dispatchers.IO) {
            context.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { it.activityInfo.packageName }.distinct().filter { it != context.packageName }
                .map { it to context.appLabel(it) }.sortedBy { it.second }
        }
    }
    AlertDialog(onDismissRequest = dismiss, containerColor = com.adong.adchat.ui.theme.Surface,
        title = { Text(if (multiple) "选择应用" else "选择车企 App") },
        text = {
            Column {
                Field("查找应用", query, 48) { query = it }
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(apps.filter { it.second.contains(query, true) || it.first.contains(query, true) }, key = { it.first }) { (pkg, label) ->
                        Row(Modifier.fillMaxWidth().clickable {
                            if (!multiple) save(setOf(pkg))
                            else selection = if (pkg in selection) selection - pkg else selection + pkg
                        }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (multiple) Checkbox(pkg in selection, onCheckedChange = null)
                            Text(label, Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
        }, confirmButton = { if (multiple) TextButton(onClick = { save(selection) }) { Text("完成") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("取消") } })
}
