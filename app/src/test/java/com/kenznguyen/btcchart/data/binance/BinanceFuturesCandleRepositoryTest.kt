package com.kenznguyen.btcchart.data.binance

import com.kenznguyen.btcchart.data.CandleStreamEvent
import com.kenznguyen.btcchart.data.ConnectionState
import com.kenznguyen.btcchart.domain.BtcUsdt
import com.kenznguyen.btcchart.domain.Candle
import com.kenznguyen.btcchart.domain.Timeframe
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Safe sample values only. These are not market quotes and never enter production code.
 * All transport I/O is faked: no network, no org.json, no Android runtime in these tests.
 */
internal object Fixture {
    const val NOW = 1_700_000_120_000L
    const val OPEN_TIME = 1_700_000_000_000L

    fun row(
        openTime: Long = OPEN_TIME,
        closeTime: Long = openTime + 59_999,
        close: String = "105",
        volume: String = "12",
    ): List<Any?> = listOf(
        openTime, "100", "110", "90", close, volume, closeTime, "0", 1, "0", "0", "0",
    )

    fun ws(
        symbol: String = BtcUsdt.EXCHANGE_SYMBOL,
        interval: String = "1m",
        openTime: Long = OPEN_TIME,
        closeTime: Long = openTime + 59_999,
        close: String = "106",
        closed: Boolean = false,
    ): WsKlineDto = WsKlineDto(
        symbol = symbol,
        interval = interval,
        openTime = openTime,
        closeTime = closeTime,
        open = "100",
        high = "110",
        low = "90",
        close = close,
        volume = "13",
        isClosed = closed,
    )
}

internal data class FetchCall(
    val symbol: String,
    val interval: Timeframe,
    val limit: Int,
    val nowMs: Long,
)

internal class FakeCandleTransport : CandleTransport {
    val fetches = mutableListOf<FetchCall>()
    val sockets = mutableListOf<FakeSocket>()
    val history = mutableListOf<CandleFetchResult>()

    /** Extra behaviour run after the socket is opened. */
    var afterOpen: (FakeSocket) -> Unit = { }

    override suspend fun fetchKlines(
        symbol: String,
        interval: Timeframe,
        limit: Int,
        nowMs: Long,
    ): CandleFetchResult {
        fetches += FetchCall(symbol, interval, limit, nowMs)
        return if (history.isNotEmpty()) history.removeAt(0) else CandleFetchResult.Success(emptyList())
    }

    override fun openKlineStream(
        symbol: String,
        interval: Timeframe,
        listener: CandleTransport.StreamListener,
    ): CandleTransport.StreamHandle {
        val socket = FakeSocket(symbol, interval, listener)
        sockets += socket
        listener.onOpen()
        afterOpen(socket)
        return socket
    }

    inner class FakeSocket(
        val symbol: String,
        val interval: Timeframe,
        private val listener: CandleTransport.StreamListener,
    ) : CandleTransport.StreamHandle {
        var closeCount = 0

        fun emit(event: WsKlineDto) = listener.onKline(event)
        fun closeFromServer(code: Int = 1006, reason: String = "server closed") =
            listener.onClosed(code, reason)

        fun fail(message: String, retryable: Boolean = true) = listener.onFailure(message, retryable)

        override fun close() {
            closeCount++
        }
    }
}

class BinanceFuturesCandleRepositoryTest {

    private fun repository(transport: FakeCandleTransport) = BinanceFuturesCandleRepository(
        client = OkHttpClient(), // never performs a request: all I/O goes through the fake
        transport = transport,
        initialRetryDelayMs = 1L,
        maxRetryDelayMs = 2L,
        nowMs = { Fixture.NOW },
    )

    private fun snapshot(event: CandleStreamEvent): List<Candle> =
        (event as CandleStreamEvent.Candles).candles

