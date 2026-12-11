package com.kenznguyen.btcchart.chart.lwc

import com.kenznguyen.btcchart.chart.webview.ChartEventMarker
import com.kenznguyen.btcchart.strategy.StrategyEvent
import org.junit.Assert.assertEquals
import org.junit.Test

class StrategyEventLabelTest {
    @Test
    fun labelsCarryTheStrategySource() {
        assertEquals("R·TP", strategyEventLabel(StrategyEvent("TAKE PROFIT", "LONG", 1.0, 1L, source = "RSI")))
        assertEquals("M·LONG", strategyEventLabel(StrategyEvent("LONG ENTRY", "LONG", 1.0, 1L, source = "MFI")))
        assertEquals("M·DCA", strategyEventLabel(StrategyEvent("DCA", "LONG", 1.0, 1L, source = "MFI")))
        assertEquals("R·S-SL", strategyEventLabel(StrategyEvent("SOFT SL", "SHORT", 1.0, 1L, source = "RSI")))
        assertEquals("TP", strategyEventLabel(StrategyEvent("TAKE PROFIT", "LONG", 1.0, 1L)))
        assertEquals("#20C997", strategyEventColor(StrategyEvent("LONG ENTRY", "LONG", 1.0, 1L, source = "RSI")))
        assertEquals("#4DA6FF", strategyEventColor(StrategyEvent("LONG ENTRY", "LONG", 1.0, 1L, source = "MFI")))
        assertEquals("#FF647C", strategyEventColor(StrategyEvent("SHORT ENTRY", "SHORT", 1.0, 1L, source = "RSI")))
        assertEquals("#FF9F43", strategyEventColor(StrategyEvent("SHORT ENTRY", "SHORT", 1.0, 1L, source = "MFI")))
    }

    @Test
    fun takeProfitMarkerSitsOnTheExitSide() {
        assertEquals("aboveBar", strategyEventMarkerPosition(StrategyEvent("TAKE PROFIT", "LONG", 1.0, 1L)))
        assertEquals("belowBar", strategyEventMarkerPosition(StrategyEvent("TAKE PROFIT", "SHORT", 1.0, 1L)))
        assertEquals("belowBar", strategyEventMarkerPosition(StrategyEvent("LONG ENTRY", "LONG", 1.0, 1L)))
        assertEquals("aboveBar", strategyEventMarkerPosition(StrategyEvent("SHORT ENTRY", "SHORT", 1.0, 1L)))
        assertEquals("belowBar", strategyEventMarkerPosition(StrategyEvent("DCA", "LONG", 1.0, 1L)))
        assertEquals("aboveBar", strategyEventMarkerPosition(StrategyEvent("SOFT SL", "SHORT", 1.0, 1L)))
    }

    @Test
    fun markersPerCandlePrioritizeExits() {
        val entry = ChartEventMarker(100L, "M·LONG", "#4DA6FF", "belowBar")
        val dca = ChartEventMarker(100L, "M·DCA", "#B39DDB", "belowBar")
        val takeProfit = ChartEventMarker(100L, "R·TP", "#FFC857", "aboveBar")
        val nextCandle = ChartEventMarker(200L, "M·SHORT", "#FF9F43", "aboveBar")

        assertEquals(
            listOf(takeProfit, entry, nextCandle),
            limitMarkersPerCandle(listOf(entry, dca, takeProfit, nextCandle)),
        )
        assertEquals(listOf(entry), limitMarkersPerCandle(listOf(entry), maxPerCandle = 2))
    }

    @Test
    fun identicalMarkersOnOneCandleAreKeptSeparate() {
        val first = ChartEventMarker(100L, "M·TP", "#FFC857", "aboveBar", "g1")
        val second = ChartEventMarker(100L, "M·TP", "#FFC857", "aboveBar", "g2")

        assertEquals(
            listOf(first, second),
            limitMarkersPerCandle(listOf(first, second)),
        )
    }
}
