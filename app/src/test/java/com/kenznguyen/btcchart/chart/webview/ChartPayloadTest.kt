package com.kenznguyen.btcchart.chart.webview

import com.kenznguyen.btcchart.chart.lwc.LwcCandle
import com.kenznguyen.btcchart.chart.webview.ChartEventMarker
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartPayloadTest {
    @Test
    fun serializesTimesCandlesLinesAndVisibility() {
        val candles = listOf(
            LwcCandle(1_000L, 10.0, 11.0, 9.0, 10.5, 100.0),
            LwcCandle(2_000L, 10.5, 12.0, 10.0, 10.0, 200.0),
        )
        val json = buildChartPayload(
            ChartPayloadData(
                candles = candles,
                bbUpper = listOf(Double.NaN, 11.0),
                bbMiddle = listOf(Double.NaN, 10.5),
                bbLower = listOf(Double.NaN, 10.0),
                adx = listOf(Double.NaN, 21.0),
                plusDi = listOf(Double.NaN, 30.0),
                minusDi = listOf(Double.NaN, 12.0),
                mfiBProduct = listOf(Double.NaN, 0.7),
                rsi = listOf(Double.NaN, 55.0),
                bbVisible = true,
                dmiVisible = false,
                mfiBVisible = true,
                rsiVisible = false,
                volumeVisible = false,
                lastClose = 11.0,
                adxThreshold = 25.0,
                dark = true,
            ),
        )

        assertTrue(json.contains("\"full\":true"))
        assertTrue(json.contains("\"dark\":true"))
        assertTrue(json.contains("\"adxThreshold\":25.0"))
        assertTrue(json.contains("\"times\":[1,2]"))
        assertTrue(json.contains("[10.0,11.0,9.0,10.5,0]"))
        assertTrue(json.contains("[10.5,12.0,10.0,10.0,1]"))
        assertTrue(json.contains("\"bbUpper\":[null,11.0]"))
        assertTrue(json.contains("\"adx\":[null,21.0]"))
        assertTrue(json.contains("\"plusDi\":[null,30.0]"))
        assertTrue(json.contains("\"minusDi\":[null,12.0]"))
        assertTrue(json.contains("\"mfiBProduct\":[null,0.7]"))
        assertTrue(json.contains("\"rsi\":[null,55.0]"))
        assertTrue(json.contains("\"visible\":{\"bb\":true,\"dmi\":false,\"mfib\":true,\"rsi\":false,\"volume\":false}"))
        assertTrue(json.contains("\"lastClose\":11.0"))
    }

    @Test
    fun serializesVolumesAverageAndFlagsForTail() {
        val candles = (1..3).map { LwcCandle(it * 1_000L, 10.0, 11.0, 9.0, 10.5, it * 100.0) }
        val json = buildChartPayload(
            ChartPayloadData(
                candles = candles,
                bbUpper = List(3) { 11.0 },
                bbMiddle = List(3) { 10.5 },
                bbLower = List(3) { 10.0 },
                adx = List(3) { 20.0 },
                plusDi = List(3) { 10.0 },
                minusDi = List(3) { 5.0 },
                mfiBProduct = List(3) { 0.5 },
                bbVisible = true,
                dmiVisible = true,
                mfiBVisible = true,
                lastClose = 10.5,
                volumes = listOf(100.0, 200.0, 300.0),
                volumeAverage = listOf(Double.NaN, 150.0, 200.0),
                volumeFlags = listOf(0, 1, 2),
                full = false,
                tailStart = 2,
            ),
        )

        assertTrue(json.contains("\"volumes\":[300.0]"))
        assertTrue(json.contains("\"volumeAvg\":[200.0]"))
        assertTrue(json.contains("\"volumeFlags\":[2]"))
    }

    @Test
    fun serializesStrategyEventMarkers() {
        val json = buildChartPayload(
            ChartPayloadData(
                candles = listOf(LwcCandle(1_000L, 10.0, 11.0, 9.0, 10.5, 100.0)),
                bbUpper = listOf(11.0), bbMiddle = listOf(10.5), bbLower = listOf(10.0),
                adx = listOf(21.0), plusDi = listOf(30.0), minusDi = listOf(12.0),
                mfiBProduct = listOf(0.7), bbVisible = true, dmiVisible = true, mfiBVisible = true,
                lastClose = 10.5,
                events = listOf(
                    ChartEventMarker(1L, "LONG", "#20C997", "belowBar", "g1"),
                    ChartEventMarker(2L, "E-SL", "#FF647C", "aboveBar"),
                ),
            ),
        )
        assertTrue(json.contains("\"events\":[[1,\"LONG\",\"#20C997\",\"belowBar\",\"g1\"],[2,\"E-SL\",\"#FF647C\",\"aboveBar\",\"\"]]"))
    }

    @Test
    fun serializesFocusMode() {
        val json = buildChartPayload(
            ChartPayloadData(
                candles = listOf(LwcCandle(1_000L, 10.0, 11.0, 9.0, 10.5, 100.0)),
                bbUpper = listOf(11.0), bbMiddle = listOf(10.5), bbLower = listOf(10.0),
                adx = listOf(21.0), plusDi = listOf(30.0), minusDi = listOf(12.0),
                mfiBProduct = listOf(0.7), bbVisible = true, dmiVisible = true, mfiBVisible = true,
                lastClose = 10.5, focus = "mfib",
            ),
        )
        assertTrue(json.contains("\"focus\":\"mfib\""))
    }

    @Test
    fun tailPayloadSendsOnlyTheTail() {
        val candles = (1..3).map { LwcCandle(it * 1_000L, 10.0, 11.0, 9.0, 10.5, 100.0) }
        val json = payload(candles, full = false, tailStart = 2)

        assertTrue(json.contains("\"full\":false"))
        assertTrue(json.contains("\"times\":[1,2,3]"))
        assertTrue(json.contains("\"candles\":[[10.0,11.0,9.0,10.5,0]]"))
        assertTrue(json.contains("\"bbUpper\":[2.0]"))
        assertTrue(json.contains("\"adx\":[2.0]"))
        assertTrue(json.contains("\"mfiBProduct\":[2.0]"))
        assertTrue(json.contains("\"rsi\":[2.0]"))
    }

    private fun payload(
        candles: List<LwcCandle>,
        full: Boolean = true,
        tailStart: Int = 0,
    ): String =
        buildChartPayload(
            ChartPayloadData(
                candles = candles,
                bbUpper = candles.indices.map { it.toDouble() },
                bbMiddle = candles.indices.map { it.toDouble() },
                bbLower = candles.indices.map { it.toDouble() },
                adx = candles.indices.map { it.toDouble() },
                plusDi = candles.indices.map { it.toDouble() },
                minusDi = candles.indices.map { it.toDouble() },
                mfiBProduct = candles.indices.map { it.toDouble() },
                rsi = candles.indices.map { it.toDouble() },
                bbVisible = true,
                dmiVisible = true,
                mfiBVisible = true,
                lastClose = null,
                full = full,
                tailStart = tailStart,
            ),
        )
}
