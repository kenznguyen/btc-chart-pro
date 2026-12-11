package com.kenznguyen.btcchart.data.binance

import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray

internal fun parseFundingRates(json: String): Map<Long, Double> = try {
    val array = JSONArray(json)
    (0 until array.length()).mapNotNull { i ->
        val item = array.optJSONObject(i) ?: return@mapNotNull null
        val time = item.optLong("fundingTime", 0L)
        val rate = item.optString("fundingRate").toDoubleOrNull() ?: return@mapNotNull null
        if (time > 0L) time to rate else null
    }.toMap()
} catch (_: Exception) {
    emptyMap()
}

internal fun fetchFundingRates(
    client: OkHttpClient,
    symbol: String,
    startMs: Long,
    endMs: Long,
): Map<Long, Double> {
    val out = mutableMapOf<Long, Double>()
    var cursor = startMs
    while (cursor < endMs) {
        val url = HttpUrl.Builder()
            .scheme("https")
            .host("fapi.binance.com")
            .addPathSegments("fapi/v1/fundingRate")
            .addQueryParameter("symbol", symbol)
            .addQueryParameter("startTime", cursor.toString())
            .addQueryParameter("endTime", endMs.toString())
            .addQueryParameter("limit", "1000")
            .build()
        val body = client.newCall(Request.Builder().url(url).build()).execute().use {
            if (!it.isSuccessful) return out
            it.body?.string()
        } ?: return out
        val page = parseFundingRates(body)
        if (page.isEmpty()) return out
        out.putAll(page)
        val lastTime = page.keys.maxOrNull() ?: return out
        if (page.size < 1000) return out
        cursor = lastTime + 1
    }
    return out
}