    @Test
    fun initialRestHistoryThenWs() = runBlocking {
        val transport = FakeCandleTransport()
        transport.history += CandleFetchResult.Success(
            listOf(
                Fixture.row(openTime = Fixture.OPEN_TIME + 60_000),
                Fixture.row(close = "not-a-number"), // invalid row: skipped
                Fixture.row(),
            ),
        )
        val events = withTimeout(3_000) {
            repository(transport).observeCandles(BtcUsdt.EXCHANGE_SYMBOL, Timeframe.M1, 3)
                .take(3)
                .toList()
        }

        assertEquals(CandleStreamEvent.Connection(ConnectionState.LOADING), events[0])
        val candles = snapshot(events[1])
        assertEquals(listOf(Fixture.OPEN_TIME, Fixture.OPEN_TIME + 60_000), candles.map { it.openTime })
        assertTrue(candles.all { it.isClosed })
        assertEquals(CandleStreamEvent.Connection(ConnectionState.CONNECTED), events[2])
        assertEquals(
            FetchCall(BtcUsdt.EXCHANGE_SYMBOL, Timeframe.M1, 3, Fixture.NOW),
            transport.fetches.single(),
        )
        assertEquals(BtcUsdt.EXCHANGE_SYMBOL, transport.sockets.single().symbol)
        assertEquals("1m", transport.sockets.single().interval.exchangeInterval)
    }

    @Test
    fun currentCandleSnapshot() = runBlocking {
        val transport = FakeCandleTransport()
        transport.afterOpen = { it.emit(Fixture.ws(closed = false)) }
        val events = withTimeout(3_000) {
            repository(transport).observeCandles(BtcUsdt.EXCHANGE_SYMBOL, Timeframe.M1, 1)
                .take(4)
                .toList()
        }

        val update = snapshot(events[3]).single()
        assertFalse(update.isClosed)
        assertEquals("106.0", update.close.toString())
        assertEquals(Fixture.OPEN_TIME, update.openTime)
    }

    @Test
    fun liveOpenCandleWinsOverRestClosedCandle() = runBlocking {
        // Device clock skew can mark the current REST candle as closed; the exchange's
        // live event (x=false) is authoritative and must keep updating it.
        val transport = FakeCandleTransport()
        transport.history += CandleFetchResult.Success(listOf(Fixture.row(close = "105")))
        transport.afterOpen = { it.emit(Fixture.ws(close = "108")) }
        // LOADING, REST snapshot, CONNECTED, then the live snapshot.
        val events = withTimeout(3_000) {
            repository(transport).observeCandles(BtcUsdt.EXCHANGE_SYMBOL, Timeframe.M1, 1)
                .take(4)
                .toList()
        }

        val live = snapshot(events[3]).single()
        assertFalse(live.isClosed)
        assertEquals("108.0", live.close.toString())
    }

    @Test
    fun noDuplicateCandlesAcrossHistoryAndLive() = runBlocking {
        val transport = FakeCandleTransport()
        transport.history += CandleFetchResult.Success(
            listOf(Fixture.row(close = "104", closeTime = Fixture.NOW + 1)),
        )
        transport.afterOpen = {
            it.emit(Fixture.ws(close = "106"))
            it.emit(Fixture.ws(close = "107"))
        }
        val events = withTimeout(3_000) {
            repository(transport).observeCandles(BtcUsdt.EXCHANGE_SYMBOL, Timeframe.M1, 1)
                .take(5)
                .toList()
        }

        val finalSnapshot = snapshot(events.last())
        assertEquals(1, finalSnapshot.size)
        assertEquals("107.0", finalSnapshot.single().close.toString())
    }

    @Test
    fun candlesStayOrderedWithOutOfOrderUpdates() = runBlocking {
        val transport = FakeCandleTransport()
        transport.history += CandleFetchResult.Success(
            listOf(Fixture.row(openTime = Fixture.OPEN_TIME + 120_000), Fixture.row()),
        )
        transport.afterOpen = {
            it.emit(Fixture.ws(openTime = Fixture.OPEN_TIME - 60_000, close = "101"))
            it.emit(Fixture.ws(openTime = Fixture.OPEN_TIME + 60_000, close = "102"))
        }
        val events = withTimeout(3_000) {
            repository(transport).observeCandles(BtcUsdt.EXCHANGE_SYMBOL, Timeframe.M1, 2)
                .take(5)
                .toList()
        }

        assertEquals(
            listOf(
                Fixture.OPEN_TIME - 60_000,
                Fixture.OPEN_TIME,
                Fixture.OPEN_TIME + 60_000,
                Fixture.OPEN_TIME + 120_000,
            ),
            snapshot(events.last()).map { it.openTime },
        )
    }

