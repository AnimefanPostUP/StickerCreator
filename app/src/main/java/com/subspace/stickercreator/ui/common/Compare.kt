package com.subspace.stickercreator.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** Before/after split position, normalized to the image width (shared by canvas and handle). */
class CompareState {
    var split by mutableFloatStateOf(0.5f)

    /** Screen x of the bar for display rect [d], kept inside a canvas [width] px wide. */
    fun screenX(d: Rect, width: Float) = (d.left + split * d.width).coerceIn(0f, width)
}

/**
 * Draws [before] left of the bar and [drawAfter] right of it, plus the bar with its knob.
 * [d] = where the image is displayed.
 */
fun DrawScope.drawCompare(
    state: CompareState,
    d: Rect,
    before: ImageBitmap,
    drawAfter: DrawScope.() -> Unit,
    /** The image is drawn rotated by this (degrees, around its center); the split stays vertical. */
    rotation: Float = 0f,
    /** Mirrored left-right / top-bottom in the image's own frame (before [rotation]). */
    flipH: Boolean = false,
    flipV: Boolean = false,
) {
    val sx = state.screenX(d, size.width)
    val dstOffset = IntOffset(d.left.toInt(), d.top.toInt())
    val dstSize = IntSize(d.width.toInt(), d.height.toInt())
    clipRect(right = sx) { viewTransform(rotation, flipH, flipV, d.center) { drawImage(before, dstOffset = dstOffset, dstSize = dstSize) } }
    clipRect(left = sx) { viewTransform(rotation, flipH, flipV, d.center) { drawAfter() } }
    val dp = density
    drawLine(Color.Black.copy(alpha = 0.5f), Offset(sx, 0f), Offset(sx, size.height), 4f * dp)
    drawLine(Color.White, Offset(sx, 0f), Offset(sx, size.height), 2f * dp)
    val c = Offset(sx, size.height / 2)
    drawCircle(Color.Black.copy(alpha = 0.25f), KNOB_RADIUS_DP * dp + 2f * dp, c)
    drawCircle(Color.White, KNOB_RADIUS_DP * dp, c)
    drawCircle(Color.Black.copy(alpha = 0.4f), KNOB_RADIUS_DP * dp, c, style = Stroke(1.5f * dp))
    val a = 6f * dp
    for (dir in listOf(-1f, 1f)) {
        val tip = Offset(c.x + dir * 14f * dp, c.y)
        drawLine(Color.DarkGray, tip, Offset(tip.x - dir * a, c.y - a), 2f * dp, StrokeCap.Round)
        drawLine(Color.DarkGray, tip, Offset(tip.x - dir * a, c.y + a), 2f * dp, StrokeCap.Round)
    }
}

private const val KNOB_RADIUS_DP = 24f

/**
 * Drag target over the bar (64 dp wide; drags elsewhere still pan/zoom/select) and the two
 * labels. Place inside the same Box as the canvas; [display] returns the current image rect.
 */
@Composable
fun BoxScope.CompareHandle(
    state: CompareState,
    canvasWidth: Int,
    display: () -> Rect,
    beforeLabel: String = "Before",
    afterLabel: String = "After",
    labelTop: Dp = 44.dp,
) {
    val density = LocalDensity.current.density
    val currentDisplay by rememberUpdatedState(display)
    val currentWidth by rememberUpdatedState(canvasWidth)
    val sx = state.screenX(display(), canvasWidth.toFloat())
    Box(
        Modifier
            .offset { IntOffset((sx - 32f * density).roundToInt(), 0) }
            .width(64.dp).fillMaxHeight()
            // the knob region is not a system back-swipe zone, even when the bar is at the screen edge
            .systemGestureExclusion { lc ->
                val cy = lc.size.height / 2f
                Rect(0f, cy - 90f * density, lc.size.width.toFloat(), cy + 90f * density)
            }
            .pointerInput(state) {
                detectHorizontalDragGestures { change, dx ->
                    change.consume()
                    val r = currentDisplay()
                    if (r.width > 0f) {
                        // keep the bar on screen even when zoomed in
                        val lo = ((0f - r.left) / r.width).coerceAtLeast(0f)
                        val hi = ((currentWidth - r.left) / r.width).coerceAtMost(1f)
                        state.split = (state.split + dx / r.width).coerceIn(lo, maxOf(lo, hi))
                    }
                }
            },
    )
    CompareLabel(beforeLabel, Modifier.align(Alignment.TopStart).padding(start = 8.dp, top = labelTop))
    CompareLabel(afterLabel, Modifier.align(Alignment.TopEnd).padding(end = 8.dp, top = labelTop))
}

@Composable
private fun CompareLabel(text: String, modifier: Modifier) {
    Text(
        text, color = Color.White, fontSize = 11.sp,
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/**
 * Draws [block] mirrored ([flipH] left-right, [flipV] top-bottom) and then rotated by [rotation]
 * degrees clockwise, both around [pivot]: the editor's view transform (as applied on export).
 */
fun DrawScope.viewTransform(rotation: Float, flipH: Boolean, flipV: Boolean, pivot: Offset, block: DrawScope.() -> Unit) {
    rotate(rotation, pivot) {
        if (flipH || flipV) scale(if (flipH) -1f else 1f, if (flipV) -1f else 1f, pivot) { block() } else block()
    }
}
