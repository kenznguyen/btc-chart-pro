package com.kenznguyen.btcchart.chart.lwc

import android.content.Context
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.kenznguyen.btcchart.R
import com.kenznguyen.btcchart.chart.webview.ChartEventMarker
import com.kenznguyen.btcchart.chart.webview.ChartPayloadData
import com.kenznguyen.btcchart.chart.webview.LwcBridge
import com.kenznguyen.btcchart.chart.webview.buildChartPayload
import com.kenznguyen.btcchart.domain.Candle
import com.kenznguyen.btcchart.domain.Timeframe
import com.kenznguyen.btcchart.strategy.IndicatorPoint
import com.kenznguyen.btcchart.strategy.StrategyEngine
import com.kenznguyen.btcchart.strategy.StrategyEvent
import com.kenznguyen.btcchart.ui.loadViewport
import com.kenznguyen.btcchart.ui.saveViewport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class ChartHost(val webView: WebView, val bridge: LwcBridge)

/** What the WebView already received, so unchanged history can be updated in place. */
private class SentChart {
    var ready = -1
    var candles: List<LwcCandle>? = null
    var settings: IndicatorSettings? = null
}

/** Latest timeframe the chart shows; read by the JS viewport callback created once. */
private class CurrentInterval {
    var value: Timeframe? = null
}

/** One-shot viewport restore per page load, timeframe and reset. */
private class AppliedViewport {
    var key: String? = null
    var lastReset = 0
}

private fun createChartHost(
    context: Context,
    onReady: () -> Unit,
    onError: (String) -> Unit,
    onOk: () -> Unit,
    onCrosshair: (Int) -> Unit,
    onViewport: (Double, Double) -> Unit,
    onFullscreen: (String) -> Unit,
    onChartClick: (Long) -> Unit,
    onChartMarkerClick: (List<String>) -> Unit,
): ChartHost {
    lateinit var bridge: LwcBridge
    val webView = WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = false
        bridge = LwcBridge(
            this, onReady, onError, onOk, onCrosshair, onViewport, onFullscreen, onChartClick,
            onChartMarkerClick,
        )
        addJavascriptInterface(bridge, "AppBridge")
        webViewClient = object : WebViewClient() {
            override fun onReceivedError(
                view: WebView,
                request: android.webkit.WebResourceRequest,
                error: android.webkit.WebResourceError,
            ) {
                onError(error.description.toString())
            }

            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                onError("render process gone")
                return true
            }
        }
    }
    return ChartHost(webView, bridge)
}

/**
 * Hosts TradingView Lightweight Charts in a WebView so box primitives can be drawn.
 * The Compose side owns data/settings/viewport; the JS side owns drawing, pan and crosshair.
 * [resetRequest] is an incrementing token: any change resets to the latest 80 candles.
 */
internal fun strategyEventLabel(event: StrategyEvent): String {
    val kind = when {
        event.kind.contains("LIQUID", ignoreCase = true) -> "LIQ"
        event.kind.contains("EMERGENCY", ignoreCase = true) -> "E-SL"
        event.kind.contains("SOFT SL", ignoreCase = true) -> "S-SL"
        event.kind.contains("TAKE", ignoreCase = true) -> "TP"
        event.kind.contains("DCA", ignoreCase = true) -> "DCA"
        event.side == "LONG" -> "LONG"
        event.side == "SHORT" -> "SHORT"
        else -> event.kind.take(6)
    }
    val tag = when (event.source) {
        "RSI" -> "R"
        "MFI" -> "M"
        else -> null
    }
    return if (tag == null) kind else "$tag·$kind"
}

internal fun strategyEventColor(event: StrategyEvent): String {
    val base = when {
        event.kind.contains("LIQUID", ignoreCase = true) -> "#FF647C"
        event.kind.contains("SL", ignoreCase = true) -> "#FF647C"
        event.kind.contains("TAKE", ignoreCase = true) -> "#FFC857"
        event.kind.contains("DCA", ignoreCase = true) -> "#9B8AFB"
        event.side == "LONG" -> "#20C997"
        event.side == "SHORT" -> "#FF647C"
        else -> "#91A0B5"
    }
    return when (event.source) {
        "RSI" -> base
        "MFI" -> when (base) {
            "#20C997" -> "#4DA6FF"
            "#FF647C" -> "#FF9F43"
            "#FFC857" -> "#FFE082"
            "#9B8AFB" -> "#B39DDB"
            "#91A0B5" -> "#90CAF9"
            else -> base
        }
        else -> base
    }
}

