package com.kenznguyen.btcchart.data.binance

import com.kenznguyen.btcchart.domain.Timeframe
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class KlineCacheTest {
    @Test
    fun freshCacheIsServedWithoutNetwork() = runBlocking {
        val dir = Files.createTempDirectory("kline-cache").toFile()
        val fetchedAt = 1_700_000_000_000L
        val rows = JSONArray()
            .put(JSONArray().put(1_000L).put("1").put("2").put("0.5").put("1.5").put("10").put(1_999L))
            .put(JSONArray().put(2_000L).put("1.5").put("2.5").put("1").put("2").put("20").put(2_999L))
        File(dir, "klines_BTCUSDT_15m.json").writeText(
            JSONObject().put("fetchedAt", fetchedAt).put("rows", rows).toString(),
        )
        val transport = OkHttpCandleTransport(OkHttpClient(), dir)

        val result = transport.fetchKlines("BTCUSDT", Timeframe.M15, 2, fetchedAt + 1_000L)

        assertTrue(result is CandleFetchResult.Success)
        assertEquals(2, (result as CandleFetchResult.Success).rows.size)
        assertEquals("1.5", result.rows[0][4].toString())
    }

    @Test fun cacheWriteReplacesOldFileAndLeavesNoTemp() = runBlocking {
        val dir = Files.createTempDirectory("kline-cache-write").toFile()
        val fetchedAt = 1_700_000_000_000L
        val target = File(dir, "klines_BTCUSDT_15m.json").apply { writeText("old") }
        val rows = listOf(listOf<Any?>(1_000L, "1", "2", "0.5", "1.5", "10", 1_999L))

        writeCacheFile(target, rows, fetchedAt)

        assertFalse(File(dir, target.name + ".tmp").exists())
        val transport = OkHttpCandleTransport(OkHttpClient(), dir)
        val result = transport.fetchKlines("BTCUSDT", Timeframe.M15, 1, fetchedAt + 1_000L)
        assertTrue(result is CandleFetchResult.Success)
        assertEquals(1, (result as CandleFetchResult.Success).rows.size)
    }
}
