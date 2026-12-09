package com.kenznguyen.btcchart.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kenznguyen.btcchart.data.CandleRepository
import com.kenznguyen.btcchart.data.CandleStreamEvent
import com.kenznguyen.btcchart.data.ConnectionState
import com.kenznguyen.btcchart.domain.BtcUsdt
import com.kenznguyen.btcchart.domain.Candle
import com.kenznguyen.btcchart.domain.Timeframe
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Owns the immutable chart state. Networking stays in the repository; the chart adapter
 * (`LwcChart`) renders candle snapshots. No chart-library types live in app state.
 *
 * The dispatcher is injectable only so JVM tests can drive collection synchronously with
 * `Dispatchers.Unconfined` without a `kotlinx-coroutines-test` dependency; production uses IO.
 */
class ChartViewModel(
    private val repository: CandleRepository,
    private val collectionDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ChartUiState())
    val uiState: StateFlow<ChartUiState> = _uiState.asStateFlow()

    private var collectionJob: Job? = null
    private var paused = false

    /**
     * Invalidation token for in-flight collectors. `@Volatile` so a callback already running on
     * [collectionDispatcher] observes a `generation` bump from a serialized state transition.
     */
    @Volatile
    private var generation: Long = 0L

    /** Token of the last collection that delivered a snapshot; stale sockets must not flip state. */
    private var snapshotToken: Long = Long.MIN_VALUE

    init {
        startCollection()
    }

    @Synchronized
    fun onTimeframeSelected(timeframe: Timeframe) {
        if (timeframe == _uiState.value.selectedTimeframe) return
        generation++
        _uiState.update { current ->
            if (timeframe == current.selectedTimeframe) current
            else ChartUiState(
                selectedTimeframe = timeframe,
                loading = false,
                refreshing = true,
                connectionState = ConnectionState.LOADING,
            )
        }
        startCollection()
    }

    @Synchronized
    fun retry() {
        generation++
        _uiState.update { state ->
            state.copy(
                loading = false,
                refreshing = true,
                error = null,
                connectionState = ConnectionState.LOADING,
            )
        }
        startCollection()
    }

    @Synchronized
    fun onPause() {
        paused = true
        generation++
        collectionJob?.cancel()
        collectionJob = null
        _uiState.update { state ->
            val reconnecting =
                state.connectionState == ConnectionState.CONNECTED ||
                    state.connectionState == ConnectionState.LOADING
            state.copy(
                connectionState = if (reconnecting) ConnectionState.RECONNECTING else state.connectionState,
                refreshing = false,
            )
        }
    }

    @Synchronized
    fun onResume() {
        if (!paused) return
        paused = false
        retry()
    }

    @Synchronized
    override fun onCleared() {
        generation++
        collectionJob?.cancel()
        collectionJob = null
        super.onCleared()
    }

    private fun startCollection() {
        collectionJob?.cancel()
        val token = generation
        val timeframe = _uiState.value.selectedTimeframe
        collectionJob = viewModelScope.launch(collectionDispatcher) {
            repository.observeCandles(
                BtcUsdt.EXCHANGE_SYMBOL,
                timeframe,
                BtcUsdt.historyLimit,
            ).collect { event -> applyEvent(event, token, timeframe) }
        }
    }

    /**
     * Single serialized state-transition path. The fast check below is not authoritative: every
     * branch re-checks the token and the timeframe inside the atomic [MutableStateFlow.update],
     * so a callback that was already running when a newer selection/pause invalidated it cannot
     * overwrite the newer state. `internal` only so the concurrency test can drive stale events.
     */
    @Synchronized
    internal fun applyEvent(event: CandleStreamEvent, token: Long, timeframe: Timeframe) {
        if (token != generation || timeframe != _uiState.value.selectedTimeframe) return
        when (event) {
            is CandleStreamEvent.Candles -> {
                _uiState.update { state ->
                    if (token != generation || state.selectedTimeframe != timeframe) {
                        state
                    } else {
                        val next = event.candles.forSelection(state.selectedTimeframe)
                        // Non-empty candles that all belong to another interval are a late event.
                        val foreign = event.candles.isNotEmpty() && next.isEmpty()
                        // An empty snapshot carries no interval, so it only counts on the very
                        // first load; after a switch/resume real data must prove the stream.
                        if (!foreign && (event.candles.isNotEmpty() || !state.refreshing)) {
                            snapshotToken = token
                        }
                        state.copy(
                            candles = next,
                            // A shared stream does not replay CONNECTED, so data after a resume
                            // proves the connection is alive.
                            connectionState = if (
                                !foreign && event.candles.isNotEmpty() && state.refreshing &&
                                state.connectionState == ConnectionState.LOADING
                            ) ConnectionState.CONNECTED else state.connectionState,
                            loading = false,
                            refreshing = false,
                            error = if (
                                state.connectionState == ConnectionState.CONNECTED ||
                                state.connectionState == ConnectionState.LOADING
                            ) null else state.error,
                            lastUpdateAt = if (next.isEmpty()) {
                                state.lastUpdateAt
                            } else {
                                System.currentTimeMillis()
                            },
                        )
                    }
                }
            }

            is CandleStreamEvent.Connection -> {
                _uiState.update { state ->
                    if (token != generation || state.selectedTimeframe != timeframe) {
                        state
                    } else {
                        when {
                            event.state != ConnectionState.CONNECTED ->
                                state.copy(connectionState = event.state)

                            // Socket event from a previous interval: no snapshot yet for this one.
                            state.candles.isEmpty() && snapshotToken != token -> state

                            else ->
                                state.copy(
                                    connectionState = ConnectionState.CONNECTED,
                                    loading = false,
                                    refreshing = false,
                                    error = null,
                                )
                        }
                    }
                }
            }

            is CandleStreamEvent.Error -> {
                _uiState.update { state ->
                    if (token != generation || state.selectedTimeframe != timeframe) {
                        state
                    } else {
                        val connection = when {
                            !event.retryable -> ConnectionState.ERROR
                            state.candles.isEmpty() -> ConnectionState.OFFLINE
                            else -> ConnectionState.RECONNECTING
                        }
                        state.copy(
                            error = event.message,
                            connectionState = connection,
                            loading = false,
                            refreshing = false,
                        )
                    }
                }
            }
        }
    }

    private fun List<Candle>.forSelection(timeframe: Timeframe): List<Candle> =
        filter { it.symbol == BtcUsdt.EXCHANGE_SYMBOL && it.interval == timeframe }
}
