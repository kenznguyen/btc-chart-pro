package com.kenznguyen.btcchart.strategy

import com.kenznguyen.btcchart.domain.Candle
import org.json.JSONArray
import org.json.JSONObject

/**
 * Replays every closed M15 candle from a fresh state so the chart can label past signals.
 * The alert service keeps its own persisted state; this helper never reads or writes it.
 */
internal fun backfillStrategyEvents(
    m15: List<Candle>,
    h1: List<Candle>,
    config: StrategyConfig = StrategyConfig(),
): List<StrategyEvent> =
    StrategyEngine(config).processClosedCandles(m15, h1, StrategyState()).second

/** Chart labels come from both the service's real state and the fresh replay. */
internal fun mergeStrategyEvents(
    persisted: List<StrategyEvent>,
    backfilled: List<StrategyEvent>,
): List<StrategyEvent> = (persisted + backfilled)
    .groupBy { it.dedupeKey }
    .values
    .map { events -> events.firstOrNull { it.source != null } ?: events.first() }
    .sortedBy { it.candleTime }

internal fun shouldBackfill(lastProcessed: Long, latestClosed: Long): Boolean =
    latestClosed > 0L && latestClosed != lastProcessed

/** Chart-only cache so labels are available immediately on app open, before the replay runs. */
internal fun encodeEventCache(latestClosed: Long, events: List<StrategyEvent>): String {
    val array = JSONArray()
    events.take(MAX_CACHE_EVENTS).forEach { e ->
        array.put(JSONObject()
            .put("kind", e.kind)
            .put("side", e.side ?: JSONObject.NULL)
            .put("price", e.price)
            .put("candleTime", e.candleTime)
            .put("roePct", e.roePct ?: JSONObject.NULL)
            .put("note", e.note)
            .put("netPnl", e.netPnl ?: JSONObject.NULL)
            .put("fees", e.fees ?: JSONObject.NULL)
            .put("groupKey", e.groupKey)
            .put("source", e.source ?: JSONObject.NULL))
    }
    return JSONObject()
        .put("version", CACHE_VERSION)
        .put("latestClosed", latestClosed)
        .put("events", array)
        .toString()
}

internal fun decodeEventCache(raw: String?): Pair<Long, List<StrategyEvent>>? = try {
    if (raw.isNullOrBlank()) null
    else {
        val root = JSONObject(raw)
        val latest = root.optLong("latestClosed", 0L)
        if (root.optInt("version", 0) != CACHE_VERSION || latest <= 0L) null
        else {
            val array = root.optJSONArray("events") ?: JSONArray()
            val events = (0 until array.length()).mapNotNull { i ->
                val e = array.optJSONObject(i) ?: return@mapNotNull null
                StrategyEvent(
                    kind = e.optString("kind"),
                    side = e.optString("side").takeUnless { it == "null" || it.isBlank() },
                    price = e.optDouble("price"),
                    candleTime = e.optLong("candleTime"),
                    roePct = if (e.isNull("roePct")) null else e.optDouble("roePct"),
                    note = e.optString("note"),
                    netPnl = if (e.isNull("netPnl")) null else e.optDouble("netPnl"),
                    fees = if (e.isNull("fees")) null else e.optDouble("fees"),
                    groupKey = e.optString("groupKey"),
                    source = if (e.isNull("source")) null else
                        e.optString("source").takeIf { it == "RSI" || it == "MFI" },
                )
            }
            latest to events
        }
    }
} catch (_: Exception) {
    null
}

private const val MAX_CACHE_EVENTS = 60
private const val CACHE_VERSION = 2
