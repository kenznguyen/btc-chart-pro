package com.kenznguyen.btcchart.ui

import com.kenznguyen.btcchart.data.CandleStreamEvent
import com.kenznguyen.btcchart.data.ConnectionState
import com.kenznguyen.btcchart.data.FakeCandleRepository
import com.kenznguyen.btcchart.domain.BtcUsdt
import com.kenznguyen.btcchart.domain.Candle
import com.kenznguyen.btcchart.domain.Timeframe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-state ViewModel tests. No network, no Android runtime, no Vico model mutation:
 * a fake repository emits deterministic events and the collection dispatcher is unconfined,
 * so emissions are applied synchronously in the emitting thread.
 *
 * Sample values are synthetic test inputs, never production market data.
 */
class ChartViewModelTest {

    private val repository = FakeCandleRepository()

    private fun viewModel(): ChartViewModel =
        ChartViewModel(repository, collectionDispatcher = Dispatchers.Unconfined)

    private fun candle(
        openTime: Long = 1_700_000_000_000L,
        interval: Timeframe = Timeframe.M1,
        symbol: String = BtcUsdt.EXCHANGE_SYMBOL,
        close: Double = 100.0,
        isClosed: Boolean = false,
    ): Candle = Candle(
        symbol = symbol,
        interval = interval,
        openTime = openTime,
        closeTime = openTime + 59_999L,
        open = 99.0,
        high = 101.0,
        low = 98.0,
        close = close,
        volume = 10.0,
        isClosed = isClosed,
    )

    @Test
    fun snapshotDuringReconnectKeepsErrorMessage() = runBlocking {
        val vm = viewModel()
        repository.emit(CandleStreamEvent.Candles(listOf(candle())))
        repository.emit(CandleStreamEvent.Error("lost", retryable = true))
        assertEquals("lost", vm.uiState.value.error)

        repository.emit(CandleStreamEvent.Candles(listOf(candle(close = 101.0))))

        assertEquals("lost", vm.uiState.value.error)
        assertEquals(ConnectionState.RECONNECTING, vm.uiState.value.connectionState)
    }

    @Test
    fun initialStateIsLoadingWithExactDefaults() {
        val vm = viewModel()
        val state = vm.uiState.value

        assertEquals(BtcUsdt.DISPLAY_SYMBOL, state.symbolDisplay)
        assertEquals(BtcUsdt.EXCHANGE_SYMBOL, state.symbolExchange)
        assertTrue(state.candles.isEmpty())
        assertEquals(Timeframe.M1, state.selectedTimeframe)
        assertTrue(state.loading)
        assertFalse(state.refreshing)
        assertEquals(ConnectionState.LOADING, state.connectionState)
        assertNull(state.error)
        assertNull(state.lastUpdateAt)
    }

    @Test
    fun resumeWithoutPauseDoesNotRestartCollection() {
        val vm = viewModel()
        val before = repository.calls.size

        vm.onResume()

        assertEquals(before, repository.calls.size)
        assertEquals(ConnectionState.LOADING, vm.uiState.value.connectionState)
    }

    @Test
    fun observeUsesExchangeSymbolAndHistoryLimit() {
        viewModel()

        assertEquals(1, repository.calls.size)
        assertEquals(
            FakeCandleRepository.Call(BtcUsdt.EXCHANGE_SYMBOL, Timeframe.M1, BtcUsdt.historyLimit),
            repository.calls.first(),
        )
    }

    @Test
    fun successUpdatesCandlesConnectedAndLastUpdateAt() {
        val vm = viewModel()
        val first = candle(close = 100.0)
        val second = candle(openTime = first.openTime + 60_000L, close = 101.0)
        val before = System.currentTimeMillis()

        // Task 4 emits already-sorted stable snapshots; Task 5 only filters them.
        repository.emit(CandleStreamEvent.Candles(listOf(first, second)))
        repository.emit(CandleStreamEvent.Connection(ConnectionState.CONNECTED))

        val state = vm.uiState.value
        assertEquals(listOf(first, second), state.candles)
        assertEquals(ConnectionState.CONNECTED, state.connectionState)
        assertFalse(state.loading)
        assertFalse(state.refreshing)
        assertNull(state.error)
        assertNotNull(state.lastUpdateAt)
        assertTrue(state.lastUpdateAt!! in before..System.currentTimeMillis())
    }

