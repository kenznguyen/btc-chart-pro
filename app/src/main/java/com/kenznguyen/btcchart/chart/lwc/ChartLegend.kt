package com.kenznguyen.btcchart.chart.lwc

import java.util.Locale

/**
 * Compact legend for the candle under the crosshair: OHLC, change percent, Bollinger %B,
 * combined MFI & %B and volume. Kept pure so the formatting is testable without a WebView.
 */
internal fun crosshairLegend(candle: LwcCandle, percentB: Double, combined: Double): String {
    val change = if (candle.open != 0.0) (candle.close - candle.open) / candle.open * 100.0 else Double.NaN
    return String.format(
        Locale.US,
        "O %s  H %s  L %s  C %s  %s\n%%B %s · MFI%%B %s · Vol %s",
        price(candle.open),
        price(candle.high),
        price(candle.low),
        price(candle.close),
        percent(change),
        number(percentB),
        number(combined),
        String.format(Locale.US, "%.0f", candle.volume),
    )
}

private fun price(value: Double): String = String.format(Locale.US, "%.2f", value)

private fun number(value: Double): String =
    if (value.isFinite()) String.format(Locale.US, "%.2f", value) else "—"

private fun percent(value: Double): String =
    if (value.isFinite()) String.format(Locale.US, "%+.2f%%", value) else "—"
