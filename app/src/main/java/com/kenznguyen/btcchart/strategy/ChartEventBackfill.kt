package com.kenznguyen.btcchart.strategy

import com.kenznguyen.btcchart.domain.Candle
import org.json.JSONArray
import org.json.JSONObject

/**
 * Replays every closed M15 candle from a fresh state so the chart can label past signals.
 * The alert service keeps its own persisted state; this helper never reads or writes it.
 */
internal fun backfillStrategyRun(
    m15: List<Candle>,
    h1: List<Candle>,
    config: StrategyConfig = StrategyConfig(),
): Pair<StrategyState, List<StrategyEvent>> =
    StrategyEngine(config).processClosedCandles(m15, h1, StrategyState())

internal data class ChartBackfillRun(
    val state: StrategyState,
    val events: List<StrategyEvent>,
    val tradeInfos: List<ChartTradeInfo>,
    val stats: List<StrategySourceStats> = emptyList(),
    val equityCurve: List<Pair<Long, Double>> = emptyList(),
    val fundingBySource: Map<String, Double> = emptyMap(),
    val walkForward: List<WalkForwardWindow> = emptyList(),
)

internal data class WalkForwardWindow(
    val start: Long,
    val end: Long,
    val totalEvents: Int,
    val entries: Int,
    val closes: Int,
    val wins: Int,
    val netPnl: Double,
    val feesPaid: Double,
    val fundingPaid: Double,
    val finalBalance: Double,
    val maxDrawdown: Double,
)

internal fun walkForwardRuns(
    m15: List<Candle>,
    h1: List<Candle>,
    config: StrategyConfig = StrategyConfig(),
    fundingRatesByTime: Map<Long, Double> = emptyMap(),
    windowMs: Long = 30L * 24 * 60 * 60 * 1000,
): List<WalkForwardWindow> {
    if (m15.isEmpty() || windowMs <= 0L) return emptyList()
    val engine = StrategyEngine(config)
    val windows = mutableListOf<WalkForwardWindow>()
    var start = m15.first().openTime
    val last = m15.last().openTime
    while (start <= last) {
        val end = start + windowMs
        val subM15 = m15.filter { it.openTime in start until end }
        if (subM15.isNotEmpty()) {
            val subH1 = h1.filter { it.openTime < end }
            val result = engine.processInternal(subM15, subH1, StrategyState(), fundingRatesByTime)
            val stats = buildStrategyStats(result.events, result.fundingBySource)
            windows += WalkForwardWindow(
                start = start,
                end = end,
                totalEvents = result.events.size,
                entries = stats.sumOf { it.entries },
                closes = stats.sumOf { it.closes },
                wins = stats.sumOf { it.wins },
                netPnl = stats.sumOf { it.netPnl },
                feesPaid = stats.sumOf { it.feesPaid },
                fundingPaid = result.fundingBySource.values.sum(),
                finalBalance = result.state.balance,
                maxDrawdown = maxDrawdown(result.equityCurve),
            )
        }
        start = end
    }
    return windows
}

internal fun backfillChartRun(
    m15: List<Candle>,
    h1: List<Candle>,
    config: StrategyConfig = StrategyConfig(),
    fundingRatesByTime: Map<Long, Double> = emptyMap(),
): ChartBackfillRun {
    val snapshots = mutableMapOf<String, StrategyPosition>()
    val result = StrategyEngine(config).processInternal(
        m15, h1, StrategyState(), fundingRatesByTime,
    ) { _, _, after ->
        after.positions.forEach { snapshots[it.groupKey] = it }
    }
    return ChartBackfillRun(
        result.state,
        result.events,
        buildChartTradeInfos(result.events, snapshots, result.state.positions),
        buildStrategyStats(result.events, result.fundingBySource),
        result.equityCurve,
        result.fundingBySource,
        walkForwardRuns(m15, h1, config, fundingRatesByTime),
    )
}

