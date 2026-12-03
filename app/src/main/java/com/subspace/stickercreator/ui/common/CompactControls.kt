package com.subspace.stickercreator.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.sin

/**
 * How a slider's track looks. [paint] draws the background illustrating the parameter
 * (gradient, pattern) into the track area; [t] = value position 0..1, [zeroT] = position of the
 * neutral value. With [dim], everything outside zero..value is dimmed, so every slider reads as
 * a fill slider.
 */
class SliderTrack(
    val dim: Boolean = true,
    val paint: DrawScope.(size: Size, t: Float, zeroT: Float, accent: Color) -> Unit,
)

/** Track presets: each one shows what the parameter does. */
object Tracks {
    private fun gradient(vararg colors: Long) = SliderTrack { s, _, _, _ ->
        drawRect(Brush.horizontalGradient(colors.map { Color(it) }, 0f, s.width), size = s)
    }

    /** Plain fill in the theme's accent color. */
    val Plain = SliderTrack(dim = false) { s, t, z, accent ->
        drawRect(accent.copy(alpha = 0.16f), size = s)
        val a = minOf(t, z) * s.width; val b = maxOf(t, z) * s.width
        drawRect(accent.copy(alpha = 0.75f), Offset(a, 0f), Size(b - a, s.height))
    }

    val Exposure = gradient(0xFF5A5A5A, 0xFFFFFFFF)
    val Shadows = gradient(0xFF8A8A8A, 0xFF000000)
    val Highlights = gradient(0xFF8A8A8A, 0xFFFFFFFF)
    val PaperWhite = gradient(0xFFC9AE8C, 0xFFE6DDD2, 0xFFFFFFFF)
    val Temperature = gradient(0xFF4C8DFF, 0xFFE8E8E8, 0xFFFF9A3C)
    val Tint = gradient(0xFF9EE6A8, 0xFFEDEDED, 0xFFF2A8E8)
    val Hue = gradient(
        0xFF00FFFF, 0xFF0000FF, 0xFFFF00FF, 0xFFFF0000,
        0xFFFFFF00, 0xFF00FF00, 0xFF00FFFF,
    )
    val Saturation = gradient(0xFF8C8C8C, 0xFFFF1A1A)

    /** A soft edge that gets crisper (with a light overshoot) to the right. */
    val Sharpen = SliderTrack { s, _, _, _ ->
        val n = 48
        for (i in 0 until n) {
            val f = i / (n - 1f)
            val x0 = s.width * i / n
            val cw = s.width / n + 1f
            // upper half: dark | light step, its softness shrinking with f
            val k = 2 + (f * 10).toInt()
            for (j in 0 until k) {
                val t = j / (k - 1f)
                val v = (0.25f + 0.6f * t) + if (f > 0.5f && j == k - 1) 0.1f * (f - 0.5f) * 2 else 0f
                drawRect(Color(v.coerceIn(0f, 1f), v.coerceIn(0f, 1f), v.coerceIn(0f, 1f)), Offset(x0, s.height * j / k), Size(cw, s.height / k + 1f))
            }
        }
    }

    /** Gray grain that fades out to the right. */
    val Noise = SliderTrack { s, _, _, _ ->
        drawRect(Color(0xFF9A9A9A), size = s)
        var seed = 11
        val c = 2.5f * density
        var y = 0f
        while (y < s.height) {
            var x = 0f
            while (x < s.width) {
                seed = (seed * 1103515245 + 12345) and 0x7fffffff
                val f = 1f - x / s.width
                val v = 0.6f + ((seed % 1000) / 1000f - 0.5f) * 0.6f * f
                drawRect(Color(v, v, v), Offset(x, y), Size(c, c))
                x += c
            }
            y += c
        }
    }

    /** Colored speckles that fade out to the right. */
    val ColorNoise = SliderTrack { s, _, _, _ ->
        drawRect(Color(0xFF9A9A9A), size = s)
        var seed = 5
        val c = 2.5f * density
        var y = 0f
        while (y < s.height) {
            var x = 0f
            while (x < s.width) {
                val f = 1f - x / s.width
                seed = (seed * 1103515245 + 12345) and 0x7fffffff
                val r = ((seed % 1000) / 1000f - 0.5f) * f
                seed = (seed * 1103515245 + 12345) and 0x7fffffff
                val g = ((seed % 1000) / 1000f - 0.5f) * f
                drawRect(Color((0.6f + r).coerceIn(0f, 1f), (0.6f + g).coerceIn(0f, 1f), (0.6f - r - g).coerceIn(0f, 1f)), Offset(x, y), Size(c, c))
                x += c
            }
            y += c
        }
    }

