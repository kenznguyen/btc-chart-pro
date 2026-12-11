package com.kenznguyen.btcchart.strategy

import com.kenznguyen.btcchart.domain.Candle
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/** One pyramiding group: an Entry plus the DCA orders attached to that Entry. */
data class StrategyPosition(
    val side: String, val qty: Double, val avgEntry: Double,
    val initialMargin: Double, val dcaMargin: Double, val entryNotional: Double,
    val entryTime: Long, val dcaUsed: Boolean,
    val id: Long = 0L, val source: String = "MFI",
) {
    val reservedMargin: Double get() = initialMargin + dcaMargin
    val groupKey: String get() = "g${if (id != 0L) id else entryTime}"
}

data class StrategyEvent(
    val kind: String, val side: String?, val price: Double, val candleTime: Long,
    val roePct: Double? = null, val note: String = "",
    val netPnl: Double? = null, val fees: Double? = null,
    val groupKey: String = "", val source: String? = null,
) {
    val dedupeKey: String get() = kind + ":" + candleTime + ":" + groupKey
}

data class PendingOrder(
    val kind: String,
    val groupKey: String = "",
    val side: String = "",
    val source: String? = null,
    val margin: Double = 0.0,
    val addMargin: Double = 0.0,
    val signalTime: Long = 0L,
    val fillPrice: Double = 0.0,
)

data class StrategyState(
    val balance: Double = 100.0,
    val positions: List<StrategyPosition> = emptyList(),
    val lastProcessedOpenTime: Long = 0L,
    val recentEvents: List<StrategyEvent> = emptyList(),
    val lastEntryOpenTime: Long = 0L,
    val pendingOrders: List<PendingOrder> = emptyList(),
    val equityCurve: List<Pair<Long, Double>> = emptyList(),
    val fundingPaidBySource: Map<String, Double> = emptyMap(),
) {
    val totalReservedMargin: Double get() = positions.sumOf { it.reservedMargin }

    fun toJson(): String {
        val root = JSONObject().put("balance", balance).put("lastProcessedOpenTime", lastProcessedOpenTime)
            .put("lastEntryOpenTime", lastEntryOpenTime)
        val array = JSONArray()
        positions.forEach { p ->
            array.put(JSONObject()
                .put("id", p.id).put("side", p.side).put("qty", p.qty).put("avgEntry", p.avgEntry)
                .put("initialMargin", p.initialMargin).put("dcaMargin", p.dcaMargin)
                .put("entryNotional", p.entryNotional).put("entryTime", p.entryTime).put("dcaUsed", p.dcaUsed)
                .put("source", p.source))
        }
        root.put("positions", array)
        val events = JSONArray()
        recentEvents.take(30).forEach { e ->
            events.put(JSONObject().put("kind", e.kind).put("side", e.side ?: JSONObject.NULL)
                .put("price", e.price).put("candleTime", e.candleTime)
                .put("roePct", e.roePct ?: JSONObject.NULL).put("note", e.note)
                .put("netPnl", e.netPnl ?: JSONObject.NULL).put("fees", e.fees ?: JSONObject.NULL)
                .put("groupKey", e.groupKey).put("source", e.source ?: JSONObject.NULL))
        }
        root.put("recentEvents", events)
        val pending = JSONArray()
        pendingOrders.forEach { o ->
            pending.put(JSONObject()
                .put("kind", o.kind).put("groupKey", o.groupKey).put("side", o.side)
                .put("source", o.source ?: JSONObject.NULL)
                .put("margin", o.margin).put("addMargin", o.addMargin)
                .put("signalTime", o.signalTime).put("fillPrice", o.fillPrice))
        }
        root.put("pendingOrders", pending)
        val curve = JSONArray()
        equityCurve.forEach { (time, equity) -> curve.put(JSONArray().put(time).put(equity)) }
        root.put("equityCurve", curve)
        val funding = JSONObject()
        fundingPaidBySource.forEach { (source, paid) -> funding.put(source, paid) }
        return root.put("fundingPaidBySource", funding).toString()
    }

    companion object {
        fun fromJson(raw: String?): StrategyState = try {
            if (raw.isNullOrBlank()) StrategyState() else {
                val root = JSONObject(raw)
                val positions = mutableListOf<StrategyPosition>()
                root.optJSONArray("positions")?.let { array ->
                    (0 until array.length()).mapNotNull { i -> parsePosition(array.optJSONObject(i) ?: return@mapNotNull null) }
                        .forEach { positions += it }
                }
                val arr = root.optJSONArray("recentEvents") ?: JSONArray()
                val events = (0 until arr.length()).mapNotNull { i ->
                    val e = arr.optJSONObject(i) ?: return@mapNotNull null
                    StrategyEvent(e.optString("kind"), e.optString("side").takeUnless { it == "null" || it.isBlank() },
                        e.optDouble("price"), e.optLong("candleTime"),
                        if (e.isNull("roePct")) null else e.optDouble("roePct"), e.optString("note"),
                        if (e.isNull("netPnl")) null else e.optDouble("netPnl"),
                        if (e.isNull("fees")) null else e.optDouble("fees"),
                        e.optString("groupKey"),
                        if (e.isNull("source")) null else
                            e.optString("source").takeIf { it == "RSI" || it == "MFI" })
                }
                val pendingArray = root.optJSONArray("pendingOrders") ?: JSONArray()
                val pendings = (0 until pendingArray.length()).mapNotNull { i ->
                    val o = pendingArray.optJSONObject(i) ?: return@mapNotNull null
                    PendingOrder(
                        kind = o.optString("kind"),
                        groupKey = o.optString("groupKey"),
                        side = o.optString("side"),
                        source = if (o.isNull("source")) null else
                            o.optString("source").takeIf { it == "RSI" || it == "MFI" },
                        margin = o.optDouble("margin"),
                        addMargin = o.optDouble("addMargin"),
                        signalTime = o.optLong("signalTime"),
                        fillPrice = o.optDouble("fillPrice", 0.0),
                    )
                }
                val curveArray = root.optJSONArray("equityCurve") ?: JSONArray()
                val curve = (0 until curveArray.length()).mapNotNull { i ->
                    val point = curveArray.optJSONArray(i) ?: return@mapNotNull null
                    point.optLong(0) to point.optDouble(1)
                }
                val fundingObject = root.optJSONObject("fundingPaidBySource") ?: JSONObject()
                val funding = mutableMapOf<String, Double>()
                fundingObject.keys().forEach { key -> funding[key] = fundingObject.optDouble(key) }
                StrategyState(root.optDouble("balance", 100.0), positions,
                    root.optLong("lastProcessedOpenTime", 0L), events,
                    root.optLong("lastEntryOpenTime", 0L), pendings, curve, funding)
            }
        } catch (_: Exception) { StrategyState() }

        private fun parsePosition(x: JSONObject?): StrategyPosition? = x?.let {
            val side = it.optString("side")
            if (side != "LONG" && side != "SHORT") return null
            val qty = it.optDouble("qty", 0.0)
            val avgEntry = it.optDouble("avgEntry", 0.0)
            if (!qty.isFinite() || qty <= 0.0 || !avgEntry.isFinite() || avgEntry <= 0.0) return null
            val entryTime = it.optLong("entryTime", 0L)
            StrategyPosition(side, qty, avgEntry,
                it.optDouble("initialMargin", 0.0).takeIf { v -> v.isFinite() && v >= 0.0 } ?: 0.0,
                it.optDouble("dcaMargin", 0.0).takeIf { v -> v.isFinite() && v >= 0.0 } ?: 0.0,
                it.optDouble("entryNotional", 0.0).takeIf { v -> v.isFinite() && v >= 0.0 } ?: 0.0,
                entryTime, it.optBoolean("dcaUsed", false),
                it.optLong("id", entryTime),
                it.optString("source").takeIf { s -> s == "RSI" || s == "MFI" } ?: "MFI")
        }
    }
}

