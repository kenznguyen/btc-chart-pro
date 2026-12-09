package com.kenznguyen.btcchart.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChartViewportPreferencesTest {
    @Test
    fun roundTripsAValidRange() {
        assertEquals(1400.5 to 1500.0, parseViewport(formatViewport(1400.5, 1500.0)))
    }

    @Test
    fun rejectsMalformedOrEmptyRanges() {
        assertNull(parseViewport(null))
        assertNull(parseViewport(""))
        assertNull(parseViewport("10"))
        assertNull(parseViewport("a;20"))
        assertNull(parseViewport("20;10"))
        assertNull(parseViewport("10;10"))
        assertNull(parseViewport("NaN;10"))
        assertNull(parseViewport("10;Infinity"))
    }
}
