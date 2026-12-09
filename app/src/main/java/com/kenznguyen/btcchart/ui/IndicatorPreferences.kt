package com.kenznguyen.btcchart.ui

import android.content.Context
import com.kenznguyen.btcchart.chart.lwc.IndicatorSettings

private const val PREFS = "indicator_settings"
private const val KEY = "settings"

internal fun loadIndicatorSettings(context: Context): IndicatorSettings =
    IndicatorSettings.fromStorageString(
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null),
    )

internal fun saveIndicatorSettings(context: Context, settings: IndicatorSettings) {
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .edit()
        .putString(KEY, settings.toStorageString())
        .commit() // durable before the service is (re)started with this mode
}