    @Test
    fun staleCandlesRetainedOnNonRetryableError() = runBlocking {
        val transport = FakeCandleTransport()
        transport.history += CandleFetchResult.Success(listOf(Fixture.row()))
        transport.afterOpen = { it.fail("socket rejected", retryable = false) }
        val events = withTimeout(3_000) {
            repository(transport).observeCandles(BtcUsdt.EXCHANGE_SYMBOL, Timeframe.M1, 1)
                .take(5)
                .toList()
        }

        assertEquals(1, snapshot(events[1]).size)
        assertEquals(CandleStreamEvent.Error("socket rejected", false), events[3])
        assertEquals(CandleStreamEvent.Connection(ConnectionState.ERROR), events[4])
        assertFalse(events.any { it is CandleStreamEvent.Candles && it.candles.isEmpty() })
        assertEquals(1, transport.fetches.size)
        assertEquals(1, transport.sockets.size)
    }

    @Test
    fun reconnectSchedulesRetryAndRefetchesHistoryToFillGaps() = runBlocking {
        val transport = FakeCandleTransport()
        transport.history += CandleFetchResult.Success(listOf(Fixture.row()))
        transport.history += CandleFetchResult.Success(
            listOf(Fixture.row(), Fixture.row(openTime = Fixture.OPEN_TIME + 60_000)),
        )
        var opened = 0
        transport.afterOpen = { socket ->
            opened++
            if (opened == 1) socket.fail("network lost", retryable = true)
        }
        val events = withTimeout(3_000) {
            repository(transport).observeCandles(BtcUsdt.EXCHANGE_SYMBOL, Timeframe.M1, 1)
                .take(7)
                .toList()
        }

        assertEquals(CandleStreamEvent.Error("network lost", true), events[3])
        assertEquals(CandleStreamEvent.Connection(ConnectionState.RECONNECTING), events[4])
        assertEquals(1, snapshot(events[1]).size) // stale snapshot kept during reconnect
        assertEquals(2, snapshot(events[5]).size) // gap filled by REST re-fetch
        assertEquals(CandleStreamEvent.Connection(ConnectionState.CONNECTED), events[6])
        assertEquals(2, transport.fetches.size)
        assertEquals(2, transport.sockets.size)
        assertTrue(transport.sockets[0].closeCount > 0)
    }

    @Test
    fun cancellationClosesSocketAndDropsLateEvents() = runBlocking {
        val transport = FakeCandleTransport()
        val received = mutableListOf<CandleStreamEvent>()
        val events = withTimeout(3_000) {
            repository(transport).observeCandles(BtcUsdt.EXCHANGE_SYMBOL, Timeframe.M1, 1)
                .take(3)
                .toList()
        }
        received.addAll(events)
        val socket = transport.sockets.single()

        socket.emit(Fixture.ws(close = "999"))
        socket.closeFromServer()
        socket.fail("late failure")

        assertTrue(socket.closeCount > 0)
        assertEquals(3, received.size)
    }

    @Test
    fun oldIntervalEventsAfterCancellationAreIgnored() = runBlocking {
        val transport = FakeCandleTransport()
        val received = mutableListOf<CandleStreamEvent>()
        withTimeout(3_000) {
            repository(transport).observeCandles(BtcUsdt.EXCHANGE_SYMBOL, Timeframe.M1, 1)
                .take(3)
                .toList()
        }.also(received::addAll)
        val socket = transport.sockets.single()

        socket.emit(Fixture.ws(symbol = "ETHUSDT", interval = "1m"))
        socket.emit(Fixture.ws(interval = "4h"))
        socket.fail("late failure", retryable = true)

        assertEquals(listOf(ConnectionState.LOADING, ConnectionState.CONNECTED),
            received.filterIsInstance<CandleStreamEvent.Connection>().map { it.state })
        assertEquals(3, received.size)
        assertEquals(1, transport.fetches.size)
    }

