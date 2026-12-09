package com.kenznguyen.btcchart.data.binance

import com.kenznguyen.btcchart.domain.BtcUsdt
import com.kenznguyen.btcchart.domain.Candle
import com.kenznguyen.btcchart.domain.Timeframe

/**
 * Pure mapping of documented Binance kline shapes into domain candles.
 * Malformed input produces null; nothing here parses JSON or performs I/O.
 */
object BinanceKlineMapper {

    private const val REST_MIN_FIELDS = 7
    private const val REST_OPEN_TIME = 0
    private const val REST_OPEN = 1
    private const val REST_HIGH = 2
    private const val REST_LOW = 3
    private const val REST_CLOSE = 4
    private const val REST_VOLUME = 5
    private const val REST_CLOSE_TIME = 6

    fun fromRestKline(
        symbol: String,
        interval: Timeframe,
        kline: List<Any?>,
        nowMs: Long,
    ): Candle? = runCatching {
        if (symbol != BtcUsdt.EXCHANGE_SYMBOL || kline.size < REST_MIN_FIELDS) {
            return@runCatching null
        }
        val closeTime = kline[REST_CLOSE_TIME].toLongValue() ?: return@runCatching null
        val dto = build(
            symbol = symbol,
            interval = interval,
            openTime = kline[REST_OPEN_TIME].toLongValue(),
            closeTime = closeTime,
            open = kline[REST_OPEN].toFiniteDouble(),
            high = kline[REST_HIGH].toFiniteDouble(),
            low = kline[REST_LOW].toFiniteDouble(),
            close = kline[REST_CLOSE].toFiniteDouble(),
            volume = kline[REST_VOLUME].toFiniteDouble(),
            isClosed = closeTime < nowMs,
        ) ?: return@runCatching null
        dto.toCandle()
    }.getOrNull()

    fun fromWebSocketKline(
        kline: WsKlineDto,
        expectedSymbol: String,
        expectedInterval: Timeframe,
    ): Candle? = runCatching {
        if (expectedSymbol != BtcUsdt.EXCHANGE_SYMBOL) return@runCatching null
        if (kline.symbol.toText() != expectedSymbol) return@runCatching null
        if (kline.interval.toText() != expectedInterval.exchangeInterval) return@runCatching null
        val dto = build(
            symbol = expectedSymbol,
            interval = expectedInterval,
            openTime = kline.openTime.toLongValue(),
            closeTime = kline.closeTime.toLongValue(),
            open = kline.open.toFiniteDouble(),
            high = kline.high.toFiniteDouble(),
            low = kline.low.toFiniteDouble(),
            close = kline.close.toFiniteDouble(),
            volume = kline.volume.toFiniteDouble(),
            isClosed = kline.isClosed.toBooleanValue(),
        ) ?: return@runCatching null
        dto.toCandle()
    }.getOrNull()

    private fun build(
        symbol: String,
        interval: Timeframe,
        openTime: Long?,
        closeTime: Long?,
        open: Double?,
        high: Double?,
        low: Double?,
        close: Double?,
        volume: Double?,
        isClosed: Boolean?,
    ): BinanceKlineDto? {
        if (symbol != BtcUsdt.EXCHANGE_SYMBOL) return null
        val start = openTime ?: return null
        val end = closeTime ?: return null
        val o = open ?: return null
        val h = high ?: return null
        val l = low ?: return null
        val c = close ?: return null
        val v = volume ?: return null
        val closed = isClosed ?: return null
        if (start > end || v < 0.0) return null
        if (h < maxOf(o, c, l) || l > minOf(o, c, h)) return null
        return BinanceKlineDto(
            symbol = symbol,
            interval = interval,
            openTime = start,
            closeTime = end,
            open = o,
            high = h,
            low = l,
            close = c,
            volume = v,
            isClosed = closed,
        )
    }

    private fun Any?.toText(): String? = this?.toString()?.trim()?.takeIf { it.isNotEmpty() }

    private fun Any?.toLongValue(): Long? = toText()?.toLongOrNull()

    private fun Any?.toFiniteDouble(): Double? {
        val value = toText()?.toDoubleOrNull() ?: return null
        return if (value.isFinite()) value else null
    }

    private fun Any?.toBooleanValue(): Boolean? = when (toText()) {
        "true" -> true
        "false" -> false
        else -> null
    }
}
