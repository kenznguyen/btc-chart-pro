package com.kenznguyen.btcchart.domain

data class CandleKey(
    val symbol: String,
    val interval: Timeframe,
    val openTime: Long,
)