data class IndicatorPoint(
    val rsi: Double? = null,
    val adx: Double? = null,
    val plusDi: Double? = null,
    val minusDi: Double? = null,
    val mfiScaled: Double? = null,
    val pricePercentB: Double? = null,
    val mfiBProduct: Double? = null
)

data class StrategyConfig(
    val leverage: Double = 13.0, val rsiLength: Int = 14, val dmiLength: Int = 14,
    val adxSmoothing: Int = 14, val h1AdxEntry: Double = 20.0, val mfiEntryH1Adx: Double = 30.0,
    val longRsiEntry: Double = 30.0, val shortRsiEntry: Double = 70.0,
    val longRsiTp: Double = 76.0, val shortRsiTp: Double = 24.0, val tpRoe: Double = 5.0,
    val mfiLeverage: Double = 13.0, val fundingRatePer8h: Double = 0.0001,
    val dcaRoe: Double = -20.0, val dcaAdx: Double = 45.0,
    val shortDcaRsi: Double = 80.0, val longDcaRsi: Double = 20.0,
    val softSlRoe: Double = -35.0, val emergencySlRoe: Double = -90.0,
    val softSlAdx: Double = 35.0, val entryMarginPct: Double = 0.10,
    val dcaMarginRatio: Double = 1.00, val feeRate: Double = 0.0005,
    val slippageBps: Double = 5.0, val maxPyramidGroups: Int = 10,
    val maxGroupsPerStrategy: Int = 1
)

internal fun entrySource(rsiHit: Boolean, mfiHit: Boolean): String? = when {
    rsiHit -> "RSI"
    mfiHit -> "MFI"
    else -> null
}

