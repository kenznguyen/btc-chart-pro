package com.kenznguyen.btcchart.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.kenznguyen.btcchart.R
import com.kenznguyen.btcchart.chart.lwc.IndicatorSettings
import com.kenznguyen.btcchart.notification.AlertMode
import com.kenznguyen.btcchart.notification.AlertRecord
import com.kenznguyen.btcchart.notification.AlertSettings
import com.kenznguyen.btcchart.strategy.ChartTradeInfo
import com.kenznguyen.btcchart.strategy.StrategySourceStats
import com.kenznguyen.btcchart.strategy.maxDrawdown
import com.kenznguyen.btcchart.strategy.WalkForwardWindow
import com.kenznguyen.btcchart.strategy.tradeInfoRows
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TradeChooserSheet(
    infos: List<ChartTradeInfo>,
    onPick: (ChartTradeInfo) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Text(
                text = "Chọn vị thế",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            infos.forEach { info ->
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .clickable { onPick(info) }
                        .padding(vertical = 10.dp),
                ) {
                    Text(
                        text = listOfNotNull(info.source, info.side).joinToString(" · ") +
                            if (info.groupKey.isNotBlank()) " · " + info.groupKey else "",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = tradeInfoRows(info).take(4).joinToString(" · ") { "${it.first} ${it.second}" },
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                    )
                }
                HorizontalDivider()
            }
            Button(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            ) {
                Text("Đóng")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PerformanceSheet(
    stats: List<StrategySourceStats>,
    equityCurve: List<Pair<Long, Double>>,
    tradeInfos: List<ChartTradeInfo>,
    walkForward: List<WalkForwardWindow>,
    onPickTrade: (ChartTradeInfo) -> Unit,
    onDismiss: () -> Unit,
) {
    val dateFormat = remember { SimpleDateFormat("dd/MM/yyyy", Locale.US) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Text(
                text = "Báo cáo chiến lược",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            if (stats.isEmpty()) {
                Text("Chưa có dữ liệu hiệu quả.", style = MaterialTheme.typography.bodyMedium)
            } else {
                stats.forEach { stat ->
                    val winRate = if (stat.closes > 0) stat.wins * 100.0 / stat.closes else 0.0
                    Text(
                        text = stat.source,
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
                    )
                    listOf(
                        "Số lệnh vào" to stat.entries.toString(),
                        "Lệnh đã đóng" to stat.closes.toString(),
                        "Lệnh thắng" to stat.wins.toString(),
                        "Tỉ lệ thắng" to String.format(Locale.US, "%.1f%%", winRate),
                        "PnL ròng" to String.format(Locale.US, "%.2f", stat.netPnl),
                        "Phí đã trả" to String.format(Locale.US, "%.2f", stat.feesPaid),
                        "Funding đã trả" to String.format(Locale.US, "%.2f", stat.fundingPaid),
                    ).forEach { (label, value) ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(label, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                            Text(
                                value,
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            )
                        }
                    }
                }
            }
            Text(
                text = "Drawdown lớn nhất: " + String.format(Locale.US, "%.2f", maxDrawdown(equityCurve)),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
            )
            if (equityCurve.size >= 2) {
                val lineColor = MaterialTheme.colorScheme.primary
                Canvas(modifier = Modifier.fillMaxWidth().height(120.dp)) {
                    val minEquity = equityCurve.minOf { it.second }
                    val maxEquity = equityCurve.maxOf { it.second }
                    val range = (maxEquity - minEquity).takeIf { it > 0.0 } ?: 1.0
                    val path = Path()
                    equityCurve.forEachIndexed { index, point ->
                        val x = if (equityCurve.size == 1) 0f else size.width * index / (equityCurve.size - 1)
                        val y = size.height - ((point.second - minEquity) / range * size.height).toFloat()
                        if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(path = path, color = lineColor, style = Stroke(width = 3f))
                    val last = equityCurve.last()
                    val lastY = size.height - ((last.second - minEquity) / range * size.height).toFloat()
                    drawCircle(color = lineColor, radius = 6f, center = Offset(size.width, lastY))
                }
            } else {
                Text("Chưa đủ dữ liệu đường equity.", style = MaterialTheme.typography.bodySmall)
            }
            if (walkForward.isNotEmpty()) {
                Text(
                    text = "Walk-forward theo cửa sổ 30 ngày",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 14.dp, bottom = 4.dp),
                )
                walkForward.forEachIndexed { index, window ->
                    Text(
                        text = "Cửa sổ " + (index + 1) + " · " +
                            dateFormat.format(Date(window.start)) + "–" + dateFormat.format(Date(window.end)) +
                            " · Balance " + String.format(Locale.US, "%.2f", window.finalBalance) +
                            " · PnL " + String.format(Locale.US, "%.2f", window.netPnl) +
                            " · DD " + String.format(Locale.US, "%.2f", window.maxDrawdown),
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        modifier = Modifier.padding(vertical = 3.dp),
                    )
                }
            }
            Text(
                text = "Nhật ký giao dịch",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = 14.dp, bottom = 4.dp),
            )
            if (tradeInfos.isEmpty()) {
                Text("Chưa có vị thế nào.", style = MaterialTheme.typography.bodyMedium)
            } else {
                tradeInfos.sortedByDescending { it.entryTime ?: 0L }.forEach { info ->
                    Column(
                        modifier = Modifier.fillMaxWidth()
                            .clickable { onPickTrade(info) }
                            .padding(vertical = 8.dp),
                    ) {
                        Text(
                            text = listOfNotNull(info.source, info.side, info.exitKind ?: if (info.open) "Đang mở" else null)
                                .joinToString(" · ") + " · " + info.groupKey,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        )
                        Text(
                            text = (info.entryTime?.let { dateFormat.format(Date(it)) } ?: "—") +
                                " · Giá vào " + String.format(Locale.US, "%.2f", info.entryPrice ?: Double.NaN) +
                                " · PnL " + String.format(Locale.US, "%.2f", info.netPnl ?: Double.NaN),
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            maxLines = 2,
                        )
                    }
                    HorizontalDivider()
                }
            }
            Button(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            ) {
                Text("Đóng")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TradeInfoSheet(info: ChartTradeInfo, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Thông tin vị thế",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onDismiss) { Text("Đóng ✕") }
            }
            Column(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
            ) {
                tradeInfoRows(info).forEach { (label, value) ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = value,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFeatureSettings = "tnum",
                            ),
                            maxLines = 1,
                        )
                    }
                    HorizontalDivider()
                }
            }
            Button(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            ) {
                Text("Đóng")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AlertHistorySheet(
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
internal fun IndicatorSheet(
    initial: IndicatorSettings,
    initialAlerts: AlertSettings,
    onDismiss: () -> Unit,
    onTestNotification: () -> Unit,
    onApply: (IndicatorSettings, AlertSettings) -> Unit,
    onToggle: (IndicatorSettings) -> Unit = {},
) {
    var draft by remember { mutableStateOf(initial) }
    var draftAlerts by remember { mutableStateOf(initialAlerts) }
    fun setIndicator(next: IndicatorSettings) {
        draft = next
        onToggle(next.clamped())
    }
    val uriHandler = LocalUriHandler.current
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
                    setIndicator(draft.copy(bbEnabled = it))
                }
                LengthRow(R.string.indicator_bb_period, draft.bbPeriod) {
                    draft = draft.copy(bbPeriod = it)
                }

                HorizontalDivider(Modifier.padding(vertical = 4.dp))

                SectionTitle(R.string.indicator_section_dmi)
                ToggleRow(R.string.indicator_dmi, draft.dmiEnabled) {
                    setIndicator(draft.copy(dmiEnabled = it))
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
                    setIndicator(draft.copy(mfiBEnabled = it))
                }

                HorizontalDivider(Modifier.padding(vertical = 4.dp))

                SectionTitle(R.string.indicator_section_volume_rsi)
                ToggleRow(R.string.indicator_volume, draft.volumeEnabled) {
                    setIndicator(draft.copy(volumeEnabled = it))
                }
                ToggleRow(R.string.indicator_rsi, draft.rsiEnabled) {
                    setIndicator(draft.copy(rsiEnabled = it))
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
            TextButton(
                onClick = { uriHandler.openUri("https://www.tradingview.com/") },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.chart_attribution))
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