internal fun strategyEventMarkerPosition(event: StrategyEvent): String {
    val isTakeProfit = event.kind.contains("TAKE", ignoreCase = true)
    return if (event.side == "LONG") {
        if (isTakeProfit) "aboveBar" else "belowBar"
    } else {
        if (isTakeProfit) "belowBar" else "aboveBar"
    }
}

internal fun markerEventAt(
    events: List<StrategyEvent>,
    candles: List<Candle>,
    timeMs: Long,
): StrategyEvent? {
    val candle = candles.firstOrNull { it.openTime == timeMs } ?: return null
    fun rank(event: StrategyEvent): Int = when {
        event.kind.contains("TAKE", ignoreCase = true) || event.kind.contains("SL") -> 0
        event.kind.contains("DCA", ignoreCase = true) -> 2
        else -> 1
    }
    return events.filter { event ->
        candles.lastOrNull { it.openTime <= event.candleTime }?.openTime == candle.openTime
    }.sortedWith(compareBy({ rank(it) }, { -it.candleTime })).firstOrNull()
}

internal fun limitMarkersPerCandle(
    markers: List<ChartEventMarker>,
    maxPerCandle: Int = 2,
): List<ChartEventMarker> {
    if (maxPerCandle <= 0) return emptyList()
    fun rank(text: String): Int = when {
        text.contains("TP") || text.contains("-SL") -> 0
        text.contains("DCA") -> 2
        else -> 1
    }
    return markers.groupBy { it.time }
        .entries
        .sortedBy { it.key }
        .flatMap { (_, group) -> group.sortedBy { rank(it.text) }.take(maxPerCandle) }
}

