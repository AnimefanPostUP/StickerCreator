package com.subspace.stickercreator.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A color being edited: [original] (restored on cancel), the preset [swatches], and [apply]
 * (`final` = false while adjusting live, true once confirmed or cancelled).
 */
class ColorRequest(
    val title: String,
    val original: Int,
    val swatches: List<Int>,
    val apply: (argb: Int, final: Boolean) -> Unit,
)

private enum class ColorInput(val label: String) { HEX("Hex"), RGB("RGB"), HSL("HSL"), HSV("HSV") }

/**
 * HSV color wheel + brightness, preset swatches and exact input (Hex, RGB, HSL, HSV), as a
 * panel hovering over the bottom of the screen, so the image stays visible while choosing.
 * Every change is applied live; Cancel (or swiping the panel down) restores the original color.
 * [current]: the color to show; a new value (e.g. from the eyedropper) is taken over.
 * [eyedropper] / [onEyedropper]: picking from the image is active / switch it on or off
 * (the caller reports the picked color through [current]).
 */
@Composable
fun ColorPickerPanel(
    request: ColorRequest,
    current: Int,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    eyedropper: Boolean = false,
    onEyedropper: ((Boolean) -> Unit)? = null,
) {
    val init = remember(request, current) { FloatArray(3).also { android.graphics.Color.colorToHSV(current, it) } }
    var h by remember(request, current) { mutableStateOf(init[0]) }
    var sat by remember(request, current) { mutableStateOf(init[1]) }
    var v by remember(request, current) { mutableStateOf(init[2]) }
    var color by remember(request, current) { mutableIntStateOf(current) }
    /** Bumped when the color changes from outside the text fields, so they re-read it. */
    var external by remember(request, current) { mutableIntStateOf(0) }
    var inputMode by rememberSaveable { mutableStateOf(ColorInput.HEX) }
    val drag = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val closeDistance = with(LocalDensity.current) { 80.dp.toPx() }

    fun setHsv(nh: Float, ns: Float, nv: Float, fromText: Boolean = false) {
        h = nh; sat = ns; v = nv
        color = android.graphics.Color.HSVToColor(floatArrayOf(nh, ns, nv))
        if (!fromText) external++
        request.apply(color, false)
    }
    fun setArgb(c: Int, fromText: Boolean) {
        val f = FloatArray(3)
        android.graphics.Color.colorToHSV(c, f)
        // keep the hue when the new color is gray (its hue is undefined)
        setHsv(if (f[1] < 1e-3f || f[2] < 1e-3f) h else f[0], f[1], f[2], fromText)
        color = c or 0xFF000000.toInt()
        request.apply(color, false)
    }
    fun cancel() { request.apply(request.original, true); onDismiss() }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 14.dp,
        modifier = modifier.fillMaxWidth().padding(8.dp)
            .offset { IntOffset(0, drag.value.roundToInt()) }
            .draggable(
                rememberDraggableState { d -> scope.launch { drag.snapTo((drag.value + d).coerceAtLeast(0f)) } },
                Orientation.Vertical,
                onDragStopped = { if (drag.value > closeDistance) { drag.snapTo(0f); cancel() } else drag.animateTo(0f) },
            ),
    ) {
        Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.width(36.dp).height(4.dp).background(MaterialTheme.colorScheme.outline, RoundedCornerShape(2.dp)))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(request.title, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                if (onEyedropper != null) {
                    FilledTonalIconToggleButton(checked = eyedropper, onCheckedChange = onEyedropper, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Filled.Colorize, "Pick from image", Modifier.size(20.dp))
                    }
                }
            }
            if (eyedropper) {
                Text("Tap the image to pick a color.", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                HueSatWheel(h, sat, v, Modifier.size(140.dp)) { nh, ns -> setHsv(nh, ns, if (v < 0.05f) 1f else v) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).background(Color(color)))
                        Box(
                            Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).background(Color(request.original))
                                .clickable { setArgb(request.original, false) },
                        )
                        Text("new / old", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    request.swatches.chunked(4).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { c ->
                                Box(
                                    Modifier.size(26.dp).background(Color(c), CircleShape)
                                        .border(if (c == color) 3.dp else 1.dp, if (c == color) MaterialTheme.colorScheme.primary else Color.Gray, CircleShape)
                                        .clickable { setArgb(c, false) },
                                )
                            }
                        }
                    }
                }
            }
            val hueColor = Color(android.graphics.Color.HSVToColor(floatArrayOf(h, sat, 1f)))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Brightness", Modifier.width(72.dp), fontSize = 11.sp)
                FillSlider(
                    v, 0f..1f, { setHsv(h, sat, it) }, {},
                    SliderTrack(dim = false) { s, _, _, _ ->
                        drawRect(Brush.horizontalGradient(listOf(Color.Black, hueColor), 0f, s.width), size = s)
                    },
                    Modifier.weight(1f).height(32.dp),
                )
            }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(30.dp)) {
                ColorInput.entries.forEachIndexed { i, m ->
                    SegmentedButton(
                        selected = inputMode == m, onClick = { inputMode = m },
                        shape = SegmentedButtonDefaults.itemShape(i, ColorInput.entries.size), icon = {},
                    ) { Text(m.label, fontSize = 11.sp) }
                }
            }
            ColorFields(inputMode, color, h, sat, v, external) { c, hsvIn ->
                if (hsvIn != null) setHsv(hsvIn[0], hsvIn[1], hsvIn[2], fromText = true) else setArgb(c, true)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = ::cancel) { Text("Cancel") }
                TextButton(onClick = { request.apply(color, true); onDismiss() }) { Text("OK") }
            }
        }
    }
}

