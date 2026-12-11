package com.kenznguyen.btcchart.data.binance

import com.kenznguyen.btcchart.data.CandleRepository
import com.kenznguyen.btcchart.data.CandleStreamEvent
import com.kenznguyen.btcchart.data.ConnectionState
import com.kenznguyen.btcchart.domain.Candle
import com.kenznguyen.btcchart.domain.CandleMerger
import com.kenznguyen.btcchart.domain.Timeframe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** Result of one REST history request. Failures are values, never thrown at the collector. */
internal sealed interface CandleFetchResult {
    data class Success(val rows: List<List<Any?>>) : CandleFetchResult
    data class Failure(
        val message: String,
        val retryable: Boolean,
        /** Server requested wait (HTTP Retry-After), 0 when absent. */
        val retryAfterMs: Long = 0L,
    ) : CandleFetchResult
}

/**
 * Minimal testability seam. The only implementation performs real OkHttp I/O; unit tests
 * inject a deterministic fake. No production data ever comes from a fake.
 */
internal interface CandleTransport {
    suspend fun fetchKlines(
        symbol: String,
        interval: Timeframe,
        limit: Int,
        nowMs: Long,
    ): CandleFetchResult

    fun openKlineStream(
        symbol: String,
        interval: Timeframe,
        listener: StreamListener,
    ): StreamHandle

    interface StreamListener {
        fun onOpen()
        fun onKline(event: WsKlineDto)
        fun onClosed(code: Int, reason: String)
        fun onFailure(message: String, retryable: Boolean)
    }

    interface StreamHandle {
        fun close()
    }
}

private sealed interface SocketSignal {
    val generation: Long

    data class Opened(override val generation: Long) : SocketSignal
    data class Kline(override val generation: Long, val event: WsKlineDto) : SocketSignal
    data class Closed(override val generation: Long, val code: Int, val reason: String) : SocketSignal
    data class Failed(
        override val generation: Long,
        val message: String,
        val retryable: Boolean,
    ) : SocketSignal
}

/**
 * Binance USDⓈ-M Futures public klines: REST history first, then the lowercase
 * `<symbol>@kline_<interval>` market stream. Retries are bounded by a capped exponential
 * backoff chosen by this app (Binance docs require backing off on 429 but do not publish
 * a fixed retry schedule); each retry re-fetches history to fill gaps.
 */
