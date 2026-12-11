package com.kenznguyen.btcchart.notification

import android.content.Context

/** Which strategy events may raise a notification. */
internal enum class AlertMode { OFF, ENTRY, EXIT, ALL }

/**
 * Notification preferences for StrategyEngine events. Chart settings stay in
 * [com.kenznguyen.btcchart.chart.lwc.IndicatorSettings]; this object only decides whether an
 * emitted strategy event should reach the user.
 */
internal data class AlertSettings(
    val mode: AlertMode = AlertMode.OFF,
    val longEnabled: Boolean = true,
    val shortEnabled: Boolean = true,
    val entryEnabled: Boolean = true,
    val dcaEnabled: Boolean = true,
    val takeProfitEnabled: Boolean = true,
    val softSlEnabled: Boolean = true,
    val emergencySlEnabled: Boolean = true,
    val soundEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
) {
    /** True when this event passes the mode, side and event-type filters. */
    fun allows(kind: String, side: String?): Boolean {
        if (mode == AlertMode.OFF) return false
        if (side == "LONG" && !longEnabled) return false
        if (side == "SHORT" && !shortEnabled) return false
        val isEntry = kind.contains("ENTRY") || kind == "DCA"
        val isExit = kind == "TAKE PROFIT" || kind == "LIQUIDATION" || kind.contains("SL")
        when (mode) {
            AlertMode.OFF -> return false
            AlertMode.ENTRY -> if (!isEntry) return false
            AlertMode.EXIT -> if (!isExit) return false
            AlertMode.ALL -> Unit
        }
        return when {
            kind.contains("ENTRY") -> entryEnabled
            kind == "DCA" -> dcaEnabled
            kind == "TAKE PROFIT" -> takeProfitEnabled
            kind.contains("SOFT SL") -> softSlEnabled
            kind.contains("EMERGENCY SL") -> emergencySlEnabled
            else -> true
        }
    }

    fun toStorageString(): String = listOf(
        STORAGE_VERSION,
        mode.name,
        longEnabled,
        shortEnabled,
        entryEnabled,
        dcaEnabled,
        takeProfitEnabled,
        softSlEnabled,
        emergencySlEnabled,
        soundEnabled,
        vibrationEnabled,
    ).joinToString(";")

    companion object {
        private const val STORAGE_VERSION = "v1"
        val Default = AlertSettings()

        fun fromStorageString(value: String?): AlertSettings {
            val parts = value?.split(";") ?: return Default
            if (parts.size < 11 || parts[0] != STORAGE_VERSION) return Default
            val mode = runCatching { AlertMode.valueOf(parts[1]) }.getOrDefault(AlertMode.OFF)
            fun flag(index: Int, fallback: Boolean = true): Boolean =
                parts[index].toBooleanStrictOrNull() ?: fallback
            return AlertSettings(
                mode = mode,
                longEnabled = flag(2),
                shortEnabled = flag(3),
                entryEnabled = flag(4),
                dcaEnabled = flag(5),
                takeProfitEnabled = flag(6),
                softSlEnabled = flag(7),
                emergencySlEnabled = flag(8),
                soundEnabled = flag(9),
                vibrationEnabled = flag(10),
            )
        }
    }
}

private const val ALERT_PREFS = "strategy_alert_settings"
private const val ALERT_SETTINGS_KEY = "settings"

internal fun loadAlertSettings(context: Context): AlertSettings =
    AlertSettings.fromStorageString(
        context.getSharedPreferences(ALERT_PREFS, Context.MODE_PRIVATE)
            .getString(ALERT_SETTINGS_KEY, null),
    )

internal fun saveAlertSettings(context: Context, settings: AlertSettings) {
    context.getSharedPreferences(ALERT_PREFS, Context.MODE_PRIVATE)
        .edit()
        .putString(ALERT_SETTINGS_KEY, settings.toStorageString())
        .commit() // durable before the foreground service is (re)started with this mode
}