    @Test
    fun emptyHistoryEmitsEmptyCandlesNotAConnectionState() = runBlocking {
        val transport = FakeCandleTransport()
        transport.history += CandleFetchResult.Success(emptyList())
        val events = withTimeout(3_000) {
            repository(transport).observeCandles(BtcUsdt.EXCHANGE_SYMBOL, Timeframe.M1, 1)
                .take(3)
                .toList()
        }

        assertTrue(snapshot(events[1]).isEmpty())
        assertEquals(CandleStreamEvent.Connection(ConnectionState.CONNECTED), events[2])
        assertFalse(events.any { it is CandleStreamEvent.Candles && it.candles.isNotEmpty() })
    }

    @Test
    fun foreignSymbolAndIntervalEventsNeverMixIntoTheStream() = runBlocking {
        val transport = FakeCandleTransport()
        transport.history += CandleFetchResult.Success(
            listOf(
                Fixture.row(),
                Fixture.row(openTime = Fixture.OPEN_TIME + 60_000).toMutableList().also { it[0] = "ETHUSDT" },
            ),
        )
        transport.afterOpen = {
            it.emit(Fixture.ws(interval = "4h"))
            it.emit(Fixture.ws(symbol = "ETHUSDT"))
            it.emit(Fixture.ws(close = "107")) // must be the next snapshot
        }
        val events = withTimeout(3_000) {
            repository(transport).observeCandles(BtcUsdt.EXCHANGE_SYMBOL, Timeframe.M1, 2)
                .take(4)
                .toList()
        }

        val candles = snapshot(events[1])
        assertEquals(1, candles.size)
        assertEquals(Timeframe.M1, candles.single().interval)
        assertEquals(BtcUsdt.EXCHANGE_SYMBOL, candles.single().symbol)
        // Foreign events are dropped, so the valid one is the only extra snapshot.
        assertEquals(2, events.count { it is CandleStreamEvent.Candles })
        assertEquals("107.0", snapshot(events[3]).single().close.toString())
    }

    @Test
    fun offlineWithoutStaleDataStillRetries() = runBlocking {
        val transport = FakeCandleTransport()
        transport.history += CandleFetchResult.Failure("no network", retryable = true)
        transport.history += CandleFetchResult.Success(listOf(Fixture.row()))
        val events = withTimeout(3_000) {
            repository(transport).observeCandles(BtcUsdt.EXCHANGE_SYMBOL, Timeframe.M1, 1)
                .take(5)
                .toList()
        }

        assertEquals(CandleStreamEvent.Error("no network", true), events[1])
        assertEquals(CandleStreamEvent.Connection(ConnectionState.OFFLINE), events[2])
        assertEquals(1, snapshot(events[3]).size)
        assertEquals(CandleStreamEvent.Connection(ConnectionState.CONNECTED), events[4])
        assertEquals(2, transport.fetches.size)
    }

    @Test
    fun nonRetryableHistoryFailureEndsStreamWithoutSocket() = runBlocking {
        val transport = FakeCandleTransport()
        transport.history += CandleFetchResult.Failure("invalid symbol", retryable = false)
        val events = withTimeout(3_000) {
            repository(transport).observeCandles(BtcUsdt.EXCHANGE_SYMBOL, Timeframe.M1, 1)
                .take(3)
                .toList()
        }

        assertEquals(CandleStreamEvent.Connection(ConnectionState.LOADING), events[0])
        assertEquals(CandleStreamEvent.Error("invalid symbol", false), events[1])
        assertEquals(CandleStreamEvent.Connection(ConnectionState.ERROR), events[2])
        assertEquals(1, transport.fetches.size)
        assertTrue(transport.sockets.isEmpty())
    }

