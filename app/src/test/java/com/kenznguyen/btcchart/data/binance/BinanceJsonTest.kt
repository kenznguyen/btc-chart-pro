package com.kenznguyen.btcchart.data.binance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BinanceJsonTest {
    @Test
    fun restKlinesKeepsNumbersAndNulls() {
        val rows = BinanceJson.restKlines(
            """[[1700000000000,"100","110","90","105","12",1700000059999,"0",1,"0","0","0"]]""",
        )!!
        assertEquals(1, rows.size)
        assertEquals(1_700_000_000_000L, rows.single()[0])
        assertEquals("100", rows.single()[1])
        assertEquals(1, rows.single()[8])
    }

    @Test
    fun restKlinesHandlesEmptyArrayAndBadJson() {
        assertEquals(emptyList<List<Any?>>(), BinanceJson.restKlines("[]"))
        assertNull(BinanceJson.restKlines("not json"))
    }

    @Test
    fun webSocketKlineMapsEventAndKline() {
        val dto = BinanceJson.webSocketKline(
            """
            {"e":"kline","E":1700000012000,"s":"BTCUSDT",
             "k":{"s":"BTCUSDT","i":"1m","t":1700000000000,"T":1700000059999,
                  "o":"100","h":"110","l":"90","c":"105","v":"12","x":false}}
            """.trimIndent(),
        )!!
        assertEquals("BTCUSDT", dto.symbol)
        assertEquals("1m", dto.interval)
        assertEquals(1_700_000_000_000L, dto.openTime)
        assertEquals(false, dto.isClosed)
    }

    @Test
    fun webSocketKlineRejectsMissingKline() {
        assertNull(BinanceJson.webSocketKline("""{"e":"kline"}"""))
        assertNull(BinanceJson.webSocketKline("bad"))
    }
}
