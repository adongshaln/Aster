package com.adong.adchat.data

import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Calendar boundaries in the user's zone. The end is exclusive, including on short or long days. */
internal data class UsageInterval(
    val from: Long, val until: Long, val label: String, val description: String,
    val requests: Long = 0, val reported: Long = 0, val input: Long = 0, val output: Long = 0,
    val approximate: Long = 0
) {
    val tokens get() = input + output
}

internal data class UsageTimeline(
    val period: UsagePeriod,
    val mode: String?,
    val zone: ZoneId,
    val intervals: List<UsageInterval>
) {
    /** Only hardcoded labels, local time and aggregates. No text, arbitrary model/host names or IDs. */
    fun csv(): String = buildString {
        val formatter = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm XXX", Locale.ROOT).withZone(zone)
        fun time(ms: Long) = formatter.format(java.time.Instant.ofEpochMilli(ms))
        val scope = when (mode) { "chat" -> "对话"; "rp" -> "剧情"; else -> "全部场景" }
        append("\uFEFF范围,场景,起始时间,结束时间（不含）,请求次数,已上报次数,未上报次数,输入 token,输出 token,时间为估算的次数\r\n")
        for (bucket in intervals) {
            val start = if (bucket.from == Long.MIN_VALUE) "更早" else time(bucket.from)
            val measured = bucket.reported > 0
            append(listOf(period.label, scope, start, time(bucket.until), bucket.requests, bucket.reported,
                bucket.requests - bucket.reported, if (measured) bucket.input else "",
                if (measured) bucket.output else "", bucket.approximate).joinToString(","))
            append("\r\n")
        }
    }
}

internal class UsageTimelineBuilder(
    private val period: UsagePeriod, private val mode: String?, today: LocalDate, private val zone: ZoneId
) {
    private fun LocalDate.midnight() = atStartOfDay(zone).toInstant().toEpochMilli()
    private val buckets = buildList {
        when (period) {
            UsagePeriod.Today -> for (hour in 0 until 24 step 4) {
                val from = today.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
                val end = today.atStartOfDay().plusHours(hour + 4L).atZone(zone).toInstant().toEpochMilli()
                val label = hour.toString().padStart(2, '0')
                add(UsageInterval(from, end, "${label}时", "$label:00 – ${(hour + 4).toString().padStart(2, '0')}:00"))
            }
            UsagePeriod.Week, UsagePeriod.Month -> {
                val days = if (period == UsagePeriod.Week) 7 else today.dayOfMonth
                for (ago in days - 1 downTo 0) {
                    val date = today.minusDays(ago.toLong())
                    add(UsageInterval(date.midnight(), date.plusDays(1).midnight(),
                        if (ago == 0) "今天" else "${date.dayOfMonth}日", "${date.monthValue} 月 ${date.dayOfMonth} 日"))
                }
            }
            UsagePeriod.All -> {
                val month = today.withDayOfMonth(1)
                add(UsageInterval(Long.MIN_VALUE, month.minusMonths(5).midnight(), "更早", "更早的记录"))
                for (ago in 5 downTo 0) {
                    val date = month.minusMonths(ago.toLong())
                    add(UsageInterval(date.midnight(), minOf(date.plusMonths(1), today.plusDays(1)).midnight(),
                        "${date.monthValue}月", "${date.year} 年 ${date.monthValue} 月"))
                }
            }
        }
    }.toMutableList()

    val start get() = buckets.first().from
    val end get() = buckets.last().until

    fun add(record: ChatUsageRecord, usage: TokenUsage?) {
        val index = buckets.binarySearchBy(record.createdAt) { it.from }.let { if (it < 0) -it - 2 else it }
        val item = buckets.getOrNull(index) ?: return
        if (record.createdAt >= item.until) return
        buckets[index] = item.copy(
            requests = item.requests + 1,
            reported = item.reported + if (usage != null) 1 else 0,
            input = item.input + (usage?.inputTokens?.coerceAtLeast(0) ?: 0),
            output = item.output + (usage?.outputTokens?.coerceAtLeast(0) ?: 0),
            approximate = item.approximate + if (record.estimatedTime) 1 else 0
        )
    }

    fun finish() = UsageTimeline(period, mode, zone, buckets.toList())
}
