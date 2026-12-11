package com.kenznguyen.btcchart.chart.webview

import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView

/** Minimal two-way channel between the chart JS and Compose. JS callbacks land on the main thread. */
internal class LwcBridge(
    private val webView: WebView,
    private val onReady: () -> Unit,
    private val onError: (String) -> Unit,
    private val onOk: () -> Unit,
    private val onCrosshair: (Int) -> Unit,
    private val onViewport: (Double, Double) -> Unit,
    private val onFullscreen: (String) -> Unit = {},
    private val onChartClick: (Long) -> Unit = {},
    private val onChartMarkerClick: (List<String>) -> Unit = {},
) {
    private val handler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun ready() {
        handler.post(onReady)
    }

    @JavascriptInterface
    fun error(message: String) {
        handler.post { onError(message) }
    }

    @JavascriptInterface
    fun ok() {
        handler.post(onOk)
    }

    @JavascriptInterface
    fun crosshair(index: Int) {
        handler.post { onCrosshair(index) }
    }

    @JavascriptInterface
    fun viewport(from: Double, to: Double) {
        handler.post { onViewport(from, to) }
    }

    /** [pane] is "price", "dmi" or "mfib" depending on which pane was double-tapped. */
    @JavascriptInterface
    fun fullscreen(pane: String) {
        handler.post { onFullscreen(pane) }
    }

    @JavascriptInterface
    fun chartClick(timeSeconds: Long) {
        handler.post { onChartClick(timeSeconds) }
    }

    @JavascriptInterface
    fun chartClickMarker(groupKeysCsv: String) {
        val keys = groupKeysCsv.split(",").filter { it.isNotBlank() }
        handler.post { onChartMarkerClick(keys) }
    }

    fun call(script: String) {
        webView.evaluateJavascript(script, null)
    }
}
