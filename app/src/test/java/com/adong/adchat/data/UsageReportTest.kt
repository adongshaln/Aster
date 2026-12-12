package com.adong.adchat.data

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class UsageReportTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val today = LocalDate.of(2026, 12, 3)
    private fun record(day: Long, service: String = "一", mode: String = "chat", reported: Boolean = true) =
        ChatUsageRecord(
            id = "record-$day-$service", conversationId = "c",
            createdAt = today.minusDays(day).atStartOfDay(zone).toInstant().toEpochMilli(),
            profileName = service, mode = mode, model = "demo-test",
            usage = TokenUsage(inputTokens = 17, outputTokens = 5, cachedTokens = 2,
                cacheWriteTokens = 3, providerUsageReported = reported),
            estimatedTime = day > 0
        )

    @Test fun windowsUseLocalCalendarDaysIncludingToday() {
        val rows = listOf(record(0), record(1), record(2), record(3), record(6), record(7))
        fun count(period: UsagePeriod) = usageReport(rows, period, null, today, zone).totals.single().requests
        assertEquals(1L, count(UsagePeriod.Today))
        assertEquals(3L, count(UsagePeriod.Month))
        assertEquals(5L, count(UsagePeriod.Week))
        assertEquals(6L, count(UsagePeriod.All))
    }

    @Test fun modelTotalsRespectModeServiceAndUnreportedUsage() {
        val rows = listOf(record(0), record(1, "二", "rp"), record(2, "二", reported = false))
        val all = usageReport(rows, UsagePeriod.All, null, today, zone)
        assertEquals(2, all.services.size)
        assertEquals(1L, all.services.getValue("二").single().unknownRequests)
        assertEquals(ModelUsageTotal("demo-test", 3, 2, 34, 4, 6, 10), all.totals.single())
        assertTrue(all.hasApproximateDates)
        val onlyRp = usageReport(rows, UsagePeriod.All, "rp", today, zone)
        assertEquals(setOf("二"), onlyRp.services.keys)
        assertEquals(17L, onlyRp.totals.single().inputTokens)
        assertFalse(usageReport(rows, UsagePeriod.Today, null, today, zone).hasApproximateDates)
    }
}
