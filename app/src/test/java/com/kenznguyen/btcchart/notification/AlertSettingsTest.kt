package com.kenznguyen.btcchart.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertSettingsTest {
    @Test
    fun offModeBlocksEverything() {
        val settings = AlertSettings(mode = AlertMode.OFF)
        assertFalse(settings.allows("LONG ENTRY", "LONG"))
        assertFalse(settings.allows("TAKE PROFIT", "SHORT"))
    }

    @Test
    fun entryModeAllowsEntriesAndDcaOnly() {
        val settings = AlertSettings(mode = AlertMode.ENTRY)
        assertTrue(settings.allows("LONG ENTRY", "LONG"))
        assertTrue(settings.allows("SHORT ENTRY", "SHORT"))
        assertTrue(settings.allows("DCA", "LONG"))
        assertFalse(settings.allows("TAKE PROFIT", "LONG"))
        assertFalse(settings.allows("SOFT SL", "LONG"))
    }

    @Test
    fun exitModeAllowsTakeProfitAndStopsOnly() {
        val settings = AlertSettings(mode = AlertMode.EXIT)
        assertFalse(settings.allows("LONG ENTRY", "LONG"))
        assertFalse(settings.allows("DCA", "LONG"))
        assertTrue(settings.allows("TAKE PROFIT", "LONG"))
        assertTrue(settings.allows("SOFT SL", "LONG"))
        assertTrue(settings.allows("EMERGENCY SL", "SHORT"))
    }

    @Test
    fun sideAndEventTogglesFilter() {
        val noShort = AlertSettings(mode = AlertMode.ALL, shortEnabled = false)
        assertFalse(noShort.allows("SHORT ENTRY", "SHORT"))
        assertTrue(noShort.allows("LONG ENTRY", "LONG"))

        val noDca = AlertSettings(mode = AlertMode.ALL, dcaEnabled = false)
        assertFalse(noDca.allows("DCA", "LONG"))
        assertTrue(noDca.allows("LONG ENTRY", "LONG"))

        val noEmergency = AlertSettings(mode = AlertMode.ALL, emergencySlEnabled = false)
        assertFalse(noEmergency.allows("EMERGENCY SL", "LONG"))
        assertTrue(noEmergency.allows("SOFT SL", "LONG"))
    }

    @Test
    fun roundTripsThroughStorageString() {
        val settings = AlertSettings(
            mode = AlertMode.ALL,
            longEnabled = false,
            dcaEnabled = false,
            soundEnabled = false,
            vibrationEnabled = false,
        )
        assertEquals(settings, AlertSettings.fromStorageString(settings.toStorageString()))
    }

    @Test
    fun invalidStorageFallsBackToDefaults() {
        assertEquals(AlertSettings.Default, AlertSettings.fromStorageString(null))
        assertEquals(AlertSettings.Default, AlertSettings.fromStorageString("x;y;z"))
        assertEquals(AlertSettings.Default, AlertSettings.fromStorageString("v1;NOPE;true"))
    }
}
