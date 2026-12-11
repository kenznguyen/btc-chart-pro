package com.kenznguyen.btcchart.ui

import android.Manifest
import android.content.Context
import android.util.Log
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kenznguyen.btcchart.BuildConfig
import com.kenznguyen.btcchart.R
import com.kenznguyen.btcchart.chart.lwc.IndicatorSettings
import com.kenznguyen.btcchart.chart.lwc.LwcChart
import com.kenznguyen.btcchart.chart.lwc.formatVolume
import com.kenznguyen.btcchart.chart.lwc.volume24h
import com.kenznguyen.btcchart.data.ConnectionState
import com.kenznguyen.btcchart.data.CandleStreamEvent
import com.kenznguyen.btcchart.data.binance.AppCandleStreams
import com.kenznguyen.btcchart.domain.BtcUsdt
import com.kenznguyen.btcchart.domain.Candle
import com.kenznguyen.btcchart.domain.Timeframe
import com.kenznguyen.btcchart.notification.AlertMode
import com.kenznguyen.btcchart.notification.AlertRecord
import com.kenznguyen.btcchart.notification.AlertSettings
import com.kenznguyen.btcchart.notification.StrategyAlertNotifier
import com.kenznguyen.btcchart.notification.StrategyAlertService
import com.kenznguyen.btcchart.notification.clearAlertHistory
import com.kenznguyen.btcchart.notification.loadAlertHistory
import com.kenznguyen.btcchart.notification.loadAlertSettings
import com.kenznguyen.btcchart.notification.saveAlertSettings
import com.kenznguyen.btcchart.strategy.StrategyConfig
import com.kenznguyen.btcchart.strategy.StrategyEvent
import com.kenznguyen.btcchart.strategy.StrategyState
import com.kenznguyen.btcchart.strategy.ChartTradeInfo
import com.kenznguyen.btcchart.strategy.StrategySourceStats
import com.kenznguyen.btcchart.strategy.backfillChartRun
import com.kenznguyen.btcchart.strategy.buildChartTradeInfos
import com.kenznguyen.btcchart.strategy.buildStrategyStats
import com.kenznguyen.btcchart.strategy.maxDrawdown
import com.kenznguyen.btcchart.strategy.decodeEventCache
import com.kenznguyen.btcchart.strategy.encodeEventCache
import com.kenznguyen.btcchart.strategy.mergeStrategyEvents
import com.kenznguyen.btcchart.strategy.resolveTradeInfos
import com.kenznguyen.btcchart.strategy.WalkForwardWindow
import com.kenznguyen.btcchart.strategy.tradeInfoRows
import com.kenznguyen.btcchart.data.binance.fetchFundingRates
import com.kenznguyen.btcchart.strategy.shouldBackfill
import okhttp3.OkHttpClient
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** UI status is a derived label, never a transport state. EMPTY is not a ConnectionState. */
internal enum class ChartStatus {
    LOADING,
    CONNECTED,
    RECONNECTING,
    OFFLINE,
    ERROR,
    EMPTY,
}

/** Which WebView pane was double-tapped, or null when the chart is not fullscreen. */
internal enum class FullscreenMode { PRICE, DMI, MFIB }

/**
 * Pure, testable status mapping. "No candles" never renders a false CONNECTED; it renders EMPTY
 * once a load finishes. Reconnecting/offline/error keep their own label whether or not stale
 * candles are present.
 */
internal fun statusLabel(connectionState: ConnectionState, hasCandles: Boolean): ChartStatus =
    when (connectionState) {
        ConnectionState.LOADING -> ChartStatus.LOADING
        ConnectionState.CONNECTED -> if (hasCandles) ChartStatus.CONNECTED else ChartStatus.EMPTY
        ConnectionState.RECONNECTING -> ChartStatus.RECONNECTING
        ConnectionState.OFFLINE -> ChartStatus.OFFLINE
        ConnectionState.ERROR -> ChartStatus.ERROR
    }

/** Stable backfill key: forming candles change every tick but never create new labels. */
internal fun latestClosedOpenTime(candles: List<Candle>): Long =
    candles.filter { it.isClosed }.maxOfOrNull { it.openTime } ?: 0L

