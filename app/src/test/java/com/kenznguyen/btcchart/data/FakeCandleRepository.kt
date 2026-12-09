package com.kenznguyen.btcchart.data

import com.kenznguyen.btcchart.domain.Timeframe
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Test-only [CandleRepository]. Records calls and emits scripted events. No network. */
class FakeCandleRepository : CandleRepository {
    data class Call(val symbol: String, val interval: Timeframe, val historyLimit: Int)

    private val _events = MutableSharedFlow<CandleStreamEvent>(extraBufferCapacity = 128)

    val events: Flow<CandleStreamEvent> = _events.asSharedFlow()
    val calls = mutableListOf<Call>()

    override fun observeCandles(
        symbol: String,
        interval: Timeframe,
        historyLimit: Int,
    ): Flow<CandleStreamEvent> {
        calls += Call(symbol, interval, historyLimit)
        return events
    }

    fun emit(event: CandleStreamEvent) {
        _events.tryEmit(event)
    }
}
