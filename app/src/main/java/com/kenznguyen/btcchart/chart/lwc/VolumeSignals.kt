package com.kenznguyen.btcchart.chart.lwc

import kotlin.math.abs
import kotlin.math.sqrt

internal data class VolumeSeriesData(
    val volumes: List<Double>,
    val average: List<Double>,
    val flags: List<Int>,
)

internal fun volumeSma(values: List<Double>, length: Int = 20): List<Double> =
    values.indices.map { i ->
        if (length <= 0 || i < length - 1) Double.NaN
        else values.subList(i - length + 1, i + 1).average()
    }

internal fun volumeStdDev(values: List<Double>, length: Int = 20): List<Double> =
    values.indices.map { i ->
        if (length <= 0 || i < length - 1) Double.NaN
        else {
            val window = values.subList(i - length + 1, i + 1)
            val mean = window.average()
            sqrt(window.sumOf { (it - mean) * (it - mean) } / length)
        }
    }

internal fun volumeAtr(candles: List<LwcCandle>, length: Int = 14): List<Double> {
    val ranges = candles.indices.map { i ->
        val c = candles[i]
        val previousClose = if (i > 0) candles[i - 1].close else c.close
        maxOf(c.high - c.low, abs(c.high - previousClose), abs(c.low - previousClose))
    }
    if (length <= 0 || ranges.size < length) return List(ranges.size) { Double.NaN }
    val out = MutableList(ranges.size) { Double.NaN }
    var previous = ranges.take(length).average()
    out[length - 1] = previous
    for (i in length until ranges.size) {
        previous = (previous * (length - 1) + ranges[i]) / length
        out[i] = previous
    }
    return out
}

internal fun volumeSignalCodes(
    volumes: List<Double>,
    averages: List<Double>,
    deviations: List<Double>,
    atr: List<Double>,
    bodies: List<Double>,
): List<Int> = volumes.indices.map { i ->
    val average = averages.getOrNull(i) ?: Double.NaN
    val deviation = deviations.getOrNull(i) ?: Double.NaN
    val range = atr.getOrNull(i) ?: Double.NaN
    when {
        !average.isFinite() || !deviation.isFinite() || !range.isFinite() -> 0
        volumes[i] > average + 2.5 * deviation && bodies[i] < 0.3 * range -> 3
        volumes[i] > average + 2.5 * deviation -> 2
        volumes[i] > average + 1.5 * deviation -> 1
        else -> 0
    }
}

internal fun volumeSeriesData(candles: List<LwcCandle>): VolumeSeriesData {
    val volumes = candles.map { it.volume }
    val average = volumeSma(volumes)
    val deviation = volumeStdDev(volumes)
    val atr = volumeAtr(candles)
    val bodies = candles.map { abs(it.close - it.open) }
    return VolumeSeriesData(volumes, average, volumeSignalCodes(volumes, average, deviation, atr, bodies))
}
