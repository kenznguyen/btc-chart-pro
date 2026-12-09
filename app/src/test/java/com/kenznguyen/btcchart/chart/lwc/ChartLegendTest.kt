package com.kenznguyen.btcchart.chart.lwc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartLegendTest {
    @Test
    fun showsOhlcChangePercentBCombinedAndVolume() {
        val text = crosshairLegend(
            LwcCandle(1_000L, 10.0, 12.0, 9.0, 10.5, 1234.0),
            percentB = 0.75,
            combined = 0.62,
        )
        assertEquals(
            "O 10.00  H 12.00  L 9.00  C 10.50  +5.00%\n%B 0.75 · MFI%B 0.62 · Vol 1234",
            text,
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
        assertTrue(text.contains("MFI%B —"))
    }
}