internal fun canOpenForSource(
    source: String,
    groups: List<StrategyPosition>,
    pendingEntries: List<PendingOrder>,
    maxPerStrategy: Int,
): Boolean {
    val openCount = groups.count { it.source == source } +
        pendingEntries.count { it.kind == "ENTRY" && it.source == source }
    return openCount < maxPerStrategy
}

internal fun canOpenEntry(lastEntryOpenTime: Long, candleOpenTime: Long): Boolean =
    candleOpenTime - candleOpenTime % 3_600_000L !=
        lastEntryOpenTime - lastEntryOpenTime % 3_600_000L

/** Signal-only implementation of the Python bot/backtest rules. Never places orders. */
class StrategyEngine(val config: StrategyConfig = StrategyConfig()) {
    fun indicatorSeries(candles: List<Candle>): List<IndicatorPoint> {
        val n = candles.size
        if (n == 0) return emptyList()
        val delta = (0 until n).map { if (it == 0) null else candles[it].close - candles[it - 1].close }
        val gain = delta.map { it?.let { v -> max(v, 0.0) } }
        val loss = delta.map { it?.let { v -> max(-v, 0.0) } }
        val avgGain = rma(gain, config.rsiLength)
        val avgLoss = rma(loss, config.rsiLength)
        val rsi = (0 until n).map { i ->
            val g = avgGain[i]; val l = avgLoss[i]
            if (g == null || l == null) null else if (l == 0.0 && g > 0.0) 100.0
            else if (l == 0.0 && g == 0.0) 50.0 else 100.0 - 100.0 / (1.0 + g / l)
        }
        val tr = (0 until n).map { i ->
            val c = candles[i]
            if (i == 0) c.high - c.low else {
                val pc = candles[i - 1].close
                max(c.high - c.low, max(abs(c.high - pc), abs(c.low - pc)))
            }
        }
        val plusDm = (0 until n).map { i ->
            if (i == 0) 0.0 else {
                val up = candles[i].high - candles[i - 1].high
                val down = candles[i - 1].low - candles[i].low
                if (up > down && up > 0.0) up else 0.0
            }
        }
        val minusDm = (0 until n).map { i ->
            if (i == 0) 0.0 else {
                val up = candles[i].high - candles[i - 1].high
                val down = candles[i - 1].low - candles[i].low
                if (down > up && down > 0.0) down else 0.0
            }
        }
        val atr = rma(tr, config.dmiLength)
        val sp = rma(plusDm, config.dmiLength)
        val sm = rma(minusDm, config.dmiLength)
        val pdi = (0 until n).map { i ->
            val a = atr[i]; val p = sp[i]
            if (a == null || p == null || a == 0.0) null else 100.0 * p / a
        }
        val mdi = (0 until n).map { i ->
            val a = atr[i]; val m = sm[i]
            if (a == null || m == null || a == 0.0) null else 100.0 * m / a
        }
        val dx = (0 until n).map { i ->
            val p = pdi[i]; val m = mdi[i]
            if (p == null || m == null || p + m == 0.0) null else 100.0 * abs(p - m) / (p + m)
        }
        val adx = rma(dx, config.adxSmoothing)

        // MFI(14) and price %B on HLC3 for the chart pane only.
        val source = candles.map { (it.high + it.low + it.close) / 3.0 }
        val mfiScaled = MutableList<Double?>(n) { null }
        for (i in 14 until n) {
            var positiveFlow = 0.0
            var negativeFlow = 0.0
            for (j in (i - 13)..i) {
                if (j == 0) continue
                val flow = source[j] * candles[j].volume
                when {
                    source[j] > source[j - 1] -> positiveFlow += flow
                    source[j] < source[j - 1] -> negativeFlow += flow
                }
            }
            val totalFlow = positiveFlow + negativeFlow
            val mfi = if (totalFlow <= 0.0) 50.0 else 100.0 * positiveFlow / totalFlow
            mfiScaled[i] = (mfi - 20.0) / (80.0 - 20.0)
        }
        val pricePercentB = MutableList<Double?>(n) { null }
        for (i in 19 until n) {
            val window = source.subList(i - 19, i + 1)
            val mean = window.average()
            val variance = window.map { (it - mean) * (it - mean) }.average()
            val deviation = 2.0 * kotlin.math.sqrt(variance)
            val upper = mean + deviation
            val lower = mean - deviation
            pricePercentB[i] = if (upper - lower <= 1e-12) 0.5 else (source[i] - lower) / (upper - lower)
        }
        val mfiBProduct = MutableList<Double?>(n) { i ->
            val mfi = mfiScaled[i]
            val bbp = pricePercentB[i]
            if (mfi == null || bbp == null) null
            else when {
                mfi > 0.5 && bbp > 0.5 -> minOf(mfi, bbp)
                mfi < 0.5 && bbp < 0.5 -> maxOf(mfi, bbp)
                else -> (mfi + bbp) / 2.0
            }
        }
        return (0 until n).map {
            IndicatorPoint(rsi[it], adx[it], pdi[it], mdi[it],
                mfiScaled[it], pricePercentB[it], mfiBProduct[it])
        }
    }

