package com.kenznguyen.btcchart.ui

import android.content.Context
import com.kenznguyen.btcchart.domain.Timeframe

private const val PREFS = "chart_viewport"

/** "from;to" logical range per timeframe; malformed or empty values are ignored. */
internal fun parseViewport(value: String?): Pair<Double, Double>? {
    val parts = value?.split(';') ?: return null
    if (parts.size != 2) return null
    val from = parts[0].toDoubleOrNull() ?: return null
    val to = parts[1].toDoubleOrNull() ?: return null
    if (!from.isFinite() || !to.isFinite() || to <= from) return null
    return from to to
}

internal fun formatViewport(from: Double, to: Double): String = "$from;$to"

internal fun loadViewport(context: Context, interval: Timeframe): Pair<Double, Double>? =
    parseViewport(prefs(context).getString(interval.exchangeInterval, null))

internal fun saveViewport(context: Context, interval: Timeframe, from: Double, to: Double) {
    if (!from.isFinite() || !to.isFinite() || to <= from) return
    prefs(context).edit().putString(interval.exchangeInterval, formatViewport(from, to)).apply()
}

private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
