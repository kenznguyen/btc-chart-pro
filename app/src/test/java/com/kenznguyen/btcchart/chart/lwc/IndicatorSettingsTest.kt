package com.kenznguyen.btcchart.chart.lwc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IndicatorSettingsTest {
    @Test
    fun roundTripsThroughStorageString() {
        val settings = IndicatorSettings(
            bbEnabled = false,
            bbPeriod = 34,
            bbStdDev = 2.5,
            dmiEnabled = true,
            adxThreshold = 25.0,
            mfiBEnabled = false,
            rsiEnabled = false,
            volumeEnabled = true,
        )
        assertEquals(settings, IndicatorSettings.fromStorageString(settings.toStorageString()))
    }

    @Test
    fun valuesAreClamped() {
        val settings = IndicatorSettings(
            bbPeriod = 0,
            bbStdDev = 99.0,
            adxThreshold = -5.0,
        ).clamped()
        assertEquals(IndicatorSettings.MIN_LENGTH, settings.bbPeriod)
        assertEquals(IndicatorSettings.MAX_STD_DEV, settings.bbStdDev, 0.0)
        assertEquals(0.0, settings.adxThreshold, 0.0)

        val high = IndicatorSettings(bbPeriod = 999, bbStdDev = 0.1, adxThreshold = 999.0).clamped()
        assertEquals(IndicatorSettings.MAX_LENGTH, high.bbPeriod)
        assertEquals(IndicatorSettings.MIN_STD_DEV, high.bbStdDev, 0.0)
        assertEquals(100.0, high.adxThreshold, 0.0)
    }

    @Test
    fun invalidStorageFallsBackToDefaults() {
        assertEquals(IndicatorSettings.Default, IndicatorSettings.fromStorageString(null))
        assertEquals(IndicatorSettings.Default, IndicatorSettings.fromStorageString("x;y;z"))
        assertEquals(IndicatorSettings.Default, IndicatorSettings.fromStorageString("v3;true;1"))
    }

    @Test
    fun togglesSurviveParsing() {
        val parsed = IndicatorSettings.fromStorageString("v3;false;20;2.0;false;20.0;false")
        assertFalse(parsed.bbEnabled)
        assertFalse(parsed.dmiEnabled)
        assertFalse(parsed.mfiBEnabled)
        assertTrue(parsed.rsiEnabled)
        assertTrue(parsed.volumeEnabled)
        assertTrue(parsed.clamped() == parsed)
    }

    @Test
    fun v4StorageParsesRsiAndVolumeToggles() {
        val parsed = IndicatorSettings.fromStorageString("v4;true;20;2.0;true;20.0;true;false;true")
        assertFalse(parsed.rsiEnabled)
        assertTrue(parsed.volumeEnabled)
        assertTrue(parsed.bbEnabled)
    }

    @Test
    fun v2StorageIgnoresRetiredAlertAndBoxFields() {
        val parsed = IndicatorSettings.fromStorageString("v2;false;30;2.5;true;25.0;false;RETEST;true")
        assertFalse(parsed.bbEnabled)
        assertEquals(30, parsed.bbPeriod)
        assertEquals(2.5, parsed.bbStdDev, 0.0)
        assertTrue(parsed.dmiEnabled)
        assertEquals(25.0, parsed.adxThreshold, 0.0)
        assertFalse(parsed.mfiBEnabled)
    }

    @Test
    fun legacySonicAndRsiTogglesMapToBollingerAndDmi() {
        val parsed = IndicatorSettings.fromStorageString("false;false;34;89;14")
        assertFalse(parsed.bbEnabled)
        assertFalse(parsed.dmiEnabled)
        assertTrue(parsed.mfiBEnabled)
    }
}