    /**
     * Evaluates each newly closed M15 candle. Positions are pyramiding groups: all groups share
     * one direction; every exit (Emergency, Soft, TP) closes only the groups that qualify.
     */
    fun processClosedCandles(
        m15: List<Candle>, h1: List<Candle>, oldState: StrategyState,
        fundingRatesByTime: Map<Long, Double> = emptyMap(),
        onCandle: ((Candle, StrategyState, StrategyState) -> Unit)? = null
    ): Pair<StrategyState, List<StrategyEvent>> =
        processInternal(m15, h1, oldState, fundingRatesByTime, onCandle).let { it.state to it.events }

    internal data class ProcessResult(
        val state: StrategyState,
        val events: List<StrategyEvent>,
        val fundingBySource: Map<String, Double>,
        val equityCurve: List<Pair<Long, Double>>,
    )

    internal fun processInternal(
        m15: List<Candle>, h1: List<Candle>, oldState: StrategyState,
        fundingRatesByTime: Map<Long, Double> = emptyMap(),
        onCandle: ((Candle, StrategyState, StrategyState) -> Unit)? = null
    ): ProcessResult {
        val candles = m15.filter { it.isClosed }.sortedBy { it.openTime }
        val hours = h1.filter { it.isClosed }.sortedBy { it.openTime }
        if (candles.size < 2) return ProcessResult(oldState, emptyList(), emptyMap(), emptyList())
        val mi = indicatorSeries(candles)
        val hi = indicatorSeries(hours)
        var state = oldState
        val emitted = mutableListOf<StrategyEvent>()
        val fundingBySource = oldState.fundingPaidBySource.toMutableMap()
        val equityCurve = oldState.equityCurve.toMutableList()
        var hidx = 0

        for (i in candles.indices) {
            val c = candles[i]
            if (c.openTime <= state.lastProcessedOpenTime || i == 0) continue
            val stateBeforeCandle = state
            var groups = state.positions.toMutableList()
            val pendingQueue = state.pendingOrders.toMutableList()
            state = state.copy(pendingOrders = emptyList())

            fun closeGroup(p: StrategyPosition, exit: Double, reason: String, roe: Double, eventTime: Long = c.openTime) {
                val gross = if (p.side == "LONG") (exit - p.avgEntry) * p.qty
                            else (p.avgEntry - exit) * p.qty
                val fees = (p.entryNotional + exit * p.qty) * config.feeRate
                val net = gross - fees
                val closedRoe = if (p.reservedMargin > 0.0) net / p.reservedMargin * 100.0 else 0.0
                state = state.copy(balance = max(0.0, state.balance + net))
                val eventRoe = if (reason.contains("SL")) closedRoe else roe
                val ev = StrategyEvent(reason, p.side, exit, eventTime, eventRoe,
                    "Nhóm ${p.groupKey} · PnL ròng ước tính " + String.format(Locale.US, "%.4f", net) +
                        " USDT; phí " + String.format(Locale.US, "%.4f", fees) + " USDT; ROE sau phí " +
                        String.format(Locale.US, "%.2f", closedRoe) + "%",
                    netPnl = net, fees = fees, groupKey = p.groupKey, source = p.source)
                emitted += ev
                state = addEvent(state, ev)
            }

            val fundingRate = fundingRatesByTime[c.openTime] ?: config.fundingRatePer8h
            if (c.openTime % 28_800_000L == 0L && groups.isNotEmpty() && fundingRate != 0.0) {
                var totalCost = 0.0
                groups.forEach { p ->
                    val cost = p.qty * c.open * fundingRate * if (p.side == "LONG") 1.0 else -1.0
                    totalCost += cost
                    val key = p.source ?: "?"
                    fundingBySource[key] = (fundingBySource[key] ?: 0.0) + cost
                }
                state = state.copy(balance = max(0.0, state.balance - totalCost))
            }

            val duePendings = pendingQueue.toList()
            pendingQueue.clear()
            duePendings.forEach { po ->
                when (po.kind) {
                    "ENTRY" -> {
                        val reference = po.fillPrice.takeIf { it > 0.0 } ?: c.open
                        val fillTime = if (po.fillPrice > 0.0) po.signalTime.takeIf { it > 0L } ?: c.openTime else c.openTime
                        val fill = executionFillPrice(reference, if (po.side == "LONG") "BUY" else "SELL")
                        val qty = po.margin * leverageFor(po.source) / fill
                        val created = StrategyPosition(
                            po.side, qty, fill, po.margin, 0.0, qty * fill,
                            fillTime, false, fillTime, po.source ?: "MFI",
                        )
                        groups += created
                        val ev = StrategyEvent("${po.side} ENTRY", po.side, fill, fillTime,
                            note = "Nhóm ${created.groupKey} · Margin mô phỏng " + String.format(Locale.US, "%.2f", po.margin) +
                                " USDT; giá khớp đã tính trượt giá; khối lượng " + String.format(Locale.US, "%.8f", qty) + " BTC",
                            groupKey = created.groupKey, source = po.source)
                        emitted += ev
                        state = addEvent(state, ev)
                    }
                    "TP" -> {
                        val index = groups.indexOfFirst { it.groupKey == po.groupKey }
                        if (index >= 0) {
                            val p = groups.removeAt(index)
                            val reference = po.fillPrice.takeIf { it > 0.0 } ?: c.open
                            val fillTime = if (po.fillPrice > 0.0) po.signalTime.takeIf { it > 0L } ?: c.openTime else c.openTime
                            val fill = executionFillPrice(
                                reference, if (p.side == "LONG") "SELL" else "BUY",
                            )
                            closeGroup(
                                p, fill, "TAKE PROFIT",
                                roeFor(p.side, p.avgEntry, reference, leverageFor(p.source)),
                                eventTime = fillTime,
                            )
                        }
                    }
                    "DCA" -> {
                        val index = groups.indexOfFirst { it.groupKey == po.groupKey }
                        if (index >= 0) {
                            val p = groups[index]
                            val leverage = leverageFor(p.source)
                            val reference = po.fillPrice.takeIf { it > 0.0 } ?: c.open
                            val fillTime = if (po.fillPrice > 0.0) po.signalTime.takeIf { it > 0L } ?: c.openTime else c.openTime
                            val fill = executionFillPrice(
                                reference, if (p.side == "LONG") "BUY" else "SELL",
                            )
                            val addQty = po.addMargin * leverage / fill
                            val qty = p.qty + addQty
                            val avg = (p.avgEntry * p.qty + fill * addQty) / qty
                            val updated = p.copy(
                                qty = qty, avgEntry = avg,
                                dcaMargin = p.dcaMargin + po.addMargin,
                                entryNotional = p.entryNotional + fill * addQty, dcaUsed = true,
                            )
                            groups[index] = updated
                            val roe = roeFor(p.side, p.avgEntry, reference, leverage)
                            val ev = StrategyEvent("DCA", p.side, fill, fillTime, roe,
                                "Nhóm ${p.groupKey} · DCA margin " + String.format(Locale.US, "%.2f", po.addMargin) +
                                    " USDT; đã tính trượt giá; giá vốn TB " + String.format(Locale.US, "%.2f", avg),
                                groupKey = p.groupKey, source = p.source)
                            emitted += ev
                            state = addEvent(state, ev)
                        }
                    }
                }
            }

            val prevRsi = mi[i - 1].rsi
            val rsi = mi[i].rsi
            val prevCombined = mi[i - 1].mfiBProduct
            val combined = mi[i].mfiBProduct
            val adx = mi[i].adx
            val hasRsi = prevRsi != null && rsi != null
            val hasCombined = prevCombined != null && combined != null

            val hourBucket = c.openTime - c.openTime % 3_600_000L
            while (hidx + 1 < hours.size && hours[hidx + 1].openTime < hourBucket) hidx++
            val hasPriorClosedHour = hours.getOrNull(hidx)?.openTime?.let { it < hourBucket } == true
            val hp = if (hasPriorClosedHour) hi.getOrNull(hidx)?.plusDi else null
            val hm = if (hasPriorClosedHour) hi.getOrNull(hidx)?.minusDi else null
            val ha = if (hasPriorClosedHour) hi.getOrNull(hidx)?.adx else null
            val hasHourIndicators = hp != null && hm != null && ha != null

            val rsiLongHit = hasHourIndicators && adx != null && hasRsi &&
                longEntrySignal(prevRsi!!, rsi!!, hp!!, hm!!, ha!!)
            val mfiLongHit = hasHourIndicators && adx != null && hasCombined &&
                longMfiEntrySignal(prevCombined!!, combined!!, hp!!, hm!!, ha!!)
            val rsiShortHit = hasHourIndicators && adx != null && hasRsi &&
                shortEntrySignal(prevRsi!!, rsi!!, hp!!, hm!!, ha!!)
            val mfiShortHit = hasHourIndicators && adx != null && hasCombined &&
                shortMfiEntrySignal(prevCombined!!, combined!!, hp!!, hm!!, ha!!)
            val longSource = entrySource(rsiLongHit, mfiLongHit)
            val shortSource = entrySource(rsiShortHit, mfiShortHit)
            val goLong = longSource != null
            val goShort = shortSource != null

            if (!hasRsi && groups.isEmpty()) {
                equityCurve += c.openTime to markToMarketEquity(state.balance, groups, c.close)
                state = state.copy(
                    positions = groups,
                    pendingOrders = pendingQueue.toList(),
                    lastProcessedOpenTime = c.openTime,
                    equityCurve = equityCurve.takeLast(500),
                    fundingPaidBySource = fundingBySource.toMap(),
                )
                onCandle?.invoke(c, stateBeforeCandle, state)
                continue
            }

            // 1. New pyramid group — same direction only, capped, with a cumulative margin guard.
            val side = if (goLong) "LONG" else if (goShort) "SHORT" else null
            val source = if (goLong) longSource else shortSource
            val equity = markToMarketEquity(state.balance, groups, c.close)
            val pendingEntries = pendingQueue.filter { it.kind == "ENTRY" }
            val pendingReserved = pendingQueue.sumOf { it.margin + it.addMargin }
            if (side != null && source != null && canOpenEntry(state.lastEntryOpenTime, c.openTime) &&
                canOpenForSource(source, groups, pendingEntries, config.maxGroupsPerStrategy) &&
                groups.size + pendingEntries.size < config.maxPyramidGroups && equity > 0.0 &&
                groups.all { it.side == side } && pendingEntries.all { it.side == side }) {
                val margin = state.balance * config.entryMarginPct
                val available = max(0.0, equity - groups.sumOf { it.reservedMargin } - pendingReserved)
                if (margin > 0.0 && margin <= available + 1e-9) {
                    state = state.copy(lastEntryOpenTime = c.openTime)
                    val fill = executionFillPrice(c.close, if (side == "LONG") "BUY" else "SELL")
                    val qty = margin * leverageFor(source) / fill
                    val created = StrategyPosition(
                        side, qty, fill, margin, 0.0, qty * fill,
                        c.openTime, false, c.openTime, source,
                    )
                    groups += created
                    val ev = StrategyEvent(
                        "$side ENTRY", side, fill, c.openTime,
                        note = "Nhóm ${created.groupKey} · Margin mô phỏng " + String.format(Locale.US, "%.2f", margin) +
                            " USDT; giá khớp đã tính trượt giá; khối lượng " + String.format(Locale.US, "%.8f", qty) + " BTC",
                        groupKey = created.groupKey, source = source,
                    )
                    emitted += ev
                    state = addEvent(state, ev)
                }
            }

            // 2. DCA — every qualifying group gets its own DCA, honoring the cumulative guard.
            if (rsi != null && prevRsi != null && adx != null) {
                groups.filter { !it.dcaUsed }.sortedBy { it.entryTime }.forEach { p ->
                    if (pendingQueue.any { it.kind == "DCA" && it.groupKey == p.groupKey }) return@forEach
                    val leverage = leverageFor(p.source)
                    val roe = roeFor(p.side, p.avgEntry, c.close, leverage)
                    if (!dcaSignal(p.side, roe, adx, rsi, prevRsi)) return@forEach
                    if (!dcaH1Allows(p.side, hp, hm, ha)) return@forEach
                    val addMargin = p.initialMargin * config.dcaMarginRatio
                    val available = max(
                        0.0,
                        availableMargin(state.balance, groups, c.close) -
                            pendingQueue.sumOf { it.margin + it.addMargin },
                    )
                    if (addMargin <= 0.0 || addMargin > available + 1e-9) return@forEach
                    val index = groups.indexOfFirst { it.groupKey == p.groupKey }
                    if (index < 0) return@forEach
                    val current = groups[index]
                    val fill = executionFillPrice(c.close, if (current.side == "LONG") "BUY" else "SELL")
                    val addQty = addMargin * leverage / fill
                    val qty = current.qty + addQty
                    val avg = (current.avgEntry * current.qty + fill * addQty) / qty
                    groups[index] = current.copy(
                        qty = qty, avgEntry = avg,
                        dcaMargin = current.dcaMargin + addMargin,
                        entryNotional = current.entryNotional + fill * addQty, dcaUsed = true,
                    )
                    val dcaRoe = roeFor(current.side, current.avgEntry, c.close, leverage)
                    val ev = StrategyEvent(
                        "DCA", current.side, fill, c.openTime, dcaRoe,
                        "Nhóm ${current.groupKey} · DCA margin " + String.format(Locale.US, "%.2f", addMargin) +
                            " USDT; đã tính trượt giá; giá vốn TB " + String.format(Locale.US, "%.2f", avg),
                        groupKey = current.groupKey, source = current.source,
                    )
                    emitted += ev
                    state = addEvent(state, ev)
                }
            }

            if (groups.isNotEmpty()) {
                groups.toList().forEach { p ->
                    val roe = roeFor(p.side, p.avgEntry, c.close, leverageFor(p.source))
                    val hit = if (p.source == "RSI") {
                        rsi != null && takeProfitRsiSignal(p.side, rsi, roe)
                    } else {
                        takeProfitSignal(p.side, mi[i])
                    }
                    if (hit) {
                        val index = groups.indexOfFirst { it.groupKey == p.groupKey }
                        if (index >= 0) {
                            val current = groups.removeAt(index)
                            val fill = executionFillPrice(
                                c.close, if (current.side == "LONG") "SELL" else "BUY",
                            )
                            closeGroup(current, fill, "TAKE PROFIT", roe)
                        }
                    }
                }
            }

            // 4. Emergency SL — price based, so it also protects warm-up candles.
            if (groups.isNotEmpty()) {
                val kept = mutableListOf<StrategyPosition>()
                groups.forEach { p ->
                    val leverage = leverageFor(p.source)
                    if (emergencyStopTriggered(p.side, c.low, c.high, p.avgEntry, leverage)) {
                        val stop = thresholdPrice(p.side, p.avgEntry, abs(config.emergencySlRoe), leverage)
                        closeGroup(p, stopFillPrice(p.side, stop, c.open), "EMERGENCY SL",
                            roeFor(p.side, p.avgEntry, c.close, leverage))
                    } else kept += p
                }
                groups = kept
            }

            // 5. Soft SL — per group threshold + H1 reversal + two-candle confirmation.
            if (groups.isNotEmpty() && hasHourIndicators) {
                val kept = mutableListOf<StrategyPosition>()
                groups.forEach { p ->
                    val leverage = leverageFor(p.source)
                    val soft = softStopTriggered(p.side, c.low, c.high, c.open, c.close,
                        candles[i - 1].open, candles[i - 1].close, hp!!, hm!!, ha!!, p.avgEntry, leverage)
                    if (soft) {
                        val stop = thresholdPrice(p.side, p.avgEntry, abs(config.softSlRoe), leverage)
                        closeGroup(p, stopFillPrice(p.side, stop, c.open), "SOFT SL",
                            roeFor(p.side, p.avgEntry, c.close, leverage))
                    } else kept += p
                }
                groups = kept
            }

            if (groups.isNotEmpty() &&
                markToMarketEquity(state.balance, groups, c.close) <= 0.0
            ) {
                val toClose = groups.toList()
                groups.clear()
                toClose.forEach { p ->
                    val fill = executionFillPrice(c.close, if (p.side == "LONG") "SELL" else "BUY")
                    closeGroup(
                        p, fill, "LIQUIDATION",
                        roeFor(p.side, p.avgEntry, c.close, leverageFor(p.source)),
                    )
                }
            }

            equityCurve += c.openTime to markToMarketEquity(state.balance, groups, c.close)
            state = state.copy(
                positions = groups,
                pendingOrders = pendingQueue.toList(),
                lastProcessedOpenTime = c.openTime,
                equityCurve = equityCurve.takeLast(500),
                fundingPaidBySource = fundingBySource.toMap(),
            )
            onCandle?.invoke(c, stateBeforeCandle, state)
        }
        return ProcessResult(state, emitted, fundingBySource.toMap(), equityCurve.toList())
    }