internal class BinanceFuturesCandleRepository(
    client: OkHttpClient,
    private val transport: CandleTransport = OkHttpCandleTransport(client),
    private val initialRetryDelayMs: Long = DEFAULT_INITIAL_RETRY_DELAY_MS,
    private val maxRetryDelayMs: Long = DEFAULT_MAX_RETRY_DELAY_MS,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val maxConsecutiveFailures: Int = DEFAULT_MAX_CONSECUTIVE_FAILURES,
) : CandleRepository {

    override fun observeCandles(
        symbol: String,
        interval: Timeframe,
        historyLimit: Int,
    ): Flow<CandleStreamEvent> = callbackFlow {
        val signals = Channel<SocketSignal>(64, BufferOverflow.DROP_OLDEST)
        val snapshotLimit = maxOf(historyLimit, MAX_SNAPSHOT)
        var socket: CandleTransport.StreamHandle? = null
        var closed = false
        var snapshot: List<Candle> = emptyList()
        var hasSnapshot = false
        var attempt = 0
        var consecutiveFailures = 0
        var generation = 0L

        fun connectionState(retryable: Boolean): ConnectionState = when {
            !retryable -> ConnectionState.ERROR
            snapshot.isEmpty() -> ConnectionState.OFFLINE
            else -> ConnectionState.RECONNECTING
        }

        fun reportFailure(message: String, retryable: Boolean) {
            trySend(CandleStreamEvent.Error(message, retryable))
            trySend(CandleStreamEvent.Connection(connectionState(retryable)))
        }

        fun publishSnapshot(next: List<Candle>) {
            val capped = if (next.size > snapshotLimit) next.takeLast(snapshotLimit) else next
            val changed = !hasSnapshot || capped != snapshot
            snapshot = capped
            hasSnapshot = true
            if (changed) trySend(CandleStreamEvent.Candles(capped))
        }

        fun applyLiveCandle(candle: Candle) {
            // The exchange's live event is authoritative: drop a REST row wrongly marked
            // closed (device clock skew) so the current candle keeps updating.
            val previous = if (candle.isClosed) {
                snapshot
            } else {
                snapshot.filterNot {
                    it.isClosed && it.symbol == candle.symbol &&
                        it.interval == candle.interval && it.openTime == candle.openTime
                }
            }
            publishSnapshot(CandleMerger.merge(previous, listOf(candle)))
        }

        fun listenerFor(gen: Long) = object : CandleTransport.StreamListener {
            override fun onOpen() {
                signals.trySend(SocketSignal.Opened(gen))
            }

            override fun onKline(event: WsKlineDto) {
                signals.trySend(SocketSignal.Kline(gen, event))
            }

            override fun onClosed(code: Int, reason: String) {
                signals.trySend(SocketSignal.Closed(gen, code, reason))
            }

            override fun onFailure(message: String, retryable: Boolean) {
                signals.trySend(SocketSignal.Failed(gen, message, retryable))
            }
        }

        fun backoff(): Long {
            var value = initialRetryDelayMs.coerceAtLeast(1L)
            repeat(attempt.coerceAtLeast(0)) {
                if (value >= maxRetryDelayMs / 2) return maxRetryDelayMs.coerceAtLeast(1L)
                value *= 2
            }
            return minOf(value, maxRetryDelayMs.coerceAtLeast(1L))
        }

        suspend fun runLoop() {
            try {
                trySend(CandleStreamEvent.Connection(ConnectionState.LOADING))
                while (isActive) {
                    try {
                        when (val result = transport.fetchKlines(symbol, interval, historyLimit, nowMs())) {
                            is CandleFetchResult.Failure -> {
                                consecutiveFailures++
                                val terminal = !result.retryable ||
                                    consecutiveFailures >= maxConsecutiveFailures
                                reportFailure(result.message, retryable = !terminal)
                                if (terminal) return
                                delay(maxOf(backoff(), result.retryAfterMs))
                                attempt++
                                continue
                            }

                            is CandleFetchResult.Success -> {
                                val now = nowMs()
                                // The exchange's live event is authoritative: a REST re-fetch
                                // must not close a candle we are still updating from WebSocket.
                                val openTimes = snapshot.filter { !it.isClosed }.map { it.openTime }.toSet()
                                val rows = result.rows.mapNotNull { row ->
                                    BinanceKlineMapper.fromRestKline(symbol, interval, row, now)
                                }.filterNot { it.isClosed && it.openTime in openTimes }
                                publishSnapshot(CandleMerger.merge(snapshot, rows))
                            }
                        }

                        val gen = ++generation
                        val handle = transport.openKlineStream(symbol, interval, listenerFor(gen))
                        // Publish the handle before any suspension so cleanup can always close it.
                        socket = handle
                        try {
                            if (closed || !isActive) return
                            while (isActive) {
                                val signal = signals.receive()
                                if (signal.generation != gen) continue // late event from an old socket
                                when (signal) {
                                    is SocketSignal.Opened -> {
                                        // A socket that opens and instantly closes must still count as a failure.
                                        trySend(CandleStreamEvent.Connection(ConnectionState.CONNECTED))
                                    }

                                    is SocketSignal.Kline -> {
                                        val candle = BinanceKlineMapper.fromWebSocketKline(
                                            signal.event,
                                            symbol,
                                            interval,
                                        ) ?: continue // malformed/foreign event: keep last valid candles
                                        applyLiveCandle(candle)
                                        attempt = 0
                                        consecutiveFailures = 0
                                    }

                                    is SocketSignal.Closed -> {
                                        consecutiveFailures++
                                        val terminal = consecutiveFailures >= maxConsecutiveFailures
                                        reportFailure("WebSocket closed (${signal.code})", retryable = !terminal)
                                        handle.close()
                                        socket = null
                                        if (terminal) return
                                        delay(backoff())
                                        attempt++
                                        break
                                    }

                                    is SocketSignal.Failed -> {
                                        consecutiveFailures++
                                        val terminal = !signal.retryable ||
                                            consecutiveFailures >= maxConsecutiveFailures
                                        reportFailure(signal.message, retryable = !terminal)
                                        handle.close()
                                        socket = null
                                        if (terminal) return
                                        delay(backoff())
                                        attempt++
                                        break
                                    }
                                }
                            }
                        } finally {
                            // Every exit path closes the socket, including cancellation mid-loop.
                            handle.close()
                            if (socket === handle) socket = null
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (unexpected: Throwable) {
                        consecutiveFailures++
                        val terminal = consecutiveFailures >= maxConsecutiveFailures
                        reportFailure(
                            unexpected.message ?: "Candle stream failed",
                            retryable = !terminal,
                        )
                        if (terminal) return
                        delay(backoff())
                        attempt++
                    }
                }
            } catch (cancelled: CancellationException) {
                // Collector cancellation is normal; awaitClose/finally owns cleanup.
            }
        }

        val loop = launch { runLoop() }
        try {
            awaitClose {
                closed = true
                loop.cancel()
                socket?.close()
                socket = null
                signals.close()
            }
        } finally {
            closed = true
            loop.cancel()
            socket?.close()
            socket = null
            signals.close()
        }
    }

    internal companion object {
        const val DEFAULT_INITIAL_RETRY_DELAY_MS = 1_000L
        const val DEFAULT_MAX_RETRY_DELAY_MS = 30_000L
        const val DEFAULT_MAX_CONSECUTIVE_FAILURES = 5
        /** Keep history bounded even when callers pass a small REST limit. */
        const val MAX_SNAPSHOT = 1_500
    }
}

internal fun writeCacheFile(file: File, rows: List<List<Any?>>, nowMs: Long) {
    file.parentFile?.mkdirs()
    val temp = File(file.parentFile, file.name + ".tmp")
    val array = JSONArray()
    rows.forEach { row -> array.put(JSONArray(row)) }
    temp.writeText(JSONObject().put("fetchedAt", nowMs).put("rows", array).toString())
    if (!temp.renameTo(file)) {
        temp.copyTo(file, overwrite = true)
        temp.delete()
    }
}

/** Official USDⓈ-M REST/WSP endpoints; JSON stays isolated in [BinanceJson]. */
internal class OkHttpCandleTransport(
    private val client: OkHttpClient,
    private val cacheDir: File? = null,
) : CandleTransport {

    override suspend fun fetchKlines(
        symbol: String,
        interval: Timeframe,
        limit: Int,
        nowMs: Long,
    ): CandleFetchResult {
        readCache(symbol, interval, limit, nowMs, CACHE_FRESH_MS)?.let { cached ->
            return CandleFetchResult.Success(cached)
        }
        val rows = mutableListOf<List<Any?>>()
        var endTime = nowMs
        var remaining = limit
        while (remaining > 0) {
            val pageLimit = minOf(remaining, MAX_PAGE_LIMIT)
            when (val result = fetchPage(symbol, interval, pageLimit, endTime, nowMs)) {
                is CandleFetchResult.Failure -> {
                    val cached = readCache(symbol, interval, limit, nowMs, CACHE_FALLBACK_MS)
                    return if (cached != null) CandleFetchResult.Success(cached) else result
                }
                is CandleFetchResult.Success -> {
                    if (result.rows.isEmpty()) break
                    rows.addAll(result.rows)
                    remaining -= result.rows.size
                    if (result.rows.size < pageLimit) break
                    val oldestOpen = result.rows.first().firstOrNull().toString().toLongOrNull()
                        ?: break
                    endTime = oldestOpen - 1
                }
            }
        }
        writeCache(symbol, interval, rows, nowMs)
        return CandleFetchResult.Success(rows)
    }

    private fun cacheFile(symbol: String, interval: Timeframe): File? =
        cacheDir?.let { File(it, "klines_${symbol}_${interval.exchangeInterval}.json") }

    private fun readCache(
        symbol: String,
        interval: Timeframe,
        limit: Int,
        nowMs: Long,
        maxAgeMs: Long,
    ): List<List<Any?>>? = try {
        val file = cacheFile(symbol, interval) ?: return null
        if (!file.exists()) {
            null
        } else {
            val root = JSONObject(file.readText())
            val fetchedAt = root.optLong("fetchedAt", 0L)
            if (fetchedAt <= 0L || nowMs - fetchedAt > maxAgeMs) {
                null
            } else {
                val rowsArray = root.optJSONArray("rows") ?: return null
                BinanceJson.restKlines(rowsArray.toString())?.takeLast(limit)
            }
        }
    } catch (_: Exception) {
        null
    }

    private fun writeCache(symbol: String, interval: Timeframe, rows: List<List<Any?>>, nowMs: Long) {
        try {
            val file = cacheFile(symbol, interval) ?: return
            writeCacheFile(file, rows, nowMs)
        } catch (_: Exception) {
        }
    }

    private suspend fun fetchPage(
        symbol: String,
        interval: Timeframe,
        limit: Int,
        endTime: Long,
        nowMs: Long,
    ): CandleFetchResult = suspendCancellableCoroutine { continuation ->
        val url = HttpUrl.Builder()
            .scheme("https")
            .host("fapi.binance.com")
            .addPathSegment("fapi")
            .addPathSegment("v1")
            .addPathSegment("klines")
            .addQueryParameter("symbol", symbol)
            .addQueryParameter("interval", interval.exchangeInterval)
            .addQueryParameter("limit", limit.toString())
            .addQueryParameter("endTime", endTime.toString())
            .build()
        val call = client.newCall(Request.Builder().url(url).build())
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWith(
                    Result.success(
                        CandleFetchResult.Failure(
                            e.message ?: "REST request failed",
                            isRetryableIo(e),
                        ),
                    ),
                )
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    if (!it.isSuccessful) {
                        val retryAfter = retryAfterMs(it.header("Retry-After"), nowMs)
                        continuation.resumeWith(
                            Result.success(
                                CandleFetchResult.Failure(
                                    "HTTP ${it.code}",
                                    retryable = it.code == 429 || it.code >= 500,
                                    retryAfterMs = retryAfter,
                                ),
                            ),
                        )
                        return
                    }
                    val result = try {
                        val body = it.body?.string()
                        if (body == null) {
                            CandleFetchResult.Failure("Empty history response", retryable = true)
                        } else {
                            val rows = BinanceJson.restKlines(body)
                            if (rows == null) {
                                CandleFetchResult.Failure("Malformed history response", retryable = true)
                            } else {
                                CandleFetchResult.Success(rows)
                            }
                        }
                    } catch (e: IOException) {
                        CandleFetchResult.Failure(
                            e.message ?: "History response read failed",
                            retryable = true,
                        )
                    }
                    continuation.resumeWith(Result.success(result))
                }
            }
        })
        continuation.invokeOnCancellation { call.cancel() }
    }

    override fun openKlineStream(
        symbol: String,
        interval: Timeframe,
        listener: CandleTransport.StreamListener,
    ): CandleTransport.StreamHandle {
        val stream = "${symbol.lowercase()}@kline_${interval.exchangeInterval}"
        val request = Request.Builder()
            .url("wss://fstream.binance.com/market/ws/$stream")
            .build()
        val webSocket: WebSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) = listener.onOpen()

            override fun onMessage(webSocket: WebSocket, text: String) {
                val event = BinanceJson.webSocketKline(text) ?: return
                listener.onKline(event)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) =
                listener.onClosed(code, reason)

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
                listener.onFailure(t.message ?: "WebSocket failure", isRetryable(t))
        })
        return object : CandleTransport.StreamHandle {
            override fun close() {
                webSocket.cancel()
            }
        }
    }

    companion object {
        private const val MAX_PAGE_LIMIT = 1500
        private const val CACHE_FRESH_MS = 300_000L
        private const val CACHE_FALLBACK_MS = 24L * 60 * 60 * 1000
    }
}
