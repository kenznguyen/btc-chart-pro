package com.kenznguyen.btcchart.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandleMergerTest {

    private fun candle(
        openTime: Long,
        symbol: String = BtcUsdt.EXCHANGE_SYMBOL,
        interval: Timeframe = Timeframe.M1,
        close: Double = 100.0,
        isClosed: Boolean = true,
    ) = Candle(
        symbol = symbol,
        interval = interval,
        openTime = openTime,
        closeTime = openTime + 59_999L,
        open = 99.0,
        high = 110.0,
        low = 90.0,
        close = close,
        volume = 1.0,
        isClosed = isClosed,
    )

    @Test
    fun mergeReturnsEmptyForEmptyInputs() {
        assertTrue(CandleMerger.merge(emptyList(), emptyList()).isEmpty())
    }

    @Test
    fun mergeSortsByOpenTimeThenSymbolThenInterval() {
        val existing = listOf(
            candle(openTime = 300L, interval = Timeframe.M5),
            candle(openTime = 100L, symbol = "ETHUSDT"),
        )
        val incoming = listOf(
            candle(openTime = 300L, symbol = "AAAUSDT"),
            candle(openTime = 300L, interval = Timeframe.M1),
            candle(openTime = 200L),
        )

        val order = CandleMerger.merge(existing, incoming).map {
            Triple(it.openTime, it.symbol, it.interval.name)
        }

        assertEquals(
            listOf(
                Triple(100L, "ETHUSDT", "M1"),
                Triple(200L, "BTCUSDT", "M1"),
                Triple(300L, "AAAUSDT", "M1"),
                Triple(300L, "BTCUSDT", "M1"),
                Triple(300L, "BTCUSDT", "M5"),
            ),
            order,
        )
    }

    @Test
    fun mergeDeduplicatesBySymbolIntervalOpenTime() {
        val existing = listOf(candle(openTime = 1L, close = 10.0))
        val incoming = listOf(candle(openTime = 1L, close = 20.0))

        val merged = CandleMerger.merge(existing, incoming)

        assertEquals(1, merged.size)
        assertEquals(20.0, merged.single().close, 0.0)
    }

    @Test
    fun mergeReplacesCurrentOpenCandle() {
        val existing = listOf(candle(openTime = 1L, close = 100.0, isClosed = false))
        val incoming = listOf(candle(openTime = 1L, close = 101.0, isClosed = false))

        val merged = CandleMerger.merge(existing, incoming).single()

        assertEquals(101.0, merged.close, 0.0)
        assertFalse(merged.isClosed)
    }

    @Test
    fun mergeKeepsClosedCandleWhenStaleOpenArrives() {
        val existing = listOf(candle(openTime = 1L, close = 100.0, isClosed = true))
        val incoming = listOf(candle(openTime = 1L, close = 999.0, isClosed = false))

        val merged = CandleMerger.merge(existing, incoming).single()

        assertEquals(100.0, merged.close, 0.0)
        assertTrue(merged.isClosed)
    }

    @Test
    fun mergeLetsClosedIncomingReplaceOpenCandle() {
        val existing = listOf(candle(openTime = 1L, close = 100.0, isClosed = false))
        val incoming = listOf(candle(openTime = 1L, close = 102.0, isClosed = true))

        val merged = CandleMerger.merge(existing, incoming).single()

        assertEquals(102.0, merged.close, 0.0)
        assertTrue(merged.isClosed)
    }

    @Test
    fun mergeDuplicateIncomingOpenCandlesUseLastValue() {
        val incoming = listOf(
            candle(openTime = 1L, close = 100.0, isClosed = false),
            candle(openTime = 1L, close = 101.0, isClosed = false),
            candle(openTime = 1L, close = 102.0, isClosed = false),
        )

        val merged = CandleMerger.merge(emptyList(), incoming).single()

        assertEquals(102.0, merged.close, 0.0)
        assertFalse(merged.isClosed)
    }

    @Test
    fun mergeDuplicateIncomingClosedCandleBlocksLaterOpen() {
        val existing = listOf(candle(openTime = 1L, close = 50.0, isClosed = true))
        val incoming = listOf(
            candle(openTime = 1L, close = 201.0, isClosed = false),
            candle(openTime = 1L, close = 202.0, isClosed = true),
            candle(openTime = 1L, close = 203.0, isClosed = false),
        )

        val merged = CandleMerger.merge(existing, incoming).single()

        assertEquals(202.0, merged.close, 0.0)
        assertTrue(merged.isClosed)
    }

    @Test
    fun mergeKeepsDifferentSymbolsAndIntervalsSeparate() {
        val existing = listOf(
            candle(openTime = 1L, symbol = "BTCUSDT", interval = Timeframe.M1, close = 1.0),
        )
        val incoming = listOf(
            candle(openTime = 1L, symbol = "ETHUSDT", interval = Timeframe.M1, close = 2.0),
            candle(openTime = 1L, symbol = "BTCUSDT", interval = Timeframe.M5, close = 3.0),
        )

        val merged = CandleMerger.merge(existing, incoming)

        assertEquals(3, merged.size)
        assertEquals(setOf(1.0, 2.0, 3.0), merged.map { it.close }.toSet())
    }

    @Test
    fun mergeDoesNotMutateInputLists() {
        val existing = mutableListOf(candle(openTime = 2L), candle(openTime = 1L))
        val incoming = mutableListOf(candle(openTime = 1L, close = 20.0))
        val existingBefore = existing.toList()
        val incomingBefore = incoming.toList()

        CandleMerger.merge(existing, incoming)

        assertEquals(existingBefore, existing)
        assertEquals(incomingBefore, incoming)
    }
}