    /** A rainbow that gets more finely stepped to the right (more colors). */
    val Levels = SliderTrack { s, _, _, _ ->
        val cols = listOf(0xFFE53935, 0xFFFB8C00, 0xFFFDD835, 0xFF43A047, 0xFF1E88E5, 0xFF8E24AA).map { Color(it) }
        val n = 64
        for (i in 0 until n) {
            val f = i / (n - 1f)
            val steps = 2 + (f * 14).toInt()
            val qf = (f * steps).toInt().coerceAtMost(steps - 1) / (steps - 1f)
            val pos = qf * (cols.size - 1)
            val a = pos.toInt().coerceAtMost(cols.size - 2)
            val c = androidx.compose.ui.graphics.lerp(cols[a], cols[a + 1], pos - a)
            drawRect(c, Offset(s.width * i / n, 0f), Size(s.width / n + 1f, s.height))
        }
    }

    /** Two bars from gray: the upper one brightens, the lower one darkens. */
    val Contrast = SliderTrack { s, _, _, _ ->
        val g = listOf(Color(0xFF808080))
        drawRect(Brush.horizontalGradient(g + Color.White, 0f, s.width), size = Size(s.width, s.height / 2))
        drawRect(
            Brush.horizontalGradient(g + Color.Black, 0f, s.width),
            Offset(0f, s.height / 2), Size(s.width, s.height / 2),
        )
    }

    /** Black up to the value, then white with a gray diagonal hatch, split by a hard line. */
    val Threshold = SliderTrack(dim = false) { s, t, _, _ ->
        val x = t * s.width
        drawRect(Color.Black, size = Size(x, s.height))
        drawRect(Color.White, Offset(x, 0f), Size(s.width - x, s.height))
        clipRect(left = x) {
            val step = 7f * density
            var d = -s.height
            while (d < s.width) {
                drawLine(Color(0xFFB0B0B0), Offset(d, s.height), Offset(d + s.height, 0f), 1.6f * density)
                d += step
            }
        }
        drawLine(Color(0xFF808080), Offset(x, 0f), Offset(x, s.height), 1.5f * density)
    }

    /** A dark line that gets softer (blurrier) to the right. */
    val Softness = SliderTrack { s, _, _, _ ->
        drawRect(Color(0xFFF2F2F2), size = s)
        val cy = s.height / 2
        val n = 48
        for (i in 0 until n) {
            val x0 = s.width * i / n; val x1 = s.width * (i + 1) / n
            val soft = i / (n - 1f)
            for (k in 0 until 6) {
                val w = (2.5f + soft * 14f * (k + 1) / 6f) * density
                drawLine(Color.Black.copy(alpha = 0.85f / (1f + soft * 5f)), Offset(x0, cy), Offset(x1 + 0.5f, cy), w)
            }
        }
    }

    /** A jagged line that becomes smooth to the right. */
    val Smoothing = SliderTrack { s, _, _, _ ->
        drawRect(Color(0xFFF2F2F2), size = s)
        val p = Path()
        val cy = s.height / 2
        var x = 0f
        val step = 3f * density
        var up = true
        p.moveTo(0f, cy)
        while (x <= s.width) {
            val f = 1f - x / s.width
            val jag = (if (up) 1f else -1f) * f * s.height * 0.32f
            val wave = sin(x / s.width * 4 * PI).toFloat() * s.height * 0.12f * (1f - f)
            p.lineTo(x, cy + jag + wave)
            up = !up
            x += step
        }
        drawPath(p, Color(0xFF303030), style = Stroke(1.8f * density))
    }

