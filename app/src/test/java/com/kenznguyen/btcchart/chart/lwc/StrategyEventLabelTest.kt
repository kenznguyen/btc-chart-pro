package com.kenznguyen.btcchart.chart.lwc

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
}