/** Chart labels come from both the service's real state and the fresh replay. */
internal fun mergeStrategyEvents(
    persisted: List<StrategyEvent>,
    backfilled: List<StrategyEvent>,
): List<StrategyEvent> {
    val merged = (persisted + backfilled)
        .groupBy { it.dedupeKey }
        .values
        .map { events -> events.firstOrNull { it.source != null } ?: events.first() }
        .sortedBy { it.candleTime }
    val entryBuckets = mutableSetOf<Long>()
    return merged.filter { event ->
        !event.kind.endsWith(" ENTRY") ||
            entryBuckets.add(event.candleTime - event.candleTime % 3_600_000L)
    }
}

internal fun shouldBackfill(lastProcessed: Long, latestClosed: Long): Boolean =
    latestClosed > 0L && latestClosed != lastProcessed

internal data class ChartEventCache(
    val latestClosed: Long,
    val events: List<StrategyEvent>,
    val stats: List<StrategySourceStats> = emptyList(),
    val equityCurve: List<Pair<Long, Double>> = emptyList(),
    val tradeInfos: List<ChartTradeInfo> = emptyList(),
    val walkForward: List<WalkForwardWindow> = emptyList(),
)

internal fun encodeEventCache(
    latestClosed: Long,
    events: List<StrategyEvent>,
    stats: List<StrategySourceStats> = emptyList(),
    equityCurve: List<Pair<Long, Double>> = emptyList(),
    tradeInfos: List<ChartTradeInfo> = emptyList(),
    walkForward: List<WalkForwardWindow> = emptyList(),
): String {
    val array = JSONArray()
    events.takeLast(MAX_CACHE_EVENTS).forEach { e ->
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
    val statsArray = JSONArray()
    stats.forEach { s ->
        statsArray.put(JSONObject()
            .put("source", s.source)
            .put("entries", s.entries)
            .put("closes", s.closes)
            .put("wins", s.wins)
            .put("netPnl", s.netPnl)
            .put("feesPaid", s.feesPaid)
            .put("fundingPaid", s.fundingPaid))
    }
    val equityArray = JSONArray()
    equityCurve.takeLast(500).forEach { (time, equity) -> equityArray.put(JSONArray().put(time).put(equity)) }
    val infosArray = JSONArray()
    tradeInfos.forEach { info ->
        infosArray.put(JSONObject()
            .put("groupKey", info.groupKey)
            .put("source", info.source ?: JSONObject.NULL)
            .put("side", info.side ?: JSONObject.NULL)
            .put("open", info.open)
            .put("entryTime", info.entryTime ?: JSONObject.NULL)
            .put("entryPrice", info.entryPrice ?: JSONObject.NULL)
            .put("avgEntry", info.avgEntry ?: JSONObject.NULL)
            .put("qty", info.qty ?: JSONObject.NULL)
            .put("initialMargin", info.initialMargin ?: JSONObject.NULL)
            .put("dcaMargin", info.dcaMargin ?: JSONObject.NULL)
            .put("exitTime", info.exitTime ?: JSONObject.NULL)
            .put("exitPrice", info.exitPrice ?: JSONObject.NULL)
            .put("exitKind", info.exitKind ?: JSONObject.NULL)
            .put("netPnl", info.netPnl ?: JSONObject.NULL)
            .put("fees", info.fees ?: JSONObject.NULL)
            .put("roePct", info.roePct ?: JSONObject.NULL))
    }
    val walkArray = JSONArray()
    walkForward.forEach { w ->
        walkArray.put(JSONObject()
            .put("start", w.start)
            .put("end", w.end)
            .put("totalEvents", w.totalEvents)
            .put("entries", w.entries)
            .put("closes", w.closes)
            .put("wins", w.wins)
            .put("netPnl", w.netPnl)
            .put("feesPaid", w.feesPaid)
            .put("fundingPaid", w.fundingPaid)
            .put("finalBalance", w.finalBalance)
            .put("maxDrawdown", w.maxDrawdown))
    }
    return JSONObject()
        .put("version", CACHE_VERSION)
        .put("latestClosed", latestClosed)
        .put("events", array)
        .put("stats", statsArray)
        .put("equityCurve", equityArray)
        .put("tradeInfos", infosArray)
        .put("walkForward", walkArray)
        .toString()
}

internal fun decodeEventCache(raw: String?): ChartEventCache? = try {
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
            val statsArray = root.optJSONArray("stats") ?: JSONArray()
            val stats = (0 until statsArray.length()).mapNotNull { i ->
                val s = statsArray.optJSONObject(i) ?: return@mapNotNull null
                StrategySourceStats(
                    source = s.optString("source"),
                    entries = s.optInt("entries"),
                    closes = s.optInt("closes"),
                    wins = s.optInt("wins"),
                    netPnl = s.optDouble("netPnl"),
                    feesPaid = s.optDouble("feesPaid"),
                    fundingPaid = s.optDouble("fundingPaid"),
                )
            }
            val equityArray = root.optJSONArray("equityCurve") ?: JSONArray()
            val equity = (0 until equityArray.length()).mapNotNull { i ->
                val point = equityArray.optJSONArray(i) ?: return@mapNotNull null
                point.optLong(0) to point.optDouble(1)
            }
            val infosArray = root.optJSONArray("tradeInfos") ?: JSONArray()
            val infos = (0 until infosArray.length()).mapNotNull { i ->
                val info = infosArray.optJSONObject(i) ?: return@mapNotNull null
                fun nullableLong(key: String): Long? =
                    if (info.isNull(key)) null else info.optLong(key)
                fun nullableDouble(key: String): Double? =
                    if (info.isNull(key)) null else info.optDouble(key).takeIf { it.isFinite() }
                fun nullableText(key: String): String? =
                    if (info.isNull(key)) null else info.optString(key).takeUnless { it == "null" || it.isBlank() }
                ChartTradeInfo(
                    groupKey = info.optString("groupKey"),
                    source = nullableText("source"),
                    side = nullableText("side"),
                    open = info.optBoolean("open", false),
                    entryTime = nullableLong("entryTime"),
                    entryPrice = nullableDouble("entryPrice"),
                    avgEntry = nullableDouble("avgEntry"),
                    qty = nullableDouble("qty"),
                    initialMargin = nullableDouble("initialMargin"),
                    dcaMargin = nullableDouble("dcaMargin"),
                    exitTime = nullableLong("exitTime"),
                    exitPrice = nullableDouble("exitPrice"),
                    exitKind = nullableText("exitKind"),
                    netPnl = nullableDouble("netPnl"),
                    fees = nullableDouble("fees"),
                    roePct = nullableDouble("roePct"),
                )
            }
            val walkArray = root.optJSONArray("walkForward") ?: JSONArray()
            val walk = (0 until walkArray.length()).mapNotNull { i ->
                val w = walkArray.optJSONObject(i) ?: return@mapNotNull null
                WalkForwardWindow(
                    start = w.optLong("start"),
                    end = w.optLong("end"),
                    totalEvents = w.optInt("totalEvents"),
                    entries = w.optInt("entries"),
                    closes = w.optInt("closes"),
                    wins = w.optInt("wins"),
                    netPnl = w.optDouble("netPnl"),
                    feesPaid = w.optDouble("feesPaid"),
                    fundingPaid = w.optDouble("fundingPaid"),
                    finalBalance = w.optDouble("finalBalance"),
                    maxDrawdown = w.optDouble("maxDrawdown"),
                )
            }
            ChartEventCache(latest, events, stats, equity, infos, walk)
        }
    }
} catch (_: Exception) {
    null
}

private const val MAX_CACHE_EVENTS = 60
private const val CACHE_VERSION = 5