    /** Checkerboard (alpha) under a transparent -> black gradient. */
    val Overlay = SliderTrack { s, _, _, _ ->
        drawChecker(s)
        drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), 0f, s.width), size = s)
    }

    /** White paper -> light gray: more tolerance counts grayer areas as paper. */
    val Tolerance = gradient(0xFFFFFFFF, 0xFFBDBDBD)

    /** A dashed line whose gaps close to the right. */
    val Gaps = SliderTrack { s, _, _, _ ->
        drawRect(Color(0xFFF2F2F2), size = s)
        val cy = s.height / 2
        var x = 0f
        while (x < s.width) {
            val f = 1f - x / s.width
            val dash = 6f * density
            val gap = f * 8f * density
            drawLine(Color(0xFF303030), Offset(x, cy), Offset(minOf(x + dash, s.width), cy), 3f * density)
            x += dash + gap + 0.01f
        }
    }

    /** Scattered dots that thin out to the right. */
    val Specks = SliderTrack { s, _, _, _ ->
        drawRect(Color(0xFFF2F2F2), size = s)
        var seed = 7
        for (i in 0 until 90) {
            seed = (seed * 1103515245 + 12345) and 0x7fffffff
            val fx = (seed % 1000) / 1000f
            seed = (seed * 1103515245 + 12345) and 0x7fffffff
            val fy = (seed % 1000) / 1000f
            if (fx > 0.15f + (seed % 100) / 100f) continue // fewer to the right
            drawCircle(Color(0xFF404040), 1.1f * density, Offset(fx * s.width, fy * s.height))
        }
    }

    /** A wedge that gets thicker to the right (widths, sizes). */
    val Width = SliderTrack { s, _, _, accent ->
        drawRect(accent.copy(alpha = 0.10f), size = s)
        val p = Path().apply {
            moveTo(0f, s.height / 2); lineTo(s.width, s.height * 0.12f)
            lineTo(s.width, s.height * 0.88f); close()
        }
        drawPath(p, accent.copy(alpha = 0.55f))
    }

    /** Bright glare blobs that fade out to the right. */
    val Glare = SliderTrack { s, _, _, _ ->
        drawRect(Color(0xFF6E6E6E), size = s)
        for (i in 0 until 7) {
            val fx = (i + 0.5f) / 7f
            val a = (1f - fx) * 0.95f
            drawCircle(
                Brush.radialGradient(listOf(Color.White.copy(alpha = a), Color.Transparent), Offset(fx * s.width, s.height / 2), s.height * 0.6f),
                s.height * 0.6f, Offset(fx * s.width, s.height / 2),
            )
        }
    }

    private fun DrawScope.drawChecker(s: Size) {
        val c = 5f * density
        drawRect(Color.White, size = s)
        var y = 0; var py = 0f
        while (py < s.height) {
            var x = 0; var px = 0f
            while (px < s.width) {
                if ((x + y) % 2 == 0) drawRect(Color(0xFFC8C8C8), Offset(px, py), Size(c, c))
                px += c; x++
            }
            py += c; y++
        }
    }
}

/** Sliders reset with a double tap on the track instead of a reset button (app setting). */
val LocalDoubleTapReset = compositionLocalOf { false }

/**
 * One parameter row: icon · label · fill slider · value · tiny reset button.
 * [onChange] fires continuously while dragging; [onCommit] once when the gesture ends
 * (used for the undo history).
 * With [onToggle], tapping icon + label switches the effect on/off ([enabled]); while off the
 * slider is grayed out, and dragging it switches the effect back on.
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
    icon: ImageVector? = null,
    track: SliderTrack = Tracks.Plain,
    enabled: Boolean = true,
    onToggle: ((Boolean) -> Unit)? = null,
) {
    val doubleTap = LocalDoubleTapReset.current
    val dim = if (enabled) 1f else 0.38f
    val reset = { onChange(default); onCommit() }
    Row(Modifier.fillMaxWidth().height(38.dp), verticalAlignment = Alignment.CenterVertically) {
        val labelMod = if (onToggle != null) {
            Modifier.clip(RoundedCornerShape(8.dp)).clickable { onToggle(!enabled) }
        } else Modifier
        Row(
            Modifier.width(112.dp).height(34.dp).then(labelMod).padding(start = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                val tint = when {
                    onToggle == null -> MaterialTheme.colorScheme.onSurfaceVariant
                    enabled -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                }
                Icon(icon, null, Modifier.size(16.dp), tint = tint)
                Spacer(Modifier.width(6.dp))
            }
            Text(
                label, fontSize = 12.sp, maxLines = 1,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.45f),
                textDecoration = if (enabled) null else TextDecoration.LineThrough,
            )
        }
        FillSlider(
            value, range,
            { v -> if (!enabled) onToggle?.invoke(true); onChange(v) },
            onCommit, track, Modifier.weight(1f).height(38.dp).alpha(dim),
            onDoubleTap = if (doubleTap) reset else null,
        )
        val changed = value != default
        Text(
            format.format(value), Modifier.width(if (doubleTap) 52.dp else 44.dp).alpha(dim), fontSize = 11.sp, textAlign = TextAlign.End,
            color = if (changed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!doubleTap) {
            IconButton(
                onClick = reset,
                enabled = changed,
                modifier = Modifier.size(26.dp).alpha(if (changed) 1f else 0.3f),
            ) { Icon(Icons.Filled.RestartAlt, "Reset $label", Modifier.size(16.dp)) }
        } else {
            Spacer(Modifier.width(4.dp))
        }
    }
}

/** Header of a group of effects with a switch that turns the whole group on or off. */
@Composable
fun CategoryHeader(label: String, icon: ImageVector, on: Boolean, onToggle: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(34.dp).clip(RoundedCornerShape(8.dp)).clickable { onToggle(!on) }
            .padding(start = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon, null, Modifier.size(18.dp),
            tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            if (on) "$label effects on" else "$label effects off",
            Modifier.weight(1f), fontSize = 12.sp, fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (on) 1f else 0.55f),
        )
        Switch(on, onToggle, Modifier.scale(0.7f))
    }
}

