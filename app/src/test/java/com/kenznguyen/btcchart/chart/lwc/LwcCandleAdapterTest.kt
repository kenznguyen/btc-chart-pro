package com.kenznguyen.btcchart.chart.lwc

import com.kenznguyen.btcchart.domain.Candle
import com.kenznguyen.btcchart.domain.Timeframe
import org.junit.Assert.assertEquals
import org.junit.Test

class LwcCandleAdapterTest {
    @Test
    fun ordersAndDedupesCandles() {
        val candles = listOf(
            candle(2_000, 10.0, 12.0, 9.0, 11.0),
            candle(1_000, 8.0, 9.0, 7.0, 8.5),
            candle(1_000, 8.0, 9.5, 7.5, 9.0),
        )
        val ordered = orderedCandles(candles)
        assertEquals(listOf(1_000L, 2_000L), ordered.map { it.openTime })
        assertEquals(9.0, toLwcCandle(ordered[0]).close, 0.0)
    }

    @Test
    fun validCandlesKeepsOrderAndDropsNonFinite() {
        val candles = listOf(
            candle(1_000, 8.0, 9.0, 7.0, Double.NaN),
            candle(2_000, 8.0, 9.0, 7.0, 8.0),
        )
        assertEquals(listOf(2_000L), validCandles(candles).map { it.openTime })
    }

    private fun candle(
        openTime: Long,
        open: Double,
        high: Double,
        low: Double,
        close: Double,
    ): Candle = Candle(
        symbol = "BTCUSDT",
        interval = Timeframe.M1,
        openTime = openTime,
        closeTime = openTime + 59_999,
        open = open,
        high = high,
        low = low,
        close = close,
        volume = 1.0,
        isClosed = false,
    )
}
