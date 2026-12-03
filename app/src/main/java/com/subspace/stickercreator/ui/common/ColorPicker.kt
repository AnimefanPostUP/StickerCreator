package com.subspace.stickercreator.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subspace.stickercreator.data.AppPrefs
import kotlinx.coroutines.launch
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

private enum class PickerView(val label: String) { WHEEL("Wheel"), SLIDERS("Sliders") }
private enum class ChannelSet(val label: String) { RGB("RGB"), HSL("HSL"), HSV("HSV") }

/**
 * Color picker as a panel hovering over the bottom of the screen (the image stays visible).
 * A bar switches between the HSV wheel and channel sliders (RGB / HSL / HSV). Every value has a
 * button on the right; tapping it opens the keyboard to type the exact value (the panel moves
 * up above the keyboard). Changes apply live; OK or swiping down keeps them, Cancel (or back) restores the original.
 * [current]: the color to show; a new value (e.g. from the eyedropper) is taken over.
 * [eyedropper] / [onEyedropper]: picking from the image is active / switch it on or off.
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
    // wheel / sliders and the slider channels are remembered across projects
    val app = AppPrefs.get(LocalContext.current)
    val prefs by app.settings.collectAsState()
    val view = PickerView.entries.getOrElse(prefs.colorPickerView) { PickerView.WHEEL }
    val channels = ChannelSet.entries.getOrElse(prefs.colorPickerChannels) { ChannelSet.RGB }
    val drag = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val closeDistance = with(LocalDensity.current) { 80.dp.toPx() }

    fun setHsv(nh: Float, ns: Float, nv: Float) {
        h = nh; sat = ns; v = nv
        color = android.graphics.Color.HSVToColor(floatArrayOf(nh, ns, nv))
        request.apply(color, false)
    }
    fun setArgb(c: Int) {
        val f = FloatArray(3)
        android.graphics.Color.colorToHSV(c, f)
        // keep the hue when the new color is gray (its hue is undefined)
        h = if (f[1] < 1e-3f || f[2] < 1e-3f) h else f[0]
        sat = f[1]; v = f[2]
        color = c or 0xFF000000.toInt()
        request.apply(color, false)
    }
    fun cancel() { request.apply(request.original, true); onDismiss() }
    fun confirm() { request.apply(color, true); onDismiss() }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 14.dp,
        modifier = modifier
            .imePadding() // above the keyboard while typing a value
            .fillMaxWidth().padding(8.dp)
            .offset { IntOffset(0, drag.value.roundToInt()) }
            .draggable(
                rememberDraggableState { d -> scope.launch { drag.snapTo((drag.value + d).coerceAtLeast(0f)) } },
                Orientation.Vertical,
                onDragStopped = { if (drag.value > closeDistance) { drag.snapTo(0f); confirm() } else drag.animateTo(0f) }, // swiping away keeps the color
            ),
    ) {
        Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.width(36.dp).height(4.dp).background(MaterialTheme.colorScheme.outline, RoundedCornerShape(2.dp)))
            }
            // title · wheel / sliders bar · eyedropper
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(request.title, Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 2, lineHeight = 16.sp)
                SingleChoiceSegmentedButtonRow(Modifier.width(170.dp).height(32.dp)) {
                    PickerView.entries.forEachIndexed { i, pv ->
                        SegmentedButton(
                            selected = view == pv, onClick = { app.update { it.copy(colorPickerView = pv.ordinal) } },
                            shape = SegmentedButtonDefaults.itemShape(i, PickerView.entries.size), icon = {},
                        ) { Text(pv.label, fontSize = 11.sp) }
                    }
                }
                if (onEyedropper != null) {
                    FilledTonalIconToggleButton(checked = eyedropper, onCheckedChange = onEyedropper, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Filled.Colorize, "Pick from image", Modifier.size(18.dp))
                    }
                }
            }
            if (eyedropper) {
                Text("Tap the image to pick a color.", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
            }

            when (view) {
                PickerView.WHEEL -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        HueSatWheel(h, sat, v, Modifier.size(140.dp)) { nh, ns -> setHsv(nh, ns, if (v < 0.05f) 1f else v) }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            NewOld(color, request.original) { setArgb(request.original) }
                            Swatches(request.swatches, color, perRow = 4) { setArgb(it) }
                        }
                    }
                    val hueColor = Color(android.graphics.Color.HSVToColor(floatArrayOf(h, sat, 1f)))
                    ChannelRow("Bright", v * 100f, 100f, listOf(Color.Black, hueColor), suffix = "%") { setHsv(h, sat, it / 100f) }
                }
                PickerView.SLIDERS -> {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(30.dp)) {
                        ChannelSet.entries.forEachIndexed { i, cs ->
                            SegmentedButton(
                                selected = channels == cs, onClick = { app.update { it.copy(colorPickerChannels = cs.ordinal) } },
                                shape = SegmentedButtonDefaults.itemShape(i, ChannelSet.entries.size), icon = {},
                            ) { Text(cs.label, fontSize = 11.sp) }
                        }
                    }
                    ChannelSliders(channels, color, h, sat, v, ::setArgb, ::setHsv)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NewOld(color, request.original) { setArgb(request.original) }
                        Swatches(request.swatches, color, perRow = 8) { setArgb(it) }
                    }
                }
            }

            // hex value · cancel / ok
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Hex", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(6.dp))
                ValueButton("#%06X".format(color and 0xFFFFFF), KeyboardType.Ascii, width = 92) { t ->
                    parseHex(t)?.let { setArgb(it) }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = ::cancel) { Text("Cancel") }
                TextButton(onClick = ::confirm) { Text("OK") }
            }
        }
    }
}

/** Three channel sliders (with value buttons) for the chosen color model. */
@Composable
private fun ChannelSliders(
    set: ChannelSet,
    color: Int,
    h: Float,
    s: Float,
    v: Float,
    setArgb: (Int) -> Unit,
    setHsv: (Float, Float, Float) -> Unit,
) {
    val r = (color shr 16) and 0xFF
    val g = (color shr 8) and 0xFF
    val b = color and 0xFF
    fun rgb(rr: Int, gg: Int, bb: Int) = Color(android.graphics.Color.rgb(rr, gg, bb))
    val hues = (0..6).map { Color(android.graphics.Color.HSVToColor(floatArrayOf(it * 60f % 360f, 1f, 1f))) }
    when (set) {
        ChannelSet.RGB -> {
            ChannelRow("R", r.toFloat(), 255f, listOf(rgb(0, g, b), rgb(255, g, b))) { setArgb(android.graphics.Color.rgb(it.roundToInt(), g, b)) }
            ChannelRow("G", g.toFloat(), 255f, listOf(rgb(r, 0, b), rgb(r, 255, b))) { setArgb(android.graphics.Color.rgb(r, it.roundToInt(), b)) }
            ChannelRow("B", b.toFloat(), 255f, listOf(rgb(r, g, 0), rgb(r, g, 255))) { setArgb(android.graphics.Color.rgb(r, g, it.roundToInt())) }
        }
        ChannelSet.HSV -> {
            val gray = Color(v, v, v)
            val full = Color(android.graphics.Color.HSVToColor(floatArrayOf(h, 1f, v)))
            val atV1 = Color(android.graphics.Color.HSVToColor(floatArrayOf(h, s, 1f)))
            ChannelRow("H", h, 360f, hues, suffix = "°") { setHsv(it % 360f, s, v) }
            ChannelRow("S", s * 100f, 100f, listOf(gray, full), suffix = "%") { setHsv(h, it / 100f, v) }
            ChannelRow("V", v * 100f, 100f, listOf(Color.Black, atV1), suffix = "%") { setHsv(h, s, it / 100f) }
        }
        ChannelSet.HSL -> {
            val hsl = rgbToHsl(r, g, b)
            val hh = if (hsl[1] < 1e-3f) h else hsl[0]
            ChannelRow("H", hh, 360f, hues, suffix = "°") { setArgb(hslToRgb(it % 360f, hsl[1], hsl[2])) }
            ChannelRow(
                "S", hsl[1] * 100f, 100f,
                listOf(Color(hslToRgb(hh, 0f, hsl[2])), Color(hslToRgb(hh, 1f, hsl[2]))), suffix = "%",
            ) { setArgb(hslToRgb(hh, it / 100f, hsl[2])) }
            ChannelRow(
                "L", hsl[2] * 100f, 100f,
                listOf(Color.Black, Color(hslToRgb(hh, hsl[1], 0.5f)), Color.White), suffix = "%",
            ) { setArgb(hslToRgb(hh, hsl[1], it / 100f)) }
        }
    }
}