/** Exact entry; [onInput] gets the color (and the HSV values when entered as HSV). */
@Composable
private fun ColorFields(
    mode: ColorInput,
    color: Int,
    h: Float,
    s: Float,
    v: Float,
    external: Int,
    onInput: (Int, FloatArray?) -> Unit,
) {
    val r = (color shr 16) and 0xFF
    val g = (color shr 8) and 0xFF
    val b = color and 0xFF
    when (mode) {
        ColorInput.HEX -> {
            var text by remember(external, mode) { mutableStateOf("#%06X".format(color and 0xFFFFFF)) }
            SmallField("Hex", text, Modifier.fillMaxWidth(), KeyboardType.Ascii) { t ->
                text = t
                parseHex(t)?.let { onInput(it, null) }
            }
        }
        ColorInput.RGB -> NumberFields(listOf("R", "G", "B"), listOf(r, g, b), 255, external, mode) { vals ->
            onInput(android.graphics.Color.rgb(vals[0], vals[1], vals[2]), null)
        }
        ColorInput.HSL -> {
            val hsl = rgbToHsl(r, g, b)
            NumberFields(
                listOf("H°", "S%", "L%"),
                listOf(h.roundToInt(), (hsl[1] * 100).roundToInt(), (hsl[2] * 100).roundToInt()),
                null, external, mode, maxes = listOf(360, 100, 100),
            ) { vals -> onInput(hslToRgb(vals[0].toFloat(), vals[1] / 100f, vals[2] / 100f), null) }
        }
        ColorInput.HSV -> NumberFields(
            listOf("H°", "S%", "V%"),
            listOf(h.roundToInt(), (s * 100).roundToInt(), (v * 100).roundToInt()),
            null, external, mode, maxes = listOf(360, 100, 100),
        ) { vals ->
            val hv = floatArrayOf(vals[0].toFloat().coerceIn(0f, 360f) % 360f, vals[1] / 100f, vals[2] / 100f)
            onInput(android.graphics.Color.HSVToColor(hv), hv)
        }
    }
}

@Composable
private fun NumberFields(
    labels: List<String>,
    values: List<Int>,
    max: Int?,
    external: Int,
    mode: ColorInput,
    maxes: List<Int> = List(labels.size) { max ?: 255 },
    onInput: (List<Int>) -> Unit,
) {
    val texts = remember(external, mode) { labels.indices.map { mutableStateOf(values[it].toString()) } }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        labels.forEachIndexed { i, l ->
            SmallField(l, texts[i].value, Modifier.weight(1f), KeyboardType.Number) { t ->
                texts[i].value = t.filter { it.isDigit() }.take(3)
                val parsed = texts.mapIndexed { j, st -> st.value.toIntOrNull()?.coerceIn(0, maxes[j]) }
                if (parsed.all { it != null }) onInput(parsed.map { it!! })
            }
        }
    }
}

@Composable
private fun SmallField(label: String, value: String, modifier: Modifier, type: KeyboardType, onChange: (String) -> Unit) {
    OutlinedTextField(
        value, onChange, modifier,
        label = { Text(label, fontSize = 11.sp) },
        singleLine = true,
        textStyle = TextStyle(fontSize = 14.sp),
        keyboardOptions = KeyboardOptions(keyboardType = type),
    )
}

