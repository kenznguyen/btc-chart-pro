package com.kenznguyen.btcchart.notification

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.kenznguyen.btcchart.data.CandleRepository
import com.kenznguyen.btcchart.data.CandleStreamEvent
import com.kenznguyen.btcchart.data.ConnectionState
import com.kenznguyen.btcchart.data.binance.AppCandleStreams
import com.kenznguyen.btcchart.data.binance.fetchFundingRates
import okhttp3.OkHttpClient
import com.kenznguyen.btcchart.domain.BtcUsdt
import com.kenznguyen.btcchart.domain.Candle
import com.kenznguyen.btcchart.domain.Timeframe
import com.kenznguyen.btcchart.strategy.StrategyEngine
import com.kenznguyen.btcchart.strategy.StrategyEvent
import com.kenznguyen.btcchart.strategy.StrategyState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.LinkedHashSet
import java.util.Locale
import java.util.TreeMap

/**
 * Keeps one stream alive on its own. A flow that completes must be restarted after a delay
 * without waiting for another stream to finish. The injected delay keeps this testable on the JVM.
 */
internal suspend fun superviseStream(
    interval: Timeframe,
    repository: CandleRepository,
    onEvent: (CandleStreamEvent) -> Unit,
    onEnd: () -> Unit,
    retryDelayMs: Long = 15_000L,
    delayFn: suspend (Long) -> Unit = { delay(it) },
) {
    while (true) {
        repository.observeCandles(BtcUsdt.EXCHANGE_SYMBOL, interval, BtcUsdt.historyLimit)
            .collect { onEvent(it) }
        onEnd()
        delayFn(retryDelayMs)
    }
}

internal fun latestClosedOpenTime(candles: TreeMap<Long, Candle>): Long? =
    candles.descendingMap().values.firstOrNull { it.isClosed }?.openTime

/**
 * Keeps the Binance M15/H1 streams alive in the background and feeds every newly closed M15
 * candle to [StrategyEngine]. Emitted events become notifications; the service never places
 * orders. State and the notification dedupe set survive process restarts in SharedPreferences.
 */
