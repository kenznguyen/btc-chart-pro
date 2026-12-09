package com.kenznguyen.btcchart.data.binance

import org.json.JSONArray
import org.json.JSONObject

/**
 * The only place that touches Android's org.json. Parsing failures become empty/null values
 * so the pure mapper never has to know about JSON exceptions.
 */
object BinanceJson {

    fun restKlines(json: String): List<List<Any?>>? = runCatching {
        val rows = JSONArray(json)
        (0 until rows.length()).map { index ->
            rows.optJSONArray(index)?.toValues() ?: emptyList()
        }
    }.getOrNull()

    fun webSocketKline(json: String): WsKlineDto? = runCatching {
        val event = JSONObject(json)
        val k = event.optJSONObject("k") ?: return@runCatching null
        WsKlineDto(
            symbol = k.value("s"),
            interval = k.value("i"),
            openTime = k.value("t"),
            closeTime = k.value("T"),
            open = k.value("o"),
            high = k.value("h"),
            low = k.value("l"),
            close = k.value("c"),
            volume = k.value("v"),
            isClosed = k.value("x"),
        )
    }.getOrNull()

    private fun JSONObject.value(key: String): Any? =
        if (has(key)) opt(key).takeUnless { it === JSONObject.NULL } else null

    private fun JSONArray.toValues(): List<Any?> =
        (0 until length()).map { index ->
            when (val value = opt(index)) {
                JSONObject.NULL -> null
                is JSONArray -> value.toValues()
                else -> value
            }
        }
}
