package com.kenznguyen.btcchart.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class TimeframeTest {
    @Test
    fun timeframesMapToBinanceIntervals() {
        assertEquals(
            listOf("1m", "5m", "15m", "1h", "4h", "1d"),
            Timeframe.entries.map { it.exchangeInterval },
        )
    }

    @Test
    fun exchangeIntervalsMapBackToTimeframes() {
        Timeframe.entries.forEach {
            assertEquals(it, Timeframe.fromExchangeInterval(it.exchangeInterval))
        }
        assertEquals(null, Timeframe.fromExchangeInterval("2h"))
        assertEquals(null, Timeframe.fromExchangeInterval(null))
    }
}