    fun longEntrySignal(previousRsi: Double, rsi: Double, h1PlusDi: Double, h1MinusDi: Double, h1Adx: Double): Boolean =
        h1PlusDi > h1MinusDi && h1Adx > config.h1AdxEntry &&
            previousRsi <= config.longRsiEntry && rsi > config.longRsiEntry

    fun shortEntrySignal(previousRsi: Double, rsi: Double, h1PlusDi: Double, h1MinusDi: Double, h1Adx: Double): Boolean =
        h1MinusDi > h1PlusDi && h1Adx > config.h1AdxEntry &&
            previousRsi >= config.shortRsiEntry && rsi < config.shortRsiEntry

    fun takeProfitRsiSignal(side: String, rsi: Double, roePct: Double): Boolean =
        roePct >= config.tpRoe &&
            (if (side == "LONG") rsi >= config.longRsiTp else rsi <= config.shortRsiTp)

    fun longMfiEntrySignal(previousCombined: Double, combined: Double, h1PlusDi: Double, h1MinusDi: Double, h1Adx: Double): Boolean =
        h1PlusDi > h1MinusDi && h1Adx > config.mfiEntryH1Adx &&
            previousCombined <= MFI_B_LOW && combined > MFI_B_LOW

    fun shortMfiEntrySignal(previousCombined: Double, combined: Double, h1PlusDi: Double, h1MinusDi: Double, h1Adx: Double): Boolean =
        h1MinusDi > h1PlusDi && h1Adx > config.mfiEntryH1Adx &&
            previousCombined >= MFI_B_HIGH && combined < MFI_B_HIGH

