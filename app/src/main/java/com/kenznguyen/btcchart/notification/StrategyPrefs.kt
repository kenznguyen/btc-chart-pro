package com.kenznguyen.btcchart.notification

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray

internal interface PreferenceStore {
    fun getString(key: String, default: String?): String?
    fun edit(): Editor
    interface Editor {
        fun putString(key: String, value: String): Editor
        fun apply()
    }
}

internal class SharedPreferenceStore(private val prefs: SharedPreferences) : PreferenceStore {
    override fun getString(key: String, default: String?): String? = prefs.getString(key, default)
    override fun edit(): PreferenceStore.Editor = SharedPreferenceEditor(prefs.edit())
    private class SharedPreferenceEditor(private val editor: SharedPreferences.Editor) : PreferenceStore.Editor {
        override fun putString(key: String, value: String): PreferenceStore.Editor {
            editor.putString(key, value)
            return this
        }
        override fun apply() = editor.apply()
    }
}

internal class StrategyPrefs(private val store: PreferenceStore) {
    companion object {
        private const val STATE_KEY = "state_json"
        private const val LAST_PRICE_KEY = "monitor_current_price"
        private const val NOTIFIED_KEYS = "notified_event_keys"
        private const val MUTE_KEY = "mute_until"
    }

    fun loadState(): String? = store.getString(STATE_KEY, null)
    fun saveState(value: String) = store.edit().putString(STATE_KEY, value).apply()

    fun loadMuteUntil(): Long = store.getString(MUTE_KEY, null)?.toLongOrNull() ?: 0L
    fun saveMuteUntil(until: Long) = store.edit().putString(MUTE_KEY, until.toString()).apply()

    fun loadNotifiedKeys(): Set<String> {
        val json = store.getString(NOTIFIED_KEYS, null) ?: return emptySet()
        return try {
            JSONArray(json).let { arr ->
                (0 until arr.length()).mapNotNull { arr.optString(it) }.toSet()
            }
        } catch (e: Exception) {
            emptySet()
        }
    }

    fun saveNotifiedKeys(keys: Set<String>) =
        store.edit().putString(NOTIFIED_KEYS, JSONArray(keys.toList()).toString()).apply()

    fun loadLastPrice(): String? = store.getString(LAST_PRICE_KEY, null)
    fun saveLastPrice(price: String) = store.edit().putString(LAST_PRICE_KEY, price).apply()
}
