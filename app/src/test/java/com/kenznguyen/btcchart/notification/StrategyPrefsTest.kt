package com.kenznguyen.btcchart.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StrategyPrefsTest {
    private class FakeStore : PreferenceStore {
        private val map = mutableMapOf<String, String>()
        var legacyKeys: Set<String>? = null
        var applies = 0
        var commits = 0
        override fun getString(key: String, default: String?): String? = map[key] ?: default
        override fun getStringSet(key: String, default: Set<String>?): Set<String>? =
            if (map.containsKey(key)) throw ClassCastException("StringSet expected") else legacyKeys ?: default
        override fun edit(): PreferenceStore.Editor = FakeEditor(map)
        private inner class FakeEditor(private val map: MutableMap<String, String>) : PreferenceStore.Editor {
            override fun putString(key: String, value: String): PreferenceStore.Editor {
                map[key] = value
                return this
            }
            override fun apply() { applies++ }
            override fun commit() { commits++ }
        }
    }

    @Test
    fun stateRoundTrips() {
        val prefs = StrategyPrefs(FakeStore())
        prefs.saveState("{\"balance\":100}")
        assertEquals("{\"balance\":100}", prefs.loadState())
    }

    @Test
    fun stateAndNotifiedKeysCommitSynchronously() {
        val store = FakeStore()
        val prefs = StrategyPrefs(store)

        prefs.saveState("{}")
        prefs.saveNotifiedKeys(setOf("event"))
        prefs.saveLastPrice("100.5")

        assertEquals(2, store.commits)
        assertEquals(1, store.applies)
    }

    @Test
    fun missingStateReturnsNull() {
        assertNull(StrategyPrefs(FakeStore()).loadState())
    }

    @Test
    fun notifiedKeysRoundTrips() {
        val prefs = StrategyPrefs(FakeStore())
        prefs.saveNotifiedKeys(setOf("a", "b"))
        assertEquals(setOf("a", "b"), prefs.loadNotifiedKeys())
    }

    @Test
    fun legacyStringSetNotifiedKeysAreMigrated() {
        val store = FakeStore().apply { legacyKeys = setOf("old-1", "old-2") }
        val prefs = StrategyPrefs(store)

        assertEquals(setOf("old-1", "old-2"), prefs.loadNotifiedKeys())
        assertEquals(setOf("old-1", "old-2"), prefs.loadNotifiedKeys())
        assertTrue(store.getString("notified_event_keys", null)!!.contains("old-1"))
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