    fun leverageFor(source: String?): Double =
        if (source == "MFI") config.mfiLeverage else config.leverage

    fun takeProfitSignal(side: String, point: IndicatorPoint?): Boolean {
        val combined = point?.mfiBProduct ?: return false
        return if (side == "LONG") combined > COMBINED_HIGH else combined < COMBINED_LOW
    }

    fun dcaH1Allows(side: String, h1PlusDi: Double?, h1MinusDi: Double?, h1Adx: Double?): Boolean {
        if (h1PlusDi == null || h1MinusDi == null || h1Adx == null) return false
        val strongReversal = if (side == "LONG") {
            h1MinusDi > h1PlusDi && h1Adx > config.softSlAdx
        } else {
            h1PlusDi > h1MinusDi && h1Adx > config.softSlAdx
        }
        return !strongReversal
    }

    fun dcaSignal(side: String, roePct: Double, adx: Double, rsi: Double, previousRsi: Double): Boolean =
        roePct <= config.dcaRoe && adx > config.dcaAdx &&
            (if (side == "LONG") rsi > config.longDcaRsi && rsi > previousRsi
             else rsi < config.shortDcaRsi && rsi < previousRsi)

    fun emergencyStopTriggered(
        side: String, low: Double, high: Double, avgEntry: Double,
        leverage: Double = config.leverage,
    ): Boolean {
        val threshold = thresholdPrice(side, avgEntry, abs(config.emergencySlRoe), leverage)
        return if (side == "LONG") low <= threshold else high >= threshold
    }

