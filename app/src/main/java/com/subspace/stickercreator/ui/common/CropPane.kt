package com.subspace.stickercreator.ui.common

import kotlin.math.roundToInt
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.ui.graphics.StrokeCap
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.subspace.stickercreator.image.BitmapIO
import com.subspace.stickercreator.image.Segmentation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.hypot

/** Normalized crop rectangle (0..1) in the rotated image. */
data class CropRect(val l: Float, val t: Float, val r: Float, val b: Float) {
    /** Same area after rotating the image 90° clockwise. */
    fun rotatedCw() = CropRect(1f - b, l, 1f - t, r)
    fun rotatedCcw() = CropRect(t, 1f - r, b, 1f - l)
    fun rotated(turns: Int): CropRect {
        var c = this
        repeat(((turns % 4) + 4) % 4) { c = c.rotatedCw() }
        return c
    }

    companion object {
        val FULL = CropRect(0f, 0f, 1f, 1f)
    }
}

private enum class Grab { NONE, MOVE, TL, TR, BL, BR, L, T, R, B }

/**
 * Crop + rotate step after a picture is taken. Drag corners / edges, drag inside to move,
 * rotate in quarter turns, or "Fit drawing" to snap around the detected drawing.
 *
 * @param onApply quarter turns clockwise + crop rectangle normalized to the rotated image
 */
