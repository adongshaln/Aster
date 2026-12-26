package com.adong.adchat.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.adong.adchat.data.UsageInterval
import com.adong.adchat.data.UsageTimeline
import com.adong.adchat.ui.components.*
import com.adong.adchat.ui.theme.*
import com.adong.adchat.ui.theme.Surface
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Keep the selected snapshot in the settings destination, outside the recyclable rows. */
@Composable
internal fun rememberUsageExport(notify: (String) -> Unit): (UsageTimeline) -> Unit {
    val resolver = LocalContext.current.applicationContext.contentResolver
    val scope = rememberCoroutineScope()
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val csv = pending
        pending = null
        if (uri != null && csv != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    requireNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(csv.toByteArray()) }
                }
                notify("已导出用量统计")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                notify("写入失败，请选择其他位置")
            }
        }
    }
    return { series ->
        if (pending == null) {
            pending = series.csv()
            try {
                picker.launch("Aster-用量-${series.period.label}-${java.time.LocalDate.now()}.csv")
            } catch (_: Exception) {
                pending = null
                notify("无法打开文件选择器")
            }
        }
    }
}

private fun UsageInterval.status(): String = when {
    requests == 0L -> "没有请求"
    reported == 0L -> "$requests 次请求 · 用量未上报"
    else -> "${formatUsageTokens(tokens)} token · $requests 次请求" +
        if (reported < requests) " · ${requests - reported} 次用量未知" else ""
}

@Composable
internal fun UsageTrend(series: UsageTimeline, export: (UsageTimeline) -> Unit) {
    val entries = series.intervals
    if (entries.isEmpty()) return
    val motion = LocalAsterMotionEnabled.current
    var requests by rememberSaveable { mutableStateOf(false) }
    val last = entries.indexOfLast { it.requests > 0L }.coerceAtLeast(0)
    val group = "${series.period}/${series.mode}/${entries.last().until}"
    var selected by rememberSaveable(group) { mutableIntStateOf(last) }
    val current = entries.getOrNull(selected) ?: entries[last]
    val maximum = entries.maxOf { if (requests) it.requests else it.tokens }.coerceAtLeast(1L)
    Surface(Modifier.fillMaxWidth().testTag("usage-trend"), color = Surface,
        contentColor = Ink, shape = AsterShape.card, border = BorderStroke(1.dp, Hairline)) {
        Column(Modifier.padding(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                AsterScene(requests, "usage-unit", Modifier.weight(1f)) { byCount ->
                    Text(if (byCount) "请求次数" else "已上报用量", style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.fillMaxWidth())
                }
                AsterPillButton(if (requests) "看用量" else "看请求", { requests = !requests },
                    Modifier.testTag("usage-metric"), compact = true, icon = Icons.Rounded.SwapVert)
            }
            val enlarged = LocalDensity.current.fontScale > 1.2f
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
                val width = (maxWidth / entries.size.coerceAtMost(7)).coerceAtLeast(if (enlarged) 60.dp else 48.dp)
                val state = key(group) { rememberLazyListState(initialFirstVisibleItemIndex = (last - 3).coerceAtLeast(0)) }
                LazyRow(Modifier.fillMaxWidth().testTag("usage-chart"), state = state) {
                    itemsIndexed(entries, key = { _, bucket -> bucket.from }) { i, bucket ->
                        val active = selected == i
                        val magnitude = if (requests) bucket.requests else bucket.tokens
                        val fraction by animateFloatAsState(magnitude.toFloat() / maximum,
                            AsterSpring.motion(motion) { AsterSpring.editorial() }, label = "usage-height")
                        val unknown = !requests && bucket.requests > 0L && bucket.reported == 0L
                        val fill by animateColorAsState(when {
                            active -> AccentInk
                            magnitude == 0L && !unknown -> Hairline
                            else -> MutedInk.copy(alpha = .58f)
                        },
                            AsterSpring.motion(motion) { AsterSpring.editorial() }, label = "usage-tint")
                        val emphasis by animateColorAsState(if (active) AccentSoft else Surface,
                            AsterSpring.motion(motion) { AsterSpring.editorial() }, label = "usage-selection")
                        Column(Modifier.width(width).testTag("usage-slot-$i").clip(AsterShape.control)
                            .drawBehind { drawRect(emphasis) }.selectable(active, role = Role.Tab) { selected = i }
                            .semantics(mergeDescendants = true) {
                                contentDescription = "${bucket.description}，${bucket.status()}"
                            }.padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            // Animate the drawing only: the chart and its touch targets never remeasure.
                            val ring by animateFloatAsState(if (unknown) 1f else 0f,
                                AsterSpring.motion(motion) { AsterSpring.editorial() }, label = "usage-unknown")
                            Spacer(Modifier.size(18.dp, 76.dp).drawWithCache {
                                val wash = Brush.horizontalGradient(listOf(Color.White.copy(alpha = .18f), Color.Transparent))
                                val rim = Stroke(1.7.dp.toPx())
                                val baseline = 2.dp.toPx()
                                val minimum = 5.dp.toPx()
                                val radius = 5.dp.toPx()
                                onDrawBehind {
                                    val value = fraction.coerceIn(0f, 1f)
                                    val amount = if (value > 0f) (size.height * value).coerceAtLeast(minimum) else baseline
                                    val origin = Offset(0f, size.height - amount)
                                    val extent = Size(size.width, amount)
                                    val corner = CornerRadius(minOf(radius, amount * .5f))
                                    val opacity = 1f - ring.coerceIn(0f, 1f)
                                    drawRoundRect(fill, origin, extent, corner, alpha = opacity)
                                    drawRoundRect(wash, origin, extent, corner, alpha = opacity)
                                    if (ring > 0f) drawCircle(fill, 3.dp.toPx(), Offset(center.x, size.height - 5.dp.toPx()),
                                        alpha = ring.coerceIn(0f, 1f), style = rim)
                                }
                            })
                            Text(bucket.label, color = if (active) AccentInk else MutedInk, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
            AsterScene(current, "usage-detail", Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { item ->
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(item.description + " · " + item.status(), color = Ink, style = MaterialTheme.typography.labelLarge)
                    val detail = if (item.reported > 0L) "输入 ${item.input} · 输出 ${item.output} token"
                        else if (item.requests > 0L) "服务未返回 token 统计" else "选择其他时段查看明细"
                    Text(detail + if (item.approximate > 0) " · 含估算日期" else "",
                        color = MutedInk, style = MaterialTheme.typography.bodySmall)
                }
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = Hairline)
            Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("仅导出所选范围的时段和用量", color = MutedInk, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f))
                AsterPillButton("导出 CSV", { export(series) }, compact = true, icon = Icons.Rounded.FileDownload)
            }
        }
    }
}
