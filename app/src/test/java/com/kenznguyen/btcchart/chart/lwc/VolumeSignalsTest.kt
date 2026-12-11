package com.kenznguyen.btcchart.chart.lwc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeSignalsTest {
    @Test
    fun volumeSmaStartsAfterTwentyBars() {
        val values = List(25) { 10.0 }
        val sma = volumeSma(values)
        assertTrue(sma.take(19).all { it.isNaN() })
        assertEquals(10.0, sma[19], 0.0)
        assertEquals(10.0, sma[24], 0.0)
    }

    @Test
    fun volumeStdDevIsPopulationDeviation() {
        val deviation = volumeStdDev(listOf(10.0, 20.0), length = 2)
        assertEquals(5.0, deviation[1], 0.0)
    }

    @Test
    fun volumeSignalCodesApplySpikeAndAbsorptionThresholds() {
        val averages = List(4) { 100.0 }
        val deviations = List(4) { 10.0 }
        val atr = List(4) { 20.0 }
        val volumes = listOf(100.0, 120.0, 130.0, 130.0)
        val bodies = listOf(5.0, 5.0, 10.0, 3.0)
        assertEquals(
            listOf(0, 1, 2, 3),
            volumeSignalCodes(volumes, averages, deviations, atr, bodies),
        )
    }

    @Test
    fun volumeSeriesDataAlignsWithCandles() {
        val candles = (0 until 25).map { i ->
            LwcCandle(i * 60_000L, 10.0, 11.0, 9.0, 10.5, volume = 10.0)
        }
        val data = volumeSeriesData(candles)
        assertEquals(candles.size, data.volumes.size)
        assertEquals(candles.size, data.average.size)
        assertEquals(candles.size, data.flags.size)
        assertEquals(10.0, data.average[24], 0.0)
    }
}
