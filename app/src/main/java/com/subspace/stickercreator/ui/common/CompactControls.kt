package com.subspace.stickercreator.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * One compact parameter row: label · thin slider · value · tiny reset button.
 * [onChange] fires continuously while dragging; [onCommit] once when the gesture ends
 * (used for the undo history).
 */
@Composable
fun CompactSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    default: Float,
    onChange: (Float) -> Unit,
    onCommit: () -> Unit,
    format: String = "%.2f",
) {
    Row(Modifier.fillMaxWidth().height(30.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(104.dp), fontSize = 12.sp, maxLines = 1)
        ThinSlider(value, range, onChange, onCommit, Modifier.weight(1f).height(30.dp))
        Text(
            format.format(value), Modifier.width(42.dp), fontSize = 11.sp, textAlign = TextAlign.End,
            color = if (value != default) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val changed = value != default
        IconButton(
            onClick = { onChange(default); onCommit() },
            enabled = changed,
            modifier = Modifier.size(26.dp).alpha(if (changed) 1f else 0.3f),
        ) { Icon(Icons.Filled.RestartAlt, "Reset $label", Modifier.size(16.dp)) }
    }
}

@Composable
fun ThinSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onCommit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var widthPx by remember { mutableIntStateOf(1) }
    val change by rememberUpdatedState(onChange)
    val commit by rememberUpdatedState(onCommit)
    val span = range.endInclusive - range.start
    fun valueAt(x: Float): Float {
        val pad = 8f
        val t = ((x - pad) / (widthPx - 2 * pad)).coerceIn(0f, 1f)
        return range.start + t * span
    }
    val active = MaterialTheme.colorScheme.primary
    val inactive = MaterialTheme.colorScheme.outlineVariant
    Box(
        modifier
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
            .pointerInput(range) {
                detectTapGestures { change(valueAt(it.x)); commit() }
            }
            .pointerInput(range) {
                detectHorizontalDragGestures(
                    onDragStart = { change(valueAt(it.x)) },
                    onDragEnd = { commit() },
                    onDragCancel = { commit() },
                ) { ch, _ -> change(valueAt(ch.position.x)) }
            },
    ) {
        Canvas(Modifier.matchParentSize()) {
            val pad = 8f
            val cy = size.height / 2
            val t = ((value - range.start) / span).coerceIn(0f, 1f)
            val x = pad + t * (size.width - 2 * pad)
            val track = 2.5f * density
            drawLine(inactive, Offset(pad, cy), Offset(size.width - pad, cy), strokeWidth = track)
            // Bipolar ranges (e.g. -1..1) fill from zero, others from the start.
            val zeroT = if (range.start < 0f && range.endInclusive > 0f) (-range.start / span) else 0f
            val x0 = pad + zeroT * (size.width - 2 * pad)
            drawLine(active, Offset(x0, cy), Offset(x, cy), strokeWidth = track)
            drawCircle(active, radius = 6.5f * density, center = Offset(x, cy))
        }
    }
}

@Composable
fun CompactToggle(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().height(32.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 12.sp)
        Switch(value, onChange, Modifier.scale(0.7f))
    }
}