/** Fill slider: illustrated track, the part from neutral to the value highlighted, a slim bar as the handle. */
@Composable
fun FillSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onCommit: () -> Unit,
    track: SliderTrack,
    modifier: Modifier = Modifier,
    onDoubleTap: (() -> Unit)? = null,
) {
    val doubleTap by rememberUpdatedState(onDoubleTap)
    var widthPx by remember { mutableIntStateOf(1) }
    val change by rememberUpdatedState(onChange)
    val commit by rememberUpdatedState(onCommit)
    val span = range.endInclusive - range.start
    fun valueAt(x: Float): Float {
        val t = (x / widthPx).coerceIn(0f, 1f)
        return range.start + t * span
    }
    val accent = MaterialTheme.colorScheme.primary
    val outline = MaterialTheme.colorScheme.outline
    val dimColor = MaterialTheme.colorScheme.surface
    Box(
        modifier
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
            .pointerInput(range, onDoubleTap != null) {
                if (onDoubleTap != null) {
                    detectTapGestures(
                        onDoubleTap = { doubleTap?.invoke() },
                        onTap = { change(valueAt(it.x)); commit() },
                    )
                } else {
                    detectTapGestures { change(valueAt(it.x)); commit() }
                }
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
            val h = 20f * density
            val top = (size.height - h) / 2
            val w = size.width
            val r = CornerRadius(6f * density)
            val t = ((value - range.start) / span).coerceIn(0f, 1f)
            // Bipolar ranges (e.g. -1..1) fill from zero, others from the start.
            val zeroT = if (range.start < 0f && range.endInclusive > 0f) (-range.start / span) else 0f
            val shape = Path().apply {
                addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, top, w, top + h, r))
            }
            clipPath(shape) {
                translate(0f, top) {
                    track.paint(this, Size(w, h), t, zeroT, accent)
                    if (track.dim) {
                        val a = minOf(t, zeroT) * w; val b = maxOf(t, zeroT) * w
                        drawRect(dimColor.copy(alpha = 0.55f), size = Size(a, h))
                        drawRect(dimColor.copy(alpha = 0.55f), Offset(b, 0f), Size(w - b, h))
                    }
                }
            }
            drawRoundRect(outline.copy(alpha = 0.6f), Offset(0f, top), Size(w, h), r, style = Stroke(1f * density))
            // neutral mark for bipolar sliders
            if (zeroT > 0f) {
                val zx = zeroT * w
                drawLine(outline.copy(alpha = 0.7f), Offset(zx, top + h - 4f * density), Offset(zx, top + h), 1f * density)
            }
            // handle: a slim bar, slightly taller than the track
            val x = (t * w).coerceIn(2f * density, w - 2f * density)
            drawLine(Color.Black.copy(alpha = 0.55f), Offset(x, top - 4f * density), Offset(x, top + h + 4f * density), 5f * density, StrokeCap.Round)
            drawLine(Color.White, Offset(x, top - 3f * density), Offset(x, top + h + 3f * density), 2.5f * density, StrokeCap.Round)
        }
    }
}

@Composable
fun CompactToggle(label: String, value: Boolean, icon: ImageVector? = null, onChange: (Boolean) -> Unit) {
    // the whole row is a button (tap anywhere), the switch on the right shows the state
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).height(38.dp).clip(shape)
            .background(
                if (value) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
            )
            .toggleable(value = value, role = Role.Switch, onValueChange = onChange)
            .padding(start = 10.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(6.dp))
        }
        Text(
            label, Modifier.weight(1f), fontSize = 12.sp, lineHeight = 13.sp, maxLines = 2,
            color = if (value) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
        )
        // state only: the row handles the tap
        Switch(value, null, Modifier.scale(0.7f))
    }
}

/** Thin separator between groups of controls. */
@Composable
fun SectionDivider() {
    HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
}
