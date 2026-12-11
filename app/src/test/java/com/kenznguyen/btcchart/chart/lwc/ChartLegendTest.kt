package com.kenznguyen.btcchart.chart.lwc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartLegendTest {
    @Test
    fun showsOhlcChangePercentBAdxCombinedAndVolume() {
        val text = crosshairLegend(
            LwcCandle(1_000L, 10.0, 12.0, 9.0, 10.5, 1234.0),
            percentB = 0.75,
            combined = 0.62,
            adx = 33.27,
            rsi = 55.0,
        )
        assertEquals(
            "O 10.00  H 12.00  L 9.00  C 10.50  +5.00%\n%B 0.75 · ADX 33.27 · MFI%B 0.62 · RSI 55.00 · Vol 1234",
            text,
        )
    }

    @Test
    fun legendOmitsDisabledIndicators() {
        val text = crosshairLegend(
            LwcCandle(1_000L, 10.0, 12.0, 9.0, 10.5, 1234.0),
            percentB = 0.75,
            combined = 0.62,
            adx = 33.27,
            rsi = 55.0,
            showPercentB = false,
            showAdx = false,
            showVolume = false,
        )
        assertEquals(
            "O 10.00  H 12.00  L 9.00  C 10.50  +5.00%\nMFI%B 0.62 · RSI 55.00",
            text,
        )
        assertEquals(
            "RSI 55.00",
            latestIndicatorLegend(
                adx = 33.27, combined = 0.62, rsi = 55.0,
                showAdx = false, showMfiB = false,
            ),
        )
    }

    @Test
    fun missingValuesBecomeDashesInsteadOfNaN() {
        val text = crosshairLegend(
            LwcCandle(1_000L, 0.0, 1.0, 0.0, 1.0, 0.0),
            percentB = Double.NaN,
            combined = Double.NaN,
        )
        assertTrue(text.contains("C 1.00  —"))
        assertTrue(text.contains("%B —"))
        assertTrue(text.contains("ADX —"))
        assertTrue(text.contains("MFI%B —"))
        assertTrue(text.contains("RSI —"))
    }

    @Test
    fun latestLegendShowsAdxAndCombined() {
        assertEquals(
            "ADX 33.27 · MFI%B 0.62 · RSI 55.00",
            latestIndicatorLegend(adx = 33.27, combined = 0.62, rsi = 55.0),
        )
        assertEquals(
            "ADX — · MFI%B — · RSI —",
            latestIndicatorLegend(adx = Double.NaN, combined = Double.NaN),
        )
    }
}