    @Test
    fun malformedHistoryFailureIsNotReportedAsEmptyData() = runBlocking {
        val transport = FakeCandleTransport()
        transport.history += CandleFetchResult.Failure("Malformed history response", retryable = true)
        transport.history += CandleFetchResult.Success(listOf(Fixture.row()))
        val events = withTimeout(3_000) {
            repository(transport).observeCandles(BtcUsdt.EXCHANGE_SYMBOL, Timeframe.M1, 1)
                .take(5)
                .toList()
        }

        assertEquals(CandleStreamEvent.Error("Malformed history response", true), events[1])
        assertEquals(CandleStreamEvent.Connection(ConnectionState.OFFLINE), events[2])
        assertEquals(1, snapshot(events[3]).size)
        assertEquals(CandleStreamEvent.Connection(ConnectionState.CONNECTED), events[4])
        assertTrue(events.none { it is CandleStreamEvent.Candles && it.candles.isEmpty() })
    }

    @Test
    fun repeatedTransientFailuresEventuallyBecomeTerminal() = runBlocking {
        val transport = FakeCandleTransport()
        repeat(BinanceFuturesCandleRepository.DEFAULT_MAX_CONSECUTIVE_FAILURES) {
            transport.history += CandleFetchResult.Failure("still down", retryable = true)
        }
        val events = withTimeout(3_000) {
            repository(transport).observeCandles(BtcUsdt.EXCHANGE_SYMBOL, Timeframe.M1, 1)
                .take(BinanceFuturesCandleRepository.DEFAULT_MAX_CONSECUTIVE_FAILURES * 2 + 1)
                .toList()
        }

        val terminal = events.filterIsInstance<CandleStreamEvent.Error>().last()
        assertEquals("still down", terminal.message)
        assertFalse(terminal.retryable)
        assertEquals(
            CandleStreamEvent.Connection(ConnectionState.ERROR),
            events.last(),
        )
    }

    @Test
    fun historyIsCappedEvenWithASmallRestLimit() = runBlocking {
        val transport = FakeCandleTransport()
        val rows = (0 until 1_502).map { i ->
            Fixture.row(openTime = Fixture.OPEN_TIME + i * 60_000L)
        }
        transport.history += CandleFetchResult.Success(rows)
        val events = withTimeout(5_000) {
            repository(transport).observeCandles(BtcUsdt.EXCHANGE_SYMBOL, Timeframe.M1, 1)
                .take(2)
                .toList()
        }

        val candles = snapshot(events[1])
        assertEquals(BinanceFuturesCandleRepository.MAX_SNAPSHOT, candles.size)
        assertEquals(rows[2][0], candles.first().openTime)
    }

    @Test
    fun restRefetchDoesNotCloseTheLiveCandleAfterReconnect() = runBlocking {
        // The device clock is ahead, so REST marks the current candle as closed.
        val transport = FakeCandleTransport()
        transport.history += CandleFetchResult.Success(listOf(Fixture.row(close = "105")))
        transport.history += CandleFetchResult.Success(listOf(Fixture.row(close = "105")))
        var opened = 0
        transport.afterOpen = { socket ->
            opened++
            if (opened == 1) {
                socket.emit(Fixture.ws(close = "108")) // live candle: authoritative, still open
                socket.closeFromServer()               // forces a REST re-fetch
            }
        }
        // LOADING, REST, CONNECTED, live, Error, RECONNECTING, then CONNECTED again.
        // With the bug, the re-fetch emits an extra Candles snapshot that closes the live candle.
        val events = withTimeout(3_000) {
            repository(transport).observeCandles(BtcUsdt.EXCHANGE_SYMBOL, Timeframe.M1, 1)
                .take(7)
                .toList()
        }

        assertTrue(events[6] is CandleStreamEvent.Connection)
        assertEquals(2, events.count { it is CandleStreamEvent.Candles })
        val live = snapshot(events[3]).single()
        assertFalse(live.isClosed)
        assertEquals("108.0", live.close.toString())
    }
}
