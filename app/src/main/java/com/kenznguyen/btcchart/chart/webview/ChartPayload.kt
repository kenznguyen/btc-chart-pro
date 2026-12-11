package com.kenznguyen.btcchart.chart.webview

import com.kenznguyen.btcchart.chart.lwc.LwcCandle

/** One StrategyEvent mapped onto a candle on the current chart timeframe. */
internal data class ChartEventMarker(
    val time: Long,
    val text: String,
    val color: String,
    val position: String,
    val groupKey: String = ""
)

/** Everything the WebView needs for one update, kept independent of the chart library API. */
internal data class ChartPayloadData(
    val candles: List<LwcCandle>,
    val bbUpper: List<Double>,
    val bbMiddle: List<Double>,
    val bbLower: List<Double>,
    val adx: List<Double>,
    val plusDi: List<Double>,
    val minusDi: List<Double>,
    val mfiBProduct: List<Double>,
    val rsi: List<Double> = emptyList(),
    val bbVisible: Boolean,
    val dmiVisible: Boolean,
    val mfiBVisible: Boolean,
    val rsiVisible: Boolean = true,
    val volumeVisible: Boolean = true,
    val lastClose: Double?,
    val events: List<ChartEventMarker> = emptyList(),
    val volumes: List<Double> = emptyList(),
    val volumeAverage: List<Double> = emptyList(),
    val volumeFlags: List<Int> = emptyList(),
    val focus: String = "",
    val adxThreshold: Double = 20.0,
    val dark: Boolean = false,
    /** False sends only [tailStart]..last for the price/indicator series; JS then updates in place. */
    val full: Boolean = true,
    val tailStart: Int = 0,
)

private fun StringBuilder.numbers(values: List<Number>, from: Int = 0) {
    for (i in from until values.size) {
        if (i > from) append(',')
        append(values[i].toString())
    }
}

private fun StringBuilder.doubles(values: List<Double>, from: Int = 0) {
    append('[')
    for (i in from until values.size) {
        if (i > from) append(',')
        if (values[i].isFinite()) append(values[i].toString()) else append("null")
    }
    append(']')
}

/** Builds the JSON passed to `App.update(...)`; NaN becomes null so JS can emit whitespace data. */
internal fun buildChartPayload(data: ChartPayloadData): String = buildString {
    val from = if (data.full) 0 else data.tailStart.coerceIn(0, data.candles.size)
    append("{\"full\":").append(data.full)
    append(",\"dark\":").append(data.dark)
    append(",\"focus\":\"").append(data.focus.replace("\\", "\\\\").replace("\"", "\\\"")).append("\"")
    append(",\"adxThreshold\":").append(data.adxThreshold)
    append(",\"times\":[")
    data.candles.forEachIndexed { i, candle ->
        if (i > 0) append(',')
        append(candle.time / 1_000L)
    }
    append("],\"candles\":[")
    data.candles.forEachIndexed { i, candle ->
        if (i < from) return@forEachIndexed
        if (i > from) append(',')
        append('[')
        append(candle.open).append(',').append(candle.high).append(',')
        append(candle.low).append(',').append(candle.close)
        append(',')
        append(if (candle.close >= candle.open) 0 else 1)
        append(']')
    }
    append("],\"volumes\":[")
    numbers(data.volumes, from)
    append("],\"volumeAvg\":")
    doubles(data.volumeAverage, from)
    append(",\"volumeFlags\":[")
    data.volumeFlags.forEachIndexed { i, flag ->
        if (i < from) return@forEachIndexed
        if (i > from) append(',')
        append(flag)
    }
    append("],\"lines\":{")
    append("\"bbUpper\":"); doubles(data.bbUpper, from)
    append(",\"bbMiddle\":"); doubles(data.bbMiddle, from)
    append(",\"bbLower\":"); doubles(data.bbLower, from)
    append(",\"adx\":"); doubles(data.adx, from)
    append(",\"plusDi\":"); doubles(data.plusDi, from)
    append(",\"minusDi\":"); doubles(data.minusDi, from)
    append(",\"mfiBProduct\":"); doubles(data.mfiBProduct, from)
    append(",\"rsi\":"); doubles(data.rsi, from)
    append("},\"visible\":{")
    append("\"bb\":").append(data.bbVisible)
    append(",\"dmi\":").append(data.dmiVisible)
    append(",\"mfib\":").append(data.mfiBVisible)
    append(",\"rsi\":").append(data.rsiVisible)
    append(",\"volume\":").append(data.volumeVisible)
    append("},\"events\":[")
    data.events.forEachIndexed { i, event ->
        if (i > 0) append(',')
        append('[').append(event.time).append(",\"")
        append(event.text.replace("\\", "\\\\").replace("\"", "\\\""))
        append("\",\"").append(event.color).append("\",\"").append(event.position).append("\",\"")
        append(event.groupKey.replace("\\", "\\\\").replace("\"", "\\\""))
        append("\"]")
    }
    append("],\"lastClose\":")
    if (data.lastClose != null && data.lastClose.isFinite()) {
        append(data.lastClose.toString())
    } else {
        append("null")
    }
    append('}')
}
