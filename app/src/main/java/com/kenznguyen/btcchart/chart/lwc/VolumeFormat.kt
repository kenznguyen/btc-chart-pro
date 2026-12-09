package com.kenznguyen.btcchart.chart.lwc

import com.kenznguyen.btcchart.domain.Candle
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

internal fun formatVolume(value: Double): String {
    if (!value.isFinite() || value <= 0.0) return "0"
    return when {
        value >= 1_000_000_000.0 -> "${decimal(value / 1_000_000_000.0)}B"
        value >= 1_000_000.0 -> "${decimal(value / 1_000_000.0)}M"
        value >= 1_000.0 -> "${decimal(value / 1_000.0)}K"
        else -> decimal(value)
    }
}

internal fun volume24h(candles: List<Candle>, nowMs: Long): Double {
    val since = nowMs - 24L * 60L * 60L * 1000L
    return candles.filter { it.isClosed && it.closeTime in (since + 1)..nowMs }
        .fold(0.0) { total, candle -> total + candle.volume }
        .takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
}

private fun decimal(value: Double): String =
    DecimalFormat("0.#", DecimalFormatSymbols(Locale.US)).format(value)