    fun softStopTriggered(side: String, low: Double, high: Double, candleOpen: Double, candleClose: Double,
                          previousOpen: Double, previousClose: Double, h1PlusDi: Double, h1MinusDi: Double,
                          h1Adx: Double, avgEntry: Double, leverage: Double = config.leverage): Boolean {
        val threshold = thresholdPrice(side, avgEntry, abs(config.softSlRoe), leverage)
        val reversal = (if (side == "LONG") h1MinusDi > h1PlusDi else h1PlusDi > h1MinusDi) && h1Adx > config.softSlAdx
        return if (side == "LONG") low <= threshold && reversal && candleOpen > candleClose && previousClose < previousOpen
        else high >= threshold && reversal && candleClose > candleOpen && previousClose > previousOpen
    }

    fun markToMarketEquity(balance: Double, groups: List<StrategyPosition>, markPrice: Double): Double {
        if (groups.isEmpty() || !markPrice.isFinite() || markPrice <= 0.0) return balance
        var total = balance
        groups.forEach { p ->
            val exitFill = executionFillPrice(markPrice, if (p.side == "LONG") "SELL" else "BUY")
            val gross = if (p.side == "LONG") (exitFill - p.avgEntry) * p.qty
                else (p.avgEntry - exitFill) * p.qty
            val fees = (p.entryNotional + exitFill * p.qty) * config.feeRate
            total += gross - fees
        }
        return total
    }

