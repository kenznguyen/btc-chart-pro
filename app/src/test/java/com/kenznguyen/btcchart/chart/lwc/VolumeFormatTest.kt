package com.kenznguyen.btcchart.chart.lwc

import org.junit.Assert.assertEquals
import org.junit.Test

class VolumeFormatTest {
    @Test
    fun compactsLargeValues() {
        assertEquals("1.2B", formatVolume(1_234_567_890.0))
        assertEquals("345.7M", formatVolume(345_678_900.0))
        assertEquals("12.3K", formatVolume(12_345.0))
        assertEquals("0", formatVolume(0.0))
        assertEquals("0", formatVolume(Double.NaN))
        assertEquals("0", formatVolume(-1.0))
    }
}