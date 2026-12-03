package com.subspace.stickercreator.ui.common

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntSize
import com.subspace.stickercreator.data.PreviewBackground
import kotlin.math.max
import kotlin.math.min

/**
 * Pan/zoom of an image inside a container. The image is first fitted ([fitRect]), then scaled
 * by [scale] and translated by [offset]: displayed = fit * scale + offset.
 */
@Stable
class ZoomState {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set

    val isZoomed get() = scale != 1f || offset != Offset.Zero

    fun reset() {
        scale = 1f
        offset = Offset.Zero
    }

    /** Zoom by [zoom] around [centroid], then move by [pan] (all in container pixels). */
    fun transform(centroid: Offset, pan: Offset, zoom: Float) {
        val ns = (scale * zoom).coerceIn(1f, 16f)
        val z = ns / scale
        offset = centroid + pan - (centroid - offset) * z
        scale = ns
    }

    fun display(fit: Rect) = Rect(
        fit.left * scale + offset.x, fit.top * scale + offset.y,
        fit.right * scale + offset.x, fit.bottom * scale + offset.y,
    )
}

fun fitRect(container: IntSize, imgW: Int, imgH: Int): Rect {
    if (imgW <= 0 || imgH <= 0 || container.width == 0) return Rect.Zero
    val sc = min(container.width.toFloat() / imgW, container.height.toFloat() / imgH)
    val w = imgW * sc
    val h = imgH * sc
    val l = (container.width - w) / 2
    val t = (container.height - h) / 2
    return Rect(l, t, l + w, t + h)
}

/**
 * Like [fitRect], but scaled so the image rotated by [deg] degrees around its center still fits
 * into the container. The returned rect is the unrotated image (rotate it around its center).
 */
fun fitRectRotated(container: IntSize, imgW: Int, imgH: Int, deg: Float): Rect {
    if (deg == 0f) return fitRect(container, imgW, imgH)
    if (imgW <= 0 || imgH <= 0 || container.width == 0) return Rect.Zero
    val rad = Math.toRadians(deg.toDouble())
    val c = kotlin.math.abs(kotlin.math.cos(rad)).toFloat()
    val s = kotlin.math.abs(kotlin.math.sin(rad)).toFloat()
    val sc = min(container.width / (imgW * c + imgH * s), container.height / (imgW * s + imgH * c))
    val w = imgW * sc
    val h = imgH * sc
    val l = (container.width - w) / 2
    val t = (container.height - h) / 2
    return Rect(l, t, l + w, t + h)
}

/** Rotates [p] by [deg] degrees (clockwise on screen) around [pivot]. */
fun rotateAround(p: Offset, pivot: Offset, deg: Float): Offset {
    if (deg == 0f) return p
    val rad = Math.toRadians(deg.toDouble())
    val c = kotlin.math.cos(rad).toFloat()
    val s = kotlin.math.sin(rad).toFloat()
    val dx = p.x - pivot.x
    val dy = p.y - pivot.y
    return Offset(pivot.x + dx * c - dy * s, pivot.y + dx * s + dy * c)
}

/** Container position -> normalized image coordinates for a displayed rect. */
fun Rect.toNormalized(p: Offset) = Offset((p.x - left) / width, (p.y - top) / height)

/** Normalized image coordinates -> container position. */
fun Rect.fromNormalized(n: Offset) = Offset(left + n.x * width, top + n.y * height)

/**
 * Two fingers always pan/zoom. One finger drives the active tool ([toolActive]) or pans.
 * A second finger landing mid-stroke cancels the stroke.
 */
