package com.adong.adchat

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.adong.adchat.data.*
import com.adong.adchat.ui.screens.UsageTrend
import com.adong.adchat.ui.theme.AsterTheme
import com.adong.adchat.ui.theme.Canvas
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class UsageTrendUiTest {
    @get:Rule val rule = createAndroidComposeRule<SharedUiTestActivity>()

    @Test fun barsAreSelectableAndUnknownRequestsStaySeparateFromExportedTokens() {
        val zone = ZoneId.of("Asia/Shanghai")
        val date = LocalDate.of(2026, 12, 16)
        val rows = (0L until 16).flatMap { day ->
            List((day * 7 % 5 + 2).toInt()) { n ->
                ChatUsageRecord("row-$day-$n", "chat", date.minusDays(day).atStartOfDay(zone).toInstant().toEpochMilli(),
                    "fixture-service", "fixture-model",
                    TokenUsage(inputTokens = 320 + n * 120, outputTokens = 100, providerUsageReported = day != 1L))
            }
        }
        val series = usageReport(rows, UsagePeriod.Month, null, date, zone).timeline!!
        var export: String? = null
        rule.runOnUiThread {
            rule.activity.setContent {
                AsterTheme {
                    Surface(color = Canvas) {
                        Column(Modifier.fillMaxSize().statusBarsPadding().padding(16.dp)) {
                            UsageTrend(series) { export = it.csv() }
                        }
                    }
                }
            }
        }
        rule.onNodeWithTag("usage-slot-15").assertIsSelected()
        rule.onNodeWithTag("usage-slot-14").performClick()
        rule.onNodeWithText("服务未返回 token 统计").assertIsDisplayed()
        rule.onNodeWithTag("usage-metric").performClick()
        rule.onNodeWithText("请求次数").assertIsDisplayed()
        rule.onNodeWithTag("usage-slot-14").assertIsSelected()
        rule.onNodeWithTag("usage-chart").performScrollToIndex(0)
        rule.onNodeWithTag("usage-slot-0").performClick()
        rule.onNodeWithTag("usage-slot-0").assertIsSelected()
        rule.onNodeWithText("导出 CSV").performClick()
        rule.runOnIdle {
            assertEquals(series.csv(), export)
            assertFalse(export!!.contains("fixture"))
        }
    }
}
