package com.kenznguyen.btcchart.chart.lwc

import org.junit.Assert.assertEquals
import org.junit.Test

class ChartViewportTest {
    @Test
    fun initialRangeShowsLatest80() {
        assertEquals(420 until 500, initialRange(500))
        assertEquals(0 until 10, initialRange(10))
        assertEquals(IntRange.EMPTY, initialRange(0))
    }
}