@Composable
internal fun LwcChart(
    candles: List<Candle>,
    modifier: Modifier = Modifier,
    isLoading: Boolean = false,
    isEmpty: Boolean = false,
    resetRequest: Int = 0,
    settings: IndicatorSettings = IndicatorSettings.Default,
    events: List<StrategyEvent> = emptyList(),
    focus: String = "",
    onFullscreen: (String) -> Unit = {},
    darkTheme: Boolean = false,
    onError: (String) -> Unit = {},
    onMarkerClick: (List<String>) -> Unit = {},
) {
    val context = LocalContext.current
    var readyCount by remember { mutableIntStateOf(0) }
    var webError by remember { mutableStateOf<String?>(null) }
    var selectedIndex by remember { mutableIntStateOf(-1) }
    val currentInterval = remember { CurrentInterval() }
    val latestEventsState = remember { mutableStateOf(events) }
    val latestOrderedState = remember { mutableStateOf<List<Candle>>(emptyList()) }
    val host = remember {
        createChartHost(
            context = context,
            onReady = {
                readyCount++
                webError = null
            },
            onError = { message ->
                webError = message
                onError(message)
            },
            onOk = { webError = null },
            onCrosshair = { index -> selectedIndex = index },
            onViewport = { from, to ->
                currentInterval.value?.let { saveViewport(context, it, from, to) }
            },
            onFullscreen = onFullscreen,
            onChartClick = { timeSeconds ->
                val event = markerEventAt(
                    latestEventsState.value, latestOrderedState.value, timeSeconds * 1000L,
                )
                if (event != null && event.groupKey.isNotBlank()) {
                    onMarkerClick(listOf(event.groupKey))
                }
            },
            onChartMarkerClick = onMarkerClick,
        )
    }

    // One ordered, renderable list drives the candles and every overlay, so indexes stay aligned.
    val ordered = remember(candles) { validCandles(orderedCandles(candles)) }
    SideEffect {
        latestEventsState.value = events
        latestOrderedState.value = ordered
    }
    currentInterval.value = ordered.lastOrNull()?.interval
    val lwcCandles = remember(ordered) { ordered.map(::toLwcCandle) }
    val indicatorEngine = remember { StrategyEngine() }
    val indicatorKey = remember(ordered) {
        listOf(
            ordered.firstOrNull()?.interval,
            ordered.firstOrNull()?.openTime,
            ordered.lastOrNull()?.openTime,
            ordered.size,
            ordered.count { it.isClosed },
        )
    }
    val indicatorData by produceState<Pair<List<BollingerPoint?>, List<IndicatorPoint>>?>(
        null, indicatorKey, settings.bbPeriod, settings.bbStdDev,
    ) {
        value = withContext(Dispatchers.Default) {
            ChartAnalytics.bollinger(ordered, settings.bbPeriod, settings.bbStdDev) to
                indicatorEngine.indicatorSeries(ordered)
        }
    }
    val bollinger = indicatorData?.first ?: emptyList()
    val indicators = indicatorData?.second ?: emptyList()
    var volumeSnapshot by remember { mutableStateOf<Pair<List<LwcCandle>, VolumeSeriesData>?>(null) }
    LaunchedEffect(lwcCandles) {
        val computed = withContext(Dispatchers.Default) { volumeSeriesData(lwcCandles) }
        volumeSnapshot = lwcCandles to computed
    }
    val volumeData = remember(volumeSnapshot, lwcCandles) {
        volumeSnapshot?.takeIf { it.first == lwcCandles }?.second
    }
    val selectedText = remember(selectedIndex, bollinger, indicators, lwcCandles, settings) {
        val candle = lwcCandles.getOrNull(selectedIndex)
        val point = indicators.getOrNull(selectedIndex)
        val percentB = bollinger.getOrNull(selectedIndex)?.percentB
        if (candle == null) null else crosshairLegend(
            candle,
            percentB ?: Double.NaN,
            point?.mfiBProduct ?: Double.NaN,
            point?.adx ?: Double.NaN,
            rsi = point?.rsi ?: Double.NaN,
            showPercentB = settings.bbEnabled,
            showAdx = settings.dmiEnabled,
            showMfiB = settings.mfiBEnabled,
            showRsi = settings.rsiEnabled,
            showVolume = settings.volumeEnabled,
        )
    }
    val latestText = remember(indicators, settings) {
        indicators.lastOrNull()?.let { point ->
            latestIndicatorLegend(
                point.adx ?: Double.NaN,
                point.mfiBProduct ?: Double.NaN,
                rsi = point.rsi ?: Double.NaN,
                showAdx = settings.dmiEnabled,
                showMfiB = settings.mfiBEnabled,
                showRsi = settings.rsiEnabled,
            )
        }
    }

    val sent = remember { SentChart() }
    val lastClose = remember(lwcCandles) { lwcCandles.lastOrNull()?.close }
    val eventMarkers = remember(events, ordered) {
        events.mapNotNull { event ->
            val candle = ordered.lastOrNull { it.openTime <= event.candleTime } ?: return@mapNotNull null
            ChartEventMarker(
                time = candle.openTime / 1_000L,
                text = strategyEventLabel(event),
                color = strategyEventColor(event),
                position = strategyEventMarkerPosition(event),
                groupKey = event.groupKey,
            )
        }.sortedBy { it.time }.let { limitMarkersPerCandle(it) }
    }

    Box(modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { host.webView },
        )

        val overlayText = selectedText ?: latestText
        if (overlayText != null) {
            Column(modifier = Modifier.align(Alignment.TopStart).padding(4.dp)) {
                Text(
                    text = overlayText,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    maxLines = 2,
                )
                Text(
                    text = "R RSI · M MFI",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                )
            }
        }

        if (isEmpty || lwcCandles.isEmpty() || webError != null) {
            Text(
                text = webError
                    ?: stringResource(if (isLoading) R.string.chart_loading else R.string.chart_no_data),
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }

    DisposableEffect(host) {
        onDispose { host.webView.destroy() }
    }

    // Match the WebView backing color before the page paints to avoid a white flash in dark mode.
    LaunchedEffect(darkTheme) {
        host.webView.setBackgroundColor(if (darkTheme) 0xFF0B0E14.toInt() else 0xFFFFFFFF.toInt())
    }

    LaunchedEffect(host) {
        host.webView.loadUrl("file:///android_asset/lwc/index.html")
    }

    LaunchedEffect(readyCount, ordered, settings, focus, events, bollinger, indicators, volumeData) {
        if (readyCount == 0) return@LaunchedEffect
        if (bollinger.size != lwcCandles.size || indicators.size != lwcCandles.size) return@LaunchedEffect
        val currentVolumeData = volumeData ?: return@LaunchedEffect
        val volumes = currentVolumeData.volumes
        val volumeAverage = currentVolumeData.average
        val volumeFlags = currentVolumeData.flags
        if (volumes.size != lwcCandles.size || volumeAverage.size != lwcCandles.size ||
            volumeFlags.size != lwcCandles.size
        ) return@LaunchedEffect
        if (sent.ready != readyCount) {
            // A reloaded page starts empty and needs the full history again.
            sent.ready = readyCount
            sent.candles = null
        }
        val previous = sent.candles
        // Tail updates are safe only while the history is unchanged except for its last candle.
        val prefixMatches = previous != null && previous.isNotEmpty() &&
            lwcCandles.size >= previous.size &&
            lwcCandles.subList(0, previous.size - 1) == previous.subList(0, previous.size - 1)
        val full = previous == null || sent.settings != settings || !prefixMatches
        val payload = buildChartPayload(
            ChartPayloadData(
                candles = lwcCandles,
                bbUpper = bollinger.map { it?.upper ?: Double.NaN },
                bbMiddle = bollinger.map { it?.middle ?: Double.NaN },
                bbLower = bollinger.map { it?.lower ?: Double.NaN },
                adx = indicators.map { it.adx ?: Double.NaN },
                plusDi = indicators.map { it.plusDi ?: Double.NaN },
                minusDi = indicators.map { it.minusDi ?: Double.NaN },
                mfiBProduct = indicators.map { it.mfiBProduct ?: Double.NaN },
                rsi = indicators.map { it.rsi ?: Double.NaN },
                bbVisible = settings.bbEnabled,
                dmiVisible = settings.dmiEnabled,
                mfiBVisible = settings.mfiBEnabled,
                rsiVisible = settings.rsiEnabled,
                volumeVisible = settings.volumeEnabled,
                lastClose = lastClose,
                events = eventMarkers,
                volumes = volumes,
                volumeAverage = volumeAverage,
                volumeFlags = volumeFlags,
                focus = focus,
                adxThreshold = settings.adxThreshold,
                dark = darkTheme,
                full = full,
                tailStart = if (previous == null) 0 else maxOf(0, previous.size - 1),
            ),
        )
        host.bridge.call("App.update($payload)")
        sent.candles = lwcCandles
        sent.settings = settings
    }

    // Restore the last zoom of this timeframe, or show the latest 80 candles. Reset is one-shot.
    val appliedViewport = remember { AppliedViewport() }
    LaunchedEffect(resetRequest, readyCount, lwcCandles.size) {
        if (readyCount == 0 || lwcCandles.isEmpty()) return@LaunchedEffect
        val interval = ordered.lastOrNull()?.interval ?: return@LaunchedEffect
        val resetNow = resetRequest != appliedViewport.lastReset
        if (resetNow) appliedViewport.lastReset = resetRequest
        val key = "$readyCount:${interval.name}:${if (resetNow) resetRequest else -1}"
        if (appliedViewport.key == key) return@LaunchedEffect
        appliedViewport.key = key
        val saved = if (resetNow) null else loadViewport(context, interval)
        if (saved != null) {
            host.bridge.call("App.setViewport(${saved.first}, ${saved.second})")
        } else {
            val range = initialRange(lwcCandles.size)
            if (!range.isEmpty()) {
                host.bridge.call("App.setViewport(${range.first}, ${range.last + 1})")
            }
        }
    }
}
