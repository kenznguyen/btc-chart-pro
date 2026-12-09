package com.kenznguyen.btcchart.ui

import android.Manifest
import android.content.Context
import android.util.Log
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import com.kenznguyen.btcchart.strategy.StrategyEvent
import com.kenznguyen.btcchart.strategy.StrategyState
import com.kenznguyen.btcchart.strategy.backfillStrategyEvents
import com.kenznguyen.btcchart.strategy.decodeEventCache
import com.kenznguyen.btcchart.strategy.encodeEventCache
import com.kenznguyen.btcchart.strategy.mergeStrategyEvents
import com.kenznguyen.btcchart.strategy.shouldBackfill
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

/** Default pair shown in the two-chart fullscreen dialog when it opens. */
internal fun defaultDialogTimeframes(primary: Timeframe): Pair<Timeframe, Timeframe> =
    primary to (if (primary == Timeframe.M15) Timeframe.H1 else Timeframe.M15)

private const val MAX_CHART_EVENTS = 100

internal fun limitStrategyEvents(events: List<StrategyEvent>, max: Int = MAX_CHART_EVENTS): List<StrategyEvent> =
    events.takeLast(max)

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
    var strategyEvents by remember { mutableStateOf(limitStrategyEvents(cachedEvents?.second ?: emptyList())) }
    var lastBackfillM15 by remember { mutableStateOf(cachedEvents?.first ?: 0L) }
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
        if (!shouldBackfill(lastBackfillM15, latestClosedM15)) return@LaunchedEffect
        val started = System.currentTimeMillis()
        val merged = withContext(Dispatchers.Default) {
            val persisted = StrategyState.fromJson(
                context.getSharedPreferences("strategy_state_v1", Context.MODE_PRIVATE)
                    .getString("state_json", null),
            ).recentEvents
            mergeStrategyEvents(persisted, backfillStrategyEvents(currentM15, currentH1))
        }
        if (BuildConfig.DEBUG) {
            Log.d(
                "ChartScreen",
                "backfill ${latestClosedM15}: ${merged.size} events in ${System.currentTimeMillis() - started}ms",
            )
        }
        context.getSharedPreferences("chart_events_v1", Context.MODE_PRIVATE)
            .edit()
            .putString("events_json", encodeEventCache(latestClosedM15, merged))
            .apply()
        lastBackfillM15 = latestClosedM15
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
    val uriHandler = LocalUriHandler.current

    Column(modifier = modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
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
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (status == ChartStatus.ERROR || status == ChartStatus.OFFLINE ||
                status == ChartStatus.RECONNECTING
            ) {
                TextButton(onClick = viewModel::retry) {
                    Text(stringResource(R.string.chart_retry))
                }
            }
            TextButton(onClick = {
                history = loadAlertHistory(context)
                showHistory = true
            }) {
                Text(stringResource(R.string.chart_history))
            }
            TextButton(onClick = { showIndicators = true }) {
                Text(stringResource(R.string.chart_indicators))
            }
        }

        TimeframeSelector(
            selected = state.selectedTimeframe,
            onSelect = viewModel::onTimeframeSelected,
            modifier = Modifier.padding(horizontal = 12.dp),
        )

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
        )

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(state.selectedTimeframe.displayLabelRes()),
                style = MaterialTheme.typography.labelSmall,
            )
            Text(
                text = stringResource(statusLabelRes(status)),
                style = MaterialTheme.typography.labelSmall,
            )
            Text(
                text = stringResource(R.string.chart_volume, volumeText),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
            )
            Text(
                text = stringResource(R.string.chart_attribution),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).clickable {
                    uriHandler.openUri("https://www.tradingview.com/")
                },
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
                        )
                    }
                }
            }
        }
    }

    if (showIndicators) {
        IndicatorSheet(
            initial = settings,
            initialAlerts = alertSettings,
            onDismiss = { showIndicators = false },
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AlertHistorySheet(
    records: List<AlertRecord>,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
    onClear: () -> Unit,
) {
    // Alerts can arrive while the sheet is open; the stored history is cheap to re-read.
    LaunchedEffect(Unit) {
        while (true) {
            delay(2_000)
            onRefresh()
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(),
    ) {
        val locale = LocalLocale.current.platformLocale
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.alert_history_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onClear, enabled = records.isNotEmpty()) {
                    Text(stringResource(R.string.alert_history_clear))
                }
            }
            if (records.isEmpty()) {
                Text(
                    text = stringResource(R.string.alert_history_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else {
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                ) {
                    records.forEach { record ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                            Text(
                                text = record.kind + " · " + (record.side ?: "FLAT") + " · " +
                                    String.format(Locale.US, "%,.2f", record.price),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            record.roePct?.let {
                                Text(
                                    text = "ROE " + String.format(Locale.US, "%+.2f%%", it),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            if (record.note.isNotBlank()) {
                                Text(record.note, style = MaterialTheme.typography.bodySmall)
                            }
                            Text(
                                text = SimpleDateFormat("HH:mm:ss dd/MM", locale)
                                    .format(Date(record.postedAt)),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                        HorizontalDivider()
                    }
                }
            }
            Button(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            ) {
                Text(stringResource(R.string.alert_history_close))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IndicatorSheet(
    initial: IndicatorSettings,
    initialAlerts: AlertSettings,
    onDismiss: () -> Unit,
    onTestNotification: () -> Unit,
    onApply: (IndicatorSettings, AlertSettings) -> Unit,
) {
    var draft by remember { mutableStateOf(initial) }
    var draftAlerts by remember { mutableStateOf(initialAlerts) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        ) {
            Text(
                text = stringResource(R.string.chart_indicators),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
            )
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SectionTitle(R.string.indicator_section_bb)
                ToggleRow(R.string.indicator_bb, draft.bbEnabled) {
                    draft = draft.copy(bbEnabled = it)
                }
                LengthRow(R.string.indicator_bb_period, draft.bbPeriod) {
                    draft = draft.copy(bbPeriod = it)
                }

                HorizontalDivider(Modifier.padding(vertical = 4.dp))

                SectionTitle(R.string.indicator_section_dmi)
                ToggleRow(R.string.indicator_dmi, draft.dmiEnabled) {
                    draft = draft.copy(dmiEnabled = it)
                }
                Text(
                    text = stringResource(R.string.indicator_adx_threshold, draft.adxThreshold.toInt()),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = draft.adxThreshold.toFloat(),
                    onValueChange = { draft = draft.copy(adxThreshold = it.toDouble()) },
                    valueRange = 0f..60f,
                )

                HorizontalDivider(Modifier.padding(vertical = 4.dp))

                SectionTitle(R.string.indicator_section_mfi_b)
                ToggleRow(R.string.indicator_mfi_b, draft.mfiBEnabled) {
                    draft = draft.copy(mfiBEnabled = it)
                }

                HorizontalDivider(Modifier.padding(vertical = 4.dp))

                SectionTitle(R.string.indicator_section_alerts)
                Text(
                    text = stringResource(R.string.alert_mode_label),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AlertMode.entries.forEach { mode ->
                        FilterChip(
                            selected = draftAlerts.mode == mode,
                            onClick = { draftAlerts = draftAlerts.copy(mode = mode) },
                            label = { Text(stringResource(alertModeLabelRes(mode))) },
                        )
                    }
                }
                ToggleRow(R.string.alert_toggle_long, draftAlerts.longEnabled) {
                    draftAlerts = draftAlerts.copy(longEnabled = it)
                }
                ToggleRow(R.string.alert_toggle_short, draftAlerts.shortEnabled) {
                    draftAlerts = draftAlerts.copy(shortEnabled = it)
                }
                ToggleRow(R.string.alert_toggle_entry, draftAlerts.entryEnabled) {
                    draftAlerts = draftAlerts.copy(entryEnabled = it)
                }
                ToggleRow(R.string.alert_toggle_dca, draftAlerts.dcaEnabled) {
                    draftAlerts = draftAlerts.copy(dcaEnabled = it)
                }
                ToggleRow(R.string.alert_toggle_take_profit, draftAlerts.takeProfitEnabled) {
                    draftAlerts = draftAlerts.copy(takeProfitEnabled = it)
                }
                ToggleRow(R.string.alert_toggle_soft_sl, draftAlerts.softSlEnabled) {
                    draftAlerts = draftAlerts.copy(softSlEnabled = it)
                }
                ToggleRow(R.string.alert_toggle_emergency_sl, draftAlerts.emergencySlEnabled) {
                    draftAlerts = draftAlerts.copy(emergencySlEnabled = it)
                }
                ToggleRow(R.string.alert_toggle_sound, draftAlerts.soundEnabled) {
                    draftAlerts = draftAlerts.copy(soundEnabled = it)
                }
                ToggleRow(R.string.alert_toggle_vibration, draftAlerts.vibrationEnabled) {
                    draftAlerts = draftAlerts.copy(vibrationEnabled = it)
                }
                OutlinedButton(
                    onClick = onTestNotification,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.indicator_test_notification))
                }
            }
            Button(
                onClick = { onApply(draft.clamped(), draftAlerts) },
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            ) {
                Text(stringResource(R.string.indicator_apply))
            }
        }
    }
}

private fun alertModeLabelRes(mode: AlertMode): Int = when (mode) {
    AlertMode.OFF -> R.string.alert_mode_off
    AlertMode.ENTRY -> R.string.alert_mode_entry
    AlertMode.EXIT -> R.string.alert_mode_exit
    AlertMode.ALL -> R.string.alert_mode_all
}

@Composable
private fun SectionTitle(labelRes: Int) {
    Text(
        text = stringResource(labelRes),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun ToggleRow(labelRes: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun LengthRow(labelRes: Int, value: Int, onChange: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
            value = value.toString(),
            onValueChange = { text -> text.toIntOrNull()?.let(onChange) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.width(110.dp),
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
