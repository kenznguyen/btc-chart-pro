package com.kenznguyen.btcchart.strategy

import com.kenznguyen.btcchart.chart.lwc.markerEventAt
import com.kenznguyen.btcchart.domain.Candle
import com.kenznguyen.btcchart.domain.Timeframe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class ChartTradeInfoTest {
    private fun event(kind: String, time: Long, group: String = "g1"): StrategyEvent =
        StrategyEvent(kind, "LONG", 100.0, time, groupKey = group, source = "MFI")

    @Test
    fun buildInfoFromEntryDcaExitAndSnapshot() {
        val entry = event("LONG ENTRY", 1_000L)
        val dca = event("DCA", 2_000L)
        val exit = StrategyEvent(
            "TAKE PROFIT", "LONG", 110.0, 3_000L, 5.0,
            netPnl = 12.5, fees = 0.4, groupKey = "g1", source = "MFI",
        )
        val snapshot = StrategyPosition(
            "LONG", 0.3, 102.0, 10.0, 10.0, 306.0, 1_000L, true, 1_000L, "MFI",
        )

        val info = buildChartTradeInfos(listOf(entry, dca, exit), mapOf("g1" to snapshot), emptyList()).single()

        assertEquals("MFI", info.source)
        assertEquals("LONG", info.side)
        assertEquals(1_000L, info.entryTime)
        assertEquals(100.0, info.entryPrice!!, 0.0)
        assertEquals(102.0, info.avgEntry!!, 0.0)
        assertEquals(0.3, info.qty!!, 0.0)
        assertEquals(10.0, info.initialMargin!!, 0.0)
        assertEquals(10.0, info.dcaMargin!!, 0.0)
        assertEquals(3_000L, info.exitTime)
        assertEquals(110.0, info.exitPrice!!, 0.0)
        assertEquals(12.5, info.netPnl!!, 0.0)
        assertTrue(!info.open)
    }

    @Test
    fun buildInfoMarksOpenPositionFromCurrentPositions() {
        val entry = event("LONG ENTRY", 1_000L)
        val open = StrategyPosition(
            "LONG", 0.2, 100.0, 10.0, 0.0, 200.0, 1_000L, false, 1L, "MFI",
        )

        val info = buildChartTradeInfos(listOf(entry), emptyMap(), listOf(open)).single()

        assertTrue(info.open)
        assertEquals(0.2, info.qty!!, 0.0)
    }

    @Test
    fun strategyStatsSummarizeBySource() {
        val events = listOf(
            StrategyEvent("LONG ENTRY", "LONG", 100.0, 1L, source = "RSI"),
            StrategyEvent("TAKE PROFIT", "LONG", 110.0, 2L, netPnl = 10.0, fees = 1.0, source = "RSI"),
            StrategyEvent("SHORT ENTRY", "SHORT", 100.0, 3L, source = "MFI"),
            StrategyEvent("EMERGENCY SL", "SHORT", 105.0, 4L, netPnl = -5.0, fees = 2.0, source = "MFI"),
        )

        val stats = buildStrategyStats(events, mapOf("RSI" to 0.5, "MFI" to -0.2))
            .associateBy { it.source }

        assertEquals(1, stats.getValue("RSI").entries)
        assertEquals(1, stats.getValue("RSI").closes)
        assertEquals(1, stats.getValue("RSI").wins)
        assertEquals(10.0, stats.getValue("RSI").netPnl, 0.0)
        assertEquals(1.0, stats.getValue("RSI").feesPaid, 0.0)
        assertEquals(0.5, stats.getValue("RSI").fundingPaid, 0.0)
        assertEquals(0, stats.getValue("MFI").wins)
        assertEquals(-5.0, stats.getValue("MFI").netPnl, 0.0)
        assertEquals(-0.2, stats.getValue("MFI").fundingPaid, 0.0)
        assertEquals(30.0, maxDrawdown(listOf(0L to 100.0, 1L to 120.0, 2L to 90.0, 3L to 110.0)), 0.0)
    }

    @Test
    fun walkForwardSplitsIntoWindows() {
        val dayMs = 24L * 60 * 60 * 1000
        val m15 = (0 until 96 * 61).map { i ->
            Candle(
                "BTCUSDT", Timeframe.M15, i * 900_000L, (i + 1) * 900_000L - 1,
                100.0, 101.0, 99.0, 100.0, 1.0, true,
            )
        }
        val runs = walkForwardRuns(m15, emptyList(), windowMs = 30 * dayMs)

        assertEquals(3, runs.size)
        assertEquals(100.0, runs.first().finalBalance, 0.0)
        assertTrue(runs.last().start >= 60 * dayMs)
    }

    @Test
    fun resolveTradeInfosFallsBackToEvents() {
        val known = ChartTradeInfo(groupKey = "g1", source = "RSI", side = "LONG", open = false)
        val entry = StrategyEvent("LONG ENTRY", "LONG", 100.0, 5_000L, groupKey = "g2", source = "MFI")

        val resolved = resolveTradeInfos(listOf("g2", "g1", "missing"), listOf(known), listOf(entry))

        assertEquals(listOf("g2", "g1"), resolved.map { it.groupKey })
        assertEquals(5_000L, resolved[0].entryTime)
    }

    @Test
    fun rowsShowDashesForMissingValues() {
        val info = ChartTradeInfo(groupKey = "g9", side = "SHORT", source = "RSI", open = false)
        val rows = tradeInfoRows(info, TimeZone.getTimeZone("UTC")).toMap()

        assertEquals("RSI", rows["Chiến lược"])
        assertEquals("SHORT", rows["Hướng"])
        assertEquals("—", rows["Giá vào"])
        assertEquals("Đã đóng", rows["Trạng thái"])
    }

    @Test
    fun markerEventAtPrefersExitOnSameCandle() {
        val candles = listOf(
            Candle("BTCUSDT", Timeframe.M15, 0L, 899_999L, 100.0, 101.0, 99.0, 100.0, 1.0, true),
            Candle("BTCUSDT", Timeframe.M15, 900_000L, 1_799_999L, 100.0, 101.0, 99.0, 100.0, 1.0, true),
        )
        val entry = StrategyEvent("LONG ENTRY", "LONG", 100.0, 900_000L, groupKey = "g1")
        val exit = StrategyEvent("TAKE PROFIT", "LONG", 110.0, 950_000L, groupKey = "g1")

        assertEquals(exit, markerEventAt(listOf(entry, exit), candles, 900_000L))
    }
}
