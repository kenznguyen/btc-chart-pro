package com.kenznguyen.btcchart.data.binance

import com.kenznguyen.btcchart.domain.BtcUsdt
import com.kenznguyen.btcchart.domain.Timeframe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Safe sample values only: these are not market quotes and are never used in production.
 */
private object RestKlineFixture {
    const val OPEN_TIME = 1_700_000_000_000L
    const val CLOSE_TIME = 1_700_000_059_999L
    const val OPEN = "100.0"
    const val HIGH = "110.0"
    const val LOW = "90.0"
    const val CLOSE = "105.0"
    const val VOLUME = "12.5"

    fun row(): List<Any?> = listOf(
        OPEN_TIME,
        OPEN,
        HIGH,
        LOW,
        CLOSE,
        VOLUME,
        CLOSE_TIME,
        "0",
        1,
        "0",
        "0",
        "0",
    )
}

private fun rowWith(index: Int, value: Any?): List<Any?> =
    RestKlineFixture.row().toMutableList().also { it[index] = value }

private fun wsKline(
    symbol: Any? = BtcUsdt.EXCHANGE_SYMBOL,
    interval: Any? = "1d",
    openTime: Any? = RestKlineFixture.OPEN_TIME,
    closeTime: Any? = RestKlineFixture.CLOSE_TIME,
    open: Any? = RestKlineFixture.OPEN,
    high: Any? = RestKlineFixture.HIGH,
    low: Any? = RestKlineFixture.LOW,
    close: Any? = RestKlineFixture.CLOSE,
    volume: Any? = RestKlineFixture.VOLUME,
    isClosed: Any? = true,
): WsKlineDto = WsKlineDto(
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

class BinanceKlineMapperTest {

    private fun rest(nowMs: Long = RestKlineFixture.CLOSE_TIME + 1) =
        BinanceKlineMapper.fromRestKline(
            symbol = BtcUsdt.EXCHANGE_SYMBOL,
            interval = Timeframe.M1,
            kline = RestKlineFixture.row(),
            nowMs = nowMs,
        )

    private fun ws(dto: WsKlineDto, interval: Timeframe = Timeframe.D1) =
        BinanceKlineMapper.fromWebSocketKline(
            kline = dto,
            expectedSymbol = BtcUsdt.EXCHANGE_SYMBOL,
            expectedInterval = interval,
        )

    @Test
    fun restKlineMapsValidCandle() {
        val candle = rest()

        assertEquals(BtcUsdt.EXCHANGE_SYMBOL, candle?.symbol)
        assertEquals(Timeframe.M1, candle?.interval)
        assertEquals(RestKlineFixture.OPEN_TIME, candle?.openTime)
        assertEquals(RestKlineFixture.CLOSE_TIME, candle?.closeTime)
        assertEquals(100.0, candle?.open!!, 0.0)
        assertEquals(110.0, candle.high, 0.0)
        assertEquals(90.0, candle.low, 0.0)
        assertEquals(105.0, candle.close, 0.0)
        assertEquals(12.5, candle.volume, 0.0)
        assertTrue(candle.isClosed)
    }

    @Test
    fun restKlineAcceptsNumericStringsForAllFields() {
        val row = listOf<Any?>(
            RestKlineFixture.OPEN_TIME.toString(),
            RestKlineFixture.OPEN,
            RestKlineFixture.HIGH,
            RestKlineFixture.LOW,
            RestKlineFixture.CLOSE,
            RestKlineFixture.VOLUME,
            RestKlineFixture.CLOSE_TIME.toString(),
            "0",
            1,
            "0",
            "0",
            "0",
        )

        val candle = BinanceKlineMapper.fromRestKline(
            symbol = BtcUsdt.EXCHANGE_SYMBOL,
            interval = Timeframe.M1,
            kline = row,
            nowMs = RestKlineFixture.CLOSE_TIME + 1,
        )

        assertEquals(RestKlineFixture.OPEN_TIME, candle?.openTime)
        assertEquals(RestKlineFixture.CLOSE_TIME, candle?.closeTime)
        assertEquals(100.0, candle?.open!!, 0.0)
    }

    @Test
    fun restKlineIgnoresUnknownExtraFields() {
        val row = RestKlineFixture.row() + listOf<Any?>("extra", 42L, true)

        val candle = BinanceKlineMapper.fromRestKline(
            symbol = BtcUsdt.EXCHANGE_SYMBOL,
            interval = Timeframe.M1,
            kline = row,
            nowMs = RestKlineFixture.CLOSE_TIME + 1,
        )

        assertEquals(105.0, candle?.close!!, 0.0)
    }

    @Test
    fun restKlineIsClosedOnlyWhenCloseTimeIsBeforeNow() {
        assertFalse(rest(nowMs = RestKlineFixture.CLOSE_TIME)!!.isClosed)
        assertFalse(rest(nowMs = RestKlineFixture.CLOSE_TIME - 1)!!.isClosed)
        assertTrue(rest(nowMs = RestKlineFixture.CLOSE_TIME + 1)!!.isClosed)
    }

    @Test
    fun restKlineRejectsNullFields() {
        for (index in 0..6) {
            assertNull(
                "index " + index,
                BinanceKlineMapper.fromRestKline(
                    symbol = BtcUsdt.EXCHANGE_SYMBOL,
                    interval = Timeframe.M1,
                    kline = rowWith(index, null),
                    nowMs = RestKlineFixture.CLOSE_TIME + 1,
                ),
            )
        }
    }

    @Test
    fun restKlineRejectsBlankFields() {
        for (index in 1..6) {
            assertNull(
                "index " + index,
                BinanceKlineMapper.fromRestKline(
                    symbol = BtcUsdt.EXCHANGE_SYMBOL,
                    interval = Timeframe.M1,
                    kline = rowWith(index, "  "),
                    nowMs = RestKlineFixture.CLOSE_TIME + 1,
                ),
            )
        }
    }

    @Test
    fun restKlineRejectsNaNInfinityAndNegativeInfinity() {
        for (bad in listOf("NaN", "Infinity", "-Infinity")) {
            assertNull(
                bad,
                BinanceKlineMapper.fromRestKline(
                    symbol = BtcUsdt.EXCHANGE_SYMBOL,
                    interval = Timeframe.M1,
                    kline = rowWith(1, bad),
                    nowMs = RestKlineFixture.CLOSE_TIME + 1,
                ),
            )
            assertNull(
                bad,
                BinanceKlineMapper.fromRestKline(
                    symbol = BtcUsdt.EXCHANGE_SYMBOL,
                    interval = Timeframe.M1,
                    kline = rowWith(5, bad),
                    nowMs = RestKlineFixture.CLOSE_TIME + 1,
                ),
            )
        }
    }

    @Test
    fun restKlineRejectsNonNumericStrings() {
        assertNull(
            BinanceKlineMapper.fromRestKline(
                symbol = BtcUsdt.EXCHANGE_SYMBOL,
                interval = Timeframe.M1,
                kline = rowWith(4, "not-a-number"),
                nowMs = RestKlineFixture.CLOSE_TIME + 1,
            ),
        )
    }

    @Test
    fun restKlineRejectsWrongLength() {
        for (length in 0..6) {
            assertNull(
                "length " + length,
                BinanceKlineMapper.fromRestKline(
                    symbol = BtcUsdt.EXCHANGE_SYMBOL,
                    interval = Timeframe.M1,
                    kline = RestKlineFixture.row().take(length),
                    nowMs = RestKlineFixture.CLOSE_TIME + 1,
                ),
            )
        }
    }

    @Test
    fun restKlineRejectsInvalidOhlc() {
        assertNull(
            BinanceKlineMapper.fromRestKline(
                symbol = BtcUsdt.EXCHANGE_SYMBOL,
                interval = Timeframe.M1,
                kline = rowWith(2, "95.0"),
                nowMs = RestKlineFixture.CLOSE_TIME + 1,
            ),
        )
        assertNull(
            BinanceKlineMapper.fromRestKline(
                symbol = BtcUsdt.EXCHANGE_SYMBOL,
                interval = Timeframe.M1,
                kline = rowWith(3, "115.0"),
                nowMs = RestKlineFixture.CLOSE_TIME + 1,
            ),
        )
    }

    @Test
    fun restKlineRejectsNaNInOhlc() {
        assertNull(
            BinanceKlineMapper.fromRestKline(
                symbol = BtcUsdt.EXCHANGE_SYMBOL,
                interval = Timeframe.M1,
                kline = rowWith(3, "NaN"),
                nowMs = RestKlineFixture.CLOSE_TIME + 1,
            ),
        )
    }

    @Test
    fun restKlineRejectsNegativeVolume() {
        assertNull(
            BinanceKlineMapper.fromRestKline(
                symbol = BtcUsdt.EXCHANGE_SYMBOL,
                interval = Timeframe.M1,
                kline = rowWith(5, "-1.0"),
                nowMs = RestKlineFixture.CLOSE_TIME + 1,
            ),
        )
    }

    @Test
    fun restKlineRejectsCloseTimeBeforeOpenTime() {
        assertNull(
            BinanceKlineMapper.fromRestKline(
                symbol = BtcUsdt.EXCHANGE_SYMBOL,
                interval = Timeframe.M1,
                kline = rowWith(6, RestKlineFixture.OPEN_TIME - 1),
                nowMs = RestKlineFixture.CLOSE_TIME + 1,
            ),
        )
    }

    @Test
    fun restKlineRejectsUnknownSymbol() {
        for (symbol in listOf("BTCUSDT.P", "ETHUSDT", "btcusdt", "")) {
            assertNull(
                symbol,
                BinanceKlineMapper.fromRestKline(
                    symbol = symbol,
                    interval = Timeframe.M1,
                    kline = RestKlineFixture.row(),
                    nowMs = RestKlineFixture.CLOSE_TIME + 1,
                ),
            )
        }
    }

    @Test
    fun wsKlineMapsValidCandleWithClosedTrue() {
        val candle = ws(wsKline())

        assertEquals(BtcUsdt.EXCHANGE_SYMBOL, candle?.symbol)
        assertEquals(Timeframe.D1, candle?.interval)
        assertEquals(RestKlineFixture.OPEN_TIME, candle?.openTime)
        assertEquals(RestKlineFixture.CLOSE_TIME, candle?.closeTime)
        assertEquals(100.0, candle?.open!!, 0.0)
        assertEquals(110.0, candle.high, 0.0)
        assertEquals(90.0, candle.low, 0.0)
        assertEquals(105.0, candle.close, 0.0)
        assertEquals(12.5, candle.volume, 0.0)
        assertTrue(candle.isClosed)
    }

    @Test
    fun wsKlineMapsOpenCandleWhenXFalse() {
        val candle = ws(wsKline(isClosed = false))

        assertFalse(candle?.isClosed!!)
        assertEquals(105.0, candle.close, 0.0)
    }

    @Test
    fun wsKlineIntervalOneDayMapsToD1() {
        val candle = ws(wsKline(interval = "1d"), interval = Timeframe.D1)

        assertEquals(Timeframe.D1, candle?.interval)
    }

    @Test
    fun wsKlineUsesKlineTimes() {
        val candle = ws(
            wsKline(
                openTime = 1_600_000_000_000L,
                closeTime = 1_600_000_086_399L,
            ),
        )

        assertEquals(1_600_000_000_000L, candle?.openTime)
        assertEquals(1_600_000_086_399L, candle?.closeTime)
        assertEquals(86_399L, candle?.closeTime!! - candle.openTime)
        assertTrue(candle.isClosed)
    }

    @Test
    fun wsKlineRejectsUnknownOrMismatchedSymbol() {
        assertNull(ws(wsKline(symbol = "ETHUSDT")))
        assertNull(ws(wsKline(symbol = "BTCUSDT.P")))
        assertNull(BinanceKlineMapper.fromWebSocketKline(
            kline = wsKline(),
            expectedSymbol = "BTCUSDT.P",
            expectedInterval = Timeframe.D1,
        ))
    }

    @Test
    fun wsKlineRejectsUnknownOrMismatchedInterval() {
        assertNull(ws(wsKline(interval = "2h")))
        assertNull(ws(wsKline(interval = "1h")))
        assertNull(ws(wsKline(interval = "1d"), interval = Timeframe.M1))
        assertNull(ws(wsKline(interval = null)))
    }

    @Test
    fun wsKlineRejectsMalformedValues() {
        assertNull(ws(wsKline(openTime = null)))
        assertNull(ws(wsKline(closeTime = "")))
        assertNull(ws(wsKline(open = "abc")))
        assertNull(ws(wsKline(high = "NaN")))
        assertNull(ws(wsKline(low = "Infinity")))
        assertNull(ws(wsKline(close = "-Infinity")))
        assertNull(ws(wsKline(volume = "-2.0")))
        assertNull(ws(wsKline(volume = "  ")))
        assertNull(ws(wsKline(isClosed = "yes")))
        assertNull(ws(wsKline(isClosed = null)))
        assertNull(ws(wsKline(closeTime = 1_599_999_999_999L)))
        assertNull(ws(wsKline(high = "95.0")))
        assertNull(ws(wsKline(low = "115.0")))
    }

    @Test
    fun wsKlineRejectsEmptyDtoWithoutThrowing() {
        assertNull(BinanceKlineMapper.fromWebSocketKline(
            kline = WsKlineDto(),
            expectedSymbol = BtcUsdt.EXCHANGE_SYMBOL,
            expectedInterval = Timeframe.D1,
        ))
    }
}