internal fun formatPositionSummary(
    state: StrategyState,
    maxGroups: Int = StrategyConfig().maxPyramidGroups,
): String {
    val reservedPct = if (state.balance > 0.0) {
        state.totalReservedMargin / state.balance * 100.0
    } else {
        0.0
    }
    val sourceText = if (state.positions.isEmpty()) {
        ""
    } else {
        val rsiCount = state.positions.count { it.source == "RSI" }
        val mfiCount = state.positions.count { it.source == "MFI" }
        " · R $rsiCount · M $mfiCount"
    }
    return String.format(
        Locale.US,
        "Đang mở %d/%d nhóm · Margin đã dùng %.0f%%%s · Số dư %.2f",
        state.positions.size,
        maxGroups,
        reservedPct,
        sourceText,
        state.balance,
    )
}

/** Default pair shown in the two-chart fullscreen dialog when it opens. */
internal fun defaultDialogTimeframes(primary: Timeframe): Pair<Timeframe, Timeframe> =
    primary to (if (primary == Timeframe.M15) Timeframe.H1 else Timeframe.M15)

private const val MAX_CHART_EVENTS = 100

internal fun limitStrategyEvents(events: List<StrategyEvent>, max: Int = MAX_CHART_EVENTS): List<StrategyEvent> =
    events.takeLast(max)

internal fun initialReportEvents(
    persisted: List<StrategyEvent>,
    cached: List<StrategyEvent>,
): List<StrategyEvent> = mergeStrategyEvents(persisted, cached)

/** Candles for one timeframe, shared with the chart and the alert service. */
@Composable
private fun rememberCandles(timeframe: Timeframe): State<List<Candle>> =
    produceState(emptyList(), timeframe) {
        AppCandleStreams.observeCandles(
            BtcUsdt.EXCHANGE_SYMBOL,
            timeframe,
            BtcUsdt.historyLimit,
        ).collect { event ->
            if (event is CandleStreamEvent.Candles) {
                value = event.candles.filter { it.interval == timeframe }
            }
        }
    }

/**
 * Full-bleed chart screen: thin toolbar, timeframe row, chart filling the rest, thin footer.
 * Stateless apart from the local Reset token; all app state comes from [viewModel].
 */
