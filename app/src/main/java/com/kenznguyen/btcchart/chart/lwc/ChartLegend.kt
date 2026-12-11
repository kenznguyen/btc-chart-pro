package com.kenznguyen.btcchart.chart.lwc

import java.util.Locale

/**
 * Compact legend for the candle under the crosshair: OHLC, change percent, Bollinger %B,
 * combined MFI & %B and volume. Kept pure so the formatting is testable without a WebView.
 */
internal fun crosshairLegend(
    candle: LwcCandle,
    percentB: Double,
    combined: Double,
    adx: Double = Double.NaN,
    rsi: Double = Double.NaN,
    showPercentB: Boolean = true,
    showAdx: Boolean = true,
    showMfiB: Boolean = true,
    showRsi: Boolean = true,
    showVolume: Boolean = true,
): String {
    val change = if (candle.open != 0.0) (candle.close - candle.open) / candle.open * 100.0 else Double.NaN
    val segments = mutableListOf<String>()
    if (showPercentB) segments += "%B ${number(percentB)}"
    if (showAdx) segments += "ADX ${number(adx)}"
    if (showMfiB) segments += "MFI%B ${number(combined)}"
    if (showRsi) segments += "RSI ${number(rsi)}"
    if (showVolume) segments += "Vol ${String.format(Locale.US, "%.0f", candle.volume)}"
    val heading = String.format(
        Locale.US,
        "O %s  H %s  L %s  C %s  %s",
        price(candle.open),
        price(candle.high),
        price(candle.low),
        price(candle.close),
        percent(change),
    )
    return if (segments.isEmpty()) heading else heading + "\n" + segments.joinToString(" · ")
}

internal fun latestIndicatorLegend(
    adx: Double,
    combined: Double,
    rsi: Double = Double.NaN,
    showAdx: Boolean = true,
    showMfiB: Boolean = true,
    showRsi: Boolean = true,
): String {
    val segments = mutableListOf<String>()
    if (showAdx) segments += "ADX ${number(adx)}"
    if (showMfiB) segments += "MFI%B ${number(combined)}"
    if (showRsi) segments += "RSI ${number(rsi)}"
    return segments.joinToString(" · ")
}

private fun price(value: Double): String = String.format(Locale.US, "%.2f", value)

private fun number(value: Double): String =
    if (value.isFinite()) String.format(Locale.US, "%.2f", value) else "—"

private fun percent(value: Double): String =
    if (value.isFinite()) String.format(Locale.US, "%+.2f%%", value) else "—"
