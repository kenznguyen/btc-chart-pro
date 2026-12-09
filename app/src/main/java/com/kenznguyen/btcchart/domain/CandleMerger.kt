package com.kenznguyen.btcchart.domain

object CandleMerger {
    fun merge(existing: List<Candle>, incoming: List<Candle>): List<Candle> =
        (existing + incoming)
            .groupBy { CandleKey(it.symbol, it.interval, it.openTime) }
            .values
            .map { candles -> candles.reduce(::mergeCandle) }
            .sortedWith(
                compareBy<Candle> { it.openTime }
                    .thenBy { it.symbol }
                    .thenBy { it.interval.name },
            )

    private fun mergeCandle(old: Candle, new: Candle): Candle =
        if (old.isClosed && !new.isClosed) old else new
}