class StrategyAlertService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val engine = StrategyEngine()
    private val lock = Any()
    private val m15 = TreeMap<Long, Candle>()
    private val h1 = TreeMap<Long, Candle>()
    private var job: Job? = null
    private var lastEvaluatedM15 = 0L
    @Volatile private var latestPrice: Double? = null
    @Volatile private var stale = false
    @Volatile private var lastState = StrategyState()
    private var muteUntil = 0L
    private var lastMonitorAt = 0L
    private val fundingClient = OkHttpClient()
    @Volatile private var fundingRates: Map<Long, Double> = emptyMap()

    private val prefs by lazy { StrategyPrefs(SharedPreferenceStore(this.getSharedPreferences("strategy_state_v1", Context.MODE_PRIVATE))) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        StrategyAlertNotifier.createChannels(this)
        muteUntil = loadMuteUntil(this)
        lastState = StrategyState.fromJson(prefs.loadState())
        latestPrice = prefs.loadLastPrice()?.toDoubleOrNull()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(
            this,
            StrategyAlertNotifier.MONITOR_ID,
            StrategyAlertNotifier.monitorNotification(
                this,
                latestPrice,
                summary(),
                stale,
                System.currentTimeMillis() < muteUntil,
            ),
            type,
        )
        if (intent?.action == ACTION_MUTE_1H) {
            muteUntil = System.currentTimeMillis() + MUTE_DURATION_MS
            saveMuteUntil(this, muteUntil)
            updateMonitor(force = true)
            return START_STICKY
        }
        if (job == null) job = monitor()
        return START_STICKY
    }

    private fun monitor(): Job = scope.launch {
        try {
            val now = System.currentTimeMillis()
            fundingRates = fetchFundingRates(
                fundingClient, BtcUsdt.EXCHANGE_SYMBOL, now - 31L * 24 * 60 * 60 * 1000, now,
            )
        } catch (_: Exception) {
            fundingRates = emptyMap()
        }
        while (isActive) {
            try {
                coroutineScope {
                    launch { collectStream(Timeframe.M15) }
                    launch { collectStream(Timeframe.H1) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                stale = true
                updateMonitor(force = true)
            }
            // Both collectors can return normally when a stream terminates (for example a
            // terminal REST failure). Without a wait here the service restarts them forever.
            delay(RETRY_DELAY_MS)
        }
    }

    private suspend fun collectStream(interval: Timeframe) {
        superviseStream(
            interval = interval,
            repository = AppCandleStreams,
            onEvent = { event -> handleStreamEvent(interval, event) },
            onEnd = {
                stale = true
                updateMonitor(force = true)
            },
            retryDelayMs = RETRY_DELAY_MS,
        )
    }

    private fun handleStreamEvent(interval: Timeframe, event: CandleStreamEvent) {
        when (event) {
            is CandleStreamEvent.Candles -> {
                synchronized(lock) {
                    val cache = if (interval == Timeframe.M15) m15 else h1
                    event.candles.forEach { cache[it.openTime] = it }
                    while (cache.size > BtcUsdt.historyLimit) cache.pollFirstEntry()
                    if (interval == Timeframe.M15) {
                        event.candles.lastOrNull()?.close?.let { latestPrice = it }
                    }
                }
                stale = false
                if (interval == Timeframe.M15) evaluate()
                updateMonitor()
            }
            is CandleStreamEvent.Connection -> {
                stale = event.state != ConnectionState.CONNECTED
                updateMonitor(force = true)
            }
            is CandleStreamEvent.Error -> {
                stale = true
                updateMonitor(force = true)
            }
        }
    }

    /** Runs the strategy over every newly closed M15 candle, exactly once per candle. */
    private fun evaluate() {
        val newestClosed = synchronized(lock) { latestClosedOpenTime(m15) } ?: return
        if (newestClosed <= lastEvaluatedM15) return
        val (m15List, h1List) = synchronized(lock) { m15.values.toList() to h1.values.toList() }
        val closed = m15List.filter { it.isClosed }
        if (closed.size < MIN_WARMUP_CANDLES || h1List.none { it.isClosed }) return
        val latestClosed = closed.last().openTime
        if (latestClosed <= lastEvaluatedM15) return
        var state = StrategyState.fromJson(prefs.loadState())
        if (state.lastProcessedOpenTime == 0L && closed.size >= 2) {
            // Warm up indicators on history but only act on the newest closed candle.
            state = state.copy(lastProcessedOpenTime = closed[closed.size - 2].openTime)
        }
        val (next, events) = engine.processClosedCandles(
            m15List, h1List, state, fundingRatesByTime = fundingRates,
        )
        prefs.saveState(next.toJson())
        lastState = next
        lastEvaluatedM15 = latestClosed
        events.forEach(::maybeNotify)
    }

    private fun maybeNotify(event: StrategyEvent) {
        // Reload per event: the sheet can change sub-toggles without restarting the service.
        val settings = loadAlertSettings(this)
        if (!settings.allows(event.kind, event.side)) return
        val key = event.dedupeKey + ":" + (event.side ?: "FLAT")
        val sent = LinkedHashSet(prefs.loadNotifiedKeys())
        if (!sent.add(key)) return
        while (sent.size > MAX_NOTIFIED_KEYS) sent.remove(sent.first())
        prefs.saveNotifiedKeys(sent)
        appendAlertHistory(this, event)
        if (System.currentTimeMillis() < muteUntil) return
        StrategyAlertNotifier.notifyStrategyEvent(this, event, settings)
    }

    private fun summary(): String {
        val groups = lastState.positions
        if (groups.isEmpty()) return "FLAT · chờ tín hiệu"
        val side = groups.first().side
        val qty = groups.sumOf { it.qty }
        val avg = if (qty > 0.0) groups.sumOf { it.avgEntry * it.qty } / qty else groups.first().avgEntry
        val price = latestPrice ?: avg
        val totalReserved = groups.sumOf { it.reservedMargin }
        val roe = if (totalReserved > 0.0) {
            groups.sumOf {
                engine.roeFor(it.side, it.avgEntry, price, engine.leverageFor(it.source)) * it.reservedMargin
            } / totalReserved
        } else {
            engine.roeFor(side, avg, price)
        }
        return side + " · " + groups.size + " nhóm · ROE " + String.format(Locale.US, "%.2f", roe) + "%"
    }

    private fun updateMonitor(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastMonitorAt < MONITOR_THROTTLE_MS) return
        lastMonitorAt = now
        latestPrice?.let { prefs.saveLastPrice(it.toString()) }
        StrategyAlertNotifier.updateMonitor(this, latestPrice, summary(), stale, now < muteUntil)
    }

    /**
     * Android 15 limits dataSync foreground services to six hours per 24-hour period.
     * Stop cleanly when the OS calls this callback; otherwise Android can crash the process.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        StrategyAlertNotifier.updateMonitor(
            this,
            latestPrice,
            "Android đã dừng dịch vụ theo dõi do giới hạn thời gian chạy nền",
            stale = true,
        )
        job?.cancel()
        stopSelf(startId)
    }

    override fun onDestroy() {
        job?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_MUTE_1H = "com.kenznguyen.btcchart.action.MUTE_1H"
        private const val MUTE_DURATION_MS = 60L * 60L * 1000L
        private const val RETRY_DELAY_MS = 15_000L
        private const val MIN_WARMUP_CANDLES = 32
        private const val MONITOR_THROTTLE_MS = 5_000L
        private const val MAX_NOTIFIED_KEYS = 200

        fun start(context: Context) {
            val intent = Intent(context, StrategyAlertService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, StrategyAlertService::class.java))
        }
    }
}