/** Label · gradient slider · value button (tap to type). Values 0..[max]. */
@Composable
private fun ChannelRow(label: String, value: Float, max: Float, gradient: List<Color>, suffix: String = "", onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(40.dp), fontSize = 11.sp)
        FillSlider(
            value.coerceIn(0f, max), 0f..max, onChange, {},
            SliderTrack(dim = false) { s, _, _, _ ->
                drawRect(Brush.horizontalGradient(gradient, 0f, s.width), size = s)
            },
            Modifier.weight(1f).height(32.dp),
        )
        Spacer(Modifier.width(8.dp))
        ValueButton(value.roundToInt().toString() + suffix, KeyboardType.Number, width = 58) { t ->
            t.filter { it.isDigit() || it == '.' }.toFloatOrNull()?.let { onChange(it.coerceIn(0f, max)) }
        }
    }
}

/**
 * Shows [text] as a small button; tapped, it becomes a text field with the keyboard open
 * (the value selected, so typing replaces it). Done or leaving the field calls [onCommit].
 */
@Composable
private fun ValueButton(text: String, type: KeyboardType, width: Int, onCommit: (String) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    if (!editing) {
        Box(
            Modifier.width(width.dp).height(30.dp).clip(shape)
                .background(MaterialTheme.colorScheme.secondaryContainer)
                .clickable { editing = true },
            contentAlignment = Alignment.Center,
        ) { Text(text, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSecondaryContainer, maxLines = 1) }
        return
    }
    val commit by rememberUpdatedState(onCommit)
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val start = text.trimEnd('%', '°')
    var field by remember { mutableStateOf(TextFieldValue(start, TextRange(0, start.length))) }
    var focused by remember { mutableStateOf(false) }
    fun finish() {
        if (!editing) return
        editing = false
        commit(field.text)
        keyboard?.hide()
    }
    BasicTextField(
        field, { field = it },
        modifier = Modifier.width(width.dp).height(30.dp)
            .border(2.dp, MaterialTheme.colorScheme.primary, shape)
            .padding(horizontal = 6.dp, vertical = 6.dp)
            .focusRequester(focus)
            .onFocusChanged {
                if (it.isFocused) focused = true
                else if (focused) finish()
            },
        singleLine = true,
        textStyle = TextStyle(fontSize = 13.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { finish() }),
    )
    LaunchedEffect(Unit) {
        focus.requestFocus()
        keyboard?.show()
    }
}

@Composable
private fun NewOld(color: Int, original: Int, onOriginal: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).background(Color(color)))
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).background(Color(original)).clickable(onClick = onOriginal))
        Text("new\nold", fontSize = 9.sp, lineHeight = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Swatches(swatches: List<Int>, selected: Int, perRow: Int, onPick: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        swatches.chunked(perRow).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { c ->
                    Box(
                        Modifier.size(26.dp).background(Color(c), CircleShape)
                            .border(if (c == selected) 3.dp else 1.dp, if (c == selected) MaterialTheme.colorScheme.primary else Color.Gray, CircleShape)
                            .clickable { onPick(c) },
                    )
                }
            }
        }
    }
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
