package com.adong.adchat.data

import java.time.LocalDate
import java.time.ZoneId

internal enum class UsagePeriod(val label: String) {
    Today("今天"), Week("近 7 天"), Month("本月"), All("全部")
}

internal data class UsageReport(
    val totals: List<ModelUsageTotal> = emptyList(),
    val services: Map<String, List<ModelUsageTotal>> = emptyMap(),
    val hasApproximateDates: Boolean = false,
    val timeline: UsageTimeline? = null
)

/** Group within a service first so differently priced models are always priced independently. */
internal fun usageReport(
    records: List<ChatUsageRecord>,
    period: UsagePeriod,
    mode: String?,
    today: LocalDate = LocalDate.now(),
    zoneId: ZoneId = ZoneId.systemDefault()
): UsageReport {
    val timeline = UsageTimelineBuilder(period, mode, today, zoneId)
    val start = timeline.start
    val end = timeline.end
    val byService = linkedMapOf<String, MutableMap<String, ModelUsageTotal>>()
    var approximate = false
    records.forEach { record ->
        if (record.createdAt !in start until end || (mode != null && record.mode != mode)) return@forEach
        if (record.estimatedTime) approximate = true
        val models = byService.getOrPut(record.profileName.trim().ifBlank { "服务未记录" }) { linkedMapOf() }
        val model = record.model.trim().ifBlank { "模型未记录" }
        val current = models[model] ?: ModelUsageTotal(model)
        val usage = record.usage.takeIf { it.providerUsageReported }
        timeline.add(record, usage)
        models[model] = current.copy(
            requests = current.requests + 1,
            reportedRequests = current.reportedRequests + if (usage != null) 1 else 0,
            inputTokens = current.inputTokens + (usage?.inputTokens?.coerceAtLeast(0) ?: 0),
            outputTokens = current.outputTokens + (usage?.outputTokens?.coerceAtLeast(0) ?: 0),
            cachedTokens = current.cachedTokens + (usage?.cachedTokens?.coerceAtLeast(0) ?: 0),
            cacheWriteTokens = current.cacheWriteTokens + (usage?.cacheWriteTokens?.coerceAtLeast(0) ?: 0)
        )
    }
    val services = byService.mapValues { (_, rows) -> mergeUsageTotals(rows.values.toList(), emptyList()) }
    return UsageReport(mergeUsageTotals(services.values.flatten(), emptyList()), services, approximate, timeline.finish())
}
