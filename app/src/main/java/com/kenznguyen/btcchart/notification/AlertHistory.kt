package com.kenznguyen.btcchart.notification

import android.content.Context
import com.kenznguyen.btcchart.strategy.StrategyEvent
import org.json.JSONArray
import org.json.JSONObject

/** One delivered strategy alert, kept for the in-app history sheet. */
internal data class AlertRecord(
    val postedAt: Long,
    val kind: String,
    val side: String?,
    val price: Double,
    val roePct: Double?,
    val note: String,
    val source: String? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("postedAt", postedAt)
        .put("kind", kind)
        .put("side", side ?: JSONObject.NULL)
        .put("price", price)
        .put("roePct", roePct ?: JSONObject.NULL)
        .put("note", note)
        .put("source", source ?: JSONObject.NULL)

    companion object {
        fun fromJson(value: JSONObject): AlertRecord? {
            val postedAt = value.optLong("postedAt", 0L).takeIf { it > 0L } ?: return null
            val kind = value.optString("kind").takeIf { it.isNotBlank() } ?: return null
            val price = value.optDouble("price").takeIf { it.isFinite() } ?: return null
            return AlertRecord(
                postedAt = postedAt,
                kind = kind,
                side = value.optString("side").takeUnless { it == "null" || it.isBlank() },
                price = price,
                roePct = if (value.isNull("roePct")) null else value.optDouble("roePct").takeIf { it.isFinite() },
                note = value.optString("note"),
                source = if (value.isNull("source")) null else value.optString("source").takeIf { it.isNotBlank() },
            )
        }
    }
}

internal const val MAX_ALERT_HISTORY = 100

internal fun strategyTag(source: String?): String? = when (source) {
    "RSI" -> "R"
    "MFI" -> "M"
    else -> null
}

private const val PREFS = "alert_state"
private const val HISTORY_KEY = "history_json"
private const val MUTE_KEY = "mute_until"
private val historyLock = Any()

/** Newest first, capped, tolerant of malformed stored entries. */
internal fun parseAlertHistory(value: String?): List<AlertRecord> = try {
    if (value.isNullOrBlank()) emptyList()
    else {
        val array = JSONArray(value)
        (0 until array.length()).mapNotNull { index ->
            array.optJSONObject(index)?.let(AlertRecord::fromJson)
        }.take(MAX_ALERT_HISTORY)
    }
} catch (_: Exception) {
    emptyList()
}

internal fun formatAlertHistory(records: List<AlertRecord>): String {
    val array = JSONArray()
    records.take(MAX_ALERT_HISTORY).forEach { array.put(it.toJson()) }
    return array.toString()
}

internal fun loadAlertHistory(context: Context): List<AlertRecord> =
    parseAlertHistory(prefs(context).getString(HISTORY_KEY, null))

internal fun appendAlertHistory(context: Context, event: StrategyEvent) {
    val record = AlertRecord(
        postedAt = System.currentTimeMillis(),
        kind = event.kind,
        side = event.side,
        price = event.price,
        roePct = event.roePct?.takeIf { it.isFinite() },
        note = event.note,
        source = event.source,
    )
    synchronized(historyLock) {
        val next = (listOf(record) + loadAlertHistory(context)).take(MAX_ALERT_HISTORY)
        prefs(context).edit().putString(HISTORY_KEY, formatAlertHistory(next)).apply()
    }
}

internal fun clearAlertHistory(context: Context) {
    synchronized(historyLock) {
        prefs(context).edit().remove(HISTORY_KEY).apply()
    }
}

/** Alerts stay quiet until this wall-clock time (0 = not muted). */
internal fun loadMuteUntil(context: Context): Long =
    prefs(context).getLong(MUTE_KEY, 0L)

internal fun saveMuteUntil(context: Context, until: Long) {
    prefs(context).edit().putLong(MUTE_KEY, until).apply()
}

private fun prefs(context: Context) =
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
