package com.kenznguyen.btcchart.notification

import com.kenznguyen.btcchart.data.CandleRepository
import com.kenznguyen.btcchart.data.CandleStreamEvent
import com.kenznguyen.btcchart.data.ConnectionState
import com.kenznguyen.btcchart.domain.Timeframe
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

/** The restart loop is pure coroutine logic; no Android runtime is needed to test it. */
class StrategyAlertServiceTest {
    @Test
    fun completedStreamRestartsAfterDelayWithoutWaitingForAnotherStream() = runBlocking {
        var starts = 0
        val delays = mutableListOf<Long>()
        val repo = object : CandleRepository {
            override fun observeCandles(
                symbol: String,
                interval: Timeframe,
                historyLimit: Int,
            ): Flow<CandleStreamEvent> = flow {
                starts++
                if (starts <= 2) {
                    emit(CandleStreamEvent.Connection(ConnectionState.LOADING))
                } else {
                    awaitCancellation()
                }
            }
        }

        val job = launch {
            superviseStream(Timeframe.M15, repo, {}, {}, 1_234L) {
                delays += it
                if (delays.size == 2) awaitCancellation()
            }
        }
        withTimeout(2_000) {
            while (starts < 2 || delays.size < 2) delay(10)
        }
        job.cancel()

        assertEquals(2, starts)
        assertEquals(listOf(1_234L, 1_234L), delays)
    }
}