@Composable
fun Modifier.zoomAndTools(
    zoom: ZoomState,
    toolActive: Boolean,
    onStart: (Offset) -> Unit = {},
    onMove: (Offset) -> Unit = {},
    onEnd: (isTap: Boolean, at: Offset) -> Unit = { _, _ -> },
    onCancel: () -> Unit = {},
    /** Maps touch positions into the coordinates the zoom and tools work in (side-by-side view). */
    mapPosition: (Offset) -> Offset = { it },
    /**
     * Two-finger twist (degrees, clockwise; one call per move) alongside the zoom / pan, null = not
     * used. [onMultiEnd] follows when the fingers are lifted.
     */
    onMultiRotate: ((Float) -> Unit)? = null,
    onMultiEnd: () -> Unit = {},
): Modifier {
    val map by rememberUpdatedState(mapPosition)
    val start by rememberUpdatedState(onStart)
    val move by rememberUpdatedState(onMove)
    val end by rememberUpdatedState(onEnd)
    val cancel by rememberUpdatedState(onCancel)
    val tool by rememberUpdatedState(toolActive)
    val twist by rememberUpdatedState(onMultiRotate)
    val twistEnd by rememberUpdatedState(onMultiEnd)
    return pointerInput(zoom) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val useTool = tool
            var multi = false
            var maxMove = 0f
            val downPos = map(down.position)
            var last = downPos
            if (useTool) start(downPos)
            while (true) {
                val ev = awaitPointerEvent()
                val pressed = ev.changes.filter { it.pressed }
                if (pressed.isEmpty()) break
                if (pressed.size >= 2) {
                    if (!multi) {
                        multi = true
                        if (useTool) cancel()
                    }
                    zoom.transform(map(ev.calculateCentroid(useCurrent = true)), ev.calculatePan(), ev.calculateZoom())
                    twist?.let { t -> ev.calculateRotation().let { if (it != 0f) t(it) } }
                    ev.changes.forEach { it.consume() }
                } else if (!multi) {
                    val ch = pressed[0]
                    val pos = downPos + (ch.position - down.position)
                    maxMove = max(maxMove, (ch.position - down.position).getDistance())
                    if (useTool) move(pos)
                    else zoom.transform(pos, ch.position - ch.previousPosition, 1f)
                    last = pos
                    ch.consume()
                }
            }
            if (useTool && !multi) end(maxMove < 14f, last)
            if (multi) twistEnd()
        }
    }
}

/** Phase 0..1 for the moving-stripes background (only animates while that background is shown). */
@Composable
fun stripePhase(active: Boolean): State<Float> {
    if (!active) return rememberUpdatedState(0f)
    val t = rememberInfiniteTransition(label = "stripes")
    return t.animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart), label = "phase")
}

fun DrawScope.drawPreviewBackground(r: Rect, bg: PreviewBackground, phase: Float, custom: Color = Color.Gray) {
    clipRect(r.left, r.top, r.right, r.bottom) {
        when (bg) {
            PreviewBackground.WHITE -> drawRect(Color.White, r.topLeft, r.size)
            PreviewBackground.BLACK -> drawRect(Color.Black, r.topLeft, r.size)
            PreviewBackground.CUSTOM -> drawRect(custom, r.topLeft, r.size)
            PreviewBackground.CHECKER_LIGHT -> checker(r, Color(0xFFF2F2F2), Color(0xFFD4D4D4))
            PreviewBackground.CHECKER_DARK -> checker(r, Color(0xFF2E2E2E), Color(0xFF3F3F3F))
            PreviewBackground.GREEN -> drawRect(Color(0xFF00FF00), r.topLeft, r.size)
            PreviewBackground.RED -> drawRect(Color(0xFFFF0000), r.topLeft, r.size)
            PreviewBackground.BLUE -> drawRect(Color(0xFF0000FF), r.topLeft, r.size)
            PreviewBackground.STRIPES -> {
                drawRect(Color(0xFF9E9E9E), r.topLeft, r.size)
                val w = 10f * density // stripe width
                val period = 2 * w
                val shift = phase * period
                var x = r.left - r.height - period + shift
                while (x < r.right + period) {
                    drawLine(
                        Color(0xFF616161),
                        Offset(x, r.bottom), Offset(x + r.height, r.top),
                        strokeWidth = w,
                    )
                    x += period
                }
            }
        }
    }
}

private fun DrawScope.checker(r: Rect, a: Color, b: Color) {
    val cell = 12f * density
    drawRect(a, r.topLeft, r.size)
    var y = r.top
    var row = 0
    while (y < r.bottom) {
        var x = r.left + if (row % 2 == 0) 0f else cell
        while (x < r.right) {
            drawRect(b, Offset(x, y), Size(cell, cell))
            x += cell * 2
        }
        y += cell
        row++
    }
}
