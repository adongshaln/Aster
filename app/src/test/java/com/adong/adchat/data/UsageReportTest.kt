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

    @Test fun chartAndExportReconcileAndNeverIncludeNamesIdsOrUnreportedTokens() {
        val rows = listOf(
            record(0, service = "=neverUseMe()").copy(id = "secret", conversationId = "private", model = "hidden"),
            record(1, reported = false), record(2, mode = "rp"), record(9), record(385)
        )
        for (period in UsagePeriod.entries) for (mode in listOf(null, "rp", "chat")) {
            val report = usageReport(rows, period, mode, today, zone)
            val buckets = report.timeline!!.intervals
            assertEquals(report.totals.sumOf { it.requests }, buckets.sumOf { it.requests })
            assertEquals(report.totals.sumOf { it.reportedRequests }, buckets.sumOf { it.reported })
            assertEquals(report.totals.sumOf { it.inputTokens + it.outputTokens }, buckets.sumOf { it.tokens })
            assertTrue(buckets.zipWithNext().all { it.first.until == it.second.from })
            val csv = report.timeline.csv()
            assertTrue(csv.startsWith("\uFEFF范围"))
            for (forbidden in listOf("neverUseMe", "secret", "private", "hidden", "demo-test")) {
                assertFalse(csv.contains(forbidden))
            }
            assertEquals(buckets.size + 1, csv.trimEnd().lines().size)
        }
        val week = usageReport(rows, UsagePeriod.Week, null, today, zone).timeline!!
        assertEquals(0L, week.intervals[5].tokens)
        assertTrue(week.csv().lines()[6].endsWith(",1,0,1,,,1"))
        assertEquals(1L, usageReport(rows, UsagePeriod.All, null, today, zone).timeline!!.intervals.first().requests)
        assertEquals(3, usageReport(rows, UsagePeriod.Month, null, today, zone).timeline!!.intervals.size)
    }

    @Test fun dayBoundariesFollowDaylightSavingAndUseHalfOpenIntervals() {
        val ny = ZoneId.of("America/New_York")
        for ((day, hours) in listOf(LocalDate.of(2026, 3, 8) to 23, LocalDate.of(2026, 11, 1) to 25)) {
            val start = day.atStartOfDay(ny).toInstant().toEpochMilli()
            val end = day.plusDays(1).atStartOfDay(ny).toInstant().toEpochMilli()
            val rows = listOf(start - 1, start, day.atTime(4, 0).atZone(ny).toInstant().toEpochMilli(), end - 1, end)
                .map { record(0).copy(createdAt = it) }
            val slots = usageReport(rows, UsagePeriod.Today, null, day, ny).timeline!!.intervals
            assertEquals(6, slots.size)
            assertEquals(hours * 3_600_000L, slots.sumOf { it.until - it.from })
            assertEquals(listOf(1L, 1L, 0L, 0L, 0L, 1L), slots.map { it.requests })
        }
    }
}
