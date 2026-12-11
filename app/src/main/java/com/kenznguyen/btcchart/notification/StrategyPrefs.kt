package com.kenznguyen.btcchart.notification

import android.content.SharedPreferences
import org.json.JSONArray

internal interface PreferenceStore {
    fun getString(key: String, default: String?): String?
    fun getStringSet(key: String, default: Set<String>?): Set<String>?
    fun edit(): Editor
    interface Editor {
        fun putString(key: String, value: String): Editor
        fun apply()
        fun commit()
    }
}

internal class SharedPreferenceStore(private val prefs: SharedPreferences) : PreferenceStore {
    override fun getString(key: String, default: String?): String? = prefs.getString(key, default)
    override fun getStringSet(key: String, default: Set<String>?): Set<String>? =
        prefs.getStringSet(key, default)
    override fun edit(): PreferenceStore.Editor = SharedPreferenceEditor(prefs.edit())
    private class SharedPreferenceEditor(private val editor: SharedPreferences.Editor) : PreferenceStore.Editor {
        override fun putString(key: String, value: String): PreferenceStore.Editor {
            editor.putString(key, value)
            return this
        }
        override fun apply() = editor.apply()
        override fun commit() { editor.commit() }
    }
}

internal class StrategyPrefs(private val store: PreferenceStore) {
    companion object {
        private const val STATE_KEY = "state_json"
        private const val LAST_PRICE_KEY = "monitor_current_price"
        private const val NOTIFIED_KEYS = "notified_event_keys"
    }

    fun loadState(): String? = store.getString(STATE_KEY, null)
    fun saveState(value: String) = store.edit().putString(STATE_KEY, value).commit()

    fun loadNotifiedKeys(): Set<String> {
        val json = try {
            store.getString(NOTIFIED_KEYS, null)
        } catch (e: ClassCastException) {
            null
        }
        if (json != null) {
            return try {
                JSONArray(json).let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optString(it) }.toSet()
                }
            } catch (e: Exception) {
                emptySet()
            }
        }
        val legacy = try {
            store.getStringSet(NOTIFIED_KEYS, null)
        } catch (e: ClassCastException) {
            null
        }
        if (!legacy.isNullOrEmpty()) {
            saveNotifiedKeys(legacy)
            return legacy
        }
        return emptySet()
    }

    fun saveNotifiedKeys(keys: Set<String>) =
        store.edit().putString(NOTIFIED_KEYS, JSONArray(keys.toList()).toString()).commit()

    fun loadLastPrice(): String? = store.getString(LAST_PRICE_KEY, null)
    fun saveLastPrice(price: String) = store.edit().putString(LAST_PRICE_KEY, price).apply()
}