    @Test
    fun emptyHistoryStillReportsConnectedAndClearsError() {
        val vm = viewModel()

        repository.emit(CandleStreamEvent.Error("offline", retryable = true))
        repository.emit(CandleStreamEvent.Candles(emptyList()))
        repository.emit(CandleStreamEvent.Connection(ConnectionState.CONNECTED))

        val state = vm.uiState.value
        assertTrue(state.candles.isEmpty())
        assertNull(state.lastUpdateAt)
        assertFalse(state.loading)
        assertEquals(ConnectionState.CONNECTED, state.connectionState)
        assertNull(state.error)
    }

    @Test
    fun errorRetainsStaleCandlesAndSetsError() {
        val vm = viewModel()
        val stale = candle(close = 100.0)
        repository.emit(CandleStreamEvent.Candles(listOf(stale)))
        repository.emit(CandleStreamEvent.Connection(ConnectionState.CONNECTED))
        val lastUpdateAt = vm.uiState.value.lastUpdateAt

        repository.emit(CandleStreamEvent.Error("fatal", retryable = false))

        val state = vm.uiState.value
        assertEquals(listOf(stale), state.candles)
        assertEquals("fatal", state.error)
        assertEquals(ConnectionState.ERROR, state.connectionState)
        assertEquals(lastUpdateAt, state.lastUpdateAt)
    }

    @Test
    fun retryableErrorWithStaleCandlesIsReconnectingAndWithNoneIsOffline() {
        val vm = viewModel()
        val stale = candle()
        repository.emit(CandleStreamEvent.Candles(listOf(stale)))
        repository.emit(CandleStreamEvent.Connection(ConnectionState.CONNECTED))

        repository.emit(CandleStreamEvent.Error("network down", retryable = true))
        assertEquals(ConnectionState.RECONNECTING, vm.uiState.value.connectionState)
        assertEquals("network down", vm.uiState.value.error)

        vm.onTimeframeSelected(Timeframe.H1)
        repository.emit(CandleStreamEvent.Error("no history", retryable = true))
        assertEquals(ConnectionState.OFFLINE, vm.uiState.value.connectionState)
    }

    @Test
    fun connectionOnlyEventDoesNotOverwriteErrorOrLastUpdate() {
        val vm = viewModel()
        repository.emit(CandleStreamEvent.Candles(listOf(candle())))
        repository.emit(CandleStreamEvent.Error("lost", retryable = true))
        val error = vm.uiState.value.error
        val lastUpdateAt = vm.uiState.value.lastUpdateAt

        repository.emit(CandleStreamEvent.Connection(ConnectionState.RECONNECTING))

        assertEquals(error, vm.uiState.value.error)
        assertEquals(lastUpdateAt, vm.uiState.value.lastUpdateAt)
        assertEquals(ConnectionState.RECONNECTING, vm.uiState.value.connectionState)
    }

    @Test
    fun retryResetsErrorAndRecollectsKeepingStaleCandles() {
        val vm = viewModel()
        val stale = candle()
        repository.emit(CandleStreamEvent.Candles(listOf(stale)))
        repository.emit(CandleStreamEvent.Error("fatal", retryable = false))
        val callsBefore = repository.calls.size

        vm.retry()

        assertEquals(callsBefore + 1, repository.calls.size)
        val state = vm.uiState.value
        assertEquals(listOf(stale), state.candles)
        assertNull(state.error)
        assertTrue(state.refreshing)
        assertFalse(state.loading)

        val fresh = candle(openTime = stale.openTime + 60_000L, close = 102.0)
        repository.emit(CandleStreamEvent.Candles(listOf(fresh)))
        assertEquals(listOf(fresh), vm.uiState.value.candles)
    }

