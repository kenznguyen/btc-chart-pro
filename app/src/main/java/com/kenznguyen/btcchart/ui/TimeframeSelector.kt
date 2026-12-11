package com.kenznguyen.btcchart.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kenznguyen.btcchart.R
import com.kenznguyen.btcchart.domain.Timeframe
import kotlin.math.abs

/** App-facing timeframe labels. Exactly the six entries declared in the domain. */
internal fun Timeframe.displayLabelRes(): Int = when (this) {
    Timeframe.M1 -> R.string.timeframe_m1
    Timeframe.M5 -> R.string.timeframe_m5
    Timeframe.M15 -> R.string.timeframe_m15
    Timeframe.H1 -> R.string.timeframe_h1
    Timeframe.H4 -> R.string.timeframe_h4
    Timeframe.D1 -> R.string.timeframe_d1
}

/** Swipe left/right to step through timeframes; tapping a chip still selects it. */
@Composable
fun TimeframeSelector(
    selected: Timeframe,
    onSelect: (Timeframe) -> Unit,
    modifier: Modifier = Modifier,
) {
    val entries = Timeframe.entries
    val current = entries.indexOf(selected)
    val compact = LocalConfiguration.current.screenWidthDp < 360
    val chipGap = if (compact) 4.dp else 8.dp
    val chipPadding = if (compact) 6.dp else 10.dp
    Box(
        modifier
            .fillMaxWidth()
            // Initial pass: the swipe must win over the chips' click handlers.
            .pointerInput(selected) {
                awaitEachGesture {
                    val down = awaitFirstDown(
                        requireUnconsumed = false,
                        pass = PointerEventPass.Initial,
                    )
                    var totalDrag = 0f
                    var dragging = false
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (change.changedToUpIgnoreConsumed()) {
                            if (dragging) {
                                change.consume()
                                if (abs(totalDrag) >= SWIPE_THRESHOLD) {
                                    val step = if (totalDrag < 0) 1 else -1
                                    val next = (current + step).coerceIn(entries.indices)
                                    if (next != current) onSelect(entries[next])
                                }
                            }
                            break
                        }
                        totalDrag += change.positionChange().x
                        if (!dragging && abs(totalDrag) > viewConfiguration.touchSlop) {
                            dragging = true
                        }
                        if (dragging) change.consume()
                    }
                }
            },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(chipGap)) {
            entries.forEach { timeframe ->
                val isSelected = timeframe == selected
                Surface(
                    modifier = Modifier.heightIn(min = 48.dp).clickable { onSelect(timeframe) },
                    shape = RoundedCornerShape(8.dp),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                ) {
                    Text(
                        text = stringResource(timeframe.displayLabelRes()),
                        modifier = Modifier.padding(horizontal = chipPadding, vertical = 14.dp),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        ),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

private const val SWIPE_THRESHOLD = 36f
