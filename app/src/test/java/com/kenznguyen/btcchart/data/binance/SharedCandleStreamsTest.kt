package com.kenznguyen.btcchart.data.binance

import com.kenznguyen.btcchart.data.CandleRepository
import com.kenznguyen.btcchart.data.CandleStreamEvent
import com.kenznguyen.btcchart.data.ConnectionState
import com.kenznguyen.btcchart.domain.Timeframe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class SharedCandleStreamsTest {
    @Test
    fun sameKeySharesOneUpstreamAndDifferentKeysDoNot() {
        val repo = CountingRepository { flow<Nothing> { delay(1_000) } }
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val shared = SharedCandleStreams(repo, scope)

        shared.observeCandles("BTCUSDT", Timeframe.M1, 500)
        shared.observeCandles("BTCUSDT", Timeframe.M1, 500)
        assertEquals(1, repo.calls.size)

        shared.observeCandles("BTCUSDT", Timeframe.M5, 500)
        shared.observeCandles("BTCUSDT", Timeframe.M1, 1_500)
        assertEquals(3, repo.calls.size)
        scope.cancel()
    }

    @Test
    fun cancellingOneSubscriberKeepsTheSharedUpstream() = runBlocking {
        val repo = CountingRepository {
            flow {
                while (true) {
                    emit(CandleStreamEvent.Connection(ConnectionState.LOADING))
                    delay(10)
                }
            }
        }
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val shared = SharedCandleStreams(repo, scope)

        shared.observeCandles("BTCUSDT", Timeframe.M1, 500).take(1).toList()
        shared.observeCandles("BTCUSDT", Timeframe.M1, 500).take(1).toList()

        assertEquals(1, repo.calls.size)
        scope.cancel()
    }

    @Test
    fun completedUpstreamIsReplacedOnTheNextSubscription() = runBlocking {
        val finished = kotlinx.coroutines.CompletableDeferred<Unit>()
        val repo = CountingRepository {
            flow {
                emit(CandleStreamEvent.Connection(ConnectionState.LOADING))
                finished.await() // normal completion, like a terminal REST failure
            }
        }
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val shared = SharedCandleStreams(repo, scope)

        val first = withTimeout(1_000) {
            shared.observeCandles("BTCUSDT", Timeframe.M1, 500).take(1).toList()
        }
        assertEquals(1, first.size)

        finished.complete(Unit)
        // Let the upstream completion reach the sharing coroutine.
        delay(50)

        val second = withTimeout(1_000) {
            shared.observeCandles("BTCUSDT", Timeframe.M1, 500).take(1).toList()
        }
        assertEquals(1, second.size)
        assertEquals(2, repo.calls.size)
        scope.cancel()
    }

    @Test
    fun flowCapturedBeforeCompletionStillReceivesDataAfterwards() = runBlocking {
        val finished = kotlinx.coroutines.CompletableDeferred<Unit>()
        val repo = CountingRepository {
            flow {
                emit(CandleStreamEvent.Connection(ConnectionState.LOADING))
                finished.await()
            }
        }
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val shared = SharedCandleStreams(repo, scope)

        val captured = shared.observeCandles("BTCUSDT", Timeframe.M1, 500)
        val first = withTimeout(1_000) { captured.take(1).toList() }
        assertEquals(1, first.size)

        finished.complete(Unit)
        delay(50)

        // A caller that grabbed the flow just before completion must not get a dead stream.
        val second = withTimeout(1_000) { captured.take(1).toList() }
        assertEquals(1, second.size)
        assertEquals(2, repo.calls.size)
        scope.cancel()
    }

    private class CountingRepository(
        private val upstream: () -> Flow<CandleStreamEvent>,
    ) : CandleRepository {
        val calls = mutableListOf<Call>()

        data class Call(val symbol: String, val interval: Timeframe, val historyLimit: Int)

        override fun observeCandles(
            symbol: String,
            interval: Timeframe,
            historyLimit: Int,
        ): Flow<CandleStreamEvent> {
            calls += Call(symbol, interval, historyLimit)
            return upstream()
        }
    }
}