    @Test
    fun pauseCancelsCollectorAndStopsApplyingEvents() {
        val vm = viewModel()
        val stale = candle()
        repository.emit(CandleStreamEvent.Candles(listOf(stale)))
        repository.emit(CandleStreamEvent.Connection(ConnectionState.CONNECTED))

        vm.onPause()

        assertEquals(ConnectionState.RECONNECTING, vm.uiState.value.connectionState)
        assertEquals(listOf(stale), vm.uiState.value.candles)
        repository.emit(CandleStreamEvent.Candles(listOf(candle(close = 999.0))))
        repository.emit(CandleStreamEvent.Connection(ConnectionState.CONNECTED))
        assertEquals(listOf(stale), vm.uiState.value.candles)
        assertEquals(ConnectionState.RECONNECTING, vm.uiState.value.connectionState)
    }

    @Test
    fun resumeRecollectsAndAppliesNewEvents() {
        val vm = viewModel()
        repository.emit(CandleStreamEvent.Connection(ConnectionState.CONNECTED))
        vm.onPause()
        val callsBefore = repository.calls.size

        vm.onResume()

        assertEquals(callsBefore + 1, repository.calls.size)
        assertTrue(vm.uiState.value.refreshing)
        val fresh = candle(close = 150.0)
        repository.emit(CandleStreamEvent.Candles(listOf(fresh)))
        assertEquals(listOf(fresh), vm.uiState.value.candles)
    }

    @Test
    fun timeframeSwitchCancelsClearsAndSelectsNewInterval() {
        val vm = viewModel()
        repository.emit(CandleStreamEvent.Candles(listOf(candle())))
        repository.emit(CandleStreamEvent.Error("old", retryable = true))
        val callsBefore = repository.calls.size

        vm.onTimeframeSelected(Timeframe.H4)

        val state = vm.uiState.value
        assertEquals(Timeframe.H4, state.selectedTimeframe)
        assertTrue(state.candles.isEmpty())
        assertNull(state.error)
        assertNull(state.lastUpdateAt)
        assertEquals(ConnectionState.LOADING, state.connectionState)
        assertTrue(state.refreshing)
        assertFalse(state.loading)
        assertEquals(callsBefore + 1, repository.calls.size)
        assertEquals(
            FakeCandleRepository.Call(BtcUsdt.EXCHANGE_SYMBOL, Timeframe.H4, BtcUsdt.historyLimit),
            repository.calls.last(),
        )

        val h4 = candle(interval = Timeframe.H4, close = 200.0)
        repository.emit(CandleStreamEvent.Candles(listOf(h4)))
        assertEquals(listOf(h4), vm.uiState.value.candles)
    }

    @Test
    fun lateOldIntervalEventsAreIgnoredAfterSwitch() {
        val vm = viewModel()
        repository.emit(CandleStreamEvent.Candles(listOf(candle())))
        vm.onTimeframeSelected(Timeframe.H4)

        repository.emit(CandleStreamEvent.Candles(listOf(candle(close = 999.0))))
        repository.emit(CandleStreamEvent.Connection(ConnectionState.CONNECTED))

        assertTrue(vm.uiState.value.candles.isEmpty())
        // A socket event from the old interval must not mark the new one connected.
        assertEquals(ConnectionState.LOADING, vm.uiState.value.connectionState)
    }

    @Test
    fun emptySnapshotFromOldIntervalDoesNotMarkTheNewOneConnected() {
        val vm = viewModel()
        repository.emit(CandleStreamEvent.Candles(listOf(candle())))
        vm.onTimeframeSelected(Timeframe.H4)

        repository.emit(CandleStreamEvent.Candles(emptyList()))
        repository.emit(CandleStreamEvent.Connection(ConnectionState.CONNECTED))

        assertTrue(vm.uiState.value.candles.isEmpty())
        assertEquals(ConnectionState.LOADING, vm.uiState.value.connectionState)
    }

