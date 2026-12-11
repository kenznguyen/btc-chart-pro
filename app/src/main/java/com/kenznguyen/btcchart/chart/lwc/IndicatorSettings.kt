package com.kenznguyen.btcchart.chart.lwc

/** User-adjustable indicator configuration; chart-agnostic and persistable as a plain string. */
internal data class IndicatorSettings(
    val bbEnabled: Boolean = true,
    val bbPeriod: Int = 20,
    val bbStdDev: Double = 2.0,
    val dmiEnabled: Boolean = true,
    val adxThreshold: Double = 20.0,
    val mfiBEnabled: Boolean = true,
    val rsiEnabled: Boolean = true,
    val volumeEnabled: Boolean = true,
) {
    fun clamped(): IndicatorSettings = copy(
        bbPeriod = bbPeriod.coerceIn(MIN_LENGTH, MAX_LENGTH),
        bbStdDev = if (bbStdDev.isFinite()) bbStdDev.coerceIn(MIN_STD_DEV, MAX_STD_DEV) else 2.0,
        adxThreshold = if (adxThreshold.isFinite()) adxThreshold.coerceIn(0.0, 100.0) else 20.0,
    )

    fun toStorageString(): String = listOf(
        STORAGE_VERSION,
        bbEnabled,
        bbPeriod,
        bbStdDev,
        dmiEnabled,
        adxThreshold,
        mfiBEnabled,
        rsiEnabled,
        volumeEnabled,
    ).joinToString(";")

    companion object {
        const val MIN_LENGTH = 2
        const val MAX_LENGTH = 200
        const val MIN_STD_DEV = 0.5
        const val MAX_STD_DEV = 5.0
        private const val STORAGE_VERSION = "v4"
        val Default = IndicatorSettings()

        fun fromStorageString(value: String?): IndicatorSettings {
            val parts = value?.split(";") ?: return Default
            // v4: version;bbEnabled;bbPeriod;bbStdDev;dmiEnabled;adxThreshold;mfiBEnabled;rsiEnabled;volumeEnabled
            if (parts.firstOrNull() == STORAGE_VERSION) {
                if (parts.size < 9) return Default
                val bbEnabled = parts[1].toBooleanStrictOrNull() ?: return Default
                val bbPeriod = parts[2].toIntOrNull() ?: return Default
                val bbStdDev = parts[3].toDoubleOrNull() ?: return Default
                val dmiEnabled = parts[4].toBooleanStrictOrNull() ?: return Default
                val adxThreshold = parts[5].toDoubleOrNull() ?: return Default
                val mfiBEnabled = parts[6].toBooleanStrictOrNull() ?: return Default
                val rsiEnabled = parts[7].toBooleanStrictOrNull() ?: return Default
                val volumeEnabled = parts[8].toBooleanStrictOrNull() ?: return Default
                return IndicatorSettings(
                    bbEnabled = bbEnabled,
                    bbPeriod = bbPeriod,
                    bbStdDev = bbStdDev,
                    dmiEnabled = dmiEnabled,
                    adxThreshold = adxThreshold,
                    mfiBEnabled = mfiBEnabled,
                    rsiEnabled = rsiEnabled,
                    volumeEnabled = volumeEnabled,
                ).clamped()
            }
            // v3: version;bbEnabled;bbPeriod;bbStdDev;dmiEnabled;adxThreshold;mfiBEnabled
            if (parts.firstOrNull() == "v3") {
                if (parts.size < 7) return Default
                val bbEnabled = parts[1].toBooleanStrictOrNull() ?: return Default
                val bbPeriod = parts[2].toIntOrNull() ?: return Default
                val bbStdDev = parts[3].toDoubleOrNull() ?: return Default
                val dmiEnabled = parts[4].toBooleanStrictOrNull() ?: return Default
                val adxThreshold = parts[5].toDoubleOrNull() ?: return Default
                val mfiBEnabled = parts[6].toBooleanStrictOrNull() ?: return Default
                return IndicatorSettings(
                    bbEnabled = bbEnabled,
                    bbPeriod = bbPeriod,
                    bbStdDev = bbStdDev,
                    dmiEnabled = dmiEnabled,
                    adxThreshold = adxThreshold,
                    mfiBEnabled = mfiBEnabled,
                ).clamped()
            }
            // v2 legacy (alert mode and sideway box are retired):
            // v2;bbEnabled;bbPeriod;bbStdDev;dmiEnabled;adxThreshold;mfiBEnabled;alertMode;boxes
            if (parts.firstOrNull() == "v2" && parts.size >= 7) {
                val bbEnabled = parts[1].toBooleanStrictOrNull() ?: return Default
                val bbPeriod = parts[2].toIntOrNull() ?: return Default
                val bbStdDev = parts[3].toDoubleOrNull() ?: return Default
                val dmiEnabled = parts[4].toBooleanStrictOrNull() ?: return Default
                val adxThreshold = parts[5].toDoubleOrNull() ?: return Default
                val mfiBEnabled = parts[6].toBooleanStrictOrNull() ?: return Default
                return IndicatorSettings(bbEnabled, bbPeriod, bbStdDev, dmiEnabled, adxThreshold, mfiBEnabled).clamped()
            }
            // Legacy v1 format: sonic;rsi;pac;signal;rsiLength;markers;barColors;legacyAlert;mode;boxes
            if (parts.size in 5..10) {
                val bbEnabled = parts[0].toBooleanStrictOrNull() ?: return Default
                val dmiEnabled = parts[1].toBooleanStrictOrNull() ?: return Default
                return IndicatorSettings(bbEnabled = bbEnabled, dmiEnabled = dmiEnabled).clamped()
            }
            return Default
        }
    }
}
