package com.kenznguyen.btcchart.data.binance

import com.kenznguyen.btcchart.domain.Candle
import com.kenznguyen.btcchart.domain.Timeframe

/**
 * Validated kline data. Pure Kotlin: no JSON, Android, or networking types.
 */
data class BinanceKlineDto(
    val symbol: String,
    val interval: Timeframe,
    val openTime: Long,
    val closeTime: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double,
    val isClosed: Boolean,
) {
    fun toCandle(): Candle = Candle(
        symbol = symbol,
        interval = interval,
        openTime = openTime,
        closeTime = closeTime,
        open = open,
        high = high,
        low = low,
        close = close,
        volume = volume,
        isClosed = isClosed,
    )
}

/** Raw WebSocket kline payload, kept free of Android JSON types so mapping stays JVM-testable. */
data class WsKlineDto(
    val symbol: Any? = null,
    val interval: Any? = null,
    val openTime: Any? = null,
    val closeTime: Any? = null,
    val open: Any? = null,
    val high: Any? = null,
    val low: Any? = null,
    val close: Any? = null,
    val volume: Any? = null,
    val isClosed: Any? = null,
)
