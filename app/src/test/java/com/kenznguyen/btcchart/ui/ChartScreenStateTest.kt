package com.kenznguyen.btcchart.ui

import com.kenznguyen.btcchart.data.ConnectionState
import com.kenznguyen.btcchart.domain.Timeframe
import com.kenznguyen.btcchart.strategy.StrategyEvent
import com.kenznguyen.btcchart.strategy.StrategyPosition
import com.kenznguyen.btcchart.strategy.StrategyState
import com.kenznguyen.btcchart.strategy.buildChartTradeInfos
import com.kenznguyen.btcchart.strategy.buildStrategyStats
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Pure UI-status mapping tests: no Compose, no Android runtime, no network, no snapshots.
 * The mapping derives EMPTY from "no candles" rather than treating it as a connection state,
 * and never reports a false CONNECTED when there is no data. Stale data stays a separate UI
 * concern: a non-terminal connection with candles keeps its connection label.
 */
class ChartScreenStateTest {

    @Test
    fun loadingIsShownWithOrWithoutCandles() {
        assertEquals(ChartStatus.LOADING, statusLabel(ConnectionState.LOADING, false))
        assertEquals(ChartStatus.LOADING, statusLabel(ConnectionState.LOADING, true))
    }

    @Test
    fun connectedWithoutCandlesIsEmptyNeverFalseConnected() {
        assertEquals(ChartStatus.EMPTY, statusLabel(ConnectionState.CONNECTED, false))
        assertEquals(ChartStatus.CONNECTED, statusLabel(ConnectionState.CONNECTED, true))
    }

    @Test
    fun reconnectingOfflineAndErrorMapDirectlyWithStaleShownSeparately() {
        assertEquals(ChartStatus.RECONNECTING, statusLabel(ConnectionState.RECONNECTING, true))
        assertEquals(ChartStatus.RECONNECTING, statusLabel(ConnectionState.RECONNECTING, false))
        assertEquals(ChartStatus.OFFLINE, statusLabel(ConnectionState.OFFLINE, true))
        assertEquals(ChartStatus.OFFLINE, statusLabel(ConnectionState.OFFLINE, false))
        assertEquals(ChartStatus.ERROR, statusLabel(ConnectionState.ERROR, true))
        assertEquals(ChartStatus.ERROR, statusLabel(ConnectionState.ERROR, false))
    }

    @Test
    fun latestClosedOpenTimeIgnoresFormingCandle() {
        val candles = listOf(
            com.kenznguyen.btcchart.domain.Candle(
                "BTCUSDT", Timeframe.M15, 1_000L, 899_999L,
                100.0, 101.0, 99.0, 100.0, 1.0, true,
            ),
            com.kenznguyen.btcchart.domain.Candle(
                "BTCUSDT", Timeframe.M15, 900_000L, 1_799_999L,
                100.0, 101.0, 99.0, 100.0, 1.0, false,
            ),
        )
        assertEquals(1_000L, latestClosedOpenTime(candles))
        assertEquals(0L, latestClosedOpenTime(emptyList()))
    }

    @Test
    fun defaultDialogTimeframesUsesM15H1Pair() {
        assertEquals(Timeframe.M15 to Timeframe.H1, defaultDialogTimeframes(Timeframe.M15))
        assertEquals(Timeframe.H1 to Timeframe.M15, defaultDialogTimeframes(Timeframe.H1))
        assertEquals(Timeframe.D1 to Timeframe.M15, defaultDialogTimeframes(Timeframe.D1))
    }

    @Test
    fun positionSummaryCountsGroupsMarginAndSources() {
        val state = StrategyState(
            balance = 100.0,
            positions = listOf(
                StrategyPosition("LONG", 1.0, 100.0, 10.0, 0.0, 100.0, 1L, false, 1L, "RSI"),
                StrategyPosition("SHORT", 1.0, 100.0, 15.0, 0.0, 100.0, 2L, false, 2L, "MFI"),
            ),
        )
        assertEquals(
            "Đang mở 2/10 nhóm · Margin đã dùng 25% · R 1 · M 1 · Số dư 100.00",
            formatPositionSummary(state),
        )
        assertEquals(
            "Đang mở 0/10 nhóm · Margin đã dùng 0% · Số dư 100.00",
            formatPositionSummary(StrategyState()),
        )
    }

    @Test
    fun initialReportEventsUseCachedEventsWhenPersistedIsEmpty() {
        val cached = listOf(
            StrategyEvent("LONG ENTRY", "LONG", 100.0, 1_000L, groupKey = "g1", source = "RSI"),
            StrategyEvent(
                "TAKE PROFIT", "LONG", 105.0, 2_000L, 5.0,
                netPnl = 2.0, fees = 0.1, groupKey = "g1", source = "RSI",
            ),
        )

        val events = initialReportEvents(emptyList(), cached)
        val infos = buildChartTradeInfos(events, emptyMap(), emptyList())
        val stats = buildStrategyStats(events, emptyMap())

        assertEquals(1, infos.size)
        assertEquals("RSI", infos.single().source)
        assertEquals("TAKE PROFIT", infos.single().exitKind)
        assertEquals(1, stats.single().closes)
        assertEquals(2.0, stats.single().netPnl, 0.0)
    }

    @Test
    fun strategyEventsAreCappedToLatest() {
        val events = (1..150).map { i ->
            StrategyEvent("LONG ENTRY", "LONG", i.toDouble(), i.toLong(), source = "MFI")
        }
        val limited = limitStrategyEvents(events, 100)
        assertEquals(100, limited.size)
        assertEquals(51L, limited.first().candleTime)
        assertEquals(150L, limited.last().candleTime)
    }
}
