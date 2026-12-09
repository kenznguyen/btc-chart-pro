package com.kenznguyen.btcchart.chart.lwc

/** Default/Reset view shows the latest [DEFAULT_VISIBLE] candles (or all when fewer). */
internal const val DEFAULT_VISIBLE = 80

internal fun initialRange(total: Int): IntRange {
    if (total <= 0) return IntRange.EMPTY
    val start = maxOf(0, total - DEFAULT_VISIBLE)
    return start until total
}
