package com.kenznguyen.btcchart.data.binance

import com.kenznguyen.btcchart.data.CandleRepository
import com.kenznguyen.btcchart.data.CandleStreamEvent
import com.kenznguyen.btcchart.domain.Timeframe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.shareIn
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * One upstream connection per symbol/interval/limit. Subscribers share it instead of each
 * opening its own REST request and WebSocket. Every event carries a full snapshot, so a late
 * subscriber catches up on the next tick.
 */
internal class SharedCandleStreams(
    private val repository: CandleRepository,
    private val scope: CoroutineScope,
) : CandleRepository {
    private class StreamEntry {
        @Volatile var completed = false
        lateinit var flow: Flow<CandleStreamEvent>
    }

    private val streams = mutableMapOf<String, StreamEntry>()

    override fun observeCandles(
        symbol: String,
        interval: Timeframe,
        historyLimit: Int,
    ): Flow<CandleStreamEvent> {
        val key = "$symbol|${interval.exchangeInterval}|$historyLimit"
        val entry = synchronized(streams) {
            streams.getOrPut(key) {
                val holder = StreamEntry()
                holder.flow = repository.observeCandles(symbol, interval, historyLimit)
                    .onCompletion { cause ->
                        // Cancellation (no subscribers left) is not a completion and keeps the entry.
                        if (cause == null) {
                            synchronized(streams) {
                                holder.completed = true
                                if (streams[key] === holder) streams.remove(key)
                            }
                        }
                    }
                    .buffer(64, BufferOverflow.DROP_OLDEST)
                    .shareIn(
                        scope = scope,
                        started = SharingStarted.WhileSubscribed(5_000),
                        replay = 0,
                    )
                holder
            }
        }
        // A caller can grab this flow just before the upstream completes. Checking at collect
        // time guarantees it gets a fresh stream instead of an already closed SharedFlow.
        return flow {
            if (entry.completed) emitAll(observeCandles(symbol, interval, historyLimit))
            else emitAll(entry.flow)
        }
    }
}

/** Process-wide instance used by the chart and the alert service. */
internal object AppCandleStreams : CandleRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val delegate: SharedCandleStreams by lazy {
        SharedCandleStreams(
            repository = BinanceFuturesCandleRepository(
                // OkHttp disables read timeouts for WebSocket readers; ping keeps silent
                // half-open sockets detectable so a dead connection surfaces as onFailure.
                OkHttpClient.Builder().pingInterval(20, TimeUnit.SECONDS).build(),
            ),
            scope = scope,
        )
    }

    override fun observeCandles(
        symbol: String,
        interval: Timeframe,
        historyLimit: Int,
    ): Flow<CandleStreamEvent> = delegate.observeCandles(symbol, interval, historyLimit)
}