    fun availableMargin(balance: Double, groups: List<StrategyPosition>, markPrice: Double): Double =
        max(0.0, markToMarketEquity(balance, groups, markPrice) - groups.sumOf { it.reservedMargin })

    fun roeFor(side: String, avg: Double, price: Double, leverage: Double = config.leverage): Double =
        if (side == "LONG") (price - avg) / avg * leverage * 100.0
        else (avg - price) / avg * leverage * 100.0

    fun thresholdPrice(side: String, avg: Double, absRoe: Double, leverage: Double = config.leverage): Double {
        val move = abs(absRoe) / (100.0 * leverage)
        return if (side == "LONG") avg * (1.0 - move) else avg * (1.0 + move)
    }

    fun stopFillPrice(side: String, stop: Double, open: Double): Double {
        val reference = if (side == "LONG") { if (open <= stop) open else stop }
                        else { if (open >= stop) open else stop }
        return executionFillPrice(reference, if (side == "LONG") "SELL" else "BUY")
    }

    fun executionFillPrice(price: Double, action: String): Double {
        val slip = max(0.0, config.slippageBps) / 10000.0
        return price * if (action.uppercase() == "BUY") 1.0 + slip else 1.0 - slip
    }

    private fun addEvent(state: StrategyState, e: StrategyEvent) =
        state.copy(recentEvents = (listOf(e) + state.recentEvents.filterNot { it.dedupeKey == e.dedupeKey }).take(30))

    private fun rma(values: List<Double?>, length: Int): List<Double?> {
        val out = MutableList<Double?>(values.size) { null }
        val valid = values.indices.filter { values[it] != null }
        if (valid.size < length) return out
        val first = valid[length - 1]
        var prev = valid.take(length).mapNotNull { values[it] }.average()
        out[first] = prev
        for (i in (first + 1) until values.size) {
            val v = values[i]
            if (v != null) prev = (prev * (length - 1) + v) / length
            out[i] = prev
        }
        return out
    }

    companion object {
        private val COMBINED_HIGH = 0.9
        private val COMBINED_LOW = 0.1
        private val MFI_B_LOW = 10.0 / 60.0
        private val MFI_B_HIGH = 50.0 / 60.0
    }
}
