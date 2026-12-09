package com.kenznguyen.btcchart.domain

data class Candle(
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
)