@Composable
fun ChartScreen(
    viewModel: ChartViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    var settings by remember { mutableStateOf(loadIndicatorSettings(context)) }
    var alertSettings by remember { mutableStateOf(loadAlertSettings(context)) }
    var showIndicators by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf<List<AlertRecord>>(emptyList()) }
    var resetRequest by remember { mutableStateOf(0) }
    var pendingAlert by remember { mutableStateOf<AlertSettings?>(null) }
    var pendingTest by remember { mutableStateOf(false) }
    var notificationReady by remember { mutableStateOf(hasNotificationPermission(context)) }
    val cachedEvents = remember {
        decodeEventCache(
            context.getSharedPreferences("chart_events_v1", Context.MODE_PRIVATE)
                .getString("events_json", null),
        )
    }
    val persistedState = remember {
        StrategyState.fromJson(
            context.getSharedPreferences("strategy_state_v1", Context.MODE_PRIVATE)
                .getString("state_json", null),
        )
    }
    val initialEvents = remember(cachedEvents, persistedState) {
        initialReportEvents(persistedState.recentEvents, cachedEvents?.events ?: emptyList())
    }
    val cachedReportReady = cachedEvents?.let {
        it.stats.isNotEmpty() || it.tradeInfos.isNotEmpty() || it.equityCurve.size >= 2
    } == true
    var summaryState by remember { mutableStateOf(persistedState) }
    var tradeInfos by remember {
        mutableStateOf(
            cachedEvents?.tradeInfos?.takeIf { it.isNotEmpty() }
                ?: buildChartTradeInfos(
                    initialEvents,
                    persistedState.positions.associateBy { it.groupKey },
                    persistedState.positions,
                ),
        )
    }
    var selectedTradeInfo by remember { mutableStateOf<ChartTradeInfo?>(null) }
    var perfStats by remember {
        mutableStateOf(
            cachedEvents?.stats?.takeIf { it.isNotEmpty() }
                ?: buildStrategyStats(initialEvents, emptyMap())
        )
    }
    var equityCurve by remember { mutableStateOf(cachedEvents?.equityCurve ?: emptyList()) }
    var walkForward by remember { mutableStateOf(cachedEvents?.walkForward ?: emptyList()) }
    var showPerformance by remember { mutableStateOf(false) }
    val fundingClient = remember { OkHttpClient() }
    var pendingTradeInfos by remember { mutableStateOf<List<ChartTradeInfo>>(emptyList()) }
    var showTradeChooser by remember { mutableStateOf(false) }
    var strategyEvents by remember { mutableStateOf(limitStrategyEvents(cachedEvents?.events ?: emptyList())) }
    var reportBackfilledForM15 by remember {
        mutableStateOf(if (cachedReportReady) cachedEvents?.latestClosed ?: 0L else 0L)
    }
    val onMarkerClick: (List<String>) -> Unit = { keys ->
        val infos = resolveTradeInfos(keys, tradeInfos, strategyEvents)
        when (infos.size) {
            1 -> selectedTradeInfo = infos.first()
            else -> if (infos.isNotEmpty()) {
                pendingTradeInfos = infos
                showTradeChooser = true
            }
        }
    }
    var fullscreen by remember { mutableStateOf<FullscreenMode?>(null) }
    var dialogTop by remember { mutableStateOf(state.selectedTimeframe) }
    var dialogBottom by remember {
        mutableStateOf(defaultDialogTimeframes(state.selectedTimeframe).second)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notificationReady = granted
        val pending = pendingAlert
        pendingAlert = null
        val wantsTest = pendingTest
        pendingTest = false
        if (wantsTest && granted) {
            StrategyAlertNotifier.notifyTest(context, state.candles.lastOrNull()?.close)
        }
        if (pending != null) {
            val next = if (granted) pending else pending.copy(mode = AlertMode.OFF)
            alertSettings = next
            saveAlertSettings(context, next)
        }
        if (!granted && (pending != null || wantsTest)) {
            Toast.makeText(context, R.string.alert_permission_denied, Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(Unit) {
        if (!notificationReady && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Replay the strategy over the loaded M15/H1 history so past signals get chart labels.
    // This runs only while the app is open and never touches the alert service's state.
    val m15Candles by rememberCandles(Timeframe.M15)
    val h1Candles by rememberCandles(Timeframe.H1)
    val latestClosedM15 by remember { derivedStateOf { latestClosedOpenTime(m15Candles) } }
    val currentM15 by rememberUpdatedState(m15Candles)
    val currentH1 by rememberUpdatedState(h1Candles)
    LaunchedEffect(latestClosedM15) {
        if (!shouldBackfill(reportBackfilledForM15, latestClosedM15)) return@LaunchedEffect
        val started = System.currentTimeMillis()
        val outcome = withContext(Dispatchers.Default) {
            val persistedFull = StrategyState.fromJson(
                context.getSharedPreferences("strategy_state_v1", Context.MODE_PRIVATE)
                    .getString("state_json", null),
            )
            val fundingRates = try {
                val startMs = currentM15.firstOrNull()?.openTime ?: latestClosedM15
                fetchFundingRates(fundingClient, BtcUsdt.EXCHANGE_SYMBOL, startMs, System.currentTimeMillis())
            } catch (_: Exception) {
                emptyMap()
            }
            val run = backfillChartRun(currentM15, currentH1, fundingRatesByTime = fundingRates)
            val persistedInfos = buildChartTradeInfos(
                persistedFull.recentEvents,
                persistedFull.positions.associateBy { it.groupKey },
                persistedFull.positions,
            )
            val mergedInfos = (
                persistedInfos.associateBy { it.groupKey } +
                    run.tradeInfos.associateBy { it.groupKey }
                ).values.sortedBy { it.entryTime ?: Long.MAX_VALUE }
            Triple(
                mergeStrategyEvents(persistedFull.recentEvents, run.events),
                run.state,
                mergedInfos,
            ) to Triple(run.stats, run.equityCurve, run.walkForward)
        }
        val merged = outcome.first.first
        if (BuildConfig.DEBUG) {
            Log.d(
                "ChartScreen",
                "backfill ${latestClosedM15}: ${merged.size} events in ${System.currentTimeMillis() - started}ms",
            )
        }
        val stats = buildStrategyStats(merged, outcome.second.first.associate { it.source to it.fundingPaid })
        context.getSharedPreferences("chart_events_v1", Context.MODE_PRIVATE)
            .edit()
            .putString(
                "events_json",
                encodeEventCache(
                    latestClosedM15, merged, stats, outcome.second.second,
                    outcome.first.third, outcome.second.third,
                ),
            )
            .apply()
        reportBackfilledForM15 = latestClosedM15
        summaryState = outcome.first.second
        tradeInfos = outcome.first.third
        perfStats = stats
        equityCurve = outcome.second.second
        walkForward = outcome.second.third
        strategyEvents = limitStrategyEvents(merged)
    }

    LaunchedEffect(alertSettings.mode, notificationReady) {
        if (alertSettings.mode == AlertMode.OFF || !notificationReady) {
            StrategyAlertService.stop(context)
        } else {
            StrategyAlertService.start(context)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> viewModel.onPause()
                Lifecycle.Event.ON_RESUME -> {
                    viewModel.onResume()
                    // The user may have granted or revoked the permission in system settings.
                    notificationReady = hasNotificationPermission(context)
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // A finished, data-less load is normalized to "connected, no candles" so the pure mapping
    // derives EMPTY instead of an endless LOADING; statusLabel never shows a false CONNECTED.
    val statusConnectionState = when {
        state.loading -> ConnectionState.LOADING
        state.candles.isEmpty() && state.connectionState == ConnectionState.LOADING ->
            ConnectionState.CONNECTED
        else -> state.connectionState
    }

    val locale = LocalLocale.current.platformLocale
    val latestClose = state.candles.lastOrNull()?.close
    val closeValue = latestClose?.let { String.format(locale, "%.2f", it) }
    val closeText = if (closeValue == null) {
        stringResource(R.string.chart_no_data)
    } else {
        stringResource(R.string.chart_last_close, closeValue)
    }
    val volumeText = formatVolume(volume24h(state.candles, System.currentTimeMillis()))
    val status = statusLabel(statusConnectionState, state.candles.isNotEmpty())
    Column(modifier = modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.chart_symbol_short, BtcUsdt.DISPLAY_SYMBOL),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = closeText,
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (status == ChartStatus.ERROR || status == ChartStatus.OFFLINE ||
                    status == ChartStatus.RECONNECTING
                ) {
                    TextButton(
                        onClick = viewModel::retry,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.chart_retry))
                    }
                }
                TextButton(
                    onClick = {
                        history = loadAlertHistory(context)
                        showHistory = true
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.chart_history))
                }
                TextButton(
                    onClick = { showIndicators = true },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.chart_indicators))
                }
            }
        }

        TimeframeSelector(
            selected = state.selectedTimeframe,
            onSelect = viewModel::onTimeframeSelected,
            modifier = Modifier.padding(horizontal = 12.dp),
        )

        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).height(36.dp)
                .clickable { showPerformance = true },
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = formatPositionSummary(summaryState),
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        LwcChart(
            modifier = Modifier.fillMaxWidth().weight(1f),
            isLoading = state.loading,
            isEmpty = state.candles.isEmpty(),
            candles = state.candles,
            resetRequest = resetRequest,
            settings = settings,
            events = strategyEvents,
            onFullscreen = { pane ->
                val mode = when (pane) {
                    "dmi" -> FullscreenMode.DMI
                    "mfib" -> FullscreenMode.MFIB
                    else -> FullscreenMode.PRICE
                }
                if (mode == FullscreenMode.PRICE) {
                    val pair = defaultDialogTimeframes(state.selectedTimeframe)
                    dialogTop = pair.first
                    dialogBottom = pair.second
                }
                fullscreen = mode
            },
            darkTheme = isSystemInDarkTheme(),
            onMarkerClick = onMarkerClick,
        )

        Row(
            modifier = Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(state.selectedTimeframe.displayLabelRes()),
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            )
            Text(
                text = stringResource(statusLabelRes(status)),
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            )
            Text(
                text = stringResource(R.string.chart_volume, volumeText),
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            if (state.candles.isNotEmpty()) {
                TextButton(onClick = { resetRequest += 1 }) {
                    Text(stringResource(R.string.chart_reset))
                }
            }
        }
    }

    if (fullscreen != null) {
        val mode = fullscreen!!
        Dialog(
            onDismissRequest = { fullscreen = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column(Modifier.fillMaxSize().padding(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "BTCUSDT.P · " + when (mode) {
                                FullscreenMode.PRICE -> "2 khung thời gian"
                                FullscreenMode.DMI -> "DMI & ADX"
                                FullscreenMode.MFIB -> "MFI & %B"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { fullscreen = null }) { Text("Đóng ✕") }
                    }
                    if (mode == FullscreenMode.PRICE) {
                        val topCandles by rememberCandles(dialogTop)
                        val bottomCandles by rememberCandles(dialogBottom)
                        TimeframeSelector(
                            selected = dialogTop,
                            onSelect = { dialogTop = it },
                        )
                        Text(
                            text = stringResource(dialogTop.displayLabelRes()),
                            style = MaterialTheme.typography.labelSmall,
                        )
                        LwcChart(
                            candles = topCandles,
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            settings = settings,
                            events = strategyEvents,
                            darkTheme = isSystemInDarkTheme(),
                            onFullscreen = { fullscreen = null },
                            onMarkerClick = onMarkerClick,
                        )
                        TimeframeSelector(
                            selected = dialogBottom,
                            onSelect = { dialogBottom = it },
                        )
                        Text(
                            text = stringResource(dialogBottom.displayLabelRes()),
                            style = MaterialTheme.typography.labelSmall,
                        )
                        LwcChart(
                            candles = bottomCandles,
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            settings = settings,
                            events = strategyEvents,
                            darkTheme = isSystemInDarkTheme(),
                            onFullscreen = { fullscreen = null },
                            onMarkerClick = onMarkerClick,
                        )
                    } else {
                        LwcChart(
                            candles = state.candles,
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            settings = settings,
                            events = strategyEvents,
                            focus = if (mode == FullscreenMode.DMI) "dmi" else "mfib",
                            darkTheme = isSystemInDarkTheme(),
                            onFullscreen = { fullscreen = null },
                            onMarkerClick = onMarkerClick,
                        )
                    }
                }
            }
        }
    }

    if (showTradeChooser) {
        TradeChooserSheet(
            infos = pendingTradeInfos,
            onPick = { info ->
                showTradeChooser = false
                selectedTradeInfo = info
            },
            onDismiss = { showTradeChooser = false },
        )
    }

    if (showPerformance) {
        PerformanceSheet(
            stats = perfStats,
            equityCurve = equityCurve,
            tradeInfos = tradeInfos,
            walkForward = walkForward,
            onPickTrade = { info ->
                showPerformance = false
                selectedTradeInfo = info
            },
            onDismiss = { showPerformance = false },
        )
    }

    selectedTradeInfo?.let { info ->
        TradeInfoSheet(info = info, onDismiss = { selectedTradeInfo = null })
    }

    if (showIndicators) {
        IndicatorSheet(
            initial = settings,
            initialAlerts = alertSettings,
            onDismiss = { showIndicators = false },
            onToggle = { next ->
                settings = next
                saveIndicatorSettings(context, next)
            },
            onTestNotification = {
                if (hasNotificationPermission(context)) {
                    StrategyAlertNotifier.notifyTest(context, state.candles.lastOrNull()?.close)
                } else {
                    pendingTest = true
                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            },
            onApply = { next, nextAlerts ->
                settings = next
                saveIndicatorSettings(context, next)
                if (nextAlerts.mode != AlertMode.OFF && !hasNotificationPermission(context)) {
                    pendingAlert = nextAlerts
                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    alertSettings = nextAlerts
                    saveAlertSettings(context, nextAlerts)
                }
                showIndicators = false
            },
        )
    }

    if (showHistory) {
        AlertHistorySheet(
            records = history,
            onRefresh = { history = loadAlertHistory(context) },
            onDismiss = { showHistory = false },
            onClear = {
                clearAlertHistory(context)
                history = emptyList()
            },
        )
    }
}


private fun statusLabelRes(status: ChartStatus): Int = when (status) {
    ChartStatus.LOADING -> R.string.chart_status_loading
    ChartStatus.CONNECTED -> R.string.chart_status_connected
    ChartStatus.RECONNECTING -> R.string.chart_status_reconnecting
    ChartStatus.OFFLINE -> R.string.chart_status_offline
    ChartStatus.ERROR -> R.string.chart_status_error
    ChartStatus.EMPTY -> R.string.chart_status_empty
}

private fun hasNotificationPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
