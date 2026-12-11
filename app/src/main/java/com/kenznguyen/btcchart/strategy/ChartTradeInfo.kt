package com.kenznguyen.btcchart.strategy

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

internal data class ChartTradeInfo(
    val groupKey: String,
    val source: String? = null,
    val side: String? = null,
    val open: Boolean = false,
    val entryTime: Long? = null,
    val entryPrice: Double? = null,
    val avgEntry: Double? = null,
    val qty: Double? = null,
    val initialMargin: Double? = null,
    val dcaMargin: Double? = null,
    val exitTime: Long? = null,
    val exitPrice: Double? = null,
    val exitKind: String? = null,
    val netPnl: Double? = null,
    val fees: Double? = null,
    val roePct: Double? = null,
)

internal fun buildChartTradeInfos(
    events: List<StrategyEvent>,
    snapshots: Map<String, StrategyPosition>,
    openPositions: List<StrategyPosition>,
): List<ChartTradeInfo> {
    val openByGroup = openPositions.associateBy { it.groupKey }
    return events.groupBy { event ->
        event.groupKey.ifBlank { "event:" + event.dedupeKey }
    }.values.mapNotNull { groupEvents ->
        val sorted = groupEvents.sortedBy { it.candleTime }
        val entry = sorted.firstOrNull { it.kind.endsWith(" ENTRY") }
        val exit = sorted.firstOrNull {
            it.kind.contains("TAKE", ignoreCase = true) || it.kind.contains("SL")
        }
        val key = sorted.first().groupKey.ifBlank { "event:" + sorted.first().dedupeKey }
        val snapshot = snapshots[key]
        val openPosition = openByGroup[key]
        val base = snapshot ?: openPosition
        ChartTradeInfo(
            groupKey = key,
            source = sorted.firstOrNull { it.source != null }?.source ?: base?.source,
            side = sorted.firstOrNull { it.side != null }?.side ?: base?.side,
            open = exit == null && openPosition != null,
            entryTime = entry?.candleTime ?: base?.entryTime,
            entryPrice = entry?.price ?: base?.avgEntry,
            avgEntry = base?.avgEntry ?: entry?.price,
            qty = base?.qty,
            initialMargin = base?.initialMargin,
            dcaMargin = base?.dcaMargin,
            exitTime = exit?.candleTime,
            exitPrice = exit?.price,
            exitKind = exit?.kind,
            netPnl = exit?.netPnl,
            fees = exit?.fees,
            roePct = exit?.roePct,
        )
    }.sortedBy { it.entryTime ?: Long.MAX_VALUE }
}

internal fun resolveTradeInfos(
    groupKeys: List<String>,
    infos: List<ChartTradeInfo>,
    events: List<StrategyEvent>,
): List<ChartTradeInfo> = groupKeys.mapNotNull { key ->
    infos.firstOrNull { it.groupKey == key }
        ?: buildChartTradeInfos(events.filter { it.groupKey == key }, emptyMap(), emptyList())
            .firstOrNull()
}

internal data class StrategySourceStats(
    val source: String,
    val entries: Int,
    val closes: Int,
    val wins: Int,
    val netPnl: Double,
    val feesPaid: Double,
    val fundingPaid: Double,
)

internal fun buildStrategyStats(
    events: List<StrategyEvent>,
    fundingBySource: Map<String, Double>,
): List<StrategySourceStats> {
    val sources = (events.mapNotNull { it.source } + fundingBySource.keys).distinct().sorted()
    return sources.map { source ->
        val sourceEvents = events.filter { it.source == source }
        val closes = sourceEvents.filter {
            it.kind.contains("TAKE", ignoreCase = true) || it.kind.contains("SL") ||
                it.kind == "LIQUIDATION"
        }
        StrategySourceStats(
            source = source,
            entries = sourceEvents.count { it.kind.endsWith(" ENTRY") },
            closes = closes.size,
            wins = closes.count { (it.netPnl ?: 0.0) > 0.0 },
            netPnl = closes.sumOf { it.netPnl ?: 0.0 },
            feesPaid = closes.sumOf { it.fees ?: 0.0 },
            fundingPaid = fundingBySource[source] ?: 0.0,
        )
    }
}

internal fun maxDrawdown(equityCurve: List<Pair<Long, Double>>): Double {
    var peak = Double.NEGATIVE_INFINITY
    var worst = 0.0
    equityCurve.forEach { (_, equity) ->
        if (equity > peak) peak = equity
        if (peak.isFinite()) worst = maxOf(worst, peak - equity)
    }
    return worst
}

internal fun tradeInfoRows(
    info: ChartTradeInfo,
    timeZone: TimeZone = TimeZone.getDefault(),
): List<Pair<String, String>> {
    fun timeText(ms: Long?): String {
        if (ms == null || ms <= 0L) return "—"
        val format = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US)
        format.timeZone = timeZone
        return format.format(java.util.Date(ms))
    }
    fun priceText(value: Double?): String =
        if (value == null || !value.isFinite()) "—" else String.format(Locale.US, "%.2f", value)
    fun qtyText(value: Double?): String =
        if (value == null || !value.isFinite()) "—" else String.format(Locale.US, "%.8f", value)
    fun moneyText(value: Double?): String =
        if (value == null || !value.isFinite()) "—" else String.format(Locale.US, "%.2f", value)
    fun pctText(value: Double?): String =
        if (value == null || !value.isFinite()) "—" else String.format(Locale.US, "%+.2f%%", value)
    val totalMargin = when {
        info.initialMargin != null && info.dcaMargin != null -> info.initialMargin + info.dcaMargin
        info.initialMargin != null -> info.initialMargin
        else -> info.dcaMargin
    }
    return listOf(
        "Chiến lược" to (info.source ?: "—"),
        "Hướng" to (info.side ?: "—"),
        "Trạng thái" to if (info.open) "Đang mở" else "Đã đóng",
        "Thời gian vào" to timeText(info.entryTime),
        "Giá vào" to priceText(info.entryPrice),
        "Giá vốn trung bình" to priceText(info.avgEntry),
        "Khối lượng" to qtyText(info.qty),
        "Margin ban đầu" to moneyText(info.initialMargin),
        "Margin DCA" to moneyText(info.dcaMargin),
        "Tổng margin" to moneyText(totalMargin),
        "Loại đóng" to (info.exitKind ?: "—"),
        "Thời gian thoát" to timeText(info.exitTime),
        "Giá thoát" to priceText(info.exitPrice),
        "PnL ròng" to moneyText(info.netPnl),
        "Phí" to moneyText(info.fees),
        "ROE" to pctText(info.roePct),
        "Nhóm" to info.groupKey,
    )
}
