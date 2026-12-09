package com.kenznguyen.btcchart.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StrategyPrefsTest {
    private class FakeStore : PreferenceStore {
        private val map = mutableMapOf<String, String>()
        override fun getString(key: String, default: String?): String? = map[key] ?: default
        override fun edit(): PreferenceStore.Editor = FakeEditor(map)
        private class FakeEditor(private val map: MutableMap<String, String>) : PreferenceStore.Editor {
            override fun putString(key: String, value: String): PreferenceStore.Editor {
                map[key] = value
                return this
            }
            override fun apply() = Unit
        }
    }

    @Test
    fun stateRoundTrips() {
        val prefs = StrategyPrefs(FakeStore())
        prefs.saveState("{\"balance\":100}")
        assertEquals("{\"balance\":100}", prefs.loadState())
    }

    @Test
    fun missingStateReturnsNull() {
        assertNull(StrategyPrefs(FakeStore()).loadState())
    }

    @Test
    fun muteUntilRoundTrips() {
        val prefs = StrategyPrefs(FakeStore())
        prefs.saveMuteUntil(12345L)
        assertEquals(12345L, prefs.loadMuteUntil())
    }

    @Test
    fun missingMuteUntilReturnsZero() {
        assertEquals(0L, StrategyPrefs(FakeStore()).loadMuteUntil())
    }

    @Test
    fun notifiedKeysRoundTrips() {
        val prefs = StrategyPrefs(FakeStore())
        prefs.saveNotifiedKeys(setOf("a", "b"))
        assertEquals(setOf("a", "b"), prefs.loadNotifiedKeys())
    }

    @Test
    fun lastPriceRoundTrips() {
        val prefs = StrategyPrefs(FakeStore())
        prefs.saveLastPrice("100.5")
        assertEquals("100.5", prefs.loadLastPrice())
    }

    @Test
    fun missingLastPriceReturnsNull() {
        assertNull(StrategyPrefs(FakeStore()).loadLastPrice())
    }
}