@Composable
fun CropPane(
    bitmap: Bitmap,
    busy: Boolean,
    onApply: (turns: Int, rect: CropRect) -> Unit,
    onSkip: () -> Unit,
    title: String = "Crop",
    applyLabel: String = "Apply",
    skipLabel: String = "Skip",
    allowRotate: Boolean = true,
    /** Real pixel size of [bitmap] (it may be a preview); null = the bitmap's own size. */
    sourceSize: Pair<Int, Int>? = null,
    /** Extra text after the crop size, e.g. the size of a result made from it. */
    resultInfo: ((cropW: Int, cropH: Int) -> String)? = null,
) {
    val preview = remember(bitmap) { BitmapIO.scaleToMax(bitmap, 1600) }
    var turns by remember { mutableIntStateOf(0) }
    var crop by remember { mutableStateOf(CropRect.FULL) }
    var suggestion by remember { mutableStateOf<CropRect?>(null) } // in unrotated coordinates
    var suggesting by remember { mutableStateOf(true) }
    LaunchedEffect(preview) {
        val s = withContext(Dispatchers.Default) { runCatching { Segmentation.suggestCrop(preview) }.getOrNull() }
        suggestion = s?.let { CropRect(it[0], it[1], it[2], it[3]) }
        suggesting = false
        // Start from the suggestion: most photos include table / paper edges.
        suggestion?.let { crop = it.rotated(turns) }
    }
    val shown = remember(preview, turns) { BitmapIO.rotate(preview, turns * 90) }
    val shownImage = remember(shown) { shown.asImageBitmap() }

    Column(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding()) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp),
        )
        run {
            val (sw, sh) = sourceSize?.takeIf { it.first > 0 } ?: (bitmap.width to bitmap.height)
            // size of the (rotated) image and of the crop in real pixels
            val (rw, rh) = if (turns % 2 != 0) sh to sw else sw to sh
            val cw = ((crop.r - crop.l) * rw).roundToInt()
            val ch = ((crop.b - crop.t) * rh).roundToInt()
            Text(
                "Image ${px(rw, rh)} px  ·  cropped ${px(cw, ch)} px" + (resultInfo?.let { "  ·  " + it(cw, ch) } ?: ""),
                color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp, top = 2.dp),
            )
        }
        var size by remember { mutableStateOf(IntSize.Zero) }
        val density = LocalDensity.current.density
        val handlePx = 40f * density
        val minSize = 0.04f
        val imgRect = fitRect(size, shown.width, shown.height).let {
            // leave room for the handles at the image edges
            val pad = 30f * density
            if (it.width <= 0f) return@let it
            val s = minOf((size.width - 2 * pad) / it.width, (size.height - 2 * pad) / it.height, 1f)
            Rect(
                it.center.x - it.width * s / 2, it.center.y - it.height * s / 2,
                it.center.x + it.width * s / 2, it.center.y + it.height * s / 2,
            )
        }
        val currentRect by rememberUpdatedState(imgRect)
        val currentCrop by rememberUpdatedState(crop)
        Box(
            Modifier.weight(1f).fillMaxWidth().clipToBounds().onSizeChanged { size = it }
                .cropGestureExclusion(imgRect, crop, density)
                .pointerInput(Unit) {
                    var grab = Grab.NONE
                    detectDragGestures(
                        onDragStart = { at ->
                            val r = currentRect
                            val c = currentCrop
                            val l = r.left + c.l * r.width; val t = r.top + c.t * r.height
                            val rr = r.left + c.r * r.width; val b = r.top + c.b * r.height
                            fun near(x: Float, y: Float) = hypot(at.x - x, at.y - y) < handlePx * 1.4f
                            grab = when {
                                near(l, t) -> Grab.TL
                                near(rr, t) -> Grab.TR
                                near(l, b) -> Grab.BL
                                near(rr, b) -> Grab.BR
                                abs(at.x - l) < handlePx && at.y in t..b -> Grab.L
                                abs(at.x - rr) < handlePx && at.y in t..b -> Grab.R
                                abs(at.y - t) < handlePx && at.x in l..rr -> Grab.T
                                abs(at.y - b) < handlePx && at.x in l..rr -> Grab.B
                                at.x in l..rr && at.y in t..b -> Grab.MOVE
                                else -> Grab.NONE
                            }
                        },
                        onDrag = { change, d ->
                            change.consume()
                            val r = currentRect
                            if (r.width <= 0f || grab == Grab.NONE) return@detectDragGestures
                            val dx = d.x / r.width; val dy = d.y / r.height
                            val c = currentCrop
                            crop = when (grab) {
                                Grab.MOVE -> {
                                    val mx = dx.coerceIn(-c.l, 1f - c.r)
                                    val my = dy.coerceIn(-c.t, 1f - c.b)
                                    CropRect(c.l + mx, c.t + my, c.r + mx, c.b + my)
                                }
                                else -> {
                                    var (l, t, rr, b) = listOf(c.l, c.t, c.r, c.b)
                                    if (grab in setOf(Grab.TL, Grab.BL, Grab.L)) l = (l + dx).coerceIn(0f, rr - minSize)
                                    if (grab in setOf(Grab.TR, Grab.BR, Grab.R)) rr = (rr + dx).coerceIn(l + minSize, 1f)
                                    if (grab in setOf(Grab.TL, Grab.TR, Grab.T)) t = (t + dy).coerceIn(0f, b - minSize)
                                    if (grab in setOf(Grab.BL, Grab.BR, Grab.B)) b = (b + dy).coerceIn(t + minSize, 1f)
                                    CropRect(l, t, rr, b)
                                }
                            }
                        },
                        onDragEnd = { grab = Grab.NONE },
                    )
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val r = imgRect
                if (r.width <= 0f) return@Canvas
                drawImage(
                    shownImage,
                    dstOffset = IntOffset(r.left.toInt(), r.top.toInt()),
                    dstSize = IntSize(r.width.toInt(), r.height.toInt()),
                )
                val c = Rect(
                    r.left + crop.l * r.width, r.top + crop.t * r.height,
                    r.left + crop.r * r.width, r.top + crop.b * r.height,
                )
                val dim = Color.Black.copy(alpha = 0.6f)
                drawRect(dim, Offset(r.left, r.top), Size(r.width, c.top - r.top))
                drawRect(dim, Offset(r.left, c.bottom), Size(r.width, r.bottom - c.bottom))
                drawRect(dim, Offset(r.left, c.top), Size(c.left - r.left, c.height))
                drawRect(dim, Offset(c.right, c.top), Size(r.right - c.right, c.height))
                drawRect(Color.White, c.topLeft, c.size, style = Stroke(1.5f * density))
                for (i in 1..2) {
                    val x = c.left + c.width * i / 3; val y = c.top + c.height * i / 3
                    drawLine(Color.White.copy(alpha = 0.35f), Offset(x, c.top), Offset(x, c.bottom), 1f)
                    drawLine(Color.White.copy(alpha = 0.35f), Offset(c.left, y), Offset(c.right, y), 1f)
                }
                val hl = 28f * density; val sw = 6f * density
                val shadow = Color.Black.copy(alpha = 0.45f)
                for ((p, sx, sy) in listOf(
                    Triple(c.topLeft, 1f, 1f), Triple(c.topRight, -1f, 1f),
                    Triple(c.bottomLeft, 1f, -1f), Triple(c.bottomRight, -1f, -1f),
                )) {
                    drawLine(shadow, p, Offset(p.x + sx * hl, p.y), sw + 3f * density, StrokeCap.Round)
                    drawLine(shadow, p, Offset(p.x, p.y + sy * hl), sw + 3f * density, StrokeCap.Round)
                    drawLine(Color.White, p, Offset(p.x + sx * hl, p.y), sw, StrokeCap.Round)
                    drawLine(Color.White, p, Offset(p.x, p.y + sy * hl), sw, StrokeCap.Round)
                }
                // mid-edge grips
                val ml = 14f * density
                for ((a, b) in listOf(
                    Offset(c.left, c.center.y - ml) to Offset(c.left, c.center.y + ml),
                    Offset(c.right, c.center.y - ml) to Offset(c.right, c.center.y + ml),
                    Offset(c.center.x - ml, c.top) to Offset(c.center.x + ml, c.top),
                    Offset(c.center.x - ml, c.bottom) to Offset(c.center.x + ml, c.bottom),
                )) {
                    drawLine(shadow, a, b, sw + 3f * density, StrokeCap.Round)
                    drawLine(Color.White, a, b, sw, StrokeCap.Round)
                }
            }
            if (busy) CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (allowRotate) {
                IconButton(onClick = { turns = (turns + 3) % 4; crop = crop.rotatedCcw() }) {
                    Icon(Icons.AutoMirrored.Filled.RotateLeft, "Rotate left", tint = Color.White)
                }
                IconButton(onClick = { turns = (turns + 1) % 4; crop = crop.rotatedCw() }) {
                    Icon(Icons.AutoMirrored.Filled.RotateRight, "Rotate right", tint = Color.White)
                }
            }
            IconButton(
                enabled = suggestion != null,
                onClick = { suggestion?.let { crop = it.rotated(turns) } },
            ) {
                if (suggesting) CircularProgressIndicator(Modifier.padding(12.dp), strokeWidth = 2.dp)
                else Icon(Icons.Filled.AutoFixHigh, "Fit drawing", tint = if (suggestion != null) Color.White else Color.Gray)
            }
            IconButton(onClick = { crop = CropRect.FULL }) {
                Icon(Icons.Filled.CropFree, "Whole image", tint = Color.White)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedButton(onClick = onSkip, enabled = !busy, modifier = Modifier.weight(1f)) { Text(skipLabel) }
            Button(onClick = { onApply(turns, crop) }, enabled = !busy, modifier = Modifier.weight(1f)) { Text(applyLabel) }
        }
    }
}

/**
 * Keeps the system back gesture (screen-edge swipe) off the crop handles: excludes the four
 * corners and the left/right edge midpoints (Android honors up to 200 dp per screen edge).
 */
private fun Modifier.cropGestureExclusion(r: Rect, crop: CropRect, density: Float): Modifier {
    if (r.width <= 0f) return this
    val l = r.left + crop.l * r.width; val t = r.top + crop.t * r.height
    val rr = r.left + crop.r * r.width; val b = r.top + crop.b * r.height
    val corner = 28f * density
    val mid = 36f * density
    val spots = listOf(
        Rect(Offset(l, t), corner), Rect(Offset(rr, t), corner),
        Rect(Offset(l, b), corner), Rect(Offset(rr, b), corner),
        Rect(Offset(l, (t + b) / 2), mid), Rect(Offset(rr, (t + b) / 2), mid),
    )
    return spots.fold(this) { m, spot -> m.systemGestureExclusion { spot } }
}