    @Test
    fun resumeWithSharedStreamRecoversConnectedFromData() {
        val vm = viewModel()
        repository.emit(CandleStreamEvent.Candles(listOf(candle())))
        repository.emit(CandleStreamEvent.Connection(ConnectionState.CONNECTED))
        vm.onPause()
        vm.onResume()

        // The shared stream does not replay CONNECTED; incoming data must restore it.
        repository.emit(CandleStreamEvent.Candles(listOf(candle(close = 101.0))))

        val state = vm.uiState.value
        assertEquals(ConnectionState.CONNECTED, state.connectionState)
        assertEquals(101.0, state.candles.single().close, 0.0)
    }

    @Test
    fun repeatedSameTimeframeIsNoOp() {
        val vm = viewModel()
        repository.emit(CandleStreamEvent.Candles(listOf(candle())))
        val callsBefore = repository.calls.size
        val stateBefore = vm.uiState.value

        vm.onTimeframeSelected(Timeframe.M1)

        assertEquals(callsBefore, repository.calls.size)
        assertSame(stateBefore, vm.uiState.value)
    }

    @Test
    fun noStaleResultOverwritesNewerSelection() {
        val vm = viewModel()
        vm.onTimeframeSelected(Timeframe.H4)
        vm.onTimeframeSelected(Timeframe.D1)

        repository.emit(CandleStreamEvent.Candles(listOf(candle(interval = Timeframe.H4))))
        assertTrue(vm.uiState.value.candles.isEmpty())
        repository.emit(CandleStreamEvent.Candles(listOf(candle(interval = Timeframe.D1))))
        assertEquals(
            listOf(candle(interval = Timeframe.D1)),
            vm.uiState.value.candles,
        )
        assertEquals(Timeframe.D1, vm.uiState.value.selectedTimeframe)
    }

    @Test
    fun staleEventsCannotOverwriteNewerTimeframeOrClearedStateUnderConcurrency() = runBlocking {
        val vm = viewModel()
        repository.emit(CandleStreamEvent.Candles(listOf(candle(interval = Timeframe.M1))))
        vm.onTimeframeSelected(Timeframe.H4)
        val cleared = vm.uiState.value
        assertEquals(Timeframe.H4, cleared.selectedTimeframe)
        assertTrue(cleared.candles.isEmpty())

        // Real concurrent callbacks from an already-started collector: token 0 / M1 is stale
        // after the H4 switch cleared the state. Every event type must be a no-op.
        val stale = candle(interval = Timeframe.M1, close = 999.0)
        val staleCallbacks = (1..32).map {
            async(Dispatchers.Default) {
                vm.applyEvent(
                    CandleStreamEvent.Candles(listOf(stale)),
                    token = 0L,
                    timeframe = Timeframe.M1,
                )
                vm.applyEvent(
                    CandleStreamEvent.Connection(ConnectionState.CONNECTED),
                    token = 0L,
                    timeframe = Timeframe.M1,
                )
                vm.applyEvent(
                    CandleStreamEvent.Error("stale", retryable = true),
                    token = 0L,
                    timeframe = Timeframe.M1,
                )
            }
        }

        // Also race a stale callback against a newer state transition.
        val newerSelection = async(Dispatchers.Default) { vm.onTimeframeSelected(Timeframe.D1) }
        staleCallbacks.forEach { it.await() }
        newerSelection.await()

        val state = vm.uiState.value
        assertEquals(Timeframe.D1, state.selectedTimeframe)
        assertTrue(state.candles.isEmpty())
        assertNull(state.error)
        assertNull(state.lastUpdateAt)
        assertEquals(ConnectionState.LOADING, state.connectionState)
        assertEquals(cleared.copy(selectedTimeframe = Timeframe.D1), state)
    }

    @Test
    fun foreignCandleEventsAreFilteredBySymbolAndTimeframe() {
        val vm = viewModel()
        repository.emit(
            CandleStreamEvent.Candles(
                listOf(
                    candle(),
                    candle(interval = Timeframe.H4),
                    candle(symbol = "ETHUSDT"),
                ),
            ),
        )
        assertEquals(listOf(candle()), vm.uiState.value.candles)
    }
}