/** Hue (angle) / saturation (radius) disk at brightness [v]. */
@Composable
private fun HueSatWheel(h: Float, s: Float, v: Float, modifier: Modifier, onChange: (Float, Float) -> Unit) {
    val change by rememberUpdatedState(onChange)
    fun pick(p: Offset, w: Float, hgt: Float) {
        val c = Offset(w / 2, hgt / 2)
        val r = min(w, hgt) / 2
        val d = p - c
        var ang = (atan2(d.y, d.x) * 180f / PI.toFloat())
        if (ang < 0) ang += 360f
        change(ang, (hypot(d.x, d.y) / r).coerceIn(0f, 1f))
    }
    Canvas(
        modifier
            .pointerInput(Unit) { detectTapGestures { pick(it, size.width.toFloat(), size.height.toFloat()) } }
            .pointerInput(Unit) {
                detectDragGestures(onDragStart = { pick(it, size.width.toFloat(), size.height.toFloat()) }) { ch, _ ->
                    ch.consume()
                    pick(ch.position, size.width.toFloat(), size.height.toFloat())
                }
            },
    ) {
        val r = min(size.width, size.height) / 2
        val c = center
        val hues = (0..6).map { Color(android.graphics.Color.HSVToColor(floatArrayOf(it * 60f % 360f, 1f, 1f))) }
        drawCircle(Brush.sweepGradient(hues, c), r, c)
        drawCircle(Brush.radialGradient(listOf(Color.White, Color.White.copy(alpha = 0f)), c, r), r, c)
        if (v < 1f) drawCircle(Color.Black.copy(alpha = 1f - v), r, c)
        drawCircle(Color.Gray, r, c, style = Stroke(1f * density))
        val a = h * PI.toFloat() / 180f
        val m = Offset(c.x + cos(a) * s * r, c.y + sin(a) * s * r)
        drawCircle(Color.Black, 8f * density, m, style = Stroke(3f * density))
        drawCircle(Color.White, 8f * density, m, style = Stroke(1.5f * density))
    }
}

private fun parseHex(t: String): Int? {
    val h = t.trim().removePrefix("#")
    val full = when (h.length) {
        3 -> h.map { "$it$it" }.joinToString("")
        6 -> h
        8 -> h.substring(2)
        else -> return null
    }
    return full.toLongOrNull(16)?.let { (0xFF000000 or it).toInt() }
}

/** r,g,b 0..255 -> h (deg), s, l (0..1). */
fun rgbToHsl(r: Int, g: Int, b: Int): FloatArray {
    val rf = r / 255f; val gf = g / 255f; val bf = b / 255f
    val mx = max(rf, max(gf, bf)); val mn = min(rf, min(gf, bf))
    val l = (mx + mn) / 2
    val d = mx - mn
    if (d < 1e-6f) return floatArrayOf(0f, 0f, l)
    val s = d / (1f - abs(2 * l - 1))
    val h = when (mx) {
        rf -> 60f * (((gf - bf) / d) % 6f)
        gf -> 60f * ((bf - rf) / d + 2f)
        else -> 60f * ((rf - gf) / d + 4f)
    }
    return floatArrayOf((h + 360f) % 360f, s, l)
}

fun hslToRgb(h: Float, s: Float, l: Float): Int {
    val c = (1f - abs(2 * l - 1)) * s
    val hp = (h % 360f) / 60f
    val x = c * (1 - abs(hp % 2 - 1))
    val (r1, g1, b1) = when {
        hp < 1 -> Triple(c, x, 0f)
        hp < 2 -> Triple(x, c, 0f)
        hp < 3 -> Triple(0f, c, x)
        hp < 4 -> Triple(0f, x, c)
        hp < 5 -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    val m = l - c / 2
    fun ch(f: Float) = ((f + m) * 255f).roundToInt().coerceIn(0, 255)
    return android.graphics.Color.rgb(ch(r1), ch(g1), ch(b1))
}

/**
 * Label, preset swatches, a "custom" swatch (opens the color picker; shows the current color
 * when it is not a preset) and an eyedropper.
 */
@Composable
fun ColorRow(
    label: String,
    selected: Int,
    colors: List<Color>,
    onPick: (Int) -> Unit,
    onCustom: () -> Unit,
    onEyedropper: (() -> Unit)? = null,
) {
    Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 12.sp, maxLines = 2, lineHeight = 13.sp)
        val argbs = colors.map { it.toArgb() }
        colors.forEachIndexed { i, c ->
            val sel = argbs[i] == selected
            Box(
                Modifier.padding(2.dp).size(24.dp)
                    .background(c, CircleShape)
                    .border(if (sel) 3.dp else 1.dp, if (sel) MaterialTheme.colorScheme.primary else Color.Gray, CircleShape)
                    .clickable { onPick(argbs[i]) },
            )
        }
        val custom = selected !in argbs
        Box(
            Modifier.padding(2.dp).size(24.dp)
                .background(Brush.sweepGradient((0..6).map { Color(android.graphics.Color.HSVToColor(floatArrayOf(it * 60f % 360f, 0.85f, 1f))) }), CircleShape)
                .border(if (custom) 3.dp else 1.dp, if (custom) MaterialTheme.colorScheme.primary else Color.Gray, CircleShape)
                .clickable(onClick = onCustom),
            contentAlignment = Alignment.Center,
        ) {
            if (custom) Box(Modifier.size(12.dp).background(Color(selected), CircleShape).border(1.dp, Color.White, CircleShape))
        }
        if (onEyedropper != null) {
            Box(
                Modifier.padding(start = 2.dp).size(28.dp).clip(CircleShape).clickable(onClick = onEyedropper),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Colorize, "Pick $label from the image", Modifier.size(18.dp)) }
        }
    }
